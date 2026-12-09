package com.fitfolio.core.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.fitfolio.core.ui.components.AtelierSpeechEngineKind
import com.fitfolio.core.ui.components.AtelierSpeechInputBar
import com.fitfolio.core.ui.components.AtelierSpeechStatus
import com.fitfolio.core.ui.theme.FitFolioTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h1200dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AtelierSpeechInputBarTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun speechInputBarTransitionsThroughIdleListeningFinalAndErrorStates() {
        var status by mutableStateOf(
            AtelierSpeechStatus(
                engine = AtelierSpeechEngineKind.GENAI_AICORE,
                isListening = false,
            ),
        )
        var available by mutableStateOf(true)
        var toggleCalls = 0
        var appliedTranscript: String? = null
        var clearCalls = 0

        composeRule.setContent {
            FitFolioTheme(darkTheme = false) {
                AtelierSpeechInputBar(
                    status = status,
                    isAvailable = available,
                    onToggleListening = { toggleCalls++ },
                    onApplyTranscript = { appliedTranscript = it },
                    onClearTranscript = {
                        clearCalls++
                        status = status.copy(partialTranscript = "", finalTranscript = null)
                    },
                )
            }
        }

        // Idle state
        composeRule.onNodeWithText("VOICE NOTE · AICORE SPEECH").assertIsDisplayed()
        composeRule.onNodeWithTag("atelier_speech_mic_button")
            .assertIsEnabled()
            .assertIsNotSelected()
            .performClick()
        assertEquals(1, toggleCalls)

        // Listening state with live partial transcript (pulse border active only while listening)
        composeRule.runOnIdle {
            status = AtelierSpeechStatus(
                engine = AtelierSpeechEngineKind.MOONSHINE_TINY,
                isListening = true,
                partialTranscript = "Navy linen overshirt",
            )
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("LISTENING · MOONSHINE OFFLINE").assertIsDisplayed()
        composeRule.onNodeWithText("Navy linen overshirt").assertIsDisplayed()
        composeRule.onNodeWithTag("atelier_speech_mic_button").assertIsSelected().performClick()
        assertEquals(2, toggleCalls)

        // Final transcript state with Apply & Clear actions
        composeRule.runOnIdle {
            status = AtelierSpeechStatus(
                engine = AtelierSpeechEngineKind.MOONSHINE_TINY,
                isListening = false,
                partialTranscript = "",
                finalTranscript = "Navy Linen Overshirt",
            )
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("VOICE NOTE · MOONSHINE OFFLINE").assertIsDisplayed()
        composeRule.onNodeWithText("Navy Linen Overshirt").assertIsDisplayed()
        composeRule.onNodeWithTag("atelier_speech_apply_button").performClick()
        assertEquals("Navy Linen Overshirt", appliedTranscript)

        composeRule.onNodeWithTag("atelier_speech_clear_button").performClick()
        assertEquals(1, clearCalls)

        // Error & unavailable state disables mic button cleanly
        composeRule.runOnIdle {
            available = false
            status = AtelierSpeechStatus(
                engine = AtelierSpeechEngineKind.UNAVAILABLE,
                isListening = false,
                errorMessage = "Speech recognition requires microphone access",
            )
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Speech recognition requires microphone access").assertIsDisplayed()
        composeRule.onNodeWithTag("atelier_speech_mic_button").assertIsNotEnabled()
    }
}
