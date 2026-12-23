package com.musicplayer.core.designsystem.theme

import com.musicplayer.core.model.AppThemeMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ThemeModeTest {

    @Test
    fun systemModeFollowsSystemDarkTheme() {
        assertFalse(resolveDarkTheme(AppThemeMode.SYSTEM, systemInDarkTheme = false))
        assertTrue(resolveDarkTheme(AppThemeMode.SYSTEM, systemInDarkTheme = true))
    }

    @Test
    fun explicitModesOverrideSystemDarkTheme() {
        assertFalse(resolveDarkTheme(AppThemeMode.LIGHT, systemInDarkTheme = true))
        assertTrue(resolveDarkTheme(AppThemeMode.DARK, systemInDarkTheme = false))
    }

    @Test
    fun unknownStoredThemeFallsBackToSystem() {
        assertEquals(AppThemeMode.SYSTEM, AppThemeMode.fromNameOrDefault(null))
        assertEquals(AppThemeMode.SYSTEM, AppThemeMode.fromNameOrDefault("UNKNOWN"))
        assertEquals(AppThemeMode.DARK, AppThemeMode.fromNameOrDefault("DARK"))
    }
}
