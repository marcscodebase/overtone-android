# Overtone (`io.saier.overtone`) — Features

A complete, code-verified overview of all features currently implemented in **Overtone** (`io.saier.overtone`), a native Android 12–15 (`minSdk 31`, `targetSdk 35`) audiophile lossless Jellyfin music client built with Kotlin, Jetpack Compose, Pure Material You, and AndroidX Media3.

---

## 1. Jellyfin Connection, Auth & Two-Way Sync
- **Flexible Server Support:** Connects to personal Jellyfin servers over **HTTP and HTTPS**, including local LAN IPs, custom ports, Tailscale hostnames, reverse proxies, and user-installed CA certificates for private home-lab PKIs, with automatic `http://` vs. `https://` URL normalization for local/private/Tailscale hosts.
- **3-Step Sign-In & Library Picker:** Supports **Username / Password** and server-enabled **Jellyfin Quick Connect** (live 3-second polling and code regeneration), followed by automatic Music library discovery and selection (auto-skipped when only one music library exists).
- **Encrypted Credential Storage & Header Auth:** Stores server sessions and access tokens encrypted at rest using **Android Keystore (AES-256-GCM)**. Injects `Authorization` and `X-Emby-Token` headers dynamically per request so tokens never appear in stream/download URLs or logs.
- **Two-Way Jellyfin Sync:**
  - **Playback Reporting:** Reports start, 15-second periodic progress, pause/resume, and stop events (requiring ≥ 5 s playback to increment local play counts) so Jellyfin play counts, *Last Played*, and *Recently Played* stay up to date.
  - **Favorites / Likes:** Optimistic local updates for tracks, albums, and artists synced back to Jellyfin.
  - **Playlists:** Full CRUD (create, rename, delete, add/remove tracks, reorder tracks) synced directly to Jellyfin.
  - **Offline Sync Outbox:** Queues favorites, playback stops, and playlist edits (rename, folder move, add/remove/reorder tracks) and playlist deletions made while offline in Room, flushing eagerly on reconnect and via WorkManager retries (plus manual *Sync now* in Settings). Playlist deletion uses local 60 s deletion tombstones, queues offline when the server is unreachable, cleans up HTTP 404 stale playlists automatically, and restores the playlist from authoritative server state if the server refuses deletion (missing permissions). Creating playlists requires an online connection.

---

## 2. Built-In App-Only Userspace WireGuard Tunnel
- **Zero System VPN Required:** Embeds official **`wireguard-go` + `gVisor netstack`** directly inside the app process (`libwguserspace.so`, 16 KB page-aligned for Android 15+, bundled for `arm64-v8a` and `x86_64` with graceful fallback on 32-bit devices) without using Android's `VpnService`.
- **100 % App-Isolated:** Only Overtone connects to your home network; all other Android apps remain untouched, no Android VPN slot is occupied, no system VPN icon appears, and another system VPN can run in parallel.
- **Authenticated Loopback Bridge:** Routes all app networking — **Jellyfin API, ExoPlayer streams, Lyrics API, Coil cover art, and background downloads** — through a loopback-only (`127.0.0.1`) HTTP & HTTPS (`CONNECT`) proxy secured with a fresh random 256-bit token on every tunnel start/restart, internal home-network DNS resolution (e.g. `.fritz.box`, `.home.arpa`), and automatic OkHttp connection-pool eviction on tunnel transitions.
- **Three Tunnel Modes:**
  - **Off:** Direct connections only.
  - **Auto (Smart Home Detection):** Connects directly on home Wi-Fi (or whenever the Jellyfin server is publicly reachable); automatically starts WireGuard for private/local home hosts or when direct probing fails across Wi-Fi and cellular handoffs.
  - **Always:** Always routes Overtone traffic through the WireGuard tunnel.
- **Easy Setup & Diagnostics:**
  - Import standard `wg-quick` `.conf` files (FritzBox, wg-easy, PiVPN, OPNsense) via file picker or paste dialog, supporting IPv4/IPv6 endpoints, optional `PresharedKey`, and sensible defaults (`MTU 1280`, `25 s` keepalive, `1.1.1.1` fallback DNS).
  - The entire WireGuard configuration (private key, preshared key, peer key, endpoint, tunnel IPs, DNS) is stored **AES-256-GCM encrypted in the Android Keystore**.
  - Accessible both from **Settings → Home Network (WireGuard)** and directly from the **Login screen** for first-time setup away from home.
  - Live status card (5 states, 3-second polling) showing handshake age and RX/TX byte counters, profile summary with replace/remove controls, and an end-to-end **Test connection** button with latency readout.

---

## 3. Pure Material You UI & Gesture Navigation
- **Strict Pure Material You Theming:** Uses `dynamicDarkColorScheme` / `dynamicLightColorScheme` derived strictly from the system wallpaper with zero hardcoded UI hex colors, edge-to-edge rendering, animated shimmer loading placeholders, retry/empty states, and Coil 3 artwork caching (20 % RAM + 150 MB disk cache). Includes an explicit **Appearance** selector (**System / Light / Dark**) persisted on-device and an **Overtone harmonic-ring brand mark** on the login screen.
- **Swipeable 3-Tab Navigation:** Single-row top bar (`Home` | `Library` | `Catalog`) backed by a smooth 3-page `HorizontalPager` with no bottom navigation bar.
- **Contextual Floating Action Buttons:**
  - **Home:** Floating **Search** FAB.
  - **Library:** Stacked **Search** FAB, **Shuffle Library** FAB above it, and a smaller **Create Playlist (`+`)** FAB on top.
  - **Catalog:** Stacked **Search** FAB and **Shuffle Catalog** FAB above it.
- **Persistent Floating Mini-Player:** Floats above the system navigation bar on browse and detail screens (hidden on Settings, Storage, and WireGuard screens) with album art, title/artist, quick `+`/`✓` save button, play/pause with buffering indicator, thin progress bar, horizontal swipe to skip tracks, and tap to expand.
- **Natural Touch Gestures & One-Handed Ergonomics:**
  - **Vertical Alphabetical Fast-Scroller & Opposite-Side Index Rail:** Draggable Material You edge scrollbar across all long lists (*Catalog*, *Library*, *Favorite Songs*, *Downloaded Songs*, *Smart Mixes*, *Recently Added*, *Recently Played*, discovery shelves, and long *Playlists*) with automatic row clearance so `⋮` overflow menus never collide with the scrollbar lane. While scrubbing, a full top-to-bottom section overview rail (`★`, `#`, `A–Z`, release years, or track indices) with a magnified active letter callout glides in on the **opposite side** of the screen from the thumb (left edge for right-handed use, right edge in Left-Handed Mode) so your thumb never obscures the current letter, paired with subtle haptic ticks on section changes.
  - **Left-Handed Mode (Off by Default):** Optional toggle in Settings that shifts the fast-scroller, floating action buttons, Mini-Player controls, Now Playing Queue/Lyrics shortcuts, and Queue drag handles to the left edge for effortless left-handed one-handed use while keeping the default layout optimized for right-handed use.
  - **Pull down to dismiss** detail screens (*Album*, *Artist*, *Artist Collections*, *Playlist*, *Daylist*, *Smart Mixes*, *Favorite Songs*, *Downloaded Songs*, *Recently Added*, *Recently Played*, and discovery album lists) smoothly from the top of the list or top bar (automatically disabled during Playlist Reorder Mode).
  - **Swipe right on playable song rows** on Home and detail screens for instant Spotify-style *Add to Queue* with haptic feedback (disabled on unavailable offline rows, Catalog Songs, Last Played, and Playlist Reorder Mode so tab swiping never collides with row actions).
  - **Swipe left / right in Now Playing** to skip to the next or previous track with animated cover-art tracking.

---

## 4. 3-Zone Home, Smart Mixes & Unified Search
- **Zone 1 — Quick Access ("Jump Back In"):** Compact 2×3 speed-dial grid at the very top of Home combining recently played albums, pinned Library collections (*Favorite Songs*, *Downloaded Songs*), and top playlists — each tile supports tap-to-open and a 1-tap instant Play button, automatically shifting to downloaded content when offline.
- **Zone 2 — Smart Mixes ("Made For You" — Jellyfin + Offline-First):**
  - **Daylist:** Deterministically blends familiar favorites/rotation (~45 %), rediscovery tracks (~30 %), and unplayed catalog gems (~25 %) into a 50-track mix refreshed 4 times daily (`00:00`, `06:00`, `12:00`, `18:00`) plus on-demand **Refresh now** in the detail screen.
  - **On Repeat:** Your heavy-rotation tracks ranked by play count, recency, and favorites.
  - **Jellyfin Instant Mix:** Live radio powered by Jellyfin's native `InstantMixApi` when online, seamlessly falling back to a local Room mix when offline or unreachable. Start a mix from any non-local track's overflow menu (**Start Instant Mix**) or directly from an artist's detail top bar.
  - **Time Capsule:** Rediscover beloved tracks & favorites you haven't played in weeks/months.
  - **Deep Cuts:** Completely unplayed tracks (`playCount == 0`) from your catalog, weighted toward artists you already love.
- **Zone 3 — Conscious Listening & Discovery ("From Your Shelf"):**
  - **Album Spotlight Card:** Calm Apple-Music/Roon-inspired hero pick with contextual reason badges (*From an artist you love*, *Haven't played in X mo*, *Unplayed in your catalog*, *Newly added • Unplayed*), 1-tap **Play**, and a **Dice / Next Pick** button to flip through albums right on Home.
  - **Explore by Genre & Era:** Synced Jellyfin **Genre** chips (cached locally in Room) and **Decade** chips (`2020s`, `2010s`, `90s`, …) opening dedicated genre/era Smart Mixes powered by Jellyfin's `InstantMixApi` online and Room locally offline.
  - **Curated Discovery Album Shelves** (all with **Show all** list views): **More from Artists You Love** (unplayed albums by your favorite/most-played artists), **Rediscover Albums** (previously played albums with relative *last played* labels), **Unplayed Gems** (daily-rotated unplayed server albums), and **Recently Added**, followed by compact **Your Playlists** and **Recently Played** sections.
- **Smart Local-First Fuzzy & Lyrics Search:** 80 ms debounced unified search runs the local Room catalog first with Unicode/diacritic/accent folding, apostrophe stripping, punctuation-collapsed matching (`AC/DC` ↔ `ACDC`), Damerau-Levenshtein typo tolerance (adjacent transpositions plus prefix-fuzzy incomplete tokens with short-token noise guards), and multi-token cross-field matching across track title, artists (including featured artists), album, genres, year, and playlist folder/name. Ranked tiers (exact field > full prefix > word-boundary prefix > substring/collapsed punctuation > fuzzy 1-edit > lyrics FTS with phrase bonus > fuzzy 2-edit) combine with bounded personalization tie-breakers (favorites, play count, recent plays, and an offline downloaded boost), plus a **Top Result** hero card across tracks/albums/artists/playlists and an online Jellyfin supplement only when local matches are sparse. Native filter chips (`All`, `Songs`, `Albums`, `Artists`, `Playlists`, `Lyrics`, and `Downloaded`), query-term highlighting in the Top Result title and lyrics match snippets, a dedicated **Lyrics** section with highlighted single-line snippets, an offline fallback banner, and a "No matches found" empty state.
- **Persistent Lyrics Cache, FTS4 Search & Background Indexer:** Lyrics are persisted in Room (`lyrics_cache`, 7-day positive / 24-hour negative TTL; transient failures are never negative-cached or wiped) with a synchronized FTS4 index (`lyrics_fts`, sanitized prefix queries only) for offline diacritic-insensitive lyric search. Completed downloads immediately index embedded lyrics at zero network cost, while an opt-in Settings toggle runs a throttled (~250 ms) Wi-Fi-only background indexer with live `X / Y songs indexed` progress, pause/resume, network-aware auto-resume, and a confirmed **Clear lyrics index** action.
- **Spotify-Style Recent Searches:** Locally persisted search history (up to 10 queries) shown on the empty search screen, with tap-to-rerun, a per-entry remove (`✕`) action, and **Clear all** — stored on-device only and never synced to Jellyfin.

---

## 5. Personal Library, Full Server Catalog, Playlists & Artist Discography
- **Spotify-Style Personal `Library` Tab:**
  - Unified collection list containing **Pinned items** at the top (long-press or `⋮` menu → *Pin to top* / *Unpin*, persisted across restarts; albums, artists, and playlists can also be pinned directly from their detail screens), built-in **Favorite Songs** & **Downloaded Songs** collection rows (sorting naturally into the alphabetical list when unpinned, opening dedicated detail screens with Play, Shuffle, Sort, and pull-down-to-dismiss), your **Playlist Folders & Playlists**, and **curated Albums & Artists** (favorited, downloaded, or pinned).
  - Toggleable filter chips (`Playlists`, `Albums`, `Artists`, `Downloaded` — tap again or `✕` to return to the unified view), inline **Sort picker** (*Alphabetical*, *Recently Added*, *Creator*), and quick Offline Mode toggle in the top bar (which auto-filters to `Downloaded`).
- **Full-Server `Catalog` Tab:**
  - Dedicated 3rd tab browsing everything on your Jellyfin server (`Albums`, `Artists`, `Songs`) with per-tab sorting (*Alphabetical*, *Recently Added* / *Recently Played* / *Most Albums*, *Artist*) and total counts, keeping personal Library uncluttered even on huge servers.
- **Playlist Folders:** Organize playlists into drill-down folders via `<Folder> / <Playlist>` naming and best-effort Jellyfin `folder:<Folder>` tags, with quick-pick existing-folder chips, pre-filled folder when creating from inside a folder, move between folders, rename folders, and ungroup.
- **Playlist Management & Reorder Mode:** Top-bar Download/Remove, toggleable **Reorder Mode** (move up/down arrows and inline delete), overflow actions (*Move to folder*, *Rename playlist*, *Delete playlist*), *Remove from playlist* track action, and an inline **Sync downloads** button inside the Auto-Sync card.
- **Quick Save & Playlist Picker (`+` / `✓`):** Available on the Mini-Player, Full-Screen Player, and every track row (`✓` reflects favorited or in any playlist). Tapping `+` on an unfavorited track immediately saves it to **Favorites** and opens the multi-playlist sheet, which also includes an inline **New Playlist** creator.
- **Enhanced Artist & Album Views:**
  - **Album Detail:** Top-bar Download/Remove, Favorite heart, and Pin to top, track numbers, total duration, and clickable artist headers.
  - **Artwork Lightbox:** Tap cover art in Album, Playlist, Artist, or Now Playing views to open a full-screen artwork viewer with title/artist caption and tap-anywhere or Close dismissal; a subtle zoom badge marks the header cover as enlargeable.
  - **Artist Liked Songs Row:** Compact Spotify-style shortcut right under Play/Shuffle (shown when you have ≥ 1 favorited song by the artist) opening all favorited songs by that artist with Play/Shuffle controls.
  - **Personal Most Played (Top 5 → Top 10):** Ranked list of your most-played tracks by the artist (displaying rank and play count, filling remaining slots with additional artist tracks if fewer have been played) with an inline **Show top 10 / Show less** toggle.
  - **Chronological All Songs & All Albums:** Dedicated **View all songs** (grouped by release year, with Play/Shuffle) and **View all** albums views sorted by `ProductionYear` with `PremiereDate` tie-breaking, defaulting to *Newest first* with a quick toggle to *Oldest first*.
  - **Multi-Artist Navigation:** Stores all track artists with *Go to album* / *Go to artist* pickers across track menus and Now Playing.

---

## 6. Audiophile Lossless Playback & Quality Controls
- **Lossless Direct Play & Hi-Res PCM (Media3 / ExoPlayer):** Gapless native Direct Play (`/Audio/{id}/stream?static=true`) of lossless formats (FLAC, ALAC, WAV, AIFF) plus Opus, AAC, and MP3 directly from Jellyfin on Wi-Fi without transcoding, with float PCM output enabled (preserving full 24-bit Hi-Res precision), CBR seeking, and a 3-second previous-track restart rule.
- **Native Bit-Perfect USB Audio (Android 14+):** Optional **Bit-Perfect USB Audio** toggle in Settings and the Now Playing Audio Output sheet using Android 14+ `AudioManager.setPreferredMixerAttributes` (`MIXER_BEHAVIOR_BIT_PERFECT`) configured synchronously per track before `AudioTrack` creation to bypass Android's resampler/mixer on compatible USB DACs (automatically pauses when ReplayGain is enabled and displays a live `Bit-Perfect` format badge when active).
- **Mobile Data Bitrate Cap & Smart Metered Detection:** Defaults to *Original (Lossless)* on cellular, with an optional Settings cap (`320`, `256`, `192`, `128 kbps` MP3). Detects both metered networks and 5G cellular transports; when both cellular and output-device caps apply, the lower bitrate wins.
- **Live Seamless Quality Switcher & HLS Transcoding:** Tap the audio format/source badge in Now Playing (e.g. `FLAC • 24-bit/96 kHz` or `MP3 • 320 kbps • Local`) to switch seamlessly at the exact millisecond across **Auto**, **Downloaded** (when available), **Original (Lossless)**, and **320 / 256 / 192 / 128 kbps MP3** (powered by Jellyfin HLS VOD transcoding for instant seeking). Stays live-synced whenever quality settings, network type, or audio output devices change without unnecessary reloads.
- **Audio Output Detection & Smart Matching:**
  - Detects **Phone Speaker, Wired, USB DAC, Bluetooth A2DP, Bluetooth LE Audio, and HDMI / Line-Out** (using Android 13+ `getAudioDevicesForAttributes` with Android 12 `MediaRouter2` fallback).
  - Bottom-left output indicator in Now Playing and a dedicated **Audio Output** sheet listing all detected devices with PCM bit-depth/sample-rate capabilities, an Android system output switcher shortcut, and a per-Bluetooth-device **Hi-Res / LDAC** override toggle.
  - Optional Settings toggle **Match quality to output device** (streams lossless on wired/USB/speaker/HDMI/Hi-Res BT; caps standard Bluetooth to `320 kbps MP3`).
- **ReplayGain Loudness Normalization:** Custom Media3 `AudioProcessor` supporting **Off (Bit-exact)**, **Track gain**, and **Album gain** (falls back to track gain when album gain metadata is absent), configurable preamp (`-6.0 dB` to `+6.0 dB` in `0.5 dB` steps), smooth gain ramping, `tanh` soft-knee peak limiting, and protection so untagged tracks are never boosted above `0 dB`.
- **Background & Hardware Controls:** Media3 `MediaLibraryService` + `MediaSession` providing foreground media notifications, lock-screen controls with a live **`+` / `✓` Quick Favorite** button (synced optimistically to Room, Jellyfin, and offline queue), Bluetooth transport buttons, automatic audio focus/ducking, and auto-pause when headphones disconnect.

---

## 7. Queue Management, True Shuffle & Synced Lyrics
- **True Physical Shuffle, Instant Large-Library Shuffle & Re-Shuffle:**
  - Shuffling any album, playlist, artist, daylist, or library genuinely randomizes the queue order so playback never starts stuck on track #1 and the Queue view always shows the real upcoming tracks.
  - **Library Shuffle** starts instantly even on massive libraries via direct SQLite random sampling (300-track rolling shuffle window with single-pass batch URL resolution, progressive chunked Media3 hydration, and automatic background refill of fresh unplayed tracks as you approach the end of the queue).
  - Tapping Shuffle again immediately starts a different random track with a freshly shuffled queue; turning Shuffle off in the player restores the original context order without interrupting the playing song.
- **Spotify-Style Queue & Last Played Sheet:**
  - Swipeable 2-tab sheet (**Queue** | **Last Played** — up to 50 recent tracks with tap-to-play, Save `+`/`✓`, and overflow menu) with automatic scroll-to-top reset when switching tabs.
  - Pinned Now Playing row, priority **Next in Queue** section for manually queued tracks above **Next from \<context\>**, tap-to-jump, drag-handle reordering with haptic/elevation feedback, swipe/tap removal, `Clear` / `Clear all`, and **Reshuffle Queue** (when Shuffle is active with ≥ 2 upcoming tracks).
  - Every playable track row's overflow menu includes **Play Next**, **Add to Queue**, and **Start Instant Mix** alongside saving, downloading, and album/artist navigation.
  - Playback queue persisted in Room and current index/position persisted in DataStore across app and service restarts (including queue context metadata and the autoplay tail boundary).
- **Autoplay Continuation (Settings → Autoplay, on by default):**
  - When an album, playlist, artist, mix, library queue, or manual queue finishes with repeat off, Overtone keeps playing similar tracks (Jellyfin Instant Mix seeded by the queue context or last track, local artist/genre mix fallback, then random library tracks), shuffled and deduplicated against the current queue and the last 50 played tracks.
  - Tracks are prefetched in the background before the queue ends (batches of up to 18, refilled near the tail) and appended via `addMediaItems`, so playback continues gaplessly with a separate **Autoplay** section in the Queue sheet with per-track removal and **Stop Autoplay**.
  - Repeat All and Repeat One never loop autoplay tracks (the autoplay tail is removed when entering a repeat mode); single-track queues and offline mode (downloaded/local tracks only) are respected; Clear Up Next clears manual, context, and autoplay sections.
- **Now Playing Quick Actions:** Tap `"Playing from <Album>"` in the top bar to jump straight to the album, tap the track title/artist for quick album/artist navigation, and manage per-track downloads directly via the 4-state download button (Download / Cancel / Remove / Retry) beside `+`/`✓`.
- **Synced & Plain Lyrics:**
  - Loads synced and plain lyrics from Jellyfin's Lyrics API (with a 32-entry in-memory LRU cache and multi-timestamp LRC support) with automatic offline fallback to embedded ID3v2 (`USLT`) and FLAC Vorbis (`LYRICS`) tags.
  - **Live Player Preview:** Compact tappable synced lyric banner above the quality chip in Now Playing using frame-accurate lead-time timing so the slide/fade transition finishes precisely on each LRC timestamp.
  - **Full-Screen Lyrics Viewer:** Source/sync status chip (`Synced • Jellyfin`, `Synced • Local`, `Plain`), auto-scrolling highlighted lines, tap-to-seek with haptic feedback, and an embedded progress bar + Play/Pause button.

---

## 8. Offline Downloads, Hybrid MP3 Transcoding & File Verification
- **Flexible Download Scopes & Quality:** Download single tracks, full albums, or full playlists in **Original (Lossless)** or **MP3 (`320 / 256 / 192 / 128 kbps`)** with global default quality, Wi-Fi-only toggle, optional *Ask quality every time* picker sheet, foreground download/transcoding notifications, and up to 3 automatic retries with exponential backoff.
- **Hybrid MP3 Compression Pipeline:**
  1. Requests server-side MP3 transcoding from Jellyfin first and sniffs the audio header to verify real MP3 frames (rejecting error pages or non-MP3 payloads).
  2. Automatically falls back to downloading the original lossless file and transcoding **on-device** (`MediaCodec` PCM decode + `jump3r` CBR LAME MP3 encoder) if server transcoding fails or is unavailable.
- **Shared Jellyfin-Compatible `Music/` Storage (`MediaStore`) & Tagging:**
  - Writes files atomically (`IS_PENDING`) directly to `Music/<Artist>/<Album>/<TrackNo> - <Title>.<ext>` (using `<DiscNo>-<TrackNo>` for multi-disc albums, with sanitized filenames), so other players and Jellyfin-style scanners can use the same library.
  - Never overwrites an untagged user file with the same name: identical audio is reused, otherwise the app writes a non-destructive ` (Overtone)` copy.
  - Embeds ID3v2.4 (MP3) / Vorbis Comment (FLAC) metadata, album artwork, Track ReplayGain, Jellyfin synced/plain lyrics (for full offline lyrics support), and verification tags (`OVERTONE_TRACK_ID`, `OVERTONE_QUALITY`, `OVERTONE_AUDIO_SHA256`), while preserving existing FLAC Vorbis Comments (such as genre, album ReplayGain, precise release dates, and MusicBrainz IDs).
- **Local Library Import, Folder Recognition & Deduplication:**
  - Uses `READ_MEDIA_AUDIO` (Android 13+) / `READ_EXTERNAL_STORAGE` (Android 12) to scan `Music/` (including legacy `Music/Overtone/`) on sign-in, Home refresh, or manual verification.
  - Songs that exist locally but not on Jellyfin are imported into the library as **local-only tracks** with synthetic IDs, grouped into local albums/artists, playable over `content://`, and searchable.
  - Local-only tracks stay out of Jellyfin-synced **Favorites** and **Playlists** (their save/add actions are hidden); they remain available in Catalog, Search, local mixes, and offline playback.
  - Files matching a Jellyfin track are adopted as local copies (strict path, `±3 s` duration, metadata, or embedded Track-ID checks) instead of creating duplicates.
  - Reconcile only removes app-managed files from disk (verified by room ownership/embedded Overtone tags); adopted user files are detached from the app but never deleted.
- **Reference-Counted Deletion & Storage Manager:** Tracks ownership across tracks, albums, and playlists so removing one playlist never deletes songs still downloaded via another album or playlist. **Settings → Downloads & Storage** displays total space used, lossless vs. MP3 breakdown, a full per-track download queue & file list (live status, errors, codec/bitrate, `Original` / `Server` / `On-device` badge, and per-track Cancel / Retry / Delete), **Verify files**, and **Clear all**.
- **Downloaded Playlist Auto-Sync:** Per-playlist **Auto-Sync Downloads** toggle backed by a 6-hour periodic (plus reconnect and manual) WorkManager sync that downloads newly added tracks and reference-count prunes removed tracks automatically.
- **Local-First Playback & Offline Mode:** Automatically plays verified local files whenever downloaded (even when online); manual **Offline Mode** toggle in Settings and Library top bar with offline banners and dimmed unavailable tracks.
