package io.saier.overtone.wear.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.rotary.onRotaryScrollEvent
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.wear.compose.foundation.pager.VerticalPager
import androidx.wear.compose.foundation.pager.rememberPagerState
import androidx.wear.compose.material3.AppScaffold
import androidx.wear.compose.material3.TimeText
import androidx.wear.compose.material3.TimeTextDefaults
import androidx.wear.compose.material3.VerticalPageIndicator
import androidx.wear.compose.material3.VerticalPagerScaffold
import androidx.wear.compose.material3.timeTextCurvedText
import io.saier.overtone.wear.ui.components.AmbientVinylScreen
import io.saier.overtone.wear.ui.components.BrowseHubScreen
import io.saier.overtone.wear.ui.components.CollectionDetailScreen
import io.saier.overtone.wear.ui.components.FeedbackToastPill
import io.saier.overtone.wear.ui.components.PlayerControlsScreen
import io.saier.overtone.wear.ui.components.PlaylistPickerScreen
import io.saier.overtone.wear.ui.components.QualityPickerScreen
import io.saier.overtone.wear.ui.components.RetroVinylTurntableScreen
import io.saier.overtone.wear.ui.components.VolumeArcOverlay
import io.saier.overtone.wear.ui.theme.LocalOvertoneAccents
import io.saier.overtone.wear.ui.theme.OvertoneWearTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs

/**
 * Root Wear OS Composable for Overtone Companion (optimized for 45mm Pixel Watch 4).
 *
 * 2D Navigation Architecture:
 * - Page 0 (Startscreen): Retro Vinyl Turntable with rotating album cover, animated tonearm,
 *   always-visible curved clock (`TimeText`), and outer circular progress ring
 * - Page 1 (Swipe down): Player Controls (Previous · Play/Pause · Skip · 2-stage Save · Volume)
 * - Page 2 (Swipe down): 3-Part Horizontal Browse Hub starting on Center (Eigene Library with
 *   Zuletzt gehörte Playlists), Swipe Left = Startseite (Home), Swipe Right = Katalog
 */
@Composable
fun OvertoneWearApp(
    viewModel: WearAppViewModel,
    isAmbient: Boolean = false,
    ambientUpdateTick: Int = 0,
    modifier: Modifier = Modifier,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    OvertoneWearTheme(
        artworkBitmap = uiState.artworkBitmap,
        artworkUrl = uiState.playback.artworkUrl,
        artworkKey = uiState.playback.trackId,
    ) {
        OvertoneWearAppContent(
            viewModel = viewModel,
            uiState = uiState,
            isAmbient = isAmbient,
            ambientUpdateTick = ambientUpdateTick,
            modifier = modifier,
        )
    }
}

@Composable
private fun OvertoneWearAppContent(
    viewModel: WearAppViewModel,
    uiState: WearAppUiState,
    isAmbient: Boolean,
    ambientUpdateTick: Int,
    modifier: Modifier = Modifier,
) {
    val scope = rememberCoroutineScope()
    val dynamicAccents = LocalOvertoneAccents.current

    if (isAmbient) {
        AmbientVinylScreen(
            playback = uiState.playback,
            artworkBitmap = uiState.artworkBitmap,
            ambientUpdateTick = ambientUpdateTick,
            modifier = modifier,
        )
        return
    }

    val verticalPagerState = rememberPagerState(
        initialPage = 0,
        pageCount = { 3 },
    )
    // Browse Hub starts in the middle (Page 1 = Eigene Library)
    val browseHorizontalPagerState = rememberPagerState(
        initialPage = 1,
        pageCount = { 3 },
    )

    val rotaryFocusRequester = remember { FocusRequester() }
    var rotaryAccumulator by remember { mutableFloatStateOf(0f) }

    // Auto-fade the vertical pager indicator shortly after settling so it never cuts into the
    // outer 360° progress ring on the Retro Vinyl start screen. Also snap cleanly if a nested
    // scroll ever leaves the pager slightly off-page.
    var showVerticalIndicator by remember { mutableStateOf(false) }
    LaunchedEffect(
        verticalPagerState.isScrollInProgress,
        verticalPagerState.currentPage,
        verticalPagerState.currentPageOffsetFraction,
    ) {
        if (verticalPagerState.isScrollInProgress) {
            showVerticalIndicator = true
        } else {
            if (abs(verticalPagerState.currentPageOffsetFraction) > 0.01f) {
                verticalPagerState.animateScrollToPage(verticalPagerState.currentPage)
            }
            delay(1_200L)
            showVerticalIndicator = false
        }
    }

    LaunchedEffect(viewModel) {
        viewModel.navigationEvents.collect { event ->
            when (event) {
                WearNavigationEvent.ScrollToVinylStart -> {
                    verticalPagerState.animateScrollToPage(0)
                }
            }
        }
    }

    // Request rotary focus whenever we're on Vinyl or Player Controls without an overlay
    val isRotaryVolumeActive = verticalPagerState.currentPage < 2 &&
        uiState.playlistPicker == null &&
        uiState.collectionDetail == null &&
        !uiState.showQualityPicker
    LaunchedEffect(isRotaryVolumeActive) {
        if (isRotaryVolumeActive) {
            runCatching { rotaryFocusRequester.requestFocus() }
        }
    }

    // Handle back gestures cleanly across overlays & vertical/horizontal hierarchy
    BackHandler(
        enabled = uiState.playlistPicker != null ||
            uiState.collectionDetail != null ||
            uiState.showQualityPicker ||
            verticalPagerState.currentPage != 0,
    ) {
        when {
            uiState.showQualityPicker -> viewModel.dismissQualityPicker()
            uiState.playlistPicker != null -> viewModel.dismissPlaylistPicker()
            uiState.collectionDetail != null -> viewModel.dismissCollectionDetail()
            verticalPagerState.currentPage == 2 && browseHorizontalPagerState.currentPage != 1 -> {
                scope.launch { browseHorizontalPagerState.animateScrollToPage(1) }
            }
            verticalPagerState.currentPage != 0 -> {
                scope.launch { verticalPagerState.animateScrollToPage(0) }
            }
        }
    }

    val dynamicClockStyle = TimeTextDefaults.timeTextStyle(color = dynamicAccents.clockColor)

    AppScaffold(
        timeText = {
            TimeText { time ->
                timeTextCurvedText(time = time, style = dynamicClockStyle)
            }
        },
        modifier = modifier.fillMaxSize(),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .onRotaryScrollEvent { event ->
                    if (!isRotaryVolumeActive) return@onRotaryScrollEvent false
                    rotaryAccumulator += event.verticalScrollPixels
                    val threshold = 48f
                    if (rotaryAccumulator >= threshold) {
                        rotaryAccumulator = 0f
                        viewModel.adjustVolume(+1)
                    } else if (rotaryAccumulator <= -threshold) {
                        rotaryAccumulator = 0f
                        viewModel.adjustVolume(-1)
                    }
                    true
                }
                .focusRequester(rotaryFocusRequester)
                .focusable(enabled = isRotaryVolumeActive),
        ) {
            VerticalPagerScaffold(
                pagerState = verticalPagerState,
                pageIndicator = {
                    AnimatedVisibility(
                        visible = showVerticalIndicator,
                        enter = fadeIn(),
                        exit = fadeOut(),
                    ) {
                        VerticalPageIndicator(pagerState = verticalPagerState)
                    }
                },
            ) {
                VerticalPager(
                    state = verticalPagerState,
                    rotaryScrollableBehavior = null,
                    modifier = Modifier.fillMaxSize(),
                ) { page ->
                    when (page) {
                        0 -> RetroVinylTurntableScreen(
                            playback = uiState.playback,
                            artworkBitmap = uiState.artworkBitmap,
                            onTogglePlayPause = viewModel::togglePlayPause,
                            onSeekTo = viewModel::seekTo,
                        )

                        1 -> PlayerControlsScreen(
                            playback = uiState.playback,
                            volume = uiState.volume,
                            onTogglePlayPause = viewModel::togglePlayPause,
                            onSkipPrevious = viewModel::skipPrevious,
                            onSkipNext = viewModel::skipNext,
                            onSaveClick = viewModel::onSaveButtonClicked,
                            onVolumeBump = { viewModel.adjustVolume(+1) },
                            onToggleShuffle = viewModel::toggleShuffle,
                            onQualityClick = viewModel::openQualityPicker,
                        )

                        else -> BrowseHubScreen(
                            horizontalPagerState = browseHorizontalPagerState,
                            isBrowseActive = verticalPagerState.currentPage == 2 &&
                                !verticalPagerState.isScrollInProgress &&
                                uiState.playlistPicker == null &&
                                uiState.collectionDetail == null &&
                                !uiState.showQualityPicker,
                            home = uiState.home,
                            library = uiState.library,
                            catalog = uiState.catalog,
                            selectedCatalogTab = uiState.selectedCatalogTab,
                            onSelectCatalogTab = viewModel::selectCatalogTab,
                            onBrowseItemClick = viewModel::onBrowseItemClicked,
                            onShuffleLibrary = viewModel::playLibraryShuffle,
                            onShuffleCatalog = viewModel::playCatalogShuffle,
                            onRefresh = viewModel::requestSync,
                        )
                    }
                }
            }

            // Collection detail overlay (tracks of a selected playlist/album/artist/mix)
            AnimatedVisibility(
                visible = uiState.collectionDetail != null,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier.fillMaxSize(),
            ) {
                uiState.collectionDetail?.let { detail ->
                    CollectionDetailScreen(
                        state = detail,
                        onPlayAll = { shuffle ->
                            viewModel.playItemAndReturnToVinyl(
                                kind = detail.kind,
                                itemId = detail.itemId,
                                startTrackId = null,
                                shuffle = shuffle,
                            )
                        },
                        onPlayTrack = { track ->
                            viewModel.playItemAndReturnToVinyl(
                                kind = detail.kind,
                                itemId = detail.itemId,
                                startTrackId = track.id,
                                shuffle = false,
                            )
                        },
                        onDismiss = viewModel::dismissCollectionDetail,
                    )
                }
            }

            // 2-stage Save Playlist Picker overlay
            AnimatedVisibility(
                visible = uiState.playlistPicker != null,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier.fillMaxSize(),
            ) {
                uiState.playlistPicker?.let { picker ->
                    PlaylistPickerScreen(
                        state = picker,
                        onToggleFavorite = viewModel::togglePickerFavorite,
                        onTogglePlaylist = viewModel::togglePickerPlaylist,
                        onCommit = viewModel::commitPlaylistPicker,
                        onDismiss = viewModel::dismissPlaylistPicker,
                    )
                }
            }

            // Audio Quality Picker overlay (opened by tapping the quality pill on Player screen)
            AnimatedVisibility(
                visible = uiState.showQualityPicker,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier.fillMaxSize(),
            ) {
                QualityPickerScreen(
                    currentQuality = uiState.playback.streamQuality,
                    activeBadgeLabel = uiState.playback.audioQualityLabel,
                    onSelectQuality = viewModel::selectStreamQuality,
                    onDismiss = viewModel::dismissQualityPicker,
                )
            }

            // Radial rotary volume overlay on the right display edge
            VolumeArcOverlay(
                visible = uiState.showVolumeOverlay,
                volume = uiState.volume,
                modifier = Modifier.fillMaxSize(),
            )

            // Transient confirmation toast pill
            FeedbackToastPill(
                message = uiState.feedbackBanner,
                modifier = Modifier.align(Alignment.BottomCenter),
            )
        }
    }
}
