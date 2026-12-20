package com.example

import android.app.Activity
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.view.WindowManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_STRONG
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_WEAK
import androidx.biometric.BiometricPrompt
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.ui.components.ConfirmRemoveOriginalsDialog
import com.example.ui.screens.FoldersScreen
import com.example.ui.screens.ForgotPinRecoveryScreen
import com.example.ui.screens.ImportMediaChoice
import com.example.ui.screens.MediaViewerScreen
import com.example.ui.screens.PinEntryScreen
import com.example.ui.screens.RecoveryCodeDisplayScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.screens.VaultGalleryScreen
import com.example.ui.screens.WelcomeSetupScreen
import com.example.ui.theme.VaultLockTheme
import com.example.ui.viewmodel.AuthStage
import com.example.ui.viewmodel.MediaFilter
import com.example.ui.viewmodel.VaultEvent
import com.example.ui.viewmodel.VaultTab
import com.example.ui.viewmodel.VaultViewModel

class MainActivity : FragmentActivity() {

    private val viewModel: VaultViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // Default secure window immediately on launch until preferences emit
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)

        setContent {
            val state by viewModel.uiState.collectAsStateWithLifecycle()
            val snackbarHostState = remember { SnackbarHostState() }
            val haptics = LocalHapticFeedback.current
            val lifecycleOwner = LocalLifecycleOwner.current

            // Dynamically apply FLAG_SECURE based on user preference
            LaunchedEffect(state.prefs.blockScreenshots) {
                if (state.prefs.blockScreenshots) {
                    window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
                } else {
                    window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
                }
            }

            // Lifecycle observer for auto-lock & playback temp file cleanup
            DisposableEffect(lifecycleOwner) {
                val observer = LifecycleEventObserver { _, event ->
                    when (event) {
                        Lifecycle.Event.ON_STOP -> viewModel.onAppStopped()
                        Lifecycle.Event.ON_START -> viewModel.onAppStarted()
                        else -> Unit
                    }
                }
                lifecycleOwner.lifecycle.addObserver(observer)
                onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
            }

            // Zero-permission MediaStore system delete consent launcher (Android 11+)
            val deleteRequestLauncher = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.StartIntentSenderForResult()
            ) { result ->
                viewModel.onMediaStoreDeleteResult(granted = result.resultCode == Activity.RESULT_OK)
            }

            // One-shot events: snackbar, haptics, biometric prompt, MediaStore delete consent
            LaunchedEffect(Unit) {
                viewModel.events.collect { event ->
                    when (event) {
                        is VaultEvent.ShowSnackbar -> snackbarHostState.showSnackbar(event.message)
                        VaultEvent.TriggerBiometric -> showBiometricPrompt()
                        VaultEvent.PinMismatchHaptic ->
                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        is VaultEvent.LaunchMediaStoreDeleteRequest -> {
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                                runCatching {
                                    val pendingIntent = MediaStore.createDeleteRequest(
                                        contentResolver,
                                        event.uris
                                    )
                                    val request = IntentSenderRequest.Builder(pendingIntent.intentSender).build()
                                    deleteRequestLauncher.launch(request)
                                }.onFailure {
                                    viewModel.onMediaStoreDeleteResult(granted = false)
                                }
                            } else {
                                viewModel.onMediaStoreDeleteResult(granted = false)
                            }
                        }
                    }
                }
            }

            // Zero-permission Android Photo Picker (Copy mode - keeps originals in Gallery)
            val pickMediaLauncher = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.PickMultipleVisualMedia(maxItems = 25)
            ) { uris ->
                if (uris.isEmpty()) {
                    viewModel.markExternalPickerFinished()
                } else {
                    viewModel.importMedia(uris, allowRemoveOriginals = false)
                }
            }

            // Zero-permission SAF Document Picker (Move mode - allows removing originals after encryption)
            val moveMediaLauncher = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.OpenMultipleDocuments()
            ) { uris ->
                if (uris.isEmpty()) {
                    viewModel.markExternalPickerFinished()
                } else {
                    viewModel.importMedia(uris, allowRemoveOriginals = true)
                }
            }

            // Zero-permission Storage Access Framework saver for exporting copies
            val exportLauncher = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.CreateDocument("*/*")
            ) { uri ->
                viewModel.completeExport(uri)
            }

            VaultLockTheme(themeMode = state.prefs.themeMode) {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    when (val stage = state.authStage) {
                        AuthStage.Loading -> {
                            Box(
                                modifier = Modifier.fillMaxSize(),
                                contentAlignment = Alignment.Center
                            ) {
                                CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                            }
                        }

                        AuthStage.Welcome -> {
                            WelcomeSetupScreen(
                                selectedPinLength = state.selectedPinLength,
                                onSelectPinLength = viewModel::selectPinLength,
                                onGetStarted = viewModel::startPinSetup
                            )
                        }

                        is AuthStage.CreatePin -> {
                            PinEntryScreen(
                                title = if (stage.isChangeFlow) "Enter New Vault PIN"
                                else stringResource(R.string.create_pin_title),
                                subtitle = stringResource(R.string.create_pin_subtitle),
                                pinLength = state.selectedPinLength,
                                enteredPin = state.pinInput,
                                errorMessage = state.pinError,
                                errorTick = state.pinErrorTick,
                                showBackButton = true,
                                showPinLengthToggle = true,
                                onSelectPinLength = viewModel::selectPinLength,
                                onBack = viewModel::cancelPinChangeOrBack,
                                onDigit = viewModel::onPinDigitPressed,
                                onBackspace = viewModel::onPinBackspace
                            )
                        }

                        is AuthStage.ConfirmPin -> {
                            PinEntryScreen(
                                title = stringResource(R.string.confirm_pin_title),
                                subtitle = stringResource(R.string.confirm_pin_subtitle),
                                pinLength = state.selectedPinLength,
                                enteredPin = state.pinInput,
                                errorMessage = state.pinError,
                                errorTick = state.pinErrorTick,
                                showBackButton = true,
                                onBack = viewModel::cancelPinChangeOrBack,
                                onDigit = viewModel::onPinDigitPressed,
                                onBackspace = viewModel::onPinBackspace
                            )
                        }

                        is AuthStage.ShowRecoveryCode -> {
                            RecoveryCodeDisplayScreen(
                                code = stage.code,
                                isRegenerated = stage.isRegenerated,
                                onContinue = viewModel::finishRecoveryCodeAcknowledgement
                            )
                        }

                        AuthStage.Locked -> {
                            val canBio = state.isBiometricAvailable && state.prefs.biometricEnabled
                            PinEntryScreen(
                                title = stringResource(R.string.enter_pin_title),
                                subtitle = stringResource(R.string.enter_pin_subtitle),
                                pinLength = state.prefs.pinLength,
                                enteredPin = state.pinInput,
                                errorMessage = state.pinError,
                                errorTick = state.pinErrorTick,
                                lockoutRemainingSeconds = state.lockoutRemainingSeconds,
                                showBiometricKey = canBio,
                                showForgotPin = true,
                                autoTriggerBiometric = canBio,
                                onDigit = viewModel::onPinDigitPressed,
                                onBackspace = viewModel::onPinBackspace,
                                onBiometricClick = viewModel::requestBiometricPrompt,
                                onForgotPinClick = viewModel::openForgotPin
                            )
                        }

                        AuthStage.ForgotPin -> {
                            ForgotPinRecoveryScreen(
                                errorMessage = state.recoveryError,
                                lockoutRemainingSeconds = state.lockoutRemainingSeconds,
                                onBack = viewModel::cancelPinChangeOrBack,
                                onSubmitCode = viewModel::verifyRecoveryCodeAndReset
                            )
                        }

                        AuthStage.Unlocked -> {
                            if (state.viewerItemId != null) {
                                MediaViewerScreen(
                                    items = state.filteredItems.ifEmpty { state.allItems },
                                    initialItemId = state.viewerItemId!!,
                                    folders = state.folders,
                                    onClose = viewModel::closeViewer,
                                    onToggleFavorite = viewModel::toggleFavorite,
                                    onMoveItem = { itemId, targetFolderId ->
                                        viewModel.moveItems(listOf(itemId), targetFolderId)
                                    },
                                    onExportItem = { item ->
                                        viewModel.prepareExport(item)
                                        val safeName = item.displayName
                                            .replace(Regex("""[/\\:*?"<>|\u0000-\u001F]"""), "_")
                                            .trim()
                                            .ifBlank { "vault_item" }
                                        exportLauncher.launch(safeName)
                                    },
                                    onDeleteItem = { itemId ->
                                        viewModel.deleteItems(listOf(itemId))
                                    },
                                    loadFullPhoto = viewModel::loadFullPhoto,
                                    decryptVideo = viewModel::decryptVideoForPlayback
                                )
                            } else {
                                UnlockedVaultScaffold(
                                    activeTab = state.activeTab,
                                    snackbarHostState = snackbarHostState,
                                    onSelectTab = viewModel::selectTab
                                ) { modifier ->
                                    Box(modifier = modifier.fillMaxSize()) {
                                        when (state.activeTab) {
                                            VaultTab.VAULT -> {
                                                VaultGalleryScreen(
                                                    items = state.filteredItems,
                                                    totalVaultCount = state.allItems.size,
                                                    folders = state.folders,
                                                    activeFolderName = state.activeFolderName,
                                                    activeFilter = state.activeFilter,
                                                    sortOrder = state.sortOrder,
                                                    gridColumns = state.prefs.gridColumns,
                                                    removeOriginalsMode = state.prefs.removeOriginalsMode,
                                                    selectedIds = state.selectedIds,
                                                    importProgress = state.importProgress,
                                                    onClearFolderFilter = { viewModel.openFolder(null) },
                                                    onSelectFilter = viewModel::setFilter,
                                                    onSelectSort = viewModel::setSortOrder,
                                                    onItemClick = { item ->
                                                        if (state.isSelectionMode) {
                                                            viewModel.toggleItemSelection(item.id)
                                                        } else {
                                                            viewModel.openViewer(item.id)
                                                        }
                                                    },
                                                    onItemLongPress = { item ->
                                                        viewModel.toggleItemSelection(item.id)
                                                    },
                                                    onSelectAll = viewModel::selectAllVisible,
                                                    onClearSelection = viewModel::clearSelection,
                                                    onFavoriteSelected = viewModel::favoriteSelected,
                                                    onMoveSelected = { targetFolderId ->
                                                        viewModel.moveItems(
                                                            state.selectedIds.toList(),
                                                            targetFolderId
                                                        )
                                                    },
                                                    onDeleteSelected = {
                                                        viewModel.deleteItems(state.selectedIds.toList())
                                                    },
                                                    onImportRequest = { choice, moveAndRemoveOriginals ->
                                                        viewModel.markExternalPickerLaunched()
                                                        if (moveAndRemoveOriginals) {
                                                            val mimeTypes = when (choice) {
                                                                ImportMediaChoice.BOTH -> arrayOf("image/*", "video/*")
                                                                ImportMediaChoice.PHOTOS_ONLY -> arrayOf("image/*")
                                                                ImportMediaChoice.VIDEOS_ONLY -> arrayOf("video/*")
                                                            }
                                                            moveMediaLauncher.launch(mimeTypes)
                                                        } else {
                                                            val mediaType = when (choice) {
                                                                ImportMediaChoice.BOTH ->
                                                                    ActivityResultContracts.PickVisualMedia.ImageAndVideo
                                                                ImportMediaChoice.PHOTOS_ONLY ->
                                                                    ActivityResultContracts.PickVisualMedia.ImageOnly
                                                                ImportMediaChoice.VIDEOS_ONLY ->
                                                                    ActivityResultContracts.PickVisualMedia.VideoOnly
                                                            }
                                                            pickMediaLauncher.launch(PickVisualMediaRequest(mediaType))
                                                        }
                                                    },
                                                    onLockNow = viewModel::lockVaultNow,
                                                    loadThumbnail = viewModel::loadThumbnail
                                                )
                                            }

                                            VaultTab.FOLDERS -> {
                                                FoldersScreen(
                                                    folders = state.folders,
                                                    folderCounts = state.folderCounts,
                                                    totalCount = state.allItems.size,
                                                    favoriteCount = state.favoriteCount,
                                                    onOpenFolder = { folderId ->
                                                        viewModel.setFilter(MediaFilter.ALL)
                                                        viewModel.openFolder(folderId)
                                                    },
                                                    onOpenFavorites = {
                                                        viewModel.openFolder(null)
                                                        viewModel.setFilter(MediaFilter.FAVORITES)
                                                    },
                                                    onCreateFolder = viewModel::createFolder,
                                                    onRenameFolder = viewModel::renameFolder,
                                                    onDeleteFolder = viewModel::deleteFolder
                                                )
                                            }

                                            VaultTab.SETTINGS -> {
                                                SettingsScreen(
                                                    prefs = state.prefs,
                                                    storageStats = state.storageStats,
                                                    isBiometricAvailable = state.isBiometricAvailable,
                                                    onChangePin = viewModel::startChangePin,
                                                    onToggleBiometric = viewModel::setBiometricEnabled,
                                                    onSelectAutoLockDelay = viewModel::setAutoLockDelayMs,
                                                    onToggleBlockScreenshots = viewModel::setBlockScreenshots,
                                                    onSelectRemoveOriginalsMode = viewModel::setRemoveOriginalsMode,
                                                    onRegenerateRecoveryCode = viewModel::regenerateRecoveryCode,
                                                    onSelectGridColumns = viewModel::setGridColumns,
                                                    onSelectThemeMode = viewModel::setThemeMode,
                                                    onLockVaultNow = viewModel::lockVaultNow
                                                )
                                            }
                                        }
                                    }
                                }

                                if (state.pendingOriginalRemovalUris.isNotEmpty()) {
                                    ConfirmRemoveOriginalsDialog(
                                        count = state.pendingOriginalRemovalUris.size,
                                        onKeepCopies = viewModel::dismissRemovePendingOriginals,
                                        onRemoveOriginals = viewModel::confirmRemovePendingOriginals
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    private fun showBiometricPrompt() {
        val executor = ContextCompat.getMainExecutor(this)
        val callback = object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                super.onAuthenticationSucceeded(result)
                viewModel.onBiometricSuccess()
            }
        }
        val prompt = BiometricPrompt(this, executor, callback)
        val promptInfo = BiometricPrompt.PromptInfo.Builder()
            .setTitle(getString(R.string.biometric_prompt_title))
            .setSubtitle(getString(R.string.biometric_prompt_subtitle))
            .setNegativeButtonText(getString(R.string.biometric_prompt_negative))
            .setAllowedAuthenticators(BIOMETRIC_STRONG or BIOMETRIC_WEAK)
            .build()
        runCatching { prompt.authenticate(promptInfo) }
    }
}

@Composable
private fun UnlockedVaultScaffold(
    activeTab: VaultTab,
    snackbarHostState: SnackbarHostState,
    onSelectTab: (VaultTab) -> Unit,
    content: @Composable (Modifier) -> Unit
) {
    val navItems = listOf(
        Triple(VaultTab.VAULT, R.string.nav_vault, Icons.Rounded.PhotoLibrary to Icons.Outlined.PhotoLibrary),
        Triple(VaultTab.FOLDERS, R.string.nav_folders, Icons.Rounded.Folder to Icons.Outlined.Folder),
        Triple(VaultTab.SETTINGS, R.string.nav_settings, Icons.Rounded.Shield to Icons.Outlined.Shield)
    )

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useRail = maxWidth >= 600.dp

        if (useRail) {
            Scaffold(
                snackbarHost = { SnackbarHost(snackbarHostState) },
                contentWindowInsets = WindowInsets.safeDrawing
            ) { innerPadding ->
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                        .consumeWindowInsets(innerPadding)
                ) {
                    NavigationRail(
                        containerColor = MaterialTheme.colorScheme.surface
                    ) {
                        navItems.forEach { (tab, labelRes, icons) ->
                            val selected = activeTab == tab
                            NavigationRailItem(
                                selected = selected,
                                onClick = { onSelectTab(tab) },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) icons.first else icons.second,
                                        contentDescription = stringResource(labelRes)
                                    )
                                },
                                label = { Text(stringResource(labelRes)) },
                                modifier = Modifier.testTag("nav_${tab.name.lowercase()}")
                            )
                        }
                    }
                    content(Modifier.weight(1f))
                }
            }
        } else {
            Scaffold(
                snackbarHost = { SnackbarHost(snackbarHostState) },
                contentWindowInsets = WindowInsets.safeDrawing,
                bottomBar = {
                    NavigationBar(
                        containerColor = MaterialTheme.colorScheme.surface,
                        windowInsets = WindowInsets.navigationBars
                    ) {
                        navItems.forEach { (tab, labelRes, icons) ->
                            val selected = activeTab == tab
                            NavigationBarItem(
                                selected = selected,
                                onClick = { onSelectTab(tab) },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) icons.first else icons.second,
                                        contentDescription = stringResource(labelRes)
                                    )
                                },
                                label = { Text(stringResource(labelRes)) },
                                modifier = Modifier.testTag("nav_${tab.name.lowercase()}")
                            )
                        }
                    }
                }
            ) { innerPadding ->
                content(
                    Modifier
                        .padding(innerPadding)
                        .consumeWindowInsets(innerPadding)
                )
            }
        }
    }
}
