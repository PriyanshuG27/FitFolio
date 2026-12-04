package com.fitfolio.navigation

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
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.ui.LocalNavAnimatedContentScope
import androidx.navigation3.ui.NavDisplay
import com.fitfolio.R
import com.fitfolio.core.ml.models.ModelManager
import com.fitfolio.core.ui.R as CoreUiR
import com.fitfolio.core.ui.theme.FitFolioMotion
import com.fitfolio.core.ui.theme.FitFolioThemeTokens
import com.fitfolio.core.ui.theme.LocalAtelierAnimatedVisibilityScope
import com.fitfolio.core.ui.theme.LocalAtelierSharedTransitionScope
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
import com.fitfolio.feature.wardrobe.backup.BackupRestoreRoute
import com.fitfolio.feature.wardrobe.detail.GarmentDetailRoute
import com.fitfolio.feature.wardrobe.grid.WardrobeGridRoute
import com.fitfolio.feature.wardrobe.lock.LockItemBuilderRoute
import com.fitfolio.feature.wardrobe.settings.SettingsRoute
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.launch
import javax.inject.Inject
import kotlin.math.roundToInt

private const val PREDICTIVE_EDGE_RIGHT = 1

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
        val enterOffsetSpec = tween<IntOffset>(
            durationMillis = 300,
            easing = FitFolioMotion.EditorialEase,
        )
        val enterAlphaSpec = tween<Float>(
            durationMillis = 300,
            easing = FitFolioMotion.EditorialEase,
        )
        val exitSpec = tween<Float>(
            durationMillis = 220,
            easing = FitFolioMotion.EditorialEase,
        )
        val exitOffsetSpec = tween<IntOffset>(
            durationMillis = 220,
            easing = FitFolioMotion.EditorialEase,
        )
        (slideInHorizontally(animationSpec = enterOffsetSpec) { fullWidth ->
            (fullWidth * 0.08f).roundToInt()
        } + fadeIn(animationSpec = enterAlphaSpec)) togetherWith
            (scaleOut(animationSpec = exitSpec, targetScale = 0.97f) +
                slideOutHorizontally(animationSpec = exitOffsetSpec) { fullWidth ->
                    -(fullWidth * 0.04f).roundToInt()
                } +
                fadeOut(animationSpec = exitSpec))
    }

/**
 * Reverse pop and predictive back route transition scaling the returning route back from 0.97f
 * while sliding the dismissed route cleanly away along the swipe direction.
 */
internal fun atelierPopTransition(
    prefersReducedMotion: Boolean,
    swipeEdge: Int? = null,
): ContentTransform =
    if (prefersReducedMotion) {
        EnterTransition.None togetherWith ExitTransition.None
    } else {
        val enterSpec = tween<Float>(
            durationMillis = 300,
            easing = FitFolioMotion.EditorialEase,
        )
        val enterOffsetSpec = tween<IntOffset>(
            durationMillis = 300,
            easing = FitFolioMotion.EditorialEase,
        )
        val exitOffsetSpec = tween<IntOffset>(
            durationMillis = 220,
            easing = FitFolioMotion.EditorialEase,
        )
        val exitAlphaSpec = tween<Float>(
            durationMillis = 220,
            easing = FitFolioMotion.EditorialEase,
        )
        val exitDirection = if (swipeEdge == PREDICTIVE_EDGE_RIGHT) -1 else 1
        (scaleIn(animationSpec = enterSpec, initialScale = 0.97f) +
            slideInHorizontally(animationSpec = enterOffsetSpec) { fullWidth ->
                -(fullWidth * 0.04f * exitDirection).roundToInt()
            } +
            fadeIn(animationSpec = enterSpec)) togetherWith
            (slideOutHorizontally(animationSpec = exitOffsetSpec) { fullWidth ->
                (fullWidth * 0.08f * exitDirection).roundToInt()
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
 * and styled with FitFolio's signature Atelier Linen dock + centered bronze capture orb.
 */
@Composable
fun FitFolioNavHost(
    modifier: Modifier = Modifier,
) {
    val startupGateViewModel: StartupGateViewModel = hiltViewModel()
    val initialRoute = remember {
        resolveInitialBackStack(
            hasCompletedOnboarding = startupGateViewModel.onboardingPreferences.hasCompletedOnboarding,
            hasCompletedModelOnboarding = startupGateViewModel.modelManager.hasCompletedModelOnboarding(),
            allFullStackReady = startupGateViewModel.modelManager.status.value.allFullStackReady,
        ).toTypedArray()
    }
    val backStack = rememberNavBackStack(*initialRoute)
    val navEntryProvider = remember(backStack) { fitFolioEntryProvider(backStack) }

    FitFolioNavShell(
        backStack = backStack,
        entryProvider = navEntryProvider,
        modifier = modifier,
    )
}

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
internal fun FitFolioNavShell(
    backStack: MutableList<NavKey>,
    entryProvider: (NavKey) -> NavEntry<NavKey>,
    modifier: Modifier = Modifier,
) {
    val currentKey = backStack.lastOrNull()
    val showBottomBar = shouldShowBottomDock(currentKey)
    val prefersReducedMotion = rememberPrefersReducedMotion()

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
                        slideInVertically(tween(240, easing = FitFolioMotion.EditorialEase)) { it / 2 }
                },
                exit = if (prefersReducedMotion) {
                    ExitTransition.None
                } else {
                    fadeOut(tween(160, easing = FitFolioMotion.EditorialEase)) +
                        slideOutVertically(tween(180, easing = FitFolioMotion.EditorialEase)) { it / 2 }
                },
            ) {
                AtelierFloatingBottomDock(
                    currentKey = currentKey,
                    onSelectTab = { key -> switchTopLevelTab(backStack, key) },
                    onQuickAddGarment = { backStack.add(AddGarmentKey) },
                )
            }
        },
    ) { innerPadding ->
        SharedTransitionLayout(
            modifier = Modifier.fillMaxSize(),
        ) {
            CompositionLocalProvider(
                LocalAtelierSharedTransitionScope provides this@SharedTransitionLayout,
            ) {
                NavDisplay(
                    backStack = backStack,
                    onBack = { popIfPossible(backStack) },
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                        .consumeWindowInsets(innerPadding),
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

private fun fitFolioEntryProvider(
    backStack: MutableList<NavKey>,
): (NavKey) -> NavEntry<NavKey> = entryProvider<NavKey> {
    entry<MorningFeedKey> {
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
    entry<WardrobeKey> {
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
            AddGarmentRoute(
                onBack = { popIfPossible(backStack) },
                onSaved = { popIfPossible(backStack) },
            )
        }
    }
    entry<GarmentDetailKey> { key ->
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
    entry<MannequinStudioKey> { key ->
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
internal fun AtelierFloatingBottomDock(
    currentKey: NavKey?,
    onSelectTab: (FitFolioNavKey) -> Unit,
    onQuickAddGarment: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val semantic = FitFolioThemeTokens.semantic
    val density = LocalDensity.current
    val prefersReducedMotion = rememberPrefersReducedMotion()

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

    Surface(
        color = semantic.studioCard.copy(alpha = 0.97f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        shadowElevation = 10.dp,
        shape = RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp),
        modifier = modifier
            .fillMaxWidth()
            .testTag("atelier_floating_bottom_dock"),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 10.dp, vertical = 6.dp),
        ) {
            val activeX = if (initialized) animX.value else (targetBounds?.x ?: 0f)
            val activeY = if (initialized) animY.value else (targetBounds?.y ?: 0f)
            val activeW = if (initialized) animW.value else (targetBounds?.width ?: 0f)
            val activeH = if (initialized) animH.value else (targetBounds?.height ?: 0f)

            if (activeTab != null && activeW > 0f && activeH > 0f) {
                Box(
                    modifier = Modifier
                        .absoluteOffset { IntOffset(activeX.roundToInt(), activeY.roundToInt()) }
                        .size(
                            width = with(density) { activeW.toDp() },
                            height = with(density) { activeH.toDp() },
                        )
                        .testTag("dock_active_capsule")
                        .clip(RoundedCornerShape(16.dp))
                        .background(semantic.bronzeSoft)
                        .border(
                            width = 1.dp,
                            color = semantic.bronzeAccent.copy(alpha = 0.42f),
                            shape = RoundedCornerShape(16.dp),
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

                CenterCaptureOrb(
                    prefersReducedMotion = prefersReducedMotion,
                    onClick = onQuickAddGarment,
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

@Composable
private fun CenterCaptureOrb(
    prefersReducedMotion: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val semantic = FitFolioThemeTokens.semantic
    val haptics = LocalHapticFeedback.current
    val auraScale: Float
    val auraAlpha: Float
    if (prefersReducedMotion) {
        auraScale = 1.07f
        auraAlpha = 0.24f
    } else {
        val infinite = rememberInfiniteTransition(label = "captureOrbAura")
        val animScale by infinite.animateFloat(
            initialValue = 1.0f,
            targetValue = 1.13f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 1900, easing = FitFolioMotion.SilkDrapeEase),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "captureOrbAuraScale",
        )
        val animAlpha by infinite.animateFloat(
            initialValue = 0.40f,
            targetValue = 0.12f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 1900, easing = FitFolioMotion.SilkDrapeEase),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "captureOrbAuraAlpha",
        )
        auraScale = animScale
        auraAlpha = animAlpha
    }

    // Signature center bronze orb inspired by luxury editorial closet apps
    Box(
        modifier = modifier
            .padding(horizontal = 2.dp)
            .size(62.dp),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .testTag("dock_capture_orb_aura"),
        ) {
            val baseRadius = 26.5.dp.toPx()
            drawCircle(
                color = semantic.bronzeAccent.copy(alpha = auraAlpha * 0.45f),
                radius = baseRadius * auraScale,
                style = Stroke(width = 3.dp.toPx()),
            )
            drawCircle(
                color = semantic.bronzeAccent.copy(alpha = auraAlpha),
                radius = baseRadius * (1.02f + (auraScale - 1f) * 0.65f),
                style = Stroke(width = 1.25.dp.toPx()),
            )
        }
        Surface(
            onClick = {
                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                onClick()
            },
            shape = CircleShape,
            color = semantic.bronzeAccent,
            contentColor = semantic.onBronzeAccent,
            shadowElevation = 6.dp,
            border = BorderStroke(2.5.dp, MaterialTheme.colorScheme.background),
            modifier = Modifier
                .size(54.dp)
                .testTag("dock_add_garment_orb")
                .pressableScale(pressedScale = 0.9f),
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    painter = painterResource(R.drawable.ic_nav_add),
                    contentDescription = "Add garment",
                    tint = semantic.onBronzeAccent,
                    modifier = Modifier.size(26.dp),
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
    val haptics = LocalHapticFeedback.current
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
        targetValue = if (selected) 1.08f else 1f,
        animationSpec = if (prefersReducedMotion) {
            snap()
        } else {
            FitFolioMotion.TactileSpring
        },
        label = "dockIconScale",
    )

    Surface(
        onClick = {
            if (!selected) {
                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            }
            onClick()
        },
        shape = RoundedCornerShape(16.dp),
        color = Color.Transparent,
        modifier = modifier
            .defaultMinSize(minHeight = 48.dp)
            .testTag("dock_tab_${tab.name}")
            .semantics { this.selected = selected }
            .pressableScale(pressedScale = 0.94f),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 4.dp, vertical = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Icon(
                painter = painterResource(tab.iconRes),
                contentDescription = stringResource(tab.labelRes),
                tint = tint,
                modifier = Modifier
                    .size(21.dp)
                    .graphicsLayer {
                        scaleX = iconScale
                        scaleY = iconScale
                    },
            )
            Text(
                text = stringResource(tab.labelRes),
                style = MaterialTheme.typography.labelSmall,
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
