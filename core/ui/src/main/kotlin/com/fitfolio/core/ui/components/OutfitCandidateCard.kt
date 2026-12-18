package com.fitfolio.core.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SheetValue
import androidx.compose.material3.SplitButtonDefaults
import androidx.compose.material3.SplitButtonLayout
import androidx.compose.material3.SplitButtonShapes
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.fitfolio.core.model.Garment
import com.fitfolio.core.model.GarmentSlot
import com.fitfolio.core.model.OccasionLane
import com.fitfolio.core.model.OutfitCandidate
import com.fitfolio.core.model.OutfitRatingLevel
import com.fitfolio.core.ui.R
import com.fitfolio.core.ui.theme.AtelierAnimatedCheckmark
import com.fitfolio.core.ui.theme.AtelierExpressiveRatingBar
import com.fitfolio.core.ui.theme.AtelierHaptics
import com.fitfolio.core.ui.theme.AtelierHeartBurstButton
import com.fitfolio.core.ui.theme.AtelierLoadingIndicator
import com.fitfolio.core.ui.theme.AtelierMatchScoreGauge
import com.fitfolio.core.ui.theme.AtelierMicroBurst
import com.fitfolio.core.ui.theme.DisplayStageMode
import com.fitfolio.core.ui.theme.EditorialDeckDragState
import com.fitfolio.core.ui.theme.EditorialRollingCounter
import com.fitfolio.core.ui.theme.FitFolioEditorialText
import com.fitfolio.core.ui.theme.FitFolioMotion
import com.fitfolio.core.ui.theme.FitFolioThemeTokens
import com.fitfolio.core.ui.theme.LookArchetypeNamer
import com.fitfolio.core.ui.theme.atelierGarmentSharedKey
import com.fitfolio.core.ui.theme.editorialCardDeckSwipe
import com.fitfolio.core.ui.theme.editorialShimmerSweep
import com.fitfolio.core.ui.theme.pressableScale
import com.fitfolio.core.ui.theme.rememberEditorialDeckDragState
import com.fitfolio.core.ui.theme.rememberGyroParallaxOffset
import com.fitfolio.core.ui.theme.rememberPrefersReducedMotion
import kotlinx.coroutines.delay
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Full-bleed editorial lookbook spread featuring a matte cutout stage, Instrument Serif
 * garment-grounded title, collapsible tabular score ledger, 4-level tap-rating tabs,
 * smart swap diagnosis, styling notes, and `4.dp` architectural actions.
 */
@OptIn(
    ExperimentalLayoutApi::class,
    ExperimentalMaterial3ExpressiveApi::class,
)
@Composable
fun OutfitCandidateCard(
    outfit: OutfitCandidate,
    onWoreThis: () -> Unit,
    onSwapOnePiece: (GarmentSlot) -> Unit,
    onNeverPair: () -> Unit,
    modifier: Modifier = Modifier,
    isFeedbackBusy: Boolean = false,
    onGarmentClick: ((Garment) -> Unit)? = null,
    swapCandidateLabels: Map<String, String> = emptyMap(),
    onInstantSwapSuggestion: ((GarmentSlot, String) -> Unit)? = null,
    edgeAiAvailable: Boolean = false,
    stylingTip: String? = null,
    isLoadingStylingTip: Boolean = false,
    onRequestStylingTip: (() -> Unit)? = null,
    laneHint: OccasionLane? = null,
    swapComparison: SwappedLookPin? = null,
    onRateSwap: ((preferSwapped: Boolean) -> Unit)? = null,
    currentRating: OutfitRatingLevel? = null,
    onRateOutfit: ((OutfitRatingLevel) -> Unit)? = null,
    displayStageMode: DisplayStageMode = DisplayStageMode.FLAT_LAY,
    onOpenStudio: (() -> Unit)? = null,
    showStageStudioBadge: Boolean = true,
    isFavorite: Boolean = false,
    onToggleFavorite: ((OutfitCandidate) -> Unit)? = null,
    isPlannedForToday: Boolean = false,
    enableSharedGarments: Boolean = false,
    sharedKeyPrefix: String? = null,
    onScheduleOnCalendar: (() -> Unit)? = null,
    onAddToTrip: (() -> Unit)? = null,
    onFixWithAgent: (() -> Unit)? = null,
    deckDragState: EditorialDeckDragState? = null,
    onDeckSwipeLeft: (() -> Unit)? = null,
    onDeckSwipeRight: (() -> Unit)? = null,
    pagerOffsetFractionProvider: () -> Float = { 0f },
) {
    val semantic = FitFolioThemeTokens.semantic
    val context = LocalContext.current
    val view = LocalView.current
    val prefersReducedMotion = rememberPrefersReducedMotion()
    var showSlotPicker by remember { mutableStateOf(false) }
    var showScoreBreakdown by remember { mutableStateOf(false) }
    var woreMenuExpanded by remember { mutableStateOf(false) }
    val internalDeckDragState = deckDragState ?: rememberEditorialDeckDragState()
    val isDeckSwipeEnabled = !isFeedbackBusy &&
        (deckDragState != null || onDeckSwipeLeft != null || onDeckSwipeRight != null)
    val cardDragHighlight = (abs(internalDeckDragState.dragFraction(220f)) * 1.2f).coerceIn(0f, 1f)
    val archetype = remember(outfit, laneHint) {
        LookArchetypeNamer.describe(outfit, laneHint)
    }

    AtelierStudioCard(
        modifier = modifier
            .padding(horizontal = 16.dp)
            .editorialCardDeckSwipe(
                state = internalDeckDragState,
                enabled = isDeckSwipeEnabled,
                onSwipeDismissLeft = onDeckSwipeLeft,
                onSwipeConfirmRight = onDeckSwipeRight,
            ),
        containerColor = semantic.studioCard,
        cornerRadius = 24.dp,
        shadowElevation = 2.dp,
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (isPlannedForToday) {
                Surface(
                    shape = CircleShape,
                    color = semantic.bronzeSoft,
                    modifier = Modifier
                        .clip(CircleShape)
                        .editorialShimmerSweep(shimmerColor = semantic.bronzeAccent)
                        .testTag("planned_for_today_badge"),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_fitfolio_calendar),
                            contentDescription = null,
                            tint = semantic.bronzeAccent,
                            modifier = Modifier.size(13.dp),
                        )
                        Text(
                            text = "Planned for Today",
                            style = FitFolioEditorialText.tabularSpec,
                            color = semantic.bronzeAccent,
                            maxLines = 1,
                        )
                    }
                }
            }

            // 1. Soft tonal Match pill + Untried tag + piece count + Favorite button
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val matchChevronRotation by animateFloatAsState(
                        targetValue = if (showScoreBreakdown) 180f else 0f,
                        animationSpec = if (prefersReducedMotion) snap() else FitFolioMotion.TactileSpring,
                        label = "matchChevronRot",
                    )
                    Surface(
                        onClick = {
                            AtelierHaptics.segmentTick(view)
                            showScoreBreakdown = !showScoreBreakdown
                        },
                        shape = CircleShape,
                        color = semantic.scorePositiveContainer,
                        modifier = Modifier.pressableScale(pressedScale = 0.96f),
                    ) {
                        Row(
                            modifier = Modifier.padding(start = 8.dp, end = 8.dp, top = 5.dp, bottom = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            AtelierMatchScoreGauge(
                                scoreFraction = outfit.score.toFloat() / 100f,
                                size = 16.dp,
                                strokeWidth = 2.dp,
                                activeColor = semantic.scorePositiveContent,
                            )
                            EditorialRollingCounter(
                                value = outfit.score.roundToInt(),
                                suffix = " Match",
                                style = MaterialTheme.typography.labelLarge,
                                color = semantic.scorePositiveContent,
                            )
                            Icon(
                                painter = painterResource(R.drawable.ic_fitfolio_chevron_down),
                                contentDescription = null,
                                tint = semantic.scorePositiveContent,
                                modifier = Modifier
                                    .size(14.dp)
                                    .graphicsLayer {
                                        rotationZ = matchChevronRotation
                                    },
                            )
                        }
                    }
                    if (outfit.isUntriedMatch) {
                        Surface(
                            shape = CircleShape,
                            color = semantic.untriedBadgeContainer,
                            modifier = Modifier
                                .clip(CircleShape)
                                .editorialShimmerSweep(shimmerColor = semantic.untriedBadgeContent),
                        ) {
                            Text(
                                text = "Untried Match",
                                style = MaterialTheme.typography.labelMedium,
                                color = semantic.untriedBadgeContent,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                            )
                        }
                    }
                }
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val pieceCount = outfit.garments().size
                    Text(
                        text = "$pieceCount ${if (pieceCount == 1) "piece" else "pieces"}",
                        style = FitFolioEditorialText.tabularSpec,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                    )
                    if (onToggleFavorite != null) {
                        AtelierHeartBurstButton(
                            isFavorite = isFavorite,
                            onToggle = { onToggleFavorite(outfit) },
                            enabled = !isFeedbackBusy,
                            modifier = Modifier.testTag("favorite_toggle_button"),
                        )
                    }
                }
            }

            // 2. Matte Cutout Stage + Look Title cleanly below
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = semantic.cutoutStage,
                border = BorderStroke(1.dp, semantic.cutoutBorder.copy(alpha = 0.42f)),
                shadowElevation = 0.dp,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(232.dp)
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    AnimatedContent(
                        targetState = displayStageMode,
                        transitionSpec = {
                            if (prefersReducedMotion) {
                                EnterTransition.None togetherWith ExitTransition.None
                            } else {
                                (
                                    fadeIn(tween(180, delayMillis = 30, easing = FitFolioMotion.EditorialEase)) +
                                        scaleIn(
                                            initialScale = 0.965f,
                                            animationSpec = tween(220, easing = FitFolioMotion.EditorialEase),
                                        )
                                    ) togetherWith (
                                    fadeOut(tween(120, easing = FitFolioMotion.EditorialEase)) +
                                        scaleOut(
                                            targetScale = 0.975f,
                                            animationSpec = tween(140, easing = FitFolioMotion.EditorialEase),
                                        )
                                    )
                            }.using(SizeTransform(clip = false))
                        },
                        label = "stageModeSwitch",
                        modifier = Modifier.fillMaxWidth(),
                    ) { mode ->
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(216.dp),
                        ) {
                            when (mode) {
                                DisplayStageMode.FLAT_LAY -> EditorialFlatLayCollage(
                                    outfit = outfit,
                                    onGarmentClick = onGarmentClick,
                                    enableSharedGarments = enableSharedGarments,
                                    sharedKeyPrefix = sharedKeyPrefix,
                                    pagerOffsetFractionProvider = pagerOffsetFractionProvider,
                                )
                                DisplayStageMode.MANNEQUIN -> MannequinStage(
                                    outfit = outfit,
                                    onGarmentClick = onGarmentClick,
                                    enableSharedGarments = enableSharedGarments,
                                    sharedKeyPrefix = sharedKeyPrefix,
                                    dragHighlight = cardDragHighlight,
                                    modifier = Modifier.height(216.dp),
                                )
                            }
                        }
                    }

                    if (onOpenStudio != null && showStageStudioBadge) {
                        Surface(
                            onClick = onOpenStudio,
                            enabled = !isFeedbackBusy,
                            shape = CircleShape,
                            color = semantic.studioCard.copy(alpha = 0.94f),
                            border = BorderStroke(1.dp, semantic.bronzeAccent.copy(alpha = 0.45f)),
                            shadowElevation = 1.dp,
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .pressableScale(enabled = !isFeedbackBusy, pressedScale = 0.95f),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(
                                    painter = painterResource(R.drawable.ic_fitfolio_layers),
                                    contentDescription = null,
                                    tint = semantic.bronzeAccent,
                                    modifier = Modifier.size(13.dp),
                                )
                                Text(
                                    text = "Studio",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                }
            }

            Column(
                horizontalAlignment = Alignment.Start,
                verticalArrangement = Arrangement.spacedBy(2.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 2.dp),
            ) {
                Text(
                    text = archetype.title,
                    style = FitFolioEditorialText.lookTitle,
                    color = MaterialTheme.colorScheme.onSurface,
                    textAlign = TextAlign.Start,
                )
                Text(
                    text = archetype.subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Start,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            // 3. Swap comparison ("Looks Better" / "Original Better") OR 4-level segmented rating tabs
            AnimatedVisibility(
                visible = swapComparison != null,
                enter = fadeIn() + expandVertically(),
                exit = fadeOut() + shrinkVertically(),
            ) {
                if (swapComparison != null) {
                    val newScore = outfit.score.roundToInt()
                    val oldScore = swapComparison.originalOutfit.score.roundToInt()
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = semantic.bronzeSoft.copy(alpha = 0.55f),
                        border = BorderStroke(1.dp, semantic.bronzeAccent.copy(alpha = 0.28f)),
                        shadowElevation = 0.dp,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 9.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = "SWAPPED ${swapComparison.swappedSlot.displayName().uppercase()} · WAS ${swapComparison.replacedPieceName.uppercase()}",
                                    style = FitFolioEditorialText.eyebrow,
                                    color = semantic.bronzeAccent,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = "$newScore vs $oldScore orig",
                                    style = FitFolioEditorialText.tabularSpec,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }

                            when (swapComparison.preference) {
                                SwapPreference.BETTER -> {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        Icon(
                                            painter = painterResource(R.drawable.ic_fitfolio_check),
                                            contentDescription = null,
                                            tint = semantic.scorePositiveContent,
                                            modifier = Modifier.size(16.dp),
                                        )
                                        Text(
                                            text = "Rated better than Fitfolio pick — ML taste updated",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = semantic.scorePositiveContent,
                                        )
                                    }
                                }
                                else -> if (onRateSwap != null) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Surface(
                                            onClick = {
                                                AtelierHaptics.confirm(view)
                                                onRateSwap(true)
                                            },
                                            enabled = !isFeedbackBusy,
                                            shape = RoundedCornerShape(12.dp),
                                            color = semantic.scorePositiveContainer,
                                            shadowElevation = 0.dp,
                                            modifier = Modifier
                                                .weight(1f)
                                                .defaultMinSize(minHeight = 40.dp)
                                                .pressableScale(enabled = !isFeedbackBusy, pressedScale = 0.96f),
                                        ) {
                                            Row(
                                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                                horizontalArrangement = Arrangement.Center,
                                                verticalAlignment = Alignment.CenterVertically,
                                            ) {
                                                Icon(
                                                    painter = painterResource(R.drawable.ic_fitfolio_check),
                                                    contentDescription = null,
                                                    tint = semantic.scorePositiveContent,
                                                    modifier = Modifier.size(15.dp),
                                                )
                                                Spacer(modifier = Modifier.width(5.dp))
                                                Text(
                                                    text = "Looks Better",
                                                    style = MaterialTheme.typography.labelMedium,
                                                    color = semantic.scorePositiveContent,
                                                    maxLines = 1,
                                                )
                                            }
                                        }
                                        Surface(
                                            onClick = {
                                                AtelierHaptics.segmentTick(view)
                                                onRateSwap(false)
                                            },
                                            enabled = !isFeedbackBusy,
                                            shape = RoundedCornerShape(12.dp),
                                            color = semantic.studioCard,
                                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)),
                                            shadowElevation = 0.dp,
                                            modifier = Modifier
                                                .weight(1f)
                                                .defaultMinSize(minHeight = 40.dp)
                                                .pressableScale(enabled = !isFeedbackBusy, pressedScale = 0.96f),
                                        ) {
                                            Row(
                                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                                horizontalArrangement = Arrangement.Center,
                                                verticalAlignment = Alignment.CenterVertically,
                                            ) {
                                                Icon(
                                                    painter = painterResource(R.drawable.ic_fitfolio_back),
                                                    contentDescription = null,
                                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    modifier = Modifier.size(14.dp),
                                                )
                                                Spacer(modifier = Modifier.width(5.dp))
                                                Text(
                                                    text = "Original Better",
                                                    style = MaterialTheme.typography.labelMedium,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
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
            }

            AnimatedVisibility(
                visible = swapComparison == null && onRateOutfit != null,
                enter = fadeIn() + expandVertically(),
                exit = fadeOut() + shrinkVertically(),
            ) {
                if (onRateOutfit != null) {
                    AtelierExpressiveRatingBar(
                        selectedRating = currentRating,
                        onRate = onRateOutfit,
                        enabled = !isFeedbackBusy,
                    )
                }
            }

            // 4. Weakest-piece diagnosis & 1-tap architectural swap triggers
            val diagnosis = outfit.weakestPieceDiagnosis?.takeIf { it.mismatchProbability > 0.65 }
            AnimatedVisibility(
                visible = diagnosis != null,
                enter = fadeIn() + expandVertically(),
                exit = fadeOut() + shrinkVertically(),
            ) {
                if (diagnosis != null) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = semantic.laundryContainer,
                        border = BorderStroke(1.dp, semantic.laundryContent.copy(alpha = 0.2f)),
                        shadowElevation = 0.dp,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = diagnosis.message,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = semantic.laundryContent,
                                    modifier = Modifier.weight(1f),
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = "${diagnosis.slot.displayName()} ${(diagnosis.mismatchProbability * 100).roundToInt()}%",
                                    style = FitFolioEditorialText.tabularSpec,
                                    color = semantic.laundryContent.copy(alpha = 0.85f),
                                )
                            }
                            val topSwaps = diagnosis.suggestedSwapIds.take(2)
                            if (topSwaps.isNotEmpty()) {
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    topSwaps.forEachIndexed { index, swapId ->
                                        val candidateLabel = swapCandidateLabels[swapId]
                                            ?.takeIf { it.isNotBlank() }
                                            ?: "${diagnosis.slot.displayName()} #${index + 1}"
                                        SwapDiagnosisButton(
                                            label = "Swap: $candidateLabel",
                                            enabled = !isFeedbackBusy,
                                            onClick = {
                                                if (onInstantSwapSuggestion != null) {
                                                    onInstantSwapSuggestion(diagnosis.slot, swapId)
                                                } else {
                                                    onSwapOnePiece(diagnosis.slot)
                                                }
                                            },
                                        )
                                    }
                                }
                            } else {
                                SwapDiagnosisButton(
                                    label = "Swap ${diagnosis.slot.displayName()}",
                                    enabled = !isFeedbackBusy,
                                    onClick = { onSwapOnePiece(diagnosis.slot) },
                                )
                            }
                        }
                    }
                }
            }

            // 5. Styling Note (plain editorial copy without sparkle clichés)
            if (!stylingTip.isNullOrBlank()) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
                    shadowElevation = 0.dp,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(3.dp),
                    ) {
                        Text(
                            text = "STYLING NOTE",
                            style = FitFolioEditorialText.eyebrow,
                            color = semantic.bronzeAccent,
                        )
                        Text(
                            text = stylingTip,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 4,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            } else if (edgeAiAvailable && onRequestStylingTip != null) {
                OutlinedButton(
                    onClick = onRequestStylingTip,
                    enabled = !isLoadingStylingTip && !isFeedbackBusy,
                    shape = CircleShape,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                    modifier = Modifier.defaultMinSize(minHeight = 36.dp),
                ) {
                    if (isLoadingStylingTip) {
                        AtelierLoadingIndicator(
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                    }
                    Text(
                        text = if (isLoadingStylingTip) "Getting styling note..." else "Styling Note",
                        style = MaterialTheme.typography.labelMedium,
                        maxLines = 1,
                    )
                }
            }

            // 6. Collapsible ·-separated tabular score breakdown
            AnimatedVisibility(
                visible = showScoreBreakdown,
                enter = fadeIn() + expandVertically(),
                exit = fadeOut() + shrinkVertically(),
            ) {
                val breakdownMetrics = buildList {
                    add("Color ${outfit.colorScore.roundToInt()}")
                    add("Fit ${outfit.silhouetteScore.roundToInt()}")
                    add("Shoes ${outfit.footwearScore.roundToInt()}")
                    add("Face ${outfit.faceScore.roundToInt()}")
                    outfit.neuralScore?.let { neural ->
                        add("Neural ${neural.roundToInt()}")
                    }
                }
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(0.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        breakdownMetrics.forEachIndexed { index, metric ->
                            if (index > 0) {
                                Text(
                                    text = " · ",
                                    style = FitFolioEditorialText.tabularSpec,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Text(
                                text = metric,
                                style = FitFolioEditorialText.tabularSpec,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                            )
                        }
                    }
                    Text(
                        text = outfit.label(),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            // 7. Tactile Action Bar (Swap 1 + Wore This + Never Pair)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedButton(
                    onClick = { showSlotPicker = true },
                    enabled = !isFeedbackBusy,
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.7f)),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 12.dp),
                    modifier = Modifier
                        .weight(0.95f)
                        .defaultMinSize(minHeight = 48.dp)
                        .pressableScale(enabled = !isFeedbackBusy),
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_fitfolio_swap),
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "Swap 1",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                var justLoggedFeedback by remember { mutableStateOf(false) }
                var woreBurstCount by remember { mutableIntStateOf(0) }
                LaunchedEffect(justLoggedFeedback) {
                    if (justLoggedFeedback) {
                        delay(1100)
                        justLoggedFeedback = false
                    }
                }
                val woreMenuChevronRotation by animateFloatAsState(
                    targetValue = if (woreMenuExpanded) 180f else 0f,
                    animationSpec = if (prefersReducedMotion) snap() else FitFolioMotion.TactileSpring,
                    label = "woreMenuChevronRot",
                )
                val splitShape = RoundedCornerShape(14.dp)
                val splitPressedShape = RoundedCornerShape(10.dp)
                val splitShapes = SplitButtonShapes(
                    shape = splitShape,
                    pressedShape = splitPressedShape,
                    checkedShape = splitPressedShape,
                )
                val primarySplitColors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                )
                val primarySplitElevation = ButtonDefaults.buttonElevation(
                    defaultElevation = 1.dp,
                    pressedElevation = 0.dp,
                )
                Box(
                    modifier = Modifier.weight(1.5f),
                ) {
                    SplitButtonLayout(
                        modifier = Modifier.fillMaxWidth(),
                        spacing = 2.dp,
                        leadingButton = {
                            SplitButtonDefaults.LeadingButton(
                                onClick = {
                                    AtelierHaptics.playOutfitLoggedSymphony(context, view)
                                    if (!prefersReducedMotion) {
                                        justLoggedFeedback = true
                                        woreBurstCount++
                                    }
                                    onWoreThis()
                                },
                                enabled = !isFeedbackBusy,
                                shapes = splitShapes,
                                colors = primarySplitColors,
                                elevation = primarySplitElevation,
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 12.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .defaultMinSize(minHeight = 48.dp)
                                    .pressableScale(enabled = !isFeedbackBusy),
                            ) {
                                if (justLoggedFeedback) {
                                    AtelierAnimatedCheckmark(
                                        checked = true,
                                        color = MaterialTheme.colorScheme.onPrimary,
                                        modifier = Modifier.size(16.dp),
                                        strokeWidth = 2.dp,
                                    )
                                } else {
                                    Icon(
                                        painter = painterResource(R.drawable.ic_fitfolio_check),
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp),
                                    )
                                }
                                Spacer(modifier = Modifier.width(6.dp))
                                AnimatedContent(
                                    targetState = justLoggedFeedback,
                                    transitionSpec = {
                                        if (prefersReducedMotion) {
                                            EnterTransition.None togetherWith ExitTransition.None
                                        } else {
                                            fadeIn(tween(150)) togetherWith fadeOut(tween(120))
                                        }
                                    },
                                    label = "woreThisMorph",
                                ) { logged ->
                                    Text(
                                        text = if (logged) "Logged" else "Wore This",
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        },
                        trailingButton = {
                            SplitButtonDefaults.TrailingButton(
                                checked = woreMenuExpanded,
                                onCheckedChange = { expanded ->
                                    AtelierHaptics.segmentTick(view)
                                    woreMenuExpanded = expanded
                                },
                                enabled = !isFeedbackBusy,
                                shapes = splitShapes,
                                colors = primarySplitColors,
                                elevation = primarySplitElevation,
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 12.dp),
                                modifier = Modifier
                                    .defaultMinSize(minHeight = 48.dp)
                                    .testTag("wore_this_split_trailing"),
                            ) {
                                Icon(
                                    painter = painterResource(R.drawable.ic_fitfolio_chevron_down),
                                    contentDescription = "More wear actions",
                                    modifier = Modifier
                                        .size(16.dp)
                                        .graphicsLayer {
                                            rotationZ = woreMenuChevronRotation
                                        },
                                )
                            }
                        },
                    )
                    AtelierMicroBurst(
                        triggerKey = woreBurstCount,
                        modifier = Modifier.matchParentSize(),
                    )
                    DropdownMenu(
                        expanded = woreMenuExpanded,
                        onDismissRequest = { woreMenuExpanded = false },
                    ) {
                        DropdownMenuItem(
                            text = { Text("Schedule on Calendar") },
                            leadingIcon = {
                                Icon(
                                    painter = painterResource(R.drawable.ic_fitfolio_calendar),
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                            },
                            enabled = !isFeedbackBusy && onScheduleOnCalendar != null,
                            onClick = {
                                woreMenuExpanded = false
                                onScheduleOnCalendar?.invoke()
                            },
                        )
                        DropdownMenuItem(
                            text = { Text("Add to Trip") },
                            leadingIcon = {
                                Icon(
                                    painter = painterResource(R.drawable.ic_fitfolio_luggage),
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                            },
                            enabled = !isFeedbackBusy && onAddToTrip != null,
                            onClick = {
                                woreMenuExpanded = false
                                onAddToTrip?.invoke()
                            },
                        )
                        DropdownMenuItem(
                            text = { Text("Fix with Agent") },
                            leadingIcon = {
                                Icon(
                                    painter = painterResource(R.drawable.ic_fitfolio_swap),
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                            },
                            enabled = !isFeedbackBusy && onFixWithAgent != null,
                            onClick = {
                                woreMenuExpanded = false
                                onFixWithAgent?.invoke()
                            },
                        )
                    }
                }

                Surface(
                    onClick = {
                        AtelierHaptics.reject(view)
                        onNeverPair()
                    },
                    enabled = !isFeedbackBusy,
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f)),
                    shadowElevation = 0.dp,
                    modifier = Modifier
                        .size(48.dp)
                        .pressableScale(enabled = !isFeedbackBusy, pressedScale = 0.92f),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            painter = painterResource(R.drawable.ic_fitfolio_block),
                            contentDescription = "Never Pair",
                            tint = if (isFeedbackBusy) {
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

    if (showSlotPicker) {
        AlertDialog(
            onDismissRequest = { showSlotPicker = false },
            shape = MaterialTheme.shapes.large,
            containerColor = MaterialTheme.colorScheme.background,
            title = {
                Text(
                    text = "Swap One Piece",
                    style = MaterialTheme.typography.headlineMedium,
                )
            },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = "Pick which slot to replace from your closet:",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    val swappableSlots = buildList {
                        outfit.onePiece?.let { add(GarmentSlot.ONE_PIECE to it.name) }
                        outfit.top?.let { add(GarmentSlot.TOP to it.name) }
                        outfit.bottom?.let { add(GarmentSlot.BOTTOM to it.name) }
                        add(GarmentSlot.FOOTWEAR to outfit.footwear.name)
                        add(GarmentSlot.LAYER to (outfit.layer?.name ?: "Add / change outer layer"))
                        outfit.accessory?.let { add(GarmentSlot.ACCESSORY to it.name) }
                    }
                    swappableSlots.forEach { (slot, label) ->
                        OutlinedButton(
                            onClick = {
                                showSlotPicker = false
                                onSwapOnePiece(slot)
                            },
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text("${slot.displayName()}: $label", maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                    if (onOpenStudio != null && showStageStudioBadge) {
                        HorizontalDivider(
                            modifier = Modifier.padding(vertical = 2.dp),
                            color = MaterialTheme.colorScheme.outlineVariant,
                        )
                        Button(
                            onClick = {
                                showSlotPicker = false
                                onOpenStudio()
                            },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Icon(
                                painter = painterResource(R.drawable.ic_fitfolio_layers),
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "Open Mix & Match Studio",
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showSlotPicker = false }) {
                    Text("Cancel")
                }
            },
        )
    }
}

@Composable
private fun SwapDiagnosisButton(
    label: String,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val semantic = FitFolioThemeTokens.semantic
    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = CircleShape,
        color = semantic.studioCard,
        border = BorderStroke(1.dp, semantic.laundryContent.copy(alpha = 0.35f)),
        shadowElevation = 0.dp,
        modifier = Modifier
            .defaultMinSize(minHeight = 36.dp)
            .pressableScale(enabled = enabled, pressedScale = 0.96f),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Icon(
                painter = painterResource(R.drawable.ic_fitfolio_swap),
                contentDescription = null,
                tint = semantic.laundryContent,
                modifier = Modifier.size(15.dp),
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun EditorialFlatLayCollage(
    outfit: OutfitCandidate,
    onGarmentClick: ((Garment) -> Unit)?,
    enableSharedGarments: Boolean = false,
    sharedKeyPrefix: String? = null,
    pagerOffsetFractionProvider: () -> Float = { 0f },
) {
    val onePiece = outfit.onePiece
    val layer = outfit.layer
    val accessory = outfit.accessory
    val gyroOffset by rememberGyroParallaxOffset()
    val shouldShare = enableSharedGarments || !sharedKeyPrefix.isNullOrBlank()
    fun sharedKeyFor(garment: Garment): String? =
        if (shouldShare) atelierGarmentSharedKey(garment.id, sharedKeyPrefix) else null

    if (onePiece != null) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            FlatLayPieceFrame(
                garment = onePiece,
                onClick = onGarmentClick?.let { click -> { click(onePiece) } },
                tiltDegrees = -0.8f,
                parallaxOffset = gyroOffset,
                parallaxDepthDp = 3f,
                pagerOffsetFractionProvider = pagerOffsetFractionProvider,
                sharedKey = sharedKeyFor(onePiece),
                modifier = Modifier
                    .weight(1.04f)
                    .height(194.dp),
            )
            Column(
                modifier = Modifier.weight(0.96f),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                if (layer != null && accessory != null) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.Top,
                    ) {
                        FlatLayPieceFrame(
                            garment = layer,
                            onClick = onGarmentClick?.let { click -> { click(layer) } },
                            tiltDegrees = -1.4f,
                            parallaxOffset = gyroOffset,
                            parallaxDepthDp = 4.5f,
                            pagerOffsetFractionProvider = pagerOffsetFractionProvider,
                            sharedKey = sharedKeyFor(layer),
                            modifier = Modifier
                                .weight(1f)
                                .height(104.dp),
                        )
                        FlatLayPieceFrame(
                            garment = accessory,
                            onClick = onGarmentClick?.let { click -> { click(accessory) } },
                            tiltDegrees = 1.6f,
                            parallaxOffset = gyroOffset,
                            parallaxDepthDp = 5f,
                            pagerOffsetFractionProvider = pagerOffsetFractionProvider,
                            sharedKey = sharedKeyFor(accessory),
                            modifier = Modifier
                                .weight(0.88f)
                                .height(104.dp)
                                .offset(y = 4.dp),
                        )
                    }
                } else if (layer != null) {
                    FlatLayPieceFrame(
                        garment = layer,
                        onClick = onGarmentClick?.let { click -> { click(layer) } },
                        tiltDegrees = 1.2f,
                        parallaxOffset = gyroOffset,
                        parallaxDepthDp = 4.5f,
                        pagerOffsetFractionProvider = pagerOffsetFractionProvider,
                        sharedKey = sharedKeyFor(layer),
                        modifier = Modifier
                            .fillMaxWidth(0.92f)
                            .height(108.dp),
                    )
                } else if (accessory != null) {
                    FlatLayPieceFrame(
                        garment = accessory,
                        onClick = onGarmentClick?.let { click -> { click(accessory) } },
                        tiltDegrees = 1.4f,
                        parallaxOffset = gyroOffset,
                        parallaxDepthDp = 5f,
                        pagerOffsetFractionProvider = pagerOffsetFractionProvider,
                        sharedKey = sharedKeyFor(accessory),
                        modifier = Modifier
                            .fillMaxWidth(0.82f)
                            .height(100.dp),
                    )
                }
                FlatLayPieceFrame(
                    garment = outfit.footwear,
                    onClick = onGarmentClick?.let { click -> { click(outfit.footwear) } },
                    tiltDegrees = -1.0f,
                    parallaxOffset = gyroOffset,
                    parallaxDepthDp = 1.5f,
                    pagerOffsetFractionProvider = pagerOffsetFractionProvider,
                    sharedKey = sharedKeyFor(outfit.footwear),
                    modifier = Modifier
                        .fillMaxWidth(0.86f)
                        .height(if (layer == null && accessory == null) 104.dp else 74.dp),
                )
            }
        }
        return
    }

    val top = outfit.top ?: return
    val bottom = outfit.bottom ?: return
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Left side: Upper garment(s) stacked gently above Footwear (+ optional Accessory)
        Column(
            modifier = Modifier.weight(1.08f),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (layer != null) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.Top,
                ) {
                    FlatLayPieceFrame(
                        garment = layer,
                        onClick = onGarmentClick?.let { click -> { click(layer) } },
                        tiltDegrees = -1.6f,
                        parallaxOffset = gyroOffset,
                        parallaxDepthDp = 4.5f,
                        pagerOffsetFractionProvider = pagerOffsetFractionProvider,
                        sharedKey = sharedKeyFor(layer),
                        modifier = Modifier
                            .weight(1f)
                            .height(112.dp),
                    )
                    FlatLayPieceFrame(
                        garment = top,
                        onClick = onGarmentClick?.let { click -> { click(top) } },
                        tiltDegrees = 1.4f,
                        parallaxOffset = gyroOffset,
                        parallaxDepthDp = 3f,
                        pagerOffsetFractionProvider = pagerOffsetFractionProvider,
                        sharedKey = sharedKeyFor(top),
                        modifier = Modifier
                            .weight(1f)
                            .height(112.dp)
                            .offset(y = 4.dp),
                    )
                }
            } else {
                FlatLayPieceFrame(
                    garment = top,
                    onClick = onGarmentClick?.let { click -> { click(top) } },
                    tiltDegrees = -1.2f,
                    parallaxOffset = gyroOffset,
                    parallaxDepthDp = 3f,
                    pagerOffsetFractionProvider = pagerOffsetFractionProvider,
                    sharedKey = sharedKeyFor(top),
                    modifier = Modifier
                        .fillMaxWidth(0.92f)
                        .height(118.dp),
                )
            }

            if (accessory != null) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    FlatLayPieceFrame(
                        garment = outfit.footwear,
                        onClick = onGarmentClick?.let { click -> { click(outfit.footwear) } },
                        tiltDegrees = 1.2f,
                        parallaxOffset = gyroOffset,
                        parallaxDepthDp = 1.5f,
                        pagerOffsetFractionProvider = pagerOffsetFractionProvider,
                        sharedKey = sharedKeyFor(outfit.footwear),
                        modifier = Modifier
                            .weight(1.1f)
                            .height(70.dp),
                    )
                    FlatLayPieceFrame(
                        garment = accessory,
                        onClick = onGarmentClick?.let { click -> { click(accessory) } },
                        tiltDegrees = -1.4f,
                        parallaxOffset = gyroOffset,
                        parallaxDepthDp = 5f,
                        pagerOffsetFractionProvider = pagerOffsetFractionProvider,
                        sharedKey = sharedKeyFor(accessory),
                        modifier = Modifier
                            .weight(0.9f)
                            .height(70.dp),
                    )
                }
            } else {
                FlatLayPieceFrame(
                    garment = outfit.footwear,
                    onClick = onGarmentClick?.let { click -> { click(outfit.footwear) } },
                    tiltDegrees = 1.2f,
                    parallaxOffset = gyroOffset,
                    parallaxDepthDp = 1.5f,
                    pagerOffsetFractionProvider = pagerOffsetFractionProvider,
                    sharedKey = sharedKeyFor(outfit.footwear),
                    modifier = Modifier
                        .fillMaxWidth(0.84f)
                        .height(72.dp),
                )
            }
        }

        // Right side: Tall tailored bottom silhouette
        FlatLayPieceFrame(
            garment = bottom,
            onClick = onGarmentClick?.let { click -> { click(bottom) } },
            tiltDegrees = 0.8f,
            parallaxOffset = gyroOffset,
            parallaxDepthDp = 2.2f,
            pagerOffsetFractionProvider = pagerOffsetFractionProvider,
            sharedKey = sharedKeyFor(bottom),
            modifier = Modifier
                .weight(0.92f)
                .height(194.dp),
        )
    }
}

@Composable
private fun FlatLayPieceFrame(
    garment: Garment,
    onClick: (() -> Unit)?,
    @Suppress("UNUSED_PARAMETER") tiltDegrees: Float,
    modifier: Modifier = Modifier,
    parallaxOffset: Offset = Offset.Zero,
    parallaxDepthDp: Float = 0f,
    pagerOffsetFractionProvider: () -> Float = { 0f },
    sharedKey: String? = null,
) {
    val density = LocalDensity.current
    val prefersReducedMotion = rememberPrefersReducedMotion()
    val shiftXPx = with(density) { (parallaxOffset.x * parallaxDepthDp).dp.toPx() }
    val shiftYPx = with(density) { (parallaxOffset.y * parallaxDepthDp * 0.6f).dp.toPx() }
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .then(
                if (onClick != null) {
                    Modifier.clickable(role = Role.Button, onClick = onClick)
                } else {
                    Modifier
                },
            )
            .pressableScale(enabled = onClick != null, pressedScale = 0.96f)
            .graphicsLayer {
                val pagerShiftPx = if (prefersReducedMotion) {
                    0f
                } else {
                    (-pagerOffsetFractionProvider() * parallaxDepthDp * 3.8f * density.density)
                }
                translationX = shiftXPx + pagerShiftPx
                translationY = shiftYPx
            },
    ) {
        CutoutImage(
            imageCutoutPath = garment.imageCutoutPath,
            contentDescription = garment.name,
            slotFallback = garment.slot,
            cornerRadius = 12.dp,
            showFrame = false,
            innerPadding = 2.dp,
            autoTrim = true,
            crossfadeDurationMs = 0,
            sharedKey = sharedKey,
            castShadow = true,
            modifier = Modifier.matchParentSize(),
        )
    }
}

/**
 * Single-slot replacement sheet showing ranked alternatives evaluated by
 * `OutfitScoringEngine.swapSlotCandidates`.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SwapOnePieceBottomSheet(
    slot: GarmentSlot,
    candidates: List<OutfitCandidate>,
    onSelectCandidate: (OutfitCandidate) -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberBottomSheetState(
        initialValue = SheetValue.Hidden,
        enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
    )
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = MaterialTheme.shapes.extraLarge,
        containerColor = MaterialTheme.colorScheme.background,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = "SWAP OPTIONS",
                style = FitFolioEditorialText.eyebrow,
                color = FitFolioThemeTokens.semantic.bronzeAccent,
            )
            Text(
                text = "Swap ${slot.displayName()}",
                style = MaterialTheme.typography.headlineMedium,
            )
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            if (candidates.isEmpty()) {
                Text(
                    text = "No other ${slot.displayName().lowercase()} options pass weather, lane, and formality rules right now.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    itemsIndexed(
                        items = candidates,
                        key = { _, candidate -> OutfitActionHelper.outfitKey(candidate) },
                    ) { index, candidate ->
                        val swappedItem: Garment? = candidate.slotGarment(slot)
                        Surface(
                            onClick = { onSelectCandidate(candidate) },
                            shape = RectangleShape,
                            color = MaterialTheme.colorScheme.background,
                            shadowElevation = 0.dp,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(modifier = Modifier.fillMaxWidth()) {
                                if (index > 0) {
                                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                                }
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    if (swappedItem != null) {
                                        CutoutImage(
                                            imageCutoutPath = swappedItem.imageCutoutPath,
                                            contentDescription = swappedItem.name,
                                            slotFallback = slot,
                                            cornerRadius = 12.dp,
                                            modifier = Modifier.size(56.dp),
                                        )
                                    }
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = swappedItem?.name ?: if (slot == GarmentSlot.ACCESSORY) {
                                                "No accessory"
                                            } else {
                                                "No outer layer"
                                            },
                                            style = MaterialTheme.typography.titleSmall,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Text(
                                            text = swappedItem?.let {
                                                "${it.primaryColor.displayName()} · ${it.fit.displayName()}"
                                            } ?: if (slot == GarmentSlot.ACCESSORY) {
                                                "Wear outfit without accessory"
                                            } else {
                                                "Wear outfit without outer layer"
                                            },
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                    Text(
                                        text = "${candidate.score.roundToInt()} Match",
                                        style = FitFolioEditorialText.tabularSpec,
                                        color = FitFolioThemeTokens.semantic.scorePositiveContent,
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

/**
 * Dialog prompting the user to pick the 2 clashing garments to permanently veto (`Never Pair`).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun NeverPairDialog(
    outfit: OutfitCandidate,
    onConfirmNeverPair: (itemId1: String, itemId2: String) -> Unit,
    onDismiss: () -> Unit,
) {
    val semantic = FitFolioThemeTokens.semantic
    val garments = remember(outfit) { outfit.garments() }
    val selectedIds = remember(outfit) {
        mutableStateListOf<String>().apply {
            val primaryId = outfit.onePiece?.id ?: outfit.top?.id
            val secondaryId = outfit.bottom?.id ?: outfit.footwear.id
            if (primaryId != null) add(primaryId)
            if (secondaryId != primaryId) add(secondaryId)
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        shape = MaterialTheme.shapes.large,
        containerColor = MaterialTheme.colorScheme.background,
        title = {
            Text(
                text = "Never Pair Together",
                style = MaterialTheme.typography.headlineMedium,
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "Select the 2 items that clashed so Fitfolio never pairs them again:",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    garments.forEach { garment ->
                        val isSelected = garment.id in selectedIds
                        Surface(
                            selected = isSelected,
                            onClick = {
                                if (isSelected) {
                                    if (selectedIds.size > 1) {
                                        selectedIds.remove(garment.id)
                                    }
                                } else {
                                    if (selectedIds.size >= 2) {
                                        selectedIds.removeAt(0)
                                    }
                                    selectedIds.add(garment.id)
                                }
                            },
                            shape = CircleShape,
                            color = if (isSelected) MaterialTheme.colorScheme.primary else semantic.studioCard,
                            border = BorderStroke(
                                1.dp,
                                if (isSelected) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)
                                },
                            ),
                            shadowElevation = 0.dp,
                            modifier = Modifier.defaultMinSize(minHeight = 36.dp),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                if (isSelected) {
                                    Icon(
                                        painter = painterResource(R.drawable.ic_fitfolio_check),
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onPrimary,
                                        modifier = Modifier.size(13.dp),
                                    )
                                }
                                Text(
                                    text = "${garment.slot.displayName()}: ${garment.name}",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = if (isSelected) {
                                        MaterialTheme.colorScheme.onPrimary
                                    } else {
                                        MaterialTheme.colorScheme.onSurface
                                    },
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (selectedIds.size == 2) {
                        onConfirmNeverPair(selectedIds[0], selectedIds[1])
                    }
                },
                enabled = selectedIds.size == 2,
                shape = RoundedCornerShape(12.dp),
            ) {
                Text("Never Pair")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        },
    )
}
