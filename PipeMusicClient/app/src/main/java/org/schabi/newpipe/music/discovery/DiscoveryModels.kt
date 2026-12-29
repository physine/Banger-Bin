package org.schabi.newpipe.music.discovery

import java.util.Locale

/** Where a discovery idea came from. */
enum class DiscoverySource(val serviceId: Int? = null) {
    LOCAL(null),
    YOUTUBE(0),
    SOUNDCLOUD(1),
    BANDCAMP(4),
    DEEZER(null),
    LASTFM(null),
    DEEPSEEK(null)
}

/** Which Home row a candidate belongs to. */
enum class DiscoveryEntryType {
    DAILY_MIX,
    BECAUSE_YOU_PLAYED,
    FORGOTTEN_GEM,
    RADIO_SEED,
    FRESH
}

/** How a resolved candidate relates to the existing Room library. */
enum class DiscoveryOwnership {
    /** Not in the library yet: Play or Bin it. */
    UNIQUE,
    /** The exact same song is already in the library. */
    OWNED,
    /** A same-title/artist recording with different version tags exists; never auto-merged. */
    VARIANT
}

/** Inputs that shape one discovery refresh. */
data class DiscoverySeed(
    val trackId: Long? = null,
    val title: String? = null,
    val artist: String? = null,
    val genres: List<String> = emptyList(),
    val source: DiscoverySource? = null,
    val sourceUrl: String? = null,
    /** Optional natural-language/mood prompt; a listening-based prompt is used when null. */
    val moodPrompt: String? = null
)

/**
 * The single provider contract used by the discovery engine. Providers only return text ideas;
 * turning an idea into a playable/binnable extractor result happens in the resolver.
 */
interface DiscoveryProvider {
    suspend fun fetchCandidates(seed: DiscoverySeed): List<TrackCandidate>
}

/**
 * One raw discovery idea. [queryOrUrl] is either a direct URL from an extractor or a search query
 * for metadata-only providers. [queryOnly] marks planned search queries that are not real tracks.
 */
data class TrackCandidate(
    val title: String,
    val artist: String,
    val durationHintSec: Long? = null,
    val source: DiscoverySource,
    val queryOrUrl: String,
    val artworkUrl: String? = null,
    val reasonLabel: String,
    val confidence: Float,
    val type: DiscoveryEntryType = DiscoveryEntryType.FRESH,
    val mixTitle: String? = null,
    val localTrackId: Long? = null,
    val queryOnly: Boolean = false,
    val excludeVersionTags: List<String> = emptyList()
)

/** A concrete extractor result that can be played through the existing search-song path. */
data class DiscoverySong(
    val serviceId: Int,
    val url: String,
    val title: String,
    val artist: String,
    val durationMs: Long,
    val thumbnailUrl: String?
)

/** A resolved, displayable discovery item. */
data class DiscoveryEntry(
    val id: String,
    val title: String,
    val artist: String,
    val artworkUrl: String?,
    val durationHintSec: Long?,
    val source: DiscoverySource,
    val reasonLabel: String,
    val confidence: Float,
    val type: DiscoveryEntryType,
    val mixTitle: String? = null,
    val localTrackId: Long? = null,
    val resolvedSong: DiscoverySong? = null,
    val existingTrackId: Long? = null,
    val variantOfTrackId: Long? = null,
    val ownership: DiscoveryOwnership = DiscoveryOwnership.UNIQUE,
    val queryOrUrl: String = ""
)

data class DiscoveryMix(
    val id: String,
    val title: String,
    val subtitle: String,
    val artworkUrl: String? = null,
    val entries: List<DiscoveryEntry>
)

/** Everything Home needs to render the Discover section. */
data class DiscoveryFeed(
    val generatedAt: Long = 0,
    val dailyMixes: List<DiscoveryMix> = emptyList(),
    val becauseTitle: String? = null,
    val because: List<DiscoveryEntry> = emptyList(),
    val fresh: List<DiscoveryEntry> = emptyList(),
    val fromCache: Boolean = false
) {
    val isEmpty: Boolean
        get() = dailyMixes.isEmpty() && because.isEmpty() && fresh.isEmpty()
}

/** Applies the session Skip set and persistent hidden-artist set without touching stored data. */
fun DiscoveryFeed.filterHidden(
    hiddenArtists: Set<String>,
    skippedIds: Set<String> = emptySet()
): DiscoveryFeed {
    val hidden = hiddenArtists.map { it.lowercase(Locale.ROOT) }.toSet()
    fun List<DiscoveryEntry>.visible(): List<DiscoveryEntry> = filter { entry ->
        entry.id !in skippedIds && entry.artist.lowercase(Locale.ROOT) !in hidden
    }
    val mixes = dailyMixes.mapNotNull { mix ->
        val entries = mix.entries.visible()
        if (entries.isEmpty()) null else mix.copy(entries = entries)
    }
    val becauseEntries = because.visible()
    return copy(
        dailyMixes = mixes,
        becauseTitle = if (becauseEntries.isEmpty()) null else becauseTitle,
        because = becauseEntries,
        fresh = fresh.visible()
    )
}
