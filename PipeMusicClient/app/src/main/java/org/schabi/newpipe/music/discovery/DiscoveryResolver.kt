package org.schabi.newpipe.music.discovery

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import org.schabi.newpipe.extractor.stream.StreamInfoItem
import org.schabi.newpipe.music.data.db.MusicDatabase
import org.schabi.newpipe.music.data.db.TrackEntity
import org.schabi.newpipe.music.stream.MusicSearchRepository

/**
 * Turns raw candidates into concrete extractor results and applies the dedupe guard:
 * normalize -> fuzzy title/artist/duration score -> version-tag comparison -> Room match.
 */
class DiscoveryResolver(
    private val db: MusicDatabase,
    private val search: MusicSearchRepository
) {

    /**
     * @param candidates candidates that are not local-library entries.
     * @return resolved entries; candidates that cannot be matched to an extractor result are dropped.
     */
    suspend fun resolve(candidates: List<TrackCandidate>): List<DiscoveryEntry> {
        if (candidates.isEmpty()) {
            return emptyList()
        }
        val library = db.trackDao().getAll()
        val searchPermits = Semaphore(MAX_PARALLEL_SEARCHES)
        return coroutineScope {
            candidates.map { candidate ->
                async {
                    val needsSearch = !candidate.queryOnly &&
                        !(userUrl(candidate.queryOrUrl) && candidate.source.serviceId != null)
                    if (needsSearch) {
                        searchPermits.withPermit { resolveOne(candidate, library) }
                    } else {
                        resolveOne(candidate, library)
                    }
                }
            }.awaitAll()
                .filterNotNull()
                .distinctBy { it.id }
        }
    }

    private suspend fun resolveOne(
        candidate: TrackCandidate,
        library: List<TrackEntity>
    ): DiscoveryEntry? {
        if (candidate.queryOnly) {
            val excluded = DiscoveryVersionTags.normalize(candidate.excludeVersionTags)
            val item = searchCandidates(candidate.queryOrUrl).firstOrNull { item ->
                val tags = DiscoveryVersionTags.extract(item.name)
                tags.none { it in excluded }
            } ?: return null
            val resolved = item.toSong(0)
            return finish(candidate, resolved, library, queryOnly = true)
        }

        val sourceServiceId = candidate.source.serviceId
        if (userUrl(candidate.queryOrUrl) && sourceServiceId != null) {
            val resolved = DiscoverySong(
                serviceId = sourceServiceId,
                url = candidate.queryOrUrl.trim(),
                title = candidate.title.trim().ifBlank { "Untitled" },
                artist = candidate.artist.trim(),
                durationMs = (candidate.durationHintSec ?: 0L).coerceAtLeast(0L) * 1000L,
                thumbnailUrl = candidate.artworkUrl
            )
            return finish(candidate, resolved, library, queryOnly = false)
        }

        val query = candidate.queryOrUrl.trim().ifBlank {
            listOf(candidate.artist, candidate.title).filter { it.isNotBlank() }.joinToString(" ")
        }
        if (query.isBlank()) {
            return null
        }
        val candidateTags = DiscoveryVersionTags.extract(candidate.title)
        val best = searchCandidates(query)
            .mapNotNull { item ->
                val resultTags = DiscoveryVersionTags.extract(item.name)
                if (!DiscoveryVersionTags.same(candidateTags, resultTags)) {
                    return@mapNotNull null
                }
                val resultArtist = item.uploaderName.orEmpty()
                val resultTitle = item.name.orEmpty()
                val resultDuration = item.duration.takeIf { it > 0 }
                if (!DiscoveryMatch.artistCompatible(
                        candidate.artist,
                        resultArtist,
                        resultTitle
                    ) ||
                    !DiscoveryMatch.durationCompatible(candidate.durationHintSec, resultDuration)
                ) {
                    return@mapNotNull null
                }
                val score = DiscoveryMatch.score(
                    candidateTitle = candidate.title,
                    candidateArtist = candidate.artist,
                    candidateDurationSec = candidate.durationHintSec,
                    resultTitle = item.name.orEmpty(),
                    resultArtist = item.uploaderName.orEmpty(),
                    resultDurationSec = item.duration.takeIf { it > 0 }
                )
                if (score < DiscoveryMatch.RESOLVE_THRESHOLD) null else item to score
            }
            .maxByOrNull { it.second }
            ?.first
            ?: return null
        val resolved = best.toSong(0)
        return finish(candidate, resolved, library, queryOnly = false)
    }

    private fun finish(
        candidate: TrackCandidate,
        resolved: DiscoverySong,
        library: List<TrackEntity>,
        queryOnly: Boolean
    ): DiscoveryEntry? {
        val resolvedArtist = resolved.artist.trim()
        val resolvedTitle = resolved.title.trim()
        if (resolved.url.isBlank() || resolvedTitle.isBlank()) {
            return null
        }
        val resolvedDurationSec = resolved.durationMs.takeIf { it > 0 }?.div(1000)
        val candidateTags = DiscoveryVersionTags.normalize(
            if (queryOnly) {
                DiscoveryVersionTags.extract(resolvedTitle)
            } else {
                DiscoveryVersionTags.extract(candidate.title) + DiscoveryVersionTags.extract(resolvedTitle)
            }
        )
        val urlMatch = library.firstOrNull { track ->
            track.remoteUrl == resolved.url && track.serviceId == resolved.serviceId
        }
        var ownership = DiscoveryOwnership.UNIQUE
        var existingTrackId: Long? = null
        var variantOfTrackId: Long? = null
        if (urlMatch != null) {
            ownership = DiscoveryOwnership.OWNED
            existingTrackId = urlMatch.id
        } else {
            val matches = library.mapNotNull { track ->
                val existingArtist = track.primaryArtistName ?: track.artist
                val trackDuration = track.durationMs.takeIf { it > 0 }?.div(1000)
                // Artist evidence can come from either direction: "Artist - Song" in the result
                // title still proves the library's Drake is involved even when the uploader is a
                // label channel.
                val resolvedArtistMatches =
                    DiscoveryMatch.artistCompatible(resolvedArtist, existingArtist, track.title) ||
                        DiscoveryMatch.artistCompatible(existingArtist, resolvedArtist, resolvedTitle)
                val metadataArtistMatches = !queryOnly && candidate.artist.isNotBlank() &&
                    (DiscoveryMatch.artistCompatible(
                        candidate.artist,
                        existingArtist,
                        track.title
                    ) || DiscoveryMatch.artistCompatible(
                        existingArtist,
                        candidate.artist,
                        candidate.title
                    ))
                if (!resolvedArtistMatches && !metadataArtistMatches) {
                    return@mapNotNull null
                }
                val direct = DiscoveryMatch.score(
                    candidateTitle = resolvedTitle,
                    candidateArtist = resolvedArtist,
                    candidateDurationSec = resolvedDurationSec,
                    resultTitle = track.title,
                    resultArtist = existingArtist,
                    resultDurationSec = trackDuration
                )
                val metadata = if (!queryOnly && candidate.artist.isNotBlank()) {
                    DiscoveryMatch.score(
                        candidateTitle = candidate.title,
                        candidateArtist = candidate.artist,
                        candidateDurationSec = candidate.durationHintSec,
                        resultTitle = track.title,
                        resultArtist = existingArtist,
                        resultDurationSec = trackDuration
                    )
                } else {
                    0.0
                }
                val score = maxOf(direct, metadata)
                if (score < DiscoveryMatch.LIBRARY_THRESHOLD) {
                    null
                } else {
                    track to score
                }
            }
            if (matches.isNotEmpty()) {
                val sameVersion = matches.firstOrNull { (track, _) ->
                    val trackDuration = track.durationMs.takeIf { it > 0 }?.div(1000)
                    DiscoveryVersionTags.same(
                        DiscoveryVersionTags.fromTrack(track),
                        candidateTags
                    ) && (
                        DiscoveryMatch.durationCompatible(resolvedDurationSec, trackDuration) ||
                            (!queryOnly &&
                                DiscoveryMatch.durationCompatible(
                                    candidate.durationHintSec,
                                    trackDuration
                                ))
                        )
                }
                if (sameVersion != null) {
                    ownership = DiscoveryOwnership.OWNED
                    existingTrackId = sameVersion.first.id
                } else {
                    ownership = DiscoveryOwnership.VARIANT
                    variantOfTrackId = matches.maxByOrNull { it.second }?.first?.id
                }
            }
        }
        val displayArtist = candidate.artist.trim().ifBlank { resolvedArtist }
        val id = "remote:${resolved.serviceId}:${resolved.url}"
        return DiscoveryEntry(
            id = id,
            title = resolvedTitle,
            artist = displayArtist,
            artworkUrl = resolved.thumbnailUrl ?: candidate.artworkUrl,
            durationHintSec = resolvedDurationSec ?: candidate.durationHintSec,
            source = candidate.source,
            reasonLabel = candidate.reasonLabel,
            confidence = candidate.confidence,
            type = DiscoveryEntryType.FRESH,
            resolvedSong = resolved,
            existingTrackId = existingTrackId,
            variantOfTrackId = variantOfTrackId,
            ownership = ownership,
            queryOrUrl = candidate.queryOrUrl
        )
    }

    private suspend fun searchCandidates(query: String): List<StreamInfoItem> =
        try {
            search.search(0, query).items.take(10)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            emptyList()
        }

    private fun StreamInfoItem.toSong(serviceId: Int): DiscoverySong = DiscoverySong(
        serviceId = serviceId,
        url = url,
        title = name.orEmpty().trim().ifBlank { "Untitled" },
        artist = uploaderName.orEmpty().trim(),
        durationMs = if (duration > 0) duration * 1000 else 0L,
        thumbnailUrl = thumbnailUrl
    )

    private fun userUrl(value: String): Boolean =
        value.trim().startsWith("http://") || value.trim().startsWith("https://")

    private companion object {
        const val MAX_PARALLEL_SEARCHES = 3
    }
}
