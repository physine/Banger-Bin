package org.schabi.newpipe.music.discovery

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.supervisorScope
import org.schabi.newpipe.extractor.stream.StreamInfoItem
import org.schabi.newpipe.music.enrichment.DeepSeekPreFilter
import org.schabi.newpipe.music.stream.MusicSearchRepository

/**
 * Discovery ideas from the existing PipeMusic extractor services:
 * YouTube related/search, SoundCloud related/charts and Bandcamp tag/search.
 * Search is used only as a seed; actual playback/binning still goes through the normal
 * search-song/download pipeline.
 */
class ExtractorDiscoveryProvider(
    private val search: MusicSearchRepository
) : DiscoveryProvider {

    override suspend fun fetchCandidates(seed: DiscoverySeed): List<TrackCandidate> =
        supervisorScope {
            val jobs = ArrayList<Deferred<List<TrackCandidate>>>()
            val seedLabel = seed.artist?.takeIf { it.isNotBlank() }
                ?: seed.title?.takeIf { it.isNotBlank() }
                ?: "your listening"
            val cleanArtist = DeepSeekPreFilter.stripNoise(seed.artist.orEmpty()).trim()
            val cleanTitle = DeepSeekPreFilter.stripNoise(seed.title.orEmpty()).trim()
            val genre = seed.genres.firstOrNull { it.isNotBlank() }?.trim()
            val artistTitleQuery = listOf(cleanArtist, cleanTitle)
                .filter { it.isNotEmpty() }
                .joinToString(" ")
                .takeIf { it.isNotEmpty() }
                ?: genre?.let { "$it music" }

            val relatedSource = seed.source
            val relatedServiceId = relatedSource?.serviceId
            if (relatedSource != null && relatedServiceId != null) {
                val url = seed.sourceUrl?.takeIf { it.startsWith("http") }
                if (url != null) {
                    jobs += async {
                        safeItems {
                            search.related(relatedServiceId, url, limit = 6)
                        }.map { item ->
                            item.toCandidate(
                                source = relatedSource,
                                reason = "Related to $seedLabel",
                                confidence = 0.82f
                            )
                        }
                    }
                }
            }

            if (artistTitleQuery != null) {
                jobs += async {
                    safeItems {
                        search.search(SERVICE_YOUTUBE, artistTitleQuery).items
                    }.take(5).map { item ->
                        item.toCandidate(
                            source = DiscoverySource.YOUTUBE,
                            reason = "YouTube search · $artistTitleQuery",
                            confidence = 0.72f
                        )
                    }
                }
            }

            if (genre != null) {
                jobs += async {
                    safeItems {
                        search.search(SERVICE_YOUTUBE, "$genre mix").items
                    }.take(3).map { item ->
                        item.toCandidate(
                            source = DiscoverySource.YOUTUBE,
                            reason = "YouTube · $genre mix",
                            confidence = 0.64f
                        )
                    }
                }
            }

            jobs += async {
                safeItems {
                    search.kiosk(SERVICE_SOUNDCLOUD, SOUNDCLOUD_CHARTS_TOP, limit = 6)
                }.map { item ->
                    item.toCandidate(
                        source = DiscoverySource.SOUNDCLOUD,
                        reason = "SoundCloud Top 50",
                        confidence = 0.62f
                    )
                }
            }

            val bandcampQuery = genre ?: artistTitleQuery
            if (bandcampQuery != null) {
                jobs += async {
                    safeItems {
                        search.search(SERVICE_BANDCAMP, bandcampQuery).items
                    }.take(4).map { item ->
                        item.toCandidate(
                            source = DiscoverySource.BANDCAMP,
                            reason = "Bandcamp · $bandcampQuery",
                            confidence = 0.68f
                        )
                    }
                }
            }

            jobs.awaitAll()
                .flatten()
                .distinctBy { it.queryOrUrl.lowercase() }
        }

    private suspend fun safeItems(block: suspend () -> List<StreamInfoItem>): List<StreamInfoItem> =
        try {
            block()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            emptyList()
        }

    private fun StreamInfoItem.toCandidate(
        source: DiscoverySource,
        reason: String,
        confidence: Float
    ): TrackCandidate = TrackCandidate(
        title = name.orEmpty().trim().ifBlank { "Untitled" },
        artist = uploaderName.orEmpty().trim(),
        durationHintSec = duration.takeIf { it > 0 },
        source = source,
        queryOrUrl = url,
        artworkUrl = thumbnailUrl,
        reasonLabel = reason,
        confidence = confidence,
        type = DiscoveryEntryType.FRESH
    )

    private companion object {
        const val SERVICE_YOUTUBE = 0
        const val SERVICE_SOUNDCLOUD = 1
        const val SERVICE_BANDCAMP = 4
        const val SOUNDCLOUD_CHARTS_TOP = "https://soundcloud.com/charts/top"
    }
}
