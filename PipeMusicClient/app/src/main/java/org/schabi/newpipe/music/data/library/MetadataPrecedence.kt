package org.schabi.newpipe.music.data.library

import org.schabi.newpipe.music.data.db.MetadataSource

/** Result of choosing one metadata field while merging two logical tracks. */
data class MetadataChoice(
    val value: String?,
    val source: MetadataSource,
    val confidence: Float
)

/**
 * Pure precedence policy: MANUAL > DEEPSEEK > EMBEDDED > EXTRACTOR > FILENAME > ML_PREDICTED.
 * A missing value never wins over a present one; equal precedence keeps the surviving track's
 * value. Callers persist the returned provenance alongside the field.
 */
object MetadataPrecedence {

    fun defaultSource(isLocalFile: Boolean): MetadataSource =
        if (isLocalFile) MetadataSource.EMBEDDED else MetadataSource.EXTRACTOR

    fun choose(
        keepValue: String?,
        keepSource: MetadataSource,
        keepConfidence: Float,
        duplicateValue: String?,
        duplicateSource: MetadataSource,
        duplicateConfidence: Float
    ): MetadataChoice {
        val keepPresent = !keepValue.isNullOrBlank()
        val duplicatePresent = !duplicateValue.isNullOrBlank()
        return when {
            !duplicatePresent -> MetadataChoice(keepValue, keepSource, keepConfidence)
            !keepPresent -> MetadataChoice(duplicateValue, duplicateSource, duplicateConfidence)
            duplicateSource.precedence > keepSource.precedence ->
                MetadataChoice(duplicateValue, duplicateSource, duplicateConfidence)
            else -> MetadataChoice(keepValue, keepSource, keepConfidence)
        }
    }
}
