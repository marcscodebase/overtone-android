package com.musicplayer

import org.junit.Assert.assertEquals
import org.junit.Test

class ProjectSetupTest {
    @Test
    fun applicationIdMatchesSpecification() {
        val expected = if (BuildConfig.DEBUG) "io.saier.overtone.debug" else "io.saier.overtone"
        assertEquals(expected, BuildConfig.APPLICATION_ID)
    }
}
