package com.fitfolio.navigation

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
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
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.ui.NavDisplay
import com.fitfolio.R
import com.fitfolio.core.ui.R as CoreUiR
import com.fitfolio.core.ui.theme.FitFolioThemeTokens
import com.fitfolio.core.ui.theme.pressableScale
import com.fitfolio.feature.morningfeed.MorningFeedRoute
import com.fitfolio.feature.morningfeed.calendar.CalendarRoute
import com.fitfolio.feature.morningfeed.studio.MannequinStudioRoute
import com.fitfolio.feature.onboarding.FitFolioOnboardingPreferences
import com.fitfolio.feature.onboarding.OnboardingRoute
import com.fitfolio.feature.packing.PackingRoute
import com.fitfolio.feature.scanner.StoreScannerRoute
import com.fitfolio.feature.wardrobe.add.AddGarmentRoute
import com.fitfolio.feature.wardrobe.backup.BackupRestoreRoute
import androidx.compose.runtime.remember
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import com.fitfolio.core.ml.models.ModelManager
import com.fitfolio.feature.wardrobe.detail.GarmentDetailRoute
import com.fitfolio.feature.wardrobe.grid.WardrobeGridRoute
import com.fitfolio.feature.wardrobe.lock.LockItemBuilderRoute
import com.fitfolio.feature.wardrobe.settings.SettingsRoute
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject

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
    val currentKey = backStack.lastOrNull()
    val showBottomBar = shouldShowBottomDock(currentKey)

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        bottomBar = {
            AnimatedVisibility(
                visible = showBottomBar,
                enter = fadeIn(tween(180)) + slideInVertically(initialOffsetY = { it / 2 }),
                exit = fadeOut(tween(140)) + slideOutVertically(targetOffsetY = { it / 2 }),
            ) {
                AtelierFloatingBottomDock(
                    currentKey = currentKey,
                    onSelectTab = { key -> switchTopLevelTab(backStack, key) },
                    onQuickAddGarment = { backStack.add(AddGarmentKey) },
                )
            }
        },
    ) { innerPadding ->
        NavDisplay(
            backStack = backStack,
            onBack = { popIfPossible(backStack) },
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .consumeWindowInsets(innerPadding),
            entryProvider = entryProvider {
                entry<MorningFeedKey> {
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
                entry<WardrobeKey> {
                    WardrobeGridRoute(
                        onAddGarment = { backStack.add(AddGarmentKey) },
                        onOpenGarmentDetail = { id -> backStack.add(GarmentDetailKey(id)) },
                        onOpenLockBuilder = { id -> backStack.add(LockItemBuilderKey(id)) },
                        onOpenStoreScanner = { switchTopLevelTab(backStack, StoreScannerKey) },
                        onOpenSettings = { backStack.add(SettingsKey) },
                    )
                }
                entry<CalendarKey> {
                    CalendarRoute(
                        onBack = { switchTopLevelTab(backStack, MorningFeedKey) },
                        onOpenGarmentDetail = { id -> backStack.add(GarmentDetailKey(id)) },
                        onOpenMannequinStudio = { planned -> backStack.add(planned.toMannequinStudioKey()) },
                    )
                }
                entry<StoreScannerKey> {
                    StoreScannerRoute(
                        onOpenGarmentDetail = { id -> backStack.add(GarmentDetailKey(id)) },
                    )
                }
                entry<AddGarmentKey> {
                    AddGarmentRoute(
                        onBack = { popIfPossible(backStack) },
                        onSaved = { popIfPossible(backStack) },
                    )
                }
                entry<GarmentDetailKey> { key ->
                    GarmentDetailRoute(
                        garmentId = key.garmentId,
                        onBack = { popIfPossible(backStack) },
                        onDeleted = { popIfPossible(backStack) },
                        onBuildOutfitWithThis = { id -> backStack.add(LockItemBuilderKey(id)) },
                    )
                }
                entry<LockItemBuilderKey> { key ->
                    LockItemBuilderRoute(
                        garmentId = key.garmentId,
                        onBack = { popIfPossible(backStack) },
                        onOpenGarmentDetail = { id -> backStack.add(GarmentDetailKey(id)) },
                        onOpenMannequinStudio = { id, slot ->
                            backStack.add(lockBuilderToMannequinStudioKey(id, slot))
                        },
                    )
                }
                entry<MannequinStudioKey> { key ->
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
                entry<BackupRestoreKey> {
                    BackupRestoreRoute(
                        onBack = { popIfPossible(backStack) },
                    )
                }
                entry<SettingsKey> {
                    SettingsRoute(
                        onBack = { popIfPossible(backStack) },
                        onOpenFaceScan = { backStack.add(OnboardingKey(startInCalibration = false)) },
                        onOpenColorCalibration = { backStack.add(OnboardingKey(startInCalibration = true)) },
                        onOpenTripPacking = { backStack.add(PackingKey) },
                        onOpenBackupRestore = { backStack.add(BackupRestoreKey) },
                    )
                }
                entry<OnboardingKey> { key ->
                    OnboardingRoute(
                        startInCalibration = key.startInCalibration,
                        startWithAiSetup = key.startWithAiSetup,
                        startWithWelcome = key.startWithWelcome,
                        onBack = { popIfPossible(backStack) },
                        onDone = { popIfPossible(backStack) },
                    )
                }
                entry<PackingKey> {
                    PackingRoute(
                        onBack = { popIfPossible(backStack) },
                        onOpenGarmentDetail = { id -> backStack.add(GarmentDetailKey(id)) },
                    )
                }
            },
        )
    }
}

@Composable
private fun AtelierFloatingBottomDock(
    currentKey: NavKey?,
    onSelectTab: (FitFolioNavKey) -> Unit,
    onQuickAddGarment: () -> Unit,
) {
    val semantic = FitFolioThemeTokens.semantic
    val haptics = LocalHapticFeedback.current

    Surface(
        color = semantic.studioCard.copy(alpha = 0.97f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        shadowElevation = 10.dp,
        shape = RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceAround,
        ) {
            DockTabButton(
                tab = TopLevelTab.MORNING_FEED,
                selected = currentKey == TopLevelTab.MORNING_FEED.key,
                onClick = { onSelectTab(TopLevelTab.MORNING_FEED.key) },
                modifier = Modifier.weight(1f),
            )
            DockTabButton(
                tab = TopLevelTab.WARDROBE,
                selected = currentKey == TopLevelTab.WARDROBE.key,
                onClick = { onSelectTab(TopLevelTab.WARDROBE.key) },
                modifier = Modifier.weight(1f),
            )

            // Signature center bronze orb inspired by luxury editorial closet apps
            Box(
                modifier = Modifier.padding(horizontal = 6.dp),
                contentAlignment = Alignment.Center,
            ) {
                Surface(
                    onClick = {
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        onQuickAddGarment()
                    },
                    shape = CircleShape,
                    color = semantic.bronzeAccent,
                    contentColor = semantic.onBronzeAccent,
                    shadowElevation = 6.dp,
                    border = BorderStroke(2.5.dp, MaterialTheme.colorScheme.background),
                    modifier = Modifier
                        .size(54.dp)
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

            DockTabButton(
                tab = TopLevelTab.CALENDAR,
                selected = currentKey == TopLevelTab.CALENDAR.key,
                onClick = { onSelectTab(TopLevelTab.CALENDAR.key) },
                modifier = Modifier.weight(1f),
            )
            DockTabButton(
                tab = TopLevelTab.SCANNER,
                selected = currentKey == TopLevelTab.SCANNER.key,
                onClick = { onSelectTab(TopLevelTab.SCANNER.key) },
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun DockTabButton(
    tab: TopLevelTab,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val semantic = FitFolioThemeTokens.semantic
    val tint by animateColorAsState(
        targetValue = if (selected) {
            MaterialTheme.colorScheme.primary
        } else {
            MaterialTheme.colorScheme.onSurfaceVariant
        },
        animationSpec = tween(180),
        label = "dockTint",
    )
    val pillBg by animateColorAsState(
        targetValue = if (selected) semantic.bronzeSoft else MaterialTheme.colorScheme.surface.copy(alpha = 0f),
        animationSpec = tween(180),
        label = "dockPill",
    )

    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(16.dp),
        color = pillBg,
        modifier = modifier
            .defaultMinSize(minHeight = 48.dp)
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
                modifier = Modifier.size(21.dp),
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
