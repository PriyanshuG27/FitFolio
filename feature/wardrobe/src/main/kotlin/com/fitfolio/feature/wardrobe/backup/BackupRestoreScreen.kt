package com.fitfolio.feature.wardrobe.backup

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.fitfolio.core.ui.R as CoreUiR
import com.fitfolio.core.ui.components.AtelierNoticeBanner
import com.fitfolio.core.ui.components.AtelierTopHeader
import com.fitfolio.core.ui.components.EditorialLedgerRow
import com.fitfolio.core.ui.components.EditorialSection
import com.fitfolio.core.ui.theme.AtelierLoadingIndicator
import com.fitfolio.core.ui.theme.FitFolioEditorialText
import com.fitfolio.core.ui.theme.FitFolioThemeTokens
import com.fitfolio.core.ui.theme.pressableScale

@Composable
fun BackupRestoreRoute(
    modifier: Modifier = Modifier,
    onBack: (() -> Unit)? = null,
    viewModel: BackupRestoreViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    val exportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/zip"),
    ) { uri ->
        if (uri != null) {
            viewModel.exportBackup(uri)
        }
    }

    val restorePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            viewModel.onRestoreFilePicked(uri)
        }
    }

    // Prevent leaving mid-atomic DB swap or ZIP write.
    BackHandler(enabled = uiState.isBusy) {}

    BackupRestoreScreen(
        uiState = uiState,
        modifier = modifier,
        onBackClick = onBack,
        onExportClick = {
            exportLauncher.launch(viewModel.suggestedBackupFilename())
        },
        onRestoreClick = {
            restorePickerLauncher.launch(arrayOf("application/zip"))
        },
        onDismissRestoreConfirm = viewModel::dismissRestoreConfirmation,
        onConfirmRestore = viewModel::confirmRestoreBackup,
        onDismissMessages = viewModel::dismissMessages,
    )
}

@Composable
fun BackupRestoreScreen(
    uiState: BackupRestoreUiState,
    onExportClick: () -> Unit,
    onRestoreClick: () -> Unit,
    onDismissRestoreConfirm: () -> Unit,
    onConfirmRestore: () -> Unit,
    onDismissMessages: () -> Unit,
    modifier: Modifier = Modifier,
    onBackClick: (() -> Unit)? = null,
) {
    val semantic = FitFolioThemeTokens.semantic

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            AtelierTopHeader(
                eyebrow = "LOCAL BACKUP",
                title = "Local Backup & Restore",
                onBackClick = onBackClick,
                backEnabled = !uiState.isBusy,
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
                onDismiss = onDismissMessages,
            )
            AtelierNoticeBanner(
                text = uiState.errorMessage,
                isError = true,
                onDismiss = onDismissMessages,
            )

            EditorialSection(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                containerColor = semantic.studioCard,
                showTopDivider = false,
                showBottomDivider = false,
                contentPadding = PaddingValues(horizontal = 18.dp, vertical = 18.dp),
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Surface(
                            shape = CircleShape,
                            color = semantic.cutoutStage,
                            border = BorderStroke(1.dp, semantic.cutoutBorder),
                            shadowElevation = 0.dp,
                            modifier = Modifier.size(44.dp),
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    painter = painterResource(CoreUiR.drawable.ic_fitfolio_backup),
                                    contentDescription = null,
                                    tint = semantic.bronzeAccent,
                                    modifier = Modifier.size(22.dp),
                                )
                            }
                        }
                        Column {
                            Text(
                                text = "LOCAL STORAGE",
                                style = FitFolioEditorialText.eyebrow,
                                color = semantic.bronzeAccent,
                            )
                            Text(
                                text = "Device-Only Archive",
                                style = MaterialTheme.typography.titleMedium,
                            )
                        }
                    }
                    Text(
                        text = "Cloud auto-backup is disabled so garment photos, wear history, and pair preferences stay in app storage. Export a local ZIP copy anytime.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    EditorialLedgerRow(
                        label = "CLOSET SNAPSHOT",
                        value = "${uiState.garmentCount} garments · ${uiState.totalLoggedWears} logged wears",
                        showBottomDivider = false,
                    )
                }
            }

            EditorialSection(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                containerColor = semantic.studioCard,
                showTopDivider = false,
                showBottomDivider = false,
                contentPadding = PaddingValues(horizontal = 18.dp, vertical = 18.dp),
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        text = "Export Closet ZIP",
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Text(
                        text = "Creates a verified snapshot of your wardrobe database, pair logs, and WebP cutouts using Android's system file picker.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Button(
                        onClick = onExportClick,
                        enabled = !uiState.isBusy,
                        shape = RoundedCornerShape(14.dp),
                        elevation = ButtonDefaults.buttonElevation(
                            defaultElevation = 1.dp,
                            pressedElevation = 0.dp,
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 48.dp)
                            .pressableScale(enabled = !uiState.isBusy),
                    ) {
                        if (uiState.isExporting) {
                            AtelierLoadingIndicator(
                                modifier = Modifier.size(20.dp),
                                color = MaterialTheme.colorScheme.onPrimary,
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Exporting ZIP...")
                        } else {
                            Text("Export Local Backup (.zip)")
                        }
                    }
                }
            }

            EditorialSection(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                containerColor = semantic.studioCard,
                showTopDivider = false,
                showBottomDivider = false,
                contentPadding = PaddingValues(horizontal = 18.dp, vertical = 18.dp),
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        text = "Restore From ZIP",
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Text(
                        text = "Every backup archive is staged locally and checked for SHA-256 checksums and database integrity before replacing your current closet.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    OutlinedButton(
                        onClick = onRestoreClick,
                        enabled = !uiState.isBusy,
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.7f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 48.dp)
                            .pressableScale(enabled = !uiState.isBusy),
                    ) {
                        if (uiState.isRestoring) {
                            AtelierLoadingIndicator(
                                modifier = Modifier.size(20.dp),
                                color = LocalContentColor.current,
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Verifying & Restoring...")
                        } else {
                            Text("Choose Backup ZIP to Restore")
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))
        }
    }

    if (uiState.pendingRestoreUri != null) {
        AlertDialog(
            onDismissRequest = onDismissRestoreConfirm,
            shape = MaterialTheme.shapes.large,
            containerColor = MaterialTheme.colorScheme.background,
            title = {
                Text(
                    text = "Replace current wardrobe?",
                    style = MaterialTheme.typography.headlineMedium,
                )
            },
            text = {
                Text(
                    "Restoring this ZIP backup will verify its checksums and replace your current garments, cutouts, wear logs, and pair preferences.",
                )
            },
            confirmButton = {
                Button(
                    onClick = onConfirmRestore,
                    shape = RoundedCornerShape(14.dp),
                    elevation = ButtonDefaults.buttonElevation(
                        defaultElevation = 1.dp,
                        pressedElevation = 0.dp,
                    ),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError,
                    ),
                ) {
                    Text("Replace & Restore")
                }
            },
            dismissButton = {
                TextButton(onClick = onDismissRestoreConfirm) {
                    Text("Cancel")
                }
            },
        )
    }
}
