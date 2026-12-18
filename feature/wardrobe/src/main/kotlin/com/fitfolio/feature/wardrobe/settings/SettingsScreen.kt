package com.fitfolio.feature.wardrobe.settings

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.fitfolio.core.ml.models.ModelDownloadState
import com.fitfolio.core.model.EdgeAiCapability
import com.fitfolio.core.ui.R as CoreUiR
import com.fitfolio.core.ui.components.AtelierNoticeBanner
import com.fitfolio.core.ui.components.AtelierTopHeader
import com.fitfolio.core.ui.components.EditorialSection
import com.fitfolio.core.ui.theme.AtelierHaptics
import com.fitfolio.core.ui.theme.EditorialUnderlinedTabs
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
    val mannequinEnabled by FitFolioThemePreferences.mannequinEnabled.collectAsStateWithLifecycle()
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
        mannequinEnabled = mannequinEnabled,
        onToggleMannequinEnabled = { enabled -> FitFolioThemePreferences.setMannequinEnabled(context, enabled) },
        onDownloadAllModels = viewModel::downloadAllModelsOnWifi,
        onOpenBackupRestore = onOpenBackupRestore,
        modifier = modifier,
    )
}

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
    mannequinEnabled: Boolean = false,
    onToggleMannequinEnabled: ((Boolean) -> Unit)? = null,
    onPrepareEdgeAi: () -> Unit = {},
    onDownloadAllModels: () -> Unit = {},
    onOpenBackupRestore: () -> Unit = {},
) {
    val semantic = FitFolioThemeTokens.semantic
    val view = LocalView.current

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            AtelierTopHeader(
                eyebrow = "PREFERENCES",
                title = "Studio Settings",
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
                onDismiss = onDismissStatus,
            )

            // 0. Appearance Selector
            EditorialSection(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                containerColor = semantic.studioCard,
                showTopDivider = false,
                showBottomDivider = false,
                contentPadding = PaddingValues(horizontal = 18.dp, vertical = 18.dp),
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "APPEARANCE",
                        style = FitFolioEditorialText.eyebrow,
                        color = semantic.bronzeAccent,
                    )
                    Text(
                        text = "Theme Mode",
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Text(
                        text = "Light mode uses warm neutral linen contrast so garment colors stay perceptually true.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    EditorialUnderlinedTabs(
                        options = FitFolioThemeMode.entries.map { it.label },
                        selectedIndex = FitFolioThemeMode.entries.indexOf(themeMode).coerceAtLeast(0),
                        onSelectIndex = { idx ->
                            FitFolioThemeMode.entries.getOrNull(idx)?.let { onSelectThemeMode?.invoke(it) }
                        },
                        scrollable = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    HorizontalDivider(
                        thickness = 0.5.dp,
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f),
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .padding(end = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Text(
                                text = "Mannequin View (Beta)",
                                style = MaterialTheme.typography.titleMedium,
                            )
                            Text(
                                text = "Show 3D mannequin try-on stage and switcher on Today's looks. Off by default for fastest layout and transitions.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Switch(
                            checked = mannequinEnabled,
                            onCheckedChange = { checked ->
                                AtelierHaptics.toggle(view, checked)
                                onToggleMannequinEnabled?.invoke(checked)
                            },
                            modifier = Modifier.testTag("settings_mannequin_switch"),
                        )
                    }
                }
            }

            // 1. Face Undertone & Color Calibration Entry
            EditorialSection(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                containerColor = semantic.studioCard,
                showTopDivider = false,
                showBottomDivider = false,
                contentPadding = PaddingValues(horizontal = 18.dp, vertical = 18.dp),
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Surface(
                            shape = CircleShape,
                            color = semantic.cutoutStage,
                            border = BorderStroke(1.dp, semantic.cutoutBorder),
                            shadowElevation = 0.dp,
                            modifier = Modifier.size(40.dp),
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
                        "Not calibrated yet. Run a quick daylight scan or 2-minute color check."
                    } else {
                        "${uiState.autoScanColorCount} auto-scan colors · ${uiState.manualOverrideColorCount} manual overrides active."
                    }
                    Text(
                        text = profileSummary,
                        style = FitFolioEditorialText.tabularSpec,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        FilledTonalButton(
                            onClick = onOpenFaceScan,
                            shape = RoundedCornerShape(14.dp),
                            elevation = ButtonDefaults.buttonElevation(
                                defaultElevation = 0.dp,
                                pressedElevation = 0.dp,
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .defaultMinSize(minHeight = 44.dp)
                                .pressableScale(),
                        ) {
                            Text("Face Re-scan", maxLines = 1)
                        }
                        OutlinedButton(
                            onClick = onOpenColorCalibration,
                            shape = RoundedCornerShape(14.dp),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.7f)),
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
            EditorialSection(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                containerColor = semantic.studioCard,
                showTopDivider = false,
                showBottomDivider = false,
                contentPadding = PaddingValues(horizontal = 18.dp, vertical = 18.dp),
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Surface(
                            shape = CircleShape,
                            color = semantic.cutoutStage,
                            border = BorderStroke(1.dp, semantic.cutoutBorder),
                            shadowElevation = 0.dp,
                            modifier = Modifier.size(40.dp),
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
                            text = "Trip Packing",
                            style = MaterialTheme.typography.titleMedium,
                        )
                    }
                    Text(
                        text = "Build a capsule wardrobe packed cleanly for multi-day travel (${uiState.savedTripPackCount} saved pack${if (uiState.savedTripPackCount == 1) "" else "s"}).",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    FilledTonalButton(
                        onClick = onOpenTripPacking,
                        shape = RoundedCornerShape(14.dp),
                        elevation = ButtonDefaults.buttonElevation(
                            defaultElevation = 0.dp,
                            pressedElevation = 0.dp,
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 46.dp)
                            .pressableScale(),
                    ) {
                        Text("Open Trip Packing")
                    }
                }
            }

            // 2b. Local Backup & Restore Entry
            EditorialSection(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                containerColor = semantic.studioCard,
                showTopDivider = false,
                showBottomDivider = false,
                contentPadding = PaddingValues(horizontal = 18.dp, vertical = 18.dp),
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Surface(
                            shape = CircleShape,
                            color = semantic.cutoutStage,
                            border = BorderStroke(1.dp, semantic.cutoutBorder),
                            shadowElevation = 0.dp,
                            modifier = Modifier.size(40.dp),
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
                            text = "Local Backup & Restore",
                            style = MaterialTheme.typography.titleMedium,
                        )
                    }
                    Text(
                        text = "Back up or restore your wardrobe, cutouts, and saved looks as an offline .zip archive.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    FilledTonalButton(
                        onClick = onOpenBackupRestore,
                        shape = RoundedCornerShape(14.dp),
                        elevation = ButtonDefaults.buttonElevation(
                            defaultElevation = 0.dp,
                            pressedElevation = 0.dp,
                        ),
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
            EditorialSection(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                containerColor = semantic.studioCard,
                showTopDivider = false,
                showBottomDivider = false,
                contentPadding = PaddingValues(horizontal = 18.dp, vertical = 18.dp),
            ) {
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
                                style = FitFolioEditorialText.tabularSpec,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Switch(
                            checked = uiState.modelsStatus.lumenCutoutEnabled,
                            onCheckedChange = onToggleLumenCutout,
                        )
                    }
                    Text(
                        text = "Fallback note: If Lumen Cutout is disabled, not downloaded, or fails checksum verification, Fitfolio automatically falls back to ML Kit Subject Segmentation.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (!uiState.modelsStatus.lumenCutoutReady) {
                        OutlinedButton(
                            onClick = onDownloadLumenCutout,
                            enabled = uiState.modelsStatus.downloadState != ModelDownloadState.DOWNLOADING,
                            shape = RoundedCornerShape(14.dp),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.7f)),
                            modifier = Modifier
                                .fillMaxWidth()
                                .defaultMinSize(minHeight = 46.dp),
                        ) {
                            Text("Download Lumen Cutout")
                        }
                    }
                }
            }

            // 4. Optional Edge-AI (AICore / ML Kit GenAI) Status & Toggle
            EditorialSection(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                containerColor = semantic.studioCard,
                showTopDivider = false,
                showBottomDivider = false,
                contentPadding = PaddingValues(horizontal = 18.dp, vertical = 18.dp),
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "Edge-AI (AICore / SmolVLM2)",
                            style = MaterialTheme.typography.titleMedium,
                            modifier = Modifier.weight(1f),
                        )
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
                        shape = RoundedCornerShape(12.dp),
                        color = semantic.bronzeSoft,
                        shadowElevation = 0.dp,
                    ) {
                        Text(
                            text = "Status: $statusText",
                            style = FitFolioEditorialText.tabularSpec,
                            color = MaterialTheme.colorScheme.onTertiaryContainer,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        )
                    }
                    Text(
                        text = "Powers 1-line styling notes, natural-language trip/mood filters, and low-confidence (< 65%) garment tag disambiguation locally via system AICore or offline SmolVLM2-500M.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (uiState.edgeAiCapability == EdgeAiCapability.DOWNLOADABLE) {
                        OutlinedButton(
                            onClick = onPrepareEdgeAi,
                            enabled = !uiState.isPreparingEdgeAi,
                            shape = RoundedCornerShape(14.dp),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.7f)),
                            modifier = Modifier
                                .fillMaxWidth()
                                .defaultMinSize(minHeight = 46.dp),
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
            EditorialSection(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                containerColor = semantic.studioCard,
                showTopDivider = false,
                showBottomDivider = false,
                contentPadding = PaddingValues(horizontal = 18.dp, vertical = 18.dp),
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "On-Device AI Models",
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Text(
                        text = buildString {
                            append("Vision: ${if (uiState.modelsStatus.visionReady) "Ready" else "Not downloaded"}")
                            append(" · Splitter: ${if (uiState.modelsStatus.outfitSplitterReady) "Ready" else "Bundled/Pending"}")
                            append(" · Lumen: ${if (uiState.modelsStatus.lumenCutoutReady) "Ready" else "Not downloaded"}")
                            append(" · Face: ${if (uiState.modelsStatus.faceLandmarkerReady) "Ready" else "Not downloaded"}")
                            append(" · Edge-VLM: ${if (uiState.modelsStatus.smolVlmReady) "Ready" else "Not downloaded"}")
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    when (uiState.modelsStatus.downloadState) {
                        ModelDownloadState.QUEUED_WIFI -> {
                            LinearProgressIndicator(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(6.dp)
                                    .clip(CircleShape),
                            )
                            TextButton(onClick = onCancelDownloads) { Text("Cancel Download") }
                        }
                        ModelDownloadState.DOWNLOADING -> {
                            LinearProgressIndicator(
                                progress = { uiState.modelsStatus.progressFraction.coerceIn(0f, 1f) },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(6.dp)
                                    .clip(CircleShape),
                            )
                            Text(
                                text = "Downloading ${(uiState.modelsStatus.progressFraction * 100f).roundToInt()}%",
                                style = FitFolioEditorialText.tabularSpec,
                            )
                            TextButton(onClick = onCancelDownloads) { Text("Cancel Download") }
                        }
                        else -> Unit
                    }

                    Spacer(modifier = Modifier.height(2.dp))

                    if (!uiState.modelsStatus.allFullStackReady) {
                        FilledTonalButton(
                            onClick = onDownloadAllModels,
                            shape = RoundedCornerShape(14.dp),
                            elevation = ButtonDefaults.buttonElevation(
                                defaultElevation = 0.dp,
                                pressedElevation = 0.dp,
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .defaultMinSize(minHeight = 46.dp),
                        ) {
                            Text("Download Full AI Suite (Vision + Cutout + Face + Edge-VLM)")
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (!uiState.modelsStatus.allRequiredReady) {
                            OutlinedButton(
                                onClick = onDownloadCoreVision,
                                shape = RoundedCornerShape(14.dp),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.7f)),
                                modifier = Modifier
                                    .weight(1f)
                                    .defaultMinSize(minHeight = 44.dp),
                            ) {
                                Text("Core Vision", maxLines = 1)
                            }
                        }
                        if (!uiState.modelsStatus.faceLandmarkerReady) {
                            OutlinedButton(
                                onClick = onDownloadFaceLandmarker,
                                shape = RoundedCornerShape(14.dp),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.7f)),
                                modifier = Modifier
                                    .weight(1f)
                                    .defaultMinSize(minHeight = 44.dp),
                            ) {
                                Text("Face Model", maxLines = 1)
                            }
                        }
                    }

                    OutlinedButton(
                        onClick = onDeleteModels,
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.45f)),
                        colors = ButtonDefaults.outlinedButtonColors(
                            contentColor = MaterialTheme.colorScheme.error,
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 46.dp),
                    ) {
                        Text("Clear Downloaded Models")
                    }
                }
            }

            // 6. Fitfolio Atelier Identity
            EditorialSection(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                containerColor = semantic.studioCard,
                showTopDivider = false,
                showBottomDivider = false,
                contentPadding = PaddingValues(horizontal = 18.dp, vertical = 16.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(
                            1.dp,
                            MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f),
                        ),
                        shadowElevation = 1.dp,
                        modifier = Modifier.size(52.dp),
                    ) {
                        Image(
                            painter = painterResource(CoreUiR.drawable.ic_fitfolio_brand_logo),
                            contentDescription = "Fitfolio emblem",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = "Fitfolio",
                            style = MaterialTheme.typography.titleMedium,
                        )
                        Text(
                            text = "On-device wardrobe & outfit studio · Private offline AI",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}
