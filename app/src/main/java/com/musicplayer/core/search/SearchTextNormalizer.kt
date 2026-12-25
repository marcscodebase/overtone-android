package com.musicplayer.core.search

import java.text.Normalizer
import java.util.Locale

/**
 * Pure Kotlin text normalization, tokenization and FTS query sanitization shared by the smart
 * search engine and the lyrics FTS index.
 */
object SearchTextNormalizer {

    private val DIACRITIC_MARKS = Regex("\\p{M}+")
    private val FTS_OPERATORS = setOf("and", "or", "not", "near")
    private val PUNCTUATION_BRIDGE = Regex("(?<=[\\p{L}\\p{N}])\\s*[/\\-._]+\\s*(?=[\\p{L}\\p{N}])")

    /**
     * Lowercases, folds diacritics, strips apostrophes, expands `&`/`+` to `and`, replaces all
     * remaining punctuation with spaces and collapses whitespace.
     */
    fun normalize(text: String): String {
        if (text.isEmpty()) return ""

        var working = text.lowercase(Locale.ROOT)
        working = working.replace("ß", "ss")
        working = try {
            Normalizer.normalize(working, Normalizer.Form.NFD)
        } catch (_: Exception) {
            working
        }
        working = working.replace(DIACRITIC_MARKS, "")

        // Strip apostrophes inside words (Don't -> dont, Rock'n'Roll -> rocknroll).
        working = working
            .replace("'", "")
            .replace("\u2019", "")
            .replace("\u2018", "")
            .replace("\u02BC", "")

        // Treat ampersand and plus as the word "and" surrounded by spaces.
        working = working
            .replace("&", " and ")
            .replace("+", " and ")

        val output = StringBuilder(working.length)
        var pendingSpace = false
        for (ch in working) {
            if (Character.isLetterOrDigit(ch)) {
                if (pendingSpace && output.isNotEmpty()) {
                    output.append(' ')
                }
                pendingSpace = false
                output.append(ch)
            } else {
                pendingSpace = true
            }
        }
        return output.toString()
    }

    /** Letters and digits only, with all spaces and punctuation removed. */
    fun collapsed(text: String): String {
        val normalized = normalize(text)
        val output = StringBuilder(normalized.length)
        for (ch in normalized) {
            if (Character.isLetterOrDigit(ch)) {
                output.append(ch)
            }
        }
        return output.toString()
    }

    fun collapsedAlphanumeric(text: String): String = collapsed(text)

    /**
     * Builds normalized text for indexing in `lyrics_fts` so apostrophes (`Don't` -> `dont`),
     * German sharp-s (`Straße` -> `strasse`), diacritics (`Beyoncé` -> `beyonce`), and
     * punctuation-joined words (`AC/DC` -> `ac dc` AND `acdc`, `AC / DC` -> `ac dc` AND `acdc`)
     * match bidirectionally.
     */
    fun buildFtsIndexText(plainText: String): String {
        if (plainText.isBlank()) return ""
        val normalized = normalize(plainText)
        if (normalized.isEmpty()) return ""
        val extraCollapsed = LinkedHashSet<String>()
        for (rawToken in plainText.split(Regex("\\s+"))) {
            if (rawToken.isEmpty()) continue
            val normToken = normalize(rawToken)
            val collapsedToken = collapsed(rawToken)
            if (collapsedToken.isNotEmpty() && collapsedToken != normToken) {
                extraCollapsed += collapsedToken
            }
        }
        val bridged = PUNCTUATION_BRIDGE.replace(plainText, "")
        if (bridged != plainText) {
            val baseTokenSet = normalized.split(' ').toSet()
            for (token in queryTokens(bridged)) {
                if (token.isNotEmpty() && token !in baseTokenSet) {
                    extraCollapsed += token
                }
            }
        }
        return if (extraCollapsed.isEmpty()) {
            normalized
        } else {
            "$normalized ${extraCollapsed.joinToString(" ")}"
        }
    }

    /** Distinct non-empty normalized query tokens in original order. */
    fun queryTokens(query: String): List<String> {
        val normalized = normalize(query)
        if (normalized.isEmpty()) return emptyList()
        val seen = HashSet<String>()
        val results = ArrayList<String>()
        for (part in normalized.split(' ')) {
            if (part.isEmpty()) continue
            if (seen.add(part)) {
                results += part
            }
        }
        return results
    }

    fun tokens(query: String): List<String> = queryTokens(query)

    fun isLyricsQueryEligible(query: String): Boolean {
        val normalized = normalize(query)
        if (normalized.isEmpty()) return false
        if (normalized.length >= 3) return true
        return queryTokens(normalized).any { it.length >= 3 }
    }

    /**
     * Produces safe SQLite FTS4 prefix queries, one clause per query word chunk, from normalized
     * alphanumeric tokens only. Never passes raw user input into `MATCH`.
     *
     * For apostrophe-containing words (Don't, Rock'n'Roll) the stored readable lyrics keep the
     * apostrophe, which unicode61 splits into separate tokens; include both the flattened token
     * (`dont*`) and the apostrophe-split sequence (`don* t*`) as OR alternatives.
     */
    fun buildFtsTokenQueries(query: String): List<String> {
        if (!isLyricsQueryEligible(query)) return emptyList()
        val clauses = ArrayList<String>()
        for (chunk in rawQueryChunks(query)) {
            val chunkParts = splitOnApostrophes(chunk)
            if (chunkParts.size > 1) {
                val fullToken = normalize(chunk)
                val partTokens = chunkParts
                    .map { normalize(it) }
                    .filter { it.isNotEmpty() && it !in FTS_OPERATORS }
                val fullValid = fullToken.isNotEmpty() && fullToken !in FTS_OPERATORS
                when {
                    fullValid && partTokens.size >= 2 -> {
                        val alternatives = partTokens.joinToString(" ") { token -> "$token*" }
                        clauses += "($fullToken* OR ($alternatives))"
                    }

                    fullValid -> clauses += "$fullToken*"
                    partTokens.isNotEmpty() -> {
                        clauses += partTokens.joinToString(" ") { token -> "$token*" }
                    }
                }
            } else {
                val token = normalize(chunk)
                if (token.isNotEmpty() &&
                    token !in FTS_OPERATORS &&
                    token.all { it.isLetterOrDigit() }
                ) {
                    clauses += "$token*"
                }
            }
        }
        return clauses.distinct()
    }

    /**
     * Produces a safe SQLite FTS4 prefix query from normalized alphanumeric tokens only.
     * Never passes raw user input into `MATCH`.
     */
    fun buildFtsQuery(query: String): String? {
        if (!isLyricsQueryEligible(query)) return null
        val tokens = queryTokens(query).filter { token ->
            token.isNotEmpty() &&
                token !in FTS_OPERATORS &&
                token.all { it.isLetterOrDigit() }
        }
        if (tokens.isEmpty()) return null
        return tokens.joinToString(" ") { token -> "$token*" }
    }

    /**
     * Produces parenthesis-free safe FTS4 prefix queries covering:
     * 1. Combined AND query (`yellow* coldplay*`) for high-precision full-lyric hits first,
     * 2. Collapsed-punctuation AND query (`acdc*`, `rem*`) for bidirectional folding, and
     * 3. Individual token queries (`yellow*`, `coldplay*`, capped at 8) when there are multiple
     *    tokens so mixed metadata + lyrics queries never drop valid candidates before scoring.
     */
    fun buildFtsQueries(query: String): List<String> {
        if (!isLyricsQueryEligible(query)) return emptyList()
        val queries = ArrayList<String>()
        val baseTokens = queryTokens(query).filter { token ->
            token.isNotEmpty() &&
                token !in FTS_OPERATORS &&
                token.all { it.isLetterOrDigit() }
        }
        if (baseTokens.isNotEmpty()) {
            queries += baseTokens.joinToString(" ") { token -> "$token*" }
        }

        val bridged = PUNCTUATION_BRIDGE.replace(query, "")
        val collapsedTokens = ArrayList<String>()
        for (rawChunk in bridged.split(Regex("\\s+"))) {
            if (rawChunk.isEmpty()) continue
            val normChunk = normalize(rawChunk)
            val collapsedChunk = collapsed(rawChunk)
            val chosen = if (collapsedChunk.isNotEmpty() && collapsedChunk != normChunk) {
                collapsedChunk
            } else {
                normChunk
            }
            for (token in chosen.split(' ')) {
                if (token.isNotEmpty() &&
                    token !in FTS_OPERATORS &&
                    token.all { it.isLetterOrDigit() } &&
                    token !in collapsedTokens
                ) {
                    collapsedTokens += token
                }
            }
        }
        if (collapsedTokens.isNotEmpty()) {
            val altQuery = collapsedTokens.joinToString(" ") { token -> "$token*" }
            if (altQuery !in queries) {
                queries += altQuery
            }
        }

        val allIndividualTokens = LinkedHashSet<String>()
        allIndividualTokens.addAll(baseTokens)
        allIndividualTokens.addAll(collapsedTokens)
        if (allIndividualTokens.size > 1) {
            for (token in allIndividualTokens.take(MAX_INDIVIDUAL_FTS_TOKENS)) {
                val singleQuery = "$token*"
                if (singleQuery !in queries) {
                    queries += singleQuery
                }
            }
        }
        return queries
    }

    private const val MAX_INDIVIDUAL_FTS_TOKENS = 8

    private fun rawQueryChunks(query: String): List<String> {
        val chunks = ArrayList<String>()
        val current = StringBuilder()
        fun flush() {
            if (current.isNotEmpty()) {
                chunks += current.toString()
                current.setLength(0)
            }
        }
        for (ch in query) {
            when {
                isApostrophe(ch) -> current.append(ch)
                isWordCharacter(ch) -> current.append(ch)
                else -> flush()
            }
        }
        flush()
        return chunks
    }

    private fun splitOnApostrophes(chunk: String): List<String> {
        val parts = ArrayList<String>()
        val current = StringBuilder()
        for (ch in chunk) {
            if (isApostrophe(ch)) {
                parts += current.toString()
                current.setLength(0)
            } else {
                current.append(ch)
            }
        }
        parts += current.toString()
        return parts
    }

    private fun isApostrophe(ch: Char): Boolean =
        ch == '\'' || ch == '\u2019' || ch == '\u2018' || ch == '\u02BC'

    private fun isWordCharacter(ch: Char): Boolean {
        if (Character.isLetterOrDigit(ch)) return true
        return when (Character.getType(ch)) {
            Character.NON_SPACING_MARK.toInt(),
            Character.COMBINING_SPACING_MARK.toInt(),
            Character.ENCLOSING_MARK.toInt(),
            -> true

            else -> false
        }
    }
}
