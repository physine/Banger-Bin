package org.schabi.newpipe.music.data.library

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VersionTagJsonTest {

    @Test
    fun `encodes and decodes canonical tags`() {
        val json = VersionTagJson.encode(listOf("Slowed", "Reverb"))
        assertEquals("[\"Slowed\",\"Reverb\"]", json)
        assertEquals(listOf("Slowed", "Reverb"), VersionTagJson.decode(json))
    }

    @Test
    fun `comparison ignores order casing and malformed json`() {
        assertTrue(
            VersionTagJson.same(
                VersionTagJson.encode(listOf("Slowed", "Reverb")),
                VersionTagJson.encode(listOf("reverb", "SLOWED"))
            )
        )
        assertFalse(
            VersionTagJson.same(
                VersionTagJson.encode(listOf("Slowed")),
                VersionTagJson.encode(emptyList())
            )
        )
        assertEquals(emptyList<String>(), VersionTagJson.decode("not-json"))
        assertEquals(emptySet<String>(), VersionTagJson.normalizedSet(null))
    }
}
