package org.schabi.newpipe.music

import org.junit.Assert.assertEquals
import org.junit.Test
import org.schabi.newpipe.music.data.db.MetadataSource
import org.schabi.newpipe.music.data.library.MetadataPrecedence

class MetadataPrecedenceTest {

    @Test
    fun manualOutranksAllDerivedSources() {
        val sources = listOf(
            MetadataSource.DEEPSEEK,
            MetadataSource.EMBEDDED,
            MetadataSource.EXTRACTOR,
            MetadataSource.FILENAME,
            MetadataSource.ML_PREDICTED
        )
        sources.forEach { source ->
            val choice = MetadataPrecedence.choose(
                keepValue = "keep",
                keepSource = source,
                keepConfidence = 0.9f,
                duplicateValue = "duplicate",
                duplicateSource = MetadataSource.MANUAL,
                duplicateConfidence = 0.5f
            )
            assertEquals("duplicate", choice.value)
            assertEquals(MetadataSource.MANUAL, choice.source)
        }
    }

    @Test
    fun declaredSourceOrderIsManualDeepSeekEmbeddedExtractorFilenameMl() {
        val order = listOf(
            MetadataSource.MANUAL,
            MetadataSource.DEEPSEEK,
            MetadataSource.EMBEDDED,
            MetadataSource.EXTRACTOR,
            MetadataSource.FILENAME,
            MetadataSource.ML_PREDICTED
        )
        for (index in 0 until order.lastIndex) {
            val better = MetadataPrecedence.choose(
                keepValue = "lower",
                keepSource = order[index + 1],
                keepConfidence = 1f,
                duplicateValue = "higher",
                duplicateSource = order[index],
                duplicateConfidence = 0.1f
            )
            assertEquals("higher", better.value)
        }
    }

    @Test
    fun missingValuesNeverWin() {
        val keepWins = MetadataPrecedence.choose(
            keepValue = "keep",
            keepSource = MetadataSource.ML_PREDICTED,
            keepConfidence = 0.2f,
            duplicateValue = null,
            duplicateSource = MetadataSource.MANUAL,
            duplicateConfidence = 1f
        )
        assertEquals("keep", keepWins.value)
        assertEquals(MetadataSource.ML_PREDICTED, keepWins.source)

        val duplicateWins = MetadataPrecedence.choose(
            keepValue = " ",
            keepSource = MetadataSource.MANUAL,
            keepConfidence = 1f,
            duplicateValue = "duplicate",
            duplicateSource = MetadataSource.FILENAME,
            duplicateConfidence = 0.4f
        )
        assertEquals("duplicate", duplicateWins.value)
        assertEquals(MetadataSource.FILENAME, duplicateWins.source)
    }

    @Test
    fun equalPrecedenceKeepsTheSurvivorValue() {
        val choice = MetadataPrecedence.choose(
            keepValue = "keep",
            keepSource = MetadataSource.EMBEDDED,
            keepConfidence = 0.8f,
            duplicateValue = "duplicate",
            duplicateSource = MetadataSource.EMBEDDED,
            duplicateConfidence = 0.8f
        )
        assertEquals("keep", choice.value)
        assertEquals(0.8f, choice.confidence, 0.0001f)
    }
}
