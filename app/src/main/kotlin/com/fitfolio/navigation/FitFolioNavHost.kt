package com.fitfolio.navigation

import android.os.Build
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.adaptive.ExperimentalMaterial3AdaptiveApi
import androidx.compose.material3.adaptive.currentWindowAdaptiveInfoV2
import androidx.compose.material3.adaptive.layout.calculatePaneScaffoldDirective
import androidx.compose.material3.adaptive.navigation3.ListDetailSceneStrategy
import androidx.compose.material3.adaptive.navigation3.SupportingPaneSceneStrategy
import androidx.compose.material3.adaptive.navigation3.rememberListDetailSceneStrategy
import androidx.compose.material3.adaptive.navigation3.rememberSupportingPaneSceneStrategy
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.scene.SceneStrategy
import androidx.navigation3.ui.LocalNavAnimatedContentScope
import androidx.navigation3.ui.NavDisplay
import com.fitfolio.R
import com.fitfolio.core.ml.models.ModelManager
import com.fitfolio.core.ui.R as CoreUiR
import com.fitfolio.core.ui.components.AtelierStudioCard
import com.fitfolio.core.ui.theme.AtelierHaptics
import com.fitfolio.core.ui.theme.AtelierLoadingIndicator
import com.fitfolio.core.ui.theme.FitFolioEditorialText
import com.fitfolio.core.ui.theme.FitFolioMotion
import com.fitfolio.core.ui.theme.FitFolioThemeTokens
import com.fitfolio.core.ui.theme.LocalAtelierAnimatedVisibilityScope
import com.fitfolio.core.ui.theme.LocalAtelierHazeState
import com.fitfolio.core.ui.theme.LocalAtelierSharedTransitionScope
import com.fitfolio.core.ui.theme.StaggeredEntrance
import com.fitfolio.core.ui.theme.pressableScale
import com.fitfolio.core.ui.theme.rememberPrefersReducedMotion
import com.fitfolio.feature.morningfeed.MorningFeedRoute
import com.fitfolio.feature.morningfeed.calendar.CalendarRoute
import com.fitfolio.feature.morningfeed.studio.MannequinStudioRoute
import com.fitfolio.feature.onboarding.FitFolioOnboardingPreferences
import com.fitfolio.feature.onboarding.OnboardingRoute
import com.fitfolio.feature.packing.PackingRoute
import com.fitfolio.feature.scanner.StoreScannerRoute
import com.fitfolio.feature.wardrobe.add.AddGarmentRoute
import com.fitfolio.feature.wardrobe.add.AddGarmentViewModel
import com.fitfolio.feature.wardrobe.backup.BackupRestoreRoute
import com.fitfolio.feature.wardrobe.detail.GarmentDetailRoute
import com.fitfolio.feature.wardrobe.grid.WardrobeGridRoute
import com.fitfolio.feature.wardrobe.lock.LockItemBuilderRoute
import com.fitfolio.feature.wardrobe.settings.SettingsRoute
import com.fitfolio.share.SharedImageImportEvent
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.chrisbanes.haze.HazeInput
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.glass.GlassReducedMotionPolicy
import dev.chrisbanes.haze.glass.GlassStyle
import dev.chrisbanes.haze.glass.hazeGlass
import dev.chrisbanes.haze.glass.hazeGlassContainer
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState
import kotlinx.coroutines.launch
import java.util.Locale
import javax.inject.Inject
import kotlin.math.roundToInt

private const val PREDICTIVE_EDGE_RIGHT = 1
private const val WARDROBE_LIST_DETAIL_SCENE_KEY = "wardrobe_list_detail"
private const val MORNING_FEED_SUPPORTING_SCENE_KEY = "morning_feed_supporting_pane"

internal val DockShadowElevation = 6.dp
internal val DockCornerRadius = 28.dp
internal val DockHorizontalMargin = 14.dp

internal fun supportsHazeGlass(sdkInt: Int = Build.VERSION.SDK_INT): Boolean =
    sdkInt >= Build.VERSION_CODES.TIRAMISU

internal sealed interface DockCommandAction {
    data class SubmitQuery(val query: String) : DockCommandAction
    data object SearchWardrobe : DockCommandAction
    data object AskStylist : DockCommandAction
    data object OpenBatchAdd : DockCommandAction
}

internal fun resolveDockCommandTarget(rawQuery: String): FitFolioNavKey {
    val q = rawQuery.trim().lowercase(Locale.US)
    return when {
        q.contains("batch") || q.contains("add") || q.contains("import") || q.contains("camera") || q.contains("capture") -> AddGarmentKey
        q.contains("studio") || q.contains("mannequin") || q.contains("mix") -> MannequinStudioKey()
        q.contains("stylist") || q.contains("outfit") || q.contains("today") || q.contains("feed") || q.contains("weather") || q.contains("look") -> MorningFeedKey
        q.contains("calendar") || q.contains("schedule") || q.contains("plan") -> CalendarKey
        q.contains("scan") || q.contains("buy") || q.contains("store") || q.contains("check") -> StoreScannerKey
        q.contains("pack") || q.contains("trip") || q.contains("luggage") -> PackingKey
        q.contains("setting") || q.contains("theme") -> SettingsKey
        else -> WardrobeKey
    }
}

internal fun dispatchDockCommandAction(
    backStack: MutableList<NavKey>,
    action: DockCommandAction,
) {
    val target = when (action) {
        DockCommandAction.SearchWardrobe -> WardrobeKey
        DockCommandAction.AskStylist -> MorningFeedKey
        DockCommandAction.OpenBatchAdd -> AddGarmentKey
        is DockCommandAction.SubmitQuery -> {
            if (action.query.isBlank()) return
            resolveDockCommandTarget(action.query)
        }
    }
    if (shouldShowBottomDock(target)) {
        switchTopLevelTab(backStack, target)
    } else if (backStack.lastOrNull() != target) {
        backStack.add(target)
    }
}

@OptIn(ExperimentalMaterial3AdaptiveApi::class)
internal fun fitFolioEntryMetadata(key: FitFolioNavKey): Map<String, Any> = when (key) {
    MorningFeedKey -> SupportingPaneSceneStrategy.mainPane(
        sceneKey = MORNING_FEED_SUPPORTING_SCENE_KEY,
    )
    is MannequinStudioKey -> SupportingPaneSceneStrategy.supportingPane(
        sceneKey = MORNING_FEED_SUPPORTING_SCENE_KEY,
    )
    WardrobeKey -> ListDetailSceneStrategy.listPane(
        sceneKey = WARDROBE_LIST_DETAIL_SCENE_KEY,
        detailPlaceholder = { AtelierWardrobeDetailPlaceholder() },
    )
    is GarmentDetailKey -> ListDetailSceneStrategy.detailPane(
        sceneKey = WARDROBE_LIST_DETAIL_SCENE_KEY,
    )
    else -> emptyMap()
}

@HiltViewModel
internal class StartupGateViewModel @Inject constructor(
    val modelManager: ModelManager,
    val onboardingPreferences: FitFolioOnboardingPreferences,
) : ViewModel()

private enum class TopLevelTab(
    val key: FitFolioNavKey,
    @param:StringRes @get:StringRes val labelRes: Int,
    @param:DrawableRes @get:DrawableRes val iconRes: Int,
) {
    MORNING_FEED(MorningFeedKey, R.string.nav_morning_feed, R.drawable.ic_nav_feed),
    WARDROBE(WardrobeKey, R.string.nav_wardrobe, R.drawable.ic_nav_wardrobe),
    CALENDAR(CalendarKey, R.string.nav_calendar, CoreUiR.drawable.ic_fitfolio_calendar),
    SCANNER(StoreScannerKey, R.string.nav_scanner, R.drawable.ic_nav_scanner),
}

private data class DockTabBounds(
    val x: Float,
    val y: Float,
    val width: Float,
    val height: Float,
)

private fun LayoutCoordinates.toDockTabBounds(): DockTabBounds {
    val pos = positionInParent()
    return DockTabBounds(
        x = pos.x,
        y = pos.y,
        width = size.width.toFloat(),
        height = size.height.toFloat(),
    )
}

internal fun resolveInitialBackStack(
    hasCompletedOnboarding: Boolean,
    hasCompletedModelOnboarding: Boolean,
    allFullStackReady: Boolean,
): List<FitFolioNavKey> = when {
    !hasCompletedOnboarding -> listOf(MorningFeedKey, OnboardingKey(startWithWelcome = true))
    !hasCompletedModelOnboarding && !allFullStackReady -> listOf(
        MorningFeedKey,
        OnboardingKey(startWithAiSetup = true),
    )
    else -> listOf(MorningFeedKey)
}

/**
 * Luxury editorial forward route transition using [FitFolioMotion.EditorialEase]:
 * subtle forward depth slide/fade over 300ms enter paired with a faster 220ms exit at 0.97f scale.
 */
internal fun atelierForwardTransition(prefersReducedMotion: Boolean): ContentTransform =
    if (prefersReducedMotion) {
        EnterTransition.None togetherWith ExitTransition.None
    } else {
        val enterOffsetSpec = spring<IntOffset>(
            dampingRatio = 0.86f,
            stiffness = 380f,
        )
        val enterScaleSpec = spring<Float>(
            dampingRatio = 0.84f,
            stiffness = 380f,
        )
        val enterAlphaSpec = tween<Float>(
            durationMillis = 190,
            easing = FitFolioMotion.EditorialEase,
        )
        val exitFadeSpec = tween<Float>(
            durationMillis = 160,
            easing = FitFolioMotion.EditorialEase,
        )
        val exitScaleSpec = spring<Float>(
            dampingRatio = 0.90f,
            stiffness = 420f,
        )
        val exitOffsetSpec = spring<IntOffset>(
            dampingRatio = 0.90f,
            stiffness = 420f,
        )
        (scaleIn(animationSpec = enterScaleSpec, initialScale = 0.97f, transformOrigin = TransformOrigin.Center) +
            slideInHorizontally(animationSpec = enterOffsetSpec) { fullWidth ->
                (fullWidth * 0.08f).roundToInt()
            } +
            fadeIn(animationSpec = enterAlphaSpec)) togetherWith
            (scaleOut(animationSpec = exitScaleSpec, targetScale = 0.94f, transformOrigin = TransformOrigin.Center) +
                slideOutHorizontally(animationSpec = exitOffsetSpec) { fullWidth ->
                    -(fullWidth * 0.04f).roundToInt()
                } +
                fadeOut(animationSpec = exitFadeSpec))
    }

/**
 * Reverse pop and predictive back route transition scaling the returning route back from 0.94f
 * while scaling/sliding the dismissed route cleanly away along the predictive swipe edge.
 */
internal fun atelierPopTransition(
    prefersReducedMotion: Boolean,
    swipeEdge: Int? = null,
): ContentTransform =
    if (prefersReducedMotion) {
        EnterTransition.None togetherWith ExitTransition.None
    } else {
        val enterFadeSpec = tween<Float>(
            durationMillis = 180,
            easing = FitFolioMotion.EditorialEase,
        )
        val enterScaleSpec = spring<Float>(
            dampingRatio = 0.86f,
            stiffness = 360f,
        )
        val enterOffsetSpec = spring<IntOffset>(
            dampingRatio = 0.86f,
            stiffness = 360f,
        )
        val exitOffsetSpec = spring<IntOffset>(
            dampingRatio = 0.88f,
            stiffness = 420f,
        )
        val exitScaleSpec = spring<Float>(
            dampingRatio = 0.88f,
            stiffness = 420f,
        )
        val exitAlphaSpec = tween<Float>(
            durationMillis = 160,
            easing = FitFolioMotion.EditorialEase,
        )
        val exitDirection = if (swipeEdge == PREDICTIVE_EDGE_RIGHT) -1 else 1
        (scaleIn(animationSpec = enterScaleSpec, initialScale = 0.94f, transformOrigin = TransformOrigin.Center) +
            slideInHorizontally(animationSpec = enterOffsetSpec) { fullWidth ->
                -(fullWidth * 0.04f * exitDirection).roundToInt()
            } +
            fadeIn(animationSpec = enterFadeSpec)) togetherWith
            (scaleOut(animationSpec = exitScaleSpec, targetScale = 0.93f, transformOrigin = TransformOrigin.Center) +
                slideOutHorizontally(animationSpec = exitOffsetSpec) { fullWidth ->
                    (fullWidth * 0.10f * exitDirection).roundToInt()
                } +
                fadeOut(animationSpec = exitAlphaSpec))
    }

/**
 * Bridges Navigation 3's [LocalNavAnimatedContentScope] to `:core:ui`'s
 * [LocalAtelierAnimatedVisibilityScope] so shared garment hero bounds work automatically per route.
 */
@Composable
internal fun AtelierNavEntryScope(
    content: @Composable () -> Unit,
) {
    CompositionLocalProvider(
        LocalAtelierAnimatedVisibilityScope provides LocalNavAnimatedContentScope.current,
        content = content,
    )
}

/**
 * Root Navigation 3 host backed by declarative Compose state ([rememberNavBackStack] + [NavDisplay])
 * and styled with FitFolio's grounded edge-to-edge bottom navigation bar and flush capture action.
 */
@Composable
fun FitFolioNavHost(
    modifier: Modifier = Modifier,
    sharedImageImportEvent: SharedImageImportEvent? = null,
    onConsumeSharedImageImport: (Long) -> Unit = {},
) {
    val startupGateViewModel: StartupGateViewModel = hiltViewModel()
    val dockCommandViewModel: DockAgentCommandViewModel = hiltViewModel()
    val dockAgentState by dockCommandViewModel.uiState.collectAsStateWithLifecycle()
    val sharedImageImportState = rememberUpdatedState(sharedImageImportEvent)

    val initialRoute = remember {
        resolveInitialBackStack(
            hasCompletedOnboarding = startupGateViewModel.onboardingPreferences.hasCompletedOnboarding,
            hasCompletedModelOnboarding = startupGateViewModel.modelManager.hasCompletedModelOnboarding(),
            allFullStackReady = startupGateViewModel.modelManager.status.value.allFullStackReady,
        ).toTypedArray()
    }
    val backStack = rememberNavBackStack(*initialRoute)

    LaunchedEffect(sharedImageImportEvent?.eventId) {
        val pending = sharedImageImportEvent ?: return@LaunchedEffect
        if (pending.uris.isNotEmpty() && backStack.lastOrNull() != AddGarmentKey) {
            backStack.add(AddGarmentKey)
        }
    }

    val navEntryProvider = remember(backStack) {
        fitFolioEntryProvider(
            backStack = backStack,
            sharedImageImportState = sharedImageImportState,
            onConsumeSharedImageImport = onConsumeSharedImageImport,
        )
    }

    val dockAgentCallbacks = remember(dockAgentState, backStack, dockCommandViewModel) {
        DockAgentCommandCallbacks(
            uiState = dockAgentState,
            onSubmitQuery = { query -> dockCommandViewModel.submitQuickCommand(query) },
            onConfirmAction = {
                when (val action = dockAgentState.actionKind) {
                    is DockCommandConfirmAction.ApplyOutfitInStudio -> {
                        val studioKey = action.outfit.toMannequinStudioKey()
                        if (backStack.lastOrNull() != studioKey) {
                            backStack.add(studioKey)
                        }
                        dockCommandViewModel.dismissProposal()
                    }
                    is DockCommandConfirmAction.MarkLaundryClean -> {
                        dockCommandViewModel.confirmMarkClean(action.garmentIds)
                    }
                    DockCommandConfirmAction.OpenPacking -> {
                        if (backStack.lastOrNull() != PackingKey) {
                            backStack.add(PackingKey)
                        }
                        dockCommandViewModel.dismissProposal()
                    }
                    DockCommandConfirmAction.OpenCloset -> {
                        switchTopLevelTab(backStack, WardrobeKey)
                        dockCommandViewModel.dismissProposal()
                    }
                    DockCommandConfirmAction.OpenMorningFeed -> {
                        switchTopLevelTab(backStack, MorningFeedKey)
                        dockCommandViewModel.dismissProposal()
                    }
                    DockCommandConfirmAction.None -> dockCommandViewModel.dismissProposal()
                }
            },
            onDismissProposal = { dockCommandViewModel.dismissProposal() },
        )
    }

    FitFolioNavShell(
        backStack = backStack,
        entryProvider = navEntryProvider,
        modifier = modifier,
        dockAgentCallbacks = dockAgentCallbacks,
    )
}

@OptIn(ExperimentalSharedTransitionApi::class, ExperimentalMaterial3AdaptiveApi::class)
@Composable
internal fun FitFolioNavShell(
    backStack: MutableList<NavKey>,
    entryProvider: (NavKey) -> NavEntry<NavKey>,
    modifier: Modifier = Modifier,
    dockAgentCallbacks: DockAgentCommandCallbacks? = null,
) {
    val currentKey = backStack.lastOrNull()
    val showBottomBar = shouldShowBottomDock(currentKey)
    val prefersReducedMotion = rememberPrefersReducedMotion()
    val hazeState = rememberHazeState()
    val windowDirective = calculatePaneScaffoldDirective(currentWindowAdaptiveInfoV2())
    val widthDrivenDirective = remember(windowDirective) {
        if (windowDirective.maxHorizontalPartitions <= 1) {
            windowDirective.copy(
                maxVerticalPartitions = 1,
                verticalPartitionSpacerSize = 0.dp,
            )
        } else {
            windowDirective
        }
    }
    val listDetailStrategy = rememberListDetailSceneStrategy<NavKey>(directive = widthDrivenDirective)
    val supportingPaneStrategy = rememberSupportingPaneSceneStrategy<NavKey>(directive = widthDrivenDirective)
    val sceneStrategies = remember(listDetailStrategy, supportingPaneStrategy) {
        listOf<SceneStrategy<NavKey>>(listDetailStrategy, supportingPaneStrategy)
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        bottomBar = {
            AnimatedVisibility(
                visible = showBottomBar,
                enter = if (prefersReducedMotion) {
                    EnterTransition.None
                } else {
                    fadeIn(tween(220, easing = FitFolioMotion.EditorialEase)) +
                        scaleIn(tween(240, easing = FitFolioMotion.EditorialEase), initialScale = 0.94f) +
                        slideInVertically(tween(240, easing = FitFolioMotion.EditorialEase)) { it / 2 }
                },
                exit = if (prefersReducedMotion) {
                    ExitTransition.None
                } else {
                    fadeOut(tween(160, easing = FitFolioMotion.EditorialEase)) +
                        scaleOut(tween(180, easing = FitFolioMotion.EditorialEase), targetScale = 0.96f) +
                        slideOutVertically(tween(180, easing = FitFolioMotion.EditorialEase)) { it / 2 }
                },
            ) {
                AtelierFloatingBottomDock(
                    currentKey = currentKey,
                    onSelectTab = { key -> switchTopLevelTab(backStack, key) },
                    onQuickAddGarment = { backStack.add(AddGarmentKey) },
                    hazeState = hazeState,
                    onCommandAction = { action -> dispatchDockCommandAction(backStack, action) },
                    dockAgentCallbacks = dockAgentCallbacks,
                )
            }
        },
    ) { _ ->
        SharedTransitionLayout(
            modifier = Modifier.fillMaxSize(),
        ) {
            CompositionLocalProvider(
                LocalAtelierSharedTransitionScope provides this@SharedTransitionLayout,
                LocalAtelierHazeState provides hazeState,
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .hazeSource(state = hazeState),
                ) {
                    NavDisplay(
                        backStack = backStack,
                        onBack = { popIfPossible(backStack) },
                        modifier = Modifier.fillMaxSize(),
                        sceneStrategies = sceneStrategies,
                        sharedTransitionScope = this@SharedTransitionLayout,
                        transitionSpec = { atelierForwardTransition(prefersReducedMotion) },
                        popTransitionSpec = { atelierPopTransition(prefersReducedMotion) },
                        predictivePopTransitionSpec = { swipeEdge ->
                            atelierPopTransition(prefersReducedMotion, swipeEdge = swipeEdge)
                        },
                        entryProvider = entryProvider,
                    )
                }
            }
        }
    }
}

private fun fitFolioEntryProvider(
    backStack: MutableList<NavKey>,
    sharedImageImportState: State<SharedImageImportEvent?>,
    onConsumeSharedImageImport: (Long) -> Unit,
): (NavKey) -> NavEntry<NavKey> = entryProvider<NavKey> {
    entry<MorningFeedKey>(metadata = fitFolioEntryMetadata(MorningFeedKey)) {
        AtelierNavEntryScope {
            MorningFeedRoute(
                onAddGarment = { backStack.add(AddGarmentKey) },
                onOpenWardrobe = { switchTopLevelTab(backStack, WardrobeKey) },
                onOpenGarmentDetail = { id -> backStack.add(GarmentDetailKey(id)) },
                onOpenStoreScanner = { switchTopLevelTab(backStack, StoreScannerKey) },
                onOpenSettings = { backStack.add(SettingsKey) },
                onOpenMannequinStudio = { outfit -> backStack.add(outfit.toMannequinStudioKey()) },
                onOpenCalendar = { switchTopLevelTab(backStack, CalendarKey) },
            )
        }
    }
    entry<WardrobeKey>(metadata = fitFolioEntryMetadata(WardrobeKey)) {
        AtelierNavEntryScope {
            WardrobeGridRoute(
                onAddGarment = { backStack.add(AddGarmentKey) },
                onOpenGarmentDetail = { id -> backStack.add(GarmentDetailKey(id)) },
                onOpenLockBuilder = { id -> backStack.add(LockItemBuilderKey(id)) },
                onOpenStoreScanner = { switchTopLevelTab(backStack, StoreScannerKey) },
                onOpenSettings = { backStack.add(SettingsKey) },
            )
        }
    }
    entry<CalendarKey> {
        AtelierNavEntryScope {
            CalendarRoute(
                onBack = { switchTopLevelTab(backStack, MorningFeedKey) },
                onOpenGarmentDetail = { id -> backStack.add(GarmentDetailKey(id)) },
                onOpenMannequinStudio = { planned -> backStack.add(planned.toMannequinStudioKey()) },
            )
        }
    }
    entry<StoreScannerKey> {
        AtelierNavEntryScope {
            StoreScannerRoute(
                onOpenGarmentDetail = { id -> backStack.add(GarmentDetailKey(id)) },
            )
        }
    }
    entry<AddGarmentKey> {
        AtelierNavEntryScope {
            val addViewModel: AddGarmentViewModel = hiltViewModel()
            val pendingShare by sharedImageImportState
            LaunchedEffect(pendingShare?.eventId) {
                val pending = pendingShare ?: return@LaunchedEffect
                if (pending.uris.isNotEmpty()) {
                    addViewModel.importSharedUris(pending.uris)
                    onConsumeSharedImageImport(pending.eventId)
                }
            }
            AddGarmentRoute(
                onBack = { popIfPossible(backStack) },
                onSaved = { popIfPossible(backStack) },
                viewModel = addViewModel,
            )
        }
    }
    entry<GarmentDetailKey>(metadata = fitFolioEntryMetadata(GarmentDetailKey(""))) { key ->
        AtelierNavEntryScope {
            GarmentDetailRoute(
                garmentId = key.garmentId,
                onBack = { popIfPossible(backStack) },
                onDeleted = { popIfPossible(backStack) },
                onBuildOutfitWithThis = { id -> backStack.add(LockItemBuilderKey(id)) },
            )
        }
    }
    entry<LockItemBuilderKey> { key ->
        AtelierNavEntryScope {
            LockItemBuilderRoute(
                garmentId = key.garmentId,
                onBack = { popIfPossible(backStack) },
                onOpenGarmentDetail = { id -> backStack.add(GarmentDetailKey(id)) },
                onOpenMannequinStudio = { id, slot ->
                    backStack.add(lockBuilderToMannequinStudioKey(id, slot))
                },
            )
        }
    }
    entry<MannequinStudioKey>(metadata = fitFolioEntryMetadata(MannequinStudioKey())) { key ->
        AtelierNavEntryScope {
            MannequinStudioRoute(
                seedTopId = key.seedTopId,
                seedBottomId = key.seedBottomId,
                seedFootwearId = key.seedFootwearId,
                seedLayerId = key.seedLayerId,
                lockedSlot = key.lockedSlot,
                seedOnePieceId = key.seedOnePieceId,
                seedAccessoryId = key.seedAccessoryId,
                onBack = { popIfPossible(backStack) },
                onOpenGarmentDetail = { id -> backStack.add(GarmentDetailKey(id)) },
            )
        }
    }
    entry<BackupRestoreKey> {
        AtelierNavEntryScope {
            BackupRestoreRoute(
                onBack = { popIfPossible(backStack) },
            )
        }
    }
    entry<SettingsKey> {
        AtelierNavEntryScope {
            SettingsRoute(
                onBack = { popIfPossible(backStack) },
                onOpenFaceScan = { backStack.add(OnboardingKey(startInCalibration = false)) },
                onOpenColorCalibration = { backStack.add(OnboardingKey(startInCalibration = true)) },
                onOpenTripPacking = { backStack.add(PackingKey) },
                onOpenBackupRestore = { backStack.add(BackupRestoreKey) },
            )
        }
    }
    entry<OnboardingKey> { key ->
        AtelierNavEntryScope {
            OnboardingRoute(
                startInCalibration = key.startInCalibration,
                startWithAiSetup = key.startWithAiSetup,
                startWithWelcome = key.startWithWelcome,
                onBack = { popIfPossible(backStack) },
                onDone = { popIfPossible(backStack) },
            )
        }
    }
    entry<PackingKey> {
        AtelierNavEntryScope {
            PackingRoute(
                onBack = { popIfPossible(backStack) },
                onOpenGarmentDetail = { id -> backStack.add(GarmentDetailKey(id)) },
            )
        }
    }
}

@Composable
internal fun AtelierWardrobeDetailPlaceholder(
    modifier: Modifier = Modifier,
) {
    val semantic = FitFolioThemeTokens.semantic
    Box(
        modifier = modifier
            .fillMaxSize()
            .padding(24.dp)
            .testTag("wardrobe_detail_placeholder"),
        contentAlignment = Alignment.Center,
    ) {
        AtelierStudioCard(
            containerColor = semantic.studioCard,
            cornerRadius = 22.dp,
            shadowElevation = 0.dp,
            contentPadding = PaddingValues(24.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "CLOSET DETAIL",
                    style = FitFolioEditorialText.eyebrow,
                    color = semantic.bronzeAccent,
                )
                Text(
                    text = "Select a piece",
                    style = MaterialTheme.typography.headlineLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = "Choose any garment on the left to inspect its wear log, colorway, and styling pairings.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
internal fun AtelierFloatingBottomDock(
    currentKey: NavKey?,
    onSelectTab: (FitFolioNavKey) -> Unit,
    onQuickAddGarment: () -> Unit,
    modifier: Modifier = Modifier,
    hazeState: HazeState? = null,
    onCommandAction: (DockCommandAction) -> Unit = {},
    dockAgentCallbacks: DockAgentCommandCallbacks? = null,
) {
    val semantic = FitFolioThemeTokens.semantic
    val density = LocalDensity.current
    val prefersReducedMotion = rememberPrefersReducedMotion()
    var isCommandStripOpen by rememberSaveable { mutableStateOf(false) }
    var commandQuery by rememberSaveable { mutableStateOf("") }

    LaunchedEffect(currentKey) {
        isCommandStripOpen = false
    }

    val glassHazeState = if (supportsHazeGlass()) hazeState else null
    val useGlass = glassHazeState != null
    val dockCornerShape = remember { RoundedCornerShape(DockCornerRadius) }
    val stripCornerShape = remember { RoundedCornerShape(24.dp) }
    val dockInteractionSource = remember { MutableInteractionSource() }
    val dockGlassStyle = remember(semantic.studioCard, dockCornerShape) {
        GlassStyle.regular.then {
            shape(dockCornerShape)
            backgroundColor(semantic.studioCard.copy(alpha = 0.78f))
            tint(semantic.studioCard.copy(alpha = 0.62f))
            edgeSoftness(1.dp)
            specularIntensity(0.32f)
            chromaticAberrationStrength(0.18f)
            interactionLightRadiusFraction(0.45f)
            pressed {
                lightingIntensity(0.44f)
                refractionMultiplier(1.14f)
                whitePointDelta(0.06f)
            }
        }
    }
    val stripGlassStyle = remember(semantic.studioCard, stripCornerShape) {
        GlassStyle.regular.then {
            shape(stripCornerShape)
            backgroundColor(semantic.studioCard.copy(alpha = 0.84f))
            tint(semantic.studioCard.copy(alpha = 0.68f))
            edgeSoftness(1.dp)
            specularIntensity(0.26f)
            chromaticAberrationStrength(0.14f)
        }
    }
    val dockGlassModifier = if (glassHazeState != null) {
        Modifier.hazeGlass(
            input = HazeInput.Sources(state = glassHazeState),
            style = dockGlassStyle,
            interactionSource = dockInteractionSource,
            interactionReducedMotionPolicy = if (prefersReducedMotion) {
                GlassReducedMotionPolicy.Reduced
            } else {
                GlassReducedMotionPolicy.System
            },
        )
    } else {
        Modifier
    }
    val stripGlassModifier = if (glassHazeState != null) {
        Modifier.hazeGlass(
            input = HazeInput.Sources(state = glassHazeState),
            style = stripGlassStyle,
            interactionReducedMotionPolicy = if (prefersReducedMotion) {
                GlassReducedMotionPolicy.Reduced
            } else {
                GlassReducedMotionPolicy.System
            },
        )
    } else {
        Modifier
    }
    val glassContainerModifier = if (useGlass) {
        Modifier.hazeGlassContainer(
            mergeDistance = 24.dp,
            memberReducedMotionPolicy = if (prefersReducedMotion) {
                GlassReducedMotionPolicy.Reduced
            } else {
                GlassReducedMotionPolicy.System
            },
        )
    } else {
        Modifier
    }

    val activeTab = TopLevelTab.entries.firstOrNull { it.key == currentKey }
    val tabBounds = remember { mutableStateMapOf<TopLevelTab, DockTabBounds>() }
    var initialized by remember { mutableStateOf(false) }
    var lastAnimatedTab by remember { mutableStateOf(activeTab) }
    val animX = remember { Animatable(0f) }
    val animY = remember { Animatable(0f) }
    val animW = remember { Animatable(0f) }
    val animH = remember { Animatable(0f) }

    val targetBounds = activeTab?.let { tabBounds[it] }
    LaunchedEffect(activeTab, targetBounds, prefersReducedMotion) {
        val bounds = targetBounds ?: return@LaunchedEffect
        val tabChanged = lastAnimatedTab != activeTab
        lastAnimatedTab = activeTab
        if (!initialized || prefersReducedMotion || !tabChanged) {
            animX.snapTo(bounds.x)
            animY.snapTo(bounds.y)
            animW.snapTo(bounds.width)
            animH.snapTo(bounds.height)
            initialized = true
        } else {
            launch { animX.animateTo(bounds.x, FitFolioMotion.MagneticSpring) }
            launch { animY.animateTo(bounds.y, FitFolioMotion.MagneticSpring) }
            launch { animW.animateTo(bounds.width, FitFolioMotion.MagneticSpring) }
            launch { animH.animateTo(bounds.height, FitFolioMotion.MagneticSpring) }
        }
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .imePadding()
            .padding(horizontal = DockHorizontalMargin, vertical = 10.dp)
            .then(glassContainerModifier),
    ) {
        AnimatedVisibility(
            visible = isCommandStripOpen,
            enter = if (prefersReducedMotion) {
                EnterTransition.None
            } else {
                fadeIn(tween(180, easing = FitFolioMotion.EditorialEase)) +
                    scaleIn(tween(200, easing = FitFolioMotion.EditorialEase), initialScale = 0.96f) +
                    expandVertically(tween(200, easing = FitFolioMotion.EditorialEase))
            },
            exit = if (prefersReducedMotion) {
                ExitTransition.None
            } else {
                fadeOut(tween(140, easing = FitFolioMotion.EditorialEase)) +
                    scaleOut(tween(160, easing = FitFolioMotion.EditorialEase), targetScale = 0.96f) +
                    shrinkVertically(tween(160, easing = FitFolioMotion.EditorialEase))
            },
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                AtelierDockedCommandStrip(
                    query = commandQuery,
                    onQueryChange = { commandQuery = it },
                    onSubmitQuery = {
                        val trimmed = commandQuery.trim()
                        if (trimmed.isNotEmpty()) {
                            if (dockAgentCallbacks != null) {
                                dockAgentCallbacks.onSubmitQuery(trimmed)
                            } else {
                                onCommandAction(DockCommandAction.SubmitQuery(trimmed))
                                commandQuery = ""
                                isCommandStripOpen = false
                            }
                        }
                    },
                    onQuickAction = { action ->
                        dockAgentCallbacks?.onDismissProposal()
                        onCommandAction(action)
                        commandQuery = ""
                        isCommandStripOpen = false
                    },
                    onClose = {
                        dockAgentCallbacks?.onDismissProposal()
                        isCommandStripOpen = false
                    },
                    useGlass = useGlass,
                    agentState = dockAgentCallbacks?.uiState,
                    onConfirmAgentAction = {
                        val action = dockAgentCallbacks?.uiState?.actionKind
                        dockAgentCallbacks?.onConfirmAction?.invoke()
                        if (action != null && action !is DockCommandConfirmAction.MarkLaundryClean) {
                            commandQuery = ""
                            isCommandStripOpen = false
                        }
                    },
                    onDismissAgentProposal = {
                        dockAgentCallbacks?.onDismissProposal?.invoke()
                    },
                    modifier = stripGlassModifier,
                )
                Spacer(modifier = Modifier.height(8.dp))
            }
        }

        Surface(
            color = if (useGlass) Color.Transparent else semantic.studioCard.copy(alpha = 0.96f),
            border = BorderStroke(
                width = 1.dp,
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = if (useGlass) 0.45f else 0.78f),
            ),
            shadowElevation = if (useGlass) 0.dp else DockShadowElevation,
            shape = dockCornerShape,
            modifier = Modifier
                .fillMaxWidth()
                .clip(dockCornerShape)
                .then(dockGlassModifier)
                .testTag("atelier_floating_bottom_dock"),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 6.dp),
            ) {
                val activeX = if (initialized) animX.value else (targetBounds?.x ?: 0f)
                val activeY = if (initialized) animY.value else (targetBounds?.y ?: 0f)
                val activeW = if (initialized) animW.value else (targetBounds?.width ?: 0f)
                val activeH = if (initialized) animH.value else (targetBounds?.height ?: 0f)

                if (activeTab != null && activeW > 0f && activeH > 0f) {
                    val glideStretch = if (prefersReducedMotion) {
                        0f
                    } else {
                        (kotlin.math.abs(animX.velocity) / 2600f).coerceIn(0f, 1f)
                    }
                    Box(
                        modifier = Modifier
                            .absoluteOffset { IntOffset(activeX.roundToInt(), activeY.roundToInt()) }
                            .size(
                                width = with(density) { activeW.toDp() },
                                height = with(density) { activeH.toDp() },
                            )
                            .graphicsLayer {
                                scaleX = 1f + (glideStretch * 0.14f)
                                scaleY = 1f - (glideStretch * 0.06f)
                            }
                            .testTag("dock_active_capsule")
                            .clip(RoundedCornerShape(20.dp))
                            .background(semantic.bronzeSoft.copy(alpha = 0.88f))
                            .border(
                                width = 1.dp,
                                color = semantic.bronzeAccent.copy(alpha = 0.45f),
                                shape = RoundedCornerShape(20.dp),
                            ),
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceAround,
                ) {
                    DockTabButton(
                        tab = TopLevelTab.MORNING_FEED,
                        selected = currentKey == TopLevelTab.MORNING_FEED.key,
                        prefersReducedMotion = prefersReducedMotion,
                        onClick = { onSelectTab(TopLevelTab.MORNING_FEED.key) },
                        modifier = Modifier
                            .weight(1f)
                            .onPlaced { coords ->
                                val measured = coords.toDockTabBounds()
                                if (tabBounds[TopLevelTab.MORNING_FEED] != measured) {
                                    tabBounds[TopLevelTab.MORNING_FEED] = measured
                                }
                            },
                    )
                    DockTabButton(
                        tab = TopLevelTab.WARDROBE,
                        selected = currentKey == TopLevelTab.WARDROBE.key,
                        prefersReducedMotion = prefersReducedMotion,
                        onClick = { onSelectTab(TopLevelTab.WARDROBE.key) },
                        modifier = Modifier
                            .weight(1f)
                            .onPlaced { coords ->
                                val measured = coords.toDockTabBounds()
                                if (tabBounds[TopLevelTab.WARDROBE] != measured) {
                                    tabBounds[TopLevelTab.WARDROBE] = measured
                                }
                            },
                    )

                    DockCaptureButton(
                        isCommandOpen = isCommandStripOpen,
                        onClick = {
                            isCommandStripOpen = false
                            dockAgentCallbacks?.onDismissProposal()
                            onQuickAddGarment()
                        },
                        onLongClick = {
                            val nextOpen = !isCommandStripOpen
                            if (!nextOpen) {
                                dockAgentCallbacks?.onDismissProposal()
                            }
                            isCommandStripOpen = nextOpen
                        },
                    )

                    DockTabButton(
                        tab = TopLevelTab.CALENDAR,
                        selected = currentKey == TopLevelTab.CALENDAR.key,
                        prefersReducedMotion = prefersReducedMotion,
                        onClick = { onSelectTab(TopLevelTab.CALENDAR.key) },
                        modifier = Modifier
                            .weight(1f)
                            .onPlaced { coords ->
                                val measured = coords.toDockTabBounds()
                                if (tabBounds[TopLevelTab.CALENDAR] != measured) {
                                    tabBounds[TopLevelTab.CALENDAR] = measured
                                }
                            },
                    )
                    DockTabButton(
                        tab = TopLevelTab.SCANNER,
                        selected = currentKey == TopLevelTab.SCANNER.key,
                        prefersReducedMotion = prefersReducedMotion,
                        onClick = { onSelectTab(TopLevelTab.SCANNER.key) },
                        modifier = Modifier
                            .weight(1f)
                            .onPlaced { coords ->
                                val measured = coords.toDockTabBounds()
                                if (tabBounds[TopLevelTab.SCANNER] != measured) {
                                    tabBounds[TopLevelTab.SCANNER] = measured
                                }
                            },
                    )
                }
            }
        }
    }
}

@Composable
internal fun AtelierDockedCommandStrip(
    query: String,
    onQueryChange: (String) -> Unit,
    onSubmitQuery: () -> Unit,
    onQuickAction: (DockCommandAction) -> Unit,
    onClose: () -> Unit,
    useGlass: Boolean,
    modifier: Modifier = Modifier,
    agentState: DockAgentCommandUiState? = null,
    onConfirmAgentAction: () -> Unit = {},
    onDismissAgentProposal: () -> Unit = {},
) {
    val semantic = FitFolioThemeTokens.semantic
    val view = LocalView.current

    val stripShape = RoundedCornerShape(24.dp)
    Surface(
        shape = stripShape,
        color = if (useGlass) Color.Transparent else semantic.studioCard.copy(alpha = 0.96f),
        border = BorderStroke(
            width = 1.dp,
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = if (useGlass) 0.45f else 0.78f),
        ),
        shadowElevation = if (useGlass) 0.dp else DockShadowElevation,
        modifier = modifier
            .fillMaxWidth()
            .clip(stripShape)
            .testTag("dock_command_strip"),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = "QUICK COMMAND",
                        style = FitFolioEditorialText.eyebrow,
                        color = semantic.bronzeAccent,
                    )
                    IconButton(
                        onClick = {
                            AtelierHaptics.segmentTick(view)
                            onClose()
                        },
                        modifier = Modifier
                            .size(28.dp)
                            .testTag("dock_command_close"),
                    ) {
                        Icon(
                            painter = painterResource(CoreUiR.drawable.ic_fitfolio_close),
                            contentDescription = "Close command strip",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedTextField(
                        value = query,
                        onValueChange = onQueryChange,
                        singleLine = true,
                        placeholder = {
                            Text(
                                text = "Search closet, ask stylist, or batch add…",
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        },
                        shape = RoundedCornerShape(4.dp),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(
                            onSearch = {
                                if (query.isNotBlank()) {
                                    AtelierHaptics.confirm(view)
                                    onSubmitQuery()
                                }
                            },
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("dock_command_input"),
                    )
                    Button(
                        onClick = {
                            AtelierHaptics.confirm(view)
                            onSubmitQuery()
                        },
                        enabled = query.isNotBlank() && agentState?.isLoading != true,
                        shape = RoundedCornerShape(4.dp),
                        elevation = ButtonDefaults.buttonElevation(
                            defaultElevation = 0.dp,
                            pressedElevation = 0.dp,
                            focusedElevation = 0.dp,
                            hoveredElevation = 0.dp,
                            disabledElevation = 0.dp,
                        ),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary,
                        ),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                        modifier = Modifier
                            .defaultMinSize(minHeight = 48.dp)
                            .testTag("dock_command_submit"),
                    ) {
                        Text(
                            text = "Go",
                            style = MaterialTheme.typography.labelLarge,
                        )
                    }
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    DockCommandQuickChip(
                        label = "Search Closet",
                        onClick = {
                            AtelierHaptics.segmentTick(view)
                            onQuickAction(DockCommandAction.SearchWardrobe)
                        },
                        modifier = Modifier.testTag("dock_command_action_wardrobe"),
                    )
                    DockCommandQuickChip(
                        label = "Ask Stylist",
                        onClick = {
                            AtelierHaptics.segmentTick(view)
                            onQuickAction(DockCommandAction.AskStylist)
                        },
                        modifier = Modifier.testTag("dock_command_action_stylist"),
                    )
                    DockCommandQuickChip(
                        label = "Batch Add",
                        onClick = {
                            AtelierHaptics.segmentTick(view)
                            onQuickAction(DockCommandAction.OpenBatchAdd)
                        },
                        modifier = Modifier.testTag("dock_command_action_batch_add"),
                    )
                }

                if (agentState != null &&
                    (agentState.isLoading ||
                        agentState.response != null ||
                        agentState.statusNotice != null ||
                        agentState.errorMessage != null)
                ) {
                    DockAgentProposalDrawer(
                        state = agentState,
                        onConfirmAction = {
                            AtelierHaptics.confirm(view)
                            onConfirmAgentAction()
                        },
                        onDismissProposal = {
                            AtelierHaptics.segmentTick(view)
                            onDismissAgentProposal()
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun DockAgentProposalDrawer(
    state: DockAgentCommandUiState,
    onConfirmAction: () -> Unit,
    onDismissProposal: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val semantic = FitFolioThemeTokens.semantic
    Column(
        modifier = modifier
            .fillMaxWidth()
            .testTag("dock_command_agent_proposal"),
    ) {
        HorizontalDivider(
            thickness = 1.dp,
            color = MaterialTheme.colorScheme.outlineVariant,
            modifier = Modifier.testTag("dock_command_agent_top_divider"),
        )
        if (state.isLoading) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                AtelierLoadingIndicator(
                    modifier = Modifier.size(16.dp),
                )
                Text(
                    text = "Evaluating wardrobe constraints...",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.testTag("dock_command_agent_status"),
                )
            }
        } else if (state.errorMessage != null) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = state.errorMessage,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("dock_command_agent_status"),
                )
                OutlinedButton(
                    onClick = onDismissProposal,
                    shape = RoundedCornerShape(4.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    modifier = Modifier.testTag("dock_command_agent_dismiss"),
                ) {
                    Text(
                        text = "Dismiss",
                        style = MaterialTheme.typography.labelMedium,
                    )
                }
            }
        } else if (state.statusNotice != null) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = state.statusNotice,
                    style = FitFolioEditorialText.tabularSpec.copy(
                        color = MaterialTheme.colorScheme.onSurface,
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("dock_command_agent_status"),
                )
                OutlinedButton(
                    onClick = onDismissProposal,
                    shape = RoundedCornerShape(4.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    modifier = Modifier.testTag("dock_command_agent_dismiss"),
                ) {
                    Text(
                        text = "Dismiss",
                        style = MaterialTheme.typography.labelMedium,
                    )
                }
            }
        } else if (state.response != null) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 220.dp)
                    .verticalScroll(rememberScrollState()),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = state.sanitizedHeadline,
                        style = FitFolioEditorialText.eyebrow,
                        color = semantic.bronzeAccent,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.testTag("dock_command_agent_headline"),
                    )
                    Text(
                        text = state.sanitizedSummary,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.testTag("dock_command_agent_summary"),
                    )
                }

                state.diffRows.forEachIndexed { index, diff ->
                    StaggeredEntrance(
                        key = "${state.lastQuery}_diff_$index",
                        index = index,
                    ) {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            HorizontalDivider(
                                thickness = 1.dp,
                                color = MaterialTheme.colorScheme.outlineVariant,
                                modifier = Modifier.testTag("dock_command_agent_diff_divider_$index"),
                            )
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 6.dp)
                                    .testTag("dock_command_agent_diff_row_$index"),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Column(
                                    modifier = Modifier
                                        .weight(1f)
                                        .padding(end = 8.dp),
                                    verticalArrangement = Arrangement.spacedBy(1.dp),
                                ) {
                                    Text(
                                        text = diff.actionLabel,
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    val swapDetail = buildString {
                                        if (!diff.previousLabel.isNullOrBlank() && !diff.nextLabel.isNullOrBlank()) {
                                            append(diff.previousLabel)
                                            append(" -> ")
                                            append(diff.nextLabel)
                                        } else if (!diff.nextLabel.isNullOrBlank()) {
                                            append(diff.nextLabel)
                                        } else if (!diff.previousLabel.isNullOrBlank()) {
                                            append(diff.previousLabel)
                                        }
                                        if (diff.reason.isNotBlank()) {
                                            if (isNotEmpty()) append(" · ")
                                            append(diff.reason)
                                        }
                                    }
                                    if (swapDetail.isNotBlank()) {
                                        Text(
                                            text = swapDetail,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                                if (diff.scoreDelta != 0.0) {
                                    val formattedDelta = if (diff.scoreDelta > 0.0) {
                                        String.format(Locale.US, "+%.1f", diff.scoreDelta)
                                    } else {
                                        String.format(Locale.US, "%.1f", diff.scoreDelta)
                                    }
                                    Text(
                                        text = formattedDelta,
                                        style = FitFolioEditorialText.tabularSpec.copy(
                                            color = if (diff.scoreDelta > 0.0) {
                                                semantic.bronzeAccent
                                            } else {
                                                MaterialTheme.colorScheme.onSurfaceVariant
                                            },
                                        ),
                                    )
                                }
                            }
                        }
                    }
                }

                HorizontalDivider(
                    thickness = 1.dp,
                    color = MaterialTheme.colorScheme.outlineVariant,
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (state.actionLabel.isNotBlank()) {
                        Button(
                            onClick = onConfirmAction,
                            shape = RoundedCornerShape(4.dp),
                            elevation = ButtonDefaults.buttonElevation(
                                defaultElevation = 0.dp,
                                pressedElevation = 0.dp,
                                focusedElevation = 0.dp,
                                hoveredElevation = 0.dp,
                                disabledElevation = 0.dp,
                            ),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.primary,
                                contentColor = MaterialTheme.colorScheme.onPrimary,
                            ),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                            modifier = Modifier
                                .defaultMinSize(minHeight = 36.dp)
                                .testTag("dock_command_agent_confirm"),
                        ) {
                            Text(
                                text = state.actionLabel,
                                style = MaterialTheme.typography.labelLarge,
                                maxLines = 1,
                            )
                        }
                    }
                    OutlinedButton(
                        onClick = onDismissProposal,
                        shape = RoundedCornerShape(4.dp),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                        modifier = Modifier
                            .defaultMinSize(minHeight = 36.dp)
                            .testTag("dock_command_agent_dismiss"),
                    ) {
                        Text(
                            text = "Dismiss",
                            style = MaterialTheme.typography.labelMedium,
                            maxLines = 1,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DockCommandQuickChip(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    OutlinedButton(
        onClick = onClick,
        shape = RoundedCornerShape(4.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.85f)),
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
        modifier = modifier
            .defaultMinSize(minHeight = 36.dp)
            .pressableScale(pressedScale = 0.95f),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
        )
    }
}

@Composable
private fun DockCaptureButton(
    isCommandOpen: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val semantic = FitFolioThemeTokens.semantic
    val view = LocalView.current
    val prefersReducedMotion = rememberPrefersReducedMotion()
    val iconRotation by animateFloatAsState(
        targetValue = if (isCommandOpen) 45f else 0f,
        animationSpec = if (prefersReducedMotion) snap() else FitFolioMotion.ExpressiveSpring,
        label = "dockOrbRotation",
    )
    val haloPhase: Float = if (prefersReducedMotion) {
        0f
    } else {
        val infinite = rememberInfiniteTransition(label = "dockOrbBreath")
        val phase by infinite.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 2800, easing = FitFolioMotion.EditorialEase),
                repeatMode = RepeatMode.Restart,
            ),
            label = "orbHaloPhase",
        )
        phase
    }

    Box(
        modifier = modifier
            .padding(horizontal = 4.dp)
            .size(54.dp),
        contentAlignment = Alignment.Center,
    ) {
        if (!prefersReducedMotion && haloPhase > 0.01f) {
            val haloColor = semantic.bronzeAccent
            Canvas(modifier = Modifier.fillMaxSize()) {
                val r = (size.minDimension * 0.42f) + (haloPhase * 6.dp.toPx())
                val a = ((1f - haloPhase) * 0.34f).coerceIn(0f, 0.34f)
                drawCircle(
                    color = haloColor.copy(alpha = a),
                    radius = r,
                    style = Stroke(width = 1.5.dp.toPx()),
                )
            }
        }
        Surface(
            shape = CircleShape,
            color = semantic.bronzeAccent,
            contentColor = semantic.onBronzeAccent,
            border = BorderStroke(1.5.dp, semantic.bronzeSoft.copy(alpha = 0.75f)),
            shadowElevation = DockShadowElevation,
            modifier = Modifier
                .size(48.dp)
                .clip(CircleShape)
                .testTag("dock_add_garment_orb")
                .combinedClickable(
                    role = Role.Button,
                    onClickLabel = "Add garment",
                    onLongClickLabel = "Toggle quick command strip",
                    onClick = {
                        AtelierHaptics.segmentTick(view)
                        onClick()
                    },
                    onLongClick = {
                        AtelierHaptics.confirm(view)
                        onLongClick()
                    },
                )
                .pressableScale(pressedScale = 0.92f),
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    painter = painterResource(R.drawable.ic_nav_add),
                    contentDescription = "Add garment",
                    tint = semantic.onBronzeAccent,
                    modifier = Modifier
                        .size(22.dp)
                        .graphicsLayer {
                            rotationZ = iconRotation
                        },
                )
            }
        }
    }
}

@Composable
private fun DockTabButton(
    tab: TopLevelTab,
    selected: Boolean,
    prefersReducedMotion: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val view = LocalView.current
    val tint by animateColorAsState(
        targetValue = if (selected) {
            MaterialTheme.colorScheme.primary
        } else {
            MaterialTheme.colorScheme.onSurfaceVariant
        },
        animationSpec = if (prefersReducedMotion) {
            snap()
        } else {
            tween(durationMillis = 180, easing = FitFolioMotion.EditorialEase)
        },
        label = "dockTint",
    )
    val iconScale by animateFloatAsState(
        targetValue = if (selected) 1.12f else 1.0f,
        animationSpec = if (prefersReducedMotion) snap() else FitFolioMotion.MagneticSpring,
        label = "dockIconScale",
    )
    val iconHopDp = remember { Animatable(0f) }
    LaunchedEffect(selected, prefersReducedMotion) {
        if (selected && !prefersReducedMotion) {
            iconHopDp.snapTo(-3.5f)
            iconHopDp.animateTo(0f, FitFolioMotion.MagneticSpring)
        } else {
            iconHopDp.snapTo(0f)
        }
    }

    Surface(
        onClick = {
            if (!selected) {
                AtelierHaptics.segmentTick(view)
            }
            onClick()
        },
        shape = RoundedCornerShape(16.dp),
        color = Color.Transparent,
        shadowElevation = 0.dp,
        modifier = modifier
            .defaultMinSize(minHeight = 52.dp)
            .testTag("dock_tab_${tab.name}")
            .semantics { this.selected = selected }
            .pressableScale(pressedScale = 0.94f),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 4.dp, vertical = 7.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Icon(
                painter = painterResource(tab.iconRes),
                contentDescription = null,
                tint = tint,
                modifier = Modifier
                    .size(20.dp)
                    .graphicsLayer {
                        scaleX = iconScale
                        scaleY = iconScale
                        translationY = iconHopDp.value.dp.toPx()
                    },
            )
            Text(
                text = stringResource(tab.labelRes),
                style = MaterialTheme.typography.labelSmall.copy(
                    fontSize = 11.sp,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                    letterSpacing = 0.1.sp,
                    fontFeatureSettings = "tnum",
                ),
                color = tint,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

private fun switchTopLevelTab(
    backStack: MutableList<NavKey>,
    target: FitFolioNavKey,
) {
    if (backStack.lastOrNull() == target) return
    while (backStack.size > 1) {
        backStack.removeLastOrNull()
    }
    if (target != MorningFeedKey) {
        backStack.add(target)
    }
}

private fun popIfPossible(backStack: MutableList<NavKey>) {
    if (backStack.size > 1) {
        backStack.removeLastOrNull()
    }
}

internal fun shouldShowBottomDock(key: NavKey?): Boolean =
    TopLevelTab.entries.any { it.key == key }
