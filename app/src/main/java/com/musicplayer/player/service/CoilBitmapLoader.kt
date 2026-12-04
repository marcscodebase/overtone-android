package com.musicplayer.player.service

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.MediaMetadata
import androidx.media3.common.util.BitmapLoader
import androidx.media3.common.util.UnstableApi
import androidx.media3.common.util.Util
import coil3.ImageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import com.google.common.util.concurrent.ListenableFuture
import com.musicplayer.core.common.AppDispatcher
import com.musicplayer.core.common.ApplicationScope
import com.musicplayer.core.common.Dispatcher
import com.musicplayer.core.network.wireguard.WireGuardTunnelManager
import com.musicplayer.player.MediaControllerPlaybackController
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.guava.future
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Media3 [BitmapLoader] backed by the app's singleton Coil [ImageLoader].
 *
 * Unlike Media3's default [androidx.media3.datasource.DataSourceBitmapLoader] (which uses raw
 * `HttpURLConnection`, bypasses the embedded WireGuard proxy on mobile data, and ignores Coil's
 * 250 MB artwork disk cache), this loader:
 * 1. Serves artwork straight from Coil's memory & disk cache when available (instant & offline-ready).
 * 2. Waits briefly for WireGuard routing to settle before issuing network requests on mobile data.
 * 3. Routes all remote image fetches through Overtone's WireGuard-enabled `OkHttpClient`.
 * 4. Falls back to embedded cover art in locally downloaded audio files when offline.
 * 5. Always decodes software bitmaps (`allowHardware(false)`) for safe Android Notification IPC.
 */
@OptIn(UnstableApi::class)
@Singleton
class CoilBitmapLoader @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val imageLoader: ImageLoader,
    private val wireGuardTunnelManager: WireGuardTunnelManager,
    @param:ApplicationScope private val appScope: CoroutineScope,
    @param:Dispatcher(AppDispatcher.IO) private val ioDispatcher: CoroutineDispatcher,
) : BitmapLoader {

    private val failedArtworkUris = ConcurrentHashMap.newKeySet<String>()

    fun hasFailedLoadFor(uri: Uri?): Boolean {
        val key = uri?.toString() ?: return false
        return key in failedArtworkUris
    }

    fun clearFailedMarker(uri: Uri?) {
        uri?.toString()?.let { failedArtworkUris.remove(it) }
    }

    override fun supportsMimeType(mimeType: String): Boolean =
        Util.isBitmapFactorySupportedMimeType(mimeType)

    override fun decodeBitmap(data: ByteArray): ListenableFuture<Bitmap> =
        appScope.future(ioDispatcher) {
            decodeBytes(data) ?: throw IOException("Could not decode artwork byte array")
        }

    override fun loadBitmap(uri: Uri): ListenableFuture<Bitmap> =
        appScope.future(ioDispatcher) {
            loadBitmapInternal(artworkUri = uri, localAudioUri = null)
        }

    override fun loadBitmapFromMetadata(metadata: MediaMetadata): ListenableFuture<Bitmap>? {
        val artworkData = metadata.artworkData
        if (artworkData != null && artworkData.isNotEmpty()) {
            return decodeBitmap(artworkData)
        }
        val artworkUri = metadata.artworkUri
        val localAudioUri = metadata.extras?.getString(MediaControllerPlaybackController.EXTRA_LOCAL_URI)
        if (artworkUri == null && localAudioUri.isNullOrBlank()) {
            return null
        }
        return appScope.future(ioDispatcher) {
            loadBitmapInternal(artworkUri = artworkUri, localAudioUri = localAudioUri)
        }
    }

    private suspend fun loadBitmapInternal(
        artworkUri: Uri?,
        localAudioUri: String?,
    ): Bitmap {
        val uriString = artworkUri?.toString()

        if (!uriString.isNullOrBlank()) {
            if (artworkUri.scheme == "http" || artworkUri.scheme == "https") {
                wireGuardTunnelManager.awaitRoutingSettled(WG_ROUTE_AWAIT_MS)
            }

            val request = ImageRequest.Builder(context)
                .data(uriString)
                .memoryCacheKey(uriString)
                .diskCacheKey(uriString)
                .size(NOTIFICATION_ARTWORK_PX, NOTIFICATION_ARTWORK_PX)
                .allowHardware(false)
                .build()

            val result = runCatching { imageLoader.execute(request) }.getOrNull()
            if (result is SuccessResult) {
                val bitmap = runCatching { result.image.toBitmap() }.getOrNull()
                if (bitmap != null) {
                    failedArtworkUris.remove(uriString)
                    return ensureSoftwareBitmap(bitmap)
                }
            }
        }

        // Offline / fallback path: extract embedded album cover from the local audio file
        if (!localAudioUri.isNullOrBlank()) {
            val embedded = extractEmbeddedBitmap(localAudioUri)
            if (embedded != null) {
                if (!uriString.isNullOrBlank()) failedArtworkUris.remove(uriString)
                return embedded
            }
        }

        if (!uriString.isNullOrBlank()) {
            failedArtworkUris.add(uriString)
        }
        throw IOException("Failed to load notification artwork for $uriString")
    }

    private fun extractEmbeddedBitmap(localUri: String): Bitmap? {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(context, Uri.parse(localUri))
            val picture = retriever.embeddedPicture ?: return null
            decodeBytes(picture)
        } catch (_: Throwable) {
            null
        } finally {
            runCatching { retriever.release() }
        }
    }

    private fun decodeBytes(data: ByteArray): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(data, 0, data.size, bounds)
        val maxDim = maxOf(bounds.outWidth, bounds.outHeight)
        var sampleSize = 1
        while (maxDim / (sampleSize * 2) >= NOTIFICATION_ARTWORK_PX) {
            sampleSize *= 2
        }
        val opts = BitmapFactory.Options().apply {
            inSampleSize = sampleSize
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        return BitmapFactory.decodeByteArray(data, 0, data.size, opts)?.let(::ensureSoftwareBitmap)
    }

    private fun ensureSoftwareBitmap(bitmap: Bitmap): Bitmap {
        return if (bitmap.config == Bitmap.Config.HARDWARE) {
            bitmap.copy(Bitmap.Config.ARGB_8888, false)
        } else {
            bitmap
        }
    }

    companion object {
        private const val NOTIFICATION_ARTWORK_PX = 512
        private const val WG_ROUTE_AWAIT_MS = 4_000L
    }
}
