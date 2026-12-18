package com.fitfolio.feature.packing

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberSliderState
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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.fitfolio.core.model.CapsuleAuditReport
import com.fitfolio.core.model.Garment
import com.fitfolio.core.model.GarmentSlot
import com.fitfolio.core.model.OccasionLane
import com.fitfolio.core.model.OutfitCandidate
import com.fitfolio.core.model.TripPack
import com.fitfolio.core.model.TripPackPlan
import com.fitfolio.core.scoring.SetCoverPackingSolver
import com.fitfolio.core.ui.R as CoreUiR
import com.fitfolio.core.ui.components.AtelierNoticeBanner
import com.fitfolio.core.ui.components.AtelierTopHeader
import com.fitfolio.core.ui.components.ColorDot
import com.fitfolio.core.ui.components.CutoutImage
import com.fitfolio.core.ui.components.EditorialSection
import com.fitfolio.core.ui.components.displayName
import com.fitfolio.core.ui.theme.AtelierHaptics
import com.fitfolio.core.ui.theme.AtelierLoadingIndicator
import com.fitfolio.core.ui.theme.EditorialRollingCounter
import com.fitfolio.core.ui.theme.FitFolioEditorialText
import com.fitfolio.core.ui.theme.FitFolioMotion
import com.fitfolio.core.ui.theme.FitFolioThemeTokens
import com.fitfolio.core.ui.theme.InstrumentSerifFontFamily
import com.fitfolio.core.ui.theme.atelierGarmentSharedKey
import com.fitfolio.core.ui.theme.pressableScale
import com.fitfolio.core.ui.theme.rememberPrefersReducedMotion
import java.util.Locale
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
        onAddBackup = viewModel::addBackupGarment,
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
    onAddBackup: (String) -> Unit = {},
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
                .navigationBarsPadding(),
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

            NaturalItinerarySection(
                prompt = uiState.wildcardPrompt,
                isParsing = uiState.isParsingWildcard,
                onPromptChange = onWildcardPromptChange,
                onParse = onParseWildcard,
            )

            TripInputsSection(
                uiState = uiState,
                onTitleChange = onTitleChange,
                onDaysChange = onDaysChange,
                onTargetTempChange = onTargetTempChange,
                onPrecipProbChange = onPrecipProbChange,
                onLaneCountChange = onLaneCountChange,
                onSolvePlan = onSolvePlan,
            )

            uiState.plan?.let { plan ->
                uiState.capsuleAudit?.let { audit ->
                    CapsuleAuditSection(
                        audit = audit,
                        onAddBackup = onAddBackup,
                        onOpenGarmentDetail = onOpenGarmentDetail,
                    )
                }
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

            Spacer(modifier = Modifier.height(124.dp))
        }
    }
}

@Composable
private fun NaturalItinerarySection(
    prompt: String,
    isParsing: Boolean,
    onPromptChange: (String) -> Unit,
    onParse: () -> Unit,
) {
    val semantic = FitFolioThemeTokens.semantic
    val haptics = LocalHapticFeedback.current
    EditorialSection(
        modifier = Modifier
            .padding(horizontal = 16.dp, vertical = 6.dp)
            .testTag("packing_natural_itinerary_section"),
        containerColor = semantic.studioCard,
        showTopDivider = false,
        showBottomDivider = true,
        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 18.dp),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "NATURAL ITINERARY",
                    style = FitFolioEditorialText.eyebrow,
                    color = semantic.bronzeAccent,
                )
                Text(
                    text = "Offline parser",
                    style = FitFolioEditorialText.tabularSpec,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Text(
                text = "Trip Itinerary",
                style = MaterialTheme.typography.titleLarge.copy(
                    fontFamily = InstrumentSerifFontFamily,
                    fontWeight = FontWeight.Normal,
                    fontSize = 22.sp,
                ),
            )
            OutlinedTextField(
                value = prompt,
                onValueChange = onPromptChange,
                label = { Text("Describe your trip") },
                placeholder = { Text("5 days Tokyo + Kyoto, rain 60%, 2 client dinners") },
                maxLines = 2,
                shape = RoundedCornerShape(4.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("packing_itinerary_input"),
            )
            FilledTonalButton(
                onClick = {
                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onParse()
                },
                enabled = !isParsing && prompt.isNotBlank(),
                shape = RoundedCornerShape(4.dp),
                elevation = ButtonDefaults.buttonElevation(
                    defaultElevation = 0.dp,
                    pressedElevation = 0.dp,
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 46.dp)
                    .testTag("packing_itinerary_apply_button"),
            ) {
                if (isParsing) {
                    AtelierLoadingIndicator(
                        modifier = Modifier.size(20.dp),
                        color = LocalContentColor.current,
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Parsing offline...")
                } else {
                    Text("Auto-Fill Trip & Solve")
                }
            }
        }
    }
}

@Composable
private fun CapsuleAuditSection(
    audit: CapsuleAuditReport,
    onAddBackup: (String) -> Unit,
    onOpenGarmentDetail: (String) -> Unit,
) {
    val semantic = FitFolioThemeTokens.semantic
    val hasRisk = audit.hasSinglePointRainFailure ||
        audit.hasSinglePointFootwearReliance ||
        audit.singlePointDependency != null ||
        audit.warnings.isNotEmpty()
    val bannerColor = if (audit.hasSinglePointRainFailure) {
        MaterialTheme.colorScheme.errorContainer
    } else if (hasRisk) {
        semantic.laundryContainer
    } else {
        semantic.studioCard
    }
    val headlineColor = if (audit.hasSinglePointRainFailure) {
        MaterialTheme.colorScheme.onErrorContainer
    } else if (hasRisk) {
        semantic.laundryContent
    } else {
        semantic.scorePositiveContent
    }
    val headlineText = when {
        audit.hasSinglePointRainFailure -> "Single-Point Rain Failure"
        audit.hasSinglePointFootwearReliance -> "Single Footwear Reliance"
        audit.singlePointDependency != null -> "Single-Point Dependency"
        audit.warnings.isNotEmpty() -> "Capsule Audit Warnings"
        else -> "Rain & Dependency Check Passed"
    }

    EditorialSection(
        modifier = Modifier
            .padding(horizontal = 16.dp, vertical = 6.dp)
            .testTag("packing_capsule_audit_section"),
        containerColor = bannerColor,
        showTopDivider = false,
        showBottomDivider = true,
        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 16.dp),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "CAPSULE AUDIT",
                    style = FitFolioEditorialText.eyebrow,
                    color = headlineColor,
                )
                Text(
                    text = "${audit.packedFootwearCount} footwear · ${audit.maxPrecipProbPct.roundToInt()}% rain · ${audit.tripDays}d",
                    style = FitFolioEditorialText.tabularSpec.copy(fontFeatureSettings = "tnum"),
                    color = headlineColor,
                )
            }
            Text(
                text = headlineText,
                style = MaterialTheme.typography.titleLarge.copy(
                    fontFamily = InstrumentSerifFontFamily,
                    fontWeight = FontWeight.Normal,
                    fontSize = 22.sp,
                ),
                color = headlineColor,
                modifier = Modifier.testTag("packing_audit_headline"),
            )

            val displayWarnings = buildList {
                addAll(audit.warnings)
                audit.singlePointDependency?.let { dep ->
                    if (none { it.contains(dep.bottleneckGarment.name) }) {
                        add(dep.message)
                    }
                }
            }
            displayWarnings.forEachIndexed { idx, warning ->
                Column(modifier = Modifier.fillMaxWidth()) {
                    HorizontalDivider(
                        thickness = 1.dp,
                        color = MaterialTheme.colorScheme.outlineVariant,
                    )
                    Text(
                        text = warning,
                        style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier
                            .padding(vertical = 8.dp)
                            .testTag("packing_audit_warning_$idx"),
                    )
                }
            }

            if (audit.suggestedBackupGarments.isNotEmpty()) {
                HorizontalDivider(
                    thickness = 1.dp,
                    color = MaterialTheme.colorScheme.outlineVariant,
                )
                Text(
                    text = "SUGGESTED RAIN-SAFE BACKUPS",
                    style = FitFolioEditorialText.eyebrow,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                audit.suggestedBackupGarments.forEachIndexed { idx, backup ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        CutoutImage(
                            imageCutoutPath = backup.imageCutoutPath,
                            contentDescription = backup.name,
                            slotFallback = backup.slot,
                            cornerRadius = 4.dp,
                            castShadow = false,
                            sharedKey = atelierGarmentSharedKey(backup.id, "garment_hero"),
                            modifier = Modifier.size(40.dp),
                        )
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .clickable { onOpenGarmentDetail(backup.id) }
                                .padding(end = 4.dp),
                        ) {
                            Text(
                                text = backup.name,
                                style = MaterialTheme.typography.titleSmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = "${backup.slot.displayName()} · ${if (backup.rainSensitive) "Rain sensitive" else "Rain-safe"}",
                                style = FitFolioEditorialText.tabularSpec.copy(fontFeatureSettings = "tnum"),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        FilledTonalButton(
                            onClick = { onAddBackup(backup.id) },
                            shape = RoundedCornerShape(4.dp),
                            elevation = ButtonDefaults.buttonElevation(
                                defaultElevation = 0.dp,
                                pressedElevation = 0.dp,
                            ),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                            modifier = Modifier.testTag("packing_add_backup_${backup.id}"),
                        ) {
                            Text("Add Backup", style = MaterialTheme.typography.labelMedium)
                        }
                    }
                    if (idx < audit.suggestedBackupGarments.lastIndex) {
                        HorizontalDivider(
                            thickness = 1.dp,
                            color = MaterialTheme.colorScheme.outlineVariant,
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TripInputsSection(
    uiState: PackingUiState,
    onTitleChange: (String) -> Unit,
    onDaysChange: (Int) -> Unit,
    onTargetTempChange: (Double) -> Unit,
    onPrecipProbChange: (Double) -> Unit,
    onLaneCountChange: (OccasionLane, Int) -> Unit,
    onSolvePlan: () -> Unit,
) {
    val semantic = FitFolioThemeTokens.semantic
    val haptics = LocalHapticFeedback.current
    val view = LocalView.current
    EditorialSection(
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
        containerColor = semantic.studioCard,
        showTopDivider = false,
        showBottomDivider = false,
        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 18.dp),
    ) {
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
                shape = RoundedCornerShape(14.dp),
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
                    EditorialRollingCounter(
                        value = uiState.targetTempC.roundToInt(),
                        suffix = "°C",
                        style = MaterialTheme.typography.headlineMedium.copy(fontFeatureSettings = "tnum"),
                    )
                }
                val clampedTargetTemp = uiState.targetTempC.toFloat().coerceIn(-10f, 45f)
                var lastTempDetent by remember { mutableIntStateOf(clampedTargetTemp.roundToInt()) }
                val tempSliderState = rememberSliderState(
                    value = clampedTargetTemp,
                    trackRange = -10f..45f,
                )
                LaunchedEffect(clampedTargetTemp) {
                    if (tempSliderState.value != clampedTargetTemp) {
                        tempSliderState.value = clampedTargetTemp
                    }
                    lastTempDetent = clampedTargetTemp.roundToInt()
                }
                Slider(
                    state = tempSliderState,
                    onValueChange = { next ->
                        val roundedTemp = next.roundToInt()
                        if (roundedTemp != lastTempDetent) {
                            lastTempDetent = roundedTemp
                            AtelierHaptics.segmentTick(view)
                        }
                        tempSliderState.value = next
                        onTargetTempChange(next.toDouble())
                    },
                )
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    val tempInt = uiState.targetTempC.roundToInt()
                    TemperaturePresetButton(
                        label = "Cool 12°C",
                        selected = tempInt == 12,
                        onClick = { onTargetTempChange(12.0) },
                    )
                    TemperaturePresetButton(
                        label = "Mild 21°C",
                        selected = tempInt == 21,
                        onClick = { onTargetTempChange(21.0) },
                    )
                    TemperaturePresetButton(
                        label = "Warm 29°C",
                        selected = tempInt == 29,
                        onClick = { onTargetTempChange(29.0) },
                    )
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
                        style = FitFolioEditorialText.tabularSpec,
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

            Column(
                modifier = Modifier.padding(top = 4.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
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
                onClick = {
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    onSolvePlan()
                },
                enabled = !uiState.isSolving,
                shape = RoundedCornerShape(14.dp),
                elevation = ButtonDefaults.buttonElevation(
                    defaultElevation = 1.dp,
                    pressedElevation = 0.dp,
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 48.dp)
                    .pressableScale(enabled = !uiState.isSolving),
            ) {
                if (uiState.isSolving) {
                    AtelierLoadingIndicator(
                        modifier = Modifier.size(20.dp),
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
private fun TemperaturePresetButton(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val semantic = FitFolioThemeTokens.semantic
    Surface(
        onClick = onClick,
        shape = CircleShape,
        color = if (selected) MaterialTheme.colorScheme.primary else semantic.studioCard,
        border = BorderStroke(
            width = 1.dp,
            color = if (selected) {
                MaterialTheme.colorScheme.primary
            } else {
                MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f)
            },
        ),
        shadowElevation = if (selected) 1.dp else 0.dp,
        modifier = Modifier
            .defaultMinSize(minHeight = 36.dp)
            .pressableScale(pressedScale = 0.95f),
    ) {
        Box(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = label,
                style = FitFolioEditorialText.tabularSpec,
                color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
            )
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
    val haptics = LocalHapticFeedback.current
    val unitSuffix = if (valueLabel.endsWith("d")) "d" else ""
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
                    style = FitFolioEditorialText.tabularSpec,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Surface(
                onClick = {
                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onDecrement()
                },
                enabled = value > min,
                shape = CircleShape,
                color = semantic.cutoutStage,
                border = BorderStroke(1.dp, semantic.cutoutBorder),
                shadowElevation = 0.dp,
                modifier = Modifier
                    .size(36.dp)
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
            Box(
                modifier = Modifier.widthIn(min = 32.dp),
                contentAlignment = Alignment.Center,
            ) {
                EditorialRollingCounter(
                    value = value,
                    suffix = unitSuffix,
                    style = FitFolioEditorialText.tabularSpec,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
            Surface(
                onClick = {
                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onIncrement()
                },
                enabled = value < max,
                shape = CircleShape,
                color = MaterialTheme.colorScheme.primary,
                shadowElevation = 1.dp,
                modifier = Modifier
                    .size(36.dp)
                    .pressableScale(enabled = value < max, pressedScale = 0.9f),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center,
                ) {
                    Icon(
                        painter = painterResource(CoreUiR.drawable.ic_fitfolio_plus),
                        contentDescription = "Increase $title",
                        tint = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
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
    val context = LocalContext.current
    val view = LocalView.current
    val prefersReducedMotion = rememberPrefersReducedMotion()
    val totalItems = plan.garments.size
    val checkedCount = plan.garments.count { it.id in checkedGarmentIds }
    var previousAllPacked by remember(plan) { mutableStateOf(totalItems > 0 && checkedCount == totalItems) }
    LaunchedEffect(checkedCount, totalItems) {
        val nowAllPacked = totalItems > 0 && checkedCount == totalItems
        if (nowAllPacked && !previousAllPacked) {
            AtelierHaptics.playOutfitLoggedSymphony(context, view)
        }
        previousAllPacked = nowAllPacked
    }
    val checkedFraction = if (totalItems > 0) checkedCount.toFloat() / totalItems.toFloat() else 0f
    val animatedCheckedFraction by animateFloatAsState(
        targetValue = checkedFraction,
        animationSpec = if (prefersReducedMotion) {
            snap()
        } else {
            tween(durationMillis = 360, easing = FitFolioMotion.EditorialEase)
        },
        label = "packingChecklistProgress",
    )

    EditorialSection(
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
        containerColor = semantic.studioCard,
        showTopDivider = false,
        showBottomDivider = false,
        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 18.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .animateContentSize(
                    animationSpec = if (prefersReducedMotion) {
                        snap()
                    } else {
                        spring(
                            dampingRatio = FitFolioMotion.WeightedSpring.dampingRatio,
                            stiffness = FitFolioMotion.WeightedSpring.stiffness,
                        )
                    },
                ),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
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
                        text = "${plan.totalUniqueOutfits} unique outfits · ~${plan.estimatedBagSlots} bag slots",
                        style = FitFolioEditorialText.tabularSpec,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                FilledTonalButton(
                    onClick = {
                        AtelierHaptics.confirm(view)
                        onSavePlan()
                    },
                    enabled = !isSaving && plan.garments.isNotEmpty(),
                    shape = RoundedCornerShape(12.dp),
                    elevation = ButtonDefaults.buttonElevation(
                        defaultElevation = 0.dp,
                        pressedElevation = 0.dp,
                    ),
                    modifier = Modifier.pressableScale(enabled = !isSaving && plan.garments.isNotEmpty()),
                ) {
                    Icon(
                        painter = painterResource(CoreUiR.drawable.ic_fitfolio_check),
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Save Pack")
                }
            }

            if (totalItems > 0) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = semantic.cutoutStage,
                    border = BorderStroke(1.dp, semantic.cutoutBorder),
                    shadowElevation = 0.dp,
                    modifier = Modifier.fillMaxWidth(),
                ) {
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
                            EditorialRollingCounter(
                                value = checkedCount,
                                prefix = "Packed ",
                                suffix = " of $totalItems",
                                style = FitFolioEditorialText.tabularSpec,
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.testTag("packing_checked_counter"),
                            )
                            EditorialRollingCounter(
                                value = (checkedFraction * 100f).roundToInt(),
                                suffix = "% ready",
                                style = FitFolioEditorialText.tabularSpec,
                                color = if (checkedCount == totalItems) {
                                    semantic.scorePositiveContent
                                } else {
                                    semantic.bronzeAccent
                                },
                                modifier = Modifier.testTag("packing_progress_percent"),
                            )
                        }

                        val trackColor = MaterialTheme.colorScheme.surfaceContainerHigh
                        val fillColor = if (checkedCount == totalItems) {
                            semantic.scorePositiveContent
                        } else {
                            MaterialTheme.colorScheme.primary
                        }
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(6.dp)
                                .clip(CircleShape)
                                .testTag("packing_progress_bar")
                                .drawBehind {
                                    val radius = CornerRadius(size.height / 2f, size.height / 2f)
                                    drawRoundRect(color = trackColor, cornerRadius = radius)
                                    val fillW = size.width * animatedCheckedFraction.coerceIn(0f, 1f)
                                    if (fillW > 0f) {
                                        drawRoundRect(
                                            color = fillColor,
                                            size = Size(fillW, size.height),
                                            cornerRadius = radius,
                                        )
                                    }
                                },
                        )

                        val looksPerItem = plan.totalUniqueOutfits.toFloat() / totalItems.toFloat()
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(0.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            EditorialRollingCounter(
                                value = plan.garments.size,
                                suffix = " items",
                                style = FitFolioEditorialText.tabularSpec,
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.testTag("packing_capsule_items"),
                            )
                            Text(
                                text = " · ",
                                style = FitFolioEditorialText.tabularSpec,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            EditorialRollingCounter(
                                value = plan.totalUniqueOutfits,
                                suffix = " looks",
                                style = FitFolioEditorialText.tabularSpec,
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.testTag("packing_capsule_outfits"),
                            )
                            Text(
                                text = " · ",
                                style = FitFolioEditorialText.tabularSpec,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            EditorialRollingCounter(
                                value = plan.estimatedBagSlots,
                                prefix = "~",
                                suffix = " slots",
                                style = FitFolioEditorialText.tabularSpec,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.testTag("packing_capsule_slots"),
                            )
                            Text(
                                text = " · ",
                                style = FitFolioEditorialText.tabularSpec,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(
                                text = String.format(Locale.US, "%.1fx efficiency", looksPerItem),
                                style = FitFolioEditorialText.tabularSpec,
                                color = semantic.bronzeAccent,
                            )
                        }
                    }
                }
            }

            if (!plan.isFullyCovered && plan.uncoveredDemands.isNotEmpty()) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = semantic.laundryContainer,
                    shadowElevation = 0.dp,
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
                Spacer(modifier = Modifier.height(4.dp))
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
    val semantic = FitFolioThemeTokens.semantic
    val view = LocalView.current
    val prefersReducedMotion = rememberPrefersReducedMotion()

    val toggleCompression = remember(garment.id) { Animatable(1f) }
    var previousChecked by remember(garment.id) { mutableStateOf(checked) }
    LaunchedEffect(checked, prefersReducedMotion) {
        val toggled = previousChecked != checked
        previousChecked = checked
        if (prefersReducedMotion || !toggled) {
            toggleCompression.snapTo(1f)
        } else {
            toggleCompression.animateTo(0.965f, FitFolioMotion.TactileSpring)
            toggleCompression.animateTo(1f, FitFolioMotion.MagneticSpring)
        }
    }

    val rowContainerColor by animateColorAsState(
        targetValue = if (checked) {
            semantic.bronzeSoft.copy(alpha = 0.42f)
        } else {
            MaterialTheme.colorScheme.background
        },
        animationSpec = if (prefersReducedMotion) {
            snap()
        } else {
            tween(durationMillis = 200, easing = FitFolioMotion.EditorialEase)
        },
        label = "packingRowBg_${garment.id}",
    )
    val rowBorderColor by animateColorAsState(
        targetValue = if (checked) {
            semantic.bronzeAccent.copy(alpha = 0.45f)
        } else {
            MaterialTheme.colorScheme.outlineVariant
        },
        animationSpec = if (prefersReducedMotion) {
            snap()
        } else {
            tween(durationMillis = 200, easing = FitFolioMotion.EditorialEase)
        },
        label = "packingRowBorder_${garment.id}",
    )
    val contentAlpha by animateFloatAsState(
        targetValue = if (checked) 0.82f else 1f,
        animationSpec = if (prefersReducedMotion) {
            snap()
        } else {
            tween(durationMillis = 180, easing = FitFolioMotion.EditorialEase)
        },
        label = "packingRowAlpha_${garment.id}",
    )

    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(14.dp),
        color = rowContainerColor,
        border = BorderStroke(1.dp, rowBorderColor),
        shadowElevation = 0.dp,
        modifier = Modifier
            .testTag("packing_row_${garment.id}")
            .pressableScale(pressedScale = 0.975f)
            .graphicsLayer {
                val s = toggleCompression.value
                scaleX = s
                scaleY = s
            },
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
                onCheckedChange = {
                    AtelierHaptics.toggle(view, checked = !checked)
                    onToggleChecked()
                },
                modifier = Modifier.testTag("packing_checkbox_${garment.id}"),
            )
            Box(
                modifier = Modifier
                    .size(46.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(semantic.cutoutStage),
            ) {
                CutoutImage(
                    imageCutoutPath = garment.imageCutoutPath,
                    contentDescription = garment.name,
                    slotFallback = garment.slot,
                    cornerRadius = 12.dp,
                    showFrame = false,
                    castShadow = true,
                    autoTrim = true,
                    sharedKey = atelierGarmentSharedKey(garment.id, "garment_hero"),
                    modifier = Modifier.fillMaxSize(),
                )
            }
            Column(
                modifier = Modifier
                    .weight(1f)
                    .graphicsLayer { alpha = contentAlpha },
            ) {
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
                        text = "${garment.subCategory} · ${SetCoverPackingSolver.bagSlotCost(garment)} slot",
                        style = FitFolioEditorialText.tabularSpec,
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
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)),
        shadowElevation = 0.dp,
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
                Text(
                    text = "${outfits.size} look${if (outfits.size == 1) "" else "s"}",
                    style = FitFolioEditorialText.tabularSpec,
                    color = semantic.scorePositiveContent,
                )
            }
            outfits.take(6).forEachIndexed { idx, outfit ->
                Text(
                    text = "Day ${idx + 1}: ${outfit.label()} (${outfit.score.roundToInt()})",
                    style = FitFolioEditorialText.tabularSpec,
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
    val prefersReducedMotion = rememberPrefersReducedMotion()
    EditorialSection(
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
        containerColor = semantic.studioCard,
        showTopDivider = false,
        showBottomDivider = false,
        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 18.dp),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
                text = "Saved Trip Packs",
                style = MaterialTheme.typography.headlineMedium,
            )
            savedPacks.forEach { pack ->
                val isLoaded = pack.id == loadedPackId
                val packRowBg by animateColorAsState(
                    targetValue = if (isLoaded) {
                        semantic.bronzeSoft.copy(alpha = 0.55f)
                    } else {
                        MaterialTheme.colorScheme.background
                    },
                    animationSpec = if (prefersReducedMotion) {
                        snap()
                    } else {
                        tween(durationMillis = 220, easing = FitFolioMotion.EditorialEase)
                    },
                    label = "savedPackBg_${pack.id}",
                )
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = packRowBg,
                    border = BorderStroke(
                        1.dp,
                        if (isLoaded) {
                            semantic.bronzeAccent.copy(alpha = 0.45f)
                        } else {
                            MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)
                        },
                    ),
                    shadowElevation = 0.dp,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 8.dp),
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
                                text = "${pack.days}d · ${pack.targetTempC.roundToInt()}°C · ${pack.garmentIds.size} items",
                                style = FitFolioEditorialText.tabularSpec,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        TextButton(onClick = { onLoadPack(pack) }) {
                            Text("Load")
                        }
                        IconButton(onClick = { onDeletePack(pack.id) }) {
                            Icon(
                                painter = painterResource(CoreUiR.drawable.ic_fitfolio_delete),
                                contentDescription = "Delete ${pack.title}",
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}
