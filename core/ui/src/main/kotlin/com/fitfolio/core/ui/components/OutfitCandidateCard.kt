package com.fitfolio.core.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.fitfolio.core.model.Garment
import com.fitfolio.core.model.GarmentSlot
import com.fitfolio.core.model.OccasionLane
import com.fitfolio.core.model.OutfitCandidate
import com.fitfolio.core.model.OutfitRatingLevel
import com.fitfolio.core.ui.R
import com.fitfolio.core.ui.theme.DisplayStageMode
import com.fitfolio.core.ui.theme.FitFolioEditorialText
import com.fitfolio.core.ui.theme.FitFolioThemeTokens
import com.fitfolio.core.ui.theme.LookArchetypeNamer
import com.fitfolio.core.ui.theme.pressableScale
import kotlin.math.roundToInt

/**
 * Editorial lookbook card featuring a warm-oat studio flat-lay composition,
 * Instrument Serif look archetype headline, collapsible perceptual score breakdown,
 * 4-level tap-rating bar, smart swap diagnosis, Edge-AI styling tips, and tactile pill actions.
 */
@OptIn(ExperimentalLayoutApi::class)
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
) {
    val semantic = FitFolioThemeTokens.semantic
    val haptics = LocalHapticFeedback.current
    var showSlotPicker by remember { mutableStateOf(false) }
    var showScoreBreakdown by remember { mutableStateOf(false) }
    val archetype = remember(outfit, laneHint) {
        LookArchetypeNamer.describe(outfit, laneHint)
    }

    AtelierStudioCard(
        modifier = modifier,
        shape = RoundedCornerShape(26.dp),
        containerColor = semantic.studioCard,
        contentPadding = PaddingValues(14.dp),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            // 1. Score (tappable to toggle breakdown) + Untried badge header
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Surface(
                        onClick = { showScoreBreakdown = !showScoreBreakdown },
                        shape = CircleShape,
                        color = semantic.scorePositiveContainer,
                        modifier = Modifier.pressableScale(pressedScale = 0.96f),
                    ) {
                        Row(
                            modifier = Modifier.padding(start = 12.dp, end = 8.dp, top = 5.dp, bottom = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(3.dp),
                        ) {
                            Text(
                                text = "${outfit.score.roundToInt()} Match",
                                style = MaterialTheme.typography.labelLarge,
                                color = semantic.scorePositiveContent,
                            )
                            Icon(
                                imageVector = if (showScoreBreakdown) {
                                    Icons.Rounded.KeyboardArrowUp
                                } else {
                                    Icons.Rounded.KeyboardArrowDown
                                },
                                contentDescription = null,
                                tint = semantic.scorePositiveContent,
                                modifier = Modifier.size(16.dp),
                            )
                        }
                    }
                    if (outfit.isUntriedMatch) {
                        Surface(
                            shape = CircleShape,
                            color = semantic.untriedBadgeContainer,
                        ) {
                            Text(
                                text = "Untried Match",
                                style = MaterialTheme.typography.labelMedium,
                                color = semantic.untriedBadgeContent,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                            )
                        }
                    }
                }
                Text(
                    text = if (outfit.layer != null) "4 pieces" else "3 pieces",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            // 2. Warm Oat Lookbook Studio Stage (Flat-lay or Mannequin composition + Serif title)
            Surface(
                shape = RoundedCornerShape(22.dp),
                color = semantic.cutoutStage,
                border = BorderStroke(1.dp, semantic.cutoutBorder),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 11.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (onOpenStudio != null) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Surface(
                                onClick = onOpenStudio,
                                enabled = !isFeedbackBusy,
                                shape = CircleShape,
                                color = semantic.studioCard,
                                border = BorderStroke(1.dp, semantic.bronzeAccent.copy(alpha = 0.35f)),
                                modifier = Modifier.pressableScale(enabled = !isFeedbackBusy, pressedScale = 0.95f),
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                    horizontalArrangement = Arrangement.spacedBy(5.dp),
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

                    when (displayStageMode) {
                        DisplayStageMode.FLAT_LAY -> EditorialFlatLayCollage(
                            outfit = outfit,
                            onGarmentClick = onGarmentClick,
                        )
                        DisplayStageMode.MANNEQUIN -> MannequinStage(
                            outfit = outfit,
                            onGarmentClick = onGarmentClick,
                            modifier = Modifier.height(216.dp),
                        )
                    }

                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                        modifier = Modifier.padding(horizontal = 6.dp),
                    ) {
                        Text(
                            text = archetype.title,
                            style = FitFolioEditorialText.lookTitle,
                            color = MaterialTheme.colorScheme.onSurface,
                            textAlign = TextAlign.Center,
                        )
                        Text(
                            text = archetype.subtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }

            // 3. Swap comparison card ("Looks Better" / "Original Better") OR 4-level tap-rating bar
            AnimatedVisibility(
                visible = swapComparison != null,
                enter = fadeIn() + expandVertically(),
                exit = fadeOut() + shrinkVertically(),
            ) {
                if (swapComparison != null) {
                    val newScore = outfit.score.roundToInt()
                    val oldScore = swapComparison.originalOutfit.score.roundToInt()
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = semantic.bronzeSoft.copy(alpha = 0.55f),
                        border = BorderStroke(1.dp, semantic.bronzeAccent.copy(alpha = 0.28f)),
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
                                    text = "SWAPPED ${swapComparison.swappedSlot.displayName().uppercase()} • WAS ${swapComparison.replacedPieceName.uppercase()}",
                                    style = FitFolioEditorialText.eyebrow,
                                    color = semantic.bronzeAccent,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = "$newScore vs $oldScore orig",
                                    style = MaterialTheme.typography.labelSmall,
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
                                            imageVector = Icons.Rounded.Check,
                                            contentDescription = null,
                                            tint = semantic.scorePositiveContent,
                                            modifier = Modifier.size(16.dp),
                                        )
                                        Text(
                                            text = "Rated better than FitFolio pick — ML taste updated",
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
                                                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                                onRateSwap(true)
                                            },
                                            enabled = !isFeedbackBusy,
                                            shape = CircleShape,
                                            color = semantic.scorePositiveContainer,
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
                                                    imageVector = Icons.Rounded.Check,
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
                                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                onRateSwap(false)
                                            },
                                            enabled = !isFeedbackBusy,
                                            shape = CircleShape,
                                            color = semantic.studioCard,
                                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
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
                    OutfitRatingBar(
                        currentRating = currentRating,
                        enabled = !isFeedbackBusy,
                        onRateOutfit = onRateOutfit,
                    )
                }
            }

            // 4. Weakest-piece diagnosis & 1-tap swap chips
            val diagnosis = outfit.weakestPieceDiagnosis?.takeIf { it.mismatchProbability > 0.65 }
            AnimatedVisibility(
                visible = diagnosis != null,
                enter = fadeIn() + expandVertically(),
                exit = fadeOut() + shrinkVertically(),
            ) {
                if (diagnosis != null) {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = semantic.laundryContainer,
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
                                    style = MaterialTheme.typography.labelSmall,
                                    color = semantic.laundryContent.copy(alpha = 0.85f),
                                )
                            }
                            val topSwaps = diagnosis.suggestedSwapIds.take(2)
                            if (topSwaps.isNotEmpty()) {
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    topSwaps.forEachIndexed { index, swapId ->
                                        val candidateLabel = swapCandidateLabels[swapId]
                                            ?.takeIf { it.isNotBlank() }
                                            ?: "${diagnosis.slot.displayName()} #${index + 1}"
                                        AssistChip(
                                            onClick = {
                                                if (onInstantSwapSuggestion != null) {
                                                    onInstantSwapSuggestion(diagnosis.slot, swapId)
                                                } else {
                                                    onSwapOnePiece(diagnosis.slot)
                                                }
                                            },
                                            enabled = !isFeedbackBusy,
                                            leadingIcon = {
                                                Icon(
                                                    painter = painterResource(R.drawable.ic_fitfolio_swap),
                                                    contentDescription = null,
                                                    modifier = Modifier.size(16.dp),
                                                )
                                            },
                                            label = {
                                                Text(
                                                    text = "Swap: $candidateLabel",
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                            },
                                        )
                                    }
                                }
                            } else {
                                AssistChip(
                                    onClick = { onSwapOnePiece(diagnosis.slot) },
                                    enabled = !isFeedbackBusy,
                                    leadingIcon = {
                                        Icon(
                                            painter = painterResource(R.drawable.ic_fitfolio_swap),
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp),
                                        )
                                    },
                                    label = { Text("Swap ${diagnosis.slot.displayName()}", maxLines = 1) },
                                )
                            }
                        }
                    }
                }
            }

            // 5. Edge-AI styling tip or prompt
            if (!stylingTip.isNullOrBlank()) {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.tertiaryContainer,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_fitfolio_sparkles),
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onTertiaryContainer,
                            modifier = Modifier.size(16.dp),
                        )
                        Text(
                            text = stylingTip,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onTertiaryContainer,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            } else if (edgeAiAvailable && onRequestStylingTip != null) {
                AssistChip(
                    onClick = onRequestStylingTip,
                    enabled = !isLoadingStylingTip && !isFeedbackBusy,
                    shape = CircleShape,
                    leadingIcon = {
                        if (isLoadingStylingTip) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(14.dp),
                                strokeWidth = 2.dp,
                            )
                        } else {
                            Icon(
                                painter = painterResource(R.drawable.ic_fitfolio_sparkles),
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                        }
                    },
                    label = {
                        Text(
                            text = if (isLoadingStylingTip) "Getting styling tip..." else "Edge-AI Styling Tip",
                            maxLines = 1,
                        )
                    },
                )
            }

            // 6. Collapsible scoring metric breakdown drawer (toggled via "XX Match" pill)
            AnimatedVisibility(
                visible = showScoreBreakdown,
                enter = fadeIn() + expandVertically(),
                exit = fadeOut() + shrinkVertically(),
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        ScoreMetricPill("Color ${outfit.colorScore.roundToInt()}")
                        ScoreMetricPill("Fit ${outfit.silhouetteScore.roundToInt()}")
                        ScoreMetricPill("Shoes ${outfit.footwearScore.roundToInt()}")
                        ScoreMetricPill("Face ${outfit.faceScore.roundToInt()}")
                        outfit.neuralScore?.let { neural ->
                            ScoreMetricPill("Neural ${neural.roundToInt()}")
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

            // 7. Editorial Pill Action Bar (Swap 1 + Wore This + compact Never Pair icon button)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedButton(
                    onClick = { showSlotPicker = true },
                    enabled = !isFeedbackBusy,
                    shape = CircleShape,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 12.dp),
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(minHeight = 46.dp)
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

                Button(
                    onClick = {
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        onWoreThis()
                    },
                    enabled = !isFeedbackBusy,
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary,
                    ),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
                    modifier = Modifier
                        .weight(1.3f)
                        .defaultMinSize(minHeight = 46.dp)
                        .pressableScale(enabled = !isFeedbackBusy),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Check,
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
                    onClick = onNeverPair,
                    enabled = !isFeedbackBusy,
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier
                        .size(46.dp)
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
                        add(GarmentSlot.TOP to outfit.top.name)
                        add(GarmentSlot.BOTTOM to outfit.bottom.name)
                        add(GarmentSlot.FOOTWEAR to outfit.footwear.name)
                        add(GarmentSlot.LAYER to (outfit.layer?.name ?: "Add / change outer layer"))
                    }
                    swappableSlots.forEach { (slot, label) ->
                        OutlinedButton(
                            onClick = {
                                showSlotPicker = false
                                onSwapOnePiece(slot)
                            },
                            shape = CircleShape,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text("${slot.displayName()}: $label", maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                    if (onOpenStudio != null) {
                        HorizontalDivider(
                            modifier = Modifier.padding(vertical = 2.dp),
                            color = MaterialTheme.colorScheme.outlineVariant,
                        )
                        Button(
                            onClick = {
                                showSlotPicker = false
                                onOpenStudio()
                            },
                            shape = CircleShape,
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
private fun EditorialFlatLayCollage(
    outfit: OutfitCandidate,
    onGarmentClick: ((Garment) -> Unit)?,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Left side: Upper garment(s) stacked gently above Footwear
        Column(
            modifier = Modifier.weight(1.08f),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            val layer = outfit.layer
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
                        modifier = Modifier
                            .weight(1f)
                            .height(100.dp),
                    )
                    FlatLayPieceFrame(
                        garment = outfit.top,
                        onClick = onGarmentClick?.let { click -> { click(outfit.top) } },
                        tiltDegrees = 1.4f,
                        modifier = Modifier
                            .weight(1f)
                            .height(100.dp)
                            .offset(y = 6.dp),
                    )
                }
            } else {
                FlatLayPieceFrame(
                    garment = outfit.top,
                    onClick = onGarmentClick?.let { click -> { click(outfit.top) } },
                    tiltDegrees = -1.2f,
                    modifier = Modifier
                        .fillMaxWidth(0.92f)
                        .height(106.dp),
                )
            }

            FlatLayPieceFrame(
                garment = outfit.footwear,
                onClick = onGarmentClick?.let { click -> { click(outfit.footwear) } },
                tiltDegrees = 1.2f,
                modifier = Modifier
                    .fillMaxWidth(0.84f)
                    .height(64.dp),
            )
        }

        // Right side: Tall tailored bottom silhouette
        FlatLayPieceFrame(
            garment = outfit.bottom,
            onClick = onGarmentClick?.let { click -> { click(outfit.bottom) } },
            tiltDegrees = 0.8f,
            modifier = Modifier
                .weight(0.92f)
                .height(176.dp),
        )
    }
}

@Composable
private fun FlatLayPieceFrame(
    garment: Garment,
    onClick: (() -> Unit)?,
    tiltDegrees: Float,
    modifier: Modifier = Modifier,
) {
    val semantic = FitFolioThemeTokens.semantic
    Surface(
        onClick = { onClick?.invoke() },
        enabled = onClick != null,
        shape = RoundedCornerShape(16.dp),
        color = semantic.studioCard,
        border = BorderStroke(1.dp, semantic.cutoutBorder),
        shadowElevation = 2.dp,
        modifier = modifier
            .graphicsLayer { rotationZ = tiltDegrees }
            .pressableScale(enabled = onClick != null, pressedScale = 0.96f),
    ) {
        Box(modifier = Modifier.padding(3.dp)) {
            CutoutImage(
                imageCutoutPath = garment.imageCutoutPath,
                contentDescription = garment.name,
                slotFallback = garment.slot,
                cornerRadius = 12.dp,
                showFrame = false,
                modifier = Modifier.matchParentSize(),
            )
            Box(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(5.dp)
                    .clip(CircleShape)
                    .background(semantic.studioCard.copy(alpha = 0.9f))
                    .padding(horizontal = 7.dp, vertical = 2.dp),
            ) {
                Text(
                    text = garment.slot.displayName(),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun OutfitRatingBar(
    currentRating: OutfitRatingLevel?,
    enabled: Boolean,
    onRateOutfit: (OutfitRatingLevel) -> Unit,
) {
    val semantic = FitFolioThemeTokens.semantic
    val haptics = LocalHapticFeedback.current

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Surface(
            shape = CircleShape,
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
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
                        animationSpec = tween(durationMillis = 160),
                        label = "ratingBg_${level.name}",
                    )
                    val contentColor by animateColorAsState(
                        targetValue = if (isSelected) activeContent else MaterialTheme.colorScheme.onSurfaceVariant,
                        animationSpec = tween(durationMillis = 160),
                        label = "ratingFg_${level.name}",
                    )
                    val borderColor by animateColorAsState(
                        targetValue = if (isSelected) activeBorder else Color.Transparent,
                        animationSpec = tween(durationMillis = 160),
                        label = "ratingBorder_${level.name}",
                    )

                    Surface(
                        selected = isSelected,
                        onClick = {
                            haptics.performHapticFeedback(
                                if (level == OutfitRatingLevel.LOVE) {
                                    HapticFeedbackType.LongPress
                                } else {
                                    HapticFeedbackType.TextHandleMove
                                },
                            )
                            onRateOutfit(level)
                        },
                        enabled = enabled,
                        shape = CircleShape,
                        color = containerColor,
                        contentColor = contentColor,
                        border = BorderStroke(1.dp, borderColor),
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
            Surface(
                shape = CircleShape,
                color = semantic.scorePositiveContainer,
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Check,
                        contentDescription = null,
                        tint = semantic.scorePositiveContent,
                        modifier = Modifier.size(12.dp),
                    )
                    Text(
                        text = "Saved to personal taste",
                        style = MaterialTheme.typography.labelSmall,
                        color = semantic.scorePositiveContent,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

@Composable
private fun ScoreMetricPill(text: String) {
    Surface(
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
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
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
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
                text = "CURATED ALTERNATIVES",
                style = FitFolioEditorialText.eyebrow,
                color = FitFolioThemeTokens.semantic.bronzeAccent,
            )
            Text(
                text = "Swap ${slot.displayName()}",
                style = MaterialTheme.typography.headlineMedium,
            )
            if (candidates.isEmpty()) {
                Text(
                    text = "No other ${slot.displayName().lowercase()}s pass weather, lane, and formality rules right now.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    items(
                        items = candidates,
                        key = { "${it.top.id}_${it.bottom.id}_${it.footwear.id}_${it.layer?.id.orEmpty()}" },
                    ) { candidate ->
                        val swappedItem: Garment? = when (slot) {
                            GarmentSlot.TOP -> candidate.top
                            GarmentSlot.BOTTOM -> candidate.bottom
                            GarmentSlot.FOOTWEAR -> candidate.footwear
                            GarmentSlot.LAYER -> candidate.layer
                        }
                        AtelierStudioCard(
                            onClick = { onSelectCandidate(candidate) },
                            shape = RoundedCornerShape(18.dp),
                            containerColor = FitFolioThemeTokens.semantic.studioCard,
                            contentPadding = PaddingValues(12.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                if (swappedItem != null) {
                                    CutoutImage(
                                        imageCutoutPath = swappedItem.imageCutoutPath,
                                        contentDescription = swappedItem.name,
                                        slotFallback = slot,
                                        cornerRadius = 14.dp,
                                        modifier = Modifier.size(58.dp),
                                    )
                                }
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = swappedItem?.name ?: "No outer layer",
                                        style = MaterialTheme.typography.titleSmall,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = swappedItem?.let {
                                            "${it.primaryColor.displayName()} • ${it.fit.displayName()}"
                                        } ?: "Wear top solo without layer",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                Surface(
                                    shape = CircleShape,
                                    color = FitFolioThemeTokens.semantic.scorePositiveContainer,
                                ) {
                                    Text(
                                        text = "${candidate.score.roundToInt()}",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = FitFolioThemeTokens.semantic.scorePositiveContent,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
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
    val garments = remember(outfit) { outfit.garments() }
    val selectedIds = remember(outfit) {
        mutableStateListOf<String>().apply {
            add(outfit.top.id)
            add(outfit.bottom.id)
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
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
                    text = "Select the 2 items that clashed so FitFolio never pairs them again:",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    garments.forEach { garment ->
                        val isSelected = garment.id in selectedIds
                        FilterChip(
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
                            label = {
                                Text("${garment.slot.displayName()}: ${garment.name}", maxLines = 1)
                            },
                        )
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
                shape = CircleShape,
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
