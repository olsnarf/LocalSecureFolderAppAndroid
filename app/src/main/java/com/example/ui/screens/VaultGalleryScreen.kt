package com.example.ui.screens

import android.graphics.Bitmap
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.DriveFileMove
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.LinearScale
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.SelectAll
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.local.VaultFolderEntity
import com.example.data.local.VaultItemEntity
import com.example.data.local.VaultMediaType
import com.example.data.security.RemoveOriginalsMode
import com.example.ui.components.ConfirmDeleteItemsDialog
import com.example.ui.components.MoveToFolderDialog
import com.example.ui.theme.LocalVaultColors
import com.example.ui.util.formatDuration
import com.example.ui.viewmodel.ImportProgress
import com.example.ui.viewmodel.MediaFilter
import com.example.ui.viewmodel.MediaSort

import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow

enum class ImportMediaChoice { BOTH, PHOTOS_ONLY, VIDEOS_ONLY }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VaultGalleryScreen(
    items: List<VaultItemEntity>,
    totalVaultCount: Int,
    folders: List<VaultFolderEntity>,
    activeFolderName: String?,
    activeFilter: MediaFilter,
    sortOrder: MediaSort,
    gridColumns: Int,
    removeOriginalsMode: RemoveOriginalsMode,
    selectedIds: Set<Long>,
    importProgress: ImportProgress?,
    onClearFolderFilter: () -> Unit,
    onSelectFilter: (MediaFilter) -> Unit,
    onSelectSort: (MediaSort) -> Unit,
    onItemClick: (VaultItemEntity) -> Unit,
    onItemLongPress: (VaultItemEntity) -> Unit,
    onSelectAll: () -> Unit,
    onClearSelection: () -> Unit,
    onFavoriteSelected: (Boolean) -> Unit,
    onMoveSelected: (Long?) -> Unit,
    onDeleteSelected: () -> Unit,
    onImportRequest: (choice: ImportMediaChoice, moveAndRemoveOriginals: Boolean) -> Unit,
    onLockNow: () -> Unit,
    loadThumbnail: suspend (VaultItemEntity) -> Bitmap?
) {
    val isSelecting = selectedIds.isNotEmpty()
    var showSortMenu by remember { mutableStateOf(false) }
    var showImportSheet by remember { mutableStateOf(false) }
    var showMoveDialog by remember { mutableStateOf(false) }
    var showDeleteDialog by remember { mutableStateOf(false) }

    Box(modifier = Modifier.fillMaxSize()) {
        Column(modifier = Modifier.fillMaxSize()) {
            if (isSelecting) {
                TopAppBar(
                    title = {
                        Text(
                            text = stringResource(R.string.selected_count, selectedIds.size),
                            style = MaterialTheme.typography.titleLarge
                        )
                    },
                    navigationIcon = {
                        IconButton(
                            onClick = onClearSelection,
                            modifier = Modifier.testTag("selection_close_button")
                        ) {
                            Icon(Icons.Rounded.Close, contentDescription = "Cancel selection")
                        }
                    },
                    actions = {
                        IconButton(
                            onClick = onSelectAll,
                            modifier = Modifier.testTag("selection_all_button")
                        ) {
                            Icon(Icons.Rounded.SelectAll, contentDescription = "Select all")
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainer
                    )
                )
            } else {
                TopAppBar(
                    title = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Rounded.Shield,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(22.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = activeFolderName ?: stringResource(R.string.vault_title),
                                style = MaterialTheme.typography.headlineSmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    },
                    actions = {
                        Box {
                            IconButton(
                                onClick = { showSortMenu = true },
                                modifier = Modifier.testTag("sort_menu_button")
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.Sort,
                                    contentDescription = "Sort media"
                                )
                            }
                            DropdownMenu(
                                expanded = showSortMenu,
                                onDismissRequest = { showSortMenu = false }
                            ) {
                                SortMenuItem(
                                    label = stringResource(R.string.sort_newest),
                                    selected = sortOrder == MediaSort.NEWEST,
                                    onClick = { onSelectSort(MediaSort.NEWEST); showSortMenu = false }
                                )
                                SortMenuItem(
                                    label = stringResource(R.string.sort_oldest),
                                    selected = sortOrder == MediaSort.OLDEST,
                                    onClick = { onSelectSort(MediaSort.OLDEST); showSortMenu = false }
                                )
                                SortMenuItem(
                                    label = stringResource(R.string.sort_name),
                                    selected = sortOrder == MediaSort.NAME,
                                    onClick = { onSelectSort(MediaSort.NAME); showSortMenu = false }
                                )
                                SortMenuItem(
                                    label = stringResource(R.string.sort_size),
                                    selected = sortOrder == MediaSort.SIZE,
                                    onClick = { onSelectSort(MediaSort.SIZE); showSortMenu = false }
                                )
                            }
                        }
                        IconButton(
                            onClick = onLockNow,
                            modifier = Modifier.testTag("lock_now_topbar_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Lock,
                                contentDescription = stringResource(R.string.action_lock_now),
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.background
                    )
                )
            }

            // Active folder clear pill + media filter chips
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (activeFolderName != null) {
                    item {
                        FilterChip(
                            selected = true,
                            onClick = onClearFolderFilter,
                            label = { Text(activeFolderName) },
                            leadingIcon = {
                                Icon(Icons.Rounded.Folder, null, modifier = Modifier.size(16.dp))
                            },
                            trailingIcon = {
                                Icon(Icons.Rounded.Close, "Show all folders", modifier = Modifier.size(16.dp))
                            },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                                selectedLabelColor = MaterialTheme.colorScheme.primary
                            ),
                            modifier = Modifier.testTag("clear_folder_chip")
                        )
                    }
                }
                item {
                    FilterChip(
                        selected = activeFilter == MediaFilter.ALL,
                        onClick = { onSelectFilter(MediaFilter.ALL) },
                        label = { Text(stringResource(R.string.filter_all)) },
                        modifier = Modifier.testTag("filter_chip_all")
                    )
                }
                item {
                    FilterChip(
                        selected = activeFilter == MediaFilter.PHOTOS,
                        onClick = { onSelectFilter(MediaFilter.PHOTOS) },
                        label = { Text(stringResource(R.string.filter_photos)) },
                        leadingIcon = {
                            Icon(Icons.Rounded.Image, null, modifier = Modifier.size(16.dp))
                        },
                        modifier = Modifier.testTag("filter_chip_photos")
                    )
                }
                item {
                    FilterChip(
                        selected = activeFilter == MediaFilter.VIDEOS,
                        onClick = { onSelectFilter(MediaFilter.VIDEOS) },
                        label = { Text(stringResource(R.string.filter_videos)) },
                        leadingIcon = {
                            Icon(Icons.Rounded.Videocam, null, modifier = Modifier.size(16.dp))
                        },
                        modifier = Modifier.testTag("filter_chip_videos")
                    )
                }
                item {
                    FilterChip(
                        selected = activeFilter == MediaFilter.FAVORITES,
                        onClick = { onSelectFilter(MediaFilter.FAVORITES) },
                        label = { Text(stringResource(R.string.filter_favorites)) },
                        leadingIcon = {
                            Icon(Icons.Rounded.Favorite, null, modifier = Modifier.size(16.dp))
                        },
                        modifier = Modifier.testTag("filter_chip_favorites")
                    )
                }
            }

            // Live encryption progress banner
            AnimatedVisibility(visible = importProgress != null) {
                importProgress?.let { prog ->
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 6.dp),
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.primaryContainer
                    ) {
                        Column(modifier = Modifier.padding(14.dp)) {
                            Text(
                                text = stringResource(R.string.importing_progress, prog.current, prog.total),
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            LinearProgressIndicator(
                                progress = {
                                    (prog.current.toFloat() / prog.total.coerceAtLeast(1).toFloat())
                                        .coerceIn(0f, 1f)
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(4.dp))
                            )
                        }
                    }
                }
            }

            if (items.isEmpty()) {
                EmptyVaultState(
                    isCompletelyEmpty = totalVaultCount == 0 && activeFolderName == null,
                    onImportClick = { showImportSheet = true },
                    modifier = Modifier.weight(1f)
                )
            } else {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(gridColumns.coerceIn(2, 4)),
                    contentPadding = PaddingValues(
                        start = 12.dp,
                        end = 12.dp,
                        top = 6.dp,
                        bottom = if (isSelecting) 96.dp else 96.dp
                    ),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("vault_media_grid")
                ) {
                    items(items, key = { it.id }) { item ->
                        VaultMediaTile(
                            item = item,
                            isSelected = item.id in selectedIds,
                            selectionMode = isSelecting,
                            onClick = { onItemClick(item) },
                            onLongClick = { onItemLongPress(item) },
                            loadThumbnail = loadThumbnail
                        )
                    }
                }
            }
        }

        // Contextual multi-select bottom action bar
        AnimatedVisibility(
            visible = isSelecting,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(16.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(22.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                shadowElevation = 8.dp
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextButton(
                        onClick = { onFavoriteSelected(true) },
                        modifier = Modifier.testTag("batch_favorite_button")
                    ) {
                        Icon(Icons.Rounded.Favorite, null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(stringResource(R.string.action_favorite))
                    }
                    TextButton(
                        onClick = { showMoveDialog = true },
                        modifier = Modifier.testTag("batch_move_button")
                    ) {
                        Icon(Icons.AutoMirrored.Rounded.DriveFileMove, null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(stringResource(R.string.action_move))
                    }
                    TextButton(
                        onClick = { showDeleteDialog = true },
                        modifier = Modifier.testTag("batch_delete_button")
                    ) {
                        Icon(
                            Icons.Rounded.Delete,
                            null,
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            stringResource(R.string.action_delete),
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                }
            }
        }

        // Import Media FAB (hidden while selecting)
        if (!isSelecting) {
            ExtendedFloatingActionButton(
                onClick = { showImportSheet = true },
                icon = { Icon(Icons.Rounded.Add, contentDescription = null) },
                text = { Text(stringResource(R.string.action_import)) },
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(16.dp)
                    .testTag("import_media_fab")
            )
        }
    }

    if (showImportSheet) {
        var moveModeSelected by remember(removeOriginalsMode) {
            mutableStateOf(removeOriginalsMode != RemoveOriginalsMode.NEVER)
        }
        ModalBottomSheet(
            onDismissRequest = { showImportSheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = MaterialTheme.colorScheme.surfaceContainer
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "Hide in VaultLock",
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface
                )
                SingleChoiceSegmentedButtonRow(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                ) {
                    SegmentedButton(
                        selected = moveModeSelected,
                        onClick = { moveModeSelected = true },
                        shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2),
                        modifier = Modifier.testTag("import_mode_move_button")
                    ) {
                        Text(stringResource(R.string.import_mode_move))
                    }
                    SegmentedButton(
                        selected = !moveModeSelected,
                        onClick = { moveModeSelected = false },
                        shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2),
                        modifier = Modifier.testTag("import_mode_copy_button")
                    ) {
                        Text(stringResource(R.string.import_mode_copy))
                    }
                }
                Text(
                    text = stringResource(
                        if (moveModeSelected) R.string.import_mode_move_hint
                        else R.string.import_mode_copy_hint
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(4.dp))
                ImportOptionCard(
                    title = stringResource(R.string.action_import_both),
                    subtitle = if (moveModeSelected) "Encrypt & remove original photos/videos"
                    else "Copy photos and videos into vault",
                    icon = Icons.Rounded.PhotoLibrary,
                    testTag = "import_both_option",
                    onClick = {
                        showImportSheet = false
                        onImportRequest(ImportMediaChoice.BOTH, moveModeSelected)
                    }
                )
                ImportOptionCard(
                    title = stringResource(R.string.action_import_photos),
                    subtitle = if (moveModeSelected) "Encrypt & remove original photos"
                    else "Copy private images into vault",
                    icon = Icons.Rounded.Image,
                    testTag = "import_photos_option",
                    onClick = {
                        showImportSheet = false
                        onImportRequest(ImportMediaChoice.PHOTOS_ONLY, moveModeSelected)
                    }
                )
                ImportOptionCard(
                    title = stringResource(R.string.action_import_videos),
                    subtitle = if (moveModeSelected) "Encrypt & remove original videos"
                    else "Copy private videos into vault",
                    icon = Icons.Rounded.Videocam,
                    testTag = "import_videos_option",
                    onClick = {
                        showImportSheet = false
                        onImportRequest(ImportMediaChoice.VIDEOS_ONLY, moveModeSelected)
                    }
                )
            }
        }
    }

    if (showMoveDialog) {
        MoveToFolderDialog(
            folders = folders,
            onDismiss = { showMoveDialog = false },
            onSelectFolder = { targetId ->
                showMoveDialog = false
                onMoveSelected(targetId)
            }
        )
    }

    if (showDeleteDialog) {
        ConfirmDeleteItemsDialog(
            count = selectedIds.size,
            onDismiss = { showDeleteDialog = false },
            onConfirm = {
                showDeleteDialog = false
                onDeleteSelected()
            }
        )
    }
}

@Composable
private fun SortMenuItem(label: String, selected: Boolean, onClick: () -> Unit) {
    DropdownMenuItem(
        text = {
            Text(
                text = label,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
            )
        },
        onClick = onClick
    )
}

@Composable
private fun ImportOptionCard(
    title: String,
    subtitle: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    testTag: String,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier
            .fillMaxWidth()
            .testTag(testTag)
    ) {
        Row(
            modifier = Modifier.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(
                modifier = Modifier.size(44.dp),
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.primaryContainer
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(22.dp)
                    )
                }
            }
            Spacer(modifier = Modifier.width(14.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun VaultMediaTile(
    item: VaultItemEntity,
    isSelected: Boolean,
    selectionMode: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    loadThumbnail: suspend (VaultItemEntity) -> Bitmap?
) {
    val thumb by produceState<Bitmap?>(initialValue = null, key1 = item.id, key2 = item.thumbnailFileName) {
        value = loadThumbnail(item)
    }

    val shape = RoundedCornerShape(12.dp)
    Surface(
        modifier = Modifier
            .aspectRatio(1f)
            .clip(shape)
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick
            )
            .testTag("media_tile_${item.id}"),
        shape = shape,
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = if (isSelected) BorderStroke(2.5.dp, MaterialTheme.colorScheme.primary)
        else BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            if (thumb != null) {
                Image(
                    bitmap = thumb!!.asImageBitmap(),
                    contentDescription = item.displayName,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = if (item.mediaType == VaultMediaType.VIDEO) Icons.Rounded.Videocam
                        else Icons.Rounded.Image,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
                        modifier = Modifier.size(30.dp)
                    )
                }
            }

            // Bottom subtle gradient for readable badges
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(38.dp)
                    .align(Alignment.BottomCenter)
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(Color.Transparent, Color(0xAA07090D))
                        )
                    )
            )

            if (item.isFavorite) {
                Icon(
                    imageVector = Icons.Rounded.Favorite,
                    contentDescription = "Favorite",
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(6.dp)
                        .size(16.dp)
                )
            }

            if (item.mediaType == VaultMediaType.VIDEO) {
                Surface(
                    shape = RoundedCornerShape(6.dp),
                    color = Color(0xAA07090D),
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(5.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.PlayArrow,
                            contentDescription = "Video",
                            tint = Color.White,
                            modifier = Modifier.size(12.dp)
                        )
                        Spacer(modifier = Modifier.width(2.dp))
                        Text(
                            text = formatDuration(item.durationMs),
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White
                        )
                    }
                }
            }

            if (selectionMode) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            if (isSelected) MaterialTheme.colorScheme.primary.copy(alpha = 0.18f)
                            else Color.Transparent
                        )
                )
                Icon(
                    imageVector = if (isSelected) Icons.Rounded.CheckCircle
                    else Icons.Rounded.RadioButtonUnchecked,
                    contentDescription = if (isSelected) "Selected" else "Not selected",
                    tint = if (isSelected) MaterialTheme.colorScheme.primary else Color.White,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(6.dp)
                        .size(22.dp)
                        .background(Color(0x66000000), CircleShape)
                )
            }
        }
    }
}

@Composable
private fun EmptyVaultState(
    isCompletelyEmpty: Boolean,
    onImportClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        if (isCompletelyEmpty) {
            Surface(
                modifier = Modifier.size(136.dp),
                shape = CircleShape,
                color = MaterialTheme.colorScheme.background,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.25f))
            ) {
                Image(
                    painter = painterResource(id = R.drawable.img_vault_shield_1797774870045),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxSize()
                        .clip(CircleShape)
                )
            }
        } else {
            Surface(
                modifier = Modifier.size(72.dp),
                shape = CircleShape,
                color = MaterialTheme.colorScheme.surfaceContainer
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Rounded.LinearScale,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(32.dp)
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(22.dp))
        Text(
            text = stringResource(
                if (isCompletelyEmpty) R.string.empty_vault_title else R.string.empty_filter_title
            ),
            style = MaterialTheme.typography.headlineSmall,
            color = MaterialTheme.colorScheme.onBackground,
            textAlign = TextAlign.Center
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = stringResource(
                if (isCompletelyEmpty) R.string.empty_vault_body else R.string.empty_filter_body
            ),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
        Spacer(modifier = Modifier.height(24.dp))
        Button(
            onClick = onImportClick,
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier
                .height(50.dp)
                .testTag("empty_import_cta")
        ) {
            Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(modifier = Modifier.width(8.dp))
            Text(stringResource(R.string.action_import))
        }
        if (isCompletelyEmpty) {
            Spacer(modifier = Modifier.height(14.dp))
            Text(
                text = "Zero storage permissions · Encrypted on device",
                style = MaterialTheme.typography.labelSmall,
                color = LocalVaultColors.current.verified
            )
        }
    }
}
