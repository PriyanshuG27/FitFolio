package com.fitfolio.feature.wardrobe.grid

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.fitfolio.core.model.CategoryDefault
import com.fitfolio.core.model.CategoryDefaults
import com.fitfolio.core.model.ColorBucket
import com.fitfolio.core.model.DormantGemChallenge
import com.fitfolio.core.model.Garment
import com.fitfolio.core.model.GarmentSlot
import com.fitfolio.core.model.OccasionLane
import com.fitfolio.core.model.TripPack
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
import com.fitfolio.core.ui.theme.AtelierHaptics
import com.fitfolio.core.ui.theme.AtelierPulseIndicator
import com.fitfolio.core.ui.theme.AtelierScanVeil
import com.fitfolio.core.ui.theme.AtelierShimmerSurface
import com.fitfolio.core.ui.theme.EditorialUnderlinedTabs
import com.fitfolio.core.ui.theme.FitFolioEditorialText
import com.fitfolio.core.ui.theme.FitFolioMotion
import com.fitfolio.core.ui.theme.FitFolioThemeTokens
import com.fitfolio.core.ui.theme.InstrumentSerifFontFamily
import com.fitfolio.core.ui.theme.ProvideAtelierHazeState
import com.fitfolio.core.ui.theme.StaggeredEntrance
import com.fitfolio.core.ui.theme.atelierContainerBounds
import com.fitfolio.core.ui.theme.atelierGarmentCardSharedKey
import com.fitfolio.core.ui.theme.atelierGarmentSharedKey
import com.fitfolio.core.ui.theme.atelierGlassContentSource
import com.fitfolio.core.ui.theme.atelierGlassSurface
import com.fitfolio.core.ui.theme.editorialBottomEdgeFade
import com.fitfolio.core.ui.theme.pressableScale
import com.fitfolio.core.ui.theme.rememberAtelierScreenHazeState
import com.fitfolio.core.ui.theme.rememberPrefersReducedMotion
import com.fitfolio.feature.wardrobe.batch.BatchIngestionProgress
import com.fitfolio.feature.wardrobe.components.EditorialChoiceButton
import kotlin.math.abs
import kotlin.math.roundToInt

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
        onEnterSelectionMode = viewModel::enterSelectionMode,
        onToggleGarmentSelection = viewModel::toggleGarmentSelection,
        onSelectAllVisible = viewModel::selectAllVisible,
        onClearSelection = viewModel::clearSelection,
        onBatchClean = viewModel::markSelectedClean,
        onBatchLaundry = viewModel::markSelectedInLaundry,
        onBatchPack = viewModel::requestBatchPack,
        onPackSelectedIntoTrip = viewModel::packSelectedIntoTrip,
        onDismissBatchPackPicker = viewModel::dismissBatchPackPicker,
        onRequestBatchDelete = viewModel::requestBatchDelete,
        onDismissBatchDelete = viewModel::dismissBatchDelete,
        onConfirmBatchDelete = viewModel::confirmBatchDelete,
        onPlanDormantChallenge = viewModel::planDormantGemChallenge,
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
    onEnterSelectionMode: (String?) -> Unit = {},
    onToggleGarmentSelection: (String) -> Unit = {},
    onSelectAllVisible: () -> Unit = {},
    onClearSelection: () -> Unit = {},
    onBatchClean: () -> Unit = {},
    onBatchLaundry: () -> Unit = {},
    onBatchPack: () -> Unit = {},
    onPackSelectedIntoTrip: (String?) -> Unit = {},
    onDismissBatchPackPicker: () -> Unit = {},
    onRequestBatchDelete: () -> Unit = {},
    onDismissBatchDelete: () -> Unit = {},
    onConfirmBatchDelete: () -> Unit = {},
    onPlanDormantChallenge: () -> Unit = {},
) {
    val semantic = FitFolioThemeTokens.semantic
    val view = LocalView.current
    val gridHazeState = rememberAtelierScreenHazeState()

    BackHandler(enabled = uiState.isSelectionMode) {
        onClearSelection()
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            AtelierTopHeader(
                eyebrow = "WARDROBE",
                title = "Closet",
                subtitle = if (uiState.isSelectionMode) {
                    "${uiState.selectedGarmentIds.size} selected · ${uiState.filteredItems.size} shown"
                } else {
                    "${uiState.allItems.size} items · ${uiState.totalStockUnits} total units"
                },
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
        bottomBar = {
            AnimatedVisibility(
                visible = uiState.selectedGarmentIds.isNotEmpty(),
                enter = fadeIn(tween(180)) + expandVertically(),
                exit = fadeOut(tween(140)) + shrinkVertically(),
            ) {
                ProvideAtelierHazeState(gridHazeState) {
                    WardrobeBatchActionBar(
                        selectedCount = uiState.selectedGarmentIds.size,
                        isBusy = uiState.isBatchActionBusy,
                        onClearSelection = onClearSelection,
                        onBatchClean = onBatchClean,
                        onBatchLaundry = onBatchLaundry,
                        onBatchPack = onBatchPack,
                        onRequestBatchDelete = onRequestBatchDelete,
                    )
                }
            }
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(top = innerPadding.calculateTopPadding())
                .atelierGlassContentSource(gridHazeState)
                .editorialBottomEdgeFade(fadeHeight = 32.dp),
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

            // Secondary selection, laundry & occasion lane toolbar buttons
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (uiState.allItems.isNotEmpty()) {
                    EditorialChoiceButton(
                        label = if (uiState.isSelectionMode) {
                            "Done (${uiState.selectedGarmentIds.size})"
                        } else {
                            "Select"
                        },
                        selected = uiState.isSelectionMode,
                        onClick = {
                            AtelierHaptics.segmentTick(view)
                            if (uiState.isSelectionMode) {
                                onClearSelection()
                            } else {
                                onEnterSelectionMode(null)
                            }
                        },
                        textStyle = FitFolioEditorialText.tabularSpec,
                        modifier = Modifier.testTag("wardrobe_select_mode_button"),
                    )
                    if (uiState.isSelectionMode && uiState.filteredItems.isNotEmpty()) {
                        EditorialChoiceButton(
                            label = "Select All",
                            selected = uiState.filteredItems.all { it.garment.id in uiState.selectedGarmentIds },
                            onClick = {
                                AtelierHaptics.segmentTick(view)
                                onSelectAllVisible()
                            },
                            textStyle = MaterialTheme.typography.labelMedium,
                            modifier = Modifier.testTag("wardrobe_select_all_button"),
                        )
                    }
                }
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

            val hasPendingBanner = uiState.draftGarments.isNotEmpty() || uiState.batchProgress.isActive
            if (hasPendingBanner) {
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

            val activeChallenge = if (!uiState.isSelectionMode) {
                uiState.dormantGemChallenge?.takeIf { it.days.isNotEmpty() }
            } else {
                null
            }
            if (activeChallenge != null && !hasPendingBanner) {
                DormantGemChallengeStrip(
                    challenge = activeChallenge,
                    isPlanning = uiState.isPlanningChallenge,
                    onPlanChallenge = onPlanDormantChallenge,
                    onOpenGarmentDetail = onOpenGarmentDetail,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp),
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
                            bottom = if (uiState.isSelectionMode) 168.dp else 124.dp,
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
                                    isSelectionMode = uiState.isSelectionMode,
                                    isSelected = item.garment.id in uiState.selectedGarmentIds,
                                    onCardClick = {
                                        if (uiState.isSelectionMode) {
                                            AtelierHaptics.segmentTick(view)
                                            onToggleGarmentSelection(item.garment.id)
                                        } else {
                                            onOpenGarmentDetail(item.garment.id)
                                        }
                                    },
                                    onCardLongClick = {
                                        AtelierHaptics.gestureStart(view)
                                        if (uiState.isSelectionMode) {
                                            onToggleGarmentSelection(item.garment.id)
                                        } else {
                                            onEnterSelectionMode(item.garment.id)
                                        }
                                    },
                                    onLockClick = { onOpenLockBuilder(item.garment.id) },
                                    onCleanNowClick = { onCleanNow(item.garment.id) },
                                )
                            }
                        }
                        if (activeChallenge != null && hasPendingBanner) {
                            item(
                                key = "dormant_gem_challenge_footer",
                                span = { GridItemSpan(maxLineSpan) },
                            ) {
                                DormantGemChallengeStrip(
                                    challenge = activeChallenge,
                                    isPlanning = uiState.isPlanningChallenge,
                                    onPlanChallenge = onPlanDormantChallenge,
                                    onOpenGarmentDetail = onOpenGarmentDetail,
                                    modifier = Modifier.fillMaxWidth(),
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

    if (uiState.showBatchDeleteConfirm && uiState.selectedGarmentIds.isNotEmpty()) {
        BatchDeleteConfirmDialog(
            selectedCount = uiState.selectedGarmentIds.size,
            isBusy = uiState.isBatchActionBusy,
            onConfirm = onConfirmBatchDelete,
            onDismiss = onDismissBatchDelete,
        )
    }

    if (uiState.showBatchPackPicker && uiState.selectedGarmentIds.isNotEmpty()) {
        BatchPackPickerDialog(
            selectedCount = uiState.selectedGarmentIds.size,
            tripPacks = uiState.tripPacks,
            isBusy = uiState.isBatchActionBusy,
            onSelectPack = { packId -> onPackSelectedIntoTrip(packId) },
            onCreateNewPack = { onPackSelectedIntoTrip(null) },
            onDismiss = onDismissBatchPackPicker,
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
        containerColor = semantic.cutoutStage,
        showTopDivider = false,
        showBottomDivider = true,
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top,
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    Text(
                        text = if (drafts.isNotEmpty()) {
                            "Pending Review (${drafts.size})"
                        } else {
                            "Batch Import (${batchProgress.completedCount}/${batchProgress.totalCount})"
                        },
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (batchProgress.isActive) {
                        val splitSuffix = if (batchProgress.splitPhotoCount > 0) {
                            " · ${batchProgress.splitPhotoCount} split"
                        } else {
                            ""
                        }
                        Text(
                            text = "Processed ${batchProgress.completedCount}/${batchProgress.totalCount} photos$splitSuffix · Review Drafts",
                            style = FitFolioEditorialText.tabularSpec,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    } else {
                        Text(
                            text = "Confirm tags or edit slots before adding to Morning Feed",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                        )
                    }
                }
                if (batchProgress.isActive) {
                    Spacer(modifier = Modifier.width(8.dp))
                    TextButton(onClick = onCancelBatchImport) {
                        Text("Cancel", maxLines = 1)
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
                        shape = RoundedCornerShape(16.dp),
                        color = semantic.studioCard,
                        border = BorderStroke(1.dp, bannerBorderColor),
                        shadowElevation = 0.dp,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(60.dp)
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(semantic.cutoutStage),
                                ) {
                                    if (batchProgress.isActive) {
                                        AtelierShimmerSurface(
                                            cornerRadius = 12.dp,
                                            modifier = Modifier.size(60.dp),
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
                                            .size(60.dp)
                                            .clickable(onClick = onOpenDraftReview),
                                    )
                                    if (batchProgress.isActive) {
                                        AtelierScanVeil(
                                            cornerRadius = 12.dp,
                                            modifier = Modifier
                                                .size(60.dp)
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
                                    if (drafts.size > 1) {
                                        Text(
                                            text = "Draft ${activeDraftIndex + 1} of ${drafts.size}",
                                            style = FitFolioEditorialText.tabularSpec,
                                            color = semantic.bronzeAccent,
                                        )
                                    }
                                    Text(
                                        text = shownDraft.name,
                                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 2,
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
                                }
                            }

                            HorizontalDivider(
                                thickness = 1.dp,
                                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
                            )

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                if (drafts.size > 1) {
                                    Row(
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Surface(
                                            onClick = {
                                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                onPreviousDraft()
                                            },
                                            enabled = !isBusy,
                                            shape = CircleShape,
                                            color = semantic.cutoutStage,
                                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f)),
                                            shadowElevation = 0.dp,
                                            modifier = Modifier
                                                .size(34.dp)
                                                .semantics { contentDescription = "Previous draft" },
                                        ) {
                                            Box(contentAlignment = Alignment.Center) {
                                                Icon(
                                                    painter = painterResource(CoreUiR.drawable.ic_fitfolio_chevron_left),
                                                    contentDescription = null,
                                                    modifier = Modifier.size(16.dp),
                                                )
                                            }
                                        }
                                        Surface(
                                            onClick = {
                                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                onNextDraft()
                                            },
                                            enabled = !isBusy,
                                            shape = CircleShape,
                                            color = semantic.cutoutStage,
                                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f)),
                                            shadowElevation = 0.dp,
                                            modifier = Modifier
                                                .size(34.dp)
                                                .semantics { contentDescription = "Next draft" },
                                        ) {
                                            Box(contentAlignment = Alignment.Center) {
                                                Icon(
                                                    painter = painterResource(CoreUiR.drawable.ic_fitfolio_chevron_right),
                                                    contentDescription = null,
                                                    modifier = Modifier.size(16.dp),
                                                )
                                            }
                                        }
                                    }
                                } else {
                                    Text(
                                        text = "Tap preview to edit details",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }

                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Surface(
                                        onClick = {
                                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            onDiscardDraft(shownDraft.id)
                                        },
                                        enabled = !isBusy,
                                        shape = CircleShape,
                                        color = semantic.cutoutStage,
                                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f)),
                                        shadowElevation = 0.dp,
                                        modifier = Modifier
                                            .size(34.dp)
                                            .semantics { contentDescription = "Discard draft ${shownDraft.name}" },
                                    ) {
                                        Box(contentAlignment = Alignment.Center) {
                                            Icon(
                                                painter = painterResource(CoreUiR.drawable.ic_fitfolio_close),
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.error,
                                                modifier = Modifier.size(16.dp),
                                            )
                                        }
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
                                            .defaultMinSize(minHeight = 34.dp)
                                            .pressableScale(enabled = !isBusy, pressedScale = 0.94f),
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                                        ) {
                                            Icon(
                                                painter = painterResource(CoreUiR.drawable.ic_fitfolio_check),
                                                contentDescription = "Confirm draft ${shownDraft.name}",
                                                tint = MaterialTheme.colorScheme.onPrimary,
                                                modifier = Modifier.size(15.dp),
                                            )
                                            Text(
                                                text = "Confirm",
                                                style = MaterialTheme.typography.labelMedium,
                                                color = MaterialTheme.colorScheme.onPrimary,
                                                maxLines = 1,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            if (drafts.isNotEmpty()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    OutlinedButton(
                        onClick = {
                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                            onConfirmAllDrafts()
                        },
                        enabled = !isBusy,
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.7f)),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        modifier = Modifier
                            .weight(1f)
                            .defaultMinSize(minHeight = 36.dp)
                            .pressableScale(enabled = !isBusy, pressedScale = 0.97f),
                    ) {
                        Text("Confirm All", maxLines = 1)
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
                        modifier = Modifier
                            .weight(1f)
                            .defaultMinSize(minHeight = 36.dp)
                            .pressableScale(enabled = !isBusy, pressedScale = 0.97f),
                    ) {
                        Text("Review Deck", maxLines = 1)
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
    val sheetState = rememberBottomSheetState(
        initialValue = SheetValue.Hidden,
        enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
    )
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

            val density = LocalDensity.current
            val swipeThresholdPx = with(density) { 84.dp.toPx() }
            var dragOffsetX by remember(draft.id) { mutableFloatStateOf(0f) }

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
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(190.dp)
                            .testTag("wardrobe_draft_swipe_card")
                            .pointerInput(shownDraft.id, isBusy) {
                                if (isBusy) return@pointerInput
                                detectHorizontalDragGestures(
                                    onDragEnd = {
                                        when {
                                            dragOffsetX >= swipeThresholdPx -> {
                                                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                                dragOffsetX = 0f
                                                onConfirmDraft()
                                            }
                                            dragOffsetX <= -swipeThresholdPx -> {
                                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                dragOffsetX = 0f
                                                onDiscardDraft()
                                            }
                                            else -> dragOffsetX = 0f
                                        }
                                    },
                                    onDragCancel = { dragOffsetX = 0f },
                                ) { change, dragAmount ->
                                    change.consume()
                                    dragOffsetX += dragAmount
                                }
                            },
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .graphicsLayer {
                                    translationX = dragOffsetX
                                    rotationZ = (dragOffsetX / 36f).coerceIn(-6f, 6f)
                                }
                                .clip(RoundedCornerShape(6.dp))
                                .background(semantic.cutoutStage)
                                .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(6.dp)),
                        ) {
                        AtelierShimmerSurface(
                            cornerRadius = 6.dp,
                            modifier = Modifier.fillMaxSize(),
                        )
                        CutoutImage(
                            imageCutoutPath = shownDraft.imageCutoutPath,
                            contentDescription = shownDraft.name,
                            slotFallback = shownDraft.slot,
                            cornerRadius = 6.dp,
                            showFrame = false,
                            castShadow = false,
                            modifier = Modifier.fillMaxSize(),
                        )
                        AtelierScanVeil(
                            cornerRadius = 6.dp,
                            modifier = Modifier
                                .fillMaxSize()
                                .testTag("draft_review_scan_veil")
                                .graphicsLayer { alpha = if (isBusy) 0.95f else 0.52f },
                        )
                        if (abs(dragOffsetX) > 24f) {
                            val isApprove = dragOffsetX > 0f
                            Text(
                                text = if (isApprove) "APPROVE" else "DISCARD",
                                style = FitFolioEditorialText.eyebrow,
                                color = if (isApprove) semantic.scorePositiveContent else MaterialTheme.colorScheme.error,
                                modifier = Modifier
                                    .align(if (isApprove) Alignment.TopStart else Alignment.TopEnd)
                                    .padding(10.dp),
                            )
                        }
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = "Swipe left: Discard",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            text = "Swipe right: Approve",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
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
                    shape = RoundedCornerShape(4.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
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
                    shape = RoundedCornerShape(4.dp),
                    elevation = ButtonDefaults.buttonElevation(
                        defaultElevation = 0.dp,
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
                    shape = RoundedCornerShape(4.dp),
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
private fun WardrobeBatchActionBar(
    selectedCount: Int,
    isBusy: Boolean,
    onClearSelection: () -> Unit,
    onBatchClean: () -> Unit,
    onBatchLaundry: () -> Unit,
    onBatchPack: () -> Unit,
    onRequestBatchDelete: () -> Unit,
) {
    val semantic = FitFolioThemeTokens.semantic
    val view = LocalView.current
    val batchBarShape = RoundedCornerShape(24.dp)

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 14.dp, vertical = 10.dp),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .shadow(6.dp, batchBarShape, clip = false)
                .atelierGlassSurface(
                    shape = batchBarShape,
                    tintColor = semantic.studioCard.copy(alpha = 0.72f),
                    borderColor = semantic.bronzeAccent.copy(alpha = 0.30f),
                )
                .testTag("wardrobe_batch_action_bar"),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "$selectedCount selected",
                        style = FitFolioEditorialText.tabularSpec,
                        color = semantic.bronzeAccent,
                        modifier = Modifier.testTag("wardrobe_batch_selected_count"),
                    )
                    TextButton(
                        onClick = {
                            AtelierHaptics.segmentTick(view)
                            onClearSelection()
                        },
                        enabled = !isBusy,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                        modifier = Modifier
                            .defaultMinSize(minHeight = 32.dp)
                            .testTag("wardrobe_batch_clear"),
                    ) {
                        Text("Clear", style = MaterialTheme.typography.labelMedium)
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    BatchBarActionButton(
                        label = "Clean",
                        iconRes = CoreUiR.drawable.ic_fitfolio_check,
                        enabled = !isBusy,
                        isDestructive = false,
                        onClick = {
                            AtelierHaptics.confirm(view)
                            onBatchClean()
                        },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("wardrobe_batch_clean"),
                    )
                    BatchBarActionButton(
                        label = "Laundry",
                        iconRes = CoreUiR.drawable.ic_fitfolio_laundry,
                        enabled = !isBusy,
                        isDestructive = false,
                        onClick = {
                            AtelierHaptics.confirm(view)
                            onBatchLaundry()
                        },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("wardrobe_batch_laundry"),
                    )
                    BatchBarActionButton(
                        label = "Pack",
                        iconRes = CoreUiR.drawable.ic_fitfolio_luggage,
                        enabled = !isBusy,
                        isDestructive = false,
                        onClick = {
                            AtelierHaptics.confirm(view)
                            onBatchPack()
                        },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("wardrobe_batch_pack"),
                    )
                    BatchBarActionButton(
                        label = "Delete",
                        iconRes = CoreUiR.drawable.ic_fitfolio_delete,
                        enabled = !isBusy,
                        isDestructive = true,
                        onClick = {
                            AtelierHaptics.reject(view)
                            onRequestBatchDelete()
                        },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("wardrobe_batch_delete"),
                    )
                }
            }
        }
    }
}

@Composable
private fun BatchBarActionButton(
    label: String,
    iconRes: Int,
    enabled: Boolean,
    isDestructive: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val contentColor = when {
        !enabled -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.42f)
        isDestructive -> MaterialTheme.colorScheme.error
        else -> MaterialTheme.colorScheme.onSurface
    }
    val borderColor = if (isDestructive && enabled) {
        MaterialTheme.colorScheme.error.copy(alpha = 0.40f)
    } else {
        MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.70f)
    }
    val containerColor = if (isDestructive) {
        MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.35f)
    } else {
        FitFolioThemeTokens.semantic.cutoutStage
    }

    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(4.dp),
        color = containerColor,
        border = BorderStroke(1.dp, borderColor),
        shadowElevation = 0.dp,
        modifier = modifier
            .defaultMinSize(minHeight = 46.dp)
            .pressableScale(enabled = enabled, pressedScale = 0.96f),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 6.dp, vertical = 7.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Icon(
                painter = painterResource(iconRes),
                contentDescription = null,
                tint = contentColor,
                modifier = Modifier.size(16.dp),
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = contentColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun BatchDeleteConfirmDialog(
    selectedCount: Int,
    isBusy: Boolean,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    val view = LocalView.current
    AlertDialog(
        onDismissRequest = onDismiss,
        shape = MaterialTheme.shapes.large,
        containerColor = MaterialTheme.colorScheme.background,
        title = {
            Text(
                text = "Delete $selectedCount selected item${if (selectedCount == 1) "" else "s"}?",
                style = MaterialTheme.typography.headlineMedium,
            )
        },
        text = {
            Text(
                text = "This removes the selected garments and their cutouts from your local closet.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        },
        confirmButton = {
            Button(
                onClick = {
                    AtelierHaptics.reject(view)
                    onConfirm()
                },
                enabled = !isBusy,
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.error,
                    contentColor = MaterialTheme.colorScheme.onError,
                ),
                modifier = Modifier.testTag("wardrobe_batch_delete_confirm"),
            ) {
                Text("Delete ($selectedCount)")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !isBusy) {
                Text("Cancel")
            }
        },
    )
}

@Composable
private fun BatchPackPickerDialog(
    selectedCount: Int,
    tripPacks: List<TripPack>,
    isBusy: Boolean,
    onSelectPack: (String) -> Unit,
    onCreateNewPack: () -> Unit,
    onDismiss: () -> Unit,
) {
    val view = LocalView.current
    AlertDialog(
        onDismissRequest = onDismiss,
        shape = MaterialTheme.shapes.large,
        containerColor = MaterialTheme.colorScheme.background,
        title = {
            Text(
                text = "Pack $selectedCount item${if (selectedCount == 1) "" else "s"}",
                style = MaterialTheme.typography.headlineMedium,
            )
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = "Choose an existing trip pack or start a new pack:",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                tripPacks.forEach { pack ->
                    OutlinedButton(
                        onClick = {
                            AtelierHaptics.confirm(view)
                            onSelectPack(pack.id)
                        },
                        enabled = !isBusy,
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = "${pack.title} (${pack.garmentIds.size} items)",
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    AtelierHaptics.confirm(view)
                    onCreateNewPack()
                },
                enabled = !isBusy,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.testTag("wardrobe_batch_pack_create_new"),
            ) {
                Text("New Trip Pack")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !isBusy) {
                Text("Cancel")
            }
        },
    )
}

@Composable
private fun GarmentGridTile(
    item: WardrobeGridItemUi,
    isSelectionMode: Boolean,
    isSelected: Boolean,
    onCardClick: () -> Unit,
    onCardLongClick: () -> Unit,
    onLockClick: () -> Unit,
    onCleanNowClick: () -> Unit,
) {
    val garment = item.garment
    val semantic = FitFolioThemeTokens.semantic
    val prefersReducedMotion = rememberPrefersReducedMotion()
    val tileShape = RoundedCornerShape(20.dp)
    val selectionScale by animateFloatAsState(
        targetValue = if (isSelected) 0.965f else 1f,
        animationSpec = if (prefersReducedMotion) snap() else FitFolioMotion.ExpressiveSpring,
        label = "wardrobeTileSelectScale",
    )
    val cardColor = if (isSelected) {
        semantic.bronzeSoft.copy(alpha = 0.55f)
    } else {
        semantic.studioCard
    }
    val cardBorderColor = if (isSelected) {
        semantic.bronzeAccent
    } else {
        MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f)
    }

    AtelierStudioCard(
        containerColor = cardColor,
        cornerRadius = 20.dp,
        borderColor = cardBorderColor,
        shadowElevation = if (isSelected) 0.dp else 2.dp,
        contentPadding = PaddingValues(8.dp),
        modifier = Modifier
            .graphicsLayer {
                scaleX = selectionScale
                scaleY = selectionScale
            }
            .atelierContainerBounds(
                sharedKey = atelierGarmentCardSharedKey(garment.id),
                clipCornerRadius = 20.dp,
            )
            .testTag("wardrobe_tile_${garment.id}")
            .semantics { selected = isSelected }
            .clip(tileShape)
            .combinedClickable(
                role = Role.Button,
                onClickLabel = if (isSelectionMode) "Toggle selection" else "Open garment details",
                onLongClickLabel = "Select garment",
                onClick = onCardClick,
                onLongClick = onCardLongClick,
            ),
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
                    innerPadding = 4.dp,
                    castShadow = true,
                    autoTrim = true,
                    sharedKey = atelierGarmentSharedKey(garment.id, "garment_hero"),
                    modifier = Modifier.fillMaxSize(),
                )
                if (isSelectionMode || isSelected) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(8.dp)
                            .size(24.dp)
                            .clip(CircleShape)
                            .background(
                                if (isSelected) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    semantic.studioCard.copy(alpha = 0.90f)
                                },
                            )
                            .border(
                                width = 1.5.dp,
                                color = if (isSelected) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.outline
                                },
                                shape = CircleShape,
                            )
                            .testTag("wardrobe_tile_check_${garment.id}"),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (isSelected) {
                            Icon(
                                painter = painterResource(CoreUiR.drawable.ic_fitfolio_check),
                                contentDescription = "Selected",
                                tint = MaterialTheme.colorScheme.onPrimary,
                                modifier = Modifier.size(14.dp),
                            )
                        }
                    }
                }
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
                        enabled = !isSelectionMode,
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        border = BorderStroke(
                            1.dp,
                            MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f),
                        ),
                        shadowElevation = 0.dp,
                        modifier = Modifier
                            .size(26.dp)
                            .pressableScale(enabled = !isSelectionMode, pressedScale = 0.9f),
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
                    enabled = !isSelectionMode,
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

@Composable
private fun DormantGemChallengeStrip(
    challenge: DormantGemChallenge,
    isPlanning: Boolean,
    onPlanChallenge: () -> Unit,
    onOpenGarmentDetail: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val semantic = FitFolioThemeTokens.semantic
    Column(
        modifier = modifier
            .background(semantic.studioCard)
            .testTag("wardrobe_dormant_challenge_strip"),
    ) {
        HorizontalDivider(
            thickness = 1.dp,
            color = MaterialTheme.colorScheme.outlineVariant,
        )
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "0-WEAR GEM CHALLENGE",
                        style = FitFolioEditorialText.eyebrow,
                        color = semantic.bronzeAccent,
                    )
                    Text(
                        text = "${challenge.days.size}-Day Unworn Rotation",
                        style = MaterialTheme.typography.titleLarge.copy(
                            fontFamily = InstrumentSerifFontFamily,
                            fontWeight = FontWeight.Normal,
                            fontSize = 20.sp,
                        ),
                    )
                    Text(
                        text = "${challenge.totalDormantCleanCount} dormant · ${challenge.prioritized30DayCount} >= 30d unworn",
                        style = FitFolioEditorialText.tabularSpec.copy(fontFeatureSettings = "tnum"),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                FilledTonalButton(
                    onClick = onPlanChallenge,
                    enabled = !isPlanning,
                    shape = RoundedCornerShape(4.dp),
                    elevation = ButtonDefaults.buttonElevation(
                        defaultElevation = 0.dp,
                        pressedElevation = 0.dp,
                    ),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                    modifier = Modifier.testTag("wardrobe_plan_3day_button"),
                ) {
                    Text(
                        text = "Plan 3-Day",
                        style = MaterialTheme.typography.labelMedium,
                    )
                }
            }

            challenge.days.forEachIndexed { idx, day ->
                HorizontalDivider(
                    thickness = 1.dp,
                    color = MaterialTheme.colorScheme.outlineVariant,
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onOpenGarmentDetail(day.dormantGarment.id) }
                        .padding(vertical = 6.dp)
                        .testTag("wardrobe_challenge_day_${day.dayNumber}"),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "Day ${day.dayNumber} · ${day.dormantGarment.name}",
                            style = FitFolioEditorialText.tabularSpec.copy(fontFeatureSettings = "tnum"),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                    }
                    Text(
                        text = "${day.ageDays}d unworn · ${day.outfit.score.roundToInt()}",
                        style = FitFolioEditorialText.tabularSpec.copy(fontFeatureSettings = "tnum"),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (idx == challenge.days.lastIndex) {
                    HorizontalDivider(
                        thickness = 1.dp,
                        color = MaterialTheme.colorScheme.outlineVariant,
                    )
                }
            }
        }
    }
}
