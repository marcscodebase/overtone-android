package com.musicplayer.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SearchHistoryCodecTest {

    @Test
    fun addInsertsNewestFirstAndMovesExistingEntryToTop() {
        val history = SearchHistoryCodec.add(listOf("Radiohead", "Portishead"), "Massive Attack")
        assertEquals(listOf("Massive Attack", "Radiohead", "Portishead"), history)

        val bumped = SearchHistoryCodec.add(history, "portishead")
        assertEquals(listOf("portishead", "Massive Attack", "Radiohead"), bumped)
    }

    @Test
    fun addTrimsQueriesAndIgnoresBlankOnes() {
        assertEquals(listOf("Björk"), SearchHistoryCodec.add(emptyList(), "  Björk  "))
        assertEquals(listOf("Björk"), SearchHistoryCodec.add(listOf("Björk"), "   "))
        assertEquals(listOf("Björk"), SearchHistoryCodec.add(listOf("Björk"), ""))
    }

    @Test
    fun addCapsHistoryAtMaximumEntries() {
        var history = emptyList<String>()
        repeat(SearchHistoryCodec.MAX_ENTRIES + 5) { index ->
            history = SearchHistoryCodec.add(history, "query $index")
        }

        assertEquals(SearchHistoryCodec.MAX_ENTRIES, history.size)
        assertEquals("query ${SearchHistoryCodec.MAX_ENTRIES + 4}", history.first())
        assertTrue("query 4" !in history)
    }

    @Test
    fun removeMatchesIgnoringCaseAndWhitespace() {
        val history = listOf("Autechre", "Boards of Canada")
        assertEquals(listOf("Boards of Canada"), SearchHistoryCodec.remove(history, "  autechre "))
        assertEquals(history, SearchHistoryCodec.remove(history, "unknown"))
    }

    @Test
    fun encodeDecodeRoundTripsAndDropsBlankOrDuplicateEntries() {
        val encoded = SearchHistoryCodec.encode(listOf("Aphex Twin", "Björk"))
        assertEquals(listOf("Aphex Twin", "Björk"), SearchHistoryCodec.decode(encoded))

        assertEquals(
            listOf("Aphex Twin", "Björk"),
            SearchHistoryCodec.decode("""[" Aphex Twin ", "", "Björk", "aphex twin"]"""),
        )
    }

    @Test
    fun decodeHandlesMissingOrCorruptValues() {
        assertEquals(emptyList<String>(), SearchHistoryCodec.decode(null))
        assertEquals(emptyList<String>(), SearchHistoryCodec.decode(""))
        assertEquals(emptyList<String>(), SearchHistoryCodec.decode("not-json"))
    }

    @Test
    fun encodedEntryWithNewlineSurvivesRoundTrip() {
        val encoded = SearchHistoryCodec.encode(listOf("sigur rós\nágaetis byrjun"))
        assertEquals(listOf("sigur rós\nágaetis byrjun"), SearchHistoryCodec.decode(encoded))
    }
}
