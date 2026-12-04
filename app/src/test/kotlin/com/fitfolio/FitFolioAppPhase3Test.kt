package com.fitfolio

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.core.content.ContextCompat
import androidx.test.core.app.ApplicationProvider
import com.fitfolio.core.ml.models.MlModelsStatus
import com.fitfolio.core.ml.models.ModelKind
import com.fitfolio.core.ml.models.ModelManager
import com.fitfolio.core.ui.R as CoreUiR
import com.fitfolio.feature.onboarding.FitFolioOnboardingPreferences
import com.fitfolio.navigation.MorningFeedKey
import com.fitfolio.navigation.OnboardingKey
import com.fitfolio.navigation.StartupGateViewModel
import com.fitfolio.navigation.atelierForwardTransition
import com.fitfolio.navigation.atelierPopTransition
import com.fitfolio.navigation.resolveInitialBackStack
import com.fitfolio.widget.FitFolioWidgetReceiver
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.util.UUID

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class FitFolioAppPhase3Test {

    @Test
    fun manifestPrivacyFlagsAndGlanceWidgetReceiverAreConfiguredSafely() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val pm = context.packageManager
        val appInfo = pm.getApplicationInfo(context.packageName, 0)
        assertEquals(0, appInfo.flags and android.content.pm.ApplicationInfo.FLAG_ALLOW_BACKUP)

        val packageInfo = pm.getPackageInfo(
            context.packageName,
            PackageManager.GET_PERMISSIONS or PackageManager.GET_RECEIVERS,
        )
        val permissions = packageInfo.requestedPermissions?.toSet().orEmpty()
        assertFalse(permissions.contains(android.Manifest.permission.READ_MEDIA_IMAGES))
        assertFalse(permissions.contains(android.Manifest.permission.ACCESS_FINE_LOCATION))
        assertFalse(permissions.contains(android.Manifest.permission.RECORD_AUDIO))

        val receiverComponent = ComponentName(context, FitFolioWidgetReceiver::class.java)
        val receiverInfo = pm.getReceiverInfo(receiverComponent, PackageManager.GET_META_DATA)
        assertTrue(receiverInfo.exported)
        assertTrue(receiverInfo.metaData?.containsKey(AppWidgetManager.META_DATA_APPWIDGET_PROVIDER) == true)

        val updateResolve = pm.queryBroadcastReceivers(
            Intent(AppWidgetManager.ACTION_APPWIDGET_UPDATE).setPackage(context.packageName),
            0,
        )
        assertTrue(updateResolve.any { it.activityInfo.name == FitFolioWidgetReceiver::class.java.name })
    }

    @Test
    fun startupGateAndCalendarNavigationResourcesIntegrateWithOnboardingPreferences() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        assertEquals("Calendar", context.getString(R.string.nav_calendar))
        assertNotNull(ContextCompat.getDrawable(context, CoreUiR.drawable.ic_fitfolio_calendar))

        val onboardingPrefs = FitFolioOnboardingPreferences(context).apply { resetOnboarding() }
        val modelManager = FakeGateModelManager()
        val startupGate = StartupGateViewModel(
            modelManager = modelManager,
            onboardingPreferences = onboardingPrefs,
        )

        assertEquals(
            listOf(MorningFeedKey, OnboardingKey(startWithWelcome = true)),
            resolveInitialBackStack(
                hasCompletedOnboarding = startupGate.onboardingPreferences.hasCompletedOnboarding,
                hasCompletedModelOnboarding = startupGate.modelManager.hasCompletedModelOnboarding(),
                allFullStackReady = startupGate.modelManager.status.value.allFullStackReady,
            ),
        )

        onboardingPrefs.markOnboardingCompleted()
        assertEquals(
            listOf(MorningFeedKey, OnboardingKey(startWithAiSetup = true)),
            resolveInitialBackStack(
                hasCompletedOnboarding = startupGate.onboardingPreferences.hasCompletedOnboarding,
                hasCompletedModelOnboarding = startupGate.modelManager.hasCompletedModelOnboarding(),
                allFullStackReady = startupGate.modelManager.status.value.allFullStackReady,
            ),
        )

        modelManager.setModelOnboardingCompleted(true)
        assertEquals(
            listOf(MorningFeedKey),
            resolveInitialBackStack(
                hasCompletedOnboarding = startupGate.onboardingPreferences.hasCompletedOnboarding,
                hasCompletedModelOnboarding = startupGate.modelManager.hasCompletedModelOnboarding(),
                allFullStackReady = startupGate.modelManager.status.value.allFullStackReady,
            ),
        )
    }

    @Test
    fun editorialNavTransitionsRespectReducedMotionAndProvideActiveMotionSpecs() {
        val reducedForward = atelierForwardTransition(prefersReducedMotion = true)
        assertEquals(EnterTransition.None, reducedForward.targetContentEnter)
        assertEquals(ExitTransition.None, reducedForward.initialContentExit)

        val reducedPop = atelierPopTransition(prefersReducedMotion = true)
        assertEquals(EnterTransition.None, reducedPop.targetContentEnter)
        assertEquals(ExitTransition.None, reducedPop.initialContentExit)

        val reducedPredictivePop = atelierPopTransition(prefersReducedMotion = true, swipeEdge = 1)
        assertEquals(EnterTransition.None, reducedPredictivePop.targetContentEnter)
        assertEquals(ExitTransition.None, reducedPredictivePop.initialContentExit)

        val forward = atelierForwardTransition(prefersReducedMotion = false)
        assertNotEquals(EnterTransition.None, forward.targetContentEnter)
        assertNotEquals(ExitTransition.None, forward.initialContentExit)

        val pop = atelierPopTransition(prefersReducedMotion = false)
        assertNotEquals(EnterTransition.None, pop.targetContentEnter)
        assertNotEquals(ExitTransition.None, pop.initialContentExit)

        val rightEdgePredictivePop = atelierPopTransition(prefersReducedMotion = false, swipeEdge = 1)
        assertNotEquals(EnterTransition.None, rightEdgePredictivePop.targetContentEnter)
        assertNotEquals(ExitTransition.None, rightEdgePredictivePop.initialContentExit)
    }

    private class FakeGateModelManager : ModelManager {
        private val _status = MutableStateFlow(MlModelsStatus())
        private var modelOnboardingDone = false

        override val status: StateFlow<MlModelsStatus> = _status

        override fun refreshStatus() {}

        override fun getActiveVisionModelKind(): ModelKind = ModelKind.FASHION_SIGLIP_Q4F16

        override fun setActiveVisionModelKind(kind: ModelKind) {}

        override fun hasCompletedModelOnboarding(): Boolean = modelOnboardingDone

        override fun setModelOnboardingCompleted(completed: Boolean) {
            modelOnboardingDone = completed
        }

        override fun isModelPresentOnDisk(kind: ModelKind): Boolean = false

        override fun resolveVerifiedModelFile(kind: ModelKind, verifyChecksum: Boolean): File? = null

        override fun enqueueWifiModelDownload(
            includeOutfitSplitter: Boolean,
            visionKind: ModelKind,
        ): UUID = UUID.randomUUID()

        override fun cancelDownloads() {}

        override fun deleteDownloadedModels() {}
    }
}
