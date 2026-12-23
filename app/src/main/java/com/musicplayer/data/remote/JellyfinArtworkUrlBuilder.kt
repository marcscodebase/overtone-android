package com.musicplayer.data.remote

import com.musicplayer.core.database.entity.TrackEntity
import com.musicplayer.core.network.JellyfinClientProvider
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class JellyfinArtworkUrlBuilder internal constructor(
    private val baseUrlProvider: () -> String?,
) {
    @Inject
    constructor(clientProvider: JellyfinClientProvider) : this(
        baseUrlProvider = { clientProvider.getClient().baseUrl },
    )

    fun buildItemImageUrl(
        itemId: String?,
        imageTag: String? = null,
        maxWidth: Int = CANONICAL_MAX_WIDTH,
    ): String? {
        if (itemId.isNullOrBlank()) return null
        // Local-only media has synthetic IDs and no Jellyfin artwork; let Coil use the fallback.
        if (itemId.startsWith("local:", ignoreCase = true)) return null
        val cleanBase = baseUrlProvider()?.trimEnd('/')
        if (cleanBase.isNullOrBlank()) return null
        return buildString(cleanBase.length + 72) {
            append(cleanBase)
            append("/Items/")
            append(itemId)
            append("/Images/Primary?maxWidth=")
            append(maxWidth)
            append("&quality=")
            append(IMAGE_QUALITY)
            if (!imageTag.isNullOrBlank()) {
                append("&tag=")
                append(imageTag)
            }
        }
    }

    /**
     * Builds a canonical artwork URL for a track.
     *
     * When the track belongs to an album and does not have its own distinct track-level primary
     * image, we key the URL on [albumId] (using the album's image tag) rather than [trackId].
     * That way every track on the album, album cards, detail views, Now Playing, and the system
     * media notification all share a single Coil memory & disk cache entry instead of fetching
     * the same cover once per track and once per size tier.
     */
    fun buildTrackArtworkUrl(
        trackId: String,
        albumId: String?,
        imageTag: String?,
        albumImageTag: String? = null,
        hasOwnPrimaryImage: Boolean = false,
        maxWidth: Int = CANONICAL_MAX_WIDTH,
    ): String? {
        val useOwnTrackImage = hasOwnPrimaryImage && !imageTag.isNullOrBlank()
        return when {
            useOwnTrackImage -> buildItemImageUrl(trackId, imageTag, maxWidth)
            !albumId.isNullOrBlank() -> {
                val resolvedAlbumTag = albumImageTag?.takeIf { it.isNotBlank() }
                    ?: imageTag?.takeIf { it.isNotBlank() }
                buildItemImageUrl(albumId, resolvedAlbumTag, maxWidth)
            }
            else -> buildItemImageUrl(trackId, imageTag, maxWidth)
        }
    }

    fun buildTrackArtworkUrl(
        track: TrackEntity,
        maxWidth: Int = CANONICAL_MAX_WIDTH,
    ): String? = buildTrackArtworkUrl(
        trackId = track.id,
        albumId = track.albumId,
        imageTag = track.primaryImageTag,
        albumImageTag = track.albumPrimaryImageTag,
        hasOwnPrimaryImage = track.hasOwnPrimaryImage,
        maxWidth = maxWidth,
    )

    companion object {
        /**
         * Single canonical artwork width shared across thumbnails, cards, detail headers,
         * Now Playing, and the media notification shade so every view hits the same Coil
         * memory and disk cache entry.
         */
        const val CANONICAL_MAX_WIDTH = 512
        const val THUMBNAIL_MAX_WIDTH = CANONICAL_MAX_WIDTH
        const val CARD_MAX_WIDTH = CANONICAL_MAX_WIDTH
        const val DEFAULT_MAX_WIDTH = CANONICAL_MAX_WIDTH
        const val LARGE_MAX_WIDTH = CANONICAL_MAX_WIDTH
        private const val IMAGE_QUALITY = 85
    }
}
