package com.musicplayer.feature.library.playlist

import com.musicplayer.core.model.Playlist
import com.musicplayer.core.model.PlaylistFolderCodec
import com.musicplayer.core.model.PlaylistFolderGroup

data class AddToPlaylistFolderEntry(
    val folder: PlaylistFolderGroup,
    val selectedCount: Int,
) {
    val totalPlaylistCount: Int get() = folder.playlists.size
}

data class AddToPlaylistMenuState(
    val activeFolder: PlaylistFolderGroup?,
    val addedPlaylists: List<Playlist>,
    val folders: List<AddToPlaylistFolderEntry>,
    val remainingPlaylists: List<Playlist>,
) {
    val hasBrowseSection: Boolean
        get() = folders.isNotEmpty() || remainingPlaylists.isNotEmpty()

    val showSeparator: Boolean
        get() = addedPlaylists.isNotEmpty() && hasBrowseSection
}

/**
 * Pure list builder for the "Save to Favorites & Playlists" menu.
 *
 * - At root level: pins every selected playlist (including ones inside folders) to the top,
 *   followed by a separator, then folders alphabetically, then remaining unselected root playlists.
 * - Inside a folder sub-menu: shows that folder's playlists with selected ones pinned to the top
 *   and separated from unselected playlists in the folder.
 */
object AddToPlaylistMenuBuilder {

    fun build(
        playlists: List<Playlist>,
        selectedPlaylistIds: Set<String>,
        activeFolderName: String?,
    ): AddToPlaylistMenuState {
        val (groupedFolders, rootPlaylists) = PlaylistFolderCodec.groupPlaylists(playlists)
        val resolvedFolder = activeFolderName?.let { target ->
            groupedFolders.firstOrNull { it.name.equals(target, ignoreCase = true) }
        }

        if (resolvedFolder != null) {
            val (addedInFolder, remainingInFolder) = resolvedFolder.playlists
                .sortedBy { it.name.lowercase() }
                .partition { it.id in selectedPlaylistIds }
            return AddToPlaylistMenuState(
                activeFolder = resolvedFolder,
                addedPlaylists = addedInFolder,
                folders = emptyList(),
                remainingPlaylists = remainingInFolder,
            )
        }

        val addedAll = playlists
            .filter { it.id in selectedPlaylistIds }
            .sortedBy { it.name.lowercase() }

        val folderEntries = groupedFolders.map { folder ->
            AddToPlaylistFolderEntry(
                folder = folder,
                selectedCount = folder.playlists.count { it.id in selectedPlaylistIds },
            )
        }

        val remainingRoot = rootPlaylists
            .filterNot { it.id in selectedPlaylistIds }

        return AddToPlaylistMenuState(
            activeFolder = null,
            addedPlaylists = addedAll,
            folders = folderEntries,
            remainingPlaylists = remainingRoot,
        )
    }
}
