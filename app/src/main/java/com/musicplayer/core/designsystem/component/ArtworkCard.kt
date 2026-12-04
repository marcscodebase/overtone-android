package com.musicplayer.core.designsystem.component

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade

/**
 * Monotonically increasing signal provided at the app root whenever network connectivity or
 * WireGuard routing settles, allowing failed [ArtworkCard] loads to retry automatically.
 */
val LocalArtworkRetrySignal = compositionLocalOf { 0 }

@Composable
fun ArtworkCard(
    imageUrl: String?,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    shape: Shape = MaterialTheme.shapes.small,
    fallbackIcon: ImageVector = Icons.Rounded.MusicNote,
    fallbackIconSize: Dp = 32.dp,
    onClick: (() -> Unit)? = null,
) {
    val baseModifier = modifier
        .aspectRatio(1f)
        .clip(shape)
        .background(MaterialTheme.colorScheme.surfaceContainerHigh)
        .let { mod ->
            if (onClick != null) mod.clickable(onClick = onClick) else mod
        }

    Box(
        modifier = baseModifier,
        contentAlignment = Alignment.Center,
    ) {
        if (imageUrl.isNullOrBlank()) {
            Icon(
                imageVector = fallbackIcon,
                contentDescription = contentDescription,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(fallbackIconSize),
            )
        } else {
            val context = LocalContext.current
            val retrySignal = LocalArtworkRetrySignal.current
            var showFallback by remember(imageUrl) { mutableStateOf(true) }
            var loadFailed by remember(imageUrl) { mutableStateOf(false) }
            var retryNonce by remember(imageUrl) { mutableIntStateOf(0) }

            LaunchedEffect(retrySignal) {
                if (loadFailed && retrySignal > 0) {
                    loadFailed = false
                    retryNonce += 1
                }
            }

            val request = remember(imageUrl, retryNonce) {
                ImageRequest.Builder(context)
                    .data(imageUrl)
                    .memoryCacheKey(imageUrl)
                    .diskCacheKey(imageUrl)
                    .crossfade(120)
                    .build()
            }

            if (showFallback) {
                Icon(
                    imageVector = fallbackIcon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(fallbackIconSize),
                )
            }

            AsyncImage(
                model = request,
                contentDescription = contentDescription,
                contentScale = ContentScale.Crop,
                onSuccess = {
                    showFallback = false
                    loadFailed = false
                },
                onError = {
                    showFallback = true
                    loadFailed = true
                },
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}
