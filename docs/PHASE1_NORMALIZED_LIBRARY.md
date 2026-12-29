# Phase 1: Normalized library, audio files and dedupe core

This phase separates logical songs from physical files and adds the normalized metadata layer that
later duplicate detection and UI work will build on. The existing Compose screens are unchanged and
keep reading the compatibility columns on `music_tracks`.

## Schema (Room v4)

`MIGRATION_3_4` upgrades the existing database without destructive fallback.

| Table | Key fields |
| --- | --- |
| `music_tracks` | Adds `albumId`, `lyricsUri`, `canonicalAudioFileId`, `metadataConfidence`, `createdAt`, `updatedAt`. Existing `id` is the logical trackId. |
| `music_audio_files` | One physical file per row: `trackId` (FK, cascade), `uri`, `relativePath`, `source`, `codec`, `bitrateKbps`, `sampleRateHz`, `channels`, `fileSizeBytes`, `isLossless`, `sha256`, `acousticFingerprint`, `durationMs`, `qualityScore`, `lastVerifiedAt`, `isUnavailable`, `isQuarantined`, `mimeType` |
| `music_artists`, `music_track_artists` | Artists with unique `normalizedName`; ordered PRIMARY/FEATURED links |
| `music_genres`, `music_track_genres` | Genres with unique `normalizedName`; per-track source and confidence |
| `music_albums` | Album title, artist, year and artwork; `Track.albumId` points at it |
| `music_track_stats` | `trackId` PK/FK, playCount, lastPlayedAt, liked, skipCount |
| `music_metadata_provenance` | `trackId + fieldName` unique; source and confidence |
| `music_duplicate_candidates` | Pair, similarity score, match reason, status, createdAt |
| `music_playlists`, `music_playlist_tracks` | Adds playlist `coverUri`, `isSmart`, `rulesJson` and membership `addedBy` |

`PlaybackSource` (from `music/quality`) is reused for `AudioFile.source`. It contains the requested
LOCAL / YOUTUBE / SOUNDCLOUD / BANDCAMP / PEERTUBE values plus the other supported services and its
order is the source-priority order.

### Backfill

- Existing local and completed-download rows with a media URI get an `AudioFile` with a derived
  source, codec, bitrate, lossless flag, availability and quality score.
- The best available file is written to `Track.canonicalAudioFileId`.
- Artists, albums, `TrackAlbum` (via `albumId`), primary artist cross-references, track stats and
  title/artist/album provenance rows are backfilled with SQL `INSERT ... SELECT` statements.
- `createdAt`/`updatedAt` are initialized from `addedAt`.
- Triggers keep `music_track_stats` in sync with the legacy favourite/play/last-played columns; the
  same triggers are installed on fresh databases by `MusicDatabase.TRACK_STATS_CALLBACK`.

## Quality scoring and canonical file selection

`AudioQualityScorer` is pure Kotlin and covered by JVM tests. Source order is the primary key,
matching the supplied priority list (local lossless, local lossy, Bandcamp, SoundCloud, Deezer,
YouTube, then the remaining services). Within a source, lossless beats lossy, then higher bitrate;
file size, sample rate, channels and metadata richness break ties. `AudioFileRepository.pickBest`
ignores unavailable and quarantined files, recomputes scores, and `refreshCanonical` persists the
winner and mirrors its URI/codec/bitrate/size into the legacy track playback columns for the
current player.

## Repository APIs

All repositories live in `org.schabi.newpipe.music.data.library` and are exposed from `MusicGraph`
as `tracks`, `audioFiles`, `playlists` and `library`.

- `TrackRepository`: `insertTrack(track, audioFile)`, `ensureNormalizedMetadata`, `setProvenance`,
  `ensureArtist`, `ensureGenre`, `attachArtist`, `attachGenre`, `mergeTracks(keepTrackId,
  duplicateTrackId)`.
- `AudioFileRepository`: `addFile`, `listForTrack`, `pickCanonical`, `canonicalFor`,
  `refreshCanonical`, `syncLegacyFile`, `markUnavailable`, `markQuarantined`,
  `totalActiveBytes`, `totalQuarantinedBytes`.
- `PlaylistRepository`: `list`, `listWithCounts`, `create`, `rename`, `delete`, `entries`, `tracks`,
  `addTrack`, `addTracks`, `removeTrack`, `moveTrack`, `reorder`, `membershipCount`, `memberships`.
  Adds are idempotent, operations never copy files, and removal only deletes the cross-reference.
- `LibraryQueryRepository`: `listSongs(sort, descending, artistId, genreId)` for TITLE, ARTIST,
  ALBUM, GENRE, DATE_ADDED, DURATION, PLAY_COUNT and QUALITY; `songsByArtist`, `songsByGenre`,
  `groupByArtist`, `groupByGenre`, `artists`, `genres`, `artistDetail`, `genreDetail`.

### `mergeTracks(keepTrackId, duplicateTrackId)`

One Room transaction performs the safe merge:

1. Reassigns `PlaylistTrackCrossRef` rows, skipping playlists that already contain the survivor and
   preserving membership order, then reindexes affected playlists.
2. Moves play history rows.
3. Chooses each metadata field using `MANUAL > EMBEDDED > EXTRACTOR > FILENAME > ML_PREDICTED`
   (`MetadataPrecedence`), filling missing fields and writing provenance.
4. Unions artists and genres, promotes PRIMARY over FEATURED and keeps the stronger genre source.
5. Sums playCount and skipCount, ORs liked and takes the latest lastPlayedAt; the earliest
   createdAt survives.
6. Recomputes quality scores for all candidate files (including the duplicate's), chooses the best
   canonical file, quarantines every losing file and re-parents all files to the survivor.
7. Marks duplicate candidates as `MERGED` (the candidate row survives as audit history) and deletes
   the now-empty duplicate track row. Losing files are not hard-deleted; physical quarantine/cleanup
   is Phase 3+.

## Transitional compatibility

`MusicRepository` still serves the current screens, but new track creation, local imports, completed
downloads, merged songs, rescans, download clearing and metadata updates now also populate or update
the new normalized rows. `canonicalAudioFileId` is authoritative; legacy file fields on `Track` are
kept mirrored so playback and all existing UI continue to work without redesign.

`AudioFile.sampleRateHz` and `channels` remain nullable because existing local metadata does not
expose them; fingerprint/embedding columns are ready for Phase 2.

## Tests

JVM (`./gradlew :app:testDebugUnitTest`):

- `AudioQualityScorerTest` — FLAC over Opus 160, source/quality ordering, bitrate, size, sample-rate
  and metadata tie-breaks.
- `MetadataPrecedenceTest` — precedence chain, missing values and equal-precedence behaviour.
- `MetadataNormalizerTest` — name/title normalization, decoration stripping and lossless/codec
  format helpers.

Instrumented on the Pixel 7 (`connectedDebugAndroidTest`, run with the specific test classes):

- `MusicMigrationTest` — creates a v3 database, upgrades it with schema validation, and checks
  AudioFile backfill, canonical ids, artists/albums, stats, provenance and triggers.
- `Phase1RepositoryTest` — the same track in five playlists keeps one AudioFile and five
  cross-references; merging FLAC-over-Opus keeps playlists/stats, promotes FLAC, quarantines Opus and
  marks the candidate MERGED.

Result on the Pixel 7 after the final run: 166 JVM tests (0 failures, 7 skipped) and 3 instrumented
tests (0 failures). `:app:assembleDebug`, `:app:testDebugUnitTest`, `:app:lintDebug` and
`:app:compileDebugAndroidTestKotlin` all succeed. The repository does not configure ktlint or
checkstyle Gradle tasks; `lintDebug` is the available static check.
