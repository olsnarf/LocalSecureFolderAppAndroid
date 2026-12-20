package com.example.ui.viewmodel

import android.app.Application
import android.graphics.Bitmap
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.local.VaultDatabase
import com.example.data.local.VaultFolderEntity
import com.example.data.local.VaultItemEntity
import com.example.data.local.VaultMediaType
import com.example.data.repository.VaultRepository
import com.example.data.security.PinAuthManager
import com.example.data.security.PinVerifyResult
import com.example.data.security.RecoveryVerifyResult
import com.example.data.security.RemoveOriginalsMode
import com.example.data.security.VaultCryptoManager
import com.example.data.security.VaultPreferences
import com.example.data.security.VaultSecurityPrefs
import com.example.ui.theme.ThemeMode
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File

sealed interface AuthStage {
    data object Loading : AuthStage
    data object Welcome : AuthStage
    data class CreatePin(val isChangeFlow: Boolean = false) : AuthStage
    data class ConfirmPin(val firstPin: String, val isChangeFlow: Boolean = false) : AuthStage
    data class ShowRecoveryCode(val code: String, val isRegenerated: Boolean = false) : AuthStage
    data object Locked : AuthStage
    data object ForgotPin : AuthStage
    data object Unlocked : AuthStage
}

enum class VaultTab { VAULT, FOLDERS, SETTINGS }

enum class MediaFilter { ALL, PHOTOS, VIDEOS, FAVORITES }

enum class MediaSort { NEWEST, OLDEST, NAME, SIZE }

data class ImportProgress(val current: Int, val total: Int)

data class StorageStats(
    val photoCount: Int = 0,
    val videoCount: Int = 0,
    val photoBytes: Long = 0L,
    val videoBytes: Long = 0L
) {
    val totalCount: Int get() = photoCount + videoCount
    val totalBytes: Long get() = photoBytes + videoBytes
}

sealed interface VaultEvent {
    data class ShowSnackbar(val message: String) : VaultEvent
    data object TriggerBiometric : VaultEvent
    data object PinMismatchHaptic : VaultEvent
    data class LaunchMediaStoreDeleteRequest(val uris: List<Uri>) : VaultEvent
}

data class VaultUiState(
    val authStage: AuthStage = AuthStage.Loading,
    val prefs: VaultSecurityPrefs = VaultSecurityPrefs(),
    val selectedPinLength: Int = 4,
    val pinInput: String = "",
    val pinError: String? = null,
    val pinErrorTick: Int = 0,
    val lockoutRemainingSeconds: Long = 0L,
    val isBiometricAvailable: Boolean = false,
    val recoveryError: String? = null,
    val activeTab: VaultTab = VaultTab.VAULT,
    val activeFolderId: Long? = null, // null = All Media
    val activeFilter: MediaFilter = MediaFilter.ALL,
    val sortOrder: MediaSort = MediaSort.NEWEST,
    val allItems: List<VaultItemEntity> = emptyList(),
    val filteredItems: List<VaultItemEntity> = emptyList(),
    val folders: List<VaultFolderEntity> = emptyList(),
    val folderCounts: Map<Long, Int> = emptyMap(),
    val favoriteCount: Int = 0,
    val storageStats: StorageStats = StorageStats(),
    val selectedIds: Set<Long> = emptySet(),
    val viewerItemId: Long? = null,
    val importProgress: ImportProgress? = null,
    val pendingExportItem: VaultItemEntity? = null,
    val pendingOriginalRemovalUris: List<Uri> = emptyList()
) {
    val isSelectionMode: Boolean get() = selectedIds.isNotEmpty()
    val activeFolderName: String?
        get() = activeFolderId?.let { id -> folders.firstOrNull { it.id == id }?.name }
}

class VaultViewModel(application: Application) : AndroidViewModel(application) {

    private val preferences = VaultPreferences(application)
    private val pinAuthManager = PinAuthManager(preferences)
    private val cryptoManager = VaultCryptoManager(application)
    private val database = VaultDatabase.getInstance(application)
    val repository = VaultRepository(application, database.vaultDao(), cryptoManager)

    private val _uiState = MutableStateFlow(VaultUiState())
    val uiState: StateFlow<VaultUiState> = _uiState.asStateFlow()

    private val _events = MutableSharedFlow<VaultEvent>(extraBufferCapacity = 8)
    val events: SharedFlow<VaultEvent> = _events.asSharedFlow()

    private var lockoutTimerJob: Job? = null
    private var isExternalPickerActive: Boolean = false
    private var backgroundTimestampMs: Long = 0L
    private var initializedAuth: Boolean = false
    private var lastBatchDeletedDirectly: Int = 0
    private var lastBatchMediaStoreCount: Int = 0
    private var lastBatchUnsupportedCount: Int = 0

    private val activeFolderFlow = MutableStateFlow<Long?>(null)
    private val activeFilterFlow = MutableStateFlow(MediaFilter.ALL)
    private val sortOrderFlow = MutableStateFlow(MediaSort.NEWEST)

    init {
        viewModelScope.launch {
            repository.ensureDefaultFolders()
            cryptoManager.clearPlaybackCache()
        }

        val biometricSupported = pinAuthManager.isBiometricAvailable(application)
        _uiState.update { it.copy(isBiometricAvailable = biometricSupported) }

        viewModelScope.launch {
            preferences.prefsFlow.collect { prefs ->
                _uiState.update { current ->
                    val nextStage = if (!initializedAuth) {
                        initializedAuth = true
                        if (prefs.isPinConfigured) AuthStage.Locked else AuthStage.Welcome
                    } else {
                        current.authStage
                    }
                    current.copy(
                        prefs = prefs,
                        authStage = nextStage
                    )
                }
                checkAndStartLockoutTicker(prefs.lockoutUntilEpochMs)
            }
        }

        viewModelScope.launch {
            combine(
                repository.allItems,
                repository.allFolders,
                activeFolderFlow,
                activeFilterFlow,
                sortOrderFlow
            ) { items, folders, folderId, filter, sort ->
                val counts = items.groupingBy { it.folderId ?: -1L }.eachCount()
                    .filterKeys { it != -1L }
                val favCount = items.count { it.isFavorite }

                var photoCount = 0
                var videoCount = 0
                var photoBytes = 0L
                var videoBytes = 0L
                items.forEach { item ->
                    if (item.mediaType == VaultMediaType.PHOTO) {
                        photoCount++
                        photoBytes += item.fileSizeBytes
                    } else {
                        videoCount++
                        videoBytes += item.fileSizeBytes
                    }
                }

                val filtered = items
                    .asSequence()
                    .filter { item -> folderId == null || item.folderId == folderId }
                    .filter { item ->
                        when (filter) {
                            MediaFilter.ALL -> true
                            MediaFilter.PHOTOS -> item.mediaType == VaultMediaType.PHOTO
                            MediaFilter.VIDEOS -> item.mediaType == VaultMediaType.VIDEO
                            MediaFilter.FAVORITES -> item.isFavorite
                        }
                    }
                    .toList()
                    .let { list ->
                        when (sort) {
                            MediaSort.NEWEST -> list.sortedByDescending { it.addedAt }
                            MediaSort.OLDEST -> list.sortedBy { it.addedAt }
                            MediaSort.NAME -> list.sortedBy { it.displayName.lowercase() }
                            MediaSort.SIZE -> list.sortedByDescending { it.fileSizeBytes }
                        }
                    }

                Triple(
                    Triple(items, folders, filtered),
                    Triple(counts, favCount, StorageStats(photoCount, videoCount, photoBytes, videoBytes)),
                    Triple(folderId, filter, sort)
                )
            }.collect { (lists, metrics, controls) ->
                val (items, folders, filtered) = lists
                val (counts, favCount, stats) = metrics
                val (folderId, filter, sort) = controls
                val validIds = items.mapTo(mutableSetOf()) { it.id }

                _uiState.update { state ->
                    state.copy(
                        allItems = items,
                        folders = folders,
                        filteredItems = filtered,
                        folderCounts = counts,
                        favoriteCount = favCount,
                        storageStats = stats,
                        activeFolderId = folderId,
                        activeFilter = filter,
                        sortOrder = sort,
                        selectedIds = state.selectedIds.intersect(validIds),
                        viewerItemId = state.viewerItemId?.takeIf { it in validIds }
                    )
                }
            }
        }
    }

    private fun checkAndStartLockoutTicker(lockoutUntilMs: Long) {
        val now = System.currentTimeMillis()
        if (lockoutUntilMs <= now) {
            lockoutTimerJob?.cancel()
            _uiState.update { it.copy(lockoutRemainingSeconds = 0L) }
            return
        }
        lockoutTimerJob?.cancel()
        lockoutTimerJob = viewModelScope.launch {
            while (true) {
                val remaining = ((lockoutUntilMs - System.currentTimeMillis()) + 999L) / 1000L
                if (remaining <= 0L) {
                    _uiState.update { it.copy(lockoutRemainingSeconds = 0L, pinError = null) }
                    break
                }
                _uiState.update { it.copy(lockoutRemainingSeconds = remaining) }
                delay(500L)
            }
        }
    }

    fun selectPinLength(length: Int) {
        _uiState.update { it.copy(selectedPinLength = if (length == 6) 6 else 4, pinInput = "", pinError = null) }
    }

    fun startPinSetup() {
        _uiState.update {
            it.copy(
                authStage = AuthStage.CreatePin(isChangeFlow = false),
                pinInput = "",
                pinError = null
            )
        }
    }

    fun startChangePin() {
        _uiState.update {
            it.copy(
                authStage = AuthStage.CreatePin(isChangeFlow = true),
                selectedPinLength = it.prefs.pinLength,
                pinInput = "",
                pinError = null
            )
        }
    }

    fun cancelPinChangeOrBack() {
        val stage = _uiState.value.authStage
        when (stage) {
            is AuthStage.CreatePin -> {
                _uiState.update {
                    it.copy(
                        authStage = if (stage.isChangeFlow) AuthStage.Unlocked else AuthStage.Welcome,
                        pinInput = "",
                        pinError = null
                    )
                }
            }
            is AuthStage.ConfirmPin -> {
                _uiState.update {
                    it.copy(
                        authStage = AuthStage.CreatePin(isChangeFlow = stage.isChangeFlow),
                        pinInput = "",
                        pinError = null
                    )
                }
            }
            is AuthStage.ForgotPin -> {
                _uiState.update {
                    it.copy(
                        authStage = AuthStage.Locked,
                        recoveryError = null,
                        pinInput = "",
                        pinError = null
                    )
                }
            }
            else -> Unit
        }
    }

    fun onPinDigitPressed(digit: String) {
        val state = _uiState.value
        if (state.authStage == AuthStage.Locked && state.lockoutRemainingSeconds > 0L) return

        val requiredLen = when (state.authStage) {
            AuthStage.Locked -> state.prefs.pinLength
            is AuthStage.CreatePin, is AuthStage.ConfirmPin -> state.selectedPinLength
            else -> return
        }
        if (state.pinInput.length >= requiredLen) return

        val updated = state.pinInput + digit
        _uiState.update { it.copy(pinInput = updated, pinError = null) }

        if (updated.length == requiredLen) {
            handleCompletedPin(updated, state.authStage)
        }
    }

    fun onPinBackspace() {
        _uiState.update { state ->
            if (state.pinInput.isEmpty()) state
            else state.copy(pinInput = state.pinInput.dropLast(1), pinError = null)
        }
    }

    private fun handleCompletedPin(pin: String, stage: AuthStage) {
        when (stage) {
            is AuthStage.CreatePin -> {
                _uiState.update {
                    it.copy(
                        authStage = AuthStage.ConfirmPin(firstPin = pin, isChangeFlow = stage.isChangeFlow),
                        pinInput = "",
                        pinError = null
                    )
                }
            }
            is AuthStage.ConfirmPin -> {
                if (pin != stage.firstPin) {
                    _events.tryEmit(VaultEvent.PinMismatchHaptic)
                    _uiState.update {
                        it.copy(
                            pinInput = "",
                            pinError = "PINs do not match. Try again.",
                            pinErrorTick = it.pinErrorTick + 1
                        )
                    }
                    return
                }
                viewModelScope.launch {
                    pinAuthManager.setPin(pin)
                    if (stage.isChangeFlow) {
                        _uiState.update {
                            it.copy(
                                authStage = AuthStage.Unlocked,
                                pinInput = "",
                                pinError = null
                            )
                        }
                        _events.emit(VaultEvent.ShowSnackbar("Vault PIN updated successfully."))
                    } else {
                        val code = pinAuthManager.generateAndSaveRecoveryCode()
                        _uiState.update {
                            it.copy(
                                authStage = AuthStage.ShowRecoveryCode(code = code, isRegenerated = false),
                                pinInput = "",
                                pinError = null
                            )
                        }
                    }
                }
            }
            AuthStage.Locked -> {
                viewModelScope.launch {
                    when (val result = pinAuthManager.verifyPin(pin)) {
                        PinVerifyResult.Success -> {
                            _uiState.update {
                                it.copy(
                                    authStage = AuthStage.Unlocked,
                                    pinInput = "",
                                    pinError = null,
                                    lockoutRemainingSeconds = 0L
                                )
                            }
                        }
                        is PinVerifyResult.WrongPin -> {
                            _events.emit(VaultEvent.PinMismatchHaptic)
                            _uiState.update {
                                it.copy(
                                    pinInput = "",
                                    pinError = "Incorrect PIN. ${result.attemptsRemainingBeforeCooldown} attempts left before cooldown.",
                                    pinErrorTick = it.pinErrorTick + 1
                                )
                            }
                        }
                        is PinVerifyResult.LockedOut -> {
                            _events.emit(VaultEvent.PinMismatchHaptic)
                            _uiState.update {
                                it.copy(
                                    pinInput = "",
                                    pinError = null,
                                    lockoutRemainingSeconds = result.remainingSeconds,
                                    pinErrorTick = it.pinErrorTick + 1
                                )
                            }
                        }
                    }
                }
            }
            else -> Unit
        }
    }

    fun finishRecoveryCodeAcknowledgement() {
        _uiState.update {
            it.copy(authStage = AuthStage.Unlocked, pinInput = "", pinError = null)
        }
    }

    fun regenerateRecoveryCode() {
        viewModelScope.launch {
            val newCode = pinAuthManager.generateAndSaveRecoveryCode()
            _uiState.update {
                it.copy(authStage = AuthStage.ShowRecoveryCode(code = newCode, isRegenerated = true))
            }
        }
    }

    fun openForgotPin() {
        _uiState.update { it.copy(authStage = AuthStage.ForgotPin, recoveryError = null) }
    }

    fun verifyRecoveryCodeAndReset(input: String) {
        viewModelScope.launch {
            when (val result = pinAuthManager.verifyRecoveryCode(input)) {
                RecoveryVerifyResult.Success -> {
                    _uiState.update {
                        it.copy(
                            authStage = AuthStage.CreatePin(isChangeFlow = false),
                            selectedPinLength = it.prefs.pinLength,
                            pinInput = "",
                            pinError = null,
                            recoveryError = null,
                            lockoutRemainingSeconds = 0L
                        )
                    }
                }
                is RecoveryVerifyResult.InvalidCode -> {
                    _events.emit(VaultEvent.PinMismatchHaptic)
                    _uiState.update {
                        it.copy(
                            recoveryError = "Invalid recovery code. ${result.attemptsRemainingBeforeCooldown} attempts left before cooldown."
                        )
                    }
                }
                is RecoveryVerifyResult.LockedOut -> {
                    _events.emit(VaultEvent.PinMismatchHaptic)
                    _uiState.update {
                        it.copy(
                            recoveryError = null,
                            lockoutRemainingSeconds = result.remainingSeconds
                        )
                    }
                }
            }
        }
    }

    fun onBiometricSuccess() {
        viewModelScope.launch {
            preferences.resetFailedAttempts()
            _uiState.update {
                it.copy(
                    authStage = AuthStage.Unlocked,
                    pinInput = "",
                    pinError = null,
                    lockoutRemainingSeconds = 0L
                )
            }
        }
    }

    fun requestBiometricPrompt() {
        if (_uiState.value.isBiometricAvailable && _uiState.value.prefs.biometricEnabled) {
            _events.tryEmit(VaultEvent.TriggerBiometric)
        }
    }

    fun lockVaultNow() {
        repository.scrubCaches()
        _uiState.update {
            it.copy(
                authStage = if (it.prefs.isPinConfigured) AuthStage.Locked else AuthStage.Welcome,
                pinInput = "",
                pinError = null,
                selectedIds = emptySet(),
                viewerItemId = null
            )
        }
    }

    fun markExternalPickerLaunched() {
        isExternalPickerActive = true
    }

    fun markExternalPickerFinished() {
        isExternalPickerActive = false
        backgroundTimestampMs = 0L
    }

    fun onAppStopped() {
        if (isExternalPickerActive) return
        val stage = _uiState.value.authStage
        if (stage == AuthStage.Unlocked || stage is AuthStage.CreatePin || stage is AuthStage.ConfirmPin || stage is AuthStage.ShowRecoveryCode) {
            backgroundTimestampMs = System.currentTimeMillis()
            repository.scrubPlaybackCacheOnly()
            if (_uiState.value.prefs.autoLockDelayMs == 0L && _uiState.value.prefs.isPinConfigured) {
                lockVaultNow()
            }
        }
    }

    fun onAppStarted() {
        val bioAvailable = pinAuthManager.isBiometricAvailable(getApplication())
        _uiState.update { it.copy(isBiometricAvailable = bioAvailable) }

        if (isExternalPickerActive) {
            // Reset conservatively after returning from picker
            isExternalPickerActive = false
            return
        }
        val state = _uiState.value
        if (state.authStage == AuthStage.Unlocked && state.prefs.isPinConfigured && backgroundTimestampMs > 0L) {
            val elapsed = System.currentTimeMillis() - backgroundTimestampMs
            backgroundTimestampMs = 0L
            if (elapsed >= state.prefs.autoLockDelayMs) {
                lockVaultNow()
            }
        }
    }

    // Navigation & Filtering
    fun selectTab(tab: VaultTab) {
        _uiState.update {
            it.copy(activeTab = tab, selectedIds = emptySet())
        }
    }

    fun openFolder(folderId: Long?) {
        activeFolderFlow.value = folderId
        _uiState.update {
            it.copy(activeTab = VaultTab.VAULT, selectedIds = emptySet())
        }
    }

    fun setFilter(filter: MediaFilter) {
        activeFilterFlow.value = filter
    }

    fun setSortOrder(sort: MediaSort) {
        sortOrderFlow.value = sort
    }

    // Selection Mode
    fun toggleItemSelection(itemId: Long) {
        _uiState.update { state ->
            val next = if (itemId in state.selectedIds) {
                state.selectedIds - itemId
            } else {
                state.selectedIds + itemId
            }
            state.copy(selectedIds = next)
        }
    }

    fun selectAllVisible() {
        _uiState.update { state ->
            state.copy(selectedIds = state.filteredItems.mapTo(mutableSetOf()) { it.id })
        }
    }

    fun clearSelection() {
        _uiState.update { it.copy(selectedIds = emptySet()) }
    }

    // Viewer
    fun openViewer(itemId: Long) {
        _uiState.update { it.copy(viewerItemId = itemId) }
    }

    fun closeViewer() {
        repository.scrubPlaybackCacheOnly()
        _uiState.update { it.copy(viewerItemId = null) }
    }

    // Import & Export
    fun importMedia(uris: List<Uri>, allowRemoveOriginals: Boolean = false) {
        isExternalPickerActive = false
        if (uris.isEmpty()) return
        val folderId = activeFolderFlow.value
        val mode = _uiState.value.prefs.removeOriginalsMode
        viewModelScope.launch {
            _uiState.update { it.copy(importProgress = ImportProgress(1, uris.size)) }
            val summary = repository.importMediaUris(uris, folderId) { current, total ->
                _uiState.update { it.copy(importProgress = ImportProgress(current, total)) }
            }
            _uiState.update { it.copy(importProgress = null) }

            if (summary.importedCount == 0) {
                _events.emit(VaultEvent.ShowSnackbar("Could not import selected media."))
                return@launch
            }

            if (allowRemoveOriginals && mode != RemoveOriginalsMode.NEVER && summary.importedSourceUris.isNotEmpty()) {
                if (mode == RemoveOriginalsMode.ALWAYS) {
                    executeOriginalRemoval(summary.importedSourceUris, summary.importedCount, summary.failedCount)
                } else {
                    _uiState.update {
                        it.copy(pendingOriginalRemovalUris = summary.importedSourceUris)
                    }
                    if (summary.failedCount > 0) {
                        _events.emit(
                            VaultEvent.ShowSnackbar(
                                "Encrypted ${summary.importedCount} item(s), ${summary.failedCount} failed (failed items won't be removed)."
                            )
                        )
                    }
                }
            } else {
                val msg = when {
                    summary.failedCount > 0 ->
                        "Encrypted ${summary.importedCount} item(s), ${summary.failedCount} failed."
                    allowRemoveOriginals ->
                        "Encrypted ${summary.importedCount} item(s). Originals kept."
                    else ->
                        "Encrypted ${summary.importedCount} copy(ies). Originals remain in Gallery."
                }
                _events.emit(VaultEvent.ShowSnackbar(msg))
            }
        }
    }

    fun dismissRemovePendingOriginals() {
        val count = _uiState.value.pendingOriginalRemovalUris.size
        _uiState.update { it.copy(pendingOriginalRemovalUris = emptyList()) }
        if (count > 0) {
            _events.tryEmit(VaultEvent.ShowSnackbar("Encrypted $count item(s). Originals kept on device."))
        }
    }

    fun confirmRemovePendingOriginals() {
        val uris = _uiState.value.pendingOriginalRemovalUris
        _uiState.update { it.copy(pendingOriginalRemovalUris = emptyList()) }
        if (uris.isEmpty()) return
        viewModelScope.launch {
            executeOriginalRemoval(uris, importedCount = uris.size, failedCount = 0)
        }
    }

    private suspend fun executeOriginalRemoval(
        uris: List<Uri>,
        importedCount: Int,
        failedCount: Int
    ) {
        val result = repository.removeOriginalUris(uris)
        if (result.pendingMediaStoreDeleteUris.isNotEmpty()) {
            lastBatchDeletedDirectly = result.deletedDirectlyCount
            lastBatchMediaStoreCount = result.pendingMediaStoreDeleteUris.size
            lastBatchUnsupportedCount = result.unsupportedCount
            markExternalPickerLaunched()
            _events.emit(VaultEvent.LaunchMediaStoreDeleteRequest(result.pendingMediaStoreDeleteUris))
        } else {
            val parts = mutableListOf<String>()
            parts.add("Encrypted $importedCount item(s)")
            if (result.deletedDirectlyCount > 0) {
                parts.add("removed ${result.deletedDirectlyCount} original(s)")
            }
            if (result.unsupportedCount > 0) {
                parts.add("${result.unsupportedCount} read-only/cloud original(s) must be deleted in Gallery")
            }
            if (failedCount > 0) {
                parts.add("$failedCount failed to import")
            }
            _events.emit(VaultEvent.ShowSnackbar(parts.joinToString(" · ")))
        }
    }

    fun onMediaStoreDeleteResult(granted: Boolean) {
        isExternalPickerActive = false
        val totalRemoved = lastBatchDeletedDirectly + if (granted) lastBatchMediaStoreCount else 0
        val kept = lastBatchUnsupportedCount + if (!granted) lastBatchMediaStoreCount else 0
        lastBatchDeletedDirectly = 0
        lastBatchMediaStoreCount = 0
        lastBatchUnsupportedCount = 0

        val message = when {
            granted && kept == 0 -> "Removed $totalRemoved original(s). Safely hidden in VaultLock."
            granted && kept > 0 -> "Removed $totalRemoved original(s). $kept read-only item(s) remain in Gallery."
            totalRemoved > 0 -> "Removed $totalRemoved original(s). $kept original(s) kept on device."
            else -> "Encrypted copies saved. Originals kept on device."
        }
        _events.tryEmit(VaultEvent.ShowSnackbar(message))
    }

    fun prepareExport(item: VaultItemEntity) {
        _uiState.update { it.copy(pendingExportItem = item) }
        markExternalPickerLaunched()
    }

    fun completeExport(destinationUri: Uri?) {
        isExternalPickerActive = false
        val item = _uiState.value.pendingExportItem
        _uiState.update { it.copy(pendingExportItem = null) }
        if (item == null || destinationUri == null) return
        viewModelScope.launch {
            val ok = repository.exportItemToUri(item, destinationUri)
            _events.emit(
                VaultEvent.ShowSnackbar(
                    if (ok) "Saved decrypted copy to your selected location."
                    else "Could not export copy."
                )
            )
        }
    }

    // Media Actions
    fun toggleFavorite(item: VaultItemEntity) {
        viewModelScope.launch { repository.toggleFavorite(item) }
    }

    fun favoriteSelected(favorite: Boolean) {
        val ids = _uiState.value.selectedIds.toList()
        viewModelScope.launch {
            repository.setFavoriteForIds(ids, favorite)
            clearSelection()
            _events.emit(VaultEvent.ShowSnackbar(if (favorite) "Added to favorites" else "Removed from favorites"))
        }
    }

    fun moveItems(ids: List<Long>, targetFolderId: Long?) {
        viewModelScope.launch {
            repository.moveItemsToFolder(ids, targetFolderId)
            clearSelection()
            val folderName = targetFolderId?.let { id ->
                _uiState.value.folders.firstOrNull { it.id == id }?.name
            } ?: "All Media"
            _events.emit(VaultEvent.ShowSnackbar("Moved ${ids.size} item(s) to $folderName"))
        }
    }

    fun deleteItems(ids: List<Long>) {
        viewModelScope.launch {
            repository.deleteItemsPermanently(ids)
            clearSelection()
            _events.emit(VaultEvent.ShowSnackbar("Permanently deleted ${ids.size} item(s)"))
        }
    }

    // Folder CRUD
    fun createFolder(name: String, iconKey: String = "folder") {
        if (name.isBlank()) return
        viewModelScope.launch {
            repository.createFolder(name, iconKey)
            _events.emit(VaultEvent.ShowSnackbar("Folder \"$name\" created"))
        }
    }

    fun renameFolder(folderId: Long, newName: String) {
        if (newName.isBlank()) return
        viewModelScope.launch {
            repository.renameFolder(folderId, newName)
        }
    }

    fun deleteFolder(folderId: Long) {
        viewModelScope.launch {
            if (activeFolderFlow.value == folderId) {
                activeFolderFlow.value = null
            }
            repository.deleteFolder(folderId)
            _events.emit(VaultEvent.ShowSnackbar("Folder deleted. Items moved to All Media."))
        }
    }

    // Settings
    fun setBiometricEnabled(enabled: Boolean) {
        viewModelScope.launch { preferences.setBiometricEnabled(enabled) }
    }

    fun setAutoLockDelayMs(delayMs: Long) {
        viewModelScope.launch { preferences.setAutoLockDelayMs(delayMs) }
    }

    fun setBlockScreenshots(enabled: Boolean) {
        viewModelScope.launch { preferences.setBlockScreenshots(enabled) }
    }

    fun setGridColumns(columns: Int) {
        viewModelScope.launch { preferences.setGridColumns(columns) }
    }

    fun setThemeMode(mode: ThemeMode) {
        viewModelScope.launch { preferences.setThemeMode(mode) }
    }

    fun setRemoveOriginalsMode(mode: RemoveOriginalsMode) {
        viewModelScope.launch { preferences.setRemoveOriginalsMode(mode) }
    }

    suspend fun loadThumbnail(item: VaultItemEntity): Bitmap? =
        repository.loadThumbnail(item.thumbnailFileName)

    suspend fun loadFullPhoto(item: VaultItemEntity): Bitmap? =
        repository.loadFullPhoto(item)

    suspend fun decryptVideoForPlayback(item: VaultItemEntity): File? =
        repository.decryptVideoForPlayback(item)

    override fun onCleared() {
        super.onCleared()
        cryptoManager.clearPlaybackCache()
    }
}
