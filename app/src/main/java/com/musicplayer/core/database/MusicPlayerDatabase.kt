package com.musicplayer.core.database

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.musicplayer.core.database.dao.AlbumDao
import com.musicplayer.core.database.dao.ArtistDao
import com.musicplayer.core.database.dao.DownloadDao
import com.musicplayer.core.database.dao.LyricsCacheDao
import com.musicplayer.core.database.dao.PendingSyncActionDao
import com.musicplayer.core.database.dao.PlaybackQueueDao
import com.musicplayer.core.database.dao.PlaylistDao
import com.musicplayer.core.database.dao.TrackDao
import com.musicplayer.core.database.entity.AlbumEntity
import com.musicplayer.core.database.entity.ArtistEntity
import com.musicplayer.core.database.entity.DownloadRecordEntity
import com.musicplayer.core.database.entity.DownloadRefEntity
import com.musicplayer.core.database.entity.LyricsCacheEntity
import com.musicplayer.core.database.entity.LyricsFtsEntity
import com.musicplayer.core.database.entity.PendingSyncActionEntity
import com.musicplayer.core.database.entity.PlaybackQueueEntity
import com.musicplayer.core.database.entity.PlaylistEntity
import com.musicplayer.core.database.entity.PlaylistTrackCrossRef
import com.musicplayer.core.database.entity.TrackEntity

@Database(
    entities = [
        TrackEntity::class,
        AlbumEntity::class,
        ArtistEntity::class,
        PlaylistEntity::class,
        PlaylistTrackCrossRef::class,
        DownloadRecordEntity::class,
        DownloadRefEntity::class,
        PlaybackQueueEntity::class,
        PendingSyncActionEntity::class,
        LyricsCacheEntity::class,
        LyricsFtsEntity::class,
    ],
    version = 8,
    exportSchema = true,
)
@TypeConverters(DatabaseConverters::class)
abstract class MusicPlayerDatabase : RoomDatabase() {
    abstract fun trackDao(): TrackDao
    abstract fun albumDao(): AlbumDao
    abstract fun artistDao(): ArtistDao
    abstract fun playlistDao(): PlaylistDao
    abstract fun downloadDao(): DownloadDao
    abstract fun playbackQueueDao(): PlaybackQueueDao
    abstract fun pendingSyncActionDao(): PendingSyncActionDao
    abstract fun lyricsCacheDao(): LyricsCacheDao

    companion object {
        const val DATABASE_NAME = "music_player.db"

        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE playlists ADD COLUMN folderName TEXT DEFAULT NULL")
                // Remove legacy duplicate playlist rows stored with undashed 32-char Jellyfin IDs
                db.execSQL("DELETE FROM playlist_tracks WHERE playlistId NOT LIKE '%-%'")
                db.execSQL("DELETE FROM playlists WHERE id NOT LIKE '%-%'")
            }
        }

        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE tracks ADD COLUMN artistsJson TEXT DEFAULT NULL")
            }
        }

        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE tracks ADD COLUMN year INTEGER DEFAULT NULL")
                db.execSQL("ALTER TABLE tracks ADD COLUMN premiereDate INTEGER DEFAULT NULL")
                db.execSQL("ALTER TABLE albums ADD COLUMN premiereDate INTEGER DEFAULT NULL")
            }
        }

        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE tracks ADD COLUMN genresJson TEXT DEFAULT NULL")
                db.execSQL("ALTER TABLE albums ADD COLUMN genresJson TEXT DEFAULT NULL")
            }
        }

        val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE tracks ADD COLUMN albumPrimaryImageTag TEXT DEFAULT NULL")
                db.execSQL("ALTER TABLE tracks ADD COLUMN hasOwnPrimaryImage INTEGER NOT NULL DEFAULT 0")
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `lyrics_cache` (
                        `trackId` TEXT NOT NULL,
                        `lyricsJson` TEXT,
                        `isSynced` INTEGER NOT NULL,
                        `source` TEXT NOT NULL,
                        `cachedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`trackId`)
                    )
                    """.trimIndent(),
                )
            }
        }

        val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE tracks ADD COLUMN origin TEXT NOT NULL DEFAULT 'JELLYFIN'")
                db.execSQL("ALTER TABLE tracks ADD COLUMN localUri TEXT DEFAULT NULL")
                db.execSQL("ALTER TABLE albums ADD COLUMN origin TEXT NOT NULL DEFAULT 'JELLYFIN'")
                db.execSQL("ALTER TABLE artists ADD COLUMN origin TEXT NOT NULL DEFAULT 'JELLYFIN'")
                db.execSQL(
                    "ALTER TABLE download_records ADD COLUMN isAppManaged INTEGER NOT NULL DEFAULT 1",
                )
            }
        }

        val MIGRATION_7_8 = object : Migration(7, 8) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE lyrics_cache ADD COLUMN plainText TEXT DEFAULT NULL")
                db.execSQL(
                    "CREATE VIRTUAL TABLE IF NOT EXISTS `lyrics_fts` USING FTS4(" +
                        "`trackId` TEXT NOT NULL, `plainText` TEXT NOT NULL, tokenize=unicode61)",
                )
            }
        }
    }
}
