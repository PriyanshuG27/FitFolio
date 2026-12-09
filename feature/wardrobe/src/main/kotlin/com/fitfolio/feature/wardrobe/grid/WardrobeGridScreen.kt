package com.fitfolio.feature.wardrobe.grid

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.fitfolio.core.model.CategoryDefault
import com.fitfolio.core.model.CategoryDefaults
import com.fitfolio.core.model.ColorBucket
import com.fitfolio.core.model.Garment
import com.fitfolio.core.model.GarmentSlot
import com.fitfolio.core.model.OccasionLane
import com.fitfolio.core.ui.R as CoreUiR
import com.fitfolio.core.ui.components.AtelierEmptyState
import com.fitfolio.core.ui.components.AtelierNoticeBanner
import com.fitfolio.core.ui.components.AtelierStudioCard
import com.fitfolio.core.ui.components.AtelierTopHeader
import com.fitfolio.core.ui.components.ColorDot
import com.fitfolio.core.ui.components.CutoutImage
import com.fitfolio.core.ui.components.EditorialSection
import com.fitfolio.core.ui.components.FullColorPaletteBottomSheet
import com.fitfolio.core.ui.components.displayName
import com.fitfolio.core.ui.theme.AtelierPulseIndicator
import com.fitfolio.core.ui.theme.AtelierScanVeil
import com.fitfolio.core.ui.theme.AtelierShimmerSurface
import com.fitfolio.core.ui.theme.EditorialUnderlinedTabs
import com.fitfolio.core.ui.theme.FitFolioEditorialText
import com.fitfolio.core.ui.theme.FitFolioMotion
import com.fitfolio.core.ui.theme.FitFolioThemeTokens
import com.fitfolio.core.ui.theme.StaggeredEntrance
import com.fitfolio.core.ui.theme.atelierGarmentSharedKey
import com.fitfolio.core.ui.theme.pressableScale
import com.fitfolio.core.ui.theme.rememberPrefersReducedMotion
import com.fitfolio.feature.wardrobe.batch.BatchIngestionProgress
import com.fitfolio.feature.wardrobe.components.EditorialChoiceButton

@Composable
fun WardrobeGridRoute(
    onAddGarment: () -> Unit,
    onOpenGarmentDetail: (String) -> Unit,
    onOpenLockBuilder: (String) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: WardrobeGridViewModel = hiltViewModel(),
    onOpenStoreScanner: () -> Unit = {},
    onOpenSettings: () -> Unit = {},
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    WardrobeGridScreen(
        uiState = uiState,
        modifier = modifier,
        onAddGarment = onAddGarment,
        onOpenGarmentDetail = onOpenGarmentDetail,
        onOpenLockBuilder = onOpenLockBuilder,
        onSelectSlotFilter = viewModel::selectSlotFilter,
        onSelectLaneFilter = viewModel::selectLaneFilter,
        onToggleLaundryOnly = viewModel::toggleLaundryOnly,
        onClearFilters = viewModel::clearFilters,
        onDidLaundry = viewModel::markDidLaundry,
        onCleanNow = viewModel::markCleanNow,
        onDismissStatus = viewModel::dismissStatusMessage,
        onOpenStoreScanner = onOpenStoreScanner,
        onOpenSettings = onOpenSettings,
        onOpenDraftReview = viewModel::openDraftReview,
        onDismissDraftReview = viewModel::dismissDraftReview,
        onSelectDraftIndex = viewModel::selectDraftIndex,
        onPreviousDraft = viewModel::previousDraft,
        onNextDraft = viewModel::nextDraft,
        onUpdateDraftName = viewModel::updateDraftName,
        onUpdateDraftSlot = viewModel::updateDraftSlot,
        onUpdateDraftCategoryPreset = viewModel::updateDraftCategoryPreset,
        onUpdateDraftPrimaryColor = viewModel::updateDraftPrimaryColor,
        onConfirmDraft = viewModel::confirmDraft,
        onConfirmAllDrafts = viewModel::confirmAllDrafts,
        onDiscardDraft = viewModel::discardDraft,
        onCancelBatchImport = viewModel::cancelBatchImport,
    )
}

@Composable
fun WardrobeGridScreen(
    uiState: WardrobeGridUiState,
    onAddGarment: () -> Unit,
    onOpenGarmentDetail: (String) -> Unit,
    onOpenLockBuilder: (String) -> Unit,
    onSelectSlotFilter: (GarmentSlot?) -> Unit,
    onSelectLaneFilter: (OccasionLane?) -> Unit,
    onToggleLaundryOnly: () -> Unit,
    onClearFilters: () -> Unit,
    onDidLaundry: () -> Unit,
    onCleanNow: (String) -> Unit,
    onDismissStatus: () -> Unit,
    modifier: Modifier = Modifier,
    onOpenStoreScanner: () -> Unit = {},
    onOpenSettings: () -> Unit = {},
    onOpenDraftReview: () -> Unit = {},
    onDismissDraftReview: () -> Unit = {},
    onSelectDraftIndex: (Int) -> Unit = {},
    onPreviousDraft: () -> Unit = {},
    onNextDraft: () -> Unit = {},
    onUpdateDraftName: (String, String) -> Unit = { _, _ -> },
    onUpdateDraftSlot: (String, GarmentSlot) -> Unit = { _, _ -> },
    onUpdateDraftCategoryPreset: (String, CategoryDefault) -> Unit = { _, _ -> },
    onUpdateDraftPrimaryColor: (String, ColorBucket) -> Unit = { _, _ -> },
    onConfirmDraft: (String) -> Unit = {},
    onConfirmAllDrafts: () -> Unit = {},
    onDiscardDraft: (String) -> Unit = {},
    onCancelBatchImport: () -> Unit = {},
) {
    val semantic = FitFolioThemeTokens.semantic

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            AtelierTopHeader(
                eyebrow = "WARDROBE",
                title = "Closet",
                subtitle = "${uiState.allItems.size} items · ${uiState.totalStockUnits} total units",
                actions = {
                    Surface(
                        onClick = onOpenStoreScanner,
                        shape = CircleShape,
                        color = semantic.studioCard,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f)),
                        shadowElevation = 1.dp,
                        modifier = Modifier
                            .defaultMinSize(minHeight = 36.dp)
                            .pressableScale(pressedScale = 0.95f),
                    ) {
                        Box(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = "Scan",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                            )
                        }
                    }
                    val laundryEnabled = !uiState.isUpdatingLaundry && uiState.allItems.isNotEmpty()
                    Surface(
                        onClick = onDidLaundry,
                        enabled = laundryEnabled,
                        shape = CircleShape,
                        color = semantic.studioCard,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f)),
                        shadowElevation = 1.dp,
                        modifier = Modifier
                            .defaultMinSize(minHeight = 36.dp)
                            .pressableScale(enabled = laundryEnabled, pressedScale = 0.95f),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 11.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            Icon(
                                painter = painterResource(CoreUiR.drawable.ic_fitfolio_laundry),
                                contentDescription = null,
                                tint = when {
                                    !laundryEnabled -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f)
                                    uiState.inLaundryCount > 0 -> semantic.laundryContent
                                    else -> semantic.bronzeAccent
                                },
                                modifier = Modifier.size(15.dp),
                            )
                            Text(
                                text = if (uiState.inLaundryCount > 0) {
                                    "Did Laundry (${uiState.inLaundryCount})"
                                } else {
                                    "Did Laundry"
                                },
                                style = MaterialTheme.typography.labelMedium,
                                color = if (laundryEnabled) {
                                    MaterialTheme.colorScheme.onSurface
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)
                                },
                                maxLines = 1,
                            )
                        }
                    }
                    Surface(
                        onClick = onOpenSettings,
                        shape = CircleShape,
                        color = semantic.studioCard,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f)),
                        shadowElevation = 1.dp,
                        modifier = Modifier
                            .size(38.dp)
                            .pressableScale(pressedScale = 0.92f),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                painter = painterResource(CoreUiR.drawable.ic_fitfolio_settings),
                                contentDescription = "Settings",
                                tint = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                },
            )
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            AtelierNoticeBanner(
                text = uiState.statusMessage,
                onDismiss = onDismissStatus,
            )

            // Primary slot underlined tabs
            val slotTabs = remember { listOf("All") + GarmentSlot.entries.map { it.displayName() } }
            val selectedSlotIndex = uiState.selectedSlot?.let { GarmentSlot.entries.indexOf(it) + 1 } ?: 0
            EditorialUnderlinedTabs(
                options = slotTabs,
                selectedIndex = selectedSlotIndex,
                onSelectIndex = { idx ->
                    if (idx == 0) {
                        if (uiState.selectedSlot != null) {
                            onSelectSlotFilter(null)
                        } else {
                            onClearFilters()
                        }
                    } else {
                        onSelectSlotFilter(GarmentSlot.entries[idx - 1])
                    }
                },
                scrollable = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp),
            )

            // Secondary laundry & occasion lane filter buttons
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                EditorialChoiceButton(
                    label = if (uiState.inLaundryCount > 0) {
                        "In Laundry (${uiState.inLaundryCount})"
                    } else {
                        "In Laundry"
                    },
                    selected = uiState.laundryOnly,
                    onClick = onToggleLaundryOnly,
                    textStyle = FitFolioEditorialText.tabularSpec,
                )
                listOf(
                    OccasionLane.COLLEGE,
                    OccasionLane.REGULAR,
                    OccasionLane.GYM,
                    OccasionLane.DATE,
                    OccasionLane.OUTING,
                ).forEach { lane ->
                    EditorialChoiceButton(
                        label = lane.displayName,
                        selected = uiState.selectedLane == lane,
                        onClick = { onSelectLaneFilter(lane) },
                        textStyle = MaterialTheme.typography.labelMedium,
                    )
                }
            }

            if (uiState.draftGarments.isNotEmpty() || uiState.batchProgress.isActive) {
                PendingDraftReviewBanner(
                    drafts = uiState.draftGarments,
                    activeDraftIndex = uiState.activeDraftIndex,
                    batchProgress = uiState.batchProgress,
                    isBusy = uiState.isProcessingDraftAction,
                    onOpenDraftReview = onOpenDraftReview,
                    onPreviousDraft = onPreviousDraft,
                    onNextDraft = onNextDraft,
                    onConfirmDraft = onConfirmDraft,
                    onDiscardDraft = onDiscardDraft,
                    onConfirmAllDrafts = onConfirmAllDrafts,
                    onCancelBatchImport = onCancelBatchImport,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 6.dp),
                )
            }

            when {
                uiState.isLoading -> {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center,
                    ) {
                        AtelierPulseIndicator()
                    }
                }

                uiState.allItems.isEmpty() -> {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center,
                    ) {
                        AtelierEmptyState(
                            eyebrow = "WARDROBE",
                            title = "Start your 14-day lazy closet",
                            body = "Snap clothes as you wear or fold them — ~10 seconds per piece on this device.",
                            primaryLabel = "Add First Garment",
                            onPrimaryClick = onAddGarment,
                            iconRes = CoreUiR.drawable.ic_fitfolio_garment,
                        )
                    }
                }

                uiState.filteredItems.isEmpty() -> {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center,
                    ) {
                        AtelierEmptyState(
                            eyebrow = "FILTERED VIEW",
                            title = "No garments match these filters",
                            body = "Try clearing the active slot, lane, or laundry filters to view your full collection.",
                            primaryLabel = "Reset Filters",
                            onPrimaryClick = onClearFilters,
                        )
                    }
                }

                else -> {
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(2),
                        contentPadding = PaddingValues(
                            start = 16.dp,
                            end = 16.dp,
                            top = 10.dp,
                            bottom = 104.dp,
                        ),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        itemsIndexed(
                            items = uiState.filteredItems,
                            key = { _, item -> item.garment.id },
                        ) { index, item ->
                            StaggeredEntrance(
                                key = item.garment.id,
                                index = index,
                                modifier = Modifier.animateItem(),
                            ) {
                                GarmentGridTile(
                                    item = item,
                                    onCardClick = { onOpenGarmentDetail(item.garment.id) },
                                    onLockClick = { onOpenLockBuilder(item.garment.id) },
                                    onCleanNowClick = { onCleanNow(item.garment.id) },
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    val activeDraft = uiState.activeDraft
    if (uiState.isDraftReviewOpen && activeDraft != null) {
        DraftReviewDeckSheet(
            draft = activeDraft,
            draftIndex = uiState.activeDraftIndex,
            totalDrafts = uiState.draftGarments.size,
            isBusy = uiState.isProcessingDraftAction,
            onDismiss = onDismissDraftReview,
            onPrevious = onPreviousDraft,
            onNext = onNextDraft,
            onUpdateName = { name -> onUpdateDraftName(activeDraft.id, name) },
            onSelectSlot = { slot -> onUpdateDraftSlot(activeDraft.id, slot) },
            onSelectPreset = { preset -> onUpdateDraftCategoryPreset(activeDraft.id, preset) },
            onSelectPrimaryColor = { color -> onUpdateDraftPrimaryColor(activeDraft.id, color) },
            onConfirmDraft = { onConfirmDraft(activeDraft.id) },
            onDiscardDraft = { onDiscardDraft(activeDraft.id) },
            onConfirmAllDrafts = onConfirmAllDrafts,
        )
    }
}

@Composable
private fun PendingDraftReviewBanner(
    drafts: List<Garment>,
    activeDraftIndex: Int,
    batchProgress: BatchIngestionProgress,
    isBusy: Boolean,
    onOpenDraftReview: () -> Unit,
    onPreviousDraft: () -> Unit,
    onNextDraft: () -> Unit,
    onConfirmDraft: (String) -> Unit,
    onDiscardDraft: (String) -> Unit,
    onConfirmAllDrafts: () -> Unit,
    onCancelBatchImport: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val semantic = FitFolioThemeTokens.semantic
    val haptics = LocalHapticFeedback.current
    val prefersReducedMotion = rememberPrefersReducedMotion()
    val activeDraft = drafts.getOrNull(activeDraftIndex)

    var lastDraftIndex by remember { mutableIntStateOf(activeDraftIndex) }
    val slideDirection = if (activeDraftIndex >= lastDraftIndex) 1 else -1
    LaunchedEffect(activeDraftIndex) {
        lastDraftIndex = activeDraftIndex
    }

    val animatedBatchProgress by animateFloatAsState(
        targetValue = batchProgress.progressFraction.coerceIn(0f, 1f),
        animationSpec = if (prefersReducedMotion) {
            snap()
        } else {
            tween(durationMillis = 260, easing = FitFolioMotion.EditorialEase)
        },
        label = "pendingBatchProgress",
    )
    val bannerBorderColor by animateColorAsState(
        targetValue = if (batchProgress.isActive) {
            semantic.bronzeAccent.copy(alpha = 0.65f)
        } else {
            semantic.bronzeAccent.copy(alpha = 0.35f)
        },
        animationSpec = if (prefersReducedMotion) snap() else tween(220, easing = FitFolioMotion.EditorialEase),
        label = "pendingBannerBorder",
    )

    EditorialSection(
        modifier = modifier,
        containerColor = semantic.bronzeSoft.copy(alpha = 0.40f),
        showTopDivider = false,
        showBottomDivider = true,
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 14.dp),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (drafts.isNotEmpty()) {
                            "Pending Review (${drafts.size})"
                        } else {
                            "Batch Import (${batchProgress.completedCount}/${batchProgress.totalCount})"
                        },
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    if (batchProgress.isActive) {
                        Text(
                            text = "Processed ${batchProgress.completedCount}/${batchProgress.totalCount} items · Review Drafts",
                            style = FitFolioEditorialText.tabularSpec,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    } else {
                        Text(
                            text = "Confirm tags or edit slots before adding to Morning Feed",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                if (drafts.isNotEmpty()) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        TextButton(
                            onClick = {
                                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                onConfirmAllDrafts()
                            },
                            enabled = !isBusy,
                        ) {
                            Text("Confirm All")
                        }
                        FilledTonalButton(
                            onClick = onOpenDraftReview,
                            enabled = !isBusy,
                            shape = RoundedCornerShape(12.dp),
                            elevation = ButtonDefaults.buttonElevation(
                                defaultElevation = 0.dp,
                                pressedElevation = 0.dp,
                            ),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                            modifier = Modifier.pressableScale(enabled = !isBusy, pressedScale = 0.96f),
                        ) {
                            Text("Review Deck", maxLines = 1)
                        }
                    }
                } else if (batchProgress.isActive) {
                    TextButton(onClick = onCancelBatchImport) {
                        Text("Cancel")
                    }
                }
            }

            if (batchProgress.isActive) {
                LinearProgressIndicator(
                    progress = { animatedBatchProgress },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(6.dp)
                        .clip(CircleShape),
                )
            }

            if (batchProgress.isActive && activeDraft == null) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Box(modifier = Modifier.size(56.dp)) {
                        AtelierShimmerSurface(
                            cornerRadius = 12.dp,
                            modifier = Modifier.size(56.dp),
                        )
                        AtelierScanVeil(
                            cornerRadius = 12.dp,
                            modifier = Modifier
                                .size(56.dp)
                                .testTag("batch_scan_veil"),
                        )
                    }
                    AtelierShimmerSurface(
                        cornerRadius = 12.dp,
                        modifier = Modifier
                            .weight(1f)
                            .height(42.dp),
                    )
                }
            }

            if (activeDraft != null) {
                AnimatedContent(
                    targetState = activeDraft,
                    contentKey = { it.id },
                    transitionSpec = {
                        if (prefersReducedMotion) {
                            (EnterTransition.None togetherWith ExitTransition.None)
                                .using(SizeTransform(clip = false))
                        } else {
                            val enter = slideInHorizontally(
                                animationSpec = tween(
                                    durationMillis = 240,
                                    easing = FitFolioMotion.EditorialEase,
                                ),
                            ) { width -> slideDirection * (width / 5) } + fadeIn(
                                animationSpec = tween(
                                    durationMillis = 220,
                                    easing = FitFolioMotion.EditorialEase,
                                ),
                            )
                            val exit = slideOutHorizontally(
                                animationSpec = tween(
                                    durationMillis = 180,
                                    easing = FitFolioMotion.EditorialEase,
                                ),
                            ) { width -> -slideDirection * (width / 6) } + fadeOut(
                                animationSpec = tween(
                                    durationMillis = 160,
                                    easing = FitFolioMotion.EditorialEase,
                                ),
                            )
                            (enter togetherWith exit).using(SizeTransform(clip = false))
                        }
                    },
                    label = "activeDraftBannerTransition",
                ) { shownDraft ->
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = semantic.studioCard,
                        border = BorderStroke(1.dp, bannerBorderColor),
                        shadowElevation = 0.dp,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(56.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(semantic.cutoutStage),
                            ) {
                                if (batchProgress.isActive) {
                                    AtelierShimmerSurface(
                                        cornerRadius = 12.dp,
                                        modifier = Modifier.size(56.dp),
                                    )
                                }
                                CutoutImage(
                                    imageCutoutPath = shownDraft.imageCutoutPath,
                                    contentDescription = shownDraft.name,
                                    slotFallback = shownDraft.slot,
                                    cornerRadius = 12.dp,
                                    showFrame = false,
                                    castShadow = true,
                                    modifier = Modifier
                                        .size(56.dp)
                                        .clickable(onClick = onOpenDraftReview),
                                )
                                if (batchProgress.isActive) {
                                    AtelierScanVeil(
                                        cornerRadius = 12.dp,
                                        modifier = Modifier
                                            .size(56.dp)
                                            .testTag("batch_scan_veil"),
                                    )
                                }
                            }
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .clickable(onClick = onOpenDraftReview),
                                verticalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                Text(
                                    text = shownDraft.name,
                                    style = MaterialTheme.typography.titleSmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    ColorDot(colorBucket = shownDraft.primaryColor, size = 10.dp)
                                    Text(
                                        text = "${shownDraft.slot.displayName()} · ${shownDraft.subCategory}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                if (drafts.size > 1) {
                                    Text(
                                        text = "Draft ${activeDraftIndex + 1} of ${drafts.size}",
                                        style = FitFolioEditorialText.tabularSpec,
                                        color = semantic.bronzeAccent,
                                    )
                                }
                            }
                            if (drafts.size > 1) {
                                IconButton(
                                    onClick = {
                                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        onPreviousDraft()
                                    },
                                    enabled = !isBusy,
                                    modifier = Modifier.size(32.dp),
                                ) {
                                    Icon(
                                        painter = painterResource(CoreUiR.drawable.ic_fitfolio_chevron_left),
                                        contentDescription = "Previous draft",
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                                IconButton(
                                    onClick = {
                                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        onNextDraft()
                                    },
                                    enabled = !isBusy,
                                    modifier = Modifier.size(32.dp),
                                ) {
                                    Icon(
                                        painter = painterResource(CoreUiR.drawable.ic_fitfolio_chevron_right),
                                        contentDescription = "Next draft",
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                            }
                            IconButton(
                                onClick = {
                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onDiscardDraft(shownDraft.id)
                                },
                                enabled = !isBusy,
                                modifier = Modifier.size(34.dp),
                            ) {
                                Icon(
                                    painter = painterResource(CoreUiR.drawable.ic_fitfolio_close),
                                    contentDescription = "Discard draft ${shownDraft.name}",
                                    tint = MaterialTheme.colorScheme.error,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                            Surface(
                                onClick = {
                                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                    onConfirmDraft(shownDraft.id)
                                },
                                enabled = !isBusy,
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.primary,
                                shadowElevation = 1.dp,
                                modifier = Modifier
                                    .size(34.dp)
                                    .pressableScale(enabled = !isBusy, pressedScale = 0.9f),
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        painter = painterResource(CoreUiR.drawable.ic_fitfolio_check),
                                        contentDescription = "Confirm draft ${shownDraft.name}",
                                        tint = MaterialTheme.colorScheme.onPrimary,
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
    }

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun DraftReviewDeckSheet(
    draft: Garment,
    draftIndex: Int,
    totalDrafts: Int,
    isBusy: Boolean,
    onDismiss: () -> Unit,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onUpdateName: (String) -> Unit,
    onSelectSlot: (GarmentSlot) -> Unit,
    onSelectPreset: (CategoryDefault) -> Unit,
    onSelectPrimaryColor: (ColorBucket) -> Unit,
    onConfirmDraft: () -> Unit,
    onDiscardDraft: () -> Unit,
    onConfirmAllDrafts: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val semantic = FitFolioThemeTokens.semantic
    val haptics = LocalHapticFeedback.current
    val prefersReducedMotion = rememberPrefersReducedMotion()
    val slotPresets = remember(draft.slot) { CategoryDefaults.forSlot(draft.slot) }
    var showColorPalette by remember { mutableStateOf(false) }

    var lastDraftIndex by remember { mutableIntStateOf(draftIndex) }
    val slideDirection = if (draftIndex >= lastDraftIndex) 1 else -1
    LaunchedEffect(draftIndex) {
        lastDraftIndex = draftIndex
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = MaterialTheme.shapes.extraLarge,
        containerColor = MaterialTheme.colorScheme.background,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "PENDING REVIEW ($totalDrafts)",
                        style = FitFolioEditorialText.eyebrow,
                        color = semantic.bronzeAccent,
                    )
                    Text(
                        text = "Draft ${draftIndex + 1} of $totalDrafts",
                        style = MaterialTheme.typography.headlineMedium,
                    )
                }
                if (totalDrafts > 1) {
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        IconButton(
                            onClick = {
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onPrevious()
                            },
                            enabled = !isBusy,
                        ) {
                            Icon(
                                painter = painterResource(CoreUiR.drawable.ic_fitfolio_chevron_left),
                                contentDescription = "Previous draft",
                                modifier = Modifier.size(18.dp),
                            )
                        }
                        IconButton(
                            onClick = {
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onNext()
                            },
                            enabled = !isBusy,
                        ) {
                            Icon(
                                painter = painterResource(CoreUiR.drawable.ic_fitfolio_chevron_right),
                                contentDescription = "Next draft",
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                }
            }

            AnimatedContent(
                targetState = draft,
                contentKey = { it.id },
                transitionSpec = {
                    if (prefersReducedMotion) {
                        (EnterTransition.None togetherWith ExitTransition.None)
                            .using(SizeTransform(clip = false))
                    } else {
                        val enter = slideInHorizontally(
                            animationSpec = tween(
                                durationMillis = 260,
                                easing = FitFolioMotion.EditorialEase,
                            ),
                        ) { width -> slideDirection * (width / 4) } + fadeIn(
                            animationSpec = tween(
                                durationMillis = 220,
                                easing = FitFolioMotion.EditorialEase,
                            ),
                        )
                        val exit = slideOutHorizontally(
                            animationSpec = tween(
                                durationMillis = 190,
                                easing = FitFolioMotion.EditorialEase,
                            ),
                        ) { width -> -slideDirection * (width / 5) } + fadeOut(
                            animationSpec = tween(
                                durationMillis = 160,
                                easing = FitFolioMotion.EditorialEase,
                            ),
                        )
                        (enter togetherWith exit).using(SizeTransform(clip = false))
                    }
                },
                label = "draftDeckPreviewTransition",
            ) { shownDraft ->
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(190.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(semantic.cutoutStage),
                ) {
                    AtelierShimmerSurface(
                        cornerRadius = 16.dp,
                        modifier = Modifier.fillMaxSize(),
                    )
                    CutoutImage(
                        imageCutoutPath = shownDraft.imageCutoutPath,
                        contentDescription = shownDraft.name,
                        slotFallback = shownDraft.slot,
                        cornerRadius = 16.dp,
                        showFrame = false,
                        castShadow = true,
                        modifier = Modifier.fillMaxSize(),
                    )
                    AtelierScanVeil(
                        cornerRadius = 16.dp,
                        modifier = Modifier
                            .fillMaxSize()
                            .testTag("draft_review_scan_veil")
                            .graphicsLayer { alpha = if (isBusy) 0.95f else 0.52f },
                    )
                }
            }

            OutlinedTextField(
                value = draft.name,
                onValueChange = onUpdateName,
                label = { Text("Draft label") },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth(),
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Color", style = MaterialTheme.typography.labelLarge)
                EditorialChoiceButton(
                    label = draft.primaryColor.displayName(),
                    selected = true,
                    onClick = { showColorPalette = true },
                    leadingIcon = { ColorDot(colorBucket = draft.primaryColor, size = 14.dp) },
                )
            }

            Text("Slot", style = MaterialTheme.typography.labelLarge)
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                GarmentSlot.entries.forEach { slot ->
                    EditorialChoiceButton(
                        label = slot.displayName(),
                        selected = draft.slot == slot,
                        onClick = { onSelectSlot(slot) },
                    )
                }
            }

            Text("Category", style = MaterialTheme.typography.labelLarge)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                slotPresets.forEach { preset ->
                    EditorialChoiceButton(
                        label = preset.subCategory,
                        selected = draft.subCategory == preset.subCategory,
                        onClick = { onSelectPreset(preset) },
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedButton(
                    onClick = {
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onDiscardDraft()
                    },
                    enabled = !isBusy,
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.7f)),
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(minHeight = 46.dp)
                        .pressableScale(enabled = !isBusy),
                ) {
                    Text("Discard")
                }
                Button(
                    onClick = {
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        onConfirmDraft()
                    },
                    enabled = !isBusy,
                    shape = RoundedCornerShape(14.dp),
                    elevation = ButtonDefaults.buttonElevation(
                        defaultElevation = 1.dp,
                        pressedElevation = 0.dp,
                    ),
                    modifier = Modifier
                        .weight(1.4f)
                        .defaultMinSize(minHeight = 46.dp)
                        .pressableScale(enabled = !isBusy),
                ) {
                    Icon(
                        painter = painterResource(CoreUiR.drawable.ic_fitfolio_check),
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Confirm Draft")
                }
            }

            if (totalDrafts > 1) {
                FilledTonalButton(
                    onClick = {
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        onConfirmAllDrafts()
                    },
                    enabled = !isBusy,
                    shape = RoundedCornerShape(14.dp),
                    elevation = ButtonDefaults.buttonElevation(
                        defaultElevation = 0.dp,
                        pressedElevation = 0.dp,
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 44.dp)
                        .pressableScale(enabled = !isBusy),
                ) {
                    Text("Confirm All ($totalDrafts)")
                }
            }
        }
    }

    if (showColorPalette) {
        FullColorPaletteBottomSheet(
            title = "Choose Draft Color",
            selectedColor = draft.primaryColor,
            allowClear = false,
            onSelectColor = { picked ->
                if (picked != null) {
                    onSelectPrimaryColor(picked)
                }
            },
            onDismiss = { showColorPalette = false },
        )
    }
}

@Composable
private fun GarmentGridTile(
    item: WardrobeGridItemUi,
    onCardClick: () -> Unit,
    onLockClick: () -> Unit,
    onCleanNowClick: () -> Unit,
) {
    val garment = item.garment
    val semantic = FitFolioThemeTokens.semantic

    AtelierStudioCard(
        containerColor = semantic.studioCard,
        cornerRadius = 20.dp,
        shadowElevation = 2.dp,
        contentPadding = PaddingValues(8.dp),
        onClick = onCardClick,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(172.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(semantic.cutoutStage),
            ) {
                CutoutImage(
                    imageCutoutPath = garment.imageCutoutPath,
                    contentDescription = garment.name,
                    slotFallback = garment.slot,
                    cornerRadius = 14.dp,
                    showFrame = false,
                    innerPadding = 6.dp,
                    castShadow = true,
                    sharedKey = atelierGarmentSharedKey(garment.id, "garment_hero"),
                    modifier = Modifier.fillMaxSize(),
                )
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp, vertical = 2.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = garment.name,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    ColorDot(colorBucket = garment.primaryColor, size = 10.dp)
                    garment.secondaryColor?.let { second ->
                        Spacer(modifier = Modifier.width(3.dp))
                        ColorDot(colorBucket = second, size = 10.dp)
                    }
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "F${garment.formality}",
                        style = FitFolioEditorialText.tabularSpec,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                    )
                    if (garment.stockCount > 1) {
                        Text(
                            text = " · ",
                            style = FitFolioEditorialText.tabularSpec,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            text = "${garment.stockCount}x",
                            style = FitFolioEditorialText.tabularSpec,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                        )
                    }
                    Text(
                        text = " · ",
                        style = FitFolioEditorialText.tabularSpec,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    val statusLabel = when {
                        item.isInLaundry && item.daysRemainingInLaundry > 0 ->
                            "Laundry ${item.daysRemainingInLaundry}d"
                        item.isInLaundry -> "Laundry"
                        else -> "Clean"
                    }
                    Text(
                        text = statusLabel,
                        style = FitFolioEditorialText.tabularSpec,
                        color = if (item.isInLaundry) {
                            semantic.laundryContent
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Surface(
                        onClick = onLockClick,
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        border = BorderStroke(
                            1.dp,
                            MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f),
                        ),
                        shadowElevation = 0.dp,
                        modifier = Modifier
                            .size(26.dp)
                            .pressableScale(pressedScale = 0.9f),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                painter = painterResource(CoreUiR.drawable.ic_fitfolio_lock),
                                contentDescription = "Build outfit with ${garment.name}",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(12.dp),
                            )
                        }
                    }
                }
            }

            if (item.isInLaundry) {
                OutlinedButton(
                    onClick = onCleanNowClick,
                    shape = CircleShape,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 5.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 34.dp),
                ) {
                    Text(
                        text = "Clean Now",
                        style = MaterialTheme.typography.labelMedium,
                    )
                }
            }
        }
    }
}
