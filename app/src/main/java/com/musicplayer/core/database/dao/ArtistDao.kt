package com.musicplayer.core.database.dao

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import com.musicplayer.core.database.deleteUnseenLocalIds
import com.musicplayer.core.database.entity.ArtistEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface ArtistDao {

    @Query("SELECT * FROM artists ORDER BY name COLLATE NOCASE ASC")
    fun observeAll(): Flow<List<ArtistEntity>>

    @Query("SELECT id FROM artists")
    suspend fun getAllIds(): List<String>

    @Query("SELECT * FROM artists WHERE id = :artistId")
    fun observeById(artistId: String): Flow<ArtistEntity?>

    @Query("SELECT * FROM artists WHERE id = :artistId")
    suspend fun getById(artistId: String): ArtistEntity?

    @Query("SELECT * FROM artists WHERE id IN (:artistIds)")
    suspend fun getByIds(artistIds: List<String>): List<ArtistEntity>

    @Upsert
    suspend fun upsertAll(artists: List<ArtistEntity>)

    @Query("UPDATE artists SET isFavorite = :isFavorite WHERE id = :artistId")
    suspend fun setFavorite(artistId: String, isFavorite: Boolean)

    @Query("SELECT id FROM artists WHERE isFavorite = 1")
    suspend fun getFavoriteIds(): List<String>

    @Query("DELETE FROM artists WHERE id IN (:ids)")
    suspend fun deleteByIds(ids: List<String>)

    @Transaction
    suspend fun pruneStaleArtists(validIds: Set<String>) {
        val localIds = getLocalIds().toSet()
        val staleIds = getAllIds().filterNot { it in validIds || it in localIds }
        staleIds.chunked(500).forEach { chunk ->
            deleteByIds(chunk)
        }
    }

    @Query("SELECT id FROM artists WHERE origin = 'LOCAL'")
    suspend fun getLocalIds(): List<String>

    @Transaction
    suspend fun pruneLocalArtists(seenIds: List<String>) {
        deleteUnseenLocalIds(
            localIds = getLocalIds(),
            seenIds = seenIds,
            deleteIds = { chunk -> deleteByIds(chunk) },
        )
    }

    @Query("DELETE FROM artists")
    suspend fun clearAll()
}
