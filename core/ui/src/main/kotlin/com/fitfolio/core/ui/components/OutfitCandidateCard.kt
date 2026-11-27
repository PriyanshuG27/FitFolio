package com.fitfolio.core.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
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
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.fitfolio.core.model.Garment
import com.fitfolio.core.model.GarmentSlot
import com.fitfolio.core.model.OutfitCandidate
import com.fitfolio.core.ui.R
import com.fitfolio.core.ui.theme.FitFolioThemeTokens
import kotlin.math.roundToInt

/**
 * Reusable Material 3 Expressive outfit card showing cutout stack, score badge,
 * Untried Match indicator, component breakdown, and 3-button feedback bar.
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
) {
    val semantic = FitFolioThemeTokens.semantic
    var showSlotPicker by remember { mutableStateOf(false) }

    ElevatedCard(
        modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.elevatedCardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        ),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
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
                        shape = CircleShape,
                        color = semantic.scorePositiveContainer,
                    ) {
                        Text(
                            text = "${outfit.score.roundToInt()} Match",
                            style = MaterialTheme.typography.labelLarge,
                            color = semantic.scorePositiveContent,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
                        )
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

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                val pieces = remember(outfit) {
                    buildList {
                        add(outfit.top)
                        outfit.layer?.let { add(it) }
                        add(outfit.bottom)
                        add(outfit.footwear)
                    }
                }
                pieces.forEach { garment ->
                    OutfitGarmentTile(
                        garment = garment,
                        onClick = onGarmentClick?.let { click -> { click(garment) } },
                        modifier = Modifier.weight(1f),
                    )
                }
            }

            outfit.weakestPieceDiagnosis?.let { diagnosis ->
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = semantic.laundryContainer,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = diagnosis.message,
                        style = MaterialTheme.typography.bodySmall,
                        color = semantic.laundryContent,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    )
                }
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                ScoreMetricPill("Color ${outfit.colorScore.roundToInt()}")
                ScoreMetricPill("Fit ${outfit.silhouetteScore.roundToInt()}")
                ScoreMetricPill("Shoes ${outfit.footwearScore.roundToInt()}")
                ScoreMetricPill("Face ${outfit.faceScore.roundToInt()}")
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Button(
                    onClick = onWoreThis,
                    enabled = !isFeedbackBusy,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                    modifier = Modifier.weight(1.1f),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Check,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Wore This", maxLines = 1)
                }

                FilledTonalButton(
                    onClick = { showSlotPicker = true },
                    enabled = !isFeedbackBusy,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_fitfolio_swap),
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Swap 1", maxLines = 1)
                }

                OutlinedButton(
                    onClick = onNeverPair,
                    enabled = !isFeedbackBusy,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_fitfolio_block),
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Never Pair", maxLines = 1)
                }
            }
        }
    }

    if (showSlotPicker) {
        AlertDialog(
            onDismissRequest = { showSlotPicker = false },
            title = { Text("Swap One Piece") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Pick which slot to replace from your closet:",
                        style = MaterialTheme.typography.bodyMedium,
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
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text("${slot.displayName()}: $label", maxLines = 1, overflow = TextOverflow.Ellipsis)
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
private fun OutfitGarmentTile(
    garment: Garment,
    onClick: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val content: @Composable () -> Unit = {
        Column(
            verticalArrangement = Arrangement.spacedBy(4.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            CutoutImage(
                imageCutoutPath = garment.imageCutoutPath,
                contentDescription = garment.name,
                slotFallback = garment.slot,
                cornerRadius = 12.dp,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(84.dp),
            )
            Text(
                text = garment.slot.displayName(),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
            )
            Text(
                text = garment.name,
                style = MaterialTheme.typography.bodySmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }

    if (onClick != null) {
        Surface(
            onClick = onClick,
            modifier = modifier,
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            shape = MaterialTheme.shapes.small,
        ) {
            content()
        }
    } else {
        Column(modifier = modifier) {
            content()
        }
    }
}

@Composable
private fun ScoreMetricPill(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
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
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = "Swap ${slot.displayName()}",
                style = MaterialTheme.typography.titleLarge,
            )
            if (candidates.isEmpty()) {
                Text(
                    text = "No other ${slot.displayName().lowercase()}s pass weather, lane, and formality rules right now.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(8.dp),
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
                        Surface(
                            onClick = { onSelectCandidate(candidate) },
                            shape = MaterialTheme.shapes.medium,
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                if (swappedItem != null) {
                                    CutoutImage(
                                        imageCutoutPath = swappedItem.imageCutoutPath,
                                        contentDescription = swappedItem.name,
                                        slotFallback = slot,
                                        modifier = Modifier.size(56.dp),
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
        title = { Text("Never Pair Together") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "Select the 2 items that clashed so FitFolio never pairs them again:",
                    style = MaterialTheme.typography.bodyMedium,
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
