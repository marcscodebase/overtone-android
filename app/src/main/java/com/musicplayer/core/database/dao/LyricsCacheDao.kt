package com.musicplayer.core.database.dao

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import com.musicplayer.core.database.entity.LyricsCacheEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface LyricsCacheDao {

    @Query("SELECT * FROM lyrics_cache WHERE trackId = :trackId")
    suspend fun getByTrackId(trackId: String): LyricsCacheEntity?

    @Query("SELECT COUNT(*) FROM lyrics_cache WHERE lyricsJson IS NOT NULL")
    fun observeCachedCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM lyrics_cache WHERE lyricsJson IS NOT NULL")
    suspend fun getCachedCount(): Int

    @Upsert
    suspend fun upsert(entry: LyricsCacheEntity)

    @Query("DELETE FROM lyrics_cache WHERE trackId = :trackId")
    suspend fun deleteByTrackId(trackId: String)

    @Query("DELETE FROM lyrics_cache")
    suspend fun clearAll()
}
