package com.musicplayer.feature.library.playlist

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import com.musicplayer.R
import com.musicplayer.core.designsystem.component.ArtworkCard
import com.musicplayer.core.model.Playlist
import com.musicplayer.core.model.PlaylistFolderCodec
import com.musicplayer.core.model.Track
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

@Composable
fun PlaylistNameDialog(
    title: String,
    confirmLabel: String,
    initialName: String = "",
    label: String = stringResource(R.string.playlist_name_label),
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var name by rememberSaveable(initialName) { mutableStateOf(initialName) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text(label) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(name.trim()) },
                enabled = name.isNotBlank(),
            ) {
                Text(confirmLabel)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_cancel))
            }
        },
    )
}

@Composable
fun CreatePlaylistDialog(
    existingFolders: List<String>,
    initialFolder: String? = null,
    onDismiss: () -> Unit,
    onConfirm: (name: String, folderName: String?) -> Unit,
) {
    var name by rememberSaveable { mutableStateOf("") }
    var folder by rememberSaveable(initialFolder) { mutableStateOf(initialFolder.orEmpty()) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.playlist_create_new)) },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text(stringResource(R.string.playlist_name_label)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = folder,
                    onValueChange = { folder = it },
                    label = { Text(stringResource(R.string.playlist_folder_label)) },
                    placeholder = { Text(stringResource(R.string.playlist_folder_placeholder)) },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Rounded.Folder,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                    },
                    trailingIcon = {
                        if (folder.isNotEmpty()) {
                            IconButton(onClick = { folder = "" }) {
                                Icon(
                                    imageVector = Icons.Rounded.Close,
                                    contentDescription = stringResource(R.string.action_clear),
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                    },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (existingFolders.isNotEmpty()) {
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        items(items = existingFolders, key = { it }) { existing ->
                            val selected = folder.trim().equals(existing, ignoreCase = true)
                            FilterChip(
                                selected = selected,
                                onClick = { folder = if (selected) "" else existing },
                                label = { Text(existing) },
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onConfirm(
                        name.trim(),
                        PlaylistFolderCodec.normalizeFolderName(folder),
                    )
                },
                enabled = name.isNotBlank(),
            ) {
                Text(stringResource(R.string.action_create))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_cancel))
            }
        },
    )
}

@Composable
fun MovePlaylistToFolderDialog(
    playlistName: String,
    currentFolder: String?,
    existingFolders: List<String>,
    onDismiss: () -> Unit,
    onConfirm: (folderName: String?) -> Unit,
) {
    var folder by rememberSaveable(playlistName, currentFolder) {
        mutableStateOf(currentFolder.orEmpty())
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = stringResource(R.string.playlist_move_to_folder_title, playlistName),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                OutlinedTextField(
                    value = folder,
                    onValueChange = { folder = it },
                    label = { Text(stringResource(R.string.playlist_folder_new_name_label)) },
                    placeholder = { Text(stringResource(R.string.playlist_folder_placeholder)) },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Rounded.Folder,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                    },
                    trailingIcon = {
                        if (folder.isNotEmpty()) {
                            IconButton(onClick = { folder = "" }) {
                                Icon(
                                    imageVector = Icons.Rounded.Close,
                                    contentDescription = stringResource(R.string.action_clear),
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                    },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    item(key = "no_folder_chip") {
                        FilterChip(
                            selected = folder.isBlank(),
                            onClick = { folder = "" },
                            label = { Text(stringResource(R.string.playlist_no_folder)) },
                        )
                    }
                    items(items = existingFolders, key = { it }) { existing ->
                        val selected = folder.trim().equals(existing, ignoreCase = true)
                        FilterChip(
                            selected = selected,
                            onClick = { folder = existing },
                            label = { Text(existing) },
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(PlaylistFolderCodec.normalizeFolderName(folder)) },
            ) {
                Text(stringResource(R.string.action_save))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_cancel))
            }
        },
    )
}

@Composable
fun DeletePlaylistDialog(
    playlistName: String,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.playlist_delete_title)) },
        text = { Text(stringResource(R.string.playlist_delete_message, playlistName)) },
        confirmButton = {
            Button(onClick = onConfirm) {
                Text(stringResource(R.string.action_delete))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_cancel))
            }
        },
    )
}

/**
 * Spotify-style multi-select sheet for saving a track to Favorites and one or more Playlists.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddToPlaylistSheet(
    track: Track,
    initialIsFavorite: Boolean,
    playlists: List<Playlist>,
    initialPlaylistIds: Set<String>,
    showFavoriteRow: Boolean = true,
    onDismiss: () -> Unit,
    onConfirm: (isFavorite: Boolean, selectedPlaylistIds: Set<String>) -> Unit,
    onCreateNewWithTrack: (name: String, folderName: String?) -> Unit,
) {
    var showCreateDialog by rememberSaveable { mutableStateOf(false) }
    var favoriteSelected by remember(track.id, initialIsFavorite) { mutableStateOf(initialIsFavorite) }
    var selectedPlaylistIds by remember(track.id) { mutableStateOf(initialPlaylistIds) }
    var syncedInitialMembership by remember(track.id) { mutableStateOf(false) }
    var activeFolderName by remember(track.id) { mutableStateOf<String?>(null) }
    val existingFolders = remember(playlists) { PlaylistFolderCodec.distinctFolderNames(playlists) }
    val menuState = remember(playlists, selectedPlaylistIds, activeFolderName) {
        AddToPlaylistMenuBuilder.build(
            playlists = playlists,
            selectedPlaylistIds = selectedPlaylistIds,
            activeFolderName = activeFolderName,
        )
    }
    val activeFolder = menuState.activeFolder
    val scope = rememberCoroutineScope()
    val dragOffsetY = remember { Animatable(0f) }
    val dismissThresholdPx = with(LocalDensity.current) { 96.dp.toPx() }

    LaunchedEffect(track.id, initialPlaylistIds) {
        if (!syncedInitialMembership && initialPlaylistIds.isNotEmpty()) {
            selectedPlaylistIds = initialPlaylistIds
            syncedInitialMembership = true
        }
    }

    val togglePlaylist: (String) -> Unit = { playlistId ->
        selectedPlaylistIds = if (playlistId in selectedPlaylistIds) {
            selectedPlaylistIds - playlistId
        } else {
            selectedPlaylistIds + playlistId
        }
    }

    // Use a Dialog-backed bottom sheet so ONLY the top drag handle / title area can swipe-dismiss
    // the sheet; scrolling or fast-flinging anywhere in the playlist list can never drag or close it.
    Dialog(
        onDismissRequest = {
            if (activeFolder != null) {
                activeFolderName = null
            } else {
                onDismiss()
            }
        },
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
        ),
    ) {
        val dialogWindow = (LocalView.current.parent as? DialogWindowProvider)?.window
        SideEffect {
            dialogWindow?.setDimAmount(0f)
        }

        Box(modifier = Modifier.fillMaxSize()) {
            // Scrim background: tapping outside the sheet dismisses it
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(BottomSheetDefaults.ScrimColor)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onDismiss,
                    ),
            )

            Surface(
                shape = BottomSheetDefaults.ExpandedShape,
                color = MaterialTheme.colorScheme.surface,
                contentColor = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .widthIn(max = BottomSheetDefaults.SheetMaxWidth)
                    .fillMaxWidth()
                    .offset { IntOffset(0, dragOffsetY.value.roundToInt()) }
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = {},
                    ),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding(),
                ) {
                    // Dedicated top drag-to-dismiss zone (drag handle + title + track subtitle,
                    // strictly above New Playlist / Favorites).
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .draggable(
                                state = rememberDraggableState { delta ->
                                    scope.launch {
                                        dragOffsetY.snapTo((dragOffsetY.value + delta).coerceAtLeast(0f))
                                    }
                                },
                                orientation = Orientation.Vertical,
                                onDragStopped = { velocity ->
                                    if (dragOffsetY.value > dismissThresholdPx || velocity > 1_200f) {
                                        onDismiss()
                                    } else {
                                        scope.launch {
                                            dragOffsetY.animateTo(
                                                targetValue = 0f,
                                                animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
                                            )
                                        }
                                    }
                                },
                            )
                            .padding(horizontal = 20.dp),
                    ) {
                        Box(
                            modifier = Modifier.fillMaxWidth(),
                            contentAlignment = Alignment.Center,
                        ) {
                            BottomSheetDefaults.DragHandle()
                        }
                        Text(
                            text = stringResource(
                                if (showFavoriteRow) R.string.playlist_save_to else R.string.playlist_add_to,
                            ),
                            style = MaterialTheme.typography.headlineSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "${track.title} • ${track.artistName}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Spacer(modifier = Modifier.height(14.dp))
                    }

                    FilledTonalButton(
                        onClick = { showCreateDialog = true },
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp),
                    ) {
                        Icon(Icons.Rounded.Add, contentDescription = null)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(stringResource(R.string.playlist_create_new))
                    }

                    Spacer(modifier = Modifier.height(12.dp))

                    if (activeFolder != null) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 20.dp),
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(MaterialTheme.shapes.small)
                                    .clickable { activeFolderName = null }
                                    .padding(vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                                    contentDescription = stringResource(R.string.playlist_picker_folder_back),
                                    tint = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.size(22.dp),
                                )
                                Spacer(modifier = Modifier.width(10.dp))
                                Icon(
                                    imageVector = Icons.Rounded.FolderOpen,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(20.dp),
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = activeFolder.name,
                                        style = MaterialTheme.typography.titleSmall,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    val count = activeFolder.playlists.size
                                    Text(
                                        text = "$count playlist${if (count == 1) "" else "s"}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                            HorizontalDivider(modifier = Modifier.padding(bottom = 6.dp))
                        }
                    }

                    // Recreate LazyColumn + LazyItemAnimator when navigating between root and a folder so
                    // disappearing folder items never overlap with newly composed root items.
                    key(activeFolder?.name) {
                        val listState = rememberLazyListState()
                        LazyColumn(
                            state = listState,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 240.dp, max = 360.dp),
                            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            if (showFavoriteRow && activeFolder == null) {
                                item(key = "favorites_row") {
                                    Column(modifier = Modifier.animateItem(fadeInSpec = null, fadeOutSpec = null)) {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clip(MaterialTheme.shapes.small)
                                                .clickable { favoriteSelected = !favoriteSelected }
                                                .padding(vertical = 8.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .size(44.dp)
                                                    .clip(MaterialTheme.shapes.extraSmall)
                                                    .background(MaterialTheme.colorScheme.primaryContainer),
                                                contentAlignment = Alignment.Center,
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Rounded.Favorite,
                                                    contentDescription = null,
                                                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                                    modifier = Modifier.size(22.dp),
                                                )
                                            }
                                            Spacer(modifier = Modifier.width(12.dp))
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    text = stringResource(R.string.home_favorites),
                                                    style = MaterialTheme.typography.titleSmall,
                                                    color = MaterialTheme.colorScheme.onSurface,
                                                )
                                                Text(
                                                    text = stringResource(R.string.playlist_liked_songs_subtitle),
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                )
                                            }
                                            Icon(
                                                imageVector = if (favoriteSelected) {
                                                    Icons.Rounded.CheckCircle
                                                } else {
                                                    Icons.Rounded.RadioButtonUnchecked
                                                },
                                                contentDescription = null,
                                                tint = if (favoriteSelected) {
                                                    MaterialTheme.colorScheme.primary
                                                } else {
                                                    MaterialTheme.colorScheme.onSurfaceVariant
                                                },
                                            )
                                        }
                                        HorizontalDivider(modifier = Modifier.padding(vertical = 6.dp))
                                    }
                                }
                            }

                            if (menuState.addedPlaylists.isNotEmpty()) {
                                item(key = "added_playlists_header") {
                                    Text(
                                        text = stringResource(R.string.playlist_picker_saved_section),
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier
                                            .padding(top = 2.dp, bottom = 2.dp)
                                            .animateItem(fadeInSpec = null, fadeOutSpec = null),
                                    )
                                }
                                items(
                                    items = menuState.addedPlaylists,
                                    key = { it.id },
                                ) { playlist ->
                                    AddToPlaylistRow(
                                        playlist = playlist,
                                        isChecked = true,
                                        showFolderTag = activeFolder == null,
                                        onClick = { togglePlaylist(playlist.id) },
                                        modifier = Modifier.animateItem(fadeInSpec = null, fadeOutSpec = null),
                                    )
                                }
                            }

                            if (menuState.showSeparator) {
                                item(key = "added_playlists_separator") {
                                    Column(modifier = Modifier.animateItem(fadeInSpec = null, fadeOutSpec = null)) {
                                        HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
                                        Text(
                                            text = stringResource(
                                                if (menuState.folders.isNotEmpty()) {
                                                    R.string.playlist_picker_folders_and_playlists_section
                                                } else {
                                                    R.string.playlist_picker_other_section
                                                },
                                            ),
                                            style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.padding(bottom = 2.dp),
                                        )
                                    }
                                }
                            }

                            if (menuState.folders.isNotEmpty()) {
                                items(
                                    items = menuState.folders,
                                    key = { "folder:${it.folder.name.lowercase()}" },
                                ) { entry ->
                                    AddToPlaylistFolderRow(
                                        entry = entry,
                                        onClick = { activeFolderName = entry.folder.name },
                                        modifier = Modifier.animateItem(fadeInSpec = null, fadeOutSpec = null),
                                    )
                                }
                            }

                            items(
                                items = menuState.remainingPlaylists,
                                key = { it.id },
                            ) { playlist ->
                                AddToPlaylistRow(
                                    playlist = playlist,
                                    isChecked = false,
                                    showFolderTag = activeFolder == null,
                                    onClick = { togglePlaylist(playlist.id) },
                                    modifier = Modifier.animateItem(fadeInSpec = null, fadeOutSpec = null),
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(8.dp))
                    Button(
                        onClick = { onConfirm(favoriteSelected, selectedPlaylistIds) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp)
                            .height(48.dp),
                    ) {
                        Text(stringResource(R.string.action_done))
                    }
                    Spacer(modifier = Modifier.height(12.dp))
                }
            }
        }
    }

    if (showCreateDialog) {
        CreatePlaylistDialog(
            existingFolders = existingFolders,
            initialFolder = activeFolder?.name,
            onDismiss = { showCreateDialog = false },
            onConfirm = { name, folderName ->
                showCreateDialog = false
                onCreateNewWithTrack(name, folderName)
            },
        )
    }
}

@Composable
private fun AddToPlaylistRow(
    playlist: Playlist,
    isChecked: Boolean,
    showFolderTag: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val subtitle = listOfNotNull(
        playlist.folderName.takeIf { showFolderTag },
        "${playlist.trackCount} songs",
    ).joinToString(" • ")

    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.small)
            .clickable(onClick = onClick)
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ArtworkCard(
            imageUrl = playlist.artworkUrl,
            contentDescription = playlist.name,
            fallbackIcon = Icons.AutoMirrored.Rounded.QueueMusic,
            fallbackIconSize = 20.dp,
            modifier = Modifier.size(44.dp),
        )
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = playlist.name,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Icon(
            imageVector = if (isChecked) {
                Icons.Rounded.CheckCircle
            } else {
                Icons.Rounded.RadioButtonUnchecked
            },
            contentDescription = null,
            tint = if (isChecked) {
                MaterialTheme.colorScheme.primary
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
        )
    }
}

@Composable
private fun AddToPlaylistFolderRow(
    entry: AddToPlaylistFolderEntry,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val count = entry.totalPlaylistCount
    val countLabel = "$count playlist${if (count == 1) "" else "s"}"
    val subtitle = if (entry.selectedCount > 0) {
        "${entry.selectedCount} saved • $countLabel"
    } else {
        countLabel
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.small)
            .clickable(onClick = onClick)
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(44.dp)
                .clip(MaterialTheme.shapes.extraSmall)
                .background(MaterialTheme.colorScheme.secondaryContainer),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Rounded.Folder,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSecondaryContainer,
                modifier = Modifier.size(22.dp),
            )
        }
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = entry.folder.name,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = if (entry.selectedCount > 0) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Icon(
            imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
