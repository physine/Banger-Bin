package org.schabi.newpipe.music.data.db

import androidx.room.TypeConverter
import org.schabi.newpipe.music.quality.PlaybackSource

/** Stores the small library enums as stable names in SQLite. */
class MusicTypeConverters {

    @TypeConverter
    fun playbackSourceToString(value: PlaybackSource): String = value.name

    @TypeConverter
    fun stringToPlaybackSource(value: String): PlaybackSource = PlaybackSource.valueOf(value)

    @TypeConverter
    fun artistRoleToString(value: ArtistRole): String = value.name

    @TypeConverter
    fun stringToArtistRole(value: String): ArtistRole = ArtistRole.valueOf(value)

    @TypeConverter
    fun genreSourceToString(value: GenreSource): String = value.name

    @TypeConverter
    fun stringToGenreSource(value: String): GenreSource = GenreSource.valueOf(value)

    @TypeConverter
    fun matchReasonToString(value: MatchReason): String = value.name

    @TypeConverter
    fun stringToMatchReason(value: String): MatchReason = MatchReason.valueOf(value)

    @TypeConverter
    fun duplicateStatusToString(value: DuplicateStatus): String = value.name

    @TypeConverter
    fun stringToDuplicateStatus(value: String): DuplicateStatus = DuplicateStatus.valueOf(value)

    @TypeConverter
    fun metadataSourceToString(value: MetadataSource?): String? = value?.name

    @TypeConverter
    fun stringToMetadataSource(value: String?): MetadataSource? =
        value?.let { MetadataSource.valueOf(it) }
}
