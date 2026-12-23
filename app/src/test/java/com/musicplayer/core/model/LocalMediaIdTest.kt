package com.musicplayer.core.model

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalMediaIdTest {

    @Test
    fun recognizesSyntheticLocalTrackIds() {
        assertTrue(LocalMediaId.isLocalTrackId("local:track:0123456789abcdef"))
        assertTrue(LocalMediaId.isLocalTrackId("LOCAL:TRACK:abc"))
    }

    @Test
    fun rejectsJellyfinIdsAndBlankValues() {
        assertFalse(LocalMediaId.isLocalTrackId("11111111-2222-3333-4444-555555555555"))
        assertFalse(LocalMediaId.isLocalTrackId("local:album:abc"))
        assertFalse(LocalMediaId.isLocalTrackId(""))
        assertFalse(LocalMediaId.isLocalTrackId(null))
    }
}
