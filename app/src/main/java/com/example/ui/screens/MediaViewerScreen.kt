package com.example.ui.screens

import android.graphics.Bitmap
import android.media.MediaPlayer
import android.net.Uri
import android.widget.VideoView
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.DriveFileMove
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.example.R
import com.example.data.local.VaultFolderEntity
import com.example.data.local.VaultItemEntity
import com.example.data.local.VaultMediaType
import com.example.ui.components.ConfirmDeleteItemsDialog
import com.example.ui.components.MoveToFolderDialog
import com.example.ui.theme.LocalVaultColors
import com.example.ui.util.formatBytes
import com.example.ui.util.formatDate
import com.example.ui.util.formatDuration
import kotlinx.coroutines.delay
import java.io.File

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MediaViewerScreen(
    items: List<VaultItemEntity>,
    initialItemId: Long,
    folders: List<VaultFolderEntity>,
    onClose: () -> Unit,
    onToggleFavorite: (VaultItemEntity) -> Unit,
    onMoveItem: (Long, Long?) -> Unit,
    onExportItem: (VaultItemEntity) -> Unit,
    onDeleteItem: (Long) -> Unit,
    loadFullPhoto: suspend (VaultItemEntity) -> Bitmap?,
    decryptVideo: suspend (VaultItemEntity) -> File?
) {
    BackHandler { onClose() }

    if (items.isEmpty()) {
        LaunchedEffect(Unit) { onClose() }
        return
    }

    val initialIndex = remember(items, initialItemId) {
        items.indexOfFirst { it.id == initialItemId }.coerceAtLeast(0)
    }
    val pagerState = rememberPagerState(initialPage = initialIndex, pageCount = { items.size })
    val currentItem = items.getOrNull(pagerState.currentPage) ?: items.first()

    var showChrome by remember { mutableStateOf(true) }
    var isCurrentZoomed by remember { mutableStateOf(false) }
    var showMetadataSheet by remember { mutableStateOf(false) }
    var showMoveDialog by remember { mutableStateOf(false) }
    var showDeleteDialog by remember { mutableStateOf(false) }

    LaunchedEffect(pagerState.currentPage) {
        isCurrentZoomed = false
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
    ) {
        HorizontalPager(
            state = pagerState,
            userScrollEnabled = !isCurrentZoomed,
            modifier = Modifier.fillMaxSize(),
            key = { page -> items[page].id }
        ) { page ->
            val item = items[page]
            val isActivePage = pagerState.currentPage == page
            if (item.mediaType == VaultMediaType.PHOTO) {
                EncryptedPhotoPage(
                    item = item,
                    loadFullPhoto = loadFullPhoto,
                    onTap = { showChrome = !showChrome },
                    onZoomChanged = { zoomed ->
                        if (isActivePage) isCurrentZoomed = zoomed
                    }
                )
            } else {
                EncryptedVideoPage(
                    item = item,
                    isActivePage = isActivePage,
                    showControls = showChrome,
                    decryptVideo = decryptVideo,
                    onToggleChrome = { showChrome = !showChrome }
                )
            }
        }

        // Top overlay bar
        AnimatedVisibility(
            visible = showChrome,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.TopCenter)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(Color(0xD907090D), Color.Transparent)
                        )
                    )
                    .windowInsetsPadding(WindowInsets.safeDrawing)
                    .padding(horizontal = 4.dp, vertical = 6.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(
                        onClick = onClose,
                        modifier = Modifier.testTag("viewer_close_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = stringResource(R.string.viewer_close),
                            tint = Color.White
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = currentItem.displayName,
                            style = MaterialTheme.typography.titleMedium,
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "${pagerState.currentPage + 1} / ${items.size} · AES-256-GCM",
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White.copy(alpha = 0.72f)
                        )
                    }
                    IconButton(
                        onClick = { showMetadataSheet = true },
                        modifier = Modifier.testTag("viewer_info_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Info,
                            contentDescription = stringResource(R.string.action_details),
                            tint = Color.White
                        )
                    }
                }
            }
        }

        // Bottom overlay actions
        AnimatedVisibility(
            visible = showChrome,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.BottomCenter)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(Color.Transparent, Color(0xE607090D))
                        )
                    )
                    .windowInsetsPadding(WindowInsets.safeDrawing)
                    .padding(horizontal = 12.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                ViewerActionButton(
                    icon = if (currentItem.isFavorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                    label = stringResource(R.string.action_favorite),
                    tint = if (currentItem.isFavorite) MaterialTheme.colorScheme.primary else Color.White,
                    testTag = "viewer_favorite_button",
                    onClick = { onToggleFavorite(currentItem) }
                )
                ViewerActionButton(
                    icon = Icons.AutoMirrored.Rounded.DriveFileMove,
                    label = stringResource(R.string.action_move),
                    tint = Color.White,
                    testTag = "viewer_move_button",
                    onClick = { showMoveDialog = true }
                )
                ViewerActionButton(
                    icon = Icons.Rounded.Download,
                    label = stringResource(R.string.action_export),
                    tint = Color.White,
                    testTag = "viewer_export_button",
                    onClick = { onExportItem(currentItem) }
                )
                ViewerActionButton(
                    icon = Icons.Rounded.Delete,
                    label = stringResource(R.string.action_delete),
                    tint = MaterialTheme.colorScheme.error,
                    testTag = "viewer_delete_button",
                    onClick = { showDeleteDialog = true }
                )
            }
        }
    }

    if (showMetadataSheet) {
        val folderName = currentItem.folderId?.let { id ->
            folders.firstOrNull { it.id == id }?.name
        } ?: stringResource(R.string.folder_all_media)

        ModalBottomSheet(
            onDismissRequest = { showMetadataSheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = MaterialTheme.colorScheme.surfaceContainer
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp)
                    .padding(bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Rounded.Shield,
                        contentDescription = null,
                        tint = LocalVaultColors.current.verified,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = stringResource(R.string.metadata_title),
                        style = MaterialTheme.typography.titleLarge
                    )
                }
                Text(
                    text = currentItem.displayName,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(4.dp))
                MetadataRow(stringResource(R.string.metadata_encryption), stringResource(R.string.metadata_cipher_value))
                MetadataRow(stringResource(R.string.metadata_type), currentItem.mimeType)
                MetadataRow(stringResource(R.string.metadata_size), formatBytes(currentItem.fileSizeBytes))
                if (currentItem.width > 0 && currentItem.height > 0) {
                    MetadataRow(stringResource(R.string.metadata_dimensions), "${currentItem.width} × ${currentItem.height}")
                }
                if (currentItem.mediaType == VaultMediaType.VIDEO && currentItem.durationMs > 0L) {
                    MetadataRow(stringResource(R.string.metadata_duration), formatDuration(currentItem.durationMs))
                }
                MetadataRow(stringResource(R.string.metadata_folder), folderName)
                MetadataRow(stringResource(R.string.metadata_added), formatDate(currentItem.addedAt))
            }
        }
    }

    if (showMoveDialog) {
        MoveToFolderDialog(
            folders = folders,
            onDismiss = { showMoveDialog = false },
            onSelectFolder = { targetId ->
                showMoveDialog = false
                onMoveItem(currentItem.id, targetId)
            }
        )
    }

    if (showDeleteDialog) {
        ConfirmDeleteItemsDialog(
            count = 1,
            onDismiss = { showDeleteDialog = false },
            onConfirm = {
                showDeleteDialog = false
                onDeleteItem(currentItem.id)
            }
        )
    }
}

@Composable
private fun ViewerActionButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    tint: Color,
    testTag: String,
    onClick: () -> Unit
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.testTag(testTag)
    ) {
        IconButton(onClick = onClick) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = tint,
                modifier = Modifier.size(24.dp)
            )
        }
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = Color.White.copy(alpha = 0.85f)
        )
    }
}

@Composable
private fun MetadataRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(modifier = Modifier.width(12.dp))
        Text(
            text = value,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}

@Composable
private fun EncryptedPhotoPage(
    item: VaultItemEntity,
    loadFullPhoto: suspend (VaultItemEntity) -> Bitmap?,
    onTap: () -> Unit,
    onZoomChanged: (Boolean) -> Unit
) {
    val bitmapState by produceState<Pair<Boolean, Bitmap?>>(
        initialValue = false to null,
        key1 = item.id
    ) {
        value = true to loadFullPhoto(item)
    }

    var scale by remember(item.id) { mutableFloatStateOf(1f) }
    var offset by remember(item.id) { mutableStateOf(Offset.Zero) }

    LaunchedEffect(scale) {
        onZoomChanged(scale > 1.05f)
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .pointerInput(item.id) {
                detectTapGestures(
                    onTap = { onTap() },
                    onDoubleTap = {
                        if (scale > 1.1f) {
                            scale = 1f
                            offset = Offset.Zero
                        } else {
                            scale = 2.5f
                        }
                    }
                )
            }
            .pointerInput(item.id) {
                detectTransformGestures { _, pan, zoom, _ ->
                    val newScale = (scale * zoom).coerceIn(1f, 4f)
                    if (newScale > 1.02f) {
                        scale = newScale
                        val maxX = (size.width * (newScale - 1f)) / 2f
                        val maxY = (size.height * (newScale - 1f)) / 2f
                        offset = Offset(
                            x = (offset.x + pan.x).coerceIn(-maxX, maxX),
                            y = (offset.y + pan.y).coerceIn(-maxY, maxY)
                        )
                    } else {
                        scale = 1f
                        offset = Offset.Zero
                    }
                }
            },
        contentAlignment = Alignment.Center
    ) {
        when {
            !bitmapState.first -> CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
            bitmapState.second == null -> Text(
                text = stringResource(R.string.viewer_decrypt_error),
                style = MaterialTheme.typography.bodyMedium,
                color = Color.White.copy(alpha = 0.8f)
            )
            else -> Image(
                bitmap = bitmapState.second!!.asImageBitmap(),
                contentDescription = item.displayName,
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer(
                        scaleX = scale,
                        scaleY = scale,
                        translationX = offset.x,
                        translationY = offset.y
                    )
            )
        }
    }
}

@Composable
private fun EncryptedVideoPage(
    item: VaultItemEntity,
    isActivePage: Boolean,
    showControls: Boolean,
    decryptVideo: suspend (VaultItemEntity) -> File?,
    onToggleChrome: () -> Unit
) {
    var tempFile by remember(item.id) { mutableStateOf<File?>(null) }
    var decryptDone by remember(item.id) { mutableStateOf(false) }
    var videoViewRef by remember(item.id) { mutableStateOf<VideoView?>(null) }
    var mediaPlayerRef by remember(item.id) { mutableStateOf<MediaPlayer?>(null) }
    var isPlaying by remember(item.id) { mutableStateOf(false) }
    var isMuted by remember(item.id) { mutableStateOf(false) }
    var durationMs by remember(item.id) { mutableLongStateOf(item.durationMs) }
    var positionMs by remember(item.id) { mutableLongStateOf(0L) }
    var seekingPosition by remember(item.id) { mutableStateOf<Float?>(null) }
    var playbackErrorTick by remember(item.id) { mutableIntStateOf(0) }

    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    var resumeTrigger by remember(item.id) { mutableIntStateOf(0) }

    DisposableEffect(lifecycleOwner, item.id) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_START) {
                val file = tempFile
                if (isActivePage && (file == null || !file.exists())) {
                    resumeTrigger++
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // Decrypt only while this page is active; scrub temp file immediately on leave/dispose
    LaunchedEffect(item.id, isActivePage, resumeTrigger) {
        if (isActivePage) {
            decryptDone = false
            playbackErrorTick = 0
            tempFile = decryptVideo(item)
            decryptDone = true
        } else {
            videoViewRef?.stopPlayback()
            isPlaying = false
            tempFile?.let { file ->
                if (file.exists()) runCatching { file.delete() }
            }
            tempFile = null
            decryptDone = false
        }
    }

    DisposableEffect(item.id) {
        onDispose {
            runCatching { videoViewRef?.stopPlayback() }
            tempFile?.let { file ->
                if (file.exists()) runCatching { file.delete() }
            }
            tempFile = null
        }
    }

    LaunchedEffect(isPlaying, tempFile) {
        while (isPlaying && tempFile != null) {
            videoViewRef?.let { vv ->
                runCatching {
                    positionMs = vv.currentPosition.toLong()
                    if (vv.duration > 0) durationMs = vv.duration.toLong()
                }
            }
            delay(250L)
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .pointerInput(item.id) {
                detectTapGestures(onTap = { onToggleChrome() })
            },
        contentAlignment = Alignment.Center
    ) {
        when {
            !decryptDone -> {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                    Spacer(modifier = Modifier.height(12.dp))
                    Text(
                        text = "Decrypting video…",
                        style = MaterialTheme.typography.bodySmall,
                        color = Color.White.copy(alpha = 0.75f)
                    )
                }
            }
            tempFile == null || playbackErrorTick > 0 -> Text(
                text = stringResource(R.string.viewer_decrypt_error),
                style = MaterialTheme.typography.bodyMedium,
                color = Color.White.copy(alpha = 0.8f)
            )
            else -> {
                val file = tempFile!!
                AndroidView(
                    factory = { ctx ->
                        VideoView(ctx).apply {
                            setOnPreparedListener { mp ->
                                mediaPlayerRef = mp
                                durationMs = mp.duration.toLong().coerceAtLeast(item.durationMs)
                                mp.isLooping = true
                                val vol = if (isMuted) 0f else 1f
                                mp.setVolume(vol, vol)
                                start()
                                isPlaying = true
                            }
                            setOnErrorListener { _, _, _ ->
                                playbackErrorTick++
                                true
                            }
                            setVideoURI(Uri.fromFile(file))
                            videoViewRef = this
                        }
                    },
                    modifier = Modifier.fillMaxSize()
                )

                // Center Play/Pause overlay & bottom scrubber
                AnimatedVisibility(
                    visible = showControls,
                    enter = fadeIn(),
                    exit = fadeOut(),
                    modifier = Modifier.fillMaxSize()
                ) {
                    Box(modifier = Modifier.fillMaxSize()) {
                        Surface(
                            onClick = {
                                val vv = videoViewRef ?: return@Surface
                                if (vv.isPlaying) {
                                    vv.pause()
                                    isPlaying = false
                                } else {
                                    vv.start()
                                    isPlaying = true
                                }
                            },
                            shape = CircleShape,
                            color = Color(0x990B0E14),
                            modifier = Modifier
                                .align(Alignment.Center)
                                .size(68.dp)
                                .testTag("video_play_pause_button")
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                    contentDescription = stringResource(
                                        if (isPlaying) R.string.viewer_pause else R.string.viewer_play
                                    ),
                                    tint = Color.White,
                                    modifier = Modifier.size(36.dp)
                                )
                            }
                        }

                        Column(
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .fillMaxWidth()
                                .padding(horizontal = 20.dp)
                                .padding(bottom = 112.dp)
                        ) {
                            val totalFloat = durationMs.coerceAtLeast(1L).toFloat()
                            val sliderValue = seekingPosition ?: positionMs.toFloat().coerceIn(0f, totalFloat)
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = formatDuration(sliderValue.toLong()),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Color.White
                                )
                                Slider(
                                    value = sliderValue,
                                    onValueChange = { seekingPosition = it },
                                    onValueChangeFinished = {
                                        val target = seekingPosition?.toInt() ?: 0
                                        videoViewRef?.seekTo(target)
                                        positionMs = target.toLong()
                                        seekingPosition = null
                                    },
                                    valueRange = 0f..totalFloat,
                                    colors = SliderDefaults.colors(
                                        thumbColor = MaterialTheme.colorScheme.primary,
                                        activeTrackColor = MaterialTheme.colorScheme.primary,
                                        inactiveTrackColor = Color.White.copy(alpha = 0.25f)
                                    ),
                                    modifier = Modifier
                                        .weight(1f)
                                        .padding(horizontal = 8.dp)
                                )
                                Text(
                                    text = formatDuration(durationMs),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Color.White
                                )
                                IconButton(
                                    onClick = {
                                        isMuted = !isMuted
                                        val vol = if (isMuted) 0f else 1f
                                        mediaPlayerRef?.setVolume(vol, vol)
                                    },
                                    modifier = Modifier.testTag("video_mute_button")
                                ) {
                                    Icon(
                                        imageVector = if (isMuted) Icons.AutoMirrored.Rounded.VolumeOff
                                        else Icons.AutoMirrored.Rounded.VolumeUp,
                                        contentDescription = stringResource(
                                            if (isMuted) R.string.viewer_unmute else R.string.viewer_mute
                                        ),
                                        tint = Color.White
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
