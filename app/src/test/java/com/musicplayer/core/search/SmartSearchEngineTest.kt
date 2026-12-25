package com.musicplayer.core.search

import com.musicplayer.core.model.Album
import com.musicplayer.core.model.Artist
import com.musicplayer.core.model.Playlist
import com.musicplayer.core.model.SearchMatchField
import com.musicplayer.core.model.SearchTopResult
import com.musicplayer.core.model.Track
import com.musicplayer.core.model.TrackArtist
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SmartSearchEngineTest {

    // region Normalization & FTS sanitization

    @Test
    fun `normalizes diacritics apostrophes and punctuation`() {
        assertEquals("beyonce", SearchTextNormalizer.normalize("Beyoncé"))
        assertEquals("bjork", SearchTextNormalizer.normalize("Björk"))
        assertEquals("motorhead", SearchTextNormalizer.normalize("Motörhead"))
        assertEquals("strasse", SearchTextNormalizer.normalize("Straße"))
        assertEquals("dont", SearchTextNormalizer.normalize("Don't"))
        assertEquals("rocknroll", SearchTextNormalizer.normalize("Rock'n'Roll"))
        assertEquals("ac dc", SearchTextNormalizer.normalize("AC/DC"))
        assertEquals("rock and roll", SearchTextNormalizer.normalize("Rock & Roll"))
        assertEquals("rock and roll", SearchTextNormalizer.normalize("Rock + Roll"))
        assertEquals("hello world", SearchTextNormalizer.normalize("  (Hello)   world!  "))

        assertEquals("acdc", SearchTextNormalizer.collapsed("AC/DC"))
        assertEquals("acdc", SearchTextNormalizer.collapsed("ACDC"))
        assertEquals("acdc", SearchTextNormalizer.collapsed("ac dc"))
        assertEquals("acdc", SearchTextNormalizer.collapsedAlphanumeric("A/C D.C."))
    }

    @Test
    fun `splits query into distinct normalized tokens`() {
        assertEquals(listOf("queen", "bohem"), SearchTextNormalizer.queryTokens("Queen  BOHEM queen"))
        assertEquals(emptyList<String>(), SearchTextNormalizer.queryTokens("   "))
    }

    @Test
    fun `sanitizes FTS4 queries and strips operators and injection characters`() {
        assertEquals("ac* dc*", SearchTextNormalizer.buildFtsQuery("AC/DC"))
        assertEquals("rock* roll*", SearchTextNormalizer.buildFtsQuery("rock\" roll"))
        assertEquals("rock*", SearchTextNormalizer.buildFtsQuery("rock OR (*)"))
        assertEquals("rock* roll*", SearchTextNormalizer.buildFtsQuery("rock AND roll"))
        assertEquals("rocknroll*", SearchTextNormalizer.buildFtsQuery("Rock'n'Roll"))
        assertEquals("dont*", SearchTextNormalizer.buildFtsQuery("Don't"))
        assertEquals(
            listOf("(dont* OR (don* t*))", "stop*"),
            SearchTextNormalizer.buildFtsTokenQueries("Don't Stop"),
        )
        assertNull(SearchTextNormalizer.buildFtsQuery("\"*:-() OR AND NEAR NOT"))
        assertNull(SearchTextNormalizer.buildFtsQuery("ab"))
        assertNull(SearchTextNormalizer.buildFtsQuery(""))
        assertEquals("abc*", SearchTextNormalizer.buildFtsQuery("abc"))

        val safe = SearchTextNormalizer.buildFtsQuery("\"; DROP TABLE lyrics_fts; --")
        assertEquals("drop* table* lyrics* fts*", safe)
    }

    // endregion

    // region Multi-token cross-field matching

    @Test
    fun `matches every query token across multiple fields`() {
        val bohemian = testTrack(
            id = "t-bohemian",
            title = "Bohemian Rhapsody",
            artist = "Queen",
            album = "A Night at the Opera",
            year = 1975,
            genres = listOf("Rock"),
        )
        val other = testTrack(
            id = "t-other",
            title = "Another One Bites the Dust",
            artist = "Queen",
            album = "The Game",
            year = 1980,
            genres = listOf("Rock"),
        )

        val result = SmartSearchEngine.search(
            query = "queen bohem",
            tracks = listOf(bohemian, other),
            albums = emptyList(),
            artists = emptyList(),
            playlists = emptyList(),
        )

        assertEquals(listOf("t-bohemian"), result.tracks.map { it.id })
        assertEquals(setOf(SearchMatchField.TITLE, SearchMatchField.ARTIST), result.trackMatchReasons["t-bohemian"]?.matchedFields)
    }

    @Test
    fun `matches rock 1991 via genre and year`() {
        val rock1991 = testTrack(
            id = "t-rock-91",
            title = "Losing My Religion",
            artist = "R.E.M.",
            album = "Out of Time",
            year = 1991,
            genres = listOf("Alternative Rock"),
        )
        val rock1994 = testTrack(
            id = "t-rock-94",
            title = "Zombie",
            artist = "The Cranberries",
            album = "No Need to Argue",
            year = 1994,
            genres = listOf("Rock"),
        )
        val album1991 = Album(
            id = "a-91",
            title = "Out of Time",
            artistId = null,
            artistName = "R.E.M.",
            year = 1991,
            trackCount = 10,
            isFavorite = false,
            dateAdded = 0L,
            artworkUrl = null,
            genres = listOf("Rock"),
        )

        val result = SmartSearchEngine.search(
            query = "rock 1991",
            tracks = listOf(rock1991, rock1994),
            albums = listOf(album1991),
            artists = emptyList(),
            playlists = emptyList(),
        )

        assertEquals("t-rock-91", result.tracks.first().id)
        assertEquals(listOf("a-91"), result.albums.map { it.id })
        assertEquals(setOf(SearchMatchField.GENRE, SearchMatchField.YEAR), result.trackMatchReasons["t-rock-91"]?.matchedFields)
    }

    @Test
    fun `matches featured artists from artists list`() {
        val featured = testTrack(
            id = "t-featured",
            title = "Under Pressure",
            artist = "Queen",
            artists = listOf(
                TrackArtist(id = "a1", name = "Queen"),
                TrackArtist(id = "a2", name = "David Bowie"),
            ),
        )

        val result = SmartSearchEngine.search(
            query = "bowie",
            tracks = listOf(featured),
            albums = emptyList(),
            artists = emptyList(),
            playlists = emptyList(),
        )

        assertEquals(listOf("t-featured"), result.tracks.map { it.id })
        assertTrue(SearchMatchField.ARTIST in result.trackMatchReasons.getValue("t-featured").matchedFields)
    }

    @Test
    fun `matches playlist folder and name across fields`() {
        val cardio = Playlist(
            id = "p-cardio",
            name = "Cardio",
            trackCount = 12,
            isAutoSyncDownloaded = false,
            artworkUrl = null,
            folderName = "Workout",
        )
        val other = Playlist(
            id = "p-other",
            name = "Cardio",
            trackCount = 5,
            isAutoSyncDownloaded = false,
            artworkUrl = null,
            folderName = "Chill",
        )

        val result = SmartSearchEngine.search(
            query = "workout cardio",
            tracks = emptyList(),
            albums = emptyList(),
            artists = emptyList(),
            playlists = listOf(cardio, other),
        )

        assertEquals(listOf("p-cardio"), result.playlists.map { it.id })
    }

    @Test
    fun `matches collapsed punctuation forms`() {
        val acdc = testTrack(id = "t-acdc", title = "AC/DC", artist = "AC/DC")
        val plain = testTrack(id = "t-plain", title = "ACDC", artist = "ACDC")

        assertTrue(
            SmartSearchEngine.search(
                query = "ACDC",
                tracks = listOf(acdc),
                albums = emptyList(),
                artists = emptyList(),
                playlists = emptyList(),
            ).tracks.any { it.id == "t-acdc" },
        )
        assertTrue(
            SmartSearchEngine.search(
                query = "AC/DC",
                tracks = listOf(plain),
                albums = emptyList(),
                artists = emptyList(),
                playlists = emptyList(),
            ).tracks.any { it.id == "t-plain" },
        )
    }

    // endregion

    // region Fuzzy matching

    @Test
    fun `damerau levenshtein handles transpositions`() {
        assertEquals(1, FuzzySearchScorer.damerauLevenshteinDistance("bohemain", "bohemian"))
        assertEquals(1, FuzzySearchScorer.damerauLevenshteinDistance("rammstien", "rammstein"))
        assertEquals(1, FuzzySearchScorer.damerauLevenshteinDistance("coldpaly", "coldplay"))
        assertEquals(0, FuzzySearchScorer.damerauLevenshteinDistance("queen", "queen"))
    }

    @Test
    fun `fuzzy matches transposed and prefix-truncated tokens`() {
        val bohemian = testTrack(id = "t-bohemian", title = "Bohemian Rhapsody", artist = "Queen")
        val coldplay = testTrack(id = "t-coldplay", title = "Yellow", artist = "Coldplay")
        val rammstein = testTrack(id = "t-rammstein", title = "Du Hast", artist = "Rammstein")

        assertTrue(
            SmartSearchEngine.search(
                query = "bohemain",
                tracks = listOf(bohemian),
                albums = emptyList(),
                artists = emptyList(),
                playlists = emptyList(),
            ).tracks.any { it.id == "t-bohemian" },
        )
        assertTrue(
            SmartSearchEngine.search(
                query = "bohemai",
                tracks = listOf(bohemian),
                albums = emptyList(),
                artists = emptyList(),
                playlists = emptyList(),
            ).tracks.any { it.id == "t-bohemian" },
        )
        assertTrue(
            SmartSearchEngine.search(
                query = "coldpaly",
                tracks = listOf(coldplay),
                albums = emptyList(),
                artists = emptyList(),
                playlists = emptyList(),
            ).tracks.any { it.id == "t-coldplay" },
        )
        assertTrue(
            SmartSearchEngine.search(
                query = "rammstien",
                tracks = listOf(rammstein),
                albums = emptyList(),
                artists = emptyList(),
                playlists = emptyList(),
            ).tracks.any { it.id == "t-rammstein" },
        )
        assertEquals(1, FuzzySearchScorer.fuzzyMatchDistance("bohemai", "bohemian"))
        // True Damerau-Levenshtein (not restricted OSA): "ca" -> "abc" costs 2.
        assertEquals(2, FuzzySearchScorer.damerauLevenshteinDistance("ca", "abc"))
        assertEquals(2, FuzzySearchScorer.damerauLevenshteinDistance("abc", "ca"))
    }

    @Test
    fun `short tokens never fuzzy match non-prefix typos`() {
        val bohemian = testTrack(id = "t-bohemian", title = "Bohemian Rhapsody", artist = "Queen")

        assertEquals(0, FuzzySearchScorer.maxEdits(3))
        assertNull(FuzzySearchScorer.matchScore("bhm", "Bohemian"))
        assertTrue(
            SmartSearchEngine.search(
                query = "bhm",
                tracks = listOf(bohemian),
                albums = emptyList(),
                artists = emptyList(),
                playlists = emptyList(),
            ).tracks.isEmpty(),
        )
        // Prefix matching is still allowed for short tokens.
        assertTrue(
            SmartSearchEngine.search(
                query = "boh",
                tracks = listOf(bohemian),
                albums = emptyList(),
                artists = emptyList(),
                playlists = emptyList(),
            ).tracks.any { it.id == "t-bohemian" },
        )
    }

    // endregion

    // region Ranking, personalization & top result

    @Test
    fun `ranks exact above prefix above fuzzy even with maximum personalization`() {
        val now = 1_700_000_000_000L
        val exact = testTrack(id = "t-exact", title = "Queen")
        val prefix = testTrack(
            id = "t-prefix",
            title = "Queen of Hearts",
            isFavorite = true,
            playCount = 1_000_000,
            lastPlayedAt = now - 24L * 60L * 60L * 1000L,
            isDownloaded = true,
        )
        val fuzzy = testTrack(
            id = "t-fuzzy",
            title = "Quean",
            isFavorite = true,
            playCount = 1_000_000,
            lastPlayedAt = now - 24L * 60L * 60L * 1000L,
            isDownloaded = true,
        )

        val result = SmartSearchEngine.search(
            query = "queen",
            tracks = listOf(fuzzy, prefix, exact),
            albums = emptyList(),
            artists = emptyList(),
            playlists = emptyList(),
            isOfflineFallback = true,
            nowMs = now,
        )

        assertEquals(listOf("t-exact", "t-prefix", "t-fuzzy"), result.tracks.map { it.id })
    }

    @Test
    fun `ranks lyrics fts match above fuzzy two-edit title match`() {
        val fuzzyTwo = testTrack(id = "t-fuzzy2", title = "Starxxght")
        val lyricOnly = testTrack(id = "t-lyric", title = "Night Song")

        val result = SmartSearchEngine.search(
            query = "starlight",
            tracks = listOf(fuzzyTwo, lyricOnly),
            albums = emptyList(),
            artists = emptyList(),
            playlists = emptyList(),
            lyricHits = listOf(
                LyricsFtsHit(
                    trackId = "t-lyric",
                    plainText = "Dancing under starlight tonight",
                ),
            ),
        )

        assertEquals(listOf("t-lyric", "t-fuzzy2"), result.tracks.map { it.id })
        assertTrue(result.trackMatchReasons.getValue("t-lyric").score > result.trackMatchReasons.getValue("t-fuzzy2").score)
    }

    @Test
    fun `personalization tie breakers and offline downloaded boost apply`() {
        val now = 1_700_000_000_000L
        val plain = testTrack(id = "t-plain", title = "Alpha")
        val favorite = testTrack(id = "t-fav", title = "Alpha", isFavorite = true)
        val downloaded = testTrack(id = "t-dl", title = "Alpha", isDownloaded = true)

        val result = SmartSearchEngine.search(
            query = "alpha",
            tracks = listOf(plain, favorite, downloaded),
            albums = emptyList(),
            artists = emptyList(),
            playlists = emptyList(),
            isOfflineFallback = false,
            nowMs = now,
        )
        // favorite +6 outranks plain; downloaded has no boost while online.
        assertEquals("t-fav", result.tracks.first().id)
        val favoriteScore = result.trackMatchReasons.getValue("t-fav").score
        val plainScore = result.trackMatchReasons.getValue("t-plain").score
        val downloadedScore = result.trackMatchReasons.getValue("t-dl").score
        assertTrue(favoriteScore > plainScore)
        assertEquals(plainScore, downloadedScore, 0.0001)

        val offline = SmartSearchEngine.search(
            query = "alpha",
            tracks = listOf(plain, downloaded),
            albums = emptyList(),
            artists = emptyList(),
            playlists = emptyList(),
            isOfflineFallback = true,
            nowMs = now,
        )
        assertEquals("t-dl", offline.tracks.first().id)
        assertEquals(
            downloadedScore + 20.0,
            offline.trackMatchReasons.getValue("t-dl").score,
            0.0001,
        )
    }


    @Test
    fun `play count and recent play boosts are bounded`() {
        val now = 1_700_000_000_000L
        val huge = FuzzySearchScorer.personalizationBoost(
            isFavorite = true,
            playCount = 1_000_000_000,
            lastPlayedAt = now,
            isOfflineFallback = true,
            isDownloaded = true,
            nowMs = now,
        )
        assertEquals(6.0 + 8.0 + 3.0 + 20.0, huge, 0.0001)
        val old = FuzzySearchScorer.personalizationBoost(
            isFavorite = false,
            playCount = 0,
            lastPlayedAt = now - 31L * 24L * 60L * 60L * 1000L,
            isOfflineFallback = false,
            isDownloaded = false,
            nowMs = now,
        )
        assertEquals(0.0, old, 0.0001)
    }

    @Test
    fun `top result selects highest scoring entity across types`() {
        val album = Album(
            id = "a-jazz",
            title = "Jazz",
            artistId = null,
            artistName = "Some Artist",
            year = 1978,
            trackCount = 10,
            isFavorite = false,
            dateAdded = 0L,
            artworkUrl = null,
        )
        val playlist = Playlist(
            id = "p-jazz",
            name = "Jazz",
            trackCount = 10,
            isAutoSyncDownloaded = false,
            artworkUrl = null,
        )
        assertEquals(
            SearchTopResult.AlbumResult(album),
            SmartSearchEngine.search(
                query = "jazz",
                tracks = emptyList(),
                albums = listOf(album),
                artists = emptyList(),
                playlists = listOf(playlist),
            ).topResult,
        )

        val track = testTrack(id = "t-radio", title = "Radio")
        val artist = Artist(id = "ar-radio", name = "Radio", albumCount = 2, isFavorite = false, artworkUrl = null)
        assertEquals(
            SearchTopResult.TrackResult(track),
            SmartSearchEngine.search(
                query = "radio",
                tracks = listOf(track),
                albums = emptyList(),
                artists = listOf(artist),
                playlists = emptyList(),
            ).topResult,
        )

        assertEquals(
            SearchTopResult.PlaylistResult(playlist),
            SmartSearchEngine.search(
                query = "jazz",
                tracks = emptyList(),
                albums = emptyList(),
                artists = emptyList(),
                playlists = listOf(playlist),
            ).topResult,
        )
    }

    // endregion

    // region Lyrics FTS, snippet extraction

    @Test
    fun `extracts best matching lyric line and phrase bonus`() {
        val track = testTrack(id = "t-yellow", title = "Yellow", artist = "Coldplay")
        val lyrics = """
            Look at the stars
            Look how they shine for you
            And everything you do
        """.trimIndent()

        val result = SmartSearchEngine.search(
            query = "shine for you",
            tracks = listOf(track),
            albums = emptyList(),
            artists = emptyList(),
            playlists = emptyList(),
            lyricHits = listOf(LyricsFtsHit(track.id, lyrics)),
        )

        assertEquals(1, result.lyricMatches.size)
        val match = result.lyricMatches.first()
        assertEquals("t-yellow", match.track.id)
        assertEquals("Look how they shine for you", match.snippet)
        assertEquals(35.0 + 12.0, match.score, 0.0001)
        assertTrue(result.tracks.any { it.id == "t-yellow" })
        assertTrue(SearchMatchField.LYRICS in result.trackMatchReasons.getValue("t-yellow").matchedFields)
        assertNotNull(result.trackMatchReasons.getValue("t-yellow").lyricSnippet)
    }

    @Test
    fun `lyric matches require full query token coverage`() {
        val track = testTrack(id = "t-shine", title = "Song", artist = "Artist")
        val result = SmartSearchEngine.search(
            query = "shine for you",
            tracks = listOf(track),
            albums = emptyList(),
            artists = emptyList(),
            playlists = emptyList(),
            lyricHits = listOf(LyricsFtsHit(track.id, "shine")),
        )

        assertTrue(result.tracks.isEmpty())
        assertTrue(result.lyricMatches.isEmpty())
    }

    @Test
    fun `lyric token can match together with metadata fields`() {
        val track = testTrack(id = "t-yellow", title = "Song", artist = "Coldplay")
        val ftsQueries = SearchTextNormalizer.buildFtsQueries("yellow coldplay")
        assertEquals(listOf("yellow* coldplay*", "yellow*", "coldplay*"), ftsQueries)

        val indexedTokens = SearchTextNormalizer.buildFtsIndexText("yellow").split(' ').toSet()
        val matchedByFts = ftsQueries.any { query ->
            val requiredPrefixes = query.split(' ').map { it.removeSuffix("*") }
            requiredPrefixes.all { prefix -> indexedTokens.any { token -> token.startsWith(prefix) } }
        }
        assertTrue(matchedByFts)

        val hits = if (matchedByFts) listOf(LyricsFtsHit(track.id, "yellow")) else emptyList()
        val result = SmartSearchEngine.search(
            query = "yellow coldplay",
            tracks = listOf(track),
            albums = emptyList(),
            artists = emptyList(),
            playlists = emptyList(),
            lyricHits = hits,
        )

        assertEquals(listOf("t-yellow"), result.tracks.map { it.id })
        assertEquals(1, result.lyricMatches.size)
        assertEquals("yellow", result.lyricMatches.single().snippet)
    }

    @Test
    fun `caps lyric matches at 25 and sorts by score`() {
        val now = 1_700_000_000_000L
        val tracks = (0 until 30).map { index ->
            testTrack(
                id = "t-$index",
                title = "Song $index",
                isFavorite = index == 29,
            )
        }
        val hits = tracks.map { track ->
            LyricsFtsHit(track.id, "this is a shared lyric line for ${track.title}")
        }

        val result = SmartSearchEngine.search(
            query = "shared lyric",
            tracks = tracks,
            albums = emptyList(),
            artists = emptyList(),
            playlists = emptyList(),
            lyricHits = hits,
            nowMs = now,
        )

        assertEquals(25, result.lyricMatches.size)
        // Favorite track should be first after personalization boost.
        assertEquals("t-29", result.lyricMatches.first().track.id)
        for (i in 0 until result.lyricMatches.size - 1) {
            assertTrue(result.lyricMatches[i].score >= result.lyricMatches[i + 1].score)
        }
    }

    @Test
    fun `truncates long lyric line around match with ellipsis`() {
        val track = testTrack(id = "t-long", title = "Long Song")
        val prefix = "la ".repeat(80)
        val suffix = "hey ".repeat(80)
        val lyrics = "${prefix}shining through the night ${suffix}".trim()
        val result = SmartSearchEngine.search(
            query = "shining",
            tracks = listOf(track),
            albums = emptyList(),
            artists = emptyList(),
            playlists = emptyList(),
            lyricHits = listOf(LyricsFtsHit(track.id, lyrics)),
        )

        val snippet = result.lyricMatches.single().snippet
        assertTrue(snippet.contains("shining"))
        assertTrue(snippet.length <= 122)
        assertTrue(snippet.startsWith("…") || snippet.endsWith("…"))
    }

    @Test
    fun `fts index text and query support bidirectional apostrophe punctuation and diacritic folding`() {
        val indexed = SearchTextNormalizer.buildFtsIndexText("Don't stop AC/DC on Straße Beyoncé")
        val indexedTokens = indexed.split(' ').toSet()
        assertTrue("dont" in indexedTokens)
        assertTrue("ac" in indexedTokens)
        assertTrue("dc" in indexedTokens)
        assertTrue("acdc" in indexedTokens)
        assertTrue("strasse" in indexedTokens)
        assertTrue("beyonce" in indexedTokens)

        val spacedIndexed = SearchTextNormalizer.buildFtsIndexText("play AC / DC tonight")
        assertTrue("acdc" in spacedIndexed.split(' ').toSet())

        assertEquals("dont*", SearchTextNormalizer.buildFtsQuery("dont"))
        assertEquals("dont*", SearchTextNormalizer.buildFtsQuery("Don't"))
        assertEquals("acdc*", SearchTextNormalizer.buildFtsQuery("ACDC"))
        assertEquals("ac* dc*", SearchTextNormalizer.buildFtsQuery("AC/DC"))
        assertTrue("acdc*" in SearchTextNormalizer.buildFtsQueries("AC/DC"))
        assertTrue("acdc*" in SearchTextNormalizer.buildFtsQueries("AC / DC"))
        assertTrue("rem*" in SearchTextNormalizer.buildFtsQueries("R.E.M."))
        assertEquals("strasse*", SearchTextNormalizer.buildFtsQuery("strasse"))
        assertEquals("strasse*", SearchTextNormalizer.buildFtsQuery("Straße"))
        assertEquals("beyonce*", SearchTextNormalizer.buildFtsQuery("Beyonce"))
    }

    @Test
    fun `snippet truncation preserves accented collapsed fuzzy and boundary matches`() {
        val padding = "la ".repeat(55)
        val accented = "${padding}dancing with Beyoncé tonight ${padding}".trim()
        val accentedSnippet = FuzzySearchScorer.extractLyricSnippet(
            plainText = accented,
            normalizedQuery = "beyonce",
            queryTokens = listOf("beyonce"),
            maxLength = 120,
        )
        assertTrue(accentedSnippet != null && accentedSnippet.contains("Beyoncé"))

        val collapsed = "${padding}rocking with AC/DC forever ${padding}".trim()
        val collapsedSnippet = FuzzySearchScorer.extractLyricSnippet(
            plainText = collapsed,
            normalizedQuery = "acdc",
            queryTokens = listOf("acdc"),
            maxLength = 120,
        )
        assertTrue(collapsedSnippet != null && collapsedSnippet.contains("AC/DC"))

        val fuzzy = "${padding}singing Bohemian rhapsody loud ${padding}".trim()
        val fuzzySnippet = FuzzySearchScorer.extractLyricSnippet(
            plainText = fuzzy,
            normalizedQuery = "bohemain",
            queryTokens = listOf("bohemain"),
            maxLength = 120,
        )
        assertTrue(fuzzySnippet != null && fuzzySnippet.contains("Bohemian"))

        // Boundary case: match ends exactly at maxLength (index 120) — must not clip final char.
        val boundaryPrefix = "x".repeat(113) + " "
        val boundaryLine = "${boundaryPrefix}shiner" + " y".repeat(20)
        // boundaryPrefix.length == 114, "shiner".length == 6 -> matchEnd == 120 == maxLength
        val boundarySnippet = FuzzySearchScorer.extractLyricSnippet(
            plainText = boundaryLine,
            normalizedQuery = "shiner",
            queryTokens = listOf("shiner"),
            maxLength = 120,
        )
        assertTrue(boundarySnippet != null && boundarySnippet.contains("shiner"))
    }

    @Test
    fun `empty query returns empty results`() {
        val result = SmartSearchEngine.search(
            query = "   ",
            tracks = listOf(testTrack(id = "t1", title = "Anything")),
            albums = emptyList(),
            artists = emptyList(),
            playlists = emptyList(),
        )
        assertTrue(result.tracks.isEmpty())
        assertNull(result.topResult)
        assertTrue(result.isEmpty)
        assertFalse(result.isOfflineFallback)
    }

    // endregion

    private fun testTrack(
        id: String,
        title: String,
        artist: String = "Artist",
        album: String = "Album",
        artists: List<TrackArtist> = emptyList(),
        genres: List<String> = emptyList(),
        year: Int? = null,
        isFavorite: Boolean = false,
        playCount: Int = 0,
        lastPlayedAt: Long? = null,
        isDownloaded: Boolean = false,
    ): Track = Track(
        id = id,
        title = title,
        artistId = null,
        artistName = artist,
        artists = artists,
        albumId = null,
        albumName = album,
        trackNumber = null,
        discNumber = null,
        durationMs = 180_000L,
        container = "flac",
        codec = "flac",
        bitrate = null,
        sampleRate = null,
        bitDepth = null,
        isFavorite = isFavorite,
        playCount = playCount,
        lastPlayedAt = lastPlayedAt,
        hasLyrics = false,
        artworkUrl = null,
        isDownloaded = isDownloaded,
        year = year,
        genres = genres,
    )
}
