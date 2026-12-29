package org.schabi.newpipe.music.data.db

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MusicTypeConvertersTest {

    private val converters = MusicTypeConverters()

    @Test
    fun `nullable metadata source round trips without throwing`() {
        assertNull(converters.stringToMetadataSource(null))
        assertNull(converters.metadataSourceToString(null))
        assertEquals(MetadataSource.DEEPSEEK, converters.stringToMetadataSource("DEEPSEEK"))
        assertEquals("DEEPSEEK", converters.metadataSourceToString(MetadataSource.DEEPSEEK))
    }

    @Test
    fun `deepseek provenance and genre values round trip`() {
        assertEquals("MANUAL", converters.metadataSourceToString(MetadataSource.MANUAL))
        assertEquals(MetadataSource.MANUAL, converters.stringToMetadataSource("MANUAL"))
        assertEquals("DEEPSEEK", converters.genreSourceToString(GenreSource.DEEPSEEK))
        assertEquals(GenreSource.DEEPSEEK, converters.stringToGenreSource("DEEPSEEK"))
    }
}
