package com.musicplayer.core.designsystem.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalContext
import com.musicplayer.core.model.AppThemeMode

/**
 * Resolves the effective dark-theme state from the user's explicit appearance mode
 * and the current system setting.
 */
fun resolveDarkTheme(mode: AppThemeMode, systemInDarkTheme: Boolean): Boolean = when (mode) {
    AppThemeMode.SYSTEM -> systemInDarkTheme
    AppThemeMode.LIGHT -> false
    AppThemeMode.DARK -> true
}

/** Effective dark-theme state after applying [AppThemeMode]. */
val LocalDarkTheme = staticCompositionLocalOf { false }

/**
 * Pure Material You theme strictly derived from the Android 12+ system wallpaper palette
 * and the selected Light/Dark appearance (System by default). Never hardcode surface,
 * background, or accent hex colors.
 */
@Composable
fun MusicPlayerTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val colorScheme = if (darkTheme) {
        dynamicDarkColorScheme(context)
    } else {
        dynamicLightColorScheme(context)
    }

    CompositionLocalProvider(LocalDarkTheme provides darkTheme) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = MusicPlayerTypography,
            shapes = MusicPlayerShapes,
            content = content,
        )
    }
}
