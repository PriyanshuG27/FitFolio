package com.fitfolio.feature.onboarding

import android.net.Uri
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.fitfolio.core.ml.face.FaceScanOutcome
import com.fitfolio.core.model.ColorBucket
import com.fitfolio.core.model.FaceColorModifierGenerator
import com.fitfolio.core.model.FaceUndertoneProfile
import com.fitfolio.core.model.SkinDepth
import com.fitfolio.core.model.Undertone
import com.fitfolio.core.model.ValueContrast
import com.fitfolio.core.ui.theme.FitFolioTheme
import org.junit.Assert.assertNotNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h1200dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class OnboardingScreenTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun onboardingScreenShowsPrivacyNoticeTraitsAndCalibrationChips() {
        val repo = FakeOnboardingRepository()
        val gateway = FakeFaceScanGateway()
        val modelManager = FakeFaceModelManager(faceReady = true)
        val vm = OnboardingViewModel(repo, gateway, modelManager)

        val profile = FaceUndertoneProfile(
            skinDepth = SkinDepth.LIGHT,
            undertone = Undertone.COOL,
            valueContrast = ValueContrast.HIGH,
        )
        gateway.immediateOutcome = FaceScanOutcome.Success(
            profile = profile,
            colorProfiles = FaceColorModifierGenerator.generateColorProfiles(profile),
        )

        composeRule.setContent {
            val state by vm.uiState.collectAsState()
            FitFolioTheme(darkTheme = false) {
                OnboardingScreen(
                    uiState = state,
                    onBackClick = {},
                    onDoneClick = {},
                    onSelectStep = vm::selectStep,
                    onRequestCameraPermission = {},
                    onOpenAppSettings = {},
                    onPickFromGallery = {},
                    onCapturePhoto = {},
                    onDownloadFaceModel = vm::downloadFaceLandmarkerOnWifi,
                    onRescan = vm::rescanFace,
                    onSetColorOverride = vm::setUserColorOverride,
                    onResetProfiles = vm::resetAllProfiles,
                    onDismissBanner = vm::dismissBanner,
                )
            }
        }

        composeRule.onAllNodesWithText("Processed 100% locally — photo never saved").onFirst().assertIsDisplayed()
        composeRule.onNodeWithText("Daylight Face Undertone Scan").assertIsDisplayed()

        // Simulate selfie selection -> result view
        composeRule.runOnUiThread {
            vm.onSelfieSelected(Uri.parse("content://picker/daylight_selfie"))
        }
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithText("Derived Face Traits").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("Undertone: Cool").assertIsDisplayed()
        composeRule.onNodeWithText("2-Min Calibration").performScrollTo().performClick()

        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithText("+1 Flatters me").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onAllNodesWithText("+1 Flatters me").onFirst().performScrollTo().performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            vm.uiState.value.overrideCount >= 1
        }
        assertNotNull(vm.uiState.value.colorProfilesByBucket[ColorBucket.WHITE])
    }
}
