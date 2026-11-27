package com.fitfolio.navigation

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.ui.NavDisplay
import com.fitfolio.R
import com.fitfolio.feature.morningfeed.MorningFeedRoute
import com.fitfolio.feature.wardrobe.add.AddGarmentRoute
import com.fitfolio.feature.wardrobe.backup.BackupRestoreRoute
import com.fitfolio.feature.wardrobe.detail.GarmentDetailRoute
import com.fitfolio.feature.wardrobe.grid.WardrobeGridRoute
import com.fitfolio.feature.wardrobe.lock.LockItemBuilderRoute

private enum class TopLevelTab(
    val key: FitFolioNavKey,
    @param:StringRes @get:StringRes val labelRes: Int,
    @param:DrawableRes @get:DrawableRes val iconRes: Int,
) {
    MORNING_FEED(MorningFeedKey, R.string.nav_morning_feed, R.drawable.ic_nav_feed),
    WARDROBE(WardrobeKey, R.string.nav_wardrobe, R.drawable.ic_nav_wardrobe),
    BACKUP(BackupRestoreKey, R.string.nav_backup, R.drawable.ic_nav_backup),
}

/**
 * Root Navigation 3 host backed by declarative Compose state ([rememberNavBackStack] + [NavDisplay]).
 */
@Composable
fun FitFolioNavHost(modifier: Modifier = Modifier) {
    val backStack = rememberNavBackStack(MorningFeedKey)
    val currentKey = backStack.lastOrNull()
    val showBottomBar = TopLevelTab.entries.any { it.key == currentKey }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        bottomBar = {
            if (showBottomBar) {
                NavigationBar {
                    TopLevelTab.entries.forEach { tab ->
                        val selected = currentKey == tab.key
                        NavigationBarItem(
                            selected = selected,
                            onClick = { switchTopLevelTab(backStack, tab.key) },
                            icon = {
                                Icon(
                                    painter = painterResource(tab.iconRes),
                                    contentDescription = stringResource(tab.labelRes),
                                )
                            },
                            label = { Text(stringResource(tab.labelRes)) },
                        )
                    }
                }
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
                    )
                }
                entry<WardrobeKey> {
                    WardrobeGridRoute(
                        onAddGarment = { backStack.add(AddGarmentKey) },
                        onOpenGarmentDetail = { id -> backStack.add(GarmentDetailKey(id)) },
                        onOpenLockBuilder = { id -> backStack.add(LockItemBuilderKey(id)) },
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
                    )
                }
                entry<BackupRestoreKey> {
                    BackupRestoreRoute()
                }
            },
        )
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
