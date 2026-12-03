package com.fitfolio.feature.wardrobe.settings

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.fitfolio.core.ml.models.ModelDownloadState
import com.fitfolio.core.model.EdgeAiCapability
import com.fitfolio.core.ui.R as CoreUiR
import com.fitfolio.core.ui.components.AtelierNoticeBanner
import com.fitfolio.core.ui.components.AtelierPillChip
import com.fitfolio.core.ui.components.AtelierStudioCard
import com.fitfolio.core.ui.components.AtelierTopHeader
import com.fitfolio.core.ui.theme.FitFolioEditorialText
import com.fitfolio.core.ui.theme.FitFolioThemeMode
import com.fitfolio.core.ui.theme.FitFolioThemePreferences
import com.fitfolio.core.ui.theme.FitFolioThemeTokens
import com.fitfolio.core.ui.theme.pressableScale
import kotlin.math.roundToInt

@Composable
fun SettingsRoute(
    onBack: () -> Unit,
    onOpenFaceScan: () -> Unit,
    onOpenColorCalibration: () -> Unit,
    onOpenTripPacking: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: SettingsViewModel = hiltViewModel(),
    onOpenBackupRestore: () -> Unit = {},
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val themeMode by FitFolioThemePreferences.themeMode.collectAsStateWithLifecycle()
    val context = LocalContext.current

    SettingsScreen(
        uiState = uiState,
        onBackClick = onBack,
        onOpenFaceScan = onOpenFaceScan,
        onOpenColorCalibration = onOpenColorCalibration,
        onOpenTripPacking = onOpenTripPacking,
        onToggleLumenCutout = viewModel::toggleLumenCutout,
        onToggleEdgeAi = viewModel::toggleEdgeAi,
        onPrepareEdgeAi = viewModel::prepareEdgeAiModel,
        onDownloadLumenCutout = viewModel::downloadLumenCutoutOnWifi,
        onDownloadCoreVision = viewModel::downloadCoreVisionOnWifi,
        onDownloadFaceLandmarker = viewModel::downloadFaceLandmarkerOnWifi,
        onCancelDownloads = viewModel::cancelModelDownloads,
        onDeleteModels = viewModel::deleteDownloadedModels,
        onDismissStatus = viewModel::dismissStatus,
        themeMode = themeMode,
        onSelectThemeMode = { mode -> FitFolioThemePreferences.setThemeMode(context, mode) },
        onDownloadAllModels = viewModel::downloadAllModelsOnWifi,
        onOpenBackupRestore = onOpenBackupRestore,
        modifier = modifier,
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    uiState: SettingsUiState,
    onBackClick: () -> Unit,
    onOpenFaceScan: () -> Unit,
    onOpenColorCalibration: () -> Unit,
    onOpenTripPacking: () -> Unit,
    onToggleLumenCutout: (Boolean) -> Unit,
    onToggleEdgeAi: (Boolean) -> Unit,
    onDownloadLumenCutout: () -> Unit,
    onDownloadCoreVision: () -> Unit,
    onDownloadFaceLandmarker: () -> Unit,
    onCancelDownloads: () -> Unit,
    onDeleteModels: () -> Unit,
    onDismissStatus: () -> Unit,
    modifier: Modifier = Modifier,
    themeMode: FitFolioThemeMode = FitFolioThemeMode.EDITORIAL_LIGHT,
    onSelectThemeMode: ((FitFolioThemeMode) -> Unit)? = null,
    onPrepareEdgeAi: () -> Unit = {},
    onDownloadAllModels: () -> Unit = {},
    onOpenBackupRestore: () -> Unit = {},
) {
    val semantic = FitFolioThemeTokens.semantic

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            AtelierTopHeader(
                eyebrow = "STUDIO & ON-DEVICE AI",
                title = "Phase 3 Tools & Settings",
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
                onDismiss = onDismissStatus,
            )

            // 0. Atelier Appearance Selector
            AtelierStudioCard(containerColor = semantic.studioCard) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "ATELIER APPEARANCE",
                        style = FitFolioEditorialText.eyebrow,
                        color = semantic.bronzeAccent,
                    )
                    Text(
                        text = "Visual Studio Theme",
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Text(
                        text = "Atelier Light preserves neutral linen contrast so garment colors stay perceptually true.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        FitFolioThemeMode.entries.forEach { mode ->
                            AtelierPillChip(
                                label = mode.label,
                                selected = themeMode == mode,
                                onClick = { onSelectThemeMode?.invoke(mode) },
                            )
                        }
                    }
                }
            }

            // 1. Face Undertone & Color Calibration Entry
            AtelierStudioCard(containerColor = semantic.studioCard) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Surface(
                            shape = CircleShape,
                            color = semantic.cutoutStage,
                            border = BorderStroke(1.dp, semantic.cutoutBorder),
                            modifier = Modifier.size(38.dp),
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    painter = painterResource(CoreUiR.drawable.ic_fitfolio_face),
                                    contentDescription = null,
                                    tint = semantic.bronzeAccent,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        }
                        Text(
                            text = "Face Tone & Color Calibration",
                            style = MaterialTheme.typography.titleMedium,
                        )
                    }
                    val profileSummary = if (uiState.autoScanColorCount == 0 && uiState.manualOverrideColorCount == 0) {
                        "Not calibrated yet. Run an ephemeral daylight scan or 2-minute visual color check."
                    } else {
                        "${uiState.autoScanColorCount} auto-scan colors • ${uiState.manualOverrideColorCount} manual overrides active."
                    }
                    Text(
                        text = profileSummary,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        FilledTonalButton(
                            onClick = onOpenFaceScan,
                            shape = CircleShape,
                            modifier = Modifier
                                .weight(1f)
                                .defaultMinSize(minHeight = 44.dp)
                                .pressableScale(),
                        ) {
                            Text("Face Re-scan", maxLines = 1)
                        }
                        OutlinedButton(
                            onClick = onOpenColorCalibration,
                            shape = CircleShape,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                            modifier = Modifier
                                .weight(1f)
                                .defaultMinSize(minHeight = 44.dp)
                                .pressableScale(),
                        ) {
                            Text("Calibrate Colors", maxLines = 1)
                        }
                    }
                }
            }

            // 2. Trip Packing Entry
            AtelierStudioCard(containerColor = semantic.studioCard) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Surface(
                            shape = CircleShape,
                            color = semantic.cutoutStage,
                            border = BorderStroke(1.dp, semantic.cutoutBorder),
                            modifier = Modifier.size(38.dp),
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    painter = painterResource(CoreUiR.drawable.ic_fitfolio_luggage),
                                    contentDescription = null,
                                    tint = semantic.bronzeAccent,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        }
                        Text(
                            text = "Set-Cover Trip Packing",
                            style = MaterialTheme.typography.titleMedium,
                        )
                    }
                    Text(
                        text = "Optimize minimal bag slots for multi-day & multi-lane travel (${uiState.savedTripPackCount} saved pack${if (uiState.savedTripPackCount == 1) "" else "s"}).",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    FilledTonalButton(
                        onClick = onOpenTripPacking,
                        shape = CircleShape,
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 46.dp)
                            .pressableScale(),
                    ) {
                        Text("Open Trip Packing")
                    }
                }
            }

            // 2b. Encrypted Vault Backup & Restore Entry
            AtelierStudioCard(containerColor = semantic.studioCard) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Surface(
                            shape = CircleShape,
                            color = semantic.cutoutStage,
                            border = BorderStroke(1.dp, semantic.cutoutBorder),
                            modifier = Modifier.size(38.dp),
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    painter = painterResource(CoreUiR.drawable.ic_fitfolio_backup),
                                    contentDescription = null,
                                    tint = semantic.bronzeAccent,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        }
                        Text(
                            text = "Encrypted Vault Backup & Restore",
                            style = MaterialTheme.typography.titleMedium,
                        )
                    }
                    Text(
                        text = "Export or restore your local SQLite wardrobe, cutout archive, and wishlist as an offline .zip bundle.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    FilledTonalButton(
                        onClick = onOpenBackupRestore,
                        shape = CircleShape,
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 46.dp)
                            .pressableScale(),
                    ) {
                        Text("Open Backup & Restore")
                    }
                }
            }

            // 3. Lumen Cutout High-Res Mode + ML Kit Fallback Note
            AtelierStudioCard(containerColor = semantic.studioCard) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Lumen Cutout High-Res",
                                style = MaterialTheme.typography.titleMedium,
                            )
                            Text(
                                text = if (uiState.modelsStatus.lumenCutoutReady) {
                                    "Verified 1024px LiteRT model ready on device"
                                } else {
                                    "Optional ~63.6 MB download (Wi-Fi or mobile data)"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Switch(
                            checked = uiState.modelsStatus.lumenCutoutEnabled,
                            onCheckedChange = onToggleLumenCutout,
                        )
                    }
                    Text(
                        text = "Fallback note: If Lumen Cutout is disabled, not downloaded, or fails checksum verification, FitFolio automatically falls back to ML Kit Subject Segmentation.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (!uiState.modelsStatus.lumenCutoutReady) {
                        OutlinedButton(
                            onClick = onDownloadLumenCutout,
                            enabled = uiState.modelsStatus.downloadState != ModelDownloadState.DOWNLOADING,
                            shape = CircleShape,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text("Download Lumen Cutout")
                        }
                    }
                }
            }

            // 4. Optional Edge-AI (AICore / ML Kit GenAI) Status & Toggle
            AtelierStudioCard(containerColor = semantic.studioCard) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.weight(1f),
                        ) {
                            Icon(
                                painter = painterResource(CoreUiR.drawable.ic_fitfolio_sparkles),
                                contentDescription = null,
                                tint = semantic.bronzeAccent,
                                modifier = Modifier.size(20.dp),
                            )
                            Text(
                                text = "Edge-AI (AICore / SmolVLM2)",
                                style = MaterialTheme.typography.titleMedium,
                            )
                        }
                        Switch(
                            checked = uiState.modelsStatus.edgeAiEnabled,
                            onCheckedChange = onToggleEdgeAi,
                        )
                    }

                    val statusText = when (uiState.edgeAiCapability) {
                        EdgeAiCapability.AVAILABLE ->
                            if (uiState.modelsStatus.smolVlmReady) {
                                "Available (on-device SmolVLM2-500M active)"
                            } else {
                                "Available (on-device AICore active)"
                            }
                        EdgeAiCapability.DOWNLOADABLE -> "Downloadable (offline SmolVLM2 ~346 MB)"
                        EdgeAiCapability.UNAVAILABLE -> "Unavailable on this device"
                        EdgeAiCapability.DISABLED_BY_USER -> "Disabled by user"
                    }
                    Surface(
                        shape = CircleShape,
                        color = semantic.bronzeSoft,
                    ) {
                        Text(
                            text = "Status: $statusText",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onTertiaryContainer,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
                        )
                    }
                    Text(
                        text = "Powers 1-line styling tips, natural-language trip/mood filters, and low-confidence (< 65%) garment tag disambiguation 100% locally via system AICore or offline SmolVLM2-500M.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (uiState.edgeAiCapability == EdgeAiCapability.DOWNLOADABLE) {
                        OutlinedButton(
                            onClick = onPrepareEdgeAi,
                            enabled = !uiState.isPreparingEdgeAi,
                            shape = CircleShape,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                if (uiState.isPreparingEdgeAi) {
                                    "Preparing Offline Edge-VLM..."
                                } else {
                                    "Download Offline Edge-VLM (~346 MB)"
                                },
                            )
                        }
                    }
                }
            }

            // 5. On-Device AI Models Storage
            AtelierStudioCard(containerColor = semantic.studioCard) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "On-Device AI Models",
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Text(
                        text = buildString {
                            append("Vision: ${if (uiState.modelsStatus.visionReady) "Ready" else "Not downloaded"}")
                            append(" • Splitter: ${if (uiState.modelsStatus.outfitSplitterReady) "Ready" else "Bundled/Pending"}")
                            append(" • Lumen: ${if (uiState.modelsStatus.lumenCutoutReady) "Ready" else "Not downloaded"}")
                            append(" • Face: ${if (uiState.modelsStatus.faceLandmarkerReady) "Ready" else "Not downloaded"}")
                            append(" • Edge-VLM: ${if (uiState.modelsStatus.smolVlmReady) "Ready" else "Not downloaded"}")
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    when (uiState.modelsStatus.downloadState) {
                        ModelDownloadState.QUEUED_WIFI -> {
                            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                            TextButton(onClick = onCancelDownloads) { Text("Cancel Download") }
                        }
                        ModelDownloadState.DOWNLOADING -> {
                            LinearProgressIndicator(
                                progress = { uiState.modelsStatus.progressFraction.coerceIn(0f, 1f) },
                                modifier = Modifier.fillMaxWidth(),
                            )
                            Text(
                                text = "Downloading ${(uiState.modelsStatus.progressFraction * 100f).roundToInt()}%",
                                style = MaterialTheme.typography.labelSmall,
                            )
                            TextButton(onClick = onCancelDownloads) { Text("Cancel Download") }
                        }
                        else -> Unit
                    }

                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                    if (!uiState.modelsStatus.allFullStackReady) {
                        FilledTonalButton(
                            onClick = onDownloadAllModels,
                            shape = CircleShape,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text("Download Full AI Suite (Vision + Cutout + Face + Edge-VLM)")
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (!uiState.modelsStatus.allRequiredReady) {
                            OutlinedButton(
                                onClick = onDownloadCoreVision,
                                shape = CircleShape,
                                modifier = Modifier.weight(1f),
                            ) {
                                Text("Core Vision", maxLines = 1)
                            }
                        }
                        if (!uiState.modelsStatus.faceLandmarkerReady) {
                            OutlinedButton(
                                onClick = onDownloadFaceLandmarker,
                                shape = CircleShape,
                                modifier = Modifier.weight(1f),
                            ) {
                                Text("Face Model", maxLines = 1)
                            }
                        }
                    }

                    OutlinedButton(
                        onClick = onDeleteModels,
                        shape = CircleShape,
                        colors = ButtonDefaults.outlinedButtonColors(
                            contentColor = MaterialTheme.colorScheme.error,
                        ),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("Clear Downloaded Models")
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}
