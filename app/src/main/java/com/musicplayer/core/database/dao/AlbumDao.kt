package com.musicplayer.core.database.dao

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import com.musicplayer.core.database.deleteUnseenLocalIds
import com.musicplayer.core.database.entity.AlbumEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface AlbumDao {

    @Query("SELECT * FROM albums ORDER BY title COLLATE NOCASE ASC")
    fun observeAll(): Flow<List<AlbumEntity>>

    @Query("SELECT id FROM albums")
    suspend fun getAllIds(): List<String>

    @Query("SELECT * FROM albums ORDER BY dateAdded DESC LIMIT :limit")
    fun observeRecentlyAdded(limit: Int = 20): Flow<List<AlbumEntity>>

    @Query("SELECT * FROM albums WHERE artistId = :artistId ORDER BY COALESCE(premiereDate, 0) DESC, COALESCE(year, 0) DESC, title COLLATE NOCASE ASC")
    fun observeByArtist(artistId: String): Flow<List<AlbumEntity>>

    @Query("SELECT * FROM albums WHERE id = :albumId")
    fun observeById(albumId: String): Flow<AlbumEntity?>

    @Query("SELECT * FROM albums WHERE id = :albumId")
    suspend fun getById(albumId: String): AlbumEntity?

    @Query("SELECT * FROM albums WHERE id IN (:albumIds)")
    suspend fun getByIds(albumIds: List<String>): List<AlbumEntity>

    @Upsert
    suspend fun upsertAll(albums: List<AlbumEntity>)

    @Query("UPDATE albums SET isFavorite = :isFavorite WHERE id = :albumId")
    suspend fun setFavorite(albumId: String, isFavorite: Boolean)

    @Query("SELECT id FROM albums WHERE isFavorite = 1")
    suspend fun getFavoriteIds(): List<String>

    @Query("DELETE FROM albums WHERE id IN (:ids)")
    suspend fun deleteByIds(ids: List<String>)

    @Transaction
    suspend fun pruneStaleAlbums(validIds: Set<String>) {
        val localIds = getLocalIds().toSet()
        val staleIds = getAllIds().filterNot { it in validIds || it in localIds }
        staleIds.chunked(500).forEach { chunk ->
            deleteByIds(chunk)
        }
    }

    @Query("SELECT id FROM albums WHERE origin = 'LOCAL'")
    suspend fun getLocalIds(): List<String>

    @Transaction
    suspend fun pruneLocalAlbums(seenIds: List<String>) {
        deleteUnseenLocalIds(
            localIds = getLocalIds(),
            seenIds = seenIds,
            deleteIds = { chunk -> deleteByIds(chunk) },
        )
    }

    @Query("DELETE FROM albums")
    suspend fun clearAll()
}
