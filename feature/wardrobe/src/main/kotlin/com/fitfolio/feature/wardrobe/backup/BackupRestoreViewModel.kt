package com.fitfolio.feature.wardrobe.backup

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.fitfolio.core.database.backup.BackupSecurityException
import com.fitfolio.core.database.backup.BackupValidationException
import com.fitfolio.core.database.repository.WardrobeRepository
import com.fitfolio.feature.wardrobe.di.BackupStreamGateway
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import javax.inject.Inject

data class BackupRestoreUiState(
    val garmentCount: Int = 0,
    val totalLoggedWears: Int = 0,
    val isExporting: Boolean = false,
    val isRestoring: Boolean = false,
    val pendingRestoreUri: Uri? = null,
    val statusMessage: String? = null,
    val errorMessage: String? = null,
) {
    val isBusy: Boolean
        get() = isExporting || isRestoring
}

private data class BackupOperationState(
    val isExporting: Boolean = false,
    val isRestoring: Boolean = false,
    val pendingRestoreUri: Uri? = null,
    val statusMessage: String? = null,
    val errorMessage: String? = null,
)

@HiltViewModel
class BackupRestoreViewModel internal constructor(
    private val repository: WardrobeRepository,
    private val backupGateway: BackupStreamGateway,
    private val clockMs: () -> Long,
) : ViewModel() {

    @Inject
    constructor(
        repository: WardrobeRepository,
        backupGateway: BackupStreamGateway,
    ) : this(
        repository = repository,
        backupGateway = backupGateway,
        clockMs = System::currentTimeMillis,
    )

    private val opState = MutableStateFlow(BackupOperationState())

    val uiState: StateFlow<BackupRestoreUiState> = combine(
        repository.observeGarments(),
        repository.observeTotalWoreCount(),
        opState,
    ) { garments, woreCount, op ->
        BackupRestoreUiState(
            garmentCount = garments.size,
            totalLoggedWears = woreCount,
            isExporting = op.isExporting,
            isRestoring = op.isRestoring,
            pendingRestoreUri = op.pendingRestoreUri,
            statusMessage = op.statusMessage,
            errorMessage = op.errorMessage,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = BackupRestoreUiState(),
    )

    fun suggestedBackupFilename(): String {
        val formatter = SimpleDateFormat("yyyyMMdd", Locale.US)
        return "fitfolio_backup_${formatter.format(Date(clockMs()))}.zip"
    }

    fun exportBackup(destinationUri: Uri) {
        val current = opState.value
        if (current.isExporting || current.isRestoring) return

        opState.update {
            it.copy(
                isExporting = true,
                statusMessage = null,
                errorMessage = null,
            )
        }

        viewModelScope.launch {
            try {
                val result = backupGateway.exportToUri(
                    destinationUri = destinationUri,
                    nowEpochMs = clockMs(),
                )
                opState.update {
                    it.copy(
                        isExporting = false,
                        statusMessage = "Exported local backup (${result.cutoutCount} cutout${if (result.cutoutCount == 1) "" else "s"}).",
                    )
                }
            } catch (error: Throwable) {
                opState.update {
                    it.copy(
                        isExporting = false,
                        errorMessage = mapSafeError(error, isRestore = false),
                    )
                }
            }
        }
    }

    fun onRestoreFilePicked(sourceUri: Uri) {
        val current = opState.value
        if (current.isExporting || current.isRestoring) return
        opState.update {
            it.copy(
                pendingRestoreUri = sourceUri,
                statusMessage = null,
                errorMessage = null,
            )
        }
    }

    fun dismissRestoreConfirmation() {
        opState.update { it.copy(pendingRestoreUri = null) }
    }

    fun confirmRestoreBackup() {
        val current = opState.value
        val uri = current.pendingRestoreUri ?: return
        if (current.isExporting || current.isRestoring) return

        opState.update {
            it.copy(
                pendingRestoreUri = null,
                isRestoring = true,
                statusMessage = null,
                errorMessage = null,
            )
        }

        viewModelScope.launch {
            try {
                val result = backupGateway.restoreFromUri(uri)
                opState.update {
                    it.copy(
                        isRestoring = false,
                        statusMessage = "Backup restored (${result.restoredCutouts} cutout${if (result.restoredCutouts == 1) "" else "s"}).",
                    )
                }
            } catch (error: Throwable) {
                opState.update {
                    it.copy(
                        isRestoring = false,
                        errorMessage = mapSafeError(error, isRestore = true),
                    )
                }
            }
        }
    }

    fun dismissMessages() {
        opState.update { it.copy(statusMessage = null, errorMessage = null) }
    }

    internal companion object {
        fun mapSafeError(error: Throwable, isRestore: Boolean): String = when {
            isRestore && error is BackupSecurityException ->
                "Restore blocked because the selected archive failed security checks."
            isRestore && error is BackupValidationException ->
                "Selected backup archive is invalid, incomplete, or uses an unsupported format."
            isRestore ->
                "Could not restore backup. Make sure you chose a valid FitFolio ZIP archive."
            else ->
                "Could not export backup. Please check available storage and try again."
        }
    }
}
