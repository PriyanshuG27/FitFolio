package com.fitfolio.feature.morningfeed.studio

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.fitfolio.core.model.GarmentSlot
import com.fitfolio.core.model.OccasionLane
import com.fitfolio.core.model.OutfitRatingLevel
import com.fitfolio.core.ui.R as CoreUiR
import com.fitfolio.core.ui.components.AtelierEmptyState
import com.fitfolio.core.ui.components.AtelierNoticeBanner
import com.fitfolio.core.ui.components.AtelierStudioCard
import com.fitfolio.core.ui.components.AtelierTopHeader
import com.fitfolio.core.ui.components.MannequinStudioStage
import com.fitfolio.core.ui.components.NeverPairDialog
import com.fitfolio.core.ui.components.OccasionLaneSelector
import com.fitfolio.core.ui.components.OutfitActionHelper
import com.fitfolio.core.ui.components.WeatherOverrideSheet
import com.fitfolio.core.ui.components.WeatherPill
import com.fitfolio.core.ui.components.deriveMannequinSkinToneTint
import com.fitfolio.core.ui.theme.AtelierHaptics
import com.fitfolio.core.ui.theme.AtelierMatchScoreGauge
import com.fitfolio.core.ui.theme.AtelierPulseIndicator
import com.fitfolio.core.ui.theme.EditorialRollingCounter
import com.fitfolio.core.ui.theme.FitFolioEditorialText
import com.fitfolio.core.ui.theme.FitFolioMotion
import com.fitfolio.core.ui.theme.FitFolioThemeTokens
import com.fitfolio.core.ui.theme.pressableScale
import com.fitfolio.core.ui.theme.rememberPrefersReducedMotion
import com.fitfolio.feature.morningfeed.agent.ConstraintRepairPanel
import kotlin.math.roundToInt

@Composable
fun MannequinStudioRoute(
    onBack: () -> Unit,
    onOpenGarmentDetail: (String) -> Unit,
    modifier: Modifier = Modifier,
    seedTopId: String? = null,
    seedBottomId: String? = null,
    seedFootwearId: String? = null,
    seedLayerId: String? = null,
    lockedSlot: GarmentSlot? = null,
    seedOnePieceId: String? = null,
    seedAccessoryId: String? = null,
    viewModel: MannequinStudioViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    LaunchedEffect(
        seedTopId,
        seedBottomId,
        seedFootwearId,
        seedLayerId,
        lockedSlot,
        seedOnePieceId,
        seedAccessoryId,
    ) {
        viewModel.initialize(
            seedTopId = seedTopId,
            seedBottomId = seedBottomId,
            seedFootwearId = seedFootwearId,
            seedLayerId = seedLayerId,
            lockedSlot = lockedSlot,
            seedOnePieceId = seedOnePieceId,
            seedAccessoryId = seedAccessoryId,
        )
    }

    MannequinStudioScreen(
        uiState = uiState,
        onBackClick = onBack,
        onOpenGarmentDetail = onOpenGarmentDetail,
        onSelectLane = viewModel::selectLane,
        onToggleOpenLayerOverlay = viewModel::toggleOpenLayerOverlay,
        onSlotPageSettled = viewModel::onSlotPageSettled,
        onToggleSlotLock = viewModel::toggleSlotLock,
        onRandomizeClean = viewModel::randomizeClean,
        onRateOutfit = viewModel::onRateOutfit,
        onWoreThis = viewModel::onWoreThis,
        onOpenNeverPair = viewModel::openNeverPairDialog,
        onDismissNeverPair = viewModel::dismissNeverPairDialog,
        onConfirmNeverPair = viewModel::confirmNeverPair,
        onOpenWeatherSheet = viewModel::openWeatherSheet,
        onDismissWeatherSheet = viewModel::dismissWeatherSheet,
        onApplyWeather = viewModel::updateWeather,
        onDismissBanner = viewModel::dismissBanner,
        onRefreshLiveWeather = viewModel::refreshLiveWeather,
        onSelectPresetCity = viewModel::selectPresetCity,
        onCitySearchQueryChange = viewModel::updateCitySearchQuery,
        onSelectSearchedCity = viewModel::selectSearchedCity,
        onToggleOnePieceMode = viewModel::toggleOnePieceMode,
        onConstraintRepairQueryChange = viewModel::updateConstraintRepairQuery,
        onSubmitConstraintRepair = viewModel::submitConstraintRepair,
        onApplyRepairInStudio = viewModel::applyRepairInStudio,
        onSaveRepairRule = viewModel::saveRepairTasteRule,
        onDismissConstraintRepair = viewModel::dismissConstraintRepair,
        modifier = modifier,
    )
}

@Composable
fun MannequinStudioScreen(
    uiState: MannequinStudioUiState,
    onBackClick: () -> Unit,
    onOpenGarmentDetail: (String) -> Unit,
    onSelectLane: (OccasionLane) -> Unit,
    onToggleOpenLayerOverlay: () -> Unit,
    onSlotPageSettled: (GarmentSlot, Int) -> Unit,
    onToggleSlotLock: (GarmentSlot) -> Unit,
    onRandomizeClean: () -> Unit,
    onRateOutfit: (OutfitRatingLevel) -> Unit,
    onWoreThis: () -> Unit,
    onOpenNeverPair: () -> Unit,
    onDismissNeverPair: () -> Unit,
    onConfirmNeverPair: (itemId1: String, itemId2: String) -> Unit,
    onOpenWeatherSheet: () -> Unit,
    onDismissWeatherSheet: () -> Unit,
    onApplyWeather: (tempC: Double, precipProb: Double) -> Unit,
    onDismissBanner: () -> Unit,
    modifier: Modifier = Modifier,
    onRefreshLiveWeather: (() -> Unit)? = null,
    onSelectPresetCity: ((String) -> Unit)? = null,
    onCitySearchQueryChange: ((String) -> Unit)? = null,
    onSelectSearchedCity: ((Int) -> Unit)? = null,
    onToggleOnePieceMode: ((Boolean) -> Unit)? = null,
    onConstraintRepairQueryChange: ((String) -> Unit)? = null,
    onSubmitConstraintRepair: (() -> Unit)? = null,
    onApplyRepairInStudio: (() -> Unit)? = null,
    onSaveRepairRule: (() -> Unit)? = null,
    onDismissConstraintRepair: (() -> Unit)? = null,
) {
    val semantic = FitFolioThemeTokens.semantic
    val view = LocalView.current
    val toggleSlotLockWithHaptic: (GarmentSlot) -> Unit = { slot ->
        AtelierHaptics.segmentTick(view)
        onToggleSlotLock(slot)
    }
    val skinToneTint = remember(uiState.colorProfiles) {
        deriveMannequinSkinToneTint(uiState.colorProfiles)
    }
    val hasTwoPieceReady = uiState.topItems.isNotEmpty() && uiState.bottomItems.isNotEmpty()
    val hasOnePieceReady = uiState.onePieceItems.isNotEmpty()
    val hasRequiredItems = (hasTwoPieceReady || hasOnePieceReady) && uiState.footwearItems.isNotEmpty()
    val showBottomUtilityBar = !uiState.isLoading && hasRequiredItems

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            AtelierTopHeader(
                eyebrow = "MIX & MATCH",
                title = "Mannequin Studio",
                onBackClick = onBackClick,
                actions = {
                    uiState.activeOutfit?.let { outfit ->
                        StudioMatchScoreBadge(
                            score = outfit.score,
                            isVetoed = uiState.activeVeto != null,
                        )
                    }
                    WeatherPill(
                        weather = uiState.weather,
                        onClick = onOpenWeatherSheet,
                    )
                },
            )
        },
        bottomBar = {
            if (showBottomUtilityBar) {
                StudioBottomUtilityBar(
                    uiState = uiState,
                    onRandomizeClean = onRandomizeClean,
                    onRateOutfit = onRateOutfit,
                    onWoreThis = onWoreThis,
                    onOpenNeverPair = onOpenNeverPair,
                )
            }
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .then(if (showBottomUtilityBar) Modifier else Modifier.navigationBarsPadding()),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OccasionLaneSelector(
                    selectedLane = uiState.selectedLane,
                    onSelectLane = onSelectLane,
                    modifier = Modifier.weight(1f),
                )
                if (uiState.onePieceItems.isNotEmpty() &&
                    uiState.topItems.isNotEmpty() &&
                    uiState.bottomItems.isNotEmpty() &&
                    onToggleOnePieceMode != null
                ) {
                    StudioToggleControl(
                        label = "One-Piece",
                        selected = uiState.isOnePieceMode,
                        onClick = {
                            AtelierHaptics.segmentTick(view)
                            onToggleOnePieceMode(!uiState.isOnePieceMode)
                        },
                        modifier = Modifier.testTag("studio_one_piece_toggle"),
                    )
                }
                if (uiState.selectedLayer != null) {
                    StudioToggleControl(
                        label = "Open Layer",
                        selected = uiState.openLayerOverlay,
                        onClick = {
                            AtelierHaptics.segmentTick(view)
                            onToggleOpenLayerOverlay()
                        },
                        modifier = Modifier.testTag("studio_open_layer_toggle"),
                    )
                }
            }

            AtelierNoticeBanner(
                text = uiState.feedbackBanner,
                onDismiss = onDismissBanner,
            )

            when {
                uiState.isLoading -> {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center,
                    ) {
                        AtelierPulseIndicator()
                    }
                }

                !hasRequiredItems -> {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center,
                    ) {
                        AtelierEmptyState(
                            eyebrow = "MANNEQUIN STUDIO",
                            title = "Add pieces to dress the mannequin",
                            body = "Mannequin Studio needs at least one Top + Bottom (or One-Piece) and Footwear in your closet.",
                            primaryLabel = "Back",
                            onPrimaryClick = onBackClick,
                            iconRes = CoreUiR.drawable.ic_fitfolio_layers,
                        )
                    }
                }

                else -> {
                    val scope = rememberCoroutineScope()
                    val layerPagerState = rememberPagerState(
                        initialPage = uiState.layerPageIndex.coerceIn(0, (uiState.layerItems.size - 1).coerceAtLeast(0)),
                        pageCount = { uiState.layerItems.size },
                    )
                    val topPagerState = rememberPagerState(
                        initialPage = uiState.topPageIndex.coerceIn(0, (uiState.topItems.size - 1).coerceAtLeast(0)),
                        pageCount = { uiState.topItems.size },
                    )
                    val bottomPagerState = rememberPagerState(
                        initialPage = uiState.bottomPageIndex.coerceIn(0, (uiState.bottomItems.size - 1).coerceAtLeast(0)),
                        pageCount = { uiState.bottomItems.size },
                    )
                    val onePiecePagerState = rememberPagerState(
                        initialPage = uiState.onePiecePageIndex.coerceIn(0, (uiState.onePieceItems.size - 1).coerceAtLeast(0)),
                        pageCount = { uiState.onePieceItems.size },
                    )
                    val footwearPagerState = rememberPagerState(
                        initialPage = uiState.footwearPageIndex.coerceIn(0, (uiState.footwearItems.size - 1).coerceAtLeast(0)),
                        pageCount = { uiState.footwearItems.size },
                    )
                    val accessoryPagerState = rememberPagerState(
                        initialPage = uiState.accessoryPageIndex.coerceIn(0, (uiState.accessoryItems.size - 1).coerceAtLeast(0)),
                        pageCount = { uiState.accessoryItems.size },
                    )

                    SyncSlotPagerEffect(
                        slot = GarmentSlot.LAYER,
                        pagerState = layerPagerState,
                        vmPageIndex = uiState.layerPageIndex,
                        itemCount = uiState.layerItems.size,
                        onSlotPageSettled = onSlotPageSettled,
                    )
                    SyncSlotPagerEffect(
                        slot = GarmentSlot.TOP,
                        pagerState = topPagerState,
                        vmPageIndex = uiState.topPageIndex,
                        itemCount = uiState.topItems.size,
                        onSlotPageSettled = onSlotPageSettled,
                    )
                    SyncSlotPagerEffect(
                        slot = GarmentSlot.BOTTOM,
                        pagerState = bottomPagerState,
                        vmPageIndex = uiState.bottomPageIndex,
                        itemCount = uiState.bottomItems.size,
                        onSlotPageSettled = onSlotPageSettled,
                    )
                    SyncSlotPagerEffect(
                        slot = GarmentSlot.ONE_PIECE,
                        pagerState = onePiecePagerState,
                        vmPageIndex = uiState.onePiecePageIndex,
                        itemCount = uiState.onePieceItems.size,
                        onSlotPageSettled = onSlotPageSettled,
                    )
                    SyncSlotPagerEffect(
                        slot = GarmentSlot.FOOTWEAR,
                        pagerState = footwearPagerState,
                        vmPageIndex = uiState.footwearPageIndex,
                        itemCount = uiState.footwearItems.size,
                        onSlotPageSettled = onSlotPageSettled,
                    )
                    SyncSlotPagerEffect(
                        slot = GarmentSlot.ACCESSORY,
                        pagerState = accessoryPagerState,
                        vmPageIndex = uiState.accessoryPageIndex,
                        itemCount = uiState.accessoryItems.size,
                        onSlotPageSettled = onSlotPageSettled,
                    )

                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState())
                            .padding(top = 4.dp, bottom = 24.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        // Interactive 2:3 Layered Mannequin Stage (lush inset fitting-room card)
                        AtelierStudioCard(
                            modifier = Modifier.padding(horizontal = 16.dp),
                            containerColor = semantic.cutoutStage,
                            cornerRadius = 24.dp,
                            borderColor = semantic.cutoutBorder.copy(alpha = 0.85f),
                            shadowElevation = 2.dp,
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 14.dp),
                        ) {
                            Box(
                                modifier = Modifier.fillMaxWidth(),
                                contentAlignment = Alignment.Center,
                            ) {
                                MannequinStudioStage(
                                    layerItems = uiState.layerItems,
                                    layerPagerState = layerPagerState,
                                    layerLocked = GarmentSlot.LAYER in uiState.lockedSlots,
                                    onToggleLayerLock = { toggleSlotLockWithHaptic(GarmentSlot.LAYER) },
                                    topItems = uiState.topItems,
                                    topPagerState = topPagerState,
                                    topLocked = GarmentSlot.TOP in uiState.lockedSlots,
                                    onToggleTopLock = { toggleSlotLockWithHaptic(GarmentSlot.TOP) },
                                    bottomItems = uiState.bottomItems,
                                    bottomPagerState = bottomPagerState,
                                    bottomLocked = GarmentSlot.BOTTOM in uiState.lockedSlots,
                                    onToggleBottomLock = { toggleSlotLockWithHaptic(GarmentSlot.BOTTOM) },
                                    footwearItems = uiState.footwearItems,
                                    footwearPagerState = footwearPagerState,
                                    footwearLocked = GarmentSlot.FOOTWEAR in uiState.lockedSlots,
                                    onToggleFootwearLock = { toggleSlotLockWithHaptic(GarmentSlot.FOOTWEAR) },
                                    openLayerOverlay = uiState.openLayerOverlay,
                                    skinToneTint = skinToneTint,
                                    nowEpochMs = uiState.nowEpochMs,
                                    onGarmentTap = { garment -> onOpenGarmentDetail(garment.id) },
                                    isOnePieceMode = uiState.isOnePieceMode,
                                    onePieceItems = uiState.onePieceItems,
                                    onePiecePagerState = onePiecePagerState,
                                    onePieceLocked = GarmentSlot.ONE_PIECE in uiState.lockedSlots,
                                    onToggleOnePieceLock = { toggleSlotLockWithHaptic(GarmentSlot.ONE_PIECE) },
                                    accessoryItems = uiState.accessoryItems,
                                    accessoryPagerState = accessoryPagerState,
                                    modifier = Modifier
                                        .widthIn(max = 330.dp)
                                        .fillMaxWidth(),
                                )
                            }
                        }

                        // Compact tactile accessory selector bar when accessories exist in closet
                        if (uiState.accessoryItems.size > 1) {
                            val accLocked = GarmentSlot.ACCESSORY in uiState.lockedSlots
                            val accIndex = uiState.accessoryPageIndex.coerceIn(0, uiState.accessoryItems.lastIndex)
                            val canPrevAcc = !accLocked && accIndex > 0
                            val canNextAcc = !accLocked && accIndex < uiState.accessoryItems.lastIndex
                            AtelierStudioCard(
                                modifier = Modifier
                                    .padding(horizontal = 16.dp)
                                    .testTag("studio_accessory_bar"),
                                containerColor = semantic.studioCard,
                                cornerRadius = 18.dp,
                                shadowElevation = 1.5.dp,
                                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Surface(
                                        onClick = { toggleSlotLockWithHaptic(GarmentSlot.ACCESSORY) },
                                        shape = CircleShape,
                                        color = if (accLocked) MaterialTheme.colorScheme.primary else semantic.cutoutStage,
                                        border = BorderStroke(
                                            1.dp,
                                            if (accLocked) {
                                                MaterialTheme.colorScheme.primary
                                            } else {
                                                MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f)
                                            },
                                        ),
                                        shadowElevation = 1.dp,
                                        modifier = Modifier
                                            .size(34.dp)
                                            .pressableScale(pressedScale = 0.90f)
                                            .testTag("studio_lock_ACCESSORY"),
                                    ) {
                                        Box(contentAlignment = Alignment.Center) {
                                            Icon(
                                                painter = painterResource(
                                                    if (accLocked) CoreUiR.drawable.ic_fitfolio_lock else CoreUiR.drawable.ic_fitfolio_lock_open,
                                                ),
                                                contentDescription = if (accLocked) "Unlock Accessory" else "Lock Accessory",
                                                tint = if (accLocked) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                                                modifier = Modifier.size(15.dp),
                                            )
                                        }
                                    }
                                    Surface(
                                        onClick = {
                                            if (canPrevAcc) {
                                                AtelierHaptics.segmentTick(view)
                                                val target = accIndex - 1
                                                scope.launch { accessoryPagerState.animateScrollToPage(target) }
                                                onSlotPageSettled(GarmentSlot.ACCESSORY, target)
                                            }
                                        },
                                        enabled = canPrevAcc,
                                        shape = CircleShape,
                                        color = if (canPrevAcc) semantic.cutoutStage else MaterialTheme.colorScheme.surfaceContainerLow,
                                        border = BorderStroke(
                                            1.dp,
                                            MaterialTheme.colorScheme.outlineVariant.copy(alpha = if (canPrevAcc) 0.65f else 0.45f),
                                        ),
                                        shadowElevation = if (canPrevAcc) 1.dp else 0.dp,
                                        modifier = Modifier
                                            .size(34.dp)
                                            .pressableScale(enabled = canPrevAcc, pressedScale = 0.90f),
                                    ) {
                                        Box(contentAlignment = Alignment.Center) {
                                            Icon(
                                                painter = painterResource(CoreUiR.drawable.ic_fitfolio_chevron_left),
                                                contentDescription = "Previous Accessory",
                                                tint = if (canPrevAcc) {
                                                    MaterialTheme.colorScheme.onSurface
                                                } else {
                                                    MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.38f)
                                                },
                                                modifier = Modifier.size(16.dp),
                                            )
                                        }
                                    }
                                    Text(
                                        text = "Accessory: ${uiState.selectedAccessory?.name ?: "None"}",
                                        style = FitFolioEditorialText.tabularSpec,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        textAlign = TextAlign.Center,
                                        modifier = Modifier.weight(1f),
                                    )
                                    Surface(
                                        onClick = {
                                            if (canNextAcc) {
                                                AtelierHaptics.segmentTick(view)
                                                val target = accIndex + 1
                                                scope.launch { accessoryPagerState.animateScrollToPage(target) }
                                                onSlotPageSettled(GarmentSlot.ACCESSORY, target)
                                            }
                                        },
                                        enabled = canNextAcc,
                                        shape = CircleShape,
                                        color = if (canNextAcc) semantic.cutoutStage else MaterialTheme.colorScheme.surfaceContainerLow,
                                        border = BorderStroke(
                                            1.dp,
                                            MaterialTheme.colorScheme.outlineVariant.copy(alpha = if (canNextAcc) 0.65f else 0.45f),
                                        ),
                                        shadowElevation = if (canNextAcc) 1.dp else 0.dp,
                                        modifier = Modifier
                                            .size(34.dp)
                                            .pressableScale(enabled = canNextAcc, pressedScale = 0.90f),
                                    ) {
                                        Box(contentAlignment = Alignment.Center) {
                                            Icon(
                                                painter = painterResource(CoreUiR.drawable.ic_fitfolio_chevron_right),
                                                contentDescription = "Next Accessory",
                                                tint = if (canNextAcc) {
                                                    MaterialTheme.colorScheme.onSurface
                                                } else {
                                                    MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.38f)
                                                },
                                                modifier = Modifier.size(16.dp),
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        // Human-readable Stage 1 veto warning banner (keeps active mix visible)
                        AnimatedVisibility(
                            visible = uiState.vetoWarning != null,
                            enter = fadeIn(tween(180)) + expandVertically(),
                            exit = fadeOut(tween(150)) + shrinkVertically(),
                        ) {
                            uiState.vetoWarning?.let { warning ->
                                VetoWarningBanner(
                                    warning = warning,
                                    modifier = Modifier.padding(horizontal = 16.dp),
                                )
                            }
                        }

                        if (onSubmitConstraintRepair != null || uiState.activeRepairPlan != null) {
                            ConstraintRepairPanel(
                                query = uiState.constraintRepairQuery,
                                isRepairing = uiState.isRepairingConstraints,
                                activePlan = uiState.activeRepairPlan,
                                isRuleSaved = uiState.isRepairRuleSaved,
                                onQueryChange = { onConstraintRepairQueryChange?.invoke(it) },
                                onSubmitRepair = { onSubmitConstraintRepair?.invoke() },
                                onApplyInStudio = { onApplyRepairInStudio?.invoke() },
                                onDismissPlan = { onDismissConstraintRepair?.invoke() },
                                onSaveRule = onSaveRepairRule,
                                inputTestTag = "studio_constraint_repair_input",
                                submitTestTag = "studio_constraint_repair_submit",
                            )
                        }
                    }
                }
            }
        }
    }

    if (uiState.showWeatherSheet) {
        WeatherOverrideSheet(
            currentWeather = uiState.weather,
            onApplyWeather = onApplyWeather,
            onDismiss = onDismissWeatherSheet,
            cityName = uiState.weatherLocationName,
            presetCities = uiState.presetCities,
            citySearchQuery = uiState.citySearchQuery,
            citySearchResults = uiState.citySearchResults,
            isRefreshingWeather = uiState.isRefreshingWeather,
            isSearchingCity = uiState.isSearchingCity,
            weatherStatusMessage = uiState.weatherStatusMessage,
            onRefreshLiveWeather = onRefreshLiveWeather,
            onSelectPresetCity = onSelectPresetCity,
            onCitySearchQueryChange = onCitySearchQueryChange,
            onSelectSearchedCity = onSelectSearchedCity,
        )
    }

    uiState.neverPairTarget?.let { outfit ->
        NeverPairDialog(
            outfit = outfit,
            onConfirmNeverPair = { id1, id2 ->
                AtelierHaptics.reject(view)
                onConfirmNeverPair(id1, id2)
            },
            onDismiss = onDismissNeverPair,
        )
    }
}

@Composable
private fun StudioBottomUtilityBar(
    uiState: MannequinStudioUiState,
    onRandomizeClean: () -> Unit,
    onRateOutfit: (OutfitRatingLevel) -> Unit,
    onWoreThis: () -> Unit,
    onOpenNeverPair: () -> Unit,
) {
    val semantic = FitFolioThemeTokens.semantic
    val view = LocalView.current
    val activeSummary = remember(
        uiState.selectedLayer,
        uiState.selectedOnePiece,
        uiState.selectedTop,
        uiState.selectedBottom,
        uiState.selectedFootwear,
        uiState.selectedAccessory,
    ) {
        val parts = buildList {
            uiState.selectedLayer?.let { add(it.name) }
            uiState.selectedOnePiece?.let { add(it.name) }
            uiState.selectedTop?.let { add(it.name) }
            uiState.selectedBottom?.let { add(it.name) }
            uiState.selectedFootwear?.let { add(it.name) }
            uiState.selectedAccessory?.let { add(it.name) }
        }
        if (parts.isEmpty()) "Active: Select pieces" else "Active: ${parts.joinToString(" + ")}"
    }
    val activeRating = uiState.activeOutfit?.let { outfit ->
        uiState.ratedOutfitsByKey[OutfitActionHelper.outfitKey(outfit)]
    }

    Surface(
        shape = RectangleShape,
        color = semantic.studioCard,
        shadowElevation = 0.dp,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("studio_utility_bar"),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            HorizontalDivider(
                thickness = 1.dp,
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f),
            )
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = activeSummary,
                    style = FitFolioEditorialText.tabularSpec,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("studio_active_summary"),
                )

                HorizontalDivider(
                    thickness = 1.dp,
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f),
                )

                StudioOutfitRatingBar(
                    currentRating = activeRating,
                    enabled = uiState.activeOutfit != null && !uiState.isSubmittingFeedback,
                    onRateOutfit = onRateOutfit,
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    OutlinedButton(
                        onClick = {
                            AtelierHaptics.segmentTick(view)
                            onRandomizeClean()
                        },
                        enabled = !uiState.isSubmittingFeedback,
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(
                            1.dp,
                            MaterialTheme.colorScheme.outline.copy(alpha = 0.7f),
                        ),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 12.dp),
                        modifier = Modifier
                            .weight(1.2f)
                            .defaultMinSize(minHeight = 48.dp)
                            .pressableScale(enabled = !uiState.isSubmittingFeedback),
                    ) {
                        Icon(
                            painter = painterResource(CoreUiR.drawable.ic_fitfolio_refresh),
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "Randomize Clean",
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }

                    Button(
                        onClick = {
                            AtelierHaptics.confirm(view)
                            onWoreThis()
                        },
                        enabled = uiState.activeOutfit != null && !uiState.isSubmittingFeedback,
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary,
                        ),
                        elevation = ButtonDefaults.buttonElevation(
                            defaultElevation = 0.dp,
                            pressedElevation = 0.dp,
                        ),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
                        modifier = Modifier
                            .weight(1.0f)
                            .defaultMinSize(minHeight = 48.dp)
                            .pressableScale(enabled = uiState.activeOutfit != null && !uiState.isSubmittingFeedback),
                    ) {
                        Icon(
                            painter = painterResource(CoreUiR.drawable.ic_fitfolio_check),
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "Wore This",
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }

                    Surface(
                        onClick = {
                            AtelierHaptics.reject(view)
                            onOpenNeverPair()
                        },
                        enabled = uiState.activeOutfit != null && !uiState.isSubmittingFeedback,
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        border = BorderStroke(
                            1.dp,
                            MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f),
                        ),
                        shadowElevation = 0.dp,
                        modifier = Modifier
                            .size(48.dp)
                            .pressableScale(
                                enabled = uiState.activeOutfit != null && !uiState.isSubmittingFeedback,
                                pressedScale = 0.92f,
                            ),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                painter = painterResource(CoreUiR.drawable.ic_fitfolio_block),
                                contentDescription = "Never Pair",
                                tint = if (uiState.activeOutfit == null || uiState.isSubmittingFeedback) {
                                    MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.38f)
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SyncSlotPagerEffect(
    slot: GarmentSlot,
    pagerState: PagerState,
    vmPageIndex: Int,
    itemCount: Int,
    onSlotPageSettled: (GarmentSlot, Int) -> Unit,
) {
    val currentVmPage by rememberUpdatedState(vmPageIndex)
    val currentItemCount by rememberUpdatedState(itemCount)
    val currentOnSettled by rememberUpdatedState(onSlotPageSettled)

    LaunchedEffect(vmPageIndex, itemCount) {
        if (itemCount > 0) {
            val target = vmPageIndex.coerceIn(0, itemCount - 1)
            if (pagerState.currentPage != target) {
                pagerState.scrollToPage(target)
            }
        }
    }

    LaunchedEffect(pagerState) {
        var initialized = false
        snapshotFlow { pagerState.settledPage to pagerState.isScrollInProgress }
            .collect { (settled, inProgress) ->
                if (!initialized) {
                    initialized = true
                    return@collect
                }
                if (!inProgress &&
                    settled != currentVmPage &&
                    settled in 0 until currentItemCount
                ) {
                    currentOnSettled(slot, settled)
                }
            }
    }
}

@Composable
private fun VetoWarningBanner(
    warning: String,
    modifier: Modifier = Modifier,
) {
    val semantic = FitFolioThemeTokens.semantic
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = lerp(semantic.laundryContainer, MaterialTheme.colorScheme.errorContainer, 0.5f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.35f)),
        shadowElevation = 1.dp,
        modifier = modifier
            .fillMaxWidth()
            .testTag("studio_veto_banner"),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 11.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                painter = painterResource(CoreUiR.drawable.ic_fitfolio_block),
                contentDescription = "Veto warning",
                tint = MaterialTheme.colorScheme.onErrorContainer,
                modifier = Modifier.size(16.dp),
            )
            Text(
                text = warning,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onErrorContainer,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun StudioToggleControl(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val semantic = FitFolioThemeTokens.semantic
    Surface(
        onClick = onClick,
        selected = selected,
        shape = CircleShape,
        color = if (selected) MaterialTheme.colorScheme.primary else semantic.studioCard,
        contentColor = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
        border = BorderStroke(
            1.dp,
            if (selected) {
                MaterialTheme.colorScheme.primary
            } else {
                MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f)
            },
        ),
        shadowElevation = 1.dp,
        modifier = modifier
            .defaultMinSize(minHeight = 36.dp)
            .pressableScale(pressedScale = 0.95f)
            .semantics { this.selected = selected },
    ) {
        Box(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun StudioMatchScoreBadge(
    score: Double,
    isVetoed: Boolean,
) {
    val semantic = FitFolioThemeTokens.semantic
    val prefersReducedMotion = rememberPrefersReducedMotion()
    val colorSpec = if (prefersReducedMotion) {
        snap<Color>()
    } else {
        tween<Color>(durationMillis = 180, easing = FitFolioMotion.EditorialEase)
    }
    val warningContainer = lerp(semantic.laundryContainer, MaterialTheme.colorScheme.errorContainer, 0.5f)
    val targetContainer = if (isVetoed) warningContainer else semantic.scorePositiveContainer
    val targetContent = if (isVetoed) MaterialTheme.colorScheme.onErrorContainer else semantic.scorePositiveContent
    val targetBorder = if (isVetoed) {
        MaterialTheme.colorScheme.error.copy(alpha = 0.40f)
    } else {
        semantic.scorePositiveContent.copy(alpha = 0.25f)
    }

    val containerColor by animateColorAsState(
        targetValue = targetContainer,
        animationSpec = colorSpec,
        label = "studioScoreBg",
    )
    val contentColor by animateColorAsState(
        targetValue = targetContent,
        animationSpec = colorSpec,
        label = "studioScoreFg",
    )
    val borderColor by animateColorAsState(
        targetValue = targetBorder,
        animationSpec = colorSpec,
        label = "studioScoreBorder",
    )
    val rounded = score.roundToInt()
    val a11yLabel = if (isVetoed) "$rounded Match, veto warning active" else "$rounded Match"

    Surface(
        shape = CircleShape,
        color = containerColor,
        border = BorderStroke(1.dp, borderColor),
        shadowElevation = 1.dp,
        modifier = Modifier
            .testTag("studio_match_pill")
            .semantics { contentDescription = a11yLabel },
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            AtelierMatchScoreGauge(
                scoreFraction = (score / 100.0).toFloat(),
                size = 16.dp,
                strokeWidth = 2.dp,
                activeColor = contentColor,
            )
            EditorialRollingCounter(
                value = rounded,
                suffix = " Match",
                style = FitFolioEditorialText.tabularSpec.copy(fontWeight = FontWeight.SemiBold),
                color = contentColor,
            )
        }
    }
}

@Composable
private fun StudioOutfitRatingBar(
    currentRating: OutfitRatingLevel?,
    enabled: Boolean,
    onRateOutfit: (OutfitRatingLevel) -> Unit,
) {
    val semantic = FitFolioThemeTokens.semantic
    val view = LocalView.current
    val prefersReducedMotion = rememberPrefersReducedMotion()
    val colorSpec = if (prefersReducedMotion) {
        snap<Color>()
    } else {
        tween<Color>(durationMillis = 160, easing = FitFolioMotion.EditorialEase)
    }

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(6.dp),
        horizontalAlignment = Alignment.Start,
    ) {
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)),
            shadowElevation = 0.dp,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(3.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutfitRatingLevel.entries.forEach { level ->
                    val isSelected = level == currentRating
                    val (activeContainer, activeContent, activeBorder) = when (level) {
                        OutfitRatingLevel.PASS -> Triple(
                            MaterialTheme.colorScheme.errorContainer,
                            MaterialTheme.colorScheme.onErrorContainer,
                            MaterialTheme.colorScheme.error.copy(alpha = 0.35f),
                        )
                        OutfitRatingLevel.MEH -> Triple(
                            semantic.bronzeSoft,
                            MaterialTheme.colorScheme.onTertiaryContainer,
                            semantic.bronzeAccent.copy(alpha = 0.35f),
                        )
                        OutfitRatingLevel.GOOD -> Triple(
                            semantic.scorePositiveContainer,
                            semantic.scorePositiveContent,
                            semantic.scorePositiveContent.copy(alpha = 0.28f),
                        )
                        OutfitRatingLevel.LOVE -> Triple(
                            MaterialTheme.colorScheme.primary,
                            MaterialTheme.colorScheme.onPrimary,
                            MaterialTheme.colorScheme.primary,
                        )
                    }
                    val containerColor by animateColorAsState(
                        targetValue = if (isSelected) activeContainer else Color.Transparent,
                        animationSpec = colorSpec,
                        label = "ratingBg_${level.name}",
                    )
                    val contentColor by animateColorAsState(
                        targetValue = if (isSelected) activeContent else MaterialTheme.colorScheme.onSurfaceVariant,
                        animationSpec = colorSpec,
                        label = "ratingFg_${level.name}",
                    )
                    val borderColor by animateColorAsState(
                        targetValue = if (isSelected) activeBorder else Color.Transparent,
                        animationSpec = colorSpec,
                        label = "ratingBorder_${level.name}",
                    )

                    Surface(
                        selected = isSelected,
                        onClick = {
                            if (level == OutfitRatingLevel.LOVE) {
                                AtelierHaptics.confirm(view)
                            } else {
                                AtelierHaptics.segmentTick(view)
                            }
                            onRateOutfit(level)
                        },
                        enabled = enabled,
                        shape = RoundedCornerShape(12.dp),
                        color = containerColor,
                        contentColor = contentColor,
                        border = BorderStroke(1.dp, borderColor),
                        shadowElevation = 0.dp,
                        modifier = Modifier
                            .weight(1f)
                            .defaultMinSize(minHeight = 36.dp)
                            .pressableScale(enabled = enabled, pressedScale = 0.95f),
                    ) {
                        Box(
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 7.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = level.label,
                                style = if (isSelected) {
                                    MaterialTheme.typography.labelLarge
                                } else {
                                    MaterialTheme.typography.labelMedium
                                },
                                color = if (enabled) contentColor else contentColor.copy(alpha = 0.5f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                textAlign = TextAlign.Center,
                            )
                        }
                    }
                }
            }
        }

        AnimatedVisibility(
            visible = currentRating != null,
            enter = fadeIn() + expandVertically(),
            exit = fadeOut() + shrinkVertically(),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Icon(
                    painter = painterResource(CoreUiR.drawable.ic_fitfolio_check),
                    contentDescription = null,
                    tint = semantic.scorePositiveContent,
                    modifier = Modifier.size(13.dp),
                )
                Text(
                    text = "Saved to personal taste",
                    style = FitFolioEditorialText.tabularSpec,
                    color = semantic.scorePositiveContent,
                    maxLines = 1,
                )
            }
        }
    }
}
