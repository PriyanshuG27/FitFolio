package com.fitfolio.feature.scanner

import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.fitfolio.core.model.LiveMirrorCheckResult
import com.fitfolio.core.model.MirrorMatchedPiece
import com.fitfolio.core.model.MirrorSwapSuggestion
import com.fitfolio.core.model.OccasionLane
import com.fitfolio.core.ui.R as CoreUiR
import com.fitfolio.core.ui.components.AtelierCameraPreview
import com.fitfolio.core.ui.components.AtelierSpeechInputBar
import com.fitfolio.core.ui.components.AtelierSpeechStatus
import com.fitfolio.core.ui.components.CameraPermissionDeniedCard
import com.fitfolio.core.ui.components.EditorialLedgerRow
import com.fitfolio.core.ui.components.OccasionLaneSelector
import com.fitfolio.core.ui.components.displayName
import com.fitfolio.core.ui.theme.AtelierHaptics
import com.fitfolio.core.ui.theme.AtelierLoadingIndicator
import com.fitfolio.core.ui.theme.AtelierMatchScoreGauge
import com.fitfolio.core.ui.theme.AtelierPulseIndicator
import com.fitfolio.core.ui.theme.AtelierScanVeil
import com.fitfolio.core.ui.theme.AtelierShimmerSurface
import com.fitfolio.core.ui.theme.EditorialRollingCounter
import com.fitfolio.core.ui.theme.FitFolioEditorialText
import com.fitfolio.core.ui.theme.FitFolioThemeTokens
import com.fitfolio.core.ui.theme.pressableScale
import java.util.Locale
import kotlin.math.roundToInt

private const val CLOSET_MATCH_THRESHOLD = 0.84f

@Composable
internal fun MirrorCheckStageView(
    uiState: StoreScannerUiState,
    onSelectLane: (OccasionLane) -> Unit,
    onRequestCameraPermission: () -> Unit,
    onOpenAppSettings: () -> Unit,
    onMirrorPreviewFrame: (android.graphics.Bitmap) -> Unit,
    onMirrorManualCapture: (ImageCapture) -> Unit,
    onPickMirrorPhoto: () -> Unit,
    onResetMirrorCheck: () -> Unit,
    onOpenGarmentDetail: (String) -> Unit,
    onToggleSpeechDictation: () -> Unit,
    onApplySpeechToMirrorQuery: (String) -> Unit,
    onClearSpeechTranscript: () -> Unit,
    modifier: Modifier = Modifier,
) {
    when (uiState.mirrorStage) {
        MirrorCheckStage.PREVIEW_FRAMING -> {
            MirrorPreviewFramingView(
                cameraPermission = uiState.cameraPermission,
                isCapturingPhoto = uiState.isCapturingPhoto,
                selectedLane = uiState.selectedLane,
                stillness = uiState.mirrorStillness,
                speechAvailable = uiState.speechAvailable,
                speechStatus = uiState.speechStatus,
                onSelectLane = onSelectLane,
                onRequestCameraPermission = onRequestCameraPermission,
                onOpenAppSettings = onOpenAppSettings,
                onMirrorPreviewFrame = onMirrorPreviewFrame,
                onMirrorManualCapture = onMirrorManualCapture,
                onPickMirrorPhoto = onPickMirrorPhoto,
                onToggleSpeechDictation = onToggleSpeechDictation,
                onApplySpeechToMirrorQuery = onApplySpeechToMirrorQuery,
                onClearSpeechTranscript = onClearSpeechTranscript,
                modifier = modifier,
            )
        }

        MirrorCheckStage.ANALYZING -> {
            MirrorAnalyzingView(modifier = modifier)
        }

        MirrorCheckStage.RESULT -> {
            val result = uiState.mirrorCheckResult
            if (result != null) {
                MirrorResultView(
                    result = result,
                    selectedLane = uiState.selectedLane,
                    speechAvailable = uiState.speechAvailable,
                    speechStatus = uiState.speechStatus,
                    onSelectLane = onSelectLane,
                    onOpenGarmentDetail = onOpenGarmentDetail,
                    onResetMirrorCheck = onResetMirrorCheck,
                    onToggleSpeechDictation = onToggleSpeechDictation,
                    onApplySpeechToMirrorQuery = onApplySpeechToMirrorQuery,
                    onClearSpeechTranscript = onClearSpeechTranscript,
                    modifier = modifier,
                )
            } else {
                MirrorPreviewFramingView(
                    cameraPermission = uiState.cameraPermission,
                    isCapturingPhoto = uiState.isCapturingPhoto,
                    selectedLane = uiState.selectedLane,
                    stillness = uiState.mirrorStillness,
                    speechAvailable = uiState.speechAvailable,
                    speechStatus = uiState.speechStatus,
                    onSelectLane = onSelectLane,
                    onRequestCameraPermission = onRequestCameraPermission,
                    onOpenAppSettings = onOpenAppSettings,
                    onMirrorPreviewFrame = onMirrorPreviewFrame,
                    onMirrorManualCapture = onMirrorManualCapture,
                    onPickMirrorPhoto = onPickMirrorPhoto,
                    onToggleSpeechDictation = onToggleSpeechDictation,
                    onApplySpeechToMirrorQuery = onApplySpeechToMirrorQuery,
                    onClearSpeechTranscript = onClearSpeechTranscript,
                    modifier = modifier,
                )
            }
        }
    }
}

@Composable
private fun MirrorPreviewFramingView(
    cameraPermission: ScannerCameraPermissionState,
    isCapturingPhoto: Boolean,
    selectedLane: OccasionLane,
    stillness: MirrorStillnessState,
    speechAvailable: Boolean,
    speechStatus: AtelierSpeechStatus,
    onSelectLane: (OccasionLane) -> Unit,
    onRequestCameraPermission: () -> Unit,
    onOpenAppSettings: () -> Unit,
    onMirrorPreviewFrame: (android.graphics.Bitmap) -> Unit,
    onMirrorManualCapture: (ImageCapture) -> Unit,
    onPickMirrorPhoto: () -> Unit,
    onToggleSpeechDictation: () -> Unit,
    onApplySpeechToMirrorQuery: (String) -> Unit,
    onClearSpeechTranscript: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val semantic = FitFolioThemeTokens.semantic
    val context = LocalContext.current
    val view = LocalView.current
    var lensFacing by remember { mutableIntStateOf(CameraSelector.LENS_FACING_BACK) }
    var imageCapture by remember { mutableStateOf<ImageCapture?>(null) }
    var cameraBindFailed by remember { mutableStateOf(false) }

    LaunchedEffect(stillness.shouldTriggerCapture) {
        if (stillness.shouldTriggerCapture) {
            AtelierHaptics.playScanLockSymphony(context, view)
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        OccasionLaneSelector(
            selectedLane = selectedLane,
            onSelectLane = onSelectLane,
        )

        when (cameraPermission) {
            ScannerCameraPermissionState.GRANTED -> {
                // Architectural 4.dp CameraX framing viewport (zero grid lines / zero pills)
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(380.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(semantic.cutoutStage)
                        .border(
                            width = 1.dp,
                            color = if (stillness.isFullBodyVisible) {
                                semantic.scorePositiveContent
                            } else {
                                MaterialTheme.colorScheme.outlineVariant
                            },
                            shape = RoundedCornerShape(4.dp),
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    if (!cameraBindFailed) {
                        AtelierCameraPreview(
                            lensFacing = lensFacing,
                            onImageCaptureReady = { imageCapture = it },
                            onBindFailed = { cameraBindFailed = it },
                            onFrameAnalyzed = onMirrorPreviewFrame,
                            modifier = Modifier.fillMaxSize(),
                        )
                    } else {
                        Column(
                            modifier = Modifier.padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Text(
                                text = "Camera preview unavailable on this device",
                                style = MaterialTheme.typography.titleMedium,
                                textAlign = TextAlign.Center,
                            )
                            OutlinedButton(
                                onClick = onPickMirrorPhoto,
                                shape = RoundedCornerShape(4.dp),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary),
                            ) {
                                Text("Pick Mirror Photo")
                            }
                        }
                    }
                }

                // Hairline 2.dp stillness progress gauge + tabular telemetry
                MirrorFramingGauge(stillness = stillness)

                // Architectural 4.dp action bar (manual capture fallback + photo picker + flip lens)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Button(
                        onClick = {
                            AtelierHaptics.playScanLockSymphony(context, view)
                            imageCapture?.let(onMirrorManualCapture)
                        },
                        enabled = !isCapturingPhoto && imageCapture != null && !cameraBindFailed,
                        shape = RoundedCornerShape(4.dp),
                        elevation = ButtonDefaults.buttonElevation(
                            defaultElevation = 0.dp,
                            pressedElevation = 0.dp,
                        ),
                        modifier = Modifier
                            .weight(1.4f)
                            .defaultMinSize(minHeight = 46.dp)
                            .pressableScale(enabled = !isCapturingPhoto && imageCapture != null && !cameraBindFailed)
                            .testTag("mirror_manual_capture_button"),
                    ) {
                        if (isCapturingPhoto) {
                            AtelierLoadingIndicator(
                                modifier = Modifier.size(18.dp),
                                color = MaterialTheme.colorScheme.onPrimary,
                            )
                        } else {
                            Text("Capture Check", style = MaterialTheme.typography.labelLarge)
                        }
                    }
                    OutlinedButton(
                        onClick = onPickMirrorPhoto,
                        shape = RoundedCornerShape(4.dp),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier
                            .weight(1f)
                            .defaultMinSize(minHeight = 46.dp)
                            .testTag("mirror_pick_photo_button"),
                    ) {
                        Text("Pick Photo", maxLines = 1)
                    }
                    OutlinedButton(
                        onClick = {
                            lensFacing = if (lensFacing == CameraSelector.LENS_FACING_BACK) {
                                CameraSelector.LENS_FACING_FRONT
                            } else {
                                CameraSelector.LENS_FACING_BACK
                            }
                        },
                        shape = RoundedCornerShape(4.dp),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                        modifier = Modifier
                            .defaultMinSize(minHeight = 46.dp)
                            .testTag("mirror_flip_camera_button"),
                    ) {
                        Text(
                            text = if (lensFacing == CameraSelector.LENS_FACING_BACK) "Front" else "Back",
                            style = FitFolioEditorialText.tabularSpec,
                        )
                    }
                }
            }

            ScannerCameraPermissionState.DENIED_CAN_RETRY,
            ScannerCameraPermissionState.PERMANENTLY_DENIED -> {
                CameraPermissionDeniedCard(
                    isPermanentlyDenied = cameraPermission == ScannerCameraPermissionState.PERMANENTLY_DENIED,
                    onRequestPermissionAgain = onRequestCameraPermission,
                    onPickFromGallery = onPickMirrorPhoto,
                    onOpenAppSettings = onOpenAppSettings,
                )
            }

            ScannerCameraPermissionState.NOT_REQUESTED -> {
                Surface(
                    shape = RoundedCornerShape(4.dp),
                    color = semantic.studioCard,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    shadowElevation = 0.dp,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 18.dp, vertical = 20.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text(
                            text = "LIVE MIRROR CHECK",
                            style = FitFolioEditorialText.eyebrow,
                            color = semantic.bronzeAccent,
                        )
                        Text(
                            text = "Full-body outfit check",
                            style = MaterialTheme.typography.headlineMedium,
                        )
                        Text(
                            text = "Stand in front of a mirror with head to ankles visible. Auto-captures after 800 ms steady framing, or pick a mirror photo directly.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        HorizontalDivider(
                            thickness = 1.dp,
                            color = MaterialTheme.colorScheme.outlineVariant,
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Button(
                                onClick = onPickMirrorPhoto,
                                shape = RoundedCornerShape(4.dp),
                                elevation = ButtonDefaults.buttonElevation(
                                    defaultElevation = 0.dp,
                                    pressedElevation = 0.dp,
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .defaultMinSize(minHeight = 46.dp)
                                    .testTag("mirror_pick_photo_button"),
                            ) {
                                Text("Pick Mirror Photo")
                            }
                            OutlinedButton(
                                onClick = onRequestCameraPermission,
                                shape = RoundedCornerShape(4.dp),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary),
                                modifier = Modifier
                                    .weight(1f)
                                    .defaultMinSize(minHeight = 46.dp)
                                    .testTag("mirror_enable_camera_button"),
                            ) {
                                Text("Enable Camera")
                            }
                        }
                    }
                }
            }
        }

        AtelierSpeechInputBar(
            status = speechStatus,
            isAvailable = speechAvailable,
            onToggleListening = onToggleSpeechDictation,
            placeholder = "Dictate occasion (e.g. Date, Gym, College)...",
            applyLabel = "Set Lane",
            onApplyTranscript = onApplySpeechToMirrorQuery,
            onClearTranscript = onClearSpeechTranscript,
        )

        Spacer(modifier = Modifier.height(124.dp))
    }
}

@Composable
private fun MirrorFramingGauge(
    stillness: MirrorStillnessState,
    modifier: Modifier = Modifier,
) {
    val semantic = FitFolioThemeTokens.semantic
    val progress = stillness.progress.coerceIn(0f, 1f)
    val gaugeColor = if (stillness.shouldTriggerCapture || progress >= 1f) {
        semantic.scorePositiveContent
    } else if (stillness.isFullBodyVisible) {
        semantic.bronzeAccent
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }
    val holdLabel = if (stillness.isFullBodyVisible) {
        "FULL BODY · ${stillness.elapsedStillMs.coerceAtMost(stillness.requiredHoldMs)} / ${stillness.requiredHoldMs} MS"
    } else {
        "FRAMING · 0 / ${stillness.requiredHoldMs} MS"
    }

    Surface(
        shape = RoundedCornerShape(4.dp),
        color = semantic.studioCard,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        shadowElevation = 0.dp,
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = holdLabel,
                    style = FitFolioEditorialText.eyebrow,
                    color = gaugeColor,
                    modifier = Modifier.testTag("mirror_framing_status"),
                )
                Text(
                    text = "${(progress * 100f).roundToInt()}%",
                    style = FitFolioEditorialText.tabularSpec,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(2.dp)
                    .background(MaterialTheme.colorScheme.outlineVariant, RectangleShape)
                    .testTag("mirror_framing_gauge")
                    .semantics {
                        progressBarRangeInfo = ProgressBarRangeInfo(progress, 0f..1f)
                    },
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxHeight()
                        .fillMaxWidth(progress)
                        .background(gaugeColor, RectangleShape),
                )
            }
            Text(
                text = stillness.framingMessage,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun MirrorAnalyzingView(modifier: Modifier = Modifier) {
    val semantic = FitFolioThemeTokens.semantic
    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier = Modifier.size(width = 220.dp, height = 200.dp),
            contentAlignment = Alignment.Center,
        ) {
            AtelierShimmerSurface(
                cornerRadius = 4.dp,
                baseColor = semantic.cutoutStage,
                highlightColor = semantic.studioCard,
                borderColor = semantic.cutoutBorder,
                modifier = Modifier.fillMaxSize(),
            )
            AtelierScanVeil(
                cornerRadius = 4.dp,
                modifier = Modifier
                    .fillMaxSize()
                    .testTag("mirror_analyzing_scan_veil"),
            )
            AtelierPulseIndicator(size = 56.dp)
        }
        Spacer(modifier = Modifier.height(18.dp))
        Text(
            text = "Checking outfit compatibility...",
            style = MaterialTheme.typography.headlineMedium,
            textAlign = TextAlign.Center,
            modifier = Modifier.testTag("mirror_analyzing_indicator"),
        )
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = "Matching detected garments to your closet and evaluating single-piece swaps on-device.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun MirrorResultView(
    result: LiveMirrorCheckResult,
    selectedLane: OccasionLane,
    speechAvailable: Boolean,
    speechStatus: AtelierSpeechStatus,
    onSelectLane: (OccasionLane) -> Unit,
    onOpenGarmentDetail: (String) -> Unit,
    onResetMirrorCheck: () -> Unit,
    onToggleSpeechDictation: () -> Unit,
    onApplySpeechToMirrorQuery: (String) -> Unit,
    onClearSpeechTranscript: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val semantic = FitFolioThemeTokens.semantic
    val roundedScore = result.overallScore.roundToInt().coerceIn(0, 100)
    val scoreColor = when {
        roundedScore >= 82 -> semantic.scorePositiveContent
        roundedScore >= 65 -> semantic.bronzeAccent
        else -> MaterialTheme.colorScheme.error
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // 1. Overall compatibility score section
        Surface(
            shape = RoundedCornerShape(4.dp),
            color = semantic.studioCard,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            shadowElevation = 0.dp,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("mirror_result_score_section"),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "MIRROR CHECK · ${selectedLane.displayName.uppercase()}",
                        style = FitFolioEditorialText.eyebrow,
                        color = semantic.bronzeAccent,
                    )
                    Text(
                        text = if (result.isFullBodyFraming) "FULL BODY" else "PARTIAL FRAME",
                        style = FitFolioEditorialText.tabularSpec,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        EditorialRollingCounter(
                            value = roundedScore,
                            suffix = " / 100",
                            style = MaterialTheme.typography.displayMedium.copy(fontFeatureSettings = "tnum"),
                            color = scoreColor,
                            modifier = Modifier.testTag("mirror_overall_score"),
                        )
                        if (result.summary.isNotBlank()) {
                            Text(
                                text = result.summary,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    AtelierMatchScoreGauge(
                        scoreFraction = (result.overallScore / 100.0).toFloat().coerceIn(0f, 1f),
                        size = 48.dp,
                        strokeWidth = 3.5.dp,
                        activeColor = scoreColor,
                    )
                }

                HorizontalDivider(
                    thickness = 1.dp,
                    color = MaterialTheme.colorScheme.outlineVariant,
                )

                OccasionLaneSelector(
                    selectedLane = selectedLane,
                    onSelectLane = onSelectLane,
                )
            }
        }

        // 2. Detected pieces matched to closet (tabular ledger text — zero pills!)
        Surface(
            shape = RoundedCornerShape(4.dp),
            color = semantic.studioCard,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            shadowElevation = 0.dp,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("mirror_matched_pieces_section"),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = "DETECTED PIECES",
                    style = FitFolioEditorialText.eyebrow,
                    color = semantic.bronzeAccent,
                )
                if (result.matchedPieces.isEmpty()) {
                    Text(
                        text = "No outfit pieces matched automatically. Try brighter even lighting.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    result.matchedPieces.forEachIndexed { index, piece ->
                        MirrorMatchedPieceRow(
                            piece = piece,
                            onClick = piece.matchedGarmentId?.let { id -> { onOpenGarmentDetail(id) } },
                            showDivider = index < result.matchedPieces.lastIndex,
                        )
                    }
                }
            }
        }

        // 3. Single highest-impact swap suggestion
        result.swapSuggestion?.let { swap ->
            MirrorSwapSuggestionCard(
                swap = swap,
                onOpenGarmentDetail = onOpenGarmentDetail,
            )
        }

        // 4. Warnings (if any)
        if (result.warnings.isNotEmpty()) {
            Surface(
                shape = RoundedCornerShape(4.dp),
                color = MaterialTheme.colorScheme.errorContainer,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.35f)),
                shadowElevation = 0.dp,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("mirror_warnings_section"),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = "VETO & FIT NOTES",
                        style = FitFolioEditorialText.eyebrow,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                    )
                    result.warnings.forEachIndexed { idx, warning ->
                        Text(
                            text = warning,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                        )
                        if (idx < result.warnings.lastIndex) {
                            HorizontalDivider(
                                thickness = 1.dp,
                                color = MaterialTheme.colorScheme.onErrorContainer.copy(alpha = 0.2f),
                            )
                        }
                    }
                }
            }
        }

        AtelierSpeechInputBar(
            status = speechStatus,
            isAvailable = speechAvailable,
            onToggleListening = onToggleSpeechDictation,
            placeholder = "Dictate occasion (e.g. Date, Gym, College)...",
            applyLabel = "Set Lane",
            onApplyTranscript = onApplySpeechToMirrorQuery,
            onClearTranscript = onClearSpeechTranscript,
        )

        OutlinedButton(
            onClick = onResetMirrorCheck,
            shape = RoundedCornerShape(4.dp),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary),
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = 46.dp)
                .pressableScale()
                .testTag("mirror_reset_button"),
        ) {
            Icon(
                painter = painterResource(CoreUiR.drawable.ic_fitfolio_refresh),
                contentDescription = null,
                modifier = Modifier.size(16.dp),
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text("Check Another Outfit")
        }

        Spacer(modifier = Modifier.height(124.dp))
    }
}

@Composable
private fun MirrorMatchedPieceRow(
    piece: MirrorMatchedPiece,
    onClick: (() -> Unit)?,
    showDivider: Boolean,
) {
    val semantic = FitFolioThemeTokens.semantic
    val isClosetMatch = piece.matchedCloset || piece.cosineSimilarity >= CLOSET_MATCH_THRESHOLD
    val pct = (piece.cosineSimilarity.coerceIn(0f, 1f) * 100f).roundToInt()
    val matchText = when {
        isClosetMatch -> "$pct% CLOSET MATCH"
        piece.cosineSimilarity > 0f -> "$pct% SIMILARITY"
        else -> "UNMATCHED"
    }
    val pieceTitle = piece.matchedTitle?.takeIf { it.isNotBlank() }
        ?: "Detected ${piece.slot.displayName()}"

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .then(
                if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier,
            ),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = piece.slot.displayName().uppercase(),
                    style = FitFolioEditorialText.eyebrow,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = pieceTitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(modifier = Modifier.width(12.dp))
            Text(
                text = matchText,
                style = FitFolioEditorialText.tabularSpec.copy(fontWeight = FontWeight.SemiBold),
                color = if (isClosetMatch) {
                    semantic.scorePositiveContent
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                maxLines = 1,
            )
        }
        if (showDivider) {
            HorizontalDivider(
                thickness = 1.dp,
                color = MaterialTheme.colorScheme.outlineVariant,
            )
        }
    }
}

@Composable
private fun MirrorSwapSuggestionCard(
    swap: MirrorSwapSuggestion,
    onOpenGarmentDetail: (String) -> Unit,
) {
    val semantic = FitFolioThemeTokens.semantic
    val deltaText = formatSwapDelta(swap.scoreDelta)

    Surface(
        shape = RoundedCornerShape(4.dp),
        color = semantic.studioCard,
        border = BorderStroke(1.dp, semantic.bronzeAccent),
        shadowElevation = 0.dp,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("mirror_swap_suggestion_section"),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "HIGHEST-IMPACT SWAP",
                    style = FitFolioEditorialText.eyebrow,
                    color = semantic.bronzeAccent,
                )
                Text(
                    text = deltaText,
                    style = FitFolioEditorialText.tabularSpec.copy(fontWeight = FontWeight.SemiBold),
                    color = if (swap.scoreDelta >= 0.0) {
                        semantic.scorePositiveContent
                    } else {
                        MaterialTheme.colorScheme.error
                    },
                    modifier = Modifier.testTag("mirror_swap_delta"),
                )
            }

            EditorialLedgerRow(
                label = swap.slotToSwap.displayName(),
                value = swap.suggestedTitle,
                showBottomDivider = swap.reason.isNotBlank(),
            )

            if (swap.reason.isNotBlank()) {
                Text(
                    text = swap.reason,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            OutlinedButton(
                onClick = { onOpenGarmentDetail(swap.suggestedGarmentId) },
                shape = RoundedCornerShape(4.dp),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                modifier = Modifier
                    .defaultMinSize(minHeight = 40.dp)
                    .testTag("mirror_swap_view_piece_button"),
            ) {
                Text(
                    text = "View Suggested Piece",
                    style = FitFolioEditorialText.tabularSpec,
                )
            }
        }
    }
}

private fun formatSwapDelta(delta: Double): String {
    val sign = if (delta >= 0.0) "+" else ""
    return if (delta % 1.0 == 0.0) {
        "$sign${delta.roundToInt()} PTS"
    } else {
        String.format(Locale.US, "%s%.1f PTS", sign, delta)
    }
}
