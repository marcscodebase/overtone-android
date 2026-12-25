package com.musicplayer.core.database.dao

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import com.musicplayer.core.database.entity.LyricsCacheEntity
import com.musicplayer.core.search.SearchTextNormalizer
import kotlinx.coroutines.flow.Flow

data class LyricsFtsRow(
    val trackId: String,
    val plainText: String,
)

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

    @Query("INSERT INTO lyrics_fts(trackId, plainText) VALUES (:trackId, :plainText)")
    suspend fun insertFts(trackId: String, plainText: String)

    @Query("DELETE FROM lyrics_fts WHERE trackId = :trackId")
    suspend fun deleteFts(trackId: String)

    @Query("DELETE FROM lyrics_fts")
    suspend fun clearAllFts()

    @Transaction
    suspend fun upsertWithFts(entry: LyricsCacheEntity) {
        upsert(entry)
        deleteFts(entry.trackId)
        val plainText = entry.plainText
        if (!plainText.isNullOrBlank()) {
            val indexText = SearchTextNormalizer.buildFtsIndexText(plainText)
            if (indexText.isNotBlank()) {
                insertFts(entry.trackId, indexText)
            }
        }
    }

    @Transaction
    suspend fun deleteWithFts(trackId: String) {
        deleteByTrackId(trackId)
        deleteFts(trackId)
    }

    @Transaction
    suspend fun clearAllWithFts() {
        clearAll()
        clearAllFts()
    }

    // Match only normalized lyrics_fts.plainText for active tracks, returning readable text for snippets.
    @Query(
        "SELECT lyrics_fts.trackId, COALESCE(lyrics_cache.plainText, lyrics_fts.plainText) AS plainText " +
            "FROM lyrics_fts " +
            "INNER JOIN tracks ON tracks.id = lyrics_fts.trackId " +
            "LEFT JOIN lyrics_cache ON lyrics_cache.trackId = lyrics_fts.trackId " +
            "WHERE lyrics_fts.plainText MATCH :ftsQuery " +
            "LIMIT :limit",
    )
    suspend fun searchLyricsFts(ftsQuery: String, limit: Int = 40): List<LyricsFtsRow>

    @Query(
        "SELECT COUNT(*) FROM lyrics_cache lc " +
            "INNER JOIN tracks t ON t.id = lc.trackId " +
            "WHERE lc.plainText IS NOT NULL AND lc.plainText != '' " +
            "AND t.hasLyrics = 1 AND t.origin <> 'LOCAL'",
    )
    fun observeIndexedCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM tracks WHERE hasLyrics = 1 AND origin <> 'LOCAL'")
    fun observeEligibleLyricsCount(): Flow<Int>

    @Query(
        "SELECT t.id FROM tracks t LEFT JOIN lyrics_cache lc ON lc.trackId = t.id " +
            "WHERE t.hasLyrics = 1 AND t.origin <> 'LOCAL' AND (" +
            "lc.trackId IS NULL OR ((lc.lyricsJson IS NULL OR lc.lyricsJson = '') " +
            "AND lc.cachedAt < :staleBefore)) LIMIT :limit",
    )
    suspend fun getTrackIdsNeedingLyricsIndex(
        limit: Int = 50,
        staleBefore: Long = 0L,
    ): List<String>

    @Query(
        "SELECT * FROM lyrics_cache WHERE lyricsJson IS NOT NULL AND lyricsJson != '' " +
            "AND (plainText IS NULL OR plainText = '') LIMIT :limit",
    )
    suspend fun getLegacyEntriesMissingPlainText(limit: Int = 100): List<LyricsCacheEntity>
}
