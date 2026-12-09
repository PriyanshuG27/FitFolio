package com.fitfolio.feature.scanner

import android.graphics.BitmapFactory
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.fitfolio.core.database.storage.CutoutPathValidator
import com.fitfolio.core.model.OccasionLane
import com.fitfolio.core.model.StoreWishlistItem
import com.fitfolio.core.ui.R as CoreUiR
import com.fitfolio.core.ui.components.ColorDot
import com.fitfolio.core.ui.components.EditorialSection
import com.fitfolio.core.ui.components.OccasionLaneSelector
import com.fitfolio.core.ui.components.displayName
import com.fitfolio.core.ui.theme.EditorialRollingCounter
import com.fitfolio.core.ui.theme.FitFolioEditorialText
import com.fitfolio.core.ui.theme.FitFolioThemeTokens
import com.fitfolio.core.ui.theme.atelierGarmentSharedKey
import com.fitfolio.core.ui.theme.pressableScale
import java.io.File
import kotlin.math.roundToInt

@Composable
internal fun WishlistStage(
    uiState: StoreScannerUiState,
    wishlistDir: File,
    onSelectLane: (OccasionLane) -> Unit,
    onSwitchToScanner: () -> Unit,
    onSelectCompareCandidateA: (String) -> Unit,
    onSelectCompareCandidateB: (String) -> Unit,
    onBoughtThis: (String) -> Unit,
    onDeleteWishlistItem: (String) -> Unit,
    onOpenGarmentDetail: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val semantic = FitFolioThemeTokens.semantic
    val evaluated = uiState.evaluatedWishlist

    Column(
        modifier = modifier
            .verticalScroll(rememberScrollState())
            .padding(top = 6.dp),
    ) {
        // 1. Live closet context & lane selector
        EditorialSection(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
            containerColor = semantic.studioCard,
            showTopDivider = false,
            showBottomDivider = true,
            contentPadding = PaddingValues(horizontal = 18.dp, vertical = 14.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "LIVE CLOSET RE-SIMULATION",
                    style = FitFolioEditorialText.eyebrow,
                    color = semantic.bronzeAccent,
                )
                Text(
                    text = "Re-scored live against ${uiState.closetSize} confirmed closet item${if (uiState.closetSize == 1) "" else "s"} · ${uiState.weather.tempC.roundToInt()}°C",
                    style = FitFolioEditorialText.tabularSpec,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OccasionLaneSelector(
                    selectedLane = uiState.selectedLane,
                    onSelectLane = onSelectLane,
                )
            }
        }

        if (evaluated.isEmpty()) {
            EditorialSection(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                containerColor = semantic.studioCard,
                showTopDivider = false,
                showBottomDivider = true,
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 24.dp),
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.Start,
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(
                        text = "WISHLIST",
                        style = FitFolioEditorialText.eyebrow,
                        color = semantic.bronzeAccent,
                    )
                    Text(
                        text = "No wishlist items yet",
                        style = MaterialTheme.typography.displaySmall,
                        textAlign = TextAlign.Start,
                    )
                    Text(
                        text = "Scan a store item and tap \"Save to Wishlist\" to keep it isolated from your closet, compare any two picks side by side, and promote with \"Bought This\".",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Start,
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Button(
                        onClick = onSwitchToScanner,
                        shape = RoundedCornerShape(16.dp),
                        elevation = ButtonDefaults.buttonElevation(
                            defaultElevation = 1.5.dp,
                            pressedElevation = 0.dp,
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 48.dp)
                            .pressableScale(),
                    ) {
                        Text("Scan a Store Item")
                    }
                }
            }
        } else {
            // 2. 2-up Side-by-Side Comparison Band
            if (evaluated.size >= 2 && uiState.comparison != null) {
                WishlistComparisonCard(
                    comparison = uiState.comparison,
                    wishlistDir = wishlistDir,
                )
            } else {
                EditorialSection(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                    containerColor = semantic.cutoutStage,
                    showTopDivider = false,
                    showBottomDivider = true,
                    contentPadding = PaddingValues(horizontal = 18.dp, vertical = 14.dp),
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = "Compare A vs B",
                            style = MaterialTheme.typography.titleMedium,
                        )
                        Text(
                            text = "Save 1 more item to compare versatility %, new outfits unlocked, lane fit, and closet duplicates side by side.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            // 3. Saved Wishlist Items Header
            EditorialSection(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                containerColor = semantic.studioCard,
                showTopDivider = false,
                showBottomDivider = true,
                contentPadding = PaddingValues(horizontal = 18.dp, vertical = 12.dp),
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = "SAVED LIST",
                        style = FitFolioEditorialText.eyebrow,
                        color = semantic.bronzeAccent,
                    )
                    Text(
                        text = "Saved Candidates (${evaluated.size})",
                        style = MaterialTheme.typography.headlineMedium,
                    )
                }
            }

            evaluated.forEach { evalItem ->
                WishlistCandidateCard(
                    evaluated = evalItem,
                    wishlistDir = wishlistDir,
                    showCompareControls = evaluated.size >= 2,
                    isCompareA = uiState.compareCandidateAId == evalItem.id,
                    isCompareB = uiState.compareCandidateBId == evalItem.id,
                    isPromoting = uiState.promotingWishlistId == evalItem.id,
                    anyPromoting = uiState.promotingWishlistId != null,
                    onSelectCompareA = { onSelectCompareCandidateA(evalItem.id) },
                    onSelectCompareB = { onSelectCompareCandidateB(evalItem.id) },
                    onBoughtThis = { onBoughtThis(evalItem.id) },
                    onDelete = { onDeleteWishlistItem(evalItem.id) },
                    onOpenGarmentDetail = onOpenGarmentDetail,
                )
            }
        }

        Spacer(modifier = Modifier.height(104.dp))
    }
}

@Composable
private fun WishlistComparisonCard(
    comparison: WishlistComparisonResult,
    wishlistDir: File,
) {
    val semantic = FitFolioThemeTokens.semantic
    val metricsA = comparison.candidateA
    val metricsB = comparison.candidateB
    val evalA = metricsA.evaluated
    val evalB = metricsB.evaluated

    EditorialSection(
        modifier = Modifier
            .padding(horizontal = 16.dp, vertical = 6.dp)
            .testTag("wishlist_comparison_card"),
        containerColor = semantic.studioCard,
        showTopDivider = false,
        showBottomDivider = true,
        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 18.dp),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = "SIDE-BY-SIDE COMPARISON",
                    style = FitFolioEditorialText.eyebrow,
                    color = semantic.bronzeAccent,
                )
                Text(
                    text = "Compare A vs B",
                    style = MaterialTheme.typography.headlineMedium,
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                ComparisonCandidateHeaderColumn(
                    badgeLabel = "Candidate A",
                    isWinner = comparison.winner == ComparisonWinner.CANDIDATE_A,
                    evaluated = evalA,
                    wishlistDir = wishlistDir,
                    modifier = Modifier.weight(1f),
                )
                ComparisonCandidateHeaderColumn(
                    badgeLabel = "Candidate B",
                    isWinner = comparison.winner == ComparisonWinner.CANDIDATE_B,
                    evaluated = evalB,
                    wishlistDir = wishlistDir,
                    modifier = Modifier.weight(1f),
                )
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            ComparisonMetricRow(
                metricLabel = "Versatility",
                valueA = "${evalA.versatilityPct}%",
                valueB = "${evalB.versatilityPct}%",
                highlightA = evalA.versatilityPct > evalB.versatilityPct,
                highlightB = evalB.versatilityPct > evalA.versatilityPct,
            )
            ComparisonMetricRow(
                metricLabel = "New Outfits >= 82",
                valueA = "${evalA.unlocked82PlusCount}",
                valueB = "${evalB.unlocked82PlusCount}",
                highlightA = evalA.unlocked82PlusCount > evalB.unlocked82PlusCount,
                highlightB = evalB.unlocked82PlusCount > evalA.unlocked82PlusCount,
            )
            ComparisonMetricRow(
                metricLabel = "Personal Fit",
                valueA = "${evalA.personalFitScore.roundToInt()}",
                valueB = "${evalB.personalFitScore.roundToInt()}",
                highlightA = evalA.personalFitScore > evalB.personalFitScore + 0.5,
                highlightB = evalB.personalFitScore > evalA.personalFitScore + 0.5,
            )
            ComparisonMetricRow(
                metricLabel = "Lane Fit",
                valueA = metricsA.laneFitLabel,
                valueB = metricsB.laneFitLabel,
                highlightA = evalA.supportedLaneCount > evalB.supportedLaneCount ||
                    (evalA.fitsSelectedLane && !evalB.fitsSelectedLane),
                highlightB = evalB.supportedLaneCount > evalA.supportedLaneCount ||
                    (evalB.fitsSelectedLane && !evalA.fitsSelectedLane),
            )
            ComparisonMetricRow(
                metricLabel = "Redundancy",
                valueA = metricsA.redundancyLabel,
                valueB = metricsB.redundancyLabel,
                highlightA = evalA.redundantMatches.size < evalB.redundantMatches.size,
                highlightB = evalB.redundantMatches.size < evalA.redundantMatches.size,
            )
            ComparisonMetricRow(
                metricLabel = "Wardrobe Gap",
                valueA = evalA.gapFillSummary,
                valueB = evalB.gapFillSummary,
                highlightA = evalA.isGapFill && !evalB.isGapFill,
                highlightB = evalB.isGapFill && !evalA.isGapFill,
            )

            Surface(
                shape = RoundedCornerShape(16.dp),
                color = semantic.scorePositiveContainer,
                border = BorderStroke(1.dp, semantic.scorePositiveContent.copy(alpha = 0.25f)),
                shadowElevation = 0.dp,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier.padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(
                        painter = painterResource(CoreUiR.drawable.ic_fitfolio_check),
                        contentDescription = null,
                        tint = semantic.scorePositiveContent,
                        modifier = Modifier.size(18.dp),
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = when (comparison.winner) {
                                ComparisonWinner.CANDIDATE_A -> "Winner: ${evalA.report.candidate.name}"
                                ComparisonWinner.CANDIDATE_B -> "Winner: ${evalB.report.candidate.name}"
                                ComparisonWinner.TIE -> "Tie: Equal Wardrobe Impact"
                            },
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = semantic.scorePositiveContent,
                        )
                        Text(
                            text = comparison.winnerReason,
                            style = MaterialTheme.typography.bodySmall,
                            color = semantic.scorePositiveContent,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ComparisonCandidateHeaderColumn(
    badgeLabel: String,
    isWinner: Boolean,
    evaluated: WishlistEvaluatedItem,
    wishlistDir: File,
    modifier: Modifier = Modifier,
) {
    val semantic = FitFolioThemeTokens.semantic
    val item = evaluated.item
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.Start,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Surface(
            shape = CircleShape,
            color = if (isWinner) semantic.scorePositiveContainer else semantic.cutoutStage,
            border = BorderStroke(
                1.dp,
                if (isWinner) semantic.scorePositiveContent.copy(alpha = 0.25f) else MaterialTheme.colorScheme.outlineVariant,
            ),
            shadowElevation = 0.dp,
        ) {
            Text(
                text = if (isWinner) "$badgeLabel · Top Pick" else badgeLabel,
                style = FitFolioEditorialText.tabularSpec,
                color = if (isWinner) semantic.scorePositiveContent else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
            )
        }
        WishlistCutoutPreview(
            item = item,
            wishlistDir = wishlistDir,
            cornerRadius = 16.dp,
            castShadow = true,
            modifier = Modifier
                .fillMaxWidth()
                .height(92.dp),
        )
        Text(
            text = evaluated.report.candidate.name,
            style = MaterialTheme.typography.titleSmall,
            textAlign = TextAlign.Start,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        val meta = listOfNotNull(
            item.slot.displayName(),
            item.priceNote?.takeIf { it.isNotBlank() },
        ).joinToString(" · ")
        Text(
            text = meta,
            style = FitFolioEditorialText.tabularSpec,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun ComparisonMetricRow(
    metricLabel: String,
    valueA: String,
    valueB: String,
    highlightA: Boolean,
    highlightB: Boolean,
) {
    val semantic = FitFolioThemeTokens.semantic
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            text = metricLabel.uppercase(),
            style = FitFolioEditorialText.eyebrow,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = if (highlightA) semantic.scorePositiveContainer else semantic.cutoutStage,
                border = BorderStroke(
                    1.dp,
                    if (highlightA) semantic.scorePositiveContent.copy(alpha = 0.25f) else MaterialTheme.colorScheme.outlineVariant,
                ),
                shadowElevation = 0.dp,
                modifier = Modifier.weight(1f),
            ) {
                Text(
                    text = valueA,
                    style = FitFolioEditorialText.tabularSpec.copy(
                        fontWeight = if (highlightA) FontWeight.SemiBold else FontWeight.Normal,
                    ),
                    color = if (highlightA) semantic.scorePositiveContent else MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                )
            }
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = if (highlightB) semantic.scorePositiveContainer else semantic.cutoutStage,
                border = BorderStroke(
                    1.dp,
                    if (highlightB) semantic.scorePositiveContent.copy(alpha = 0.25f) else MaterialTheme.colorScheme.outlineVariant,
                ),
                shadowElevation = 0.dp,
                modifier = Modifier.weight(1f),
            ) {
                Text(
                    text = valueB,
                    style = FitFolioEditorialText.tabularSpec.copy(
                        fontWeight = if (highlightB) FontWeight.SemiBold else FontWeight.Normal,
                    ),
                    color = if (highlightB) semantic.scorePositiveContent else MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun WishlistCandidateCard(
    evaluated: WishlistEvaluatedItem,
    wishlistDir: File,
    showCompareControls: Boolean,
    isCompareA: Boolean,
    isCompareB: Boolean,
    isPromoting: Boolean,
    anyPromoting: Boolean,
    onSelectCompareA: () -> Unit,
    onSelectCompareB: () -> Unit,
    onBoughtThis: () -> Unit,
    onDelete: () -> Unit,
    onOpenGarmentDetail: (String) -> Unit,
) {
    val semantic = FitFolioThemeTokens.semantic
    val haptics = LocalHapticFeedback.current
    val item = evaluated.item
    val report = evaluated.report
    var showTopCombo by remember(item.id) { mutableStateOf(false) }

    EditorialSection(
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
        containerColor = semantic.studioCard,
        showTopDivider = false,
        showBottomDivider = true,
        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 16.dp),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                WishlistCutoutPreview(
                    item = item,
                    wishlistDir = wishlistDir,
                    cornerRadius = 16.dp,
                    castShadow = true,
                    sharedKey = atelierGarmentSharedKey(item.id, "garment_hero"),
                    modifier = Modifier.size(72.dp),
                )
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = report.candidate.name,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        ColorDot(colorBucket = item.primaryColor, size = 12.dp)
                        val meta = listOfNotNull(
                            item.primaryColor.displayName(),
                            item.slot.displayName(),
                            item.priceNote?.takeIf { it.isNotBlank() },
                        ).joinToString(" · ")
                        Text(
                            text = meta,
                            style = FitFolioEditorialText.tabularSpec,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (!item.brandNote.isNullOrBlank()) {
                        Text(
                            text = "Brand: ${item.brandNote}",
                            style = FitFolioEditorialText.tabularSpec,
                            color = semantic.bronzeAccent,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }

            // Tabular ·-separated spec ledger replacing floating pills
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(0.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    EditorialRollingCounter(
                        value = evaluated.unlocked82PlusCount,
                        suffix = " outfits >= 82",
                        style = FitFolioEditorialText.tabularSpec.copy(fontWeight = FontWeight.SemiBold),
                        color = if (evaluated.unlocked82PlusCount > 0) {
                            semantic.scorePositiveContent
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    )
                    Text(
                        text = " · ",
                        style = FitFolioEditorialText.tabularSpec,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    EditorialRollingCounter(
                        value = evaluated.versatilityPct,
                        suffix = "% versatility",
                        style = FitFolioEditorialText.tabularSpec,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = " · ${evaluated.supportedLaneCount}/5 lanes",
                        style = FitFolioEditorialText.tabularSpec,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                if (evaluated.gapFillSummary.isNotBlank() || evaluated.report.hasCandidateEmbedding) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(0.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        if (evaluated.gapFillSummary.isNotBlank()) {
                            Text(
                                text = evaluated.gapFillSummary,
                                style = FitFolioEditorialText.tabularSpec,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        if (evaluated.report.hasCandidateEmbedding) {
                            if (evaluated.gapFillSummary.isNotBlank()) {
                                Text(
                                    text = " · ",
                                    style = FitFolioEditorialText.tabularSpec,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            val redundancyText = when {
                                evaluated.isStrongSkipWarning -> "Skip (${evaluated.redundantMatches.size} >90%)"
                                evaluated.redundantMatches.size == 1 -> "1 similar in closet"
                                else -> "Unique addition"
                            }
                            val redundancyColor = when {
                                evaluated.isStrongSkipWarning -> MaterialTheme.colorScheme.error
                                evaluated.redundantMatches.size == 1 -> semantic.laundryContent
                                else -> semantic.scorePositiveContent
                            }
                            Text(
                                text = redundancyText,
                                style = FitFolioEditorialText.tabularSpec.copy(fontWeight = FontWeight.SemiBold),
                                color = redundancyColor,
                            )
                        }
                    }
                }
            }

            if (showCompareControls) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "Compare:",
                        style = FitFolioEditorialText.tabularSpec,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    EditorialOptionButton(
                        label = if (isCompareA) "A (Selected)" else "Set A",
                        selected = isCompareA,
                        onClick = {
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onSelectCompareA()
                        },
                    )
                    EditorialOptionButton(
                        label = if (isCompareB) "B (Selected)" else "Set B",
                        selected = isCompareB,
                        onClick = {
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onSelectCompareB()
                        },
                    )
                }
            }

            val topPreview = report.topComboPreviews.firstOrNull()
            if (topPreview != null) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextButton(
                        onClick = { showTopCombo = !showTopCombo },
                        shape = CircleShape,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                    ) {
                        Text(
                            text = if (showTopCombo) "Hide Best Outfit Preview" else "Preview Best Outfit (${topPreview.score.roundToInt()} Match)",
                            style = MaterialTheme.typography.labelLarge,
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Icon(
                            painter = painterResource(
                                if (showTopCombo) {
                                    CoreUiR.drawable.ic_fitfolio_chevron_up
                                } else {
                                    CoreUiR.drawable.ic_fitfolio_chevron_down
                                },
                            ),
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }
                AnimatedVisibility(visible = showTopCombo) {
                    ScannerComboPreviewCard(
                        outfit = topPreview,
                        candidateId = report.candidate.id,
                        candidatePreviewBytes = null,
                        candidateWishlistItem = item,
                        wishlistDir = wishlistDir,
                        laundryGarmentIds = report.laundryGarmentIds,
                        onOpenGarmentDetail = onOpenGarmentDetail,
                        inline = true,
                    )
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedButton(
                    onClick = onDelete,
                    enabled = !anyPromoting,
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.7f)),
                    modifier = Modifier
                        .defaultMinSize(minHeight = 44.dp)
                        .testTag("wishlist_remove_${item.id}")
                        .pressableScale(enabled = !anyPromoting),
                ) {
                    Icon(
                        painter = painterResource(CoreUiR.drawable.ic_fitfolio_delete),
                        contentDescription = "Remove from wishlist",
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Remove", maxLines = 1)
                }

                Button(
                    onClick = {
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        onBoughtThis()
                    },
                    enabled = !anyPromoting,
                    shape = RoundedCornerShape(16.dp),
                    elevation = ButtonDefaults.buttonElevation(
                        defaultElevation = 1.5.dp,
                        pressedElevation = 0.dp,
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(minHeight = 44.dp)
                        .testTag("wishlist_bought_this_${item.id}")
                        .pressableScale(enabled = !anyPromoting),
                ) {
                    if (isPromoting) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onPrimary,
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                    } else {
                        Icon(
                            painter = painterResource(CoreUiR.drawable.ic_fitfolio_check),
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                    }
                    Text("Bought This", maxLines = 1)
                }
            }
        }
    }
}

/**
 * Decodes a persisted wishlist cutout WebP strictly inside [wishlistDir] via [CutoutPathValidator].
 */
@Composable
internal fun WishlistCutoutPreview(
    item: StoreWishlistItem,
    wishlistDir: File,
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 16.dp,
    sharedKey: String? = null,
    castShadow: Boolean = false,
) {
    val safeFile = remember(wishlistDir, item.cutoutPath) {
        if (item.cutoutPath.isBlank()) {
            null
        } else {
            runCatching {
                CutoutPathValidator.resolveWishlistFile(wishlistDir, item.cutoutPath)
            }.getOrNull()?.takeIf { it.exists() && it.isFile }
        }
    }
    val imageBitmap = remember(safeFile?.absolutePath, safeFile?.lastModified()) {
        if (safeFile == null) {
            null
        } else {
            runCatching {
                val bytes = safeFile.readBytes()
                if (bytes.isEmpty()) {
                    null
                } else {
                    BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
                }
            }.getOrNull()
        }
    }
    CutoutPreviewFrame(
        imageBitmap = imageBitmap,
        contentDescription = item.toCandidateGarment().name,
        slotFallback = item.slot,
        modifier = modifier,
        cornerRadius = cornerRadius,
        sharedKey = sharedKey,
        castShadow = castShadow,
    )
}
