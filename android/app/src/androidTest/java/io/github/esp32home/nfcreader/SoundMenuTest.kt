package io.github.esp32home.nfcreader

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class SoundMenuTest {
    @get:Rule val compose = createComposeRule()

    @Test fun listedSamplesAndNewFileCanBeAssigned() {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val samples = ctx.assets.list("NFC-Reader")!!.toList()
        assertEquals(5, samples.size)
        var selection = ""
        compose.setContent {
            ReaderScreen("Connected", TagEvent("0012ABCD", true), "0012ABCD", null, "",
                onRetry = {}, onSelect = { _, uri, _ -> selection = uri }, onFile = {})
        }
        fun openAndFind(name: String) {
            compose.onNodeWithText("Assign sound").performClick()
            try { compose.waitUntil(8000) {
                compose.onAllNodesWithText(name).fetchSemanticsNodes().isNotEmpty()
            } } catch (e: Throwable) { throw AssertionError(compose.onAllNodes(isRoot()).onLast().printToString(), e) }
        }
        openAndFind(samples.first())
        for (name in samples) compose.onNodeWithText(name).performScrollTo().assertIsDisplayed()
        compose.onNodeWithText(samples.last()).performClick()
        val folder = File(ctx.externalMediaDirs.first(), SoundFolder.NAME)
        compose.runOnIdle { assertEquals(File(folder, samples.last()).absolutePath, android.net.Uri.parse(selection).path) }
        val extra = File.createTempFile("00-test-", ".wav", folder)
        try {
            File(folder, samples.first()).copyTo(extra, overwrite = true)
            assertEquals(true, SoundFolder.list(ctx).any { it.name == extra.name })
            openAndFind(extra.name)
            compose.onNodeWithText(extra.name).performScrollTo().performClick()
            compose.runOnIdle { assertEquals(extra.absolutePath, android.net.Uri.parse(selection).path) }
        } finally {
            extra.delete()
        }
    }
}