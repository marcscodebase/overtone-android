package com.musicplayer

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.musicplayer.core.datastore.UserPreferencesDataStore
import com.musicplayer.core.designsystem.theme.MusicPlayerTheme
import com.musicplayer.core.designsystem.theme.resolveDarkTheme
import com.musicplayer.core.model.UserPreferences
import com.musicplayer.navigation.MusicPlayerApp
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    @Inject
    lateinit var preferencesDataStore: UserPreferencesDataStore

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val preferences by preferencesDataStore.userPreferences.collectAsStateWithLifecycle(
                initialValue = UserPreferences(),
            )
            val darkTheme = resolveDarkTheme(
                mode = preferences.appearanceMode,
                systemInDarkTheme = isSystemInDarkTheme(),
            )
            SideEffect {
                WindowCompat.getInsetsController(window, window.decorView).apply {
                    isAppearanceLightStatusBars = !darkTheme
                    isAppearanceLightNavigationBars = !darkTheme
                }
            }
            MusicPlayerTheme(darkTheme = darkTheme) {
                MusicPlayerApp()
            }
        }
    }
}
