package com.musichub.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.runDesktopComposeUiTest
import org.junit.Assert.assertEquals
import org.junit.Test

@OptIn(ExperimentalTestApi::class)
class FullPlayerVolumeTest {
    @Test fun `volume slider and mute update and restore the volume`() = runDesktopComposeUiTest {
        var volume by mutableIntStateOf(80)
        setContent { MaterialTheme { FullPlayerVolumeControl(volume) { volume = it } } }
        onNodeWithContentDescription("Громкость большого плеера").performSemanticsAction(SemanticsActions.SetProgress) { it(0.35f) }
        onNodeWithText("35%").assertIsDisplayed()
        assertEquals(35, volume)
        onNodeWithContentDescription("Выключить звук").performClick()
        onNodeWithText("0%").assertIsDisplayed()
        onNodeWithContentDescription("Включить звук").performClick()
        onNodeWithText("35%").assertIsDisplayed()
    }
}
