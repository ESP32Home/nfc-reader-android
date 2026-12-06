package io.github.esp32home.nfcreader

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import org.junit.Rule
import org.junit.Test

class ScanStatusTest {
    @get:Rule val compose = createComposeRule()

    @Test fun lastArrivalAndCountersStayVisibleAfterRemoval() {
        val arrival = TagEvent("00010203040506070809", true)
        val session = ScanSession().update(arrival).update(arrival.copy(present = false)).update(arrival)
        compose.setContent {
            ReaderScreen(
                "Connected", arrival.copy(present = false), arrival.uid, "Sticker Two", "",
                onRetry = {},
                knownTagCount = 5, scanSession = session,
            )
        }
        compose.onNodeWithText("Sticker Two").assertIsDisplayed()
        compose.onNodeWithText("Last scan").assertIsDisplayed()
        compose.onNodeWithText(arrival.uid).assertIsDisplayed()
        compose.onNodeWithText("Known tags").assertIsDisplayed()
        compose.onNodeWithText("5").assertIsDisplayed()
        compose.onNodeWithText("Session taps").assertIsDisplayed()
        compose.onNodeWithText("2").assertIsDisplayed()
        compose.onNodeWithText("Session tags").assertIsDisplayed()
        compose.onNodeWithText("1").assertIsDisplayed()
    }
    @Test fun pollingKeepsManualSyncVisible() {
        val sync = mutableStateOf(PlaybackSync.State(active = null, connected = true))
        compose.setContent { PlaybackPanel(sync.value, onChoose = {}, onSync = {}) }
        compose.onNodeWithText("Sync playback now").assertIsEnabled().assertIsDisplayed()
        compose.runOnIdle { sync.value = sync.value.copy(lastCheck = java.time.Instant.now()) }
        compose.onNodeWithText("Sync playback now").assertIsEnabled().assertIsDisplayed()
        compose.onNodeWithText("Last checked", substring = true).assertDoesNotExist()
    }
    @Test fun trackCardShowsItsOwnTitleAndArtwork() {
        val context = androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().targetContext
        val artwork = java.io.File.createTempFile("track-", ".png", context.cacheDir)
        try {
            artwork.outputStream().use {
                android.graphics.Bitmap.createBitmap(8, 8, android.graphics.Bitmap.Config.ARGB_8888)
                    .compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it)
            }
            val track = TrackPlayback(PlaybackSource("Night owl", artwork, artwork), TrackPhase.PLAYING)
            compose.setContent {
                ReaderScreen("Bluetooth connected", TagEvent("0012ABCD", true), "0012ABCD",
                    "Sticker Two", "", onRetry = {}, track = track, assigned = true)
            }
            compose.onNodeWithText("Sticker Two").assertIsDisplayed()
            compose.onNodeWithText("Now playing").assertIsDisplayed()
            compose.onNodeWithText("Night owl").assertIsDisplayed()
            compose.waitUntil(5_000) {
                compose.onAllNodesWithContentDescription("Artwork for Night owl").fetchSemanticsNodes().isNotEmpty()
            }
            compose.onNodeWithContentDescription("Artwork for Night owl").assertIsDisplayed()
        } finally {
            artwork.delete()
        }
    }
}
