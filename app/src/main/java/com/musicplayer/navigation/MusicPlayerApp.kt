package com.musicplayer.navigation

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.core.content.ContextCompat
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.musicplayer.core.designsystem.component.ExpressiveMotion
import com.musicplayer.core.designsystem.component.LocalArtworkRetrySignal
import com.musicplayer.core.designsystem.component.LocalIsPlaybackPlaying
import com.musicplayer.core.designsystem.component.LocalLeftHandedMode
import com.musicplayer.core.designsystem.component.LocalOnPlayNextTrack
import com.musicplayer.core.designsystem.component.LocalOnSaveTrack
import com.musicplayer.core.designsystem.component.LocalOnStartInstantMix
import com.musicplayer.core.designsystem.component.LocalSavedTrackIds
import com.musicplayer.core.model.InstantMixSeedKind
import com.musicplayer.core.model.Track
import com.musicplayer.feature.auth.AuthRoute
import com.musicplayer.feature.download.DownloadActionsViewModel
import com.musicplayer.feature.download.DownloadQualitySheet
import com.musicplayer.feature.home.DaylistRoute
import com.musicplayer.feature.home.HomeCollectionRoute
import com.musicplayer.feature.home.SmartMixRoute
import com.musicplayer.feature.home.SmartMixType
import com.musicplayer.feature.library.LibraryCollectionRoute
import com.musicplayer.feature.library.detail.AlbumDetailRoute
import com.musicplayer.feature.library.detail.ArtistCollectionRoute
import com.musicplayer.feature.library.detail.ArtistDetailRoute
import com.musicplayer.feature.library.detail.PlaylistDetailRoute
import com.musicplayer.feature.library.playlist.AddToPlaylistSheet
import com.musicplayer.feature.library.playlist.PlaylistPickerViewModel
import com.musicplayer.feature.player.AudioOutputSheet
import com.musicplayer.feature.player.LyricsSheet
import com.musicplayer.feature.player.MiniPlayer
import com.musicplayer.feature.player.NowPlayingSheet
import com.musicplayer.feature.player.PlayerViewModel
import com.musicplayer.feature.player.QueueSheet
import com.musicplayer.feature.player.TrackNavigationSheet
import com.musicplayer.feature.search.SearchRoute
import com.musicplayer.feature.settings.SettingsRoute
import com.musicplayer.feature.settings.StorageManagerRoute
import com.musicplayer.feature.settings.WireGuardRoute

private data class PendingTrackNavigation(
    val track: Track,
    val showAlbumOption: Boolean,
)

@Composable
fun MusicPlayerApp(
    sessionViewModel: AppSessionViewModel = hiltViewModel(),
) {
    val sessionState by sessionViewModel.sessionState.collectAsStateWithLifecycle()
    val artworkRetrySignal by sessionViewModel.artworkRetrySignal.collectAsStateWithLifecycle()
    val lifecycleOwner = LocalLifecycleOwner.current

    DisposableEffect(lifecycleOwner, sessionViewModel) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                sessionViewModel.onAppForegrounded()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    CompositionLocalProvider(LocalArtworkRetrySignal provides artworkRetrySignal) {
    Surface(modifier = Modifier.fillMaxSize()) {
        AnimatedContent(
            targetState = sessionState,
            contentKey = { it::class },
            transitionSpec = {
                (fadeIn(tween(260, easing = ExpressiveMotion.EmphasizedDecelerate)) + scaleIn(initialScale = 0.97f, animationSpec = tween(260, easing = ExpressiveMotion.EmphasizedDecelerate))) togetherWith
                    fadeOut(tween(180))
            },
            label = "app_session_state",
        ) { state ->
            when (state) {
                AppSessionState.Loading -> {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center,
                    ) {
                        CircularProgressIndicator()
                    }
                }

                AppSessionState.Unauthenticated -> {
                    var showPreAuthWireGuard by rememberSaveable { mutableStateOf(false) }
                    BackHandler(enabled = showPreAuthWireGuard) {
                        showPreAuthWireGuard = false
                    }
                    AnimatedContent(
                        targetState = showPreAuthWireGuard,
                        transitionSpec = {
                            if (targetState) {
                                (slideInHorizontally(tween(280, easing = ExpressiveMotion.EmphasizedDecelerate)) { it / 6 } + fadeIn(tween(220))) togetherWith
                                    (slideOutHorizontally(tween(220)) { -it / 8 } + fadeOut(tween(180)))
                            } else {
                                (slideInHorizontally(tween(280, easing = ExpressiveMotion.EmphasizedDecelerate)) { -it / 6 } + fadeIn(tween(220))) togetherWith
                                    (slideOutHorizontally(tween(220)) { it / 8 } + fadeOut(tween(180)))
                            }
                        },
                        label = "pre_auth_wireguard",
                    ) { showWg ->
                        if (showWg) {
                            WireGuardRoute(
                                onBackClick = { showPreAuthWireGuard = false },
                            )
                        } else {
                            AuthRoute(
                                onAuthComplete = {},
                                onOpenWireGuardSetup = { showPreAuthWireGuard = true },
                            )
                        }
                    }
                }

                is AppSessionState.Authenticated -> {
                    AuthenticatedShell()
                }
            }
        }
    }
    }
}

@Composable
private fun AuthenticatedShell(
    playerViewModel: PlayerViewModel = hiltViewModel(),
    playlistPickerViewModel: PlaylistPickerViewModel = hiltViewModel(),
    downloadActionsViewModel: DownloadActionsViewModel = hiltViewModel(),
) {
    val context = LocalContext.current
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentDestination = backStackEntry?.destination
    val playbackState by playerViewModel.playbackState.collectAsStateWithLifecycle()
    val recentlyPlayedTracks by playerViewModel.recentlyPlayedTracks.collectAsStateWithLifecycle()
    val lyricsState by playerViewModel.lyricsState.collectAsStateWithLifecycle()
    val audioOutputState by playerViewModel.audioOutputState.collectAsStateWithLifecycle()
    val hiResBluetoothDevices by playerViewModel.hiResBluetoothDevices.collectAsStateWithLifecycle()
    val bitPerfectUsbAudio by playerViewModel.bitPerfectUsbAudio.collectAsStateWithLifecycle()
    val leftHandedMode by playerViewModel.leftHandedMode.collectAsStateWithLifecycle()
    val isOffline by playerViewModel.isOffline.collectAsStateWithLifecycle()
    val allPlaylists by playlistPickerViewModel.playlists.collectAsStateWithLifecycle()
    val trackIdsInPlaylists by playlistPickerViewModel.trackIdsInAnyPlaylist.collectAsStateWithLifecycle()
    val downloadRecords by downloadActionsViewModel.downloadRecords.collectAsStateWithLifecycle()
    val downloadPrefs by downloadActionsViewModel.preferences.collectAsStateWithLifecycle()
    val pendingDownload by downloadActionsViewModel.pendingRequest.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    var showNowPlaying by rememberSaveable { mutableStateOf(false) }
    var showQueueSheet by rememberSaveable { mutableStateOf(false) }
    var showLyricsSheet by rememberSaveable { mutableStateOf(false) }
    var showAudioOutputSheet by rememberSaveable { mutableStateOf(false) }
    var pendingTrackNav by remember { mutableStateOf<PendingTrackNavigation?>(null) }
    var trackForPlaylistPicker by remember { mutableStateOf<Track?>(null) }
    var playlistPickerInitialFavorite by remember { mutableStateOf(false) }

    val audioReadPermission = remember {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            Manifest.permission.READ_MEDIA_AUDIO
        } else {
            Manifest.permission.READ_EXTERNAL_STORAGE
        }
    }
    var hasRequestedStartupPermissions by rememberSaveable { mutableStateOf(false) }
    val startupPermissionsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions(),
    ) { results ->
        if (results[audioReadPermission] == true) {
            downloadActionsViewModel.onReconcileDownloads()
        }
    }

    LaunchedEffect(audioReadPermission) {
        val audioGranted = ContextCompat.checkSelfPermission(
            context,
            audioReadPermission,
        ) == PackageManager.PERMISSION_GRANTED
        if (audioGranted) {
            downloadActionsViewModel.onReconcileDownloads()
        }
        if (!hasRequestedStartupPermissions) {
            val missing = buildList {
                if (!audioGranted) add(audioReadPermission)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    val notifGranted = ContextCompat.checkSelfPermission(
                        context,
                        Manifest.permission.POST_NOTIFICATIONS,
                    ) == PackageManager.PERMISSION_GRANTED
                    if (!notifGranted) add(Manifest.permission.POST_NOTIFICATIONS)
                }
            }
            if (missing.isNotEmpty()) {
                hasRequestedStartupPermissions = true
                startupPermissionsLauncher.launch(missing.toTypedArray())
            }
        }
    }

    LaunchedEffect(playerViewModel) {
        playerViewModel.feedbackMessages.collect { message ->
            snackbarHostState.currentSnackbarData?.dismiss()
            snackbarHostState.showSnackbar(
                message = message,
                duration = SnackbarDuration.Short,
            )
        }
    }

    LaunchedEffect(downloadActionsViewModel) {
        downloadActionsViewModel.feedbackMessages.collect { message ->
            snackbarHostState.currentSnackbarData?.dismiss()
            snackbarHostState.showSnackbar(
                message = message,
                duration = SnackbarDuration.Short,
            )
        }
    }

    LaunchedEffect(playlistPickerViewModel) {
        playlistPickerViewModel.feedbackMessages.collect { message ->
            snackbarHostState.currentSnackbarData?.dismiss()
            snackbarHostState.showSnackbar(
                message = message,
                duration = SnackbarDuration.Short,
            )
        }
    }

    val navigateToAlbum: (String) -> Unit = { albumId ->
        showNowPlaying = false
        pendingTrackNav = null
        navController.navigate(AlbumDetailDestination(albumId))
    }

    val navigateToArtist: (String) -> Unit = { artistId ->
        showNowPlaying = false
        pendingTrackNav = null
        navController.navigate(ArtistDetailDestination(artistId))
    }

    val navigateToInstantMix: (InstantMixSeedKind, String, String) -> Unit = { seedKind, seedId, seedName ->
        showNowPlaying = false
        showQueueSheet = false
        pendingTrackNav = null
        navController.navigate(
            SmartMixDestination(
                mixType = SmartMixType.JELLYFIN_INSTANT_MIX.routeKey,
                seedId = seedId,
                seedName = seedName,
                seedKind = seedKind.name,
            ),
        )
    }

    val startTrackInstantMix: (Track) -> Unit = { track ->
        if (!track.isLocalOnly) {
            navigateToInstantMix(InstantMixSeedKind.TRACK, track.id, track.title)
        }
    }

    val onGoToTrackArtist: (Track) -> Unit = { track ->
        val artists = track.resolvedArtists
        when (artists.size) {
            0 -> Unit
            1 -> navigateToArtist(artists.first().id)
            else -> pendingTrackNav = PendingTrackNavigation(track = track, showAlbumOption = false)
        }
    }

    val activeTrack = playbackState.currentTrack
    val isActiveTrackSaved = activeTrack != null &&
        (activeTrack.isFavorite || activeTrack.id in trackIdsInPlaylists)

    val onSaveTrack: (Track) -> Unit = { track ->
        // Local-only songs are not part of Jellyfin favorites or playlists.
        if (!track.isLocalOnly) {
            if (!track.isFavorite) {
                playlistPickerViewModel.autoFavoriteTrack(track)
                playlistPickerInitialFavorite = true
                trackForPlaylistPicker = track.copy(isFavorite = true)
            } else {
                playlistPickerInitialFavorite = true
                trackForPlaylistPicker = track
            }
        }
    }

    val onSaveCurrentTrack: () -> Unit = {
        playbackState.currentTrack?.let(onSaveTrack)
    }

    val showMiniPlayer = activeTrack != null &&
        currentDestination?.hasRoute(SettingsDestination::class) != true &&
        currentDestination?.hasRoute(StorageManagerDestination::class) != true &&
        currentDestination?.hasRoute(WireGuardDestination::class) != true

    // Preserve the last non-null playback snapshot via SideEffect (no state mutation in composition)
    // so AnimatedVisibility's exit slide-down animates smoothly when playback stops.
    val lastMiniPlayerState = remember { arrayOf(playbackState) }
    val lastMiniPlayerSaved = remember { booleanArrayOf(isActiveTrackSaved) }
    SideEffect {
        if (activeTrack != null) {
            lastMiniPlayerState[0] = playbackState
            lastMiniPlayerSaved[0] = isActiveTrackSaved
        }
    }

    CompositionLocalProvider(
        LocalLeftHandedMode provides leftHandedMode,
        LocalSavedTrackIds provides trackIdsInPlaylists,
        LocalOnSaveTrack provides onSaveTrack,
        LocalOnPlayNextTrack provides playerViewModel::onPlayNext,
        LocalOnStartInstantMix provides startTrackInstantMix,
        LocalIsPlaybackPlaying provides playbackState.isPlaying,
    ) {
        Scaffold(
        modifier = Modifier.fillMaxSize(),
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        bottomBar = {
            Box(modifier = Modifier.navigationBarsPadding()) {
                AnimatedVisibility(
                    visible = showMiniPlayer,
                    enter = slideInVertically(
                        animationSpec = ExpressiveMotion.spatialSpring(),
                        initialOffsetY = { it },
                    ) + expandVertically(
                        animationSpec = ExpressiveMotion.spatialSpring(),
                        expandFrom = Alignment.Bottom,
                    ) + fadeIn(tween(220)),
                    exit = slideOutVertically(
                        animationSpec = tween(220, easing = ExpressiveMotion.EmphasizedAccelerate),
                        targetOffsetY = { it },
                    ) + shrinkVertically(
                        animationSpec = tween(220, easing = ExpressiveMotion.EmphasizedAccelerate),
                        shrinkTowards = Alignment.Bottom,
                    ) + fadeOut(tween(160)),
                ) {
                    Box(modifier = Modifier.padding(bottom = 4.dp)) {
                        MiniPlayer(
                            state = if (activeTrack != null) playbackState else lastMiniPlayerState[0],
                            isTrackSaved = if (activeTrack != null) isActiveTrackSaved else lastMiniPlayerSaved[0],
                            onExpand = { showNowPlaying = true },
                            onTogglePlayPause = playerViewModel::onTogglePlayPause,
                            onSaveOrAddToPlaylist = onSaveCurrentTrack,
                            onSkipNext = playerViewModel::onSkipNext,
                            onSkipPrevious = playerViewModel::onSkipPrevious,
                        )
                    }
                }
            }
        },
    ) { innerPadding ->
        NavHost(
            navController = navController,
            startDestination = MainDestination,
            enterTransition = {
                slideInHorizontally(
                    animationSpec = tween(300, easing = ExpressiveMotion.EmphasizedDecelerate),
                    initialOffsetX = { (it * 0.08f).toInt() },
                ) + fadeIn(
                    animationSpec = tween(240, easing = ExpressiveMotion.EmphasizedDecelerate),
                ) + scaleIn(
                    initialScale = 0.97f,
                    animationSpec = tween(300, easing = ExpressiveMotion.EmphasizedDecelerate),
                )
            },
            exitTransition = {
                slideOutHorizontally(
                    animationSpec = tween(260, easing = ExpressiveMotion.EmphasizedAccelerate),
                    targetOffsetX = { -(it * 0.05f).toInt() },
                ) + fadeOut(
                    animationSpec = tween(200),
                ) + scaleOut(
                    targetScale = 0.97f,
                    animationSpec = tween(260),
                )
            },
            popEnterTransition = {
                slideInHorizontally(
                    animationSpec = tween(280, easing = ExpressiveMotion.EmphasizedDecelerate),
                    initialOffsetX = { -(it * 0.06f).toInt() },
                ) + fadeIn(
                    animationSpec = tween(220, easing = ExpressiveMotion.EmphasizedDecelerate),
                ) + scaleIn(
                    initialScale = 0.97f,
                    animationSpec = tween(280, easing = ExpressiveMotion.EmphasizedDecelerate),
                )
            },
            popExitTransition = {
                slideOutHorizontally(
                    animationSpec = tween(260, easing = ExpressiveMotion.EmphasizedAccelerate),
                    targetOffsetX = { (it * 0.08f).toInt() },
                ) + fadeOut(
                    animationSpec = tween(180),
                ) + scaleOut(
                    targetScale = 0.96f,
                    animationSpec = tween(240),
                )
            },
            modifier = Modifier
                .fillMaxSize()
                .padding(bottom = innerPadding.calculateBottomPadding()),
        ) {
            composable<MainDestination> {
                MainPagerRoute(
                    onSearchClick = { navController.navigate(SearchDestination) },
                    onDaylistClick = { navController.navigate(DaylistDestination) },
                    onOpenSmartMix = { mixType, seedId, seedName ->
                        navController.navigate(
                            SmartMixDestination(
                                mixType = mixType.routeKey,
                                seedId = seedId,
                                seedName = seedName,
                            ),
                        )
                    },
                    onOpenHomeCollection = { section ->
                        navController.navigate(HomeCollectionDestination(section = section.routeKey))
                    },
                    onOpenLibraryCollection = { section ->
                        navController.navigate(LibraryCollectionDestination(section = section.routeKey))
                    },
                    onAlbumClick = navigateToAlbum,
                    onArtistClick = navigateToArtist,
                    onGoToTrackArtist = onGoToTrackArtist,
                    onPlaylistClick = { playlistId -> navController.navigate(PlaylistDetailDestination(playlistId)) },
                    onAddToPlaylist = { track ->
                        playlistPickerInitialFavorite = track.isFavorite
                        trackForPlaylistPicker = track
                    },
                    onToggleTrackDownload = downloadActionsViewModel::onToggleTrackDownload,
                    onSettingsClick = { navController.navigate(SettingsDestination) },
                )
            }

            composable<LibraryCollectionDestination> {
                LibraryCollectionRoute(
                    onBackClick = { navController.popBackStack() },
                    onAlbumClick = navigateToAlbum,
                    onGoToTrackArtist = onGoToTrackArtist,
                    onAddToPlaylist = { track ->
                        playlistPickerInitialFavorite = track.isFavorite
                        trackForPlaylistPicker = track
                    },
                    onToggleTrackDownload = downloadActionsViewModel::onToggleTrackDownload,
                )
            }

            composable<DaylistDestination> {
                DaylistRoute(
                    onBackClick = { navController.popBackStack() },
                    onAlbumClick = navigateToAlbum,
                    onGoToTrackArtist = onGoToTrackArtist,
                    onAddToPlaylist = { track ->
                        playlistPickerInitialFavorite = track.isFavorite
                        trackForPlaylistPicker = track
                    },
                    onToggleTrackDownload = downloadActionsViewModel::onToggleTrackDownload,
                )
            }

            composable<SmartMixDestination> {
                SmartMixRoute(
                    onBackClick = { navController.popBackStack() },
                    onAlbumClick = navigateToAlbum,
                    onGoToTrackArtist = onGoToTrackArtist,
                    onAddToPlaylist = { track ->
                        playlistPickerInitialFavorite = track.isFavorite
                        trackForPlaylistPicker = track
                    },
                    onToggleTrackDownload = downloadActionsViewModel::onToggleTrackDownload,
                )
            }

            composable<HomeCollectionDestination> {
                HomeCollectionRoute(
                    onBackClick = { navController.popBackStack() },
                    onAlbumClick = navigateToAlbum,
                    onGoToTrackArtist = onGoToTrackArtist,
                    onAddToPlaylist = { track ->
                        playlistPickerInitialFavorite = track.isFavorite
                        trackForPlaylistPicker = track
                    },
                    onToggleTrackDownload = downloadActionsViewModel::onToggleTrackDownload,
                )
            }

            composable<SearchDestination> {
                SearchRoute(
                    onBackClick = { navController.popBackStack() },
                    onAlbumClick = navigateToAlbum,
                    onArtistClick = navigateToArtist,
                    onGoToTrackArtist = onGoToTrackArtist,
                    onPlaylistClick = { playlistId -> navController.navigate(PlaylistDetailDestination(playlistId)) },
                    onAddToPlaylist = { track ->
                        playlistPickerInitialFavorite = track.isFavorite
                        trackForPlaylistPicker = track
                    },
                    onToggleTrackDownload = downloadActionsViewModel::onToggleTrackDownload,
                )
            }

            composable<AlbumDetailDestination> {
                AlbumDetailRoute(
                    onBackClick = { navController.popBackStack() },
                    onArtistClick = navigateToArtist,
                    onGoToTrackArtist = onGoToTrackArtist,
                    onAddToPlaylist = { track ->
                        playlistPickerInitialFavorite = track.isFavorite
                        trackForPlaylistPicker = track
                    },
                    onToggleTrackDownload = downloadActionsViewModel::onToggleTrackDownload,
                    onDownloadAlbum = downloadActionsViewModel::onDownloadAlbum,
                    onRemoveAlbumDownload = downloadActionsViewModel::onRemoveAlbumDownload,
                )
            }

            composable<ArtistDetailDestination> {
                ArtistDetailRoute(
                    onBackClick = { navController.popBackStack() },
                    onAlbumClick = navigateToAlbum,
                    onOpenArtistCollection = { artistId, section ->
                        navController.navigate(
                            ArtistCollectionDestination(
                                artistId = artistId,
                                section = section.routeKey,
                            ),
                        )
                    },
                    onGoToTrackArtist = onGoToTrackArtist,
                    onAddToPlaylist = { track ->
                        playlistPickerInitialFavorite = track.isFavorite
                        trackForPlaylistPicker = track
                    },
                    onToggleTrackDownload = downloadActionsViewModel::onToggleTrackDownload,
                    onStartInstantMix = { seedId, seedName ->
                        navigateToInstantMix(InstantMixSeedKind.ARTIST, seedId, seedName)
                    },
                )
            }

            composable<ArtistCollectionDestination> {
                ArtistCollectionRoute(
                    onBackClick = { navController.popBackStack() },
                    onAlbumClick = navigateToAlbum,
                    onGoToTrackArtist = onGoToTrackArtist,
                    onAddToPlaylist = { track ->
                        playlistPickerInitialFavorite = track.isFavorite
                        trackForPlaylistPicker = track
                    },
                    onToggleTrackDownload = downloadActionsViewModel::onToggleTrackDownload,
                )
            }

            composable<PlaylistDetailDestination> {
                PlaylistDetailRoute(
                    onBackClick = { navController.popBackStack() },
                    onAlbumClick = navigateToAlbum,
                    onGoToTrackArtist = onGoToTrackArtist,
                    onAddToPlaylist = { track ->
                        playlistPickerInitialFavorite = track.isFavorite
                        trackForPlaylistPicker = track
                    },
                    onToggleTrackDownload = downloadActionsViewModel::onToggleTrackDownload,
                    onDownloadPlaylist = downloadActionsViewModel::onDownloadPlaylist,
                    onRemovePlaylistDownload = downloadActionsViewModel::onRemovePlaylistDownload,
                )
            }

            composable<SettingsDestination> {
                SettingsRoute(
                    onBackClick = { navController.popBackStack() },
                    onOpenStorageManager = { navController.navigate(StorageManagerDestination) },
                    onOpenWireGuard = { navController.navigate(WireGuardDestination) },
                )
            }

            composable<StorageManagerDestination> {
                StorageManagerRoute(
                    onBackClick = { navController.popBackStack() },
                )
            }

            composable<WireGuardDestination> {
                WireGuardRoute(
                    onBackClick = { navController.popBackStack() },
                )
            }
        }
    }

    if (showNowPlaying && activeTrack != null) {
        NowPlayingSheet(
            state = playbackState,
            lyricsState = lyricsState,
            audioOutputState = audioOutputState,
            hiResBluetoothDevices = hiResBluetoothDevices,
            downloadRecord = downloadRecords[activeTrack.id],
            isTrackSaved = isActiveTrackSaved,
            isOffline = isOffline,
            onDismiss = { showNowPlaying = false },
            onPlayingFromAlbumClick = navigateToAlbum,
            onTrackTitleOrArtistClick = {
                pendingTrackNav = PendingTrackNavigation(
                    track = activeTrack,
                    showAlbumOption = true,
                )
            },
            onTogglePlayPause = playerViewModel::onTogglePlayPause,
            onSaveOrAddToPlaylist = onSaveCurrentTrack,
            onToggleDownload = { downloadActionsViewModel.onToggleTrackDownload(activeTrack) },
            onSelectStreamQuality = playerViewModel::onSelectStreamQuality,
            onSkipNext = playerViewModel::onSkipNext,
            onSkipPrevious = playerViewModel::onSkipPrevious,
            onSeekTo = playerViewModel::onSeekTo,
            onToggleShuffle = playerViewModel::onToggleShuffle,
            onCycleRepeatMode = playerViewModel::onCycleRepeatMode,
            onOpenAudioOutput = {
                playerViewModel.onRefreshAudioOutputs()
                showAudioOutputSheet = true
            },
            onOpenQueue = { showQueueSheet = true },
            onOpenLyrics = { showLyricsSheet = true },
        )
    }

    if (showAudioOutputSheet) {
        AudioOutputSheet(
            outputState = audioOutputState,
            hiResBluetoothDevices = hiResBluetoothDevices,
            bitPerfectUsbAudio = bitPerfectUsbAudio,
            onToggleBluetoothHiRes = playerViewModel::onSetBluetoothDeviceHiRes,
            onToggleBitPerfectUsbAudio = playerViewModel::onSetBitPerfectUsbAudio,
            onOpenSystemOutputSwitcher = { playerViewModel.onOpenSystemOutputSwitcher(context) },
            onDismiss = { showAudioOutputSheet = false },
        )
    }

    pendingTrackNav?.let { navRequest ->
        TrackNavigationSheet(
            track = navRequest.track,
            showAlbumOption = navRequest.showAlbumOption,
            onDismiss = { pendingTrackNav = null },
            onGoToAlbum = navigateToAlbum,
            onGoToArtist = navigateToArtist,
        )
    }

    if (showLyricsSheet && activeTrack != null) {
        LyricsSheet(
            playbackState = playbackState,
            lyricsState = lyricsState,
            onDismiss = { showLyricsSheet = false },
            onTogglePlayPause = playerViewModel::onTogglePlayPause,
            onSeekTo = playerViewModel::onSeekTo,
        )
    }

    if (showQueueSheet) {
        QueueSheet(
            state = playbackState,
            recentlyPlayedTracks = recentlyPlayedTracks,
            isOffline = isOffline,
            onDismiss = { showQueueSheet = false },
            onSelectIndex = playerViewModel::onSelectQueueIndex,
            onRemoveIndex = playerViewModel::onRemoveQueueIndex,
            onMoveItem = playerViewModel::onMoveQueueItem,
            onClearManualQueue = playerViewModel::onClearManualQueue,
            onClearUpNext = playerViewModel::onClearUpNext,
            onStopAutoplay = playerViewModel::onStopAutoplay,
            onReshuffleQueue = playerViewModel::onReshuffleQueue,
            onPlayRecentTrack = playerViewModel::onPlayRecentTrack,
            onAddToQueue = playerViewModel::onAddToQueue,
            onAddToPlaylist = { track ->
                playlistPickerInitialFavorite = track.isFavorite
                trackForPlaylistPicker = track
            },
            onGoToAlbum = navigateToAlbum,
            onGoToArtist = onGoToTrackArtist,
        )
    }

    trackForPlaylistPicker?.let { selectedTrack ->
        val membershipFlow = remember(selectedTrack.id) {
            playlistPickerViewModel.observeTrackPlaylistMembership(selectedTrack.id)
        }
        val membership by membershipFlow.collectAsStateWithLifecycle(initialValue = emptyMap())

        AddToPlaylistSheet(
            track = selectedTrack,
            initialIsFavorite = playlistPickerInitialFavorite,
            playlists = allPlaylists,
            initialPlaylistIds = membership.keys,
            onDismiss = { trackForPlaylistPicker = null },
            onConfirm = { targetFavorite, targetPlaylistIds ->
                playlistPickerViewModel.applySaveSelection(
                    track = selectedTrack,
                    initialFavorite = playlistPickerInitialFavorite,
                    targetFavorite = targetFavorite,
                    initialMembership = membership,
                    targetPlaylistIds = targetPlaylistIds,
                )
                trackForPlaylistPicker = null
            },
            onCreateNewWithTrack = { newName, folderName ->
                playlistPickerViewModel.createPlaylistWithTrack(newName, folderName, selectedTrack)
                trackForPlaylistPicker = null
            },
        )
    }

    pendingDownload?.let { request ->
        DownloadQualitySheet(
            title = request.displayTitle,
            defaultQuality = downloadPrefs.defaultDownloadQuality,
            onDismiss = downloadActionsViewModel::onDismissPendingDownload,
            onConfirm = downloadActionsViewModel::onConfirmPendingDownload,
        )
    }
    }
}
