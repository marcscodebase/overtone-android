package com.musicplayer.core.database

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SqliteChunksTest {

    @Test
    fun `chunkedForSqlite splits large lists into safe bind batches`() {
        val ids = List(1_251) { "id-$it" }

        val chunks = ids.chunkedForSqlite()

        assertEquals(3, chunks.size)
        assertTrue(chunks.all { it.size <= SQLITE_IN_CHUNK_SIZE })
        assertEquals(listOf(500, 500, 251), chunks.map { it.size })
        assertEquals(ids, chunks.flatten())
    }

    @Test
    fun `deleteUnseenLocalIds deletes only stale ids in chunks`() = runTest {
        val localIds = List(1_200) { "local-$it" }
        val seenIds = localIds.take(100) + localIds.takeLast(100)
        val deleteBatches = mutableListOf<List<String>>()

        deleteUnseenLocalIds(
            localIds = localIds,
            seenIds = seenIds.toSet(),
            deleteIds = { batch -> deleteBatches += batch },
        )

        val seen = seenIds.toSet()
        val expectedStale = localIds.filterNot { it in seen }
        assertTrue(deleteBatches.all { it.size <= SQLITE_IN_CHUNK_SIZE })
        assertEquals(expectedStale, deleteBatches.flatten())
        assertTrue(deleteBatches.flatten().none { it in seen })
    }

    @Test
    fun `deleteUnseenLocalIds is a no-op when nothing is stale or local is empty`() = runTest {
        var deleteCalls = 0

        deleteUnseenLocalIds(
            localIds = emptyList(),
            seenIds = listOf("a"),
            deleteIds = { deleteCalls++ },
        )
        deleteUnseenLocalIds(
            localIds = listOf("a", "b"),
            seenIds = listOf("a", "b"),
            deleteIds = { deleteCalls++ },
        )

        assertEquals(0, deleteCalls)
    }
}
