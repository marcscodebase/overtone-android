package com.musicplayer.core.search

import com.musicplayer.core.model.Album
import com.musicplayer.core.model.Artist
import com.musicplayer.core.model.LyricLine
import com.musicplayer.core.model.LyricSearchMatch
import com.musicplayer.core.model.Playlist
import com.musicplayer.core.model.SearchMatchField
import com.musicplayer.core.model.SearchMatchInfo
import com.musicplayer.core.model.SearchResults
import com.musicplayer.core.model.SearchTopResult
import com.musicplayer.core.model.Track
import java.util.Locale
import kotlin.math.abs
import kotlin.math.log2
import kotlin.math.max
import kotlin.math.min

data class LyricsFtsHit(
    val trackId: String,
    val plainText: String,
)

object FuzzySearchScorer {
    const val exactFieldScore: Double = 100.0
    const val fullPrefixScore: Double = 85.0
    const val wordBoundaryPrefixScore: Double = 72.0
    const val substringScore: Double = 60.0
    const val fuzzyOneEditScore: Double = 45.0
    const val lyricsFtsScore: Double = 35.0
    const val lyricsPhraseBonus: Double = 12.0
    const val fuzzyTwoEditScore: Double = 30.0

    const val favoriteBoost: Double = 6.0
    const val maxPlayCountBoost: Double = 8.0
    const val recentlyPlayedBoost: Double = 3.0
    const val offlineDownloadedBoost: Double = 20.0
    const val lastPlayedWindowMs: Long = 30L * 24L * 60L * 60L * 1000L

    fun maxEdits(forTokenLength: Int): Int = when {
        forTokenLength <= 3 -> 0
        forTokenLength <= 7 -> 1
        else -> 2
    }

    /** True Lowrance-Wagner Damerau-Levenshtein distance (supports non-adjacent/overlapping transpositions). */
    fun damerauLevenshteinDistance(a: String, b: String): Int {
        if (a == b) return 0
        val aLen = a.length
        val bLen = b.length
        if (aLen == 0) return bLen
        if (bLen == 0) return aLen

        val maxDist = aLen + bLen
        val matrix = Array(aLen + 2) { IntArray(bLen + 2) }
        matrix[0][0] = maxDist
        for (i in 0..aLen) {
            matrix[i + 1][0] = maxDist
            matrix[i + 1][1] = i
        }
        for (j in 0..bLen) {
            matrix[0][j + 1] = maxDist
            matrix[1][j + 1] = j
        }

        val lastRowByChar = HashMap<Char, Int>(aLen)
        for (i in 1..aLen) {
            var lastMatchCol = 0
            val charA = a[i - 1]
            for (j in 1..bLen) {
                val charB = b[j - 1]
                val prevMatchRow = lastRowByChar[charB] ?: 0
                val prevMatchCol = lastMatchCol
                val cost = if (charA == charB) {
                    lastMatchCol = j
                    0
                } else {
                    1
                }
                val substitution = matrix[i][j] + cost
                val insertion = matrix[i + 1][j] + 1
                val deletion = matrix[i][j + 1] + 1
                val transposition = matrix[prevMatchRow][prevMatchCol] +
                    (i - prevMatchRow - 1) + 1 + (j - prevMatchCol - 1)
                matrix[i + 1][j + 1] = min(
                    min(substitution, insertion),
                    min(deletion, transposition),
                )
            }
            lastRowByChar[charA] = i
        }
        return matrix[aLen + 1][bLen + 1]
    }

    fun distance(a: String, b: String): Int = damerauLevenshteinDistance(a, b)

    /**
     * Returns the best edit distance between a query token and a candidate word,
     * including prefix-fuzzy comparison for incomplete typo'd tokens (length >= 4).
     */
    fun fuzzyMatchDistance(token: String, candidateWord: String): Int? {
        val maxEdits = maxEdits(token.length)
        if (maxEdits <= 0 || token.isEmpty() || candidateWord.isEmpty()) return null

        var best: Int? = null
        val tokenLength = token.length
        val wordLength = candidateWord.length

        if (abs(tokenLength - wordLength) <= maxEdits) {
            val exactDistance = damerauLevenshteinDistance(token, candidateWord)
            if (exactDistance <= maxEdits) {
                best = exactDistance
            }
        }

        if (tokenLength >= 4) {
            val clampedLengths = setOf(
                max(1, min(wordLength, tokenLength - 1)),
                max(1, min(wordLength, tokenLength)),
                max(1, min(wordLength, tokenLength + 1)),
            )
            for (prefixLength in clampedLengths) {
                val prefix = candidateWord.substring(0, prefixLength)
                if (abs(tokenLength - prefix.length) > maxEdits) continue
                val prefixDistance = damerauLevenshteinDistance(token, prefix)
                if (prefixDistance <= maxEdits) {
                    best = min(best ?: Int.MAX_VALUE, prefixDistance)
                }
            }
        }
        return best
    }

    fun matchScore(forToken: String, inField: String): Double? {
        val normalizedToken = SearchTextNormalizer.normalize(forToken)
        if (normalizedToken.isEmpty()) return null
        val normalizedField = SearchTextNormalizer.normalize(inField)
        if (normalizedField.isEmpty()) return null
        return matchScore(
            normalizedToken = normalizedToken,
            collapsedToken = SearchTextNormalizer.collapsed(normalizedToken),
            normalizedField = normalizedField,
            fieldTokens = normalizedField.split(' ').filter { it.isNotEmpty() },
            collapsedField = SearchTextNormalizer.collapsed(normalizedField),
        )
    }

    internal fun matchScore(
        normalizedToken: String,
        collapsedToken: String,
        normalizedField: String,
        fieldTokens: List<String>,
        collapsedField: String,
    ): Double? {
        if (normalizedToken.isEmpty() || normalizedField.isEmpty()) return null

        if (normalizedField == normalizedToken) {
            return exactFieldScore
        }
        if (normalizedField.startsWith(normalizedToken)) {
            return fullPrefixScore
        }
        if (fieldTokens.any { it.startsWith(normalizedToken) }) {
            return wordBoundaryPrefixScore
        }
        if (normalizedField.contains(normalizedToken) ||
            (collapsedToken.isNotEmpty() && collapsedField.contains(collapsedToken))
        ) {
            return substringScore
        }

        val maxEdits = maxEdits(normalizedToken.length)
        if (maxEdits <= 0) return null

        var bestEdits: Int? = null
        for (word in fieldTokens) {
            val edits = fuzzyMatchDistance(normalizedToken, word) ?: continue
            bestEdits = min(bestEdits ?: Int.MAX_VALUE, edits)
        }
        val resolvedEdits = bestEdits ?: return null
        if (resolvedEdits <= 1) return fuzzyOneEditScore
        if (resolvedEdits == 2) return fuzzyTwoEditScore
        return null
    }

    fun personalizationBoost(
        isFavorite: Boolean,
        playCount: Int,
        lastPlayedAt: Long?,
        isOfflineFallback: Boolean,
        isDownloaded: Boolean,
        nowMs: Long,
    ): Double {
        var boost = 0.0
        if (isFavorite) {
            boost += favoriteBoost
        }
        if (playCount > 0) {
            boost += min(maxPlayCountBoost, log2(playCount.toDouble() + 1.0) * 2.0)
        }
        if (lastPlayedAt != null) {
            val delta = nowMs - lastPlayedAt
            if (delta in 0..lastPlayedWindowMs) {
                boost += recentlyPlayedBoost
            }
        }
        if (isOfflineFallback && isDownloaded) {
            boost += offlineDownloadedBoost
        }
        return boost
    }

    fun extractLyricSnippet(
        plainText: String?,
        lyricsLines: List<LyricLine>? = null,
        normalizedQuery: String,
        queryTokens: List<String>,
        maxLength: Int = 120,
    ): String? {
        if (maxLength <= 0) return null

        val rawLines: List<String> = when {
            !lyricsLines.isNullOrEmpty() -> lyricsLines.map { it.text }
            !plainText.isNullOrEmpty() -> plainText.split('\n')
            else -> return null
        }

        val lines = rawLines
            .map { line ->
                line.replace("\r", " ")
                    .replace(Regex("\\s+"), " ")
                    .trim()
            }
            .filter { it.isNotEmpty() }
        if (lines.isEmpty()) return null

        val normalized = SearchTextNormalizer.normalize(normalizedQuery)
        val normalizedTokens = queryTokens
            .map { SearchTextNormalizer.normalize(it) }
            .filter { it.isNotEmpty() }
        val effectiveTokens = if (normalizedTokens.isEmpty()) {
            SearchTextNormalizer.queryTokens(normalized)
        } else {
            normalizedTokens
        }
        val collapsedQuery = SearchTextNormalizer.collapsed(normalized)

        var bestLine = lines[0]
        var bestScore = Double.NEGATIVE_INFINITY

        for (line in lines) {
            val normalizedLine = SearchTextNormalizer.normalize(line)
            val collapsedLine = SearchTextNormalizer.collapsed(line)
            var coverage = 0

            for (token in effectiveTokens) {
                val collapsedToken = SearchTextNormalizer.collapsed(token)
                if (normalizedLine.contains(token) ||
                    (collapsedToken.isNotEmpty() && collapsedLine.contains(collapsedToken)) ||
                    SmartSearchEngine.lyricMatches(token, normalizedLine)
                ) {
                    coverage += 1
                }
            }

            val phraseMatch = normalized.isNotEmpty() &&
                (normalizedLine.contains(normalized) ||
                    (collapsedQuery.isNotEmpty() && collapsedLine.contains(collapsedQuery)))
            val score = coverage.toDouble() + if (phraseMatch) 2.0 else 0.0
            if (score > bestScore) {
                bestScore = score
                bestLine = line
            }
        }

        return truncateSnippet(bestLine, effectiveTokens, maxLength)
    }

    private fun truncateSnippet(line: String, queryTokens: List<String>, maxLength: Int): String {
        if (line.length <= maxLength) return line

        val span = findBestMatchSpan(line, queryTokens)
        val totalLength = line.length
        val matchStart = span?.first ?: 0
        val matchEnd = span?.second ?: 0
        val matchLength = max(1, matchEnd - matchStart)

        var start: Int
        var end: Int
        if (matchEnd <= maxLength - 1) {
            start = 0
            end = min(totalLength, maxLength - 1)
        } else {
            val window = max(1, maxLength - 2)
            val context = max(0, (window - matchLength) / 2)
            start = max(0, matchStart - context)
            end = min(totalLength, start + window)
            start = max(0, end - window)
        }
        start = start.coerceIn(0, totalLength)
        end = end.coerceIn(start, totalLength)

        var result = line.substring(start, end)
        if (start > 0) result = "…$result"
        if (end < totalLength) result += "…"
        if (result.length > maxLength) {
            result = result.take(max(0, maxLength - 1)) + "…"
        }
        return result
    }

    /**
     * Maps normalized, collapsed-punctuation, and fuzzy word matches back to `[start, end)`
     * character offsets inside the original raw lyric [line].
     */
    private fun findBestMatchSpan(line: String, queryTokens: List<String>): Pair<Int, Int>? {
        val normChars = StringBuilder()
        val normOrigStarts = ArrayList<Int>()
        val normOrigEnds = ArrayList<Int>()

        val collapsedChars = StringBuilder()
        val collapsedOrigStarts = ArrayList<Int>()
        val collapsedOrigEnds = ArrayList<Int>()

        var pendingSpace = false
        var i = 0
        while (i < line.length) {
            val ch = line[i]
            val lower = ch.lowercaseChar()
            if (lower == '\'' || lower == '\u2019' || lower == '\u2018' || lower == '\u02BC') {
                i++
                continue
            }
            if (lower == '&' || lower == '+') {
                if (normChars.isNotEmpty() && normChars.last() != ' ') {
                    normChars.append(' ')
                    normOrigStarts += i
                    normOrigEnds += i + 1
                }
                for (c in "and") {
                    normChars.append(c)
                    normOrigStarts += i
                    normOrigEnds += i + 1
                    collapsedChars.append(c)
                    collapsedOrigStarts += i
                    collapsedOrigEnds += i + 1
                }
                pendingSpace = true
                i++
                continue
            }
            val folded = if (lower == 'ß') {
                "ss"
            } else {
                val nfd = try {
                    java.text.Normalizer.normalize(lower.toString(), java.text.Normalizer.Form.NFD)
                } catch (_: Exception) {
                    lower.toString()
                }
                buildString {
                    for (c in nfd) {
                        val type = Character.getType(c)
                        if (type != Character.NON_SPACING_MARK.toInt() &&
                            type != Character.COMBINING_SPACING_MARK.toInt() &&
                            type != Character.ENCLOSING_MARK.toInt()
                        ) {
                            append(c)
                        }
                    }
                }
            }
            for (fc in folded) {
                if (Character.isLetterOrDigit(fc)) {
                    if (pendingSpace && normChars.isNotEmpty()) {
                        normChars.append(' ')
                        normOrigStarts += i
                        normOrigEnds += i + 1
                    }
                    pendingSpace = false
                    normChars.append(fc)
                    normOrigStarts += i
                    normOrigEnds += i + 1
                    collapsedChars.append(fc)
                    collapsedOrigStarts += i
                    collapsedOrigEnds += i + 1
                } else {
                    pendingSpace = true
                }
            }
            i++
        }

        val normalizedLine = normChars.toString()
        val collapsedLine = collapsedChars.toString()

        var earliest: Pair<Int, Int>? = null
        fun consider(start: Int, end: Int) {
            val current = earliest
            if (current == null || start < current.first) {
                earliest = start to end
            }
        }

        for (rawToken in queryTokens) {
            val token = SearchTextNormalizer.normalize(rawToken)
            if (token.isEmpty()) continue
            val collapsedToken = SearchTextNormalizer.collapsed(rawToken)

            val normIdx = normalizedLine.indexOf(token)
            if (normIdx >= 0 && normIdx + token.length - 1 < normOrigEnds.size) {
                consider(normOrigStarts[normIdx], normOrigEnds[normIdx + token.length - 1])
                continue
            }

            if (collapsedToken.isNotEmpty()) {
                val colIdx = collapsedLine.indexOf(collapsedToken)
                if (colIdx >= 0 && colIdx + collapsedToken.length - 1 < collapsedOrigEnds.size) {
                    consider(
                        collapsedOrigStarts[colIdx],
                        collapsedOrigEnds[colIdx + collapsedToken.length - 1],
                    )
                    continue
                }
            }

            // Fuzzy fallback over normalized word tokens mapped to original offsets.
            var wordStart = 0
            while (wordStart < normalizedLine.length) {
                while (wordStart < normalizedLine.length && normalizedLine[wordStart] == ' ') {
                    wordStart++
                }
                if (wordStart >= normalizedLine.length) break
                var wordEnd = wordStart
                while (wordEnd < normalizedLine.length && normalizedLine[wordEnd] != ' ') {
                    wordEnd++
                }
                val word = normalizedLine.substring(wordStart, wordEnd)
                if (fuzzyMatchDistance(token, word) != null &&
                    wordEnd - 1 < normOrigEnds.size
                ) {
                    consider(normOrigStarts[wordStart], normOrigEnds[wordEnd - 1])
                    break
                }
                wordStart = wordEnd
            }
        }

        return earliest
    }
}

object SmartSearchEngine {
    const val maxTrackResults = 50
    const val maxAlbumResults = 20
    const val maxArtistResults = 20
    const val maxPlaylistResults = 20
    const val maxLyricMatches = 25

    private data class IndexedField(
        val field: SearchMatchField,
        val normalized: String,
        val collapsed: String,
        val tokens: List<String>,
        val weight: Double,
    )

    private data class ScoredTrack(
        val track: Track,
        val matchTier: Int,
        val score: Double,
        val matchedFields: Set<SearchMatchField>,
        val lyricSnippet: String?,
        val lyricHit: LyricsFtsHit?,
    )

    private data class ScoredAlbum(
        val album: Album,
        val matchTier: Int,
        val score: Double,
    )

    private data class ScoredArtist(
        val artist: Artist,
        val matchTier: Int,
        val score: Double,
    )

    private data class ScoredPlaylist(
        val playlist: Playlist,
        val matchTier: Int,
        val score: Double,
    )

    private data class EntityScore(
        val matchTier: Int,
        val baseScore: Double,
        val matchedFields: Set<SearchMatchField>,
        val matchedLyrics: Boolean,
    )

    fun search(
        query: String,
        tracks: List<Track>,
        albums: List<Album>,
        artists: List<Artist>,
        playlists: List<Playlist>,
        lyricHits: List<LyricsFtsHit> = emptyList(),
        isOfflineFallback: Boolean = false,
        nowMs: Long = System.currentTimeMillis(),
    ): SearchResults {
        val normalizedQuery = SearchTextNormalizer.normalize(query)
        val queryTokens = SearchTextNormalizer.queryTokens(normalizedQuery)
        if (normalizedQuery.isEmpty() || queryTokens.isEmpty()) {
            return SearchResults(isOfflineFallback = isOfflineFallback)
        }
        val collapsedQuery = SearchTextNormalizer.collapsed(normalizedQuery)
        val collapsedTokens = queryTokens.map { SearchTextNormalizer.collapsed(it) }

        val lyricHitByTrackId = LinkedHashMap<String, LyricsFtsHit>()
        for (hit in lyricHits) {
            val existing = lyricHitByTrackId[hit.trackId]
            if (existing == null || hit.plainText.length > existing.plainText.length) {
                lyricHitByTrackId[hit.trackId] = hit
            }
        }

        val scoredTracks = ArrayList<ScoredTrack>(tracks.size)
        for (track in tracks) {
            val fields = trackFields(track)
            val lyricHit = lyricHitByTrackId[track.id]
            val entityScore = scoreEntity(
                fields = fields,
                queryTokens = queryTokens,
                collapsedTokens = collapsedTokens,
                normalizedQuery = normalizedQuery,
                collapsedQuery = collapsedQuery,
                lyricPlainText = lyricHit?.plainText,
            ) ?: continue

            val boost = FuzzySearchScorer.personalizationBoost(
                isFavorite = track.isFavorite,
                playCount = track.playCount,
                lastPlayedAt = track.lastPlayedAt,
                isOfflineFallback = isOfflineFallback,
                isDownloaded = track.isDownloaded,
                nowMs = nowMs,
            )
            val snippet = if (entityScore.matchedLyrics && lyricHit != null) {
                FuzzySearchScorer.extractLyricSnippet(
                    plainText = lyricHit.plainText,
                    lyricsLines = null,
                    normalizedQuery = normalizedQuery,
                    queryTokens = queryTokens,
                )
            } else {
                null
            }
            scoredTracks += ScoredTrack(
                track = track,
                matchTier = entityScore.matchTier,
                score = entityScore.baseScore + boost,
                matchedFields = entityScore.matchedFields,
                lyricSnippet = snippet,
                lyricHit = lyricHit,
            )
        }
        scoredTracks.sortWith(
            compareByDescending<ScoredTrack> { it.matchTier }
                .thenByDescending { it.score }
                .thenBy { it.track.title.lowercase(Locale.ROOT) }
                .thenBy { it.track.id },
        )

        val scoredAlbums = ArrayList<ScoredAlbum>(albums.size)
        for (album in albums) {
            val entityScore = scoreEntity(
                fields = albumFields(album),
                queryTokens = queryTokens,
                collapsedTokens = collapsedTokens,
                normalizedQuery = normalizedQuery,
                collapsedQuery = collapsedQuery,
                lyricPlainText = null,
            ) ?: continue
            val boost = FuzzySearchScorer.personalizationBoost(
                isFavorite = album.isFavorite,
                playCount = 0,
                lastPlayedAt = null,
                isOfflineFallback = isOfflineFallback,
                isDownloaded = false,
                nowMs = nowMs,
            )
            scoredAlbums += ScoredAlbum(
                album = album,
                matchTier = entityScore.matchTier,
                score = entityScore.baseScore + boost,
            )
        }
        scoredAlbums.sortWith(
            compareByDescending<ScoredAlbum> { it.matchTier }
                .thenByDescending { it.score }
                .thenBy { it.album.title.lowercase(Locale.ROOT) }
                .thenBy { it.album.id },
        )

        val scoredArtists = ArrayList<ScoredArtist>(artists.size)
        for (artist in artists) {
            val entityScore = scoreEntity(
                fields = artistFields(artist),
                queryTokens = queryTokens,
                collapsedTokens = collapsedTokens,
                normalizedQuery = normalizedQuery,
                collapsedQuery = collapsedQuery,
                lyricPlainText = null,
            ) ?: continue
            val boost = FuzzySearchScorer.personalizationBoost(
                isFavorite = artist.isFavorite,
                playCount = 0,
                lastPlayedAt = null,
                isOfflineFallback = isOfflineFallback,
                isDownloaded = false,
                nowMs = nowMs,
            )
            scoredArtists += ScoredArtist(
                artist = artist,
                matchTier = entityScore.matchTier,
                score = entityScore.baseScore + boost,
            )
        }
        scoredArtists.sortWith(
            compareByDescending<ScoredArtist> { it.matchTier }
                .thenByDescending { it.score }
                .thenBy { it.artist.name.lowercase(Locale.ROOT) }
                .thenBy { it.artist.id },
        )

        val scoredPlaylists = ArrayList<ScoredPlaylist>(playlists.size)
        for (playlist in playlists) {
            val entityScore = scoreEntity(
                fields = playlistFields(playlist),
                queryTokens = queryTokens,
                collapsedTokens = collapsedTokens,
                normalizedQuery = normalizedQuery,
                collapsedQuery = collapsedQuery,
                lyricPlainText = null,
            ) ?: continue
            scoredPlaylists += ScoredPlaylist(
                playlist = playlist,
                matchTier = entityScore.matchTier,
                score = entityScore.baseScore,
            )
        }
        scoredPlaylists.sortWith(
            compareByDescending<ScoredPlaylist> { it.matchTier }
                .thenByDescending { it.score }
                .thenBy { it.playlist.name.lowercase(Locale.ROOT) }
                .thenBy { it.playlist.id },
        )

        // Lyric matches (tracks matched via lyrics_fts and passing full multi-field matching).
        val lyricMatches = ArrayList<LyricSearchMatch>()
        for (scored in scoredTracks) {
            if (SearchMatchField.LYRICS !in scored.matchedFields) continue
            val track = scored.track
            val hit = scored.lyricHit ?: continue
            val snippet = FuzzySearchScorer.extractLyricSnippet(
                plainText = hit.plainText,
                lyricsLines = null,
                normalizedQuery = normalizedQuery,
                queryTokens = queryTokens,
            ).orEmpty()
            if (snippet.isEmpty()) continue
            val normalizedLyrics = SearchTextNormalizer.normalize(hit.plainText)
            val collapsedLyrics = SearchTextNormalizer.collapsed(hit.plainText)
            val phraseMatch = normalizedLyrics.contains(normalizedQuery) ||
                (collapsedQuery.isNotEmpty() && collapsedLyrics.contains(collapsedQuery))
            val lyricBase = FuzzySearchScorer.lyricsFtsScore +
                if (phraseMatch) FuzzySearchScorer.lyricsPhraseBonus else 0.0
            val boost = FuzzySearchScorer.personalizationBoost(
                isFavorite = track.isFavorite,
                playCount = track.playCount,
                lastPlayedAt = track.lastPlayedAt,
                isOfflineFallback = isOfflineFallback,
                isDownloaded = track.isDownloaded,
                nowMs = nowMs,
            )
            lyricMatches += LyricSearchMatch(
                track = track,
                snippet = snippet,
                score = lyricBase + boost,
            )
        }
        lyricMatches.sortWith(
            compareByDescending<LyricSearchMatch> { it.score }
                .thenBy { it.track.title.lowercase(Locale.ROOT) }
                .thenBy { it.track.id },
        )
        val cappedLyricMatches = if (lyricMatches.size > maxLyricMatches) {
            lyricMatches.take(maxLyricMatches)
        } else {
            lyricMatches
        }

        // Top result across every entity type.
        data class TopCandidate(
            val matchTier: Int,
            val score: Double,
            val priority: Int,
            val result: SearchTopResult,
        )
        val topCandidates = ArrayList<TopCandidate>(4)
        scoredTracks.firstOrNull()?.let {
            topCandidates += TopCandidate(it.matchTier, it.score, 0, SearchTopResult.TrackResult(it.track))
        }
        scoredAlbums.firstOrNull()?.let {
            topCandidates += TopCandidate(it.matchTier, it.score, 1, SearchTopResult.AlbumResult(it.album))
        }
        scoredArtists.firstOrNull()?.let {
            topCandidates += TopCandidate(it.matchTier, it.score, 2, SearchTopResult.ArtistResult(it.artist))
        }
        scoredPlaylists.firstOrNull()?.let {
            topCandidates += TopCandidate(it.matchTier, it.score, 3, SearchTopResult.PlaylistResult(it.playlist))
        }
        topCandidates.sortWith(
            compareByDescending<TopCandidate> { it.matchTier }
                .thenByDescending { it.score }
                .thenBy { it.priority },
        )
        val topResult = topCandidates.firstOrNull()?.result

        val trackMatchReasons = LinkedHashMap<String, SearchMatchInfo>()
        for (scored in scoredTracks) {
            trackMatchReasons[scored.track.id] = SearchMatchInfo(
                matchedFields = scored.matchedFields,
                lyricSnippet = scored.lyricSnippet,
                score = scored.score,
            )
        }

        return SearchResults(
            tracks = scoredTracks.take(maxTrackResults).map { it.track },
            albums = scoredAlbums.take(maxAlbumResults).map { it.album },
            artists = scoredArtists.take(maxArtistResults).map { it.artist },
            playlists = scoredPlaylists.take(maxPlaylistResults).map { it.playlist },
            isOfflineFallback = isOfflineFallback,
            topResult = topResult,
            lyricMatches = cappedLyricMatches,
            trackMatchReasons = trackMatchReasons,
        )
    }

    fun searchResults(
        query: String,
        tracks: List<Track>,
        albums: List<Album>,
        artists: List<Artist>,
        playlists: List<Playlist>,
        lyricHits: List<LyricsFtsHit> = emptyList(),
        isOfflineFallback: Boolean = false,
        nowMs: Long = System.currentTimeMillis(),
    ): SearchResults = search(
        query = query,
        tracks = tracks,
        albums = albums,
        artists = artists,
        playlists = playlists,
        lyricHits = lyricHits,
        isOfflineFallback = isOfflineFallback,
        nowMs = nowMs,
    )

    private fun makeField(
        field: SearchMatchField,
        text: String,
        weight: Double,
    ): IndexedField? {
        val normalized = SearchTextNormalizer.normalize(text)
        if (normalized.isEmpty()) return null
        return IndexedField(
            field = field,
            normalized = normalized,
            collapsed = SearchTextNormalizer.collapsed(normalized),
            tokens = normalized.split(' ').filter { it.isNotEmpty() },
            weight = weight,
        )
    }

    private fun trackFields(track: Track): List<IndexedField> {
        val fields = ArrayList<IndexedField>()
        makeField(SearchMatchField.TITLE, track.title, 1.0)?.let { fields += it }

        val seenArtists = HashSet<String>()
        val artistNames = ArrayList<String>()
        artistNames += track.artistName
        artistNames += track.resolvedArtists.map { it.name }
        for (name in artistNames) {
            val normalized = SearchTextNormalizer.normalize(name)
            if (normalized.isEmpty() || !seenArtists.add(normalized)) continue
            makeField(SearchMatchField.ARTIST, name, 0.85)?.let { fields += it }
        }

        makeField(SearchMatchField.ALBUM, track.albumName, 0.70)?.let { fields += it }
        for (genre in track.genres) {
            makeField(SearchMatchField.GENRE, genre, 0.50)?.let { fields += it }
        }
        track.year?.let { year ->
            makeField(SearchMatchField.YEAR, year.toString(), 0.45)?.let { fields += it }
        }
        return fields
    }

    private fun albumFields(album: Album): List<IndexedField> {
        val fields = ArrayList<IndexedField>()
        makeField(SearchMatchField.TITLE, album.title, 1.0)?.let { fields += it }
        makeField(SearchMatchField.ARTIST, album.artistName, 0.80)?.let { fields += it }
        for (genre in album.genres) {
            makeField(SearchMatchField.GENRE, genre, 0.50)?.let { fields += it }
        }
        album.year?.let { year ->
            makeField(SearchMatchField.YEAR, year.toString(), 0.45)?.let { fields += it }
        }
        return fields
    }

    private fun artistFields(artist: Artist): List<IndexedField> {
        val fields = ArrayList<IndexedField>()
        makeField(SearchMatchField.TITLE, artist.name, 1.0)?.let { fields += it }
        return fields
    }

    private fun playlistFields(playlist: Playlist): List<IndexedField> {
        val fields = ArrayList<IndexedField>()
        makeField(SearchMatchField.TITLE, playlist.name, 1.0)?.let { fields += it }
        playlist.folderName?.let { folder ->
            makeField(SearchMatchField.FOLDER, folder, 0.75)?.let { fields += it }
        }
        return fields
    }

    private fun scoreEntity(
        fields: List<IndexedField>,
        queryTokens: List<String>,
        collapsedTokens: List<String>,
        normalizedQuery: String,
        collapsedQuery: String,
        lyricPlainText: String?,
    ): EntityScore? {
        if (queryTokens.isEmpty()) return null

        val normalizedLyrics = lyricPlainText?.let { SearchTextNormalizer.normalize(it) }
        val collapsedLyrics = lyricPlainText?.let { SearchTextNormalizer.collapsed(it) }

        var tokenScoreSum = 0.0
        var minTokenTier = Int.MAX_VALUE
        val matchedFields = LinkedHashSet<SearchMatchField>()
        var matchedLyrics = false

        for ((index, token) in queryTokens.withIndex()) {
            val collapsedToken = collapsedTokens[index]
            var bestForToken = 0.0
            var bestTierForToken = -1

            for (field in fields) {
                val raw = FuzzySearchScorer.matchScore(
                    normalizedToken = token,
                    collapsedToken = collapsedToken,
                    normalizedField = field.normalized,
                    fieldTokens = field.tokens,
                    collapsedField = field.collapsed,
                ) ?: continue
                val tier = matchTierForRawScore(raw)
                val weighted = raw * field.weight
                if (tier > bestTierForToken || (tier == bestTierForToken && weighted > bestForToken)) {
                    bestForToken = weighted
                    bestTierForToken = tier
                }
                matchedFields += field.field
            }

            if (normalizedLyrics != null && collapsedLyrics != null &&
                lyricMatches(token, collapsedToken, normalizedLyrics, collapsedLyrics)
            ) {
                val phraseMatch = normalizedLyrics.contains(normalizedQuery) ||
                    (collapsedQuery.isNotEmpty() && collapsedLyrics.contains(collapsedQuery))
                val lyricTierScore = FuzzySearchScorer.lyricsFtsScore +
                    if (phraseMatch) FuzzySearchScorer.lyricsPhraseBonus else 0.0
                val lyricMatchTier = matchTierForRawScore(FuzzySearchScorer.lyricsFtsScore)
                if (lyricMatchTier > bestTierForToken ||
                    (lyricMatchTier == bestTierForToken && lyricTierScore > bestForToken)
                ) {
                    bestForToken = lyricTierScore
                    bestTierForToken = lyricMatchTier
                }
                matchedFields += SearchMatchField.LYRICS
                matchedLyrics = true
            }

            if (bestForToken <= 0.0 || bestTierForToken < 0) return null
            tokenScoreSum += bestForToken
            if (bestTierForToken < minTokenTier) minTokenTier = bestTierForToken
        }

        val tokenAverage = tokenScoreSum / queryTokens.size.toDouble()
        val bonus = fullQueryBonus(fields, normalizedQuery, collapsedQuery)
        return EntityScore(
            matchTier = if (minTokenTier == Int.MAX_VALUE) 0 else minTokenTier,
            baseScore = tokenAverage + bonus,
            matchedFields = matchedFields,
            matchedLyrics = matchedLyrics,
        )
    }

    private fun matchTierForRawScore(rawScore: Double): Int = when {
        rawScore >= FuzzySearchScorer.exactFieldScore -> 6
        rawScore >= FuzzySearchScorer.fullPrefixScore -> 5
        rawScore >= FuzzySearchScorer.wordBoundaryPrefixScore -> 4
        rawScore >= FuzzySearchScorer.substringScore -> 3
        rawScore >= FuzzySearchScorer.fuzzyOneEditScore -> 2
        rawScore >= FuzzySearchScorer.lyricsFtsScore -> 1
        else -> 0
    }

    fun lyricMatches(token: String, normalizedLyrics: String): Boolean {
        if (token.isEmpty() || normalizedLyrics.isEmpty()) return false
        val collapsedToken = SearchTextNormalizer.collapsed(token)
        val collapsedLyrics = SearchTextNormalizer.collapsed(normalizedLyrics)
        return lyricMatches(token, collapsedToken, normalizedLyrics, collapsedLyrics)
    }

    private fun lyricMatches(
        token: String,
        collapsedToken: String,
        normalizedLyrics: String,
        collapsedLyrics: String,
    ): Boolean {
        if (normalizedLyrics.contains(token)) return true
        if (collapsedToken.isNotEmpty() && collapsedLyrics.contains(collapsedToken)) return true
        if (normalizedLyrics.split(' ').any { it.startsWith(token) }) return true
        return FuzzySearchScorer.matchScore(forToken = token, inField = normalizedLyrics) != null
    }

    private fun fullQueryBonus(
        fields: List<IndexedField>,
        normalizedQuery: String,
        collapsedQuery: String,
    ): Double {
        if (normalizedQuery.isEmpty()) return 0.0
        var best = 0.0
        for (field in fields) {
            var bonus = 0.0
            if (field.normalized == normalizedQuery) {
                bonus = 25.0 * field.weight
            } else if (field.normalized.startsWith(normalizedQuery)) {
                bonus = 12.0 * field.weight
            } else if (collapsedQuery.isNotEmpty() && field.collapsed == collapsedQuery) {
                bonus = 20.0 * field.weight
            } else if (collapsedQuery.isNotEmpty() && field.collapsed.startsWith(collapsedQuery)) {
                bonus = 8.0 * field.weight
            }
            if (bonus > best) best = bonus
        }
        return best
    }
}
