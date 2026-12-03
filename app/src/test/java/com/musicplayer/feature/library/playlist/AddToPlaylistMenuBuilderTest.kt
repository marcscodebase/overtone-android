package com.musicplayer.feature.library.playlist

import com.musicplayer.core.model.Playlist
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AddToPlaylistMenuBuilderTest {

    private fun playlist(
        id: String,
        name: String,
        folderName: String? = null,
        trackCount: Int = 10,
    ) = Playlist(
        id = id,
        name = name,
        trackCount = trackCount,
        isAutoSyncDownloaded = false,
        artworkUrl = null,
        folderName = folderName,
    )

    @Test
    fun rootPinsSelectedRootAndFolderPlaylistsAboveSeparatorWithFoldersFirst() {
        val playlists = listOf(
            playlist("p_root_z", "Zebra Root"),
            playlist("p_root_a", "Alpha Root"),
            playlist("p_work_1", "Cardio", folderName = "Workout"),
            playlist("p_work_2", "Lift", folderName = "Workout"),
            playlist("p_chill_1", "Ambient", folderName = "Chill"),
        )

        val state = AddToPlaylistMenuBuilder.build(
            playlists = playlists,
            selectedPlaylistIds = setOf("p_root_z", "p_work_1"),
            activeFolderName = null,
        )

        assertNull(state.activeFolder)
        // Selected playlists (both root and from folder) stick to top, sorted alphabetically
        assertEquals(listOf("Cardio", "Zebra Root"), state.addedPlaylists.map { it.name })
        assertEquals("Workout", state.addedPlaylists.first().folderName)
        assertTrue(state.showSeparator)

        // Folders listed alphabetically with live selected counts
        assertEquals(listOf("Chill", "Workout"), state.folders.map { it.folder.name })
        assertEquals(listOf(0, 1), state.folders.map { it.selectedCount })

        // Only unselected root playlists appear below folders
        assertEquals(listOf("Alpha Root"), state.remainingPlaylists.map { it.name })
    }

    @Test
    fun rootHidesSeparatorWhenNoPlaylistIsSelectedOrNothingRemains() {
        val playlists = listOf(
            playlist("p1", "Road Trip"),
            playlist("p2", "Study"),
        )

        val noneSelected = AddToPlaylistMenuBuilder.build(
            playlists = playlists,
            selectedPlaylistIds = emptySet(),
            activeFolderName = null,
        )
        assertTrue(noneSelected.addedPlaylists.isEmpty())
        assertFalse(noneSelected.showSeparator)
        assertEquals(listOf("Road Trip", "Study"), noneSelected.remainingPlaylists.map { it.name })

        val allSelected = AddToPlaylistMenuBuilder.build(
            playlists = playlists,
            selectedPlaylistIds = setOf("p1", "p2"),
            activeFolderName = null,
        )
        assertEquals(listOf("Road Trip", "Study"), allSelected.addedPlaylists.map { it.name })
        assertTrue(allSelected.remainingPlaylists.isEmpty())
        assertFalse(allSelected.showSeparator)
    }

    @Test
    fun folderSubMenuShowsOnlyThatFolderWithSelectedPinnedAtTop() {
        val playlists = listOf(
            playlist("p_root", "Root Mix"),
            playlist("p_work_b", "Running", folderName = "Workout"),
            playlist("p_work_a", "HIIT", folderName = "Workout"),
            playlist("p_work_c", "Cooldown", folderName = "Workout"),
            playlist("p_chill", "Sleep", folderName = "Chill"),
        )

        val state = AddToPlaylistMenuBuilder.build(
            playlists = playlists,
            selectedPlaylistIds = setOf("p_root", "p_work_b", "p_chill"),
            activeFolderName = "workout", // case-insensitive lookup
        )

        assertEquals("Workout", state.activeFolder?.name)
        assertTrue(state.folders.isEmpty())
        assertEquals(listOf("Running"), state.addedPlaylists.map { it.name })
        assertEquals(listOf("Cooldown", "HIIT"), state.remainingPlaylists.map { it.name })
        assertTrue(state.showSeparator)
    }

    @Test
    fun unknownActiveFolderFallsBackCleanlyToRoot() {
        val playlists = listOf(
            playlist("p1", "Focus", folderName = "Work"),
        )

        val state = AddToPlaylistMenuBuilder.build(
            playlists = playlists,
            selectedPlaylistIds = setOf("p1"),
            activeFolderName = "DeletedFolder",
        )

        assertNull(state.activeFolder)
        assertEquals(listOf("Focus"), state.addedPlaylists.map { it.name })
        assertEquals(listOf("Work"), state.folders.map { it.folder.name })
    }
}
