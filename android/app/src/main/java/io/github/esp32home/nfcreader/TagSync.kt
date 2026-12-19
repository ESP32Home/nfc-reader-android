package io.github.esp32home.nfcreader

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.app.job.JobWorkItem
import android.content.ComponentName
import android.content.Context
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
        private var instance: TagSync? = null

        @Synchronized
        fun get(context: Context): TagSync =
            instance ?: TagSync(context.applicationContext).also { instance = it }
    }

    data class State(val connected: Boolean, val lastWriteAt: Long, val message: String)
    enum class Outcome { DONE, RETRY }

    private val prefs = app.getSharedPreferences("library_observations", Context.MODE_PRIVATE)
    private val scheduler = requireNotNull(app.getSystemService(JobScheduler::class.java))
    private val job = JobInfo.Builder(JOB_ID, ComponentName(app, TagSyncJob::class.java))
        .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
        .setPersisted(true)
        .build()
    private val writeLock = Mutex()
    private val current = MutableStateFlow(readState())
    val state: StateFlow<State> = current

    private fun readState(message: String? = null): State {
        val settings = LibrarySettings.read(app)
        val acknowledged = prefs.getString("destination", null) == settings?.server
        return State(settings != null, if (acknowledged) prefs.getLong("last_write_at", 0) else 0,
            message ?: if (settings == null) "Set up Media Library sync to upload scans."
            else "Automatic tag sync is on for ${settings.phone}.")
    }

    fun enqueue() {
        if (LibrarySettings.read(app) == null) {
            current.value = readState()
            return
        }
        val scheduled = runCatching { scheduler.enqueue(job, JobWorkItem.Builder().build()) }.getOrDefault(JobScheduler.RESULT_FAILURE)
        current.value = readState(
            if (scheduled == JobScheduler.RESULT_SUCCESS) "Sync queued."
            else "Could not schedule sync. Tap Sync now to retry."
        )
    }

    suspend fun flush(): Outcome = writeLock.withLock {
        val settings = LibrarySettings.read(app) ?: return@withLock Outcome.DONE
        try {
            val payload = TagHistory.get(app).snapshotText(settings.phone).toByteArray(Charsets.UTF_8)
            val hash = sha256(payload)
            if (prefs.getString("destination", null) != settings.server || prefs.getString("hash", null) != hash) {
                settings.request("observations", body = payload) { }
                check(prefs.edit().putString("destination", settings.server).putString("hash", hash)
                    .putLong("last_write_at", System.currentTimeMillis()).commit()) { "Could not record sync." }
            }
            current.value = readState("Tag list is up to date.")
            Outcome.DONE
        } catch (error: Exception) {
            if (error is CancellationException) throw error
            current.value = readState("Tag sync did not finish. Android will retry.")
            Outcome.RETRY
        }
    }
}

class TagSyncJob : JobService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var running: Job? = null

    override fun onStartJob(params: JobParameters): Boolean {
        running = scope.launch {
            val sync = TagSync.get(applicationContext)
            while (true) {
                // JobScheduler marks a job complete when dequeueWork returns null.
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
