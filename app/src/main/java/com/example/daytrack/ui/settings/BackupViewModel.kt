package com.example.daytrack.ui.settings

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.daytrack.backup.BackupException
import com.example.daytrack.backup.BackupManager
import com.example.daytrack.backup.PreparedRestore
import com.example.daytrack.backup.WeeklyBackupWorker
import com.example.daytrack.backup.formatBytes
import com.example.daytrack.data.SettingsStore
import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** What the Backup and Restore parts of Settings show. */
data class BackupUiState(
    /** Something is running: "Backing up..." with [progress] 0..1, or "Restoring...". Null when idle. */
    val busy: String? = null,
    val progress: Float = 0f,
    /** The result of the last action, for example "Backup saved (4.2 MB)." */
    val message: String? = null,
    /** A backup that was unpacked and checked and now waits for "Restore" to be confirmed. */
    val pending: PreparedRestore? = null,
)

class BackupViewModel(
    private val backupManager: BackupManager,
    private val store: SettingsStore,
    private val appContext: Context,
) : ViewModel() {

    private val _state = MutableStateFlow(BackupUiState())
    val state: StateFlow<BackupUiState> = _state.asStateFlow()

    /** Saves a backup ZIP to [uri] (from the system "create document" picker). */
    fun export(uri: Uri) {
        if (_state.value.busy != null) return
        _state.update { it.copy(busy = "Backing up...", progress = 0f, message = null) }
        viewModelScope.launch {
            val result = try {
                val bytes = backupManager.exportTo(uri) { done, total ->
                    _state.update { s -> s.copy(progress = if (total == 0) 0f else done.toFloat() / total) }
                }
                "Backup saved (${formatBytes(bytes)})."
            } catch (e: BackupException) {
                e.message ?: "The backup failed."
            } catch (e: Exception) {
                "The backup failed: ${e.message}"
            }
            _state.update { it.copy(busy = null, message = result) }
        }
    }

    /** Unpacks and checks the ZIP at [uri]; on success [BackupUiState.pending] is set and the screen asks to confirm. */
    fun prepareRestore(uri: Uri) {
        if (_state.value.busy != null) return
        _state.update { it.copy(busy = "Checking the backup...", progress = 0f, message = null) }
        viewModelScope.launch {
            try {
                val prepared = backupManager.prepareRestore(uri)
                _state.update { it.copy(busy = null, pending = prepared) }
            } catch (e: BackupException) {
                _state.update { it.copy(busy = null, message = e.message ?: "That backup cannot be used.") }
            } catch (e: Exception) {
                _state.update { it.copy(busy = null, message = "That backup cannot be used: ${e.message}") }
            }
        }
    }

    fun cancelRestore() {
        val pending = _state.value.pending ?: return
        _state.update { it.copy(pending = null) }
        viewModelScope.launch { backupManager.discard(pending) }
    }

    /** Replaces all data with the checked backup and restarts the app. */
    fun confirmRestore() {
        val pending = _state.value.pending ?: return
        _state.update { it.copy(pending = null, busy = "Restoring...", progress = 0f) }
        viewModelScope.launch {
            try {
                backupManager.applyRestore(pending)
            } catch (e: BackupException) {
                _state.update { it.copy(busy = null, message = e.message) }
            } catch (e: Exception) {
                _state.update { it.copy(busy = null, message = "The restore failed: ${e.message}") }
            }
        }
    }

    fun clearMessage() = _state.update { it.copy(message = null) }

    fun setAutoBackup(enabled: Boolean) {
        viewModelScope.launch {
            store.setAutoBackupEnabled(enabled)
            WeeklyBackupWorker.sync(appContext, enabled)
            if (enabled) WeeklyBackupWorker.runNow(appContext) // the first backup right away, then every week
        }
    }

    /**
     * Remembers the folder for the weekly backup and turns the weekly backup on.
     * The caller has already taken the permanent permission for it.
     */
    fun setAutoBackupFolder(uri: Uri) {
        viewModelScope.launch {
            store.setAutoBackupFolder(uri.toString())
            store.setAutoBackupEnabled(true)
            WeeklyBackupWorker.sync(appContext, true)
            WeeklyBackupWorker.runNow(appContext)
        }
    }

    fun setAppLock(enabled: Boolean) {
        viewModelScope.launch { store.setAppLockEnabled(enabled) }
    }

    fun setAppLockTimeout(minutes: Int) {
        viewModelScope.launch { store.setAppLockTimeoutMinutes(minutes) }
    }
}
