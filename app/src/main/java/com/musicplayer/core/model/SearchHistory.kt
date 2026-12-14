package com.musicplayer.core.model

import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * Ordered, deduplicated list of recent search queries.
 *
 * Entries are stored newest-first and capped at [MAX_ENTRIES] so the history stays
 * small and quick to scan. Matching is case-insensitive, mirroring how users expect
 * "Radiohead" and "radiohead" to collapse into a single entry.
 */
object SearchHistoryCodec {
    const val MAX_ENTRIES = 10

    private val json = Json { ignoreUnknownKeys = true }

    fun encode(entries: List<String>): String? {
        if (entries.isEmpty()) return null
        return runCatching { json.encodeToString(entries) }.getOrNull()
    }

    fun decode(raw: String?): List<String> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching { json.decodeFromString<List<String>>(raw) }
            .getOrDefault(emptyList())
            .mapNotNull { entry -> entry.trim().takeIf { it.isNotEmpty() } }
            .distinctBy { it.lowercase() }
            .take(MAX_ENTRIES)
    }

    fun add(entries: List<String>, query: String): List<String> {
        val cleaned = query.trim()
        if (cleaned.isEmpty()) return entries
        return (listOf(cleaned) + entries.filterNot { it.equals(cleaned, ignoreCase = true) })
            .distinctBy { it.lowercase() }
            .take(MAX_ENTRIES)
    }

    fun remove(entries: List<String>, query: String): List<String> =
        entries.filterNot { it.equals(query.trim(), ignoreCase = true) }
}
