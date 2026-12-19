package io.github.esp32home.nfcreader

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.net.Uri
import java.io.IOException
import java.time.Instant
import java.util.UUID
import java.util.concurrent.Executors
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

internal data class SeenTag(val uid: String, val firstSeenAt: Long, val lastSeenAt: Long)

internal class TagDatabase(context: Context, name: String = "tag-register.db") :
    SQLiteOpenHelper(context, name, null, 1) {

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE tags (uid TEXT PRIMARY KEY NOT NULL, first_seen INTEGER NOT NULL, last_seen INTEGER NOT NULL)"
        )
        db.execSQL("CREATE TABLE installation (id TEXT NOT NULL)")
        db.execSQL("INSERT INTO installation (id) VALUES (?)", arrayOf(UUID.randomUUID().toString()))
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        error("Unsupported tag database upgrade from $oldVersion to $newVersion")
    }

    fun record(uid: String, timestamp: Long) {
        writableDatabase.execSQL(
            """
            INSERT INTO tags (uid, first_seen, last_seen) VALUES (?, ?, ?)
            ON CONFLICT(uid) DO UPDATE SET
                first_seen = MIN(first_seen, excluded.first_seen),
                last_seen = MAX(last_seen, excluded.last_seen)
            """.trimIndent(),
            arrayOf<Any>(uid, timestamp, timestamp),
        )
    }

    fun tags(): List<SeenTag> = readableDatabase.rawQuery(
        "SELECT uid, first_seen, last_seen FROM tags ORDER BY last_seen DESC, uid", null
    ).use { cursor ->
        buildList {
            while (cursor.moveToNext()) {
                add(SeenTag(cursor.getString(0), cursor.getLong(1), cursor.getLong(2)))
            }
        }
    }

    fun installationId(): String = readableDatabase.rawQuery("SELECT id FROM installation", null).use {
        check(it.moveToFirst()) { "Tag register has no installation ID" }
        it.getString(0)
    }

    fun snapshot(): JSONObject = JSONObject()
        .put("schema_version", 1)
        .put("installation_id", installationId())
        .put("tags", JSONArray().apply {
            for (tag in tags()) {
                put(JSONObject()
                    .put("uid", tag.uid)
                    .put("first_seen_at", Instant.ofEpochMilli(tag.firstSeenAt).toString())
                    .put("last_seen_at", Instant.ofEpochMilli(tag.lastSeenAt).toString()))
            }
        })
}

internal class TagHistory private constructor(private val app: Context) {
    companion object {
        private var instance: TagHistory? = null

        @Synchronized
        fun get(context: Context): TagHistory =
            instance ?: TagHistory(context.applicationContext).also { instance = it }
    }

    data class State(val tags: List<SeenTag> = emptyList(), val loading: Boolean = true, val error: String? = null)

    private val worker = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
    private val scope = CoroutineScope(SupervisorJob() + worker)
    private val database = TagDatabase(app)
    private val current = MutableStateFlow(State())
    val state: StateFlow<State> = current

    init {
        refresh()
    }

    fun refresh() = update { }

    fun record(uid: String, timestamp: Long = System.currentTimeMillis()) =
        update {
            database.record(uid, timestamp)
            TagSync.get(app).enqueue()
        }

    private fun update(operation: () -> Unit) {
        scope.launch {
            try {
                operation()
                current.value = State(database.tags(), loading = false)
            } catch (_: Exception) {
                current.value = current.value.copy(loading = false, error = "Could not update the tag register.")
            }
        }
    }

    fun exportName(): String {
        val phone = LibrarySettings.read(app)?.phone ?: "phone"
        return "export-${phone}-${System.currentTimeMillis()}.json"
    }

    suspend fun snapshotText(phone: String): String = withContext(worker) { snapshot(phone).toString() }

    private fun snapshot(phone: String): JSONObject = database.snapshot().apply {
        remove("installation_id")
        put("phone", phone)
    }

    suspend fun exportTo(uri: Uri) = withContext(worker) {
        val json = snapshot(LibrarySettings.read(app)?.phone ?: "phone").toString(2) + "\n"
        val output = app.contentResolver.openOutputStream(uri, "wt")
            ?: throw IOException("The selected destination could not be opened.")
        output.bufferedWriter(Charsets.UTF_8).use { it.write(json) }
    }
}
