package io.github.esp32home.nfcreader

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.util.UUID
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class TagDatabaseTest {
    @Test
    fun observationsSurviveReopenAndExportWithLeadingZeros() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "test-tags-${UUID.randomUUID()}.db"
        try {
            val installationId = TagDatabase(context, name).use { database ->
                assertEquals(0, database.snapshot().getJSONArray("tags").length())
                database.record("0012ABCD", 2_000)
                database.record("0012ABCD", 4_000)
                database.record("0012ABCD", 1_000)
                database.record("00000000", 3_000)
                database.installationId()
            }
            TagDatabase(context, name).use { database ->
                assertEquals(SeenTag("0012ABCD", 1_000, 4_000), database.tags().first())
                val snapshot = database.snapshot()
                assertEquals(1, snapshot.getInt("schema_version"))
                assertEquals(installationId, snapshot.getString("installation_id"))
                val tags = snapshot.getJSONArray("tags")
                assertEquals(2, tags.length())
                assertEquals("0012ABCD", tags.getJSONObject(0).getString("uid"))
                assertEquals("1970-01-01T00:00:01Z", tags.getJSONObject(0).getString("first_seen_at"))
                assertEquals("1970-01-01T00:00:04Z", tags.getJSONObject(0).getString("last_seen_at"))
            }
        } finally {
            context.deleteDatabase(name)
        }
    }
}
