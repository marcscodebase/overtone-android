package io.saier.overtone.wear

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.wear.ambient.AmbientLifecycleObserver
import io.saier.overtone.wear.data.HybridWearRepository
import io.saier.overtone.wear.data.WearOngoingActivityController
import io.saier.overtone.wear.ui.OvertoneWearApp
import io.saier.overtone.wear.ui.WearAppViewModel
import kotlinx.coroutines.launch

class WearMainActivity : ComponentActivity() {

    private lateinit var viewModel: WearAppViewModel

    private var isAmbient by mutableStateOf(false)
    private var ambientUpdateTick by mutableIntStateOf(0)

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted && ::viewModel.isInitialized) {
            WearOngoingActivityController.updateForPlayback(
                applicationContext,
                viewModel.uiState.value.playback,
            )
        }
    }

    private val ambientCallback = object : AmbientLifecycleObserver.AmbientLifecycleCallback {
        override fun onEnterAmbient(ambientDetails: AmbientLifecycleObserver.AmbientDetails) {
            isAmbient = true
            ambientUpdateTick = 0
        }

        override fun onUpdateAmbient() {
            ambientUpdateTick++
        }

        override fun onExitAmbient() {
            isAmbient = false
            if (::viewModel.isInitialized) {
                viewModel.requestSync()
            }
        }
    }

    private val ambientObserver by lazy {
        AmbientLifecycleObserver(this, ambientCallback)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Opt into Wear OS Ambient Mode so our static dimmed vinyl screen stays visible
        // instead of the system sliding a blurred clock screensaver over the app.
        lifecycle.addObserver(ambientObserver)

        val mockServerUrl = intent?.getStringExtra(EXTRA_MOCK_JELLYFIN_URL)
        val repository = HybridWearRepository(
            context = applicationContext,
            explicitMockServerUrl = mockServerUrl,
        )
        viewModel = ViewModelProvider(this, WearAppViewModel.factory(repository))[WearAppViewModel::class.java]

        requestNotificationPermissionIfNeeded()
        observeOngoingActivitySync()

        setContent {
            OvertoneWearApp(
                viewModel = viewModel,
                isAmbient = isAmbient,
                ambientUpdateTick = ambientUpdateTick,
            )
        }
    }

    override fun onResume() {
        super.onResume()
        isActivityInForeground = true
        if (::viewModel.isInitialized) {
            viewModel.requestSync()
        }
    }

    override fun onPause() {
        isActivityInForeground = false
        super.onPause()
    }

    private fun observeOngoingActivitySync() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.uiState.collect { state ->
                    WearOngoingActivityController.updateForPlayback(
                        applicationContext,
                        state.playback,
                    )
                }
            }
        }
    }

    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        val granted = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.POST_NOTIFICATIONS,
        ) == PackageManager.PERMISSION_GRANTED
        if (!granted) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    companion object {
        const val EXTRA_MOCK_JELLYFIN_URL = "mock_jellyfin_url"

        @Volatile
        var isActivityInForeground: Boolean = false
            private set
    }
}
