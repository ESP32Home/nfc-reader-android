package io.github.esp32home.nfcreader

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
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
                "Connected", arrival.copy(present = false), arrival.uid, null, "",
                onRetry = {}, onSelect = { _, _, _ -> }, onFile = {},
                knownTagCount = 5, scanSession = session,
            )
        }
        compose.onNodeWithText("Tag removed").assertIsDisplayed()
        compose.onNodeWithText("Last scan").assertIsDisplayed()
        compose.onNodeWithText(arrival.uid).assertIsDisplayed()
        compose.onNodeWithText("Known tags").assertIsDisplayed()
        compose.onNodeWithText("5").assertIsDisplayed()
        compose.onNodeWithText("Session taps").assertIsDisplayed()
        compose.onNodeWithText("2").assertIsDisplayed()
        compose.onNodeWithText("Session tags").assertIsDisplayed()
        compose.onNodeWithText("1").assertIsDisplayed()
    }
}
