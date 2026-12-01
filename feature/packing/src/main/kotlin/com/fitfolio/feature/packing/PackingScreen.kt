package com.fitfolio.feature.packing

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.fitfolio.core.model.Garment
import com.fitfolio.core.model.GarmentSlot
import com.fitfolio.core.model.OccasionLane
import com.fitfolio.core.model.OutfitCandidate
import com.fitfolio.core.model.TripPack
import com.fitfolio.core.model.TripPackPlan
import com.fitfolio.core.scoring.SetCoverPackingSolver
import com.fitfolio.core.ui.R as CoreUiR
import com.fitfolio.core.ui.components.AtelierNoticeBanner
import com.fitfolio.core.ui.components.AtelierStudioCard
import com.fitfolio.core.ui.components.AtelierTopHeader
import com.fitfolio.core.ui.components.ColorDot
import com.fitfolio.core.ui.components.CutoutImage
import com.fitfolio.core.ui.components.displayName
import com.fitfolio.core.ui.theme.FitFolioEditorialText
import com.fitfolio.core.ui.theme.FitFolioThemeTokens
import com.fitfolio.core.ui.theme.pressableScale
import kotlin.math.roundToInt

@Composable
fun PackingRoute(
    onBack: () -> Unit,
    onOpenGarmentDetail: (String) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: PackingViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    PackingScreen(
        uiState = uiState,
        onBackClick = onBack,
        onTitleChange = viewModel::updateTitle,
        onDaysChange = viewModel::updateDays,
        onTargetTempChange = viewModel::updateTargetTempC,
        onPrecipProbChange = viewModel::updatePrecipProb,
        onLaneCountChange = viewModel::updateLaneCount,
        onWildcardPromptChange = viewModel::updateWildcardPrompt,
        onParseWildcard = viewModel::parseWildcardOccasion,
        onSolvePlan = viewModel::generatePlan,
        onToggleGarmentChecked = viewModel::toggleGarmentChecked,
        onSavePlan = viewModel::saveCurrentPlan,
        onLoadPack = viewModel::loadSavedPack,
        onDeletePack = viewModel::deleteSavedPack,
        onOpenGarmentDetail = onOpenGarmentDetail,
        onDismissBanner = viewModel::dismissBanner,
        modifier = modifier,
    )
}

@Composable
fun PackingScreen(
    uiState: PackingUiState,
    onBackClick: () -> Unit,
    onTitleChange: (String) -> Unit,
    onDaysChange: (Int) -> Unit,
    onTargetTempChange: (Double) -> Unit,
    onPrecipProbChange: (Double) -> Unit,
    onLaneCountChange: (OccasionLane, Int) -> Unit,
    onWildcardPromptChange: (String) -> Unit,
    onParseWildcard: () -> Unit,
    onSolvePlan: () -> Unit,
    onToggleGarmentChecked: (String) -> Unit,
    onSavePlan: () -> Unit,
    onLoadPack: (TripPack) -> Unit,
    onDeletePack: (String) -> Unit,
    onOpenGarmentDetail: (String) -> Unit,
    onDismissBanner: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            AtelierTopHeader(
                eyebrow = "CAPSULE TRAVEL PLANNER",
                title = "Trip Packing",
                subtitle = "Set-Cover minimal bag optimizer",
                onBackClick = onBackClick,
            )
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            AtelierNoticeBanner(
                text = uiState.statusMessage,
                isError = false,
                onDismiss = onDismissBanner,
            )
            AtelierNoticeBanner(
                text = uiState.errorMessage,
                isError = true,
                onDismiss = onDismissBanner,
            )

            if (uiState.edgeAiAvailable) {
                EdgeAiWildcardCard(
                    prompt = uiState.wildcardPrompt,
                    isParsing = uiState.isParsingWildcard,
                    onPromptChange = onWildcardPromptChange,
                    onParse = onParseWildcard,
                )
            }

            TripInputsCard(
                uiState = uiState,
                onTitleChange = onTitleChange,
                onDaysChange = onDaysChange,
                onTargetTempChange = onTargetTempChange,
                onPrecipProbChange = onPrecipProbChange,
                onLaneCountChange = onLaneCountChange,
                onSolvePlan = onSolvePlan,
            )

            uiState.plan?.let { plan ->
                PackingPlanSection(
                    plan = plan,
                    checkedGarmentIds = uiState.checkedGarmentIds,
                    isSaving = uiState.isSaving,
                    onToggleChecked = onToggleGarmentChecked,
                    onSavePlan = onSavePlan,
                    onOpenGarmentDetail = onOpenGarmentDetail,
                )
            }

            if (uiState.savedPacks.isNotEmpty()) {
                SavedPacksSection(
                    savedPacks = uiState.savedPacks,
                    loadedPackId = uiState.loadedPackId,
                    onLoadPack = onLoadPack,
                    onDeletePack = onDeletePack,
                )
            }

            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}

@Composable
private fun EdgeAiWildcardCard(
    prompt: String,
    isParsing: Boolean,
    onPromptChange: (String) -> Unit,
    onParse: () -> Unit,
) {
    val semantic = FitFolioThemeTokens.semantic
    AtelierStudioCard(containerColor = semantic.studioCard) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    painter = painterResource(CoreUiR.drawable.ic_fitfolio_sparkles),
                    contentDescription = null,
                    tint = semantic.bronzeAccent,
                    modifier = Modifier.size(18.dp),
                )
                Text(
                    text = "Edge-AI Trip Parser",
                    style = MaterialTheme.typography.titleSmall,
                )
            }
            OutlinedTextField(
                value = prompt,
                onValueChange = onPromptChange,
                label = { Text("Describe your trip") },
                placeholder = { Text("e.g., 4 days in chilly Tokyo, 2 college, 1 date, 1 gym") },
                maxLines = 2,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth(),
            )
            FilledTonalButton(
                onClick = onParse,
                enabled = !isParsing && prompt.isNotBlank(),
                shape = CircleShape,
                modifier = Modifier.fillMaxWidth(),
            ) {
                if (isParsing) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Parsing on-device...")
                } else {
                    Text("Auto-Fill Trip & Solve")
                }
            }
        }
    }
}

@Composable
private fun TripInputsCard(
    uiState: PackingUiState,
    onTitleChange: (String) -> Unit,
    onDaysChange: (Int) -> Unit,
    onTargetTempChange: (Double) -> Unit,
    onPrecipProbChange: (Double) -> Unit,
    onLaneCountChange: (OccasionLane, Int) -> Unit,
    onSolvePlan: () -> Unit,
) {
    val semantic = FitFolioThemeTokens.semantic
    AtelierStudioCard(containerColor = semantic.studioCard) {
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Text(
                text = "ITINERARY PARAMETERS",
                style = FitFolioEditorialText.eyebrow,
                color = semantic.bronzeAccent,
            )
            OutlinedTextField(
                value = uiState.title,
                onValueChange = onTitleChange,
                label = { Text("Trip title") },
                singleLine = true,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth(),
            )

            StepperRow(
                title = "Trip duration",
                subtitle = "${uiState.days} day${if (uiState.days == 1) "" else "s"}",
                value = uiState.days,
                valueLabel = "${uiState.days}d",
                min = MIN_DAYS,
                max = MAX_DAYS,
                onDecrement = { onDaysChange(uiState.days - 1) },
                onIncrement = { onDaysChange(uiState.days + 1) },
            )

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Target temperature", style = MaterialTheme.typography.labelLarge)
                    Text(
                        text = "${uiState.targetTempC.roundToInt()}°C",
                        style = MaterialTheme.typography.headlineMedium,
                    )
                }
                Slider(
                    value = uiState.targetTempC.toFloat().coerceIn(-10f, 45f),
                    onValueChange = { onTargetTempChange(it.toDouble()) },
                    valueRange = -10f..45f,
                )
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    AssistChip(onClick = { onTargetTempChange(12.0) }, label = { Text("Cool 12°C") })
                    AssistChip(onClick = { onTargetTempChange(21.0) }, label = { Text("Mild 21°C") })
                    AssistChip(onClick = { onTargetTempChange(29.0) }, label = { Text("Warm 29°C") })
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Expect Rain (>50%)", style = MaterialTheme.typography.labelLarge)
                    Text(
                        text = "Excludes suede/canvas footwear (${uiState.precipProb.roundToInt()}%)",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = uiState.precipProb > 50.0,
                    onCheckedChange = { rainy ->
                        onPrecipProbChange(if (rainy) 75.0 else 10.0)
                    },
                )
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "Outfits needed per lane",
                    style = MaterialTheme.typography.titleSmall,
                )
                PACKING_LANE_ORDER.forEach { lane ->
                    val count = uiState.laneCounts[lane] ?: 0
                    StepperRow(
                        title = lane.displayName,
                        subtitle = null,
                        value = count,
                        valueLabel = "$count",
                        min = 0,
                        max = MAX_DAYS,
                        onDecrement = { onLaneCountChange(lane, count - 1) },
                        onIncrement = { onLaneCountChange(lane, count + 1) },
                    )
                }
            }

            Button(
                onClick = onSolvePlan,
                enabled = !uiState.isSolving,
                shape = CircleShape,
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 48.dp)
                    .pressableScale(enabled = !uiState.isSolving),
            ) {
                if (uiState.isSolving) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimary,
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Solving Minimal Pack...")
                } else {
                    Icon(
                        painter = painterResource(CoreUiR.drawable.ic_fitfolio_luggage),
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Solve Packing List")
                }
            }
        }
    }
}

@Composable
private fun StepperRow(
    title: String,
    subtitle: String?,
    value: Int,
    valueLabel: String,
    min: Int,
    max: Int,
    onDecrement: () -> Unit,
    onIncrement: () -> Unit,
) {
    val semantic = FitFolioThemeTokens.semantic
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(text = title, style = MaterialTheme.typography.bodyMedium)
            if (subtitle != null) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Surface(
                onClick = onDecrement,
                enabled = value > min,
                shape = CircleShape,
                color = semantic.cutoutStage,
                border = BorderStroke(1.dp, semantic.cutoutBorder),
                modifier = Modifier
                    .size(34.dp)
                    .pressableScale(enabled = value > min, pressedScale = 0.9f),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center,
                ) {
                    Text(
                        text = "-",
                        style = MaterialTheme.typography.titleSmall,
                        color = if (value > min) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f),
                    )
                }
            }
            Text(
                text = valueLabel,
                style = MaterialTheme.typography.labelLarge,
                textAlign = TextAlign.Center,
                modifier = Modifier.widthIn(min = 32.dp),
            )
            Surface(
                onClick = onIncrement,
                enabled = value < max,
                shape = CircleShape,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier
                    .size(34.dp)
                    .pressableScale(enabled = value < max, pressedScale = 0.9f),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Add,
                        contentDescription = "Increase $title",
                        tint = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun PackingPlanSection(
    plan: TripPackPlan,
    checkedGarmentIds: Set<String>,
    isSaving: Boolean,
    onToggleChecked: (String) -> Unit,
    onSavePlan: () -> Unit,
    onOpenGarmentDetail: (String) -> Unit,
) {
    val semantic = FitFolioThemeTokens.semantic

    AtelierStudioCard(containerColor = semantic.studioCard) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Minimal Checklist (${plan.garments.size} items)",
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Text(
                        text = "${plan.totalUniqueOutfits} unique outfits • ~${plan.estimatedBagSlots} bag slots",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                FilledTonalButton(
                    onClick = onSavePlan,
                    enabled = !isSaving && plan.garments.isNotEmpty(),
                    shape = CircleShape,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Check,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Save Pack")
                }
            }

            if (!plan.isFullyCovered && plan.uncoveredDemands.isNotEmpty()) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = semantic.laundryContainer,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    val shortfallSummary = plan.uncoveredDemands.entries.joinToString { (lane, missing) ->
                        "${lane.displayName}: -$missing"
                    }
                    Text(
                        text = "Closet shortfall ($shortfallSummary). Add items or relax rain/lane rules.",
                        style = MaterialTheme.typography.bodySmall,
                        color = semantic.laundryContent,
                        modifier = Modifier.padding(12.dp),
                    )
                }
            }

            GarmentSlot.entries.forEach { slot ->
                val slotGarments = plan.packedBySlot[slot].orEmpty()
                if (slotGarments.isNotEmpty()) {
                    Text(
                        text = "${slot.displayName().uppercase()} (${slotGarments.size})",
                        style = FitFolioEditorialText.eyebrow,
                        color = semantic.bronzeAccent,
                    )
                    slotGarments.forEach { garment ->
                        PackingGarmentRow(
                            garment = garment,
                            checked = garment.id in checkedGarmentIds,
                            onToggleChecked = { onToggleChecked(garment.id) },
                            onClick = { onOpenGarmentDetail(garment.id) },
                        )
                    }
                }
            }

            if (plan.coveredOutfitsByLane.values.any { it.isNotEmpty() }) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Text(
                    text = "Outfit Coverage by Lane",
                    style = MaterialTheme.typography.titleSmall,
                )
                PACKING_LANE_ORDER.forEach { lane ->
                    val laneOutfits = plan.coveredOutfitsByLane[lane].orEmpty()
                    if (laneOutfits.isNotEmpty()) {
                        LaneCoverageCard(lane = lane, outfits = laneOutfits)
                    }
                }
            }
        }
    }
}

@Composable
private fun PackingGarmentRow(
    garment: Garment,
    checked: Boolean,
    onToggleChecked: () -> Unit,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.background,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.pressableScale(pressedScale = 0.985f),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Checkbox(
                checked = checked,
                onCheckedChange = { onToggleChecked() },
            )
            CutoutImage(
                imageCutoutPath = garment.imageCutoutPath,
                contentDescription = garment.name,
                slotFallback = garment.slot,
                cornerRadius = 10.dp,
                modifier = Modifier.size(44.dp),
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = garment.name,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    ColorDot(colorBucket = garment.primaryColor, size = 10.dp)
                    Text(
                        text = "${garment.subCategory} • ${SetCoverPackingSolver.bagSlotCost(garment)} slot",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
private fun LaneCoverageCard(
    lane: OccasionLane,
    outfits: List<OutfitCandidate>,
) {
    val semantic = FitFolioThemeTokens.semantic
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.background,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = lane.displayName,
                    style = MaterialTheme.typography.labelLarge,
                )
                Surface(
                    shape = CircleShape,
                    color = semantic.scorePositiveContainer,
                ) {
                    Text(
                        text = "${outfits.size} look${if (outfits.size == 1) "" else "s"}",
                        style = MaterialTheme.typography.labelSmall,
                        color = semantic.scorePositiveContent,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                    )
                }
            }
            outfits.take(6).forEachIndexed { idx, outfit ->
                Text(
                    text = "Day ${idx + 1}: ${outfit.label()} (${outfit.score.roundToInt()})",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun SavedPacksSection(
    savedPacks: List<TripPack>,
    loadedPackId: String?,
    onLoadPack: (TripPack) -> Unit,
    onDeletePack: (String) -> Unit,
) {
    val semantic = FitFolioThemeTokens.semantic
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            text = "Saved Trip Packs",
            style = MaterialTheme.typography.headlineMedium,
        )
        savedPacks.forEach { pack ->
            AtelierStudioCard(
                containerColor = if (pack.id == loadedPackId) {
                    semantic.bronzeSoft
                } else {
                    semantic.studioCard
                },
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = pack.title,
                            style = MaterialTheme.typography.titleSmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = "${pack.days}d • ${pack.targetTempC.roundToInt()}°C • ${pack.garmentIds.size} items",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    TextButton(onClick = { onLoadPack(pack) }) {
                        Text("Load")
                    }
                    IconButton(onClick = { onDeletePack(pack.id) }) {
                        Icon(
                            imageVector = Icons.Rounded.Delete,
                            contentDescription = "Delete ${pack.title}",
                        )
                    }
                }
            }
        }
    }
}
