package com.fitfolio.navigation

import android.app.Application
import android.content.Context
import androidx.compose.material3.Text
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.test.core.app.ApplicationProvider
import com.fitfolio.core.ml.agent.AtelierAgent
import com.fitfolio.core.ml.agent.AtelierCommandIntent
import com.fitfolio.core.ml.agent.AtelierCommandResponse
import com.fitfolio.core.ml.agent.AgentStrategyTrace
import com.fitfolio.core.ml.agent.AtelierCopySanitizer
import com.fitfolio.core.model.AgentDiffMutation
import com.fitfolio.core.model.GarmentSlot
import com.fitfolio.core.ui.theme.FitFolioTheme
import com.fitfolio.testutil.AppAgentTestFixtures
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h1200dp-xhdpi", application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class DockAgentCommandStripTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun longPressCommandStripSubmitsOutfitRepairWithHairlineDiffAndExplicitStudioConfirm() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val repo = AppAgentTestFixtures.createSeededRepo()
        val agent = AppAgentTestFixtures.createOfflineAgent(context, repo)
        val viewModel = DockAgentCommandViewModel(
            atelierAgent = agent,
            wardrobeRepository = repo,
        )
        val backStack = mutableStateListOf<NavKey>(MorningFeedKey)

        setNavShellWithAgent(backStack, viewModel)

        composeRule.onNodeWithTag("dock_add_garment_orb").performTouchInput { longClick() }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("dock_command_strip").assertIsDisplayed()

        composeRule.onNodeWithTag("dock_command_input").performTextInput("college rain no sneakers")
        composeRule.onNodeWithTag("dock_command_submit").performClick()

        composeRule.waitUntil(timeoutMillis = 5_000) {
            !viewModel.uiState.value.isLoading && viewModel.uiState.value.response != null
        }
        composeRule.waitForIdle()

        // Zero silent DB writes before confirmation
        assertEquals(0, repo.writeCallCount.get())

        val state = viewModel.uiState.value
        assertFalse(AtelierCopySanitizer.containsBannedCopy(state.sanitizedHeadline))
        assertFalse(AtelierCopySanitizer.containsBannedCopy(state.sanitizedSummary))
        assertTrue(state.actionKind is DockCommandConfirmAction.ApplyOutfitInStudio)

        composeRule.onNodeWithTag("dock_command_agent_proposal").assertIsDisplayed()
        composeRule.onNodeWithTag("dock_command_agent_top_divider").assertIsDisplayed()
        composeRule.onNodeWithTag("dock_command_agent_headline").assertIsDisplayed()
        composeRule.onNodeWithTag("dock_command_agent_summary").assertIsDisplayed()
        if (state.diffRows.isNotEmpty()) {
            composeRule.onNodeWithTag("dock_command_agent_diff_divider_0").assertIsDisplayed()
            composeRule.onNodeWithTag("dock_command_agent_diff_row_0").assertIsDisplayed()
        }
        composeRule.onNodeWithText("Apply in Studio").assertIsDisplayed()

        // Still on MorningFeed until explicit confirm tap
        assertEquals(MorningFeedKey, backStack.lastOrNull())

        composeRule.onNodeWithTag("dock_command_agent_confirm").performClick()
        composeRule.waitForIdle()

        assertTrue(backStack.lastOrNull() is MannequinStudioKey)
        assertEquals(0, repo.writeCallCount.get())
    }

    @Test
    fun longPressCommandStripLaundryUnblockRequiresExplicitMarkCleanTapBeforeDbWrite() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val repo = AppAgentTestFixtures.createSeededRepo()
        val agent = AppAgentTestFixtures.createOfflineAgent(context, repo)
        val viewModel = DockAgentCommandViewModel(
            atelierAgent = agent,
            wardrobeRepository = repo,
        )
        val backStack = mutableStateListOf<NavKey>(MorningFeedKey)

        setNavShellWithAgent(backStack, viewModel)

        composeRule.onNodeWithTag("dock_add_garment_orb").performTouchInput { longClick() }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("dock_command_input").performTextInput("unblock laundry")
        composeRule.onNodeWithTag("dock_command_submit").performClick()

        composeRule.waitUntil(timeoutMillis = 5_000) {
            !viewModel.uiState.value.isLoading && viewModel.uiState.value.response != null
        }
        composeRule.waitForIdle()

        val proposed = viewModel.uiState.value
        assertEquals(AtelierCommandIntent.LAUNDRY_UNBLOCK, proposed.response?.intent)
        assertTrue(proposed.actionKind is DockCommandConfirmAction.MarkLaundryClean)
        assertEquals(0, repo.writeCallCount.get())
        assertTrue(repo.markedCleanIds.isEmpty())

        composeRule.onNodeWithTag("dock_command_agent_proposal").assertIsDisplayed()
        composeRule.onNodeWithTag("dock_command_agent_confirm").assertIsDisplayed()
        assertEquals("Mark Clean", proposed.actionLabel)

        // Explicit confirm triggers WardrobeRepository.markCleanNow
        composeRule.onNodeWithTag("dock_command_agent_confirm").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) {
            repo.markedCleanIds.isNotEmpty() && viewModel.uiState.value.statusNotice != null
        }
        composeRule.waitForIdle()

        assertTrue(repo.markedCleanIds.contains("top_chambray_wash"))
        assertEquals(1, repo.writeCallCount.get())
        composeRule.onNodeWithTag("dock_command_agent_status").assertIsDisplayed()
    }

    @Test
    fun longPressCommandStripCapsuleAuditNavigatesToPackingOnConfirm() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val repo = AppAgentTestFixtures.createSeededRepo()
        val agent = AppAgentTestFixtures.createOfflineAgent(context, repo)
        val viewModel = DockAgentCommandViewModel(
            atelierAgent = agent,
            wardrobeRepository = repo,
        )
        val backStack = mutableStateListOf<NavKey>(MorningFeedKey)

        setNavShellWithAgent(backStack, viewModel)

        composeRule.onNodeWithTag("dock_add_garment_orb").performTouchInput { longClick() }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("dock_command_input").performTextInput("pack 3 days Tokyo")
        composeRule.onNodeWithTag("dock_command_submit").performClick()

        composeRule.waitUntil(timeoutMillis = 5_000) {
            !viewModel.uiState.value.isLoading && viewModel.uiState.value.response != null
        }
        composeRule.waitForIdle()

        assertEquals(AtelierCommandIntent.CAPSULE_AUDIT, viewModel.uiState.value.response?.intent)
        assertEquals(DockCommandConfirmAction.OpenPacking, viewModel.uiState.value.actionKind)
        composeRule.onNodeWithText("Open Packing").assertIsDisplayed()
        assertEquals(0, repo.writeCallCount.get())

        composeRule.onNodeWithTag("dock_command_agent_confirm").performClick()
        composeRule.waitForIdle()

        assertEquals(PackingKey, backStack.lastOrNull())
    }

    @Test
    fun uiMapperSanitizesBannedCopyAndMapsClosetActionCleanly() = runTest {
        val response = AtelierCommandResponse(
            intent = AtelierCommandIntent.STORE_CRITIC,
            headline = "Curated Magic Closet Check",
            summary = "Sparkles ✨ curated wardrobe intelligence at $0 cost.",
            diffMutations = listOf(
                AgentDiffMutation(
                    actionLabel = "Curated Footwear Swap",
                    slot = GarmentSlot.FOOTWEAR,
                    previousLabel = "Old Sneakers",
                    nextLabel = "Magic Loafers",
                    scoreDelta = 3.5,
                    reason = "Curated dry leather upgrade",
                ),
            ),
            trace = AgentStrategyTrace(
                strategyName = "TestStrategy",
                executedNodes = listOf("Plan"),
                turnsUsed = 1,
                toolCallsUsed = 0,
                usedLlm = false,
            ),
        )

        val mapped = mapAtelierCommandResponseToUiState("check shoes", response)
        assertFalse(AtelierCopySanitizer.containsBannedCopy(mapped.sanitizedHeadline))
        assertFalse(AtelierCopySanitizer.containsBannedCopy(mapped.sanitizedSummary))
        assertFalse(AtelierCopySanitizer.containsBannedCopy(mapped.diffRows.first().actionLabel))
        assertFalse(AtelierCopySanitizer.containsBannedCopy(mapped.diffRows.first().reason))
        assertEquals(DockCommandConfirmAction.OpenCloset, mapped.actionKind)
        assertEquals("Open Closet", mapped.actionLabel)
    }

    private fun setNavShellWithAgent(
        backStack: MutableList<NavKey>,
        viewModel: DockAgentCommandViewModel,
    ) {
        composeRule.setContent {
            val agentState by viewModel.uiState.collectAsState()
            val callbacks = remember(agentState) {
                DockAgentCommandCallbacks(
                    uiState = agentState,
                    onSubmitQuery = { query -> viewModel.submitQuickCommand(query, todayIso = "2026-12-10") },
                    onConfirmAction = {
                        when (val action = agentState.actionKind) {
                            is DockCommandConfirmAction.ApplyOutfitInStudio -> {
                                backStack.add(action.outfit.toMannequinStudioKey())
                                viewModel.dismissProposal()
                            }
                            is DockCommandConfirmAction.MarkLaundryClean -> {
                                viewModel.confirmMarkClean(action.garmentIds)
                            }
                            DockCommandConfirmAction.OpenPacking -> {
                                backStack.add(PackingKey)
                                viewModel.dismissProposal()
                            }
                            DockCommandConfirmAction.OpenCloset -> {
                                dispatchDockCommandAction(backStack, DockCommandAction.SearchWardrobe)
                                viewModel.dismissProposal()
                            }
                            DockCommandConfirmAction.OpenMorningFeed -> {
                                dispatchDockCommandAction(backStack, DockCommandAction.AskStylist)
                                viewModel.dismissProposal()
                            }
                            DockCommandConfirmAction.None -> viewModel.dismissProposal()
                        }
                    },
                    onDismissProposal = { viewModel.dismissProposal() },
                )
            }
            FitFolioTheme(darkTheme = false) {
                FitFolioNavShell(
                    backStack = backStack,
                    dockAgentCallbacks = callbacks,
                    entryProvider = entryProvider {
                        entry<MorningFeedKey> { Text("Morning Feed Main") }
                        entry<WardrobeKey> { Text("Wardrobe Route") }
                        entry<MannequinStudioKey> { Text("Mannequin Studio") }
                        entry<PackingKey> { Text("Packing Route") }
                        entry<CalendarKey> { Text("Calendar Route") }
                        entry<StoreScannerKey> { Text("Scanner Route") }
                        entry<AddGarmentKey> { Text("Add Route") }
                    },
                )
            }
        }
        composeRule.waitForIdle()
    }
}
