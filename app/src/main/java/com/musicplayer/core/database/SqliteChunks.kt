package com.musicplayer.core.database

/** Safe bind-parameter chunk size for SQLite `IN (...)` clauses. */
internal const val SQLITE_IN_CHUNK_SIZE = 500

internal fun <T> List<T>.chunkedForSqlite(): List<List<T>> = chunked(SQLITE_IN_CHUNK_SIZE)

/**
 * Deletes local-library IDs that are no longer present in [seenIds], chunking the calls to
 * [deleteIds] so SQLite never receives more than [SQLITE_IN_CHUNK_SIZE] bind parameters.
 */
internal suspend fun deleteUnseenLocalIds(
    localIds: List<String>,
    seenIds: Collection<String>,
    deleteIds: suspend (List<String>) -> Unit,
) {
    if (localIds.isEmpty()) return
    val seen = seenIds.toHashSet()
    localIds
        .asSequence()
        .filterNot { it in seen }
        .toList()
        .chunkedForSqlite()
        .forEach { chunk -> deleteIds(chunk) }
}
