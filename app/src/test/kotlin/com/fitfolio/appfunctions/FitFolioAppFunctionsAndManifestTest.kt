package com.fitfolio.appfunctions

import android.app.Application
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.content.res.XmlResourceParser
import android.os.CancellationSignal
import androidx.appfunctions.AppFunctionData
import androidx.appfunctions.ExecuteAppFunctionRequest
import androidx.appfunctions.ExecuteAppFunctionResponse
import androidx.appfunctions.metadata.AppFunctionMetadata
import androidx.test.core.app.ApplicationProvider
import com.fitfolio.MainActivity
import com.fitfolio.core.model.OccasionLane
import com.fitfolio.core.model.ScoringContext
import com.fitfolio.core.model.WeatherContext
import com.fitfolio.di.AtelierAgentMorningFeedRepairProvider
import com.fitfolio.feature.morningfeed.agent.ConstraintRepairRequest
import com.fitfolio.testutil.AppAgentTestFixtures
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.util.concurrent.atomic.AtomicReference

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37], application = Application::class)
class FitFolioAppFunctionsAndManifestTest {

    @Test
    fun manifestDeclaresShareSheetFiltersAndAppFunctionServiceWithPermission() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val pm = context.packageManager

        val singleSendResolve = pm.queryIntentActivities(
            Intent(Intent.ACTION_SEND).apply {
                setPackage(context.packageName)
                type = "image/jpeg"
            },
            0,
        )
        assertTrue(singleSendResolve.any { it.activityInfo.name == MainActivity::class.java.name })

        val multiSendResolve = pm.queryIntentActivities(
            Intent(Intent.ACTION_SEND_MULTIPLE).apply {
                setPackage(context.packageName)
                type = "image/*"
            },
            0,
        )
        assertTrue(multiSendResolve.any { it.activityInfo.name == MainActivity::class.java.name })

        val mainActivityInfo = pm.getActivityInfo(
            ComponentName(context, MainActivity::class.java),
            0,
        )
        assertEquals(ActivityInfo.LAUNCH_SINGLE_TOP, mainActivityInfo.launchMode)

        val serviceComponent = ComponentName(context, FitFolioAppFunctionService::class.java)
        val serviceInfo = pm.getServiceInfo(serviceComponent, PackageManager.GET_META_DATA)
        assertTrue(serviceInfo.exported)
        assertEquals("android.permission.BIND_APP_FUNCTION_SERVICE", serviceInfo.permission)

        val appFunctionServiceResolve = pm.queryIntentServices(
            Intent("android.app.appfunctions.AppFunctionService").setPackage(context.packageName),
            PackageManager.GET_META_DATA,
        )
        assertTrue(appFunctionServiceResolve.any { it.serviceInfo.name == FitFolioAppFunctionService::class.java.name })

        val manifestProperties = readManifestPropertyValues(context)
        assertEquals("fitfolio_app_functions.xml", manifestProperties["android.app.appfunctions.v2"])
        assertEquals("app_functions_schema.xsd", manifestProperties["android.app.appfunctions.schema"])
        assertTrue(manifestProperties.containsKey("android.app.appfunctions.app_metadata"))
        val appMetaXml = context.resources.getXml(com.fitfolio.R.xml.app_metadata)
        assertNotNull(appMetaXml)

        val xmlStream = requireNotNull(
            this::class.java.classLoader?.getResourceAsStream("assets/fitfolio_app_functions.xml"),
        ) { "Expected KSP-generated assets/fitfolio_app_functions.xml on classpath" }
        val xmlText = xmlStream.bufferedReader().use { it.readText() }
        assertTrue(xmlText.contains(FitFolioAppFunctionService.FUNCTION_ID_REPAIR_OUTFIT_PLAN))
        assertTrue(xmlText.contains(FitFolioAppFunctionService.FUNCTION_ID_AUDIT_LAUNDRY_BOTTLENECK))
        assertTrue(xmlText.contains(FitFolioAppFunctionService.FUNCTION_ID_INSPECT_TODAY_WEATHER_SHIFT))
        assertTrue(xmlText.contains(FitFolioAppFunctionService.FUNCTION_ID_PLAN_CAPSULE_AUDIT))
        assertTrue(xmlText.contains(FitFolioAppFunctionService.FUNCTION_ID_BUILD_DORMANT_CHALLENGE_PLAN))
        assertTrue(xmlText.contains(FitFolioAppFunctionService.FUNCTION_ID_RUN_QUICK_CLOSET_QUERY))
    }

    @Test
    fun appFunctionInventoryDiscoversAllFunctionsAndServiceDelegatesWithZeroDbWrites() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val repo = AppAgentTestFixtures.createSeededRepo()
        val agent = AppAgentTestFixtures.createOfflineAgent(context, repo)

        val controller = Robolectric.buildService(FitFolioAppFunctionService::class.java)
        val service = controller.get()
        val inventory = service.resolveInventory()
        val metadataMap = inventory.functionIdToMetadataMap

        assertTrue(metadataMap.containsKey(FitFolioAppFunctionService.FUNCTION_ID_REPAIR_OUTFIT_PLAN))
        assertTrue(metadataMap.containsKey(FitFolioAppFunctionService.FUNCTION_ID_AUDIT_LAUNDRY_BOTTLENECK))
        assertTrue(metadataMap.containsKey(FitFolioAppFunctionService.FUNCTION_ID_INSPECT_TODAY_WEATHER_SHIFT))
        assertTrue(metadataMap.containsKey(FitFolioAppFunctionService.FUNCTION_ID_PLAN_CAPSULE_AUDIT))
        assertTrue(metadataMap.containsKey(FitFolioAppFunctionService.FUNCTION_ID_BUILD_DORMANT_CHALLENGE_PLAN))
        assertTrue(metadataMap.containsKey(FitFolioAppFunctionService.FUNCTION_ID_RUN_QUICK_CLOSET_QUERY))

        service.atelierAgent = agent
        // Skip Hilt ServiceComponentManager hook while running full onCreate() dispatcher setup.
        val injectedField = Hilt_BaseFitFolioAppFunctionService::class.java.getDeclaredField("injected")
        injectedField.isAccessible = true
        injectedField.setBoolean(service, true)
        controller.create()

        try {
            val repairCompileMeta = metadataMap.getValue(FitFolioAppFunctionService.FUNCTION_ID_REPAIR_OUTFIT_PLAN)
            val repairMeta = AppFunctionMetadata(
                id = repairCompileMeta.id,
                packageName = context.packageName,
                isEnabled = true,
                schema = repairCompileMeta.schema,
                parameters = repairCompileMeta.parameters,
                response = repairCompileMeta.response,
                components = inventory.componentsMetadata,
                description = repairCompileMeta.description,
                deprecation = repairCompileMeta.deprecation,
            )
            val repairParams = AppFunctionData.Builder(
                repairMeta.parameters,
                inventory.componentsMetadata,
            )
                .setString("query", "college rain no sneakers")
                .setStringList("excludeGarmentIds", emptyList())
                .setStringList("lockGarmentIds", emptyList())
                .build()
            val repairResponse = executeOnService(
                service = service,
                request = ExecuteAppFunctionRequest(
                    targetPackageName = context.packageName,
                    functionIdentifier = repairCompileMeta.id,
                    functionParameters = repairParams,
                ),
                metadata = repairMeta,
            )
            assertTrue(repairResponse is ExecuteAppFunctionResponse.Success)
            val repairData = (repairResponse as ExecuteAppFunctionResponse.Success)
                .returnValue
                .getAppFunctionData(ExecuteAppFunctionResponse.Success.PROPERTY_RETURN_VALUE)
            assertNotNull(repairData)
            val repairDto = repairData!!.deserialize(AppFunctionOutfitRepairResult::class.java)
            assertTrue(repairDto.hasProposal)
            assertTrue(repairDto.requiresConfirmation)
            assertFalse(repairDto.garmentIds.contains("shoe_sneakers"))
            assertFalse(repairDto.garmentIds.contains("shoe_suede"))

            val laundryCompileMeta = metadataMap.getValue(FitFolioAppFunctionService.FUNCTION_ID_AUDIT_LAUNDRY_BOTTLENECK)
            val laundryMeta = AppFunctionMetadata(
                id = laundryCompileMeta.id,
                packageName = context.packageName,
                isEnabled = true,
                schema = laundryCompileMeta.schema,
                parameters = laundryCompileMeta.parameters,
                response = laundryCompileMeta.response,
                components = inventory.componentsMetadata,
                description = laundryCompileMeta.description,
                deprecation = laundryCompileMeta.deprecation,
            )
            val laundryParams = AppFunctionData.Builder(
                laundryMeta.parameters,
                inventory.componentsMetadata,
            ).build()
            val laundryResponse = executeOnService(
                service = service,
                request = ExecuteAppFunctionRequest(
                    targetPackageName = context.packageName,
                    functionIdentifier = laundryCompileMeta.id,
                    functionParameters = laundryParams,
                ),
                metadata = laundryMeta,
            )
            assertTrue(laundryResponse is ExecuteAppFunctionResponse.Success)
            val laundryDto = (laundryResponse as ExecuteAppFunctionResponse.Success)
                .returnValue
                .getAppFunctionData(ExecuteAppFunctionResponse.Success.PROPERTY_RETURN_VALUE)!!
                .deserialize(AppFunctionLaundryAuditResult::class.java)
            assertTrue(laundryDto.requiresConfirmation)
            assertTrue(laundryDto.recommendedGarmentIds.contains("top_chambray_wash"))

            val quickCompileMeta = metadataMap.getValue(FitFolioAppFunctionService.FUNCTION_ID_RUN_QUICK_CLOSET_QUERY)
            val quickMeta = AppFunctionMetadata(
                id = quickCompileMeta.id,
                packageName = context.packageName,
                isEnabled = true,
                schema = quickCompileMeta.schema,
                parameters = quickCompileMeta.parameters,
                response = quickCompileMeta.response,
                components = inventory.componentsMetadata,
                description = quickCompileMeta.description,
                deprecation = quickCompileMeta.deprecation,
            )
            val quickParams = AppFunctionData.Builder(
                quickMeta.parameters,
                inventory.componentsMetadata,
            )
                .setString("query", "pack 3 days Tokyo")
                .build()
            val quickResponse = executeOnService(
                service = service,
                request = ExecuteAppFunctionRequest(
                    targetPackageName = context.packageName,
                    functionIdentifier = quickCompileMeta.id,
                    functionParameters = quickParams,
                ),
                metadata = quickMeta,
            )
            assertTrue(quickResponse is ExecuteAppFunctionResponse.Success)
            val quickDto = (quickResponse as ExecuteAppFunctionResponse.Success)
                .returnValue
                .getAppFunctionData(ExecuteAppFunctionResponse.Success.PROPERTY_RETURN_VALUE)!!
                .deserialize(AppFunctionQuickQueryResult::class.java)
            assertEquals("CAPSULE_AUDIT", quickDto.intent)
            assertTrue(quickDto.requiresConfirmation)

            assertEquals(0, repo.writeCallCount.get())
        } finally {
            controller.destroy()
        }
    }

    @Test
    fun morningFeedConstraintRepairProviderDelegatesToAtelierAgentWithZeroDbWrites() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val repo = AppAgentTestFixtures.createSeededRepo()
        val agent = AppAgentTestFixtures.createOfflineAgent(context, repo)
        val provider = AtelierAgentMorningFeedRepairProvider(atelierAgent = agent)

        assertTrue(provider.isAvailable())
        val plan = provider.repairOutfit(
            ConstraintRepairRequest(
                prompt = "college rain no sneakers",
                baseOutfit = null,
                closet = repo.garments,
                context = ScoringContext(
                    lane = OccasionLane.COLLEGE,
                    weather = WeatherContext(tempC = 20.0, precipProb = 85.0),
                    nowEpochMs = AppAgentTestFixtures.fixedNowMs,
                ),
            ),
        )

        assertNotNull(plan)
        assertTrue(plan!!.usedExternalAgent)
        assertTrue(plan.proposal.requiresConfirmation)
        assertNotNull(plan.proposal.candidateOutfit)
        assertFalse(plan.proposal.candidateOutfit!!.footwear.rainSensitive)
        assertEquals(0, repo.writeCallCount.get())
    }

    private fun readManifestPropertyValues(context: Context): Map<String, String> {
        val out = LinkedHashMap<String, String>()
        val parser = context.assets.openXmlResourceParser("AndroidManifest.xml")
        parser.use { xml ->
            var eventType = xml.eventType
            val androidNs = "http://schemas.android.com/apk/res/android"
            while (eventType != XmlResourceParser.END_DOCUMENT) {
                if (eventType == XmlResourceParser.START_TAG && xml.name == "property") {
                    val propName = xml.getAttributeValue(androidNs, "name")
                    val propValue = xml.getAttributeValue(androidNs, "value")
                        ?: xml.getAttributeValue(androidNs, "resource")
                        ?: ""
                    if (!propName.isNullOrBlank()) {
                        out[propName] = propValue
                    }
                }
                eventType = xml.next()
            }
        }
        return out
    }

    private suspend fun executeOnService(
        service: FitFolioAppFunctionService,
        request: ExecuteAppFunctionRequest,
        metadata: AppFunctionMetadata,
    ): ExecuteAppFunctionResponse {
        val resultRef = AtomicReference<ExecuteAppFunctionResponse?>(null)
        service.onExecuteFunction(
            request = request,
            metadata = metadata,
            cancellationSignal = CancellationSignal(),
            callback = { response -> resultRef.set(response) },
        )
        repeat(100) {
            Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            val current = resultRef.get()
            if (current != null) return current
            delay(10)
        }
        error("Timed out awaiting FitFolioAppFunctionService response for ${request.functionIdentifier}")
    }
}
