package org.schabi.newpipe.music.data.library

import androidx.room.withTransaction
import org.schabi.newpipe.music.data.db.AlbumEntity
import org.schabi.newpipe.music.data.db.ArtistEntity
import org.schabi.newpipe.music.data.db.ArtistRole
import org.schabi.newpipe.music.data.db.AudioFileEntity
import org.schabi.newpipe.music.data.db.DOWNLOAD_COMPLETED
import org.schabi.newpipe.music.data.db.DuplicateStatus
import org.schabi.newpipe.music.data.db.GenreEntity
import org.schabi.newpipe.music.data.db.GenreSource
import org.schabi.newpipe.music.data.db.MetadataProvenanceEntity
import org.schabi.newpipe.music.data.db.MetadataSource
import org.schabi.newpipe.music.data.db.MusicDatabase
import org.schabi.newpipe.music.data.db.TRACK_TYPE_LOCAL
import org.schabi.newpipe.music.data.db.TRACK_TYPE_STREAM
import org.schabi.newpipe.music.data.db.TrackArtistEntity
import org.schabi.newpipe.music.data.db.TrackEntity
import org.schabi.newpipe.music.data.db.TrackGenreEntity
import org.schabi.newpipe.music.data.db.TrackStatsEntity
import org.schabi.newpipe.music.enrichment.DeepSeekTaxonomy
import java.util.Locale

/** Result summary for [TrackRepository.mergeTracks]. */
data class MergeTracksResult(
    val keptTrackId: Long,
    val mergedTrackId: Long,
    val canonicalAudioFileId: Long?,
    val movedPlaylistEntries: Int,
    val quarantinedAudioFiles: Int
)

/**
 * Owns logical tracks and their normalized metadata. Physical files are delegated to
 * [AudioFileRepository] and playlist memberships to [PlaylistRepository].
 */
class TrackRepository(private val db: MusicDatabase) {

    private val trackDao = db.trackDao()
    private val audioFileDao = db.audioFileDao()
    private val artistDao = db.artistDao()
    private val trackArtistDao = db.trackArtistDao()
    private val genreDao = db.genreDao()
    private val trackGenreDao = db.trackGenreDao()
    private val albumDao = db.albumDao()
    private val trackStatsDao = db.trackStatsDao()
    private val provenanceDao = db.metadataProvenanceDao()
    private val playlistDao = db.playlistDao()
    private val historyDao = db.historyDao()
    private val duplicateCandidateDao = db.duplicateCandidateDao()
    private val audioFiles = AudioFileRepository(db)

    suspend fun get(trackId: Long): TrackEntity? = trackDao.getById(trackId)

    /**
     * Inserts a logical track and creates its normalized metadata (artist/album links, stats and
     * provenance). Returns the new row id, or -1 when the track identity already exists.
     */
    suspend fun insertTrack(
        track: TrackEntity,
        audioFile: AudioFileEntity? = null,
        metadataSource: MetadataSource? = null
    ): Long = db.withTransaction {
        val now = System.currentTimeMillis()
        val createdAt = track.createdAt.takeIf { it > 0 } ?: now
        val queued = track.copy(
            createdAt = createdAt,
            updatedAt = now,
            rawTitle = track.rawTitle.ifBlank { track.title },
            needsEnrichment = track.needsEnrichment &&
                track.metadataSource != MetadataSource.MANUAL
        )
        val id = trackDao.insertIgnore(queued)
        if (id <= 0) {
            return@withTransaction id
        }
        val saved = queued.copy(id = id)
        ensureNormalizedMetadata(saved, metadataSource)
        if (audioFile != null) {
            audioFiles.addFile(audioFile.copy(trackId = id), refreshCanonical = true)
        }
        id
    }

    /**
     * Idempotently fills Artist/TrackArtist, Album, TrackStats and MetadataProvenance rows for a
     * track. Safe to call for rows inserted by older repository paths.
     */
    suspend fun ensureNormalizedMetadata(
        track: TrackEntity,
        metadataSource: MetadataSource? = null
    ): TrackEntity {
        val now = System.currentTimeMillis()
        val source = metadataSource ?: MetadataPrecedence.defaultSource(
            track.type == TRACK_TYPE_LOCAL
        )
        val confidence = confidenceFor(source)
        val artistId = ensureArtist(track.artist)
        val artistLinks = trackArtistDao.forTrack(track.id)
        artistLinks
            .filter { it.role == ArtistRole.PRIMARY && it.artistId != artistId }
            .forEach { stale -> trackArtistDao.delete(track.id, stale.artistId) }
        if (artistId != null) {
            val existingLink = artistLinks.firstOrNull { it.artistId == artistId }
            if (existingLink == null) {
                trackArtistDao.insert(
                    TrackArtistEntity(
                        trackId = track.id,
                        artistId = artistId,
                        role = ArtistRole.PRIMARY,
                        position = 0
                    )
                )
            } else if (existingLink.role != ArtistRole.PRIMARY || existingLink.position != 0) {
                trackArtistDao.update(
                    existingLink.copy(role = ArtistRole.PRIMARY, position = 0)
                )
            }
        }
        val albumId = if (track.album.isNotBlank()) {
            ensureAlbum(track.album, artistId, track.artworkUri)
        } else {
            null
        }
        val existingStats = trackStatsDao.get(track.id)
        trackStatsDao.upsert(
            TrackStatsEntity(
                trackId = track.id,
                playCount = track.playCount,
                lastPlayedAt = track.lastPlayedAt.takeIf { it > 0 },
                liked = track.isFavorite,
                skipCount = existingStats?.skipCount ?: 0
            )
        )
        ensureProvenance(track.id, FIELD_TITLE, source, confidence, now, track.title)
        ensureProvenance(track.id, FIELD_ARTIST, source, confidence, now, track.artist)
        ensureProvenance(track.id, FIELD_ALBUM, source, confidence, now, track.album)
        ensureProvenance(track.id, FIELD_ARTWORK, source, confidence, now, track.artworkUri)
        ensureProvenance(track.id, FIELD_LYRICS, source, confidence, now, track.lyricsUri)

        val updated = track.copy(
            albumId = albumId,
            rawTitle = track.rawTitle.ifBlank { track.title },
            metadataConfidence = if (track.metadataConfidence > 0f ||
                metadataSource == MetadataSource.DEEPSEEK
            ) {
                track.metadataConfidence
            } else {
                confidence
            },
            updatedAt = now
        )
        if (updated != track) {
            trackDao.update(updated)
        }
        return updated
    }

    suspend fun setProvenance(
        trackId: Long,
        fieldName: String,
        source: MetadataSource,
        confidence: Float,
        updatedAt: Long = System.currentTimeMillis()
    ) {
        val existing = provenanceDao.get(trackId, fieldName)
        provenanceDao.insert(
            MetadataProvenanceEntity(
                id = existing?.id ?: 0,
                trackId = trackId,
                fieldName = fieldName,
                source = source,
                confidence = confidence.coerceIn(0f, 1f),
                updatedAt = updatedAt
            )
        )
    }

    suspend fun ensureArtist(name: String): Long? {
        val clean = name.trim()
        if (clean.isEmpty()) {
            return null
        }
        val normalized = MetadataNormalizer.normalizeName(clean)
        val plain = clean.lowercase(Locale.ROOT)
        val existing = artistDao.findByNormalizedName(normalized)
            ?: artistDao.findByNormalizedName(plain)
        if (existing != null) {
            return existing.artistId
        }
        val inserted = artistDao.insertIgnore(
            ArtistEntity(name = clean, normalizedName = normalized)
        )
        return if (inserted > 0) inserted else artistDao.findByNormalizedName(normalized)?.artistId
    }

    suspend fun ensureGenre(name: String, colorHex: String? = null): Long? {
        val clean = name.trim()
        if (clean.isEmpty()) {
            return null
        }
        val normalized = MetadataNormalizer.normalizeName(clean)
        val plain = clean.lowercase(Locale.ROOT)
        val existing = genreDao.findByNormalizedName(normalized)
            ?: genreDao.findByNormalizedName(plain)
        if (existing != null) {
            return existing.genreId
        }
        val inserted = genreDao.insertIgnore(
            GenreEntity(name = clean, normalizedName = normalized, colorHex = colorHex)
        )
        return if (inserted > 0) inserted else genreDao.findByNormalizedName(normalized)?.genreId
    }

    suspend fun attachArtist(
        trackId: Long,
        artistName: String,
        role: ArtistRole = ArtistRole.PRIMARY,
        position: Int = 0
    ): Boolean {
        val artistId = ensureArtist(artistName) ?: return false
        val link = TrackArtistEntity(trackId, artistId, role, position)
        val existing = trackArtistDao.forTrack(trackId).firstOrNull { it.artistId == artistId }
        if (existing == null) {
            trackArtistDao.insert(link)
            return true
        }
        val promoted = promoteRole(existing, link)
        if (promoted != existing) {
            trackArtistDao.update(promoted)
            return true
        }
        return false
    }

    suspend fun attachGenre(
        trackId: Long,
        genreName: String,
        source: GenreSource = GenreSource.MANUAL,
        confidence: Float = 1f,
        colorHex: String? = null
    ): Boolean {
        val genreId = ensureGenre(genreName, colorHex) ?: return false
        val link = TrackGenreEntity(trackId, genreId, source, confidence.coerceIn(0f, 1f))
        val existing = trackGenreDao.forTrack(trackId).firstOrNull { it.genreId == genreId }
        if (existing == null) {
            trackGenreDao.insert(link)
            return true
        }
        if (genreBetter(link, existing)) {
            trackGenreDao.update(link)
            return true
        }
        return false
    }

    /**
     * Replaces the embedded genre tags of a local file. Manual genres always win: when the user
     * has tagged the song, a later rescan must not add or remove genres behind their back.
     */
    suspend fun replaceEmbeddedGenres(trackId: Long, names: List<String>) {
        db.withTransaction {
            val existing = trackGenreDao.forTrack(trackId)
            if (existing.any { it.source == GenreSource.MANUAL }) {
                return@withTransaction
            }
            if (trackDao.getById(trackId)?.metadataSource == MetadataSource.DEEPSEEK) {
                return@withTransaction
            }
            trackGenreDao.deleteForTrack(trackId)
            GenreNames.clean(names).forEach { name ->
                val genreId = ensureGenre(name) ?: return@forEach
                trackGenreDao.insert(
                    TrackGenreEntity(trackId, genreId, GenreSource.EMBEDDED, 0.8f)
                )
            }
        }
    }

    /**
     * Adds best-effort genre hints found in online service tags. Manual genres stay authoritative,
     * and an existing stronger source for the same genre is never downgraded.
     */
    suspend fun attachAutoGenres(
        trackId: Long,
        names: List<String>,
        source: GenreSource = GenreSource.EXTRACTOR,
        confidence: Float = 0.6f
    ) {
        db.withTransaction {
            if (trackGenreDao.forTrack(trackId).any { it.source == GenreSource.MANUAL }) {
                return@withTransaction
            }
            if (trackDao.getById(trackId)?.metadataSource == MetadataSource.DEEPSEEK) {
                return@withTransaction
            }
            GenreNames.clean(names).forEach { name ->
                attachGenre(trackId, name, source, confidence)
            }
        }
    }

    /** Replaces every genre on the track with the user's manual selection. */
    suspend fun setManualGenres(trackId: Long, names: List<String>) {
        db.withTransaction {
            trackGenreDao.deleteForTrack(trackId)
            GenreNames.clean(names).forEach { name ->
                val genreId = ensureGenre(name) ?: return@forEach
                trackGenreDao.insert(
                    TrackGenreEntity(trackId, genreId, GenreSource.MANUAL, 1f)
                )
            }
        }
    }

    /**
     * Folds [duplicateTrackId] into [keepTrackId] in one transaction:
     * playlists and history are reassigned, stats are merged, metadata follows
     * [MetadataPrecedence], and the better AudioFile becomes canonical while losing files are
     * quarantined (never hard-deleted here).
     */
    suspend fun mergeTracks(keepTrackId: Long, duplicateTrackId: Long): MergeTracksResult =
        db.withTransaction {
            require(keepTrackId != duplicateTrackId) { "Cannot merge a track into itself" }
            val keep = trackDao.getById(keepTrackId)
                ?: error("Keep track $keepTrackId does not exist")
            val duplicate = trackDao.getById(duplicateTrackId)
                ?: error("Duplicate track $duplicateTrackId does not exist")
            val now = System.currentTimeMillis()

            val movedPlaylistEntries = mergePlaylists(keepTrackId, duplicateTrackId, now)
            historyDao.reassignTrack(keepTrackId, duplicateTrackId)

            val keepProvenance = provenanceDao.forTrack(keepTrackId).associateBy { it.fieldName }
            val duplicateProvenance = provenanceDao.forTrack(duplicateTrackId)
                .associateBy { it.fieldName }
            val keepLocal = keep.type == TRACK_TYPE_LOCAL
            val duplicateLocal = duplicate.type == TRACK_TYPE_LOCAL
            val chosen = mutableMapOf<String, MetadataChoice>()

            fun choose(fieldName: String, keepValue: String?, duplicateValue: String?): String? {
                val keepRecord = keepProvenance[fieldName]
                val duplicateRecord = duplicateProvenance[fieldName]
                val keepSource = keepRecord?.source ?: MetadataPrecedence.defaultSource(keepLocal)
                val duplicateSource = duplicateRecord?.source
                    ?: MetadataPrecedence.defaultSource(duplicateLocal)
                val keepConfidence = keepRecord?.confidence ?: confidenceFor(keepSource)
                val duplicateConfidence = duplicateRecord?.confidence ?: confidenceFor(duplicateSource)
                val choice = MetadataPrecedence.choose(
                    keepValue = keepValue,
                    keepSource = keepSource,
                    keepConfidence = keepConfidence,
                    duplicateValue = duplicateValue,
                    duplicateSource = duplicateSource,
                    duplicateConfidence = duplicateConfidence
                )
                chosen[fieldName] = choice
                return choice.value?.takeIf { it.isNotBlank() }
            }

            val title = choose(FIELD_TITLE, keep.title, duplicate.title) ?: keep.title
            val artist = choose(FIELD_ARTIST, keep.artist, duplicate.artist) ?: keep.artist
            val album = choose(FIELD_ALBUM, keep.album, duplicate.album).orEmpty()
            val artworkUri = choose(FIELD_ARTWORK, keep.artworkUri, duplicate.artworkUri)
            val lyricsUri = choose(FIELD_LYRICS, keep.lyricsUri, duplicate.lyricsUri)
            val metadataConfidence = maxOf(keep.metadataConfidence, duplicate.metadataConfidence)

            val primaryArtistId = if (artist.isNotBlank()) ensureArtist(artist) else null
            val albumId = if (album.isNotBlank()) {
                ensureAlbum(album, primaryArtistId, artworkUri)
            } else {
                null
            }
            mergeArtistLinks(keepTrackId, duplicateTrackId, primaryArtistId)
            mergeGenreLinks(keepTrackId, duplicateTrackId)

            val keepStats = statsOf(keep)
            val duplicateStats = statsOf(duplicate)
            val mergedStats = TrackStatsEntity(
                trackId = keepTrackId,
                playCount = keepStats.playCount + duplicateStats.playCount,
                lastPlayedAt = maxOfNullable(keepStats.lastPlayedAt, duplicateStats.lastPlayedAt),
                liked = keepStats.liked || duplicateStats.liked,
                skipCount = keepStats.skipCount + duplicateStats.skipCount
            )

            val keepFiles = audioFileDao.getForTrack(keepTrackId)
            val duplicateFiles = audioFileDao.getForTrack(duplicateTrackId)
            duplicateFiles.forEach { file -> audioFileDao.update(file.copy(trackId = keepTrackId)) }
            val provisional = keep.copy(
                title = title,
                artist = artist,
                album = album,
                albumId = albumId,
                artworkUri = artworkUri,
                lyricsUri = lyricsUri,
                metadataConfidence = metadataConfidence
            )
            val allFiles = (keepFiles + duplicateFiles)
                .distinctBy { it.audioFileId }
                .map { file ->
                    val scored = file.copy(
                        trackId = keepTrackId,
                        qualityScore = audioFiles.qualityScore(file, provisional)
                    )
                    audioFileDao.update(scored)
                    scored
                }
            val canonical = audioFiles.pickBest(allFiles, provisional)
            var quarantined = 0
            allFiles.forEach { file ->
                val shouldQuarantine = file.audioFileId != canonical?.audioFileId
                if (shouldQuarantine) {
                    quarantined++
                }
                if (file.isQuarantined != shouldQuarantine) {
                    audioFileDao.setQuarantined(file.audioFileId, shouldQuarantine)
                }
            }

            val mergedCreatedAt = listOf(keep.createdAt, duplicate.createdAt)
                .filter { it > 0 }
                .minOrNull()
                ?: keep.addedAt
            val merged = provisional.copy(
                createdAt = mergedCreatedAt,
                updatedAt = now,
                playCount = mergedStats.playCount,
                lastPlayedAt = mergedStats.lastPlayedAt ?: 0L,
                isFavorite = mergedStats.liked,
                canonicalAudioFileId = canonical?.audioFileId,
                mediaUri = canonical?.uri ?: keep.mediaUri,
                fileSize = canonical?.fileSizeBytes ?: keep.fileSize,
                mimeType = canonical?.mimeType ?: keep.mimeType,
                bitrateBps = if (canonical != null) {
                    (canonical.bitrateKbps ?: 0).coerceAtLeast(0) * 1000
                } else {
                    keep.bitrateBps
                },
                downloadState = if (canonical != null && keep.type == TRACK_TYPE_STREAM) {
                    DOWNLOAD_COMPLETED
                } else {
                    keep.downloadState
                },
                isMissing = if (keep.type == TRACK_TYPE_LOCAL && canonical != null) {
                    false
                } else {
                    keep.isMissing
                }
            )
            trackDao.update(merged)

            // The legacy-mirror update triggers keep playCount/liked/lastPlayedAt in sync; the
            // explicit upsert adds the merged skipCount and works even when the callback was not
            // installed (for example in a database created by an older test builder).
            trackStatsDao.upsert(mergedStats)

            val values = mapOf(
                FIELD_TITLE to title,
                FIELD_ARTIST to artist,
                FIELD_ALBUM to album,
                FIELD_ARTWORK to artworkUri,
                FIELD_LYRICS to lyricsUri
            )
            chosen.forEach { (fieldName, choice) ->
                val value = values[fieldName]
                if (!value.isNullOrBlank()) {
                    setProvenance(keepTrackId, fieldName, choice.source, choice.confidence, now)
                }
            }
            duplicateProvenance.values
                .filter { it.fieldName !in chosen.keys }
                .forEach { record ->
                    val keepRecord = keepProvenance[record.fieldName]
                    if (keepRecord == null || record.source.precedence > keepRecord.source.precedence) {
                        setProvenance(
                            keepTrackId,
                            record.fieldName,
                            record.source,
                            record.confidence,
                            now
                        )
                    }
                }

            duplicateCandidateDao.markMergedForTrack(duplicateTrackId)
            trackDao.deleteByIds(listOf(duplicateTrackId))

            MergeTracksResult(
                keptTrackId = keepTrackId,
                mergedTrackId = duplicateTrackId,
                canonicalAudioFileId = canonical?.audioFileId,
                movedPlaylistEntries = movedPlaylistEntries,
                quarantinedAudioFiles = quarantined
            )
        }

    /**
     * Applies a batch of validated DeepSeek results in one Room transaction. Each track's fields,
     * provenance, artist credits, genres and duplicate-review flags change together. Fully manual
     * tracks and manually edited fields are left untouched.
     *
     * @return how many tracks were updated.
     */
    suspend fun applyDeepSeekEnrichments(
        enrichments: List<TrackEnrichment>,
        now: Long = System.currentTimeMillis()
    ): Int = db.withTransaction {
        var applied = 0
        enrichments.forEach { enrichment ->
            if (applyDeepSeekEnrichment(enrichment, now)) {
                applied++
            }
        }
        applied
    }

    private suspend fun applyDeepSeekEnrichment(
        enrichment: TrackEnrichment,
        now: Long
    ): Boolean {
        val track = trackDao.getById(enrichment.trackId) ?: return false
        if (track.metadataSource == MetadataSource.MANUAL) {
            return false
        }
        val manualTitle =
            provenanceDao.get(track.id, FIELD_TITLE)?.source == MetadataSource.MANUAL
        val manualArtist =
            provenanceDao.get(track.id, FIELD_ARTIST)?.source == MetadataSource.MANUAL
        val manualAlbum =
            provenanceDao.get(track.id, FIELD_ALBUM)?.source == MetadataSource.MANUAL
        val manualGenres =
            trackGenreDao.forTrack(track.id).any { it.source == GenreSource.MANUAL }

        val originalRawTitle = track.rawTitle.ifBlank { track.title }
        val cleanTitle = enrichment.cleanTitle.trim()
        val primaryArtist = enrichment.primaryArtist.trim()
        val applyTitle = !manualTitle && cleanTitle.isNotEmpty()
        val applyArtist = !manualArtist && primaryArtist.isNotEmpty()
        val applyAlbum = !manualAlbum && enrichment.album != null
        val album = enrichment.album?.trim()?.takeIf { it.isNotEmpty() }
        val updated = track.copy(
            rawTitle = originalRawTitle,
            cleanTitle = if (applyTitle) cleanTitle else track.cleanTitle,
            title = if (applyTitle) cleanTitle else track.title,
            primaryArtistName = if (applyArtist) primaryArtist else track.primaryArtistName,
            artist = if (applyArtist) primaryArtist else track.artist,
            uploaderOrLabel = enrichment.uploaderOrLabel?.trim()?.takeIf { it.isNotEmpty() }
                ?: track.uploaderOrLabel,
            album = if (applyAlbum && album != null) album else track.album,
            year = if (!manualAlbum && enrichment.year != null) {
                enrichment.year
            } else {
                track.year
            },
            versionTagsJson = VersionTagJson.encode(enrichment.versionTags),
            metadataSource = MetadataSource.DEEPSEEK,
            metadataConfidence = enrichment.confidence.coerceIn(0f, 1f),
            enrichedAt = now,
            needsReview = enrichment.needsReview,
            needsEnrichment = false,
            updatedAt = now
        )
        var saved = ensureNormalizedMetadata(updated, MetadataSource.DEEPSEEK)
        if (applyArtist) {
            replaceArtistCredits(track.id, primaryArtist, enrichment.featuredArtists)
        }
        if (!manualGenres) {
            replaceGenresWithDeepSeek(track.id, enrichment.genres, enrichment.confidence)
        }
        if (applyTitle) {
            setProvenance(
                track.id,
                FIELD_TITLE,
                MetadataSource.DEEPSEEK,
                enrichment.confidence,
                now
            )
        }
        if (applyArtist) {
            setProvenance(
                track.id,
                FIELD_ARTIST,
                MetadataSource.DEEPSEEK,
                enrichment.confidence,
                now
            )
        }
        if (applyAlbum) {
            setProvenance(
                track.id,
                FIELD_ALBUM,
                MetadataSource.DEEPSEEK,
                enrichment.confidence,
                now
            )
        }
        val versionMismatch = flagVersionMismatchCandidates(track.id, saved.versionTagsJson)
        if (versionMismatch) {
            saved = saved.copy(needsReview = true, updatedAt = now)
            trackDao.update(saved)
        }
        return true
    }

    private suspend fun replaceArtistCredits(
        trackId: Long,
        primaryArtist: String,
        featuredArtists: List<String>
    ) {
        val primaryId = ensureArtist(primaryArtist) ?: return
        trackArtistDao.deleteForTrack(trackId)
        trackArtistDao.insert(
            TrackArtistEntity(
                trackId = trackId,
                artistId = primaryId,
                role = ArtistRole.PRIMARY,
                position = 0
            )
        )
        val seen = hashSetOf(primaryId)
        var position = 1
        featuredArtists.forEach { name ->
            val artistId = ensureArtist(name) ?: return@forEach
            if (seen.add(artistId)) {
                trackArtistDao.insert(
                    TrackArtistEntity(
                        trackId = trackId,
                        artistId = artistId,
                        role = ArtistRole.FEATURED,
                        position = position++
                    )
                )
            }
        }
    }

    private suspend fun replaceGenresWithDeepSeek(
        trackId: Long,
        genres: List<String>,
        confidence: Float
    ) {
        val canonical = genres
            .mapNotNull { DeepSeekTaxonomy.canonicalGenre(it) }
            .distinct()
            .take(DeepSeekTaxonomy.MAX_GENRES)
            .ifEmpty { listOf(DeepSeekTaxonomy.UNCLASSIFIED) }
        trackGenreDao.deleteForTrack(trackId)
        canonical.forEach { name ->
            val genreId = ensureGenre(name) ?: return@forEach
            trackGenreDao.insert(
                TrackGenreEntity(
                    trackId = trackId,
                    genreId = genreId,
                    source = GenreSource.DEEPSEEK,
                    confidence = confidence.coerceIn(0f, 1f)
                )
            )
        }
    }

    /**
     * Re-opens version-mismatched duplicate candidates for review. Different version tags must
     * never be auto-merged; this method does not merge anything, it only marks PENDING.
     */
    private suspend fun flagVersionMismatchCandidates(
        trackId: Long,
        versionTagsJson: String
    ): Boolean {
        var mismatch = false
        duplicateCandidateDao.forTrack(trackId).forEach { candidate ->
            if (candidate.status == DuplicateStatus.MERGED) {
                return@forEach
            }
            val otherId = if (candidate.trackIdA == trackId) {
                candidate.trackIdB
            } else {
                candidate.trackIdA
            }
            val other = trackDao.getById(otherId) ?: return@forEach
            if (!VersionTagJson.same(versionTagsJson, other.versionTagsJson)) {
                mismatch = true
                if (candidate.status != DuplicateStatus.PENDING) {
                    duplicateCandidateDao.setStatus(candidate.id, DuplicateStatus.PENDING)
                }
            }
        }
        return mismatch
    }

    private suspend fun mergePlaylists(
        keepTrackId: Long,
        duplicateTrackId: Long,
        now: Long
    ): Int {
        var moved = 0
        val affected = linkedSetOf<Long>()
        val duplicateEntries = playlistDao.entriesForTrack(duplicateTrackId)
        duplicateEntries.forEach { entry ->
            val inserted = playlistDao.addTrack(entry.copy(trackId = keepTrackId))
            if (inserted > 0) {
                moved++
            }
            affected += entry.playlistId
        }
        duplicateEntries.forEach { entry ->
            playlistDao.removeTrack(entry.playlistId, duplicateTrackId)
        }
        affected.forEach { playlistId ->
            playlistDao.entries(playlistId).forEachIndexed { index, entry ->
                if (entry.position != index) {
                    playlistDao.setPosition(playlistId, entry.trackId, index)
                }
            }
            playlistDao.touch(playlistId, now)
        }
        return moved
    }

    private suspend fun mergeArtistLinks(
        keepTrackId: Long,
        duplicateTrackId: Long,
        primaryArtistId: Long?
    ) {
        val merged = trackArtistDao.forTrack(keepTrackId).associateBy { it.artistId }.toMutableMap()
        trackArtistDao.forTrack(duplicateTrackId).forEach { link ->
            val existing = merged[link.artistId]
            if (existing == null) {
                trackArtistDao.insert(link.copy(trackId = keepTrackId))
                merged[link.artistId] = link.copy(trackId = keepTrackId)
            } else {
                val promoted = promoteRole(existing, link)
                if (promoted != existing) {
                    trackArtistDao.update(promoted)
                    merged[link.artistId] = promoted
                }
            }
        }
        if (primaryArtistId != null) {
            val existing = merged[primaryArtistId]
            if (existing == null) {
                val link = TrackArtistEntity(
                    trackId = keepTrackId,
                    artistId = primaryArtistId,
                    role = ArtistRole.PRIMARY,
                    position = 0
                )
                trackArtistDao.insert(link)
                merged[primaryArtistId] = link
            } else if (existing.role != ArtistRole.PRIMARY) {
                val promoted = existing.copy(role = ArtistRole.PRIMARY, position = 0)
                trackArtistDao.update(promoted)
                merged[primaryArtistId] = promoted
            }
        }
    }

    private suspend fun mergeGenreLinks(keepTrackId: Long, duplicateTrackId: Long) {
        val merged = trackGenreDao.forTrack(keepTrackId).associateBy { it.genreId }.toMutableMap()
        trackGenreDao.forTrack(duplicateTrackId).forEach { link ->
            val existing = merged[link.genreId]
            if (existing == null) {
                trackGenreDao.insert(link.copy(trackId = keepTrackId))
                merged[link.genreId] = link.copy(trackId = keepTrackId)
            } else if (genreBetter(link, existing)) {
                val better = link.copy(trackId = keepTrackId)
                trackGenreDao.update(better)
                merged[link.genreId] = better
            }
        }
    }

    private suspend fun ensureAlbum(title: String, artistId: Long?, artworkUri: String?): Long {
        val clean = title.trim()
        albumDao.find(clean, artistId)?.let { return it.albumId }
        return albumDao.insert(
            AlbumEntity(title = clean, artistId = artistId, artworkUri = artworkUri)
        )
    }

    private suspend fun ensureProvenance(
        trackId: Long,
        fieldName: String,
        source: MetadataSource,
        confidence: Float,
        now: Long,
        value: String?
    ) {
        if (value.isNullOrBlank()) {
            return
        }
        if (provenanceDao.get(trackId, fieldName) == null) {
            setProvenance(trackId, fieldName, source, confidence, now)
        }
    }

    private suspend fun statsOf(track: TrackEntity): TrackStatsEntity {
        val stored = trackStatsDao.get(track.id)
        return if (stored == null) {
            TrackStatsEntity(
                trackId = track.id,
                playCount = track.playCount,
                lastPlayedAt = track.lastPlayedAt.takeIf { it > 0 },
                liked = track.isFavorite,
                skipCount = 0
            )
        } else {
            stored.copy(
                playCount = maxOf(stored.playCount, track.playCount),
                lastPlayedAt = maxOfNullable(
                    stored.lastPlayedAt,
                    track.lastPlayedAt.takeIf { it > 0 }
                ),
                liked = stored.liked || track.isFavorite
            )
        }
    }

    private fun promoteRole(
        incumbent: TrackArtistEntity,
        candidate: TrackArtistEntity
    ): TrackArtistEntity {
        if (incumbent.role == candidate.role) {
            return if (candidate.position < incumbent.position) {
                incumbent.copy(position = candidate.position)
            } else {
                incumbent
            }
        }
        return if (candidate.role == ArtistRole.PRIMARY) {
            incumbent.copy(role = ArtistRole.PRIMARY, position = minOf(incumbent.position, candidate.position))
        } else {
            incumbent
        }
    }

    private fun genreBetter(candidate: TrackGenreEntity, incumbent: TrackGenreEntity): Boolean {
        val candidateRank = genreSourceRank(candidate.source)
        val incumbentRank = genreSourceRank(incumbent.source)
        return candidateRank > incumbentRank ||
            (candidateRank == incumbentRank && candidate.confidence > incumbent.confidence)
    }

    private fun genreSourceRank(source: GenreSource): Int = when (source) {
        GenreSource.MANUAL -> 6
        GenreSource.DEEPSEEK -> 5
        GenreSource.EMBEDDED -> 4
        GenreSource.EXTRACTOR -> 3
        GenreSource.FILENAME -> 2
        GenreSource.ML_PREDICTED -> 1
    }

    private fun confidenceFor(source: MetadataSource): Float = when (source) {
        MetadataSource.MANUAL -> 1.0f
        MetadataSource.DEEPSEEK -> 0.85f
        MetadataSource.EMBEDDED -> 0.8f
        MetadataSource.EXTRACTOR -> 0.6f
        MetadataSource.FILENAME -> 0.4f
        MetadataSource.ML_PREDICTED -> 0.3f
    }

    private fun maxOfNullable(a: Long?, b: Long?): Long? {
        val left = a ?: 0L
        val right = b ?: 0L
        val max = maxOf(left, right)
        return if (max > 0L) max else null
    }

    companion object {
        const val FIELD_TITLE = "title"
        const val FIELD_ARTIST = "artist"
        const val FIELD_ALBUM = "album"
        const val FIELD_ARTWORK = "artworkUri"
        const val FIELD_LYRICS = "lyricsUri"
    }
}
