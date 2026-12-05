package io.github.esp32home.nfcreader

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.app.job.JobWorkItem
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Base64
import java.io.IOException
import java.security.MessageDigest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

internal class TagSync private constructor(private val app: Context) {
    companion object {
        private const val JOB_ID = 7321
        private const val WRITE = Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        private var instance: TagSync? = null

        @Synchronized
        fun get(context: Context): TagSync =
            instance ?: TagSync(context.applicationContext).also { instance = it }
    }

    data class State(val connected: Boolean, val lastWriteAt: Long, val message: String)
    enum class Outcome { DONE, RETRY }

    private val prefs = app.getSharedPreferences("tag_sync", Context.MODE_PRIVATE)
    private val scheduler = requireNotNull(app.getSystemService(JobScheduler::class.java))
    private val job = JobInfo.Builder(JOB_ID, ComponentName(app, TagSyncJob::class.java))
        .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
        .setPersisted(true)
        .build()
    private val writeLock = Mutex()
    private val current = MutableStateFlow(readState())
    val state: StateFlow<State> = current

    private fun destination(): Uri? = prefs.getString("uri", null)?.let(Uri::parse)

    private fun readState(message: String? = null): State {
        val connected = destination() != null
        return State(connected, prefs.getLong("last_write_at", 0), message ?: when {
            !connected -> "Choose a Drive file once to sync future scans."
            prefs.getBoolean("permission_lost", false) -> "Drive write access expired. Choose the sync file again."
            else -> "Automatic tag sync is on."
        })
    }

    suspend fun connect(uri: Uri) = withContext(Dispatchers.IO) {
        writeLock.withLock {
            app.contentResolver.takePersistableUriPermission(uri, WRITE)
            if (app.contentResolver.persistedUriPermissions.none { it.uri == uri && it.isWritePermission }) {
                throw SecurityException("The selected provider did not grant ongoing write access.")
            }
            val previous = destination()
            // Prove this destination can be written before switching from the previous one.
            try {
                val snapshot = TagHistory.get(app).snapshotText()
                write(uri, snapshot)
                check(prefs.edit().putString("uri", uri.toString()).putString("hash", hash(snapshot))
                    .putLong("last_write_at", System.currentTimeMillis())
                    .remove("permission_lost").commit()) { "Could not save the sync connection." }
            } catch (error: Exception) {
                if (previous != uri) release(uri)
                throw error
            }
            if (previous != null && previous != uri) release(previous)
            current.value = readState("Tag list saved to the selected file.")
        }
        // Catch arrivals committed while the selected provider was accepting the first write.
        enqueue()
    }

    suspend fun disconnect() = withContext(Dispatchers.IO) {
        writeLock.withLock {
            val previous = destination()
            check(prefs.edit().clear().commit()) { "Could not clear the sync connection." }
            scheduler.cancel(JOB_ID)
            if (previous != null) release(previous)
            current.value = readState()
        }
    }

    private fun release(uri: Uri) {
        runCatching { app.contentResolver.releasePersistableUriPermission(uri, WRITE) }
    }

    fun enqueue() {
        if (destination() == null || prefs.getBoolean("permission_lost", false)) return
        val scheduled = runCatching { scheduler.enqueue(job, JobWorkItem.Builder().build()) }.getOrDefault(JobScheduler.RESULT_FAILURE)
        current.value = readState(
            if (scheduled == JobScheduler.RESULT_SUCCESS) "Sync queued."
            else "Could not schedule sync. Tap Sync now to retry."
        )
    }

    suspend fun flush(): Outcome = writeLock.withLock {
        val uri = destination() ?: return@withLock Outcome.DONE
        if (prefs.getBoolean("permission_lost", false)) return@withLock Outcome.DONE
        try {
            val snapshot = TagHistory.get(app).snapshotText()
            val hash = hash(snapshot)
            if (hash != prefs.getString("hash", null)) {
                write(uri, snapshot)
                check(prefs.edit().putString("hash", hash).putLong("last_write_at", System.currentTimeMillis())
                    .commit()) { "Could not record sync." }
            }
            current.value = readState("Tag list is up to date.")
            Outcome.DONE
        } catch (_: SecurityException) {
            prefs.edit().putBoolean("permission_lost", true).apply()
            current.value = readState()
            Outcome.DONE
        } catch (error: Exception) {
            if (error is CancellationException) throw error
            current.value = readState("Sync did not finish. Android will retry.")
            Outcome.RETRY
        }
    }

    private fun write(uri: Uri, snapshot: String) {
        val output = app.contentResolver.openOutputStream(uri, "wt")
            ?: throw IOException("The selected sync file could not be opened.")
        output.bufferedWriter(Charsets.UTF_8).use { it.write(snapshot) }
    }

    private fun hash(snapshot: String): String = Base64.encodeToString(
        MessageDigest.getInstance("SHA-256").digest(snapshot.toByteArray(Charsets.UTF_8)),
        Base64.NO_WRAP,
    )
}

class TagSyncJob : JobService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var running: Job? = null

    override fun onStartJob(params: JobParameters): Boolean {
        running = scope.launch {
            val sync = TagSync.get(applicationContext)
            while (true) {
                val item = params.dequeueWork() ?: break
                val result = withContext(Dispatchers.IO) { sync.flush() }
                if (result == TagSync.Outcome.RETRY) {
                    jobFinished(params, true)
                    break
                }
                params.completeWork(item)
            }
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        running?.cancel()
        return true
    }
}
