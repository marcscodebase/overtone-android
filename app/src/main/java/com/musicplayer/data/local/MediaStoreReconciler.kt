package com.musicplayer.data.local

import androidx.room.withTransaction
import com.musicplayer.core.common.AppDispatcher
import com.musicplayer.core.common.Dispatcher
import com.musicplayer.core.database.MusicPlayerDatabase
import com.musicplayer.core.database.dao.AlbumDao
import com.musicplayer.core.database.dao.ArtistDao
import com.musicplayer.core.database.dao.DownloadDao
import com.musicplayer.core.database.chunkedForSqlite
import com.musicplayer.core.database.dao.TrackDao
import com.musicplayer.core.database.entity.AlbumEntity
import com.musicplayer.core.database.entity.ArtistEntity
import com.musicplayer.core.database.entity.DownloadRecordEntity
import com.musicplayer.core.database.entity.DownloadRefEntity
import com.musicplayer.core.database.entity.TrackEntity
import com.musicplayer.core.model.DownloadOwnerType
import com.musicplayer.core.model.DownloadQualityMode
import com.musicplayer.core.model.DownloadStatus
import com.musicplayer.core.model.LocalMediaId
import com.musicplayer.core.model.TranscodeSource
import com.musicplayer.core.model.TrackOrigin
import com.musicplayer.data.repository.LyricsRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import java.security.MessageDigest
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

data class ReconcileResult(
    val removedMissingCount: Int = 0,
    val adoptedExistingCount: Int = 0,
    val deduplicatedCount: Int = 0,
    val importedLocalCount: Int = 0,
    val removedLocalCount: Int = 0,
)

/**
 * Reconciles Room records against the public MediaStore:
 * 1. Prunes Room records whose files were deleted externally.
 * 2. Adopts verified local copies in `Music/` (and legacy `Music/Overtone/`) for Jellyfin tracks.
 * 3. Imports audio that exists only on the device as local library tracks (`TrackOrigin.LOCAL`).
 *
 * Ownership is strictly enforced: files are only ever removed from disk when they are proven to
 * be app-managed. Untagged user files are never deleted by reconcile or by the storage manager.
 */
@Singleton
class MediaStoreReconciler @Inject constructor(
    private val database: MusicPlayerDatabase,
    private val downloadDao: DownloadDao,
    private val trackDao: TrackDao,
    private val albumDao: AlbumDao,
    private val artistDao: ArtistDao,
    private val mediaStoreAudioWriter: MediaStoreAudioWriter,
    private val lyricsRepository: LyricsRepository,
    @param:Dispatcher(AppDispatcher.IO) private val ioDispatcher: CoroutineDispatcher,
) {
    @Volatile
    private var lastLocalScanAtMs: Long = 0L

    @Volatile
    private var hasCompletedLibrarySync: Boolean = false

    /**
     * Marks the Jellyfin catalog as fully synced at least once. Local-only import is deferred
     * until then so a fresh install cannot import the whole Music/ tree as synthetic duplicates
     * while the first library sync is still running.
     */
    fun onLibrarySyncCompleted() {
        hasCompletedLibrarySync = true
    }

    suspend fun reconcile(forceLocalScan: Boolean = false): ReconcileResult = withContext(ioDispatcher) {
        // 1. Remove Room records whose MediaStore URI no longer exists on disk
        val completedRecords = downloadDao.getCompletedRecords()
        var removedCount = 0
        for (record in completedRecords) {
            if (!mediaStoreAudioWriter.exists(record.mediaStoreUri)) {
                downloadDao.deleteAllRefsForTrack(record.trackId)
                downloadDao.deleteRecord(record.trackId)
                removedCount++
            }
        }

        val now = System.currentTimeMillis()
        if (!forceLocalScan &&
            lastLocalScanAtMs != 0L &&
            now - lastLocalScanAtMs < LOCAL_SCAN_THROTTLE_MS
        ) {
            return@withContext ReconcileResult(removedMissingCount = removedCount)
        }
        lastLocalScanAtMs = now

        val tracks = trackDao.getAllSnapshot()
        val scannedFiles = mediaStoreAudioWriter.scanMusicLibrary().filter {
            it.sizeBytes >= MIN_VALID_FILE_BYTES
        }

        val jellyfinTracks = tracks.filter { it.origin != TrackOrigin.LOCAL }
        val existingLocalTracks = tracks.filter { it.origin == TrackOrigin.LOCAL }
        val shouldImportLocal = forceLocalScan || hasCompletedLibrarySync
        val recordsById = downloadDao.getAllRecordsSnapshot().associateBy { it.trackId }
        val recordsByUri = recordsById.values
            .mapNotNull { record ->
                record.mediaStoreUri
                    ?.takeIf { it.isNotBlank() }
                    ?.let { normalizeUri(it) to record }
            }
            .toMap()

        if (scannedFiles.isEmpty()) {
            // Never mass-delete local rows on an empty scan: the query can fail transiently or
            // audio permission may have been revoked. Only prune when we can actually read audio.
            if (!shouldImportLocal || !mediaStoreAudioWriter.hasAudioReadPermission()) {
                return@withContext ReconcileResult(removedMissingCount = removedCount)
            }
            val missingLocalIds = existingLocalTracks
                .filterNot { mediaStoreAudioWriter.exists(it.localUri) }
                .map { it.id }
            if (missingLocalIds.isNotEmpty()) {
                database.withTransaction {
                    missingLocalIds.chunkedForSqlite().forEach { chunk ->
                        trackDao.deleteByIds(chunk)
                    }
                }
            }
            val remainingLocal = existingLocalTracks.filterNot { it.id in missingLocalIds }
            pruneLocalRows(
                seenTrackIds = remainingLocal.mapTo(HashSet()) { it.id },
                seenAlbumIds = remainingLocal.mapNotNullTo(HashSet()) { it.albumId },
                seenArtistIds = remainingLocal.mapNotNullTo(HashSet()) { it.artistId },
            )
            return@withContext ReconcileResult(
                removedMissingCount = removedCount,
                removedLocalCount = missingLocalIds.size,
            )
        }

        val extensionsSeen = scannedFiles.mapTo(mutableSetOf()) { it.extension.ifEmpty { "flac" } }
        val tracksByPathKey = HashMap<String, MutableList<TrackEntity>>(jellyfinTracks.size)
        val tracksByTitle = HashMap<String, MutableList<TrackEntity>>(jellyfinTracks.size)

        for (track in jellyfinTracks) {
            for (ext in extensionsSeen) {
                val target = MediaStorePathBuilder.build(
                    artistName = track.artistName,
                    albumName = track.albumName,
                    title = track.title,
                    trackNumber = track.trackNumber,
                    discNumber = track.discNumber,
                    extension = ext,
                )
                tracksByPathKey.getOrPut(pathKey(target.relativePath, target.displayName)) {
                    mutableListOf()
                } += track
            }
            tracksByTitle.getOrPut(LocalLibraryMatcher.normalize(track.title)) {
                mutableListOf()
            } += track
        }

        val existingLocalByUri = existingLocalTracks
            .mapNotNull { track -> track.localUri?.let { normalizeUri(it) to track } }
            .toMap()
        val existingLocalById = existingLocalTracks.associateBy { it.id }
        val seenLocalTrackIds = linkedSetOf<String>()
        val seenLocalTracks = linkedMapOf<String, TrackEntity>()
        val localTracksToUpsert = mutableListOf<TrackEntity>()
        val matchedByTrackId = linkedMapOf<String, MutableList<ScannedMediaStoreAudio>>()
        val usedUris = recordsByUri.keys.toMutableSet()
        var adoptedCount = 0

        for (file in scannedFiles) {
            val uriKey = normalizeUri(file.contentUri)
            // Legacy Music/Overtone/<Artist>/<Album>/<Track> maps onto the new root for lookups.
            val legacyPrefix = "${MediaStorePathBuilder.LEGACY_ROOT_RELATIVE_PATH}/"
            val legacyIndex = file.relativePath.indexOf(legacyPrefix, ignoreCase = true)
            val lookupPath = if (legacyIndex >= 0) {
                MediaStorePathBuilder.ROOT_RELATIVE_PATH + "/" +
                    file.relativePath.substring(legacyIndex + legacyPrefix.length)
            } else {
                file.relativePath
            }
            val pathCandidate = tracksByPathKey[pathKey(lookupPath, file.baseDisplayName)]
                ?.firstOrNull { OfflineFileVerifier.verifyFileMatchesTrack(file, it) }

            val metadata = if (pathCandidate == null) LocalTrackMetadataParser.from(file) else null
            val looseCandidate = pathCandidate ?: metadata?.let { meta ->
                LocalLibraryMatcher.findLooseMatch(
                    file = file,
                    metadata = meta,
                    candidates = tracksByTitle[
                        LocalLibraryMatcher.normalize(meta.title),
                    ].orEmpty(),
                )
            }

            if (looseCandidate != null) {
                matchedByTrackId.getOrPut(looseCandidate.id) { mutableListOf() } += file
                usedUris += uriKey
                continue
            }

            // Local-only import waits for the first completed Jellyfin library sync so a fresh
            // install cannot race the initial sync and import the whole library twice.
            if (!shouldImportLocal) continue

            // Already owned by a Jellyfin download record: never import it a second time.
            if (uriKey in usedUris) continue

            val localId = localTrackId(file)
            val existing = existingLocalById[localId] ?: existingLocalByUri[uriKey]
            val localEntity = buildLocalTrackEntity(
                file = file,
                metadata = metadata ?: LocalTrackMetadataParser.from(file),
                id = existing?.id ?: localId,
                existing = existing,
            )
            seenLocalTrackIds += localEntity.id
            seenLocalTracks[localEntity.id] = localEntity
            if (existing != localEntity) {
                localTracksToUpsert += localEntity
            }
            usedUris += uriKey
        }

        // 2. Adopt local copies for Jellyfin tracks (and de-duplicate only app-managed files)
        val jellyfinTracksById = jellyfinTracks.associateBy { it.id }
        val indexCandidates = mutableListOf<Pair<String, String>>()
        var deduplicatedCount = 0
        for ((trackId, candidates) in matchedByTrackId) {
            jellyfinTracksById[trackId] ?: continue
            val canonical = OfflineFileVerifier.chooseCanonicalFile(candidates) ?: continue
            val existing = recordsById[trackId]

            val canonicalRecord = recordsByUri[normalizeUri(canonical.contentUri)]
            if (candidates.size > 1 && canonicalRecord?.isAppManaged == true) {
                val canonicalSha = mediaStoreAudioWriter.computeContentSha256(canonical.contentUri)
                for (other in candidates) {
                    if (other.contentUri == canonical.contentUri) continue
                    val otherRecord = recordsByUri[normalizeUri(other.contentUri)]
                    val isManagedAppFile = (otherRecord != null &&
                        otherRecord.isAppManaged &&
                        otherRecord.trackId == trackId) ||
                        isTaggedAsAppFile(other, trackId)
                    if (!isManagedAppFile) continue

                    val sameQuality = AudioTagInspector.inferQuality(
                        other.inspectedTags,
                        other.extension,
                        other.sizeBytes,
                        other.durationMs,
                    ) == AudioTagInspector.inferQuality(
                        canonical.inspectedTags,
                        canonical.extension,
                        canonical.sizeBytes,
                        canonical.durationMs,
                    )
                    if (!sameQuality) continue

                    val otherSha = if (canonicalSha != null) {
                        mediaStoreAudioWriter.computeContentSha256(other.contentUri)
                    } else {
                        null
                    }
                    val confirmedDuplicate = other.isDuplicateNumberedName ||
                        (canonicalSha != null && canonicalSha == otherSha)
                    if (confirmedDuplicate && mediaStoreAudioWriter.delete(other.contentUri)) {
                        deduplicatedCount++
                    }
                }
            }

            val shouldAdoptOrUpdate = existing == null ||
                existing.status == DownloadStatus.FAILED ||
                (existing.status == DownloadStatus.COMPLETED &&
                    !mediaStoreAudioWriter.exists(existing.mediaStoreUri))

            if (shouldAdoptOrUpdate) {
                val quality = AudioTagInspector.inferQuality(
                    inspectedTags = canonical.inspectedTags,
                    extension = canonical.extension,
                    sizeBytes = canonical.sizeBytes,
                    durationMs = canonical.durationMs,
                )
                val adoptedRecord = recordForFile(
                    trackId = trackId,
                    file = canonical,
                    quality = quality,
                    isAppManaged = isProvenAppManaged(canonical, trackId, existing),
                )
                database.withTransaction {
                    downloadDao.upsertRecord(adoptedRecord)
                    if (downloadDao.countRefsForTrack(trackId) == 0) {
                        downloadDao.upsertRef(
                            DownloadRefEntity(
                                trackId = trackId,
                                ownerType = DownloadOwnerType.TRACK,
                                ownerId = trackId,
                            ),
                        )
                    }
                }
                if (existing == null || existing.status != DownloadStatus.COMPLETED) {
                    adoptedCount++
                }
            }
            indexCandidates += trackId to canonical.contentUri
        }

        // 3. Persist local-only tracks and their synthetic albums/artists
        val removedLocalCount = if (!shouldImportLocal) {
            0
        } else {
            if (localTracksToUpsert.isNotEmpty()) {
                trackDao.upsertAll(localTracksToUpsert)
            }
            val localAlbums = mergeLocalAlbums(buildLocalAlbums(seenLocalTracks.values))
            val localArtists = mergeLocalArtists(buildLocalArtists(seenLocalTracks.values))
            if (localAlbums.isNotEmpty()) albumDao.upsertAll(localAlbums)
            if (localArtists.isNotEmpty()) artistDao.upsertAll(localArtists)

            val removedLocal = pruneLocalRows(
                seenTrackIds = seenLocalTrackIds,
                seenAlbumIds = localAlbums.mapTo(HashSet()) { it.id },
                seenArtistIds = localArtists.mapTo(HashSet()) { it.id },
            )
            seenLocalTracks.values.forEach { track ->
                val uri = track.localUri
                if (!uri.isNullOrBlank()) {
                    indexCandidates += track.id to uri
                }
            }
            removedLocal
        }

        // Best-effort embedded lyrics indexing for local/reconciled files.
        for ((trackId, contentUri) in indexCandidates) {
            try {
                lyricsRepository.indexEmbeddedLyrics(trackId, contentUri)
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (_: Throwable) {
                // Best effort only.
            }
        }

        ReconcileResult(
            removedMissingCount = removedCount,
            adoptedExistingCount = adoptedCount,
            deduplicatedCount = deduplicatedCount,
            importedLocalCount = localTracksToUpsert.count { it.id !in existingLocalById },
            removedLocalCount = removedLocalCount,
        )
    }

    private suspend fun pruneLocalRows(
        seenTrackIds: Set<String>,
        seenAlbumIds: Set<String>,
        seenArtistIds: Set<String>,
    ): Int {
        val localTracksBefore = trackDao.getLocalIds()
        val removed = localTracksBefore.count { it !in seenTrackIds }
        if (localTracksBefore.isNotEmpty()) {
            trackDao.pruneLocalTracks(seenTrackIds.toList().ifEmpty { listOf(NO_ID) })
        }
        albumDao.pruneLocalAlbums(seenAlbumIds.toList().ifEmpty { listOf(NO_ID) })
        artistDao.pruneLocalArtists(seenArtistIds.toList().ifEmpty { listOf(NO_ID) })
        return removed
    }

    private fun buildLocalTrackEntity(
        file: ScannedMediaStoreAudio,
        metadata: LocalTrackMetadata,
        id: String,
        existing: TrackEntity?,
    ): TrackEntity {
        val artistId = localArtistId(metadata.artistName)
        val albumId = localAlbumId(metadata.artistName, metadata.albumName)
        val base = existing ?: TrackEntity(
            id = id,
            title = metadata.title,
            artistId = artistId,
            artistName = metadata.artistName,
            albumId = albumId,
            albumName = metadata.albumName,
            trackNumber = metadata.trackNumber,
            discNumber = metadata.discNumber,
            durationMs = file.durationMs,
            container = metadata.extension,
            codec = metadata.extension,
            bitrate = null,
            sampleRate = null,
            bitDepth = null,
            replayGainTrack = null,
            replayGainAlbum = null,
        )
        return base.copy(
            title = metadata.title,
            artistId = artistId,
            artistName = metadata.artistName,
            albumId = albumId,
            albumName = metadata.albumName,
            trackNumber = metadata.trackNumber,
            discNumber = metadata.discNumber,
            durationMs = file.durationMs,
            container = metadata.extension,
            codec = metadata.extension,
            origin = TrackOrigin.LOCAL,
            localUri = file.contentUri,
            // Favorites are Jellyfin-synced; local-only tracks have no server favorite state.
            isFavorite = false,
        )
    }

    private fun buildLocalAlbums(localTracks: Collection<TrackEntity>): List<AlbumEntity> =
        localTracks
            .filter { !it.albumId.isNullOrBlank() }
            .groupBy { it.albumId.orEmpty() }
            .map { (albumId, tracks) ->
                val first = tracks.first()
                AlbumEntity(
                    id = albumId,
                    title = first.albumName,
                    artistId = first.artistId,
                    artistName = first.artistName,
                    year = null,
                    trackCount = tracks.size,
                    dateAdded = 0L,
                    origin = TrackOrigin.LOCAL,
                )
            }

    private fun buildLocalArtists(localTracks: Collection<TrackEntity>): List<ArtistEntity> =
        localTracks
            .filter { !it.artistId.isNullOrBlank() }
            .groupBy { it.artistId.orEmpty() }
            .map { (artistId, tracks) ->
                ArtistEntity(
                    id = artistId,
                    name = tracks.first().artistName,
                    albumCount = tracks.mapNotNull { it.albumId }.distinct().size,
                    origin = TrackOrigin.LOCAL,
                )
            }

    private suspend fun mergeLocalAlbums(albums: List<AlbumEntity>): List<AlbumEntity> {
        if (albums.isEmpty()) return albums
        val existing = albums.map { it.id }
            .chunkedForSqlite()
            .flatMap { albumDao.getByIds(it) }
            .associateBy { it.id }
        return albums.map { album ->
            val current = existing[album.id] ?: return@map album
            album.copy(isFavorite = false, dateAdded = current.dateAdded)
        }
    }

    private suspend fun mergeLocalArtists(artists: List<ArtistEntity>): List<ArtistEntity> {
        if (artists.isEmpty()) return artists
        val existing = artists.map { it.id }
            .chunkedForSqlite()
            .flatMap { artistDao.getByIds(it) }
            .associateBy { it.id }
        return artists.map { artist ->
            val current = existing[artist.id] ?: return@map artist
            artist.copy(isFavorite = false)
        }
    }

    private fun recordForFile(
        trackId: String,
        file: ScannedMediaStoreAudio,
        quality: DetectedFileQuality,
        isAppManaged: Boolean,
    ): DownloadRecordEntity = DownloadRecordEntity(
        trackId = trackId,
        mediaStoreUri = file.contentUri,
        relativePath = file.relativePath + file.displayName,
        status = DownloadStatus.COMPLETED,
        qualityMode = quality.mode,
        bitrateKbps = quality.bitrateKbps,
        fileSizeBytes = file.sizeBytes,
        transcodeSource = if (quality.mode == DownloadQualityMode.LOSSLESS) {
            TranscodeSource.ORIGINAL
        } else {
            TranscodeSource.SERVER
        },
        downloadedAt = file.dateModifiedSeconds * 1000L,
        errorMessage = null,
        isAppManaged = isAppManaged,
    )

    /**
     * Ownership proof for an adopted file. A record only proves ownership when it already points
     * at this exact file; a FAILED/QUEUED record for the track does not. Legacy Overtone files
     * without a record can still be proven managed through their embedded track-ID tag.
     */
    private suspend fun isProvenAppManaged(
        file: ScannedMediaStoreAudio,
        trackId: String,
        existing: DownloadRecordEntity?,
    ): Boolean {
        val sameUri = existing?.mediaStoreUri?.let {
            normalizeUri(it) == normalizeUri(file.contentUri)
        } == true
        if (sameUri && existing.isAppManaged) return true
        val isLegacyFile = file.relativePath.startsWith(
            "${MediaStorePathBuilder.LEGACY_ROOT_RELATIVE_PATH}/",
            ignoreCase = true,
        )
        return isLegacyFile && isTaggedAsAppFile(file, trackId)
    }

    private suspend fun isTaggedAsAppFile(
        file: ScannedMediaStoreAudio,
        trackId: String,
    ): Boolean {
        val tags = mediaStoreAudioWriter.inspectTags(file.contentUri, file.extension)
        return tags.trackId?.equals(trackId, ignoreCase = true) == true
    }

    private fun pathKey(relativePath: String, displayName: String): String =
        "${relativePath.lowercase(Locale.US)}|${displayName.lowercase(Locale.US)}"

    private fun normalizeUri(uri: String): String = uri.trim().lowercase(Locale.US)

    private fun localTrackId(file: ScannedMediaStoreAudio): String =
        LocalMediaId.TRACK_PREFIX + sha256Hex(
            "${file.relativePath.lowercase(Locale.US)}|${file.displayName.lowercase(Locale.US)}",
        ).take(32)

    private fun localAlbumId(artistName: String, albumName: String): String =
        "local:album:" + sha256Hex(
            "${artistName.lowercase(Locale.US)}\u0000${albumName.lowercase(Locale.US)}",
        ).take(32)

    private fun localArtistId(artistName: String): String =
        "local:artist:" + sha256Hex(artistName.lowercase(Locale.US)).take(32)

    private fun sha256Hex(value: String): String =
        MessageDigest.getInstance("SHA-256")
            .digest(value.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }

    companion object {
        private const val LOCAL_SCAN_THROTTLE_MS = 10 * 60 * 1000L
        private const val MIN_VALID_FILE_BYTES = 4_096L
        private const val NO_ID = "__none__"
    }
}
