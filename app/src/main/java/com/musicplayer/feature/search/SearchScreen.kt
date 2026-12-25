package com.musicplayer.feature.search

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.musicplayer.R
import com.musicplayer.core.designsystem.component.AlbumCarouselCard
import com.musicplayer.core.designsystem.component.ArtistCircleCard
import com.musicplayer.core.designsystem.component.ArtworkCard
import com.musicplayer.core.designsystem.component.EmptyState
import com.musicplayer.core.designsystem.component.OfflineStatusBanner
import com.musicplayer.core.designsystem.component.PlaylistCarouselCard
import com.musicplayer.core.designsystem.component.SectionHeader
import com.musicplayer.core.designsystem.component.TrackRow
import com.musicplayer.core.model.LyricSearchMatch
import com.musicplayer.core.model.SearchFilterScope
import com.musicplayer.core.model.SearchTopResult
import com.musicplayer.core.model.Track
import com.musicplayer.core.search.SearchTextNormalizer
import java.text.Normalizer
import java.util.Locale

@Composable
fun SearchRoute(
    onBackClick: () -> Unit,
    onAlbumClick: (String) -> Unit,
    onArtistClick: (String) -> Unit,
    onGoToTrackArtist: (Track) -> Unit,
    onPlaylistClick: (String) -> Unit,
    onAddToPlaylist: (Track) -> Unit,
    onToggleTrackDownload: (Track) -> Unit,
    viewModel: SearchViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    SearchScreen(
        state = state,
        onBackClick = onBackClick,
        onQueryChanged = viewModel::onQueryChanged,
        onClearQuery = viewModel::onClearQuery,
        onSearchSubmitted = viewModel::onSearchSubmitted,
        onRecentSearchClick = viewModel::onRecentSearchSelected,
        onRemoveRecentSearch = viewModel::onRemoveRecentSearch,
        onClearRecentSearches = viewModel::onClearRecentSearches,
        onFilterSelected = viewModel::onFilterSelected,
        onAlbumClick = { albumId ->
            viewModel.onSearchResultOpened()
            onAlbumClick(albumId)
        },
        onArtistClick = { artistId ->
            viewModel.onSearchResultOpened()
            onArtistClick(artistId)
        },
        onGoToTrackArtist = onGoToTrackArtist,
        onPlaylistClick = { playlistId ->
            viewModel.onSearchResultOpened()
            onPlaylistClick(playlistId)
        },
        onTrackClick = viewModel::onPlayTrack,
        onPlayTopResult = viewModel::onPlayTopResult,
        onAddToQueue = viewModel::onAddToQueue,
        onAddToPlaylist = onAddToPlaylist,
        onToggleTrackDownload = onToggleTrackDownload,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SearchScreen(
    state: SearchUiState,
    onBackClick: () -> Unit,
    onQueryChanged: (String) -> Unit,
    onClearQuery: () -> Unit,
    onSearchSubmitted: () -> Unit,
    onRecentSearchClick: (String) -> Unit,
    onRemoveRecentSearch: (String) -> Unit,
    onClearRecentSearches: () -> Unit,
    onFilterSelected: (SearchFilterScope) -> Unit,
    onAlbumClick: (String) -> Unit,
    onArtistClick: (String) -> Unit,
    onGoToTrackArtist: (Track) -> Unit,
    onPlaylistClick: (String) -> Unit,
    onTrackClick: (List<Track>, Int) -> Unit,
    onPlayTopResult: (SearchTopResult) -> Unit,
    onAddToQueue: (Track) -> Unit,
    onAddToPlaylist: (Track) -> Unit,
    onToggleTrackDownload: (Track) -> Unit,
    modifier: Modifier = Modifier,
) {
    val focusRequester = remember { FocusRequester() }
    val keyboardController = LocalSoftwareKeyboardController.current
    val selectedFilter = state.selectedFilter

    val displayedTracks = when (selectedFilter) {
        SearchFilterScope.ALL,
        SearchFilterScope.SONGS,
        -> state.results.tracks

        SearchFilterScope.DOWNLOADED -> state.results.tracks.filter { it.isDownloaded }
        else -> emptyList()
    }
    val displayedAlbums = when (selectedFilter) {
        SearchFilterScope.ALL,
        SearchFilterScope.ALBUMS,
        -> state.results.albums

        else -> emptyList()
    }
    val displayedArtists = when (selectedFilter) {
        SearchFilterScope.ALL,
        SearchFilterScope.ARTISTS,
        -> state.results.artists

        else -> emptyList()
    }
    val displayedPlaylists = when (selectedFilter) {
        SearchFilterScope.ALL,
        SearchFilterScope.PLAYLISTS,
        -> state.results.playlists

        else -> emptyList()
    }
    val displayedLyricMatches = when (selectedFilter) {
        SearchFilterScope.ALL,
        SearchFilterScope.LYRICS,
        -> state.results.lyricMatches

        else -> emptyList()
    }
    val topResult = state.results.topResult
    val showTopResult = selectedFilter == SearchFilterScope.ALL && topResult != null
    val hasVisibleResults = showTopResult ||
        displayedTracks.isNotEmpty() ||
        displayedAlbums.isNotEmpty() ||
        displayedArtists.isNotEmpty() ||
        displayedPlaylists.isNotEmpty() ||
        displayedLyricMatches.isNotEmpty()

    LaunchedEffect(Unit) {
        if (state.query.isEmpty()) {
            focusRequester.requestFocus()
        }
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = stringResource(R.string.nav_search),
                        style = MaterialTheme.typography.headlineMedium,
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBackClick) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = stringResource(R.string.action_back),
                        )
                    }
                },
            )
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            OfflineStatusBanner(status = state.offlineStatus)
            OutlinedTextField(
                value = state.query,
                onValueChange = onQueryChanged,
                placeholder = { Text(stringResource(R.string.search_placeholder)) },
                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                trailingIcon = {
                    if (state.query.isNotEmpty()) {
                        IconButton(onClick = onClearQuery) {
                            Icon(
                                Icons.Rounded.Close,
                                contentDescription = stringResource(R.string.action_clear),
                            )
                        }
                    }
                },
                singleLine = true,
                shape = MaterialTheme.shapes.large,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(
                    onSearch = {
                        onSearchSubmitted()
                        keyboardController?.hide()
                    },
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp)
                    .focusRequester(focusRequester),
            )

            if (state.query.isNotBlank()) {
                SearchFilterRow(
                    selectedFilter = selectedFilter,
                    onFilterSelected = onFilterSelected,
                )
            }

            if (state.isSearching) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }

            if (state.results.isOfflineFallback && state.query.isNotBlank()) {
                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = stringResource(R.string.search_offline_banner),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                    )
                }
            }

            when {
                state.query.isBlank() && state.recentSearches.isNotEmpty() -> {
                    RecentSearchesList(
                        recentSearches = state.recentSearches,
                        onRecentSearchClick = onRecentSearchClick,
                        onRemoveRecentSearch = onRemoveRecentSearch,
                        onClearRecentSearches = onClearRecentSearches,
                        modifier = Modifier.fillMaxSize(),
                    )
                }

                state.query.isBlank() -> {
                    EmptyState(
                        title = stringResource(R.string.search_prompt_title),
                        subtitle = stringResource(R.string.search_prompt_subtitle),
                        icon = Icons.Rounded.Search,
                        modifier = Modifier.fillMaxSize(),
                    )
                }

                !state.isSearching && !hasVisibleResults -> {
                    EmptyState(
                        title = stringResource(R.string.search_no_results_title),
                        subtitle = stringResource(R.string.search_no_results_subtitle),
                        icon = Icons.Rounded.Search,
                        modifier = Modifier.fillMaxSize(),
                    )
                }

                else -> {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(bottom = 24.dp),
                    ) {
                        if (selectedFilter == SearchFilterScope.ALL && topResult != null) {
                            item(key = "search_top_result") {
                                TopResultCard(
                                    result = topResult,
                                    query = state.query,
                                    isOffline = state.isOffline,
                                    onClick = {
                                        when (topResult) {
                                            is SearchTopResult.TrackResult -> onTrackClick(
                                                listOf(topResult.track),
                                                0,
                                            )

                                            is SearchTopResult.AlbumResult -> onAlbumClick(topResult.album.id)
                                            is SearchTopResult.ArtistResult -> onArtistClick(topResult.artist.id)
                                            is SearchTopResult.PlaylistResult -> onPlaylistClick(topResult.playlist.id)
                                        }
                                    },
                                    onPlay = { onPlayTopResult(topResult) },
                                )
                            }
                        }

                        if (displayedTracks.isNotEmpty()) {
                            item(key = "search_tracks_header") {
                                SectionHeader(
                                    title = stringResource(
                                        when (selectedFilter) {
                                            SearchFilterScope.DOWNLOADED -> R.string.library_filter_downloaded
                                            else -> R.string.library_filter_songs
                                        },
                                    ),
                                )
                            }
                            itemsIndexed(
                                items = displayedTracks,
                                key = { _, track -> "s_track_${track.id}" },
                            ) { index, track ->
                                TrackRow(
                                    track = track,
                                    isPlaying = track.id == state.activeTrackId,
                                    enabled = !state.isOffline || track.isDownloaded,
                                    onClick = { onTrackClick(displayedTracks, index) },
                                    onAddToQueue = { onAddToQueue(track) },
                                    onAddToPlaylist = { onAddToPlaylist(track) },
                                    onToggleDownload = { onToggleTrackDownload(track) },
                                    onGoToAlbum = track.albumId?.let { id -> { onAlbumClick(id) } },
                                    onGoToArtist = { onGoToTrackArtist(track) },
                                )
                            }
                        }

                        if (displayedLyricMatches.isNotEmpty()) {
                            item(key = "search_lyrics_header") {
                                Spacer(modifier = Modifier.height(8.dp))
                                SectionHeader(title = stringResource(R.string.search_lyrics_section))
                            }
                            items(
                                items = displayedLyricMatches,
                                key = { "s_lyric_${it.track.id}" },
                            ) { match ->
                                LyricMatchRow(
                                    match = match,
                                    query = state.query,
                                    isPlaying = match.track.id == state.activeTrackId,
                                    enabled = !state.isOffline || match.track.isDownloaded,
                                    onClick = { onTrackClick(listOf(match.track), 0) },
                                )
                            }
                        }

                        if (displayedAlbums.isNotEmpty()) {
                            item(key = "search_albums_header") {
                                Spacer(modifier = Modifier.height(8.dp))
                                SectionHeader(title = stringResource(R.string.library_filter_albums))
                            }
                            item(key = "search_albums_row") {
                                LazyRow(
                                    contentPadding = PaddingValues(horizontal = 16.dp),
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    items(
                                        items = displayedAlbums,
                                        key = { "s_album_${it.id}" },
                                    ) { album ->
                                        AlbumCarouselCard(
                                            album = album,
                                            onClick = { onAlbumClick(album.id) },
                                        )
                                    }
                                }
                            }
                        }

                        if (displayedArtists.isNotEmpty()) {
                            item(key = "search_artists_header") {
                                Spacer(modifier = Modifier.height(8.dp))
                                SectionHeader(title = stringResource(R.string.library_filter_artists))
                            }
                            item(key = "search_artists_row") {
                                LazyRow(
                                    contentPadding = PaddingValues(horizontal = 16.dp),
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    items(
                                        items = displayedArtists,
                                        key = { "s_artist_${it.id}" },
                                    ) { artist ->
                                        ArtistCircleCard(
                                            artist = artist,
                                            onClick = { onArtistClick(artist.id) },
                                        )
                                    }
                                }
                            }
                        }

                        if (displayedPlaylists.isNotEmpty()) {
                            item(key = "search_playlists_header") {
                                Spacer(modifier = Modifier.height(8.dp))
                                SectionHeader(title = stringResource(R.string.library_filter_playlists))
                            }
                            item(key = "search_playlists_row") {
                                LazyRow(
                                    contentPadding = PaddingValues(horizontal = 16.dp),
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    items(
                                        items = displayedPlaylists,
                                        key = { "s_playlist_${it.id}" },
                                    ) { playlist ->
                                        PlaylistCarouselCard(
                                            playlist = playlist,
                                            onClick = { onPlaylistClick(playlist.id) },
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SearchFilterRow(
    selectedFilter: SearchFilterScope,
    onFilterSelected: (SearchFilterScope) -> Unit,
) {
    LazyRow(
        modifier = Modifier.fillMaxWidth(),
        contentPadding = PaddingValues(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        items(
            items = SearchFilterScope.entries,
            key = { it.name },
        ) { scope ->
            FilterChip(
                selected = selectedFilter == scope,
                onClick = { onFilterSelected(scope) },
                label = { Text(searchFilterLabel(scope)) },
            )
        }
    }
}

@Composable
private fun searchFilterLabel(scope: SearchFilterScope): String = when (scope) {
    SearchFilterScope.ALL -> stringResource(R.string.search_filter_all)
    SearchFilterScope.SONGS -> stringResource(R.string.library_filter_songs)
    SearchFilterScope.ALBUMS -> stringResource(R.string.library_filter_albums)
    SearchFilterScope.ARTISTS -> stringResource(R.string.library_filter_artists)
    SearchFilterScope.PLAYLISTS -> stringResource(R.string.library_filter_playlists)
    SearchFilterScope.LYRICS -> stringResource(R.string.search_filter_lyrics)
    SearchFilterScope.DOWNLOADED -> stringResource(R.string.library_filter_downloaded)
}

@Composable
private fun TopResultCard(
    result: SearchTopResult,
    query: String,
    isOffline: Boolean,
    onClick: () -> Unit,
    onPlay: () -> Unit,
) {
    val title: String
    val subtitle: String
    val typeLabel: String
    val artworkUrl: String?
    val fallbackIcon: ImageVector
    val isCircular: Boolean
    val canPlay: Boolean
    var playEnabled = true

    when (result) {
        is SearchTopResult.TrackResult -> {
            val track = result.track
            title = track.title
            subtitle = listOf(track.artistName, track.albumName)
                .filter { it.isNotBlank() }
                .joinToString(" • ")
            typeLabel = stringResource(R.string.search_result_type_song)
            artworkUrl = track.artworkUrl
            fallbackIcon = Icons.Rounded.MusicNote
            isCircular = false
            canPlay = true
            playEnabled = !isOffline || track.isDownloaded
        }

        is SearchTopResult.AlbumResult -> {
            val album = result.album
            title = album.title
            subtitle = album.artistName
            typeLabel = stringResource(R.string.search_result_type_album)
            artworkUrl = album.artworkUrl
            fallbackIcon = Icons.Rounded.Album
            isCircular = false
            canPlay = true
        }

        is SearchTopResult.ArtistResult -> {
            val artist = result.artist
            title = artist.name
            subtitle = stringResource(R.string.search_result_album_count, artist.albumCount)
            typeLabel = stringResource(R.string.search_result_type_artist)
            artworkUrl = artist.artworkUrl
            fallbackIcon = Icons.Rounded.Person
            isCircular = true
            canPlay = false
        }

        is SearchTopResult.PlaylistResult -> {
            val playlist = result.playlist
            title = playlist.name
            val trackCountLabel = stringResource(R.string.search_result_song_count, playlist.trackCount)
            subtitle = listOfNotNull(
                playlist.folderName?.takeIf { it.isNotBlank() },
                trackCountLabel,
            ).joinToString(" • ")
            typeLabel = stringResource(R.string.search_result_type_playlist)
            artworkUrl = playlist.artworkUrl
            fallbackIcon = Icons.AutoMirrored.Rounded.QueueMusic
            isCircular = false
            canPlay = true
        }
    }

    ElevatedCard(
        onClick = onClick,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ArtworkCard(
                imageUrl = artworkUrl,
                contentDescription = title,
                shape = if (isCircular) CircleShape else MaterialTheme.shapes.medium,
                fallbackIcon = fallbackIcon,
                fallbackIconSize = 30.dp,
                modifier = Modifier.size(72.dp),
            )
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer,
                    shape = MaterialTheme.shapes.extraSmall,
                ) {
                    Text(
                        text = typeLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                    )
                }
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = highlightMatches(title, query),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (canPlay) {
                Spacer(modifier = Modifier.width(8.dp))
                FilledTonalIconButton(
                    onClick = onPlay,
                    enabled = playEnabled,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.PlayArrow,
                        contentDescription = stringResource(R.string.action_play),
                    )
                }
            }
        }
    }
}

@Composable
private fun LyricMatchRow(
    match: LyricSearchMatch,
    query: String,
    isPlaying: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val track = match.track
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ArtworkCard(
            imageUrl = track.artworkUrl,
            contentDescription = track.albumName,
            shape = MaterialTheme.shapes.extraSmall,
            fallbackIcon = Icons.Rounded.MusicNote,
            fallbackIconSize = 22.dp,
            modifier = Modifier.size(48.dp),
        )
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = highlightMatches(track.title, query),
                    style = MaterialTheme.typography.titleSmall,
                    color = if (isPlaying) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Surface(
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    shape = MaterialTheme.shapes.extraSmall,
                ) {
                    Text(
                        text = stringResource(R.string.search_lyrics_badge),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                    )
                }
            }
            Text(
                text = track.artistName,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = highlightMatches(match.snippet, query),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun highlightMatches(text: String, query: String): AnnotatedString {
    val tokens = SearchTextNormalizer.queryTokens(query).filter { it.isNotEmpty() }
    if (tokens.isEmpty() || text.isEmpty()) return AnnotatedString(text)

    val normalized = StringBuilder()
    val originalIndexMap = ArrayList<Int>(text.length)
    for (index in text.indices) {
        val mapped = normalizeCharForHighlight(text[index])
        for (c in mapped) {
            normalized.append(c)
            originalIndexMap += index
        }
    }
    if (normalized.isEmpty()) return AnnotatedString(text)

    val normalizedText = normalized.toString()
    val ranges = ArrayList<IntRange>()
    for (token in tokens) {
        var searchFrom = 0
        while (searchFrom < normalizedText.length) {
            val found = normalizedText.indexOf(token, startIndex = searchFrom)
            if (found < 0) break
            val end = found + token.length - 1
            if (found < originalIndexMap.size && end < originalIndexMap.size) {
                ranges += originalIndexMap[found]..originalIndexMap[end]
            }
            searchFrom = found + token.length
        }
    }
    if (ranges.isEmpty()) return AnnotatedString(text)

    val merged = ArrayList<IntRange>()
    for (range in ranges.sortedBy { it.first }) {
        val last = merged.lastOrNull()
        if (last != null && range.first <= last.last + 1) {
            merged[merged.lastIndex] = last.first..maxOf(last.last, range.last)
        } else {
            merged += range
        }
    }

    val highlightStyle = SpanStyle(
        color = MaterialTheme.colorScheme.primary,
        fontWeight = FontWeight.Bold,
    )
    return buildAnnotatedString {
        append(text)
        for (range in merged) {
            val start = range.first.coerceIn(0, text.length)
            val end = (range.last + 1).coerceIn(start, text.length)
            if (end > start) {
                addStyle(highlightStyle, start, end)
            }
        }
    }
}

private val HIGHLIGHT_DIACRITIC_MARKS = Regex("\\p{M}+")

private fun normalizeCharForHighlight(ch: Char): String {
    if (ch == '\'' || ch == '\u2019' || ch == '\u2018' || ch == '\u02BC') return ""
    if (ch == '&' || ch == '+') return " and "
    val lowered = ch.toString().lowercase(Locale.ROOT).replace("ß", "ss")
    val stripped = try {
        Normalizer.normalize(lowered, Normalizer.Form.NFD)
            .replace(HIGHLIGHT_DIACRITIC_MARKS, "")
    } catch (_: Exception) {
        lowered
    }
    val output = StringBuilder()
    for (c in stripped) {
        if (Character.isLetterOrDigit(c)) {
            output.append(c)
        } else {
            output.append(' ')
        }
    }
    return output.toString()
}

@Composable
private fun RecentSearchesList(
    recentSearches: List<String>,
    onRecentSearchClick: (String) -> Unit,
    onRemoveRecentSearch: (String) -> Unit,
    onClearRecentSearches: () -> Unit,
    modifier: Modifier = Modifier,
) {
    LazyColumn(
        modifier = modifier,
        contentPadding = PaddingValues(bottom = 24.dp),
    ) {
        item(key = "search_history_header") {
            SectionHeader(
                title = stringResource(R.string.search_history_title),
                actionLabel = stringResource(R.string.search_history_clear_all),
                onActionClick = onClearRecentSearches,
            )
        }
        items(
            items = recentSearches,
            key = { "search_history_${it.lowercase()}" },
        ) { query ->
            RecentSearchRow(
                query = query,
                onClick = { onRecentSearchClick(query) },
                onRemove = { onRemoveRecentSearch(query) },
            )
        }
    }
}

@Composable
private fun RecentSearchRow(
    query: String,
    onClick: () -> Unit,
    onRemove: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .heightIn(min = 52.dp)
            .padding(start = 16.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = Icons.Rounded.History,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(22.dp),
        )
        Spacer(modifier = Modifier.width(16.dp))
        Text(
            text = query,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        IconButton(onClick = onRemove) {
            Icon(
                imageVector = Icons.Rounded.Close,
                contentDescription = stringResource(R.string.search_history_remove, query),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}
