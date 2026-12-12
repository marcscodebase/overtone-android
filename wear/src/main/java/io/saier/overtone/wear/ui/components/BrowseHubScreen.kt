package io.saier.overtone.wear.ui.components

import android.os.SystemClock
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.rotary.onPreRotaryScrollEvent
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.wear.compose.foundation.lazy.ScalingLazyColumn
import androidx.wear.compose.foundation.lazy.items
import androidx.wear.compose.foundation.lazy.rememberScalingLazyListState
import androidx.wear.compose.foundation.pager.HorizontalPager
import androidx.wear.compose.foundation.pager.PagerState
import androidx.wear.compose.foundation.rotary.RotaryScrollableDefaults
import androidx.wear.compose.foundation.rotary.rotaryScrollable
import androidx.wear.compose.material3.Button
import androidx.wear.compose.material3.ButtonDefaults
import androidx.wear.compose.material3.FilledTonalButton
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.ListHeader
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.Text
import coil3.compose.AsyncImage
import io.saier.overtone.wear.R
import io.saier.overtone.wear.protocol.WearBrowseItem
import io.saier.overtone.wear.protocol.WearBrowseKind
import io.saier.overtone.wear.protocol.WearCatalogSnapshot
import io.saier.overtone.wear.protocol.WearHomeSnapshot
import io.saier.overtone.wear.protocol.WearLibrarySnapshot
import io.saier.overtone.wear.ui.CatalogCategoryTab
import io.saier.overtone.wear.ui.theme.OvertoneOledBlack
import kotlinx.coroutines.launch
import kotlinx.coroutines.yield

private class RotaryNestedScrollGuard {
    private var lastRotaryUptimeMs: Long = 0L

    fun markRotary() {
        lastRotaryUptimeMs = SystemClock.uptimeMillis()
    }

    fun clearRotary() {
        lastRotaryUptimeMs = 0L
    }

    fun isRotaryActive(): Boolean {
        val elapsed = SystemClock.uptimeMillis() - lastRotaryUptimeMs
        return lastRotaryUptimeMs > 0L && elapsed in 0L..600L
    }
}

/**
 * View 3 (Swipe down from Player Controls): 3-Part Horizontal Browse Hub.
 *
 * - Page 0 (Left): Startseite (Home) — Jump Back In, Daylist / Smart Mixes, Recently Added
 * - Page 1 (Center, DEFAULT): Eigene Library — Zuletzt gehörte Playlists first, Collections,
 *   Playlists, Albums, Artists
 * - Page 2 (Right): Katalog — Full Jellyfin server catalog (Albums, Artists, Playlists, Tracks)
 */
@Composable
fun BrowseHubScreen(
    horizontalPagerState: PagerState,
    isBrowseActive: Boolean,
    home: WearHomeSnapshot,
    library: WearLibrarySnapshot,
    catalog: WearCatalogSnapshot,
    selectedCatalogTab: CatalogCategoryTab,
    onSelectCatalogTab: (CatalogCategoryTab) -> Unit,
    onBrowseItemClick: (WearBrowseItem) -> Unit,
    onShuffleLibrary: () -> Unit,
    onShuffleCatalog: () -> Unit,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scope = rememberCoroutineScope()
    val rotaryGuard = remember { RotaryNestedScrollGuard() }
    // Prevent rotary crown over-scroll at the top/bottom of Browse lists from leaking via
    // nested scroll into the parent VerticalPager (which left the screen half-stuck between
    // Player Controls and Browse Hub), while keeping finger touch swipes 100% responsive.
    val blockRotaryNestedScroll = remember(rotaryGuard) {
        object : NestedScrollConnection {
            override fun onPostScroll(
                consumed: Offset,
                available: Offset,
                source: NestedScrollSource,
            ): Offset {
                if (available.y != 0f && rotaryGuard.isRotaryActive()) {
                    return Offset(0f, available.y)
                }
                return Offset.Zero
            }

            override suspend fun onPostFling(
                consumed: Velocity,
                available: Velocity,
            ): Velocity {
                if (available.y != 0f && rotaryGuard.isRotaryActive()) {
                    return Velocity(0f, available.y)
                }
                return Velocity.Zero
            }
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(OvertoneOledBlack)
            .onPreRotaryScrollEvent {
                rotaryGuard.markRotary()
                false
            }
            .pointerInput(rotaryGuard) {
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        if (event.changes.any { it.pressed }) {
                            rotaryGuard.clearRotary()
                        }
                    }
                }
            }
            .nestedScroll(blockRotaryNestedScroll)
            .testTag("browse_hub_screen"),
    ) {
        HorizontalPager(
            state = horizontalPagerState,
            rotaryScrollableBehavior = null,
            modifier = Modifier.fillMaxSize(),
        ) { page ->
            val isPageFocused = isBrowseActive &&
                horizontalPagerState.currentPage == page &&
                !horizontalPagerState.isScrollInProgress
            when (page) {
                0 -> HomeBrowsePage(
                    isPageFocused = isPageFocused,
                    home = home,
                    onItemClick = onBrowseItemClick,
                    onRefresh = onRefresh,
                )

                1 -> LibraryBrowsePage(
                    isPageFocused = isPageFocused,
                    library = library,
                    onShuffleLibrary = onShuffleLibrary,
                    onItemClick = onBrowseItemClick,
                    onRefresh = onRefresh,
                )

                else -> CatalogBrowsePage(
                    isPageFocused = isPageFocused,
                    catalog = catalog,
                    selectedTab = selectedCatalogTab,
                    onSelectTab = onSelectCatalogTab,
                    onShuffleCatalog = onShuffleCatalog,
                    onItemClick = onBrowseItemClick,
                    onRefresh = onRefresh,
                )
            }
        }

        // Compact top header scrim + indicator showing the 3 horizontal panes: Home · Library · Katalog
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(54.dp)
                .align(Alignment.TopCenter)
                .background(
                    androidx.compose.ui.graphics.Brush.verticalGradient(
                        0.0f to OvertoneOledBlack,
                        0.72f to Color(0xEA000000),
                        1.0f to Color.Transparent,
                    ),
                ),
            contentAlignment = Alignment.BottomCenter,
        ) {
            BrowseHubTopIndicator(
                currentPage = horizontalPagerState.currentPage,
                onSelectPage = { target ->
                    scope.launch { horizontalPagerState.animateScrollToPage(target) }
                },
                modifier = Modifier.padding(bottom = 6.dp),
            )
        }
    }
}

@Composable
private fun BrowseHubTopIndicator(
    currentPage: Int,
    onSelectPage: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val labels = listOf(
        stringResource(R.string.tab_home),
        stringResource(R.string.tab_library),
        stringResource(R.string.tab_catalog),
    )
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(50))
            .background(MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 0.88f))
            .padding(horizontal = 8.dp, vertical = 3.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        labels.forEachIndexed { index, label ->
            val selected = index == currentPage
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .clickable { onSelectPage(index) }
                    .padding(horizontal = 4.dp, vertical = 1.dp)
                    .testTag("browse_tab_$index"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(if (selected) 5.dp else 4.dp)
                        .clip(CircleShape)
                        .background(
                            if (selected) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.outline
                            },
                        ),
                )
                if (selected) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontSize = 10.sp,
                            fontWeight = FontWeight.SemiBold,
                        ),
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

@Composable
private fun HomeBrowsePage(
    isPageFocused: Boolean,
    home: WearHomeSnapshot,
    onItemClick: (WearBrowseItem) -> Unit,
    onRefresh: () -> Unit,
) {
    val listState = rememberScalingLazyListState(initialCenterItemIndex = 0)
    val focusRequester = remember { FocusRequester() }
    LaunchedEffect(isPageFocused) {
        if (isPageFocused) {
            yield()
            runCatching { focusRequester.requestFocus() }
        }
    }
    ScalingLazyColumn(
        state = listState,
        autoCentering = null,
        rotaryScrollableBehavior = null,
        modifier = Modifier
            .fillMaxSize()
            .rotaryScrollable(
                behavior = RotaryScrollableDefaults.behavior(scrollableState = listState),
                focusRequester = focusRequester,
            )
            .testTag("home_browse_page"),
        contentPadding = PaddingValues(top = 56.dp, bottom = 54.dp, start = 14.dp, end = 14.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (home.mixes.isEmpty() && home.recentlyAddedAlbums.isEmpty()) {
            item {
                EmptyBrowseCard(
                    title = "Discovery leer",
                    onRefresh = onRefresh,
                )
            }
        } else {
            // Pure Discovery Startseite: Smart Mixes first, then Discover Albums (no Jump Back In duplication)
            if (home.mixes.isNotEmpty()) {
                item { SectionTitle(stringResource(R.string.section_made_for_you)) }
                items(home.mixes, key = { "mix_${it.kind}_${it.id}" }) { item ->
                    WearBrowseRow(item = item, highlighted = true, onClick = { onItemClick(item) })
                }
            }
            if (home.recentlyAddedAlbums.isNotEmpty()) {
                item { SectionTitle(stringResource(R.string.section_discover)) }
                items(home.recentlyAddedAlbums, key = { "disc_${it.id}" }) { item ->
                    WearBrowseRow(item = item, onClick = { onItemClick(item) })
                }
            }
        }
    }
}

@Composable
private fun LibraryBrowsePage(
    isPageFocused: Boolean,
    library: WearLibrarySnapshot,
    onShuffleLibrary: () -> Unit,
    onItemClick: (WearBrowseItem) -> Unit,
    onRefresh: () -> Unit,
) {
    val listState = rememberScalingLazyListState(initialCenterItemIndex = 0)
    val focusRequester = remember { FocusRequester() }
    LaunchedEffect(isPageFocused) {
        if (isPageFocused) {
            yield()
            runCatching { focusRequester.requestFocus() }
        }
    }
    ScalingLazyColumn(
        state = listState,
        autoCentering = null,
        rotaryScrollableBehavior = null,
        modifier = Modifier
            .fillMaxSize()
            .rotaryScrollable(
                behavior = RotaryScrollableDefaults.behavior(scrollableState = listState),
                focusRequester = focusRequester,
            )
            .testTag("library_browse_page"),
        contentPadding = PaddingValues(top = 56.dp, bottom = 54.dp, start = 14.dp, end = 14.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (library.isEmpty) {
            item {
                EmptyBrowseCard(
                    title = "Library wird geladen",
                    onRefresh = onRefresh,
                )
            }
        } else {
            // Prominent Shuffle Library button right at the top
            item(key = "library_shuffle_btn") {
                PrimaryShuffleActionButton(
                    label = stringResource(R.string.action_shuffle_library),
                    onClick = onShuffleLibrary,
                    testTag = "library_shuffle_button",
                )
            }
            // Standard center screen starts prominently with recently played playlists!
            if (library.recentPlaylists.isNotEmpty()) {
                item { SectionTitle(stringResource(R.string.section_recent_playlists)) }
                items(library.recentPlaylists, key = { "rec_pl_${it.id}" }) { item ->
                    WearBrowseRow(
                        item = item,
                        highlighted = true,
                        onClick = { onItemClick(item) },
                    )
                }
            }
            if (library.builtInCollections.isNotEmpty()) {
                item { SectionTitle(stringResource(R.string.section_collections)) }
                items(library.builtInCollections, key = { "col_${it.id}" }) { item ->
                    WearBrowseRow(item = item, onClick = { onItemClick(item) })
                }
            }
            if (library.playlists.isNotEmpty()) {
                item { SectionTitle(stringResource(R.string.section_playlists)) }
                items(library.playlists, key = { "lib_pl_${it.id}" }) { item ->
                    WearBrowseRow(item = item, onClick = { onItemClick(item) })
                }
            }
            if (library.albums.isNotEmpty()) {
                item { SectionTitle(stringResource(R.string.section_albums)) }
                items(library.albums, key = { "lib_al_${it.id}" }) { item ->
                    WearBrowseRow(item = item, onClick = { onItemClick(item) })
                }
            }
            if (library.artists.isNotEmpty()) {
                item { SectionTitle(stringResource(R.string.section_artists)) }
                items(library.artists, key = { "lib_ar_${it.id}" }) { item ->
                    WearBrowseRow(item = item, onClick = { onItemClick(item) })
                }
            }
        }
    }
}

@Composable
private fun CatalogBrowsePage(
    isPageFocused: Boolean,
    catalog: WearCatalogSnapshot,
    selectedTab: CatalogCategoryTab,
    onSelectTab: (CatalogCategoryTab) -> Unit,
    onShuffleCatalog: () -> Unit,
    onItemClick: (WearBrowseItem) -> Unit,
    onRefresh: () -> Unit,
) {
    val listState = rememberScalingLazyListState(initialCenterItemIndex = 0)
    val focusRequester = remember { FocusRequester() }
    LaunchedEffect(isPageFocused) {
        if (isPageFocused) {
            yield()
            runCatching { focusRequester.requestFocus() }
        }
    }
    val activeItems = when (selectedTab) {
        CatalogCategoryTab.ALBUMS -> catalog.albums
        CatalogCategoryTab.ARTISTS -> catalog.artists
        CatalogCategoryTab.PLAYLISTS -> catalog.playlists
        CatalogCategoryTab.TRACKS -> catalog.tracks
    }

    ScalingLazyColumn(
        state = listState,
        autoCentering = null,
        rotaryScrollableBehavior = null,
        modifier = Modifier
            .fillMaxSize()
            .rotaryScrollable(
                behavior = RotaryScrollableDefaults.behavior(scrollableState = listState),
                focusRequester = focusRequester,
            )
            .testTag("catalog_browse_page"),
        contentPadding = PaddingValues(top = 58.dp, bottom = 54.dp, start = 14.dp, end = 14.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        // Prominent Shuffle entire Catalog button right at the top
        if (!catalog.isEmpty) {
            item(key = "catalog_shuffle_btn") {
                PrimaryShuffleActionButton(
                    label = stringResource(R.string.action_shuffle_catalog),
                    onClick = onShuffleCatalog,
                    testTag = "catalog_shuffle_button",
                )
            }
        }

        // Compact 2x2 category chip bar for Alben / Künstler / Playlists / Titel
        item(key = "catalog_tabs") {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 2.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    CatalogFilterChip(
                        tab = CatalogCategoryTab.ALBUMS,
                        selected = selectedTab == CatalogCategoryTab.ALBUMS,
                        onClick = { onSelectTab(CatalogCategoryTab.ALBUMS) },
                        modifier = Modifier.weight(1f),
                    )
                    CatalogFilterChip(
                        tab = CatalogCategoryTab.ARTISTS,
                        selected = selectedTab == CatalogCategoryTab.ARTISTS,
                        onClick = { onSelectTab(CatalogCategoryTab.ARTISTS) },
                        modifier = Modifier.weight(1f),
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    CatalogFilterChip(
                        tab = CatalogCategoryTab.PLAYLISTS,
                        selected = selectedTab == CatalogCategoryTab.PLAYLISTS,
                        onClick = { onSelectTab(CatalogCategoryTab.PLAYLISTS) },
                        modifier = Modifier.weight(1f),
                    )
                    CatalogFilterChip(
                        tab = CatalogCategoryTab.TRACKS,
                        selected = selectedTab == CatalogCategoryTab.TRACKS,
                        onClick = { onSelectTab(CatalogCategoryTab.TRACKS) },
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }

        if (activeItems.isEmpty()) {
            item {
                EmptyBrowseCard(
                    title = "Keine ${selectedTab.label}",
                    onRefresh = onRefresh,
                )
            }
        } else {
            items(activeItems, key = { "cat_${it.kind}_${it.id}" }) { item ->
                WearBrowseRow(item = item, onClick = { onItemClick(item) })
            }
        }
    }
}

@Composable
private fun PrimaryShuffleActionButton(
    label: String,
    onClick: () -> Unit,
    testTag: String,
) {
    Button(
        onClick = onClick,
        colors = ButtonDefaults.buttonColors(
            containerColor = MaterialTheme.colorScheme.primary,
            contentColor = MaterialTheme.colorScheme.onPrimary,
        ),
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 9.dp),
        modifier = Modifier
            .fillMaxWidth()
            .testTag(testTag),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = Icons.Rounded.Shuffle,
                contentDescription = null,
                modifier = Modifier.size(16.dp),
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium.copy(
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 12.sp,
                ),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun CatalogFilterChip(
    tab: CatalogCategoryTab,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(50))
            .background(
                if (selected) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.surfaceContainer
                },
            )
            .clickable(onClick = onClick)
            .padding(vertical = 6.dp, horizontal = 8.dp)
            .testTag("catalog_filter_${tab.name.lowercase()}"),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = tab.label,
            style = MaterialTheme.typography.labelSmall.copy(
                fontSize = 11.sp,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            ),
            color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun SectionTitle(title: String) {
    ListHeader(
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.labelSmall.copy(
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
            ),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
fun WearBrowseRow(
    item: WearBrowseItem,
    onClick: () -> Unit,
    highlighted: Boolean = false,
    modifier: Modifier = Modifier,
) {
    FilledTonalButton(
        onClick = onClick,
        colors = ButtonDefaults.filledTonalButtonColors(
            containerColor = if (highlighted) {
                MaterialTheme.colorScheme.surfaceContainerHigh
            } else {
                MaterialTheme.colorScheme.surfaceContainer
            },
            contentColor = MaterialTheme.colorScheme.onSurface,
        ),
        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
        modifier = modifier
            .fillMaxWidth()
            .testTag("browse_item_${item.id}"),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BrowseItemLeadingThumbnail(
                artworkUrl = item.artworkUrl,
                kind = item.kind,
            )
            Spacer(modifier = Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = item.title,
                    style = MaterialTheme.typography.labelMedium.copy(
                        fontWeight = FontWeight.Medium,
                        fontSize = 13.sp,
                    ),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (item.subtitle.isNotBlank()) {
                    Text(
                        text = item.subtitle,
                        style = MaterialTheme.typography.bodySmall.copy(fontSize = 10.sp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
private fun BrowseItemLeadingThumbnail(
    artworkUrl: String?,
    kind: WearBrowseKind,
) {
    val fallbackIcon: ImageVector = when (kind) {
        WearBrowseKind.FAVORITES -> Icons.Rounded.Favorite
        WearBrowseKind.DOWNLOADED -> Icons.Rounded.DownloadDone
        WearBrowseKind.PLAYLIST, WearBrowseKind.PLAYLIST_FOLDER -> Icons.AutoMirrored.Rounded.QueueMusic
        WearBrowseKind.ALBUM -> Icons.Rounded.Album
        WearBrowseKind.ARTIST -> Icons.Rounded.Person
        WearBrowseKind.DAYLIST, WearBrowseKind.SMART_MIX -> Icons.Rounded.AutoAwesome
        WearBrowseKind.TRACK -> Icons.Rounded.MusicNote
        WearBrowseKind.LIBRARY_SHUFFLE, WearBrowseKind.CATALOG_SHUFFLE -> Icons.Rounded.Shuffle
    }
    val shape = if (kind == WearBrowseKind.ARTIST) CircleShape else RoundedCornerShape(8.dp)
    val tint = if (kind == WearBrowseKind.FAVORITES || kind == WearBrowseKind.DAYLIST) {
        MaterialTheme.colorScheme.primary
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }

    Box(
        modifier = Modifier
            .size(30.dp)
            .clip(shape)
            .background(MaterialTheme.colorScheme.surfaceContainerHigh),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = fallbackIcon,
            contentDescription = null,
            tint = tint,
            modifier = Modifier.size(16.dp),
        )
        if (!artworkUrl.isNullOrBlank()) {
            AsyncImage(
                model = artworkUrl,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

@Composable
private fun EmptyBrowseCard(
    title: String,
    onRefresh: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        Button(
            onClick = onRefresh,
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
        ) {
            Icon(
                imageVector = Icons.Rounded.Refresh,
                contentDescription = null,
                modifier = Modifier.size(16.dp),
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(text = "Aktualisieren", fontSize = 12.sp)
        }
    }
}
