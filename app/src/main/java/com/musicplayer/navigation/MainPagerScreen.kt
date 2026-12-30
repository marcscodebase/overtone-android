package com.musicplayer.navigation

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerDefaults
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.FabPosition
import androidx.compose.material3.FilledTonalIconToggleButton
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.musicplayer.R
import com.musicplayer.core.designsystem.component.ExpressiveMotion
import com.musicplayer.core.designsystem.component.LocalLeftHandedMode
import com.musicplayer.core.designsystem.component.OfflineStatusBanner
import com.musicplayer.core.designsystem.component.bouncyClickable
import com.musicplayer.core.designsystem.component.pressScale
import com.musicplayer.core.model.Track
import com.musicplayer.feature.catalog.CatalogContent
import com.musicplayer.feature.catalog.CatalogViewModel
import com.musicplayer.feature.home.ExploreTagKind
import com.musicplayer.feature.home.HomeCollectionSection
import com.musicplayer.feature.home.HomeContent
import com.musicplayer.feature.home.HomeViewModel
import com.musicplayer.feature.home.QuickAccessTarget
import com.musicplayer.feature.home.SmartMixType
import com.musicplayer.feature.library.LibraryCollectionSection
import com.musicplayer.feature.library.LibraryContent
import com.musicplayer.feature.library.LibraryFilter
import com.musicplayer.feature.library.LibraryViewModel
import com.musicplayer.feature.library.playlist.CreatePlaylistDialog
import kotlinx.coroutines.launch

@Composable
fun MainPagerRoute(
    onSearchClick: () -> Unit,
    onDaylistClick: () -> Unit,
    onOpenSmartMix: (SmartMixType, seedId: String?, seedName: String?) -> Unit,
    onOpenHomeCollection: (HomeCollectionSection) -> Unit,
    onOpenLibraryCollection: (LibraryCollectionSection) -> Unit,
    onAlbumClick: (String) -> Unit,
    onArtistClick: (String) -> Unit,
    onGoToTrackArtist: (Track) -> Unit,
    onPlaylistClick: (String) -> Unit,
    onAddToPlaylist: (Track) -> Unit,
    onToggleTrackDownload: (Track) -> Unit,
    onSettingsClick: () -> Unit,
    homeViewModel: HomeViewModel = hiltViewModel(),
    libraryViewModel: LibraryViewModel = hiltViewModel(),
    catalogViewModel: CatalogViewModel = hiltViewModel(),
) {
    val pagerState = rememberPagerState(initialPage = 0, pageCount = { 3 })
    val coroutineScope = rememberCoroutineScope()
    val currentPage by remember { derivedStateOf { pagerState.currentPage } }
    val offlineStatus by libraryViewModel.offlineStatus.collectAsStateWithLifecycle()
    val existingPlaylistFolders by libraryViewModel.existingPlaylistFolders.collectAsStateWithLifecycle()
    val libraryUiState by libraryViewModel.uiState.collectAsStateWithLifecycle()
    val isLeftHanded = LocalLeftHandedMode.current
    var showCreatePlaylistDialog by rememberSaveable { mutableStateOf(false) }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        floatingActionButtonPosition = if (isLeftHanded) FabPosition.Start else FabPosition.End,
        topBar = {
            Column(modifier = Modifier.fillMaxWidth()) {
                CompactTopTabBar(
                    selectedPage = currentPage,
                    manualOfflineMode = offlineStatus.manualOfflineMode,
                    onSelectPage = { page ->
                        coroutineScope.launch { pagerState.animateScrollToPage(page) }
                    },
                    onRefreshClick = homeViewModel::refreshLibrary,
                    onToggleOfflineMode = libraryViewModel::onToggleOfflineMode,
                    onSettingsClick = onSettingsClick,
                )
                OfflineStatusBanner(
                    status = offlineStatus,
                    onGoOnlineClick = libraryViewModel::onDisableManualOfflineMode,
                )
            }
        },
        floatingActionButton = {
            val haptic = LocalHapticFeedback.current
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                AnimatedVisibility(
                    visible = currentPage == 1,
                    enter = fadeIn(tween(180)) + scaleIn(
                        initialScale = 0.72f,
                        animationSpec = ExpressiveMotion.playfulOvershoot(),
                    ) + expandVertically(
                        animationSpec = ExpressiveMotion.spatialSpring(),
                        expandFrom = Alignment.Bottom,
                    ),
                    exit = fadeOut(tween(140)) + scaleOut(targetScale = 0.72f) + shrinkVertically(shrinkTowards = Alignment.Bottom),
                ) {
                    val createInteraction = remember { MutableInteractionSource() }
                    SmallFloatingActionButton(
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            showCreatePlaylistDialog = true
                        },
                        interactionSource = createInteraction,
                        containerColor = MaterialTheme.colorScheme.secondaryContainer,
                        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.pressScale(createInteraction, pressedScale = 0.90f),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Add,
                            contentDescription = stringResource(R.string.playlist_create_new),
                        )
                    }
                }
                AnimatedVisibility(
                    visible = currentPage == 1 || currentPage == 2,
                    enter = fadeIn(tween(180)) + scaleIn(
                        initialScale = 0.72f,
                        animationSpec = ExpressiveMotion.playfulOvershoot(),
                    ) + expandVertically(
                        animationSpec = ExpressiveMotion.spatialSpring(),
                        expandFrom = Alignment.Bottom,
                    ),
                    exit = fadeOut(tween(140)) + scaleOut(targetScale = 0.72f) + shrinkVertically(shrinkTowards = Alignment.Bottom),
                ) {
                    val shuffleInteraction = remember { MutableInteractionSource() }
                    FloatingActionButton(
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            if (currentPage == 1) {
                                libraryViewModel.onShuffleLibrary()
                            } else {
                                catalogViewModel.onShuffleCatalog()
                            }
                        },
                        interactionSource = shuffleInteraction,
                        modifier = Modifier.pressScale(shuffleInteraction, pressedScale = 0.91f),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Shuffle,
                            contentDescription = stringResource(R.string.library_shuffle_all),
                        )
                    }
                }
                val searchInteraction = remember { MutableInteractionSource() }
                FloatingActionButton(
                    onClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onSearchClick()
                    },
                    interactionSource = searchInteraction,
                    modifier = Modifier.pressScale(searchInteraction, pressedScale = 0.91f),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Search,
                        contentDescription = stringResource(R.string.nav_search),
                    )
                }
            }
        },
    ) { innerPadding ->
        HorizontalPager(
            state = pagerState,
            beyondViewportPageCount = 1,
            flingBehavior = PagerDefaults.flingBehavior(
                state = pagerState,
                snapPositionalThreshold = 0.22f,
                snapAnimationSpec = spring(stiffness = Spring.StiffnessMedium),
            ),
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) { page ->
            when (page) {
                0 -> HomePagerPage(
                    viewModel = homeViewModel,
                    onDaylistClick = onDaylistClick,
                    onOpenSmartMix = onOpenSmartMix,
                    onOpenHomeCollection = onOpenHomeCollection,
                    onOpenLibraryCollection = onOpenLibraryCollection,
                    onShowAllPlaylists = {
                        libraryViewModel.onClosePlaylistFolder()
                        libraryViewModel.onFilterSelected(LibraryFilter.PLAYLISTS, forceSelect = true)
                        coroutineScope.launch { pagerState.animateScrollToPage(1) }
                    },
                    onAlbumClick = onAlbumClick,
                    onArtistClick = onArtistClick,
                    onGoToTrackArtist = onGoToTrackArtist,
                    onPlaylistClick = onPlaylistClick,
                    onAddToPlaylist = onAddToPlaylist,
                    onToggleTrackDownload = onToggleTrackDownload,
                )

                1 -> LibraryPagerPage(
                    viewModel = libraryViewModel,
                    onOpenCollection = onOpenLibraryCollection,
                    onAlbumClick = onAlbumClick,
                    onArtistClick = onArtistClick,
                    onPlaylistClick = onPlaylistClick,
                )

                2 -> CatalogPagerPage(
                    viewModel = catalogViewModel,
                    onAlbumClick = onAlbumClick,
                    onArtistClick = onArtistClick,
                    onGoToTrackArtist = onGoToTrackArtist,
                    onAddToPlaylist = onAddToPlaylist,
                    onToggleTrackDownload = onToggleTrackDownload,
                )
            }
        }
    }

    if (showCreatePlaylistDialog) {
        CreatePlaylistDialog(
            existingFolders = existingPlaylistFolders,
            initialFolder = libraryUiState.selectedPlaylistFolder,
            onDismiss = { showCreatePlaylistDialog = false },
            onConfirm = { name, folderName ->
                showCreatePlaylistDialog = false
                libraryViewModel.onCreatePlaylist(name = name, folderName = folderName)
            },
        )
    }
}

@Composable
private fun HomePagerPage(
    viewModel: HomeViewModel,
    onDaylistClick: () -> Unit,
    onOpenSmartMix: (SmartMixType, seedId: String?, seedName: String?) -> Unit,
    onOpenHomeCollection: (HomeCollectionSection) -> Unit,
    onOpenLibraryCollection: (LibraryCollectionSection) -> Unit,
    onShowAllPlaylists: () -> Unit,
    onAlbumClick: (String) -> Unit,
    onArtistClick: (String) -> Unit,
    onGoToTrackArtist: (Track) -> Unit,
    onPlaylistClick: (String) -> Unit,
    onAddToPlaylist: (Track) -> Unit,
    onToggleTrackDownload: (Track) -> Unit,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.checkDaylistSlot()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    HomeContent(
        state = state,
        onRefresh = viewModel::refreshLibrary,
        onQuickAccessClick = { tile ->
            when (val target = tile.target) {
                is QuickAccessTarget.AlbumTarget -> onAlbumClick(target.albumId)
                is QuickAccessTarget.PlaylistTarget -> onPlaylistClick(target.playlistId)
                is QuickAccessTarget.ArtistTarget -> onArtistClick(target.artistId)
                is QuickAccessTarget.CollectionTarget -> onOpenLibraryCollection(target.section)
            }
        },
        onQuickAccessPlay = viewModel::onPlayQuickAccess,
        onSmartMixClick = { mix ->
            if (mix.type == SmartMixType.DAYLIST) {
                onDaylistClick()
            } else {
                onOpenSmartMix(mix.type, mix.seedId, mix.seedName)
            }
        },
        onSmartMixPlay = viewModel::onPlaySmartMix,
        onSpotlightOpen = { album -> onAlbumClick(album.id) },
        onSpotlightPlay = viewModel::onPlaySpotlightAlbum,
        onSpotlightNext = viewModel::onNextSpotlight,
        onExploreTagClick = { tag ->
            when (tag.kind) {
                ExploreTagKind.GENRE -> onOpenSmartMix(SmartMixType.GENRE_MIX, null, tag.value)
                ExploreTagKind.DECADE -> onOpenSmartMix(SmartMixType.DECADE_MIX, tag.value, tag.label)
            }
        },
        onShowAllRecentlyAdded = { onOpenHomeCollection(HomeCollectionSection.RECENTLY_ADDED) },
        onShowAllMoreFromArtists = { onOpenHomeCollection(HomeCollectionSection.MORE_FROM_ARTISTS_YOU_LOVE) },
        onShowAllRediscover = { onOpenHomeCollection(HomeCollectionSection.REDISCOVER_ALBUMS) },
        onShowAllUnplayed = { onOpenHomeCollection(HomeCollectionSection.UNPLAYED_GEMS) },
        onShowAllPlaylists = onShowAllPlaylists,
        onShowAllRecentlyPlayed = { onOpenHomeCollection(HomeCollectionSection.RECENTLY_PLAYED) },
        onAlbumClick = onAlbumClick,
        onPlaylistClick = onPlaylistClick,
        onTrackClick = { tracks, index ->
            viewModel.onTrackClick(
                tracks = tracks,
                index = index,
                contextLabel = "Recently Played",
                contextKind = com.musicplayer.player.QueueContextKind.LIBRARY,
            )
        },
        onAddToQueue = viewModel::onAddToQueue,
        onAddToPlaylist = onAddToPlaylist,
        onToggleTrackDownload = onToggleTrackDownload,
        onGoToArtist = onGoToTrackArtist,
    )
}

@Composable
private fun LibraryPagerPage(
    viewModel: LibraryViewModel,
    onOpenCollection: (LibraryCollectionSection) -> Unit,
    onAlbumClick: (String) -> Unit,
    onArtistClick: (String) -> Unit,
    onPlaylistClick: (String) -> Unit,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val existingFolders by viewModel.existingPlaylistFolders.collectAsStateWithLifecycle()
    LibraryContent(
        state = state,
        existingFolders = existingFolders,
        onRefresh = viewModel::refreshLibrary,
        onFilterSelected = { filter -> viewModel.onFilterSelected(filter) },
        onClearFilter = viewModel::onClearFilter,
        onSortSelected = viewModel::onSortSelected,
        onTogglePin = viewModel::onTogglePin,
        onOpenCollection = onOpenCollection,
        onOpenPlaylistFolder = viewModel::onOpenPlaylistFolder,
        onClosePlaylistFolder = viewModel::onClosePlaylistFolder,
        onMovePlaylistToFolder = viewModel::onMovePlaylistToFolder,
        onRenameFolder = viewModel::onRenameFolder,
        onUngroupFolder = viewModel::onUngroupFolder,
        onAlbumClick = onAlbumClick,
        onArtistClick = onArtistClick,
        onPlaylistClick = onPlaylistClick,
    )
}

@Composable
private fun CatalogPagerPage(
    viewModel: CatalogViewModel,
    onAlbumClick: (String) -> Unit,
    onArtistClick: (String) -> Unit,
    onGoToTrackArtist: (Track) -> Unit,
    onAddToPlaylist: (Track) -> Unit,
    onToggleTrackDownload: (Track) -> Unit,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    CatalogContent(
        state = state,
        onRefresh = viewModel::refreshCatalog,
        onTabSelected = viewModel::onTabSelected,
        onSortSelected = viewModel::onSortSelected,
        onAlbumClick = onAlbumClick,
        onArtistClick = onArtistClick,
        onTrackClick = viewModel::onPlayTracks,
        onAddToQueue = viewModel::onAddToQueue,
        onAddToPlaylist = onAddToPlaylist,
        onToggleTrackDownload = onToggleTrackDownload,
        onGoToTrackArtist = onGoToTrackArtist,
    )
}

@Composable
private fun CompactTopTabBar(
    selectedPage: Int,
    manualOfflineMode: Boolean,
    onSelectPage: (Int) -> Unit,
    onRefreshClick: () -> Unit,
    onToggleOfflineMode: () -> Unit,
    onSettingsClick: () -> Unit,
) {
    Surface(
        color = MaterialTheme.colorScheme.surface,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(start = 10.dp, end = 4.dp, top = 8.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            TopTabPill(
                label = stringResource(R.string.nav_home),
                selected = selectedPage == 0,
                onClick = { onSelectPage(0) },
            )
            TopTabPill(
                label = stringResource(R.string.nav_library),
                selected = selectedPage == 1,
                onClick = { onSelectPage(1) },
            )
            TopTabPill(
                label = stringResource(R.string.nav_catalog),
                selected = selectedPage == 2,
                onClick = { onSelectPage(2) },
            )
            Spacer(modifier = Modifier.weight(1f))
            val scope = rememberCoroutineScope()
            val haptic = LocalHapticFeedback.current
            val refreshSpin = remember { Animatable(0f) }
            val refreshInteraction = remember { MutableInteractionSource() }
            IconButton(
                onClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    scope.launch {
                        refreshSpin.snapTo(0f)
                        refreshSpin.animateTo(360f, animationSpec = tween(520, easing = ExpressiveMotion.EmphasizedDecelerate))
                    }
                    onRefreshClick()
                },
                interactionSource = refreshInteraction,
                modifier = Modifier.pressScale(refreshInteraction, pressedScale = 0.88f),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Refresh,
                    contentDescription = stringResource(R.string.action_refresh),
                    modifier = Modifier.graphicsLayer { rotationZ = refreshSpin.value },
                )
            }
            AnimatedVisibility(
                visible = selectedPage != 0,
                enter = fadeIn(tween(180)) + scaleIn(initialScale = 0.72f, animationSpec = ExpressiveMotion.snappySpring()) + expandHorizontally(),
                exit = fadeOut(tween(140)) + scaleOut(targetScale = 0.72f) + shrinkHorizontally(),
            ) {
                val offlineInteraction = remember { MutableInteractionSource() }
                FilledTonalIconToggleButton(
                    checked = manualOfflineMode,
                    onCheckedChange = {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onToggleOfflineMode()
                    },
                    interactionSource = offlineInteraction,
                    modifier = Modifier.pressScale(offlineInteraction, pressedScale = 0.88f),
                ) {
                    AnimatedContent(
                        targetState = manualOfflineMode,
                        transitionSpec = {
                            (fadeIn(tween(160)) + scaleIn(initialScale = 0.7f, animationSpec = ExpressiveMotion.snappySpring())) togetherWith
                                (fadeOut(tween(120)) + scaleOut(targetScale = 0.7f))
                        },
                        label = "offline_toggle_icon",
                    ) { isOffline ->
                        Icon(
                            imageVector = if (isOffline) Icons.Rounded.CloudOff else Icons.Rounded.CloudDone,
                            contentDescription = stringResource(R.string.offline_toggle_desc),
                        )
                    }
                }
            }
            val settingsInteraction = remember { MutableInteractionSource() }
            IconButton(
                onClick = onSettingsClick,
                interactionSource = settingsInteraction,
                modifier = Modifier.pressScale(settingsInteraction, pressedScale = 0.88f),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Settings,
                    contentDescription = stringResource(R.string.action_settings),
                )
            }
        }
    }
}

@Composable
private fun TopTabPill(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val backgroundColor by animateColorAsState(
        targetValue = if (selected) {
            MaterialTheme.colorScheme.secondaryContainer
        } else {
            Color.Transparent
        },
        animationSpec = tween(durationMillis = 220),
        label = "top_tab_bg",
    )
    val textColor by animateColorAsState(
        targetValue = if (selected) {
            MaterialTheme.colorScheme.onSecondaryContainer
        } else {
            MaterialTheme.colorScheme.onSurfaceVariant
        },
        animationSpec = tween(durationMillis = 220),
        label = "top_tab_text",
    )

    Surface(
        color = backgroundColor,
        shape = CircleShape,
        modifier = Modifier
            .bouncyClickable(pressedScale = 0.93f, shape = CircleShape, onClick = onClick),
    ) {
        Box(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                color = textColor,
            )
        }
    }
}
