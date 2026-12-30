# Architecture

PipeMusic keeps the extraction and download engine of PipePipe and replaces the video-oriented
Android client with an audio-first Jetpack Compose application.

## Module overview

```text
PipeMusicClient          Android application, Compose UI, playback service, Room database
PipeMusicExtractor       Multi-platform extraction engine (Gradle composite build)
ffmpeg                   In-app FFmpeg integration, used when only a muxed stream is available
```

The upstream client code under `org.schabi.newpipe` is retained but no longer hosts the launcher
entry point. The music implementation lives in its own package:

```text
PipeMusicClient/app/src/main/java/org/schabi/newpipe/music/
├── data/        # Room database, DAOs, repository, preferences, locale, account manager
├── download/    # path templates, playlist/channel rules, app-private and SAF destinations
├── linked/      # remote playlist links, linked-playlist sync rules, periodic worker
├── local/       # in-place SAF scanning, metadata reading, folder tree, scan worker
├── playback/    # queue, player service, controller, UI state, local quality detection
├── quality/     # source/codec/bitrate model and source-priority resolver
├── stream/      # search, audio stream resolution, download worker
├── sync/        # GitHub playlist sync: format, three-way merge, engine, GitHub client
└── ui/          # Compose theme, screens, components, view model
```

The Phase 1 work packages, the pre-Phase 1 gap analysis and the migration notes are recorded in
[PHASE1_ARCHITECTURE.md](PHASE1_ARCHITECTURE.md) and [PHASE1_REPORT.md](PHASE1_REPORT.md).

## Dependency graph

```mermaid
flowchart LR
  UI[Compose UI and MusicViewModel] --> REPO[MusicRepository]
  UI --> CTRL[MusicPlayerController]
  REPO --> DB[(Room pipemusic.db v4)]
  REPO --> PREF[(SharedPreferences)]
  REPO --> IMPORT[LocalImportWorker]
  REPO --> DL[AudioDownloadWorker]
  IMPORT --> SCAN[FolderScanner and folder tree]
  CTRL --> SVC[MusicPlayerService]
  SVC --> EXO[ExoPlayer]
  SVC --> SESSION[MediaSession and notification]
  SVC --> QUAL[quality model and templates]
  DL --> EXT[PipeMusicExtractor]
  DL --> QUAL
  SVC --> EXT
  EXT --> NET[Supported services]
```

## Data layer

`MusicDatabase` is a standalone Room database (`pipemusic.db`, schema exported under
`PipeMusicClient/app/schemas/`) that is intentionally separate from the legacy NewPipe database.
This avoids migrations against upstream entities at the cost of a small amount of duplicated
metadata. It is currently at version 6; `MIGRATION_1_2` adds the in-place scan fields and the
local-folder table, `MIGRATION_2_3` adds the remote-playlist link fields, `MIGRATION_3_4`
separates physical `AudioFile` rows from logical tracks and backfills normalized artists, albums,
play statistics, metadata provenance and duplicate candidates, `MIGRATION_4_5` adds the
DeepSeek enrichment columns, the pending-work index and the `metadata_enrichment_cache` table,
and `MIGRATION_5_6` adds `command_history` with its timestamp index. No migration uses
destructive fallback.

Entities:

| Entity | Purpose |
| --- | --- |
| `Track` (`music_tracks`) | Logical song metadata, favourite/play/download compatibility mirrors, normalized `albumId`, `canonicalAudioFileId`, `metadataConfidence`, DeepSeek enrichment fields (`rawTitle`, `cleanTitle`, `primaryArtistName`, `uploaderOrLabel`, `year`, `versionTagsJson`, `metadataSource`, `enrichedAt`, `needsReview`, `needsEnrichment`) and timestamps. The legacy `id` column is the logical trackId |
| `MetadataEnrichmentCache` | Input-hash keyed DeepSeek result JSON with model name and creation time; prevents paying for the same input twice |
| `CommandHistory` (`command_history`) | Raw command text, transcript source, validated plan JSON, executed flag and timestamp for recent commands |
| `AudioFile` | Physical file on disk: URI/path, source, codec/bitrate/sample-rate/channels, lossless flag, SHA-256, acoustic fingerprint, duration, quality score, availability/quarantine flags |
| `Artist`, `TrackArtist` | Normalized artists and ordered PRIMARY/FEATURED many-to-many links |
| `Genre`, `TrackGenre` | Normalized genres with provenance and confidence |
| `Album` | Album metadata; a track points at one album through `Track.albumId` |
| `Playlist`, `PlaylistTrack` | Playlists and ordered cross-references. Membership only references Track IDs; deleting a membership never touches an AudioFile |
| `TrackStats` | Normalized playCount/lastPlayedAt/liked/skipCount; kept in sync with legacy writes by SQLite triggers |
| `DuplicateCandidate` | Potential duplicate pairs with similarity, match reason and status; retained as an audit row after a merge |
| `MetadataProvenance` | Per-track/per-field source and confidence (MANUAL > DEEPSEEK > EMBEDDED > EXTRACTOR > FILENAME > ML_PREDICTED) |
| `PlayHistory`, `SearchHistory`, `LocalFolder` | Existing history and SAF-root tables |

`MusicRepository` remains the compatibility entry point for the existing screens. The normalized
library repositories live in `music/data/library`: `TrackRepository` (insert logical tracks,
metadata sync, `mergeTracks`), `AudioFileRepository` (quality scoring and canonical file selection),
`PlaylistRepository` (idempotent cross-reference operations) and `LibraryQueryRepository` (sorted
song list, artist/genre grouping and detail queries). Its Room-invalidation flows drive the
Artists and Genres filters and their detail screens in `ui/screens/CollectionScreens.kt`.
`Track.canonicalAudioFileId` is the authoritative canonical file; the legacy playback columns
(`mediaUri`, `fileSize`, `mimeType`, `bitrateBps`) are mirrored from it while the current player
still reads them.

Local tracks keep their playlist/favourite/statistics row when a rescan marks the document missing;
a later rescan restores it. `MusicPreferences` is `SharedPreferences`-backed and stores theme, audio
quality, source priority/overrides, repeat mode, shuffle, download templates, download rules and
the last queue snapshot. Secrets use `MusicAccountManager` / `SecureTokenStore`, not preferences.

### DeepSeek metadata enrichment

The enrichment package (`music/enrichment`) owns a text-only DeepSeek client, a pure prompt
builder (the exact system prompt plus the canonical whitelists and output schema), a local noise
pre-filter, a cache-key builder, a strict response parser/validator and `DeepSeekTagWorker`.
`DeepSeekClient` posts chat-completions requests with the configured model at temperature 0.1 and
`response_format: json_object`; 429/5xx and network errors use exponential backoff, and coroutine
cancellation cancels the in-flight call. It never logs the API key.

`DeepSeekTagWorker` runs through WorkManager on Wi-Fi (periodic runs also prefer charging), finds
pending tracks with `needsEnrichment = 1` (excluding fully manual tracks), applies local skip
rules, reuses `MetadataEnrichmentCache` rows, batches up to 30 uncached records, validates the
response, and writes the track plus artist and genre cross-references in a Room transaction.
`TrackRepository.applyDeepSeekEnrichments` enforces field-level manual precedence, writes only
canonical whitelist genres/version tags, records field provenance, and re-opens any
version-mismatched duplicate candidate as PENDING. The worker respects cancellation and the
monthly token cap, leaving pending flags intact on offline/disabled/cap-stop runs.

The API key is encrypted with an Android Keystore AES-GCM key in `DeepSeekKeyStore` (the same
local-ciphertext model as the GitHub sync store), while model, cap, monthly usage and last error
live in `MusicPreferences`. `DeepSeekKeyValidator` performs a free `GET https://api.deepseek.com/models`
with the saved bearer key: 200 yields the model list, 401/403 marks the key invalid, and
network/server failures stay unverified. `DeepSeekModelCatalog` parses that list, keeps the current
model and merges fallback ids; the settings screen uses it for the read-only model dropdown and
shows checking/accepted/rejected/unverified feedback. `ui/screens/MetadataEnrichmentScreen.kt`
owns the screen and the "Enrich now" trigger; the pending count is observed from Room.

### Discovery

The discovery package (`music/discovery`) keeps the snapshot in private JSON files instead of a
Room table. `DiscoveryProvider.fetchCandidates(seed)` is implemented
by `LocalDiscoveryProvider` (offline Room queries for Daily Mixes, Because You Played, Forgotten
Gems and Radio Seed), `ExtractorDiscoveryProvider` (YouTube related/search, SoundCloud related/
chart, Bandcamp search through `MusicSearchRepository`), `FreeMetadataDiscoveryProvider` (Deezer
public endpoints plus optional Last.fm methods, paced requests and 12-hour response cache) and
`DeepSeekQueryPlanner` (strict JSON query planning, only with a saved key and under the monthly
cap, cached by input hash, recording usage in the shared token counter).

`DiscoveryResolver` turns candidates into concrete extractor songs, applies fuzzy title/artist/
duration scoring, checks version tags and compares against Room. It returns OWNED, VARIANT
(same title/artist, different version tags or duration outside ±5s) or UNIQUE entries; exact URL
identity wins so a download never duplicates the same remote source. `DiscoveryRepository`
orchestrates providers concurrently with timeouts, builds "Fresh for You", rebuilds local rows,
saves a private JSON snapshot and merges cached Fresh results when offline. Provider responses and
DeepSeek plans live under the private `files/discovery/` cache; hidden artists are stored in
`pipemusic_discovery` SharedPreferences (the optional Last.fm API key uses the separate encrypted
`LastFmKeyStore`), while Skip is session-only and cleared on refresh.

`DiscoveryRepository.refresh(forceRefresh)` rotates Fresh through the current/recent tracks and top
genres using a persisted refresh slot; manual refresh bypasses metadata and query-plan caches while
automatic refresh keeps them. `assemble` orders new UNIQUE/VARIANT entries ahead of already-owned
songs. `DiscoveryRefreshWorker` runs daily with unmetered-network and charging constraints. Home collects
`DiscoveryRepository.feed`/`refreshing` through `MusicViewModel`; the Discover block in
`ui/components/DiscoverySection.kt` is rendered inside the existing Home LazyColumn. Play and Bin
it call the same search-song, ensure-track and `PendingDownload`/download-template paths as Search;
Add to playlist reuses the existing sheet, Upgrade quality requests the existing owned track's
download, and Open source launches the resolved page URL. Version-tag extraction lives in
`DiscoveryMatching.kt` with unit tests for title/artist/duration matching, codec round-trips and
hidden-artist filtering.

### Command engine

The command package (`music/commands`) is a deterministic hybrid parser. `CommandLocalParser`
handles offline fast-path phrases (playback controls, volume/mute, sleep timer, shuffle/repeat,
play/search/queue, bin/delete, like, playlist/song CRUD wording, common playlist/mix requests,
library filters, tags and radio). Unmatched commands go to `CommandAiPlanner`, which sends only
the command text and minimal context (current title/artist, available source names, canonical
genre whitelist and the empty installed-plugin list) to the configured DeepSeek model and accepts
only allowlisted intents from the strict `CommandPlan` schema. The schema now includes dynamic
artist playlists, compound create-and-play (`playAfterCreate`), OPEN/RENAME/DELETE_PLAYLIST,
ADD/REMOVE playlist membership, ADD_TRACK, EDIT_TRACK and DELETE_TRACK. Plans are validated,
canonicalized and cached in the history row as JSON; only the existing DeepSeek key is used, and
the planner respects the monthly token cap and reports its usage.

`CommandViewModel` parses/prepares/executes on a cancelable coroutine, shows progress while
searching/resolving, and holds a preview for destructive or large actions. It also holds a
`Choose` state backed by `CommandCandidateChooser`: when local/extractor candidates share a
normalized title but have different artists, 2–3 options are offered and external candidates are
not inserted into Room until the user selects one. `CommandEngine` maps
plans to existing repositories and player controller calls: local matching checks version tags
before Room matches, extractor searches resolve external ideas, playlist/mix preparation builds
deduplicated `PreparedTrack` lists (remote candidates become Room tracks only on Confirm), and
scripted bin/download operations use the normal download worker and path templates. Version-tag
exclusion and exact requested-version matching prevent slowed/live/remix variants from being
auto-added. Playlists reference existing Track IDs only; Undo deletes the created playlist and
removes newly created remote rows. CRUD executors edit the same Room rows used by the library:
playlist rename/delete recreate/restore memberships on Undo, add/remove membership uses
`MusicRepository.addAllToPlaylist`/`removeFromPlaylist`, ADD_TRACK inserts through
`ensureStreamTrack`, and EDIT_TRACK updates title/artist/album/provenance, manual genres, version
tags and favorite with Undo restoring the prior track. CREATE_PLAYLIST with an artist resolves
that artist through the local library and then the extractor for any name; local library artist
names are also compared with a compact Levenshtein score so small voice-transcription errors can
resolve to the stored artist. `CommandArtistMatcher` prefers official/Topic uploaders, rejects
compilation/top-N/mix titles and long uploads, and only falls back to title-based matching when no
strict results exist. `playAfterCreate` starts the materialized playlist immediately after
creation and auto-open.
`MusicPlayerController.addToQueue` adds an `ACTION_ADD_QUEUE` service path for QUEUE commands;
`removeTracksFromQueue` powers bin/clear-queue queue cleanup.

The bottom sheet (`ui/components/CommandSheet.kt`) is reachable from Home/Library mic buttons and
the mini-player long-press. It owns speech UI and requests `RECORD_AUDIO`; `CommandVoiceRecognizer`
wraps Android SpeechRecognizer, forwards confidence, and leaves low-confidence/partial transcripts
in the text field with one short clarification instead of executing. Command settings (voice,
DeepSeek parser, destructive-confirm, clear history) live in the sheet; history is persisted in
`command_history` (schema v6, `MIGRATION_5_6`). FILTER_LIBRARY results are applied as a transient
Library filter via `CommandLibraryFilterMatcher` (lossless, missing genre, downloaded window,
artists not played, liked or text).

## Playback

- `MusicPlayerService` owns one ExoPlayer instance and one `MediaSessionCompat`. It handles audio
  focus, headset disconnection, the foreground notification, lock-screen controls, media buttons
  and the sleep timer. ExoPlayer's own focus handling is disabled; the service requests focus with
  `AUDIOFOCUS_GAIN` when playback starts, pauses on transient loss and transient duck requests, and
  resumes on `AUDIOFOCUS_GAIN` only when it was playing. A permanent `AUDIOFOCUS_LOSS` stays paused.
  `onTaskRemoved` stops playback and the manifest marks the service `stopWithTask`.
- `PlaybackQueue` is pure Kotlin logic holding the track list, current index, shuffle order and
  repeat mode. It is covered by unit tests.
- `MusicPlayerController` binds the service and exposes playback state as `StateFlow`. The
  playback position is throttled to roughly 500 ms so that the root layout does not recompose on
  every frame.
- The queue is persisted; after a service restart the queue is restored in a paused state.
- `AlbumCatalog` queries Deezer's public artist/album/track endpoints and caches results in memory.
  `CommandEngine` uses it for album title lists and track metadata; each track is still matched
  through the normal Room/extractor search path before `AudioDownloadWorker` queues it. The command
  sheet's `AlbumList` state holds tickable albums and calls `CommandViewModel.downloadAlbums` for
  the selected ones. `AlbumCatalog.artistProfile` also supplies the artist page opened from the full
  player (catalog albums/top songs); if the online lookup fails or has no releases, the player falls
  back to the existing local `ArtistDetailScreen` via `LibraryQueryRepository.artistIdByName`.
  `MusicApp` starts playback with the tapped top song as soon as that one is resolved, then
  resolves the following songs in order in the background and appends them via
  `MusicPlayerController.addToQueue`; a queue-identity guard stops stale appends after a new queue
  starts. Album cards
  on the artist page open `AlbumDetailScreen` with an `AlbumPageSource`: online albums fetch their
  track list from `AlbumCatalog.albumTracks`, while local albums use the new
  `LibraryQueryRepository.albumDetail` snapshot; local album tracks play directly from Room and
  online tracks follow the same immediate-first/background-append queueing path. Online song and
  album download buttons call `CommandEngine.downloadArtistTrack` / `downloadArtistAlbum`, which
  reuse the normal resolve/queue download pipeline. `MusicPlayerService` extracts the next queued
  remote track's stream info (`AudioStreamResolver.resolveInfo`) while the current track plays and
  rebuilds a fresh MediaSource when it advances, so skip/auto-advance avoids a fresh extraction;
  stale or failed prefetches fall back to the normal resolver.
- App volume is a persisted 0–1 preference applied to ExoPlayer's `player.volume` by the service,
  independent of `AudioManager`/system media volume. The service collects the preference flow so
  the full-player slider and voice `volume`/`mute` commands take effect immediately, and restores
  the saved gain whenever the service starts.
- Local playback goes through a URI (app-private file, in-place SAF document or a download saved in
  a user-picked tree). Local rows whose document is missing show an error instead of falling back
  to a remote URL. A local file that is no longer available is reported until its folder is
  rescanned.
- `PlayerUiState.audioQuality` carries the source, codec and bitrate of the audio actually selected
  for the current track. Remote value mirrors `AudioPlaybackResolver`'s filter/selection pipeline;
  local value is read from the document's MIME type with `MediaExtractor` and the stored bitrate.
  The full player renders it as a `source · codec · bitrate/lossless` badge.

## Search and streaming

`MusicSearchRepository` wraps the extractor search API. It maps only stream items to tracks,
supports pagination, debounces input and cancels the previous request when the service changes.
Pasted links are resolved with the service-by-URL lookup before extraction.

`AudioStreamResolver` selects the highest bitrate audio stream. When a service only offers a muxed
stream, the track is played as audio and, for downloads, the audio track is extracted with FFmpeg.
Expired URLs are re-resolved once, preserving the playback position. When bitrates are equal the
download choice prefers Opus over AAC over Vorbis/MP3, so a YouTube-only download takes Opus when
available.

The `quality` package is the source-priority skeleton: `PlaybackSource` defines the suggested
order (local, Bandcamp, SoundCloud, Deezer, YouTube, BiliBili, Niconico, PeerTube, media.ccc.de,
other) and `SourcePriorityResolver` is a pure selector over available `SourceCandidate`s with
lossless/bitrate/codec tie-breaks and per-track/per-playlist overrides. `MusicPreferences` stores
the user's order and override hooks. Playback currently describes the selected stream of the
track's own source; cross-source fan-out search is the next step and is documented in the Phase 1
report.

## Downloads and local library

Both are WorkManager foreground workers so they survive leaving the screen:

- `AudioDownloadWorker` re-resolves inside the worker and stages the finished bytes in an
  app-private `.staging/<trackId>` directory. It then commits without re-encoding either into
  `files/music` (using the configured audio template and per-playlist/channel rule) or into a
  user-picked SAF tree (`{source}/{artist}/{album}/{title}` by default). The selected stream suffix
  is preserved; FFmpeg is used only to extract/remux with `-c:a copy`. Status including final
  path/URI, size and bitrate is written to the `Track` row, so the UI observes Room.
- A playlist batch is one worker with a `track_ids` list, appended to the unique
  `pipemusic-download-batch` chain and processed sequentially. Per-song failures and cancels are
  recorded in Room and the batch continues. Each worker is tagged per track; on startup
  `reconcileActiveDownloads` turns rows whose WorkManager work no longer exists into retryable
  interrupted failures, and cancellation cleanup writes under `NonCancellable` so a stopped
  coroutine cannot leave a row stuck at “Downloading 0%”. Single-song downloads still use one
  per-track worker. Retry, cancel and duplicate suppression are handled by WorkManager + the row
  state. Before a batch is queued, `DownloadLengthFilter` (pure logic, unit-tested) and
  `DownloadLengthDialog` in the UI filter out songs longer than a chosen maximum; zero means no
  limit and unknown durations are kept. The filtered tracks/indices are passed to the existing
  queue functions, so no download rule or schema changes. Failed downloads are handled in bulk by
  `FailedDownloadsPanel` (downloads sheet and playlist detail). **Retry all** calls the same
  `AudioDownloadWorker.enqueueBatch` path with every retryable failed row. In the downloads sheet,
  **Delete all** calls `MusicRepository.clearFailedDownloads`, which resets only
  `downloadState`/progress/error for rows still in `DOWNLOAD_FAILED`; in a playlist, it removes the
  failed songs from that playlist through the existing `onRemoveTracks` path. Either way the track
  rows are kept in the library.
- `LocalImportWorker` scans a SAF tree with `FolderScanner` and indexes audio documents in place.
  Nothing is copied: the document URI is stored in `mediaUri`, metadata and embedded artwork are
  read through `MediaMetadataRetriever.setDataSource(context, uri)`, and only the artwork thumbnail
  is written to the app-private artwork directory. Tree roots live in `music_local_folders`.
  Rescans skip unchanged files by size/mtime, update changed metadata, convert old app-private
  copies to the in-place document, and mark files not seen in a complete scan as missing. Library
  shows the stored folder hierarchy (built by the pure `LocalFolderTree`) with per-root rescan and
  folder play actions.
- `deleteOwnedFile` still deletes only app-owned music/artwork paths. Rows for user-owned in-place
  local documents are forgotten without deleting the files; downloads written into a user-picked
  SAF tree are removed through the persisted tree grant.

Download templates (`download/DownloadPathTemplate`) support `{source}`, `{artist}`, `{album}`,
`{title}`, `{playlist}` and `{channel}`, sanitise every segment (illegal characters, reserved
Windows names, trailing dots, length, traversal), add ` (2)`, ` (3)` collision suffixes and fall
back to the default on an invalid stored template. `DownloadRuleResolver` applies playlist-id,
playlist-name and channel rules before the global audio template. Audio and video templates are
separate settings (video is reserved until video downloads exist). "Ask where to download" prompts
once per single download and once per batch/playlist; batch workers all receive the same tree URI
and playlist context.

## Linked remote playlists

Playlist links pasted into Search open the existing link sheet, which can play or download the
remote list or save it as a linked local playlist:

- `linked/PlaylistLinks` recognizes YouTube playlist identity by the `list` query parameter, so
  tracking/share URL variants resolve to one canonical key and URL. Other services fall back to
  the service ID plus normalized URL.
- `linked/LinkedPlaylistSyncer` pulls up to `PlaylistPaging.MAX_SONGS` songs (including later
  pages), creates/reuses stream rows with `ensureStreamTrack`, and writes the playlist through
  `MusicRepository.applyLinkedPlaylist` in one Room transaction.
- `linked/LinkedPlaylistMerge` is the pure rule set: remote songs are mirrored in remote order;
  manual entries are kept afterwards; a playlist follows the remote title until the user renames
  it locally. Existing songs keep their `addedAt`; removed remote entries are not deleted from
  the library, only from the playlist.
- Room v4 keeps `remoteKey` (unique), `remoteServiceId`, `remoteUrl`, `remoteName` and
  `lastSyncedAt` on `Playlist`, and `remoteManaged` on `PlaylistTrack`. `RoomSyncLocalStore` keeps
  `remoteManaged` while applying GitHub sync changes. Link metadata itself stays device-local and
  is not written to `pipemusic/library.json`.
- `LinkedPlaylistSyncWorker` is a network-constrained WorkManager periodic worker (12 hours),
  scheduled by `MusicMainActivity`. The detail screen's **Sync now** and the link sheet's save
  action use the same syncer. A failed, partial or empty remote fetch throws before the apply
  step, so the current local playlist is never cleared by an error.

## GitHub sync

Playlists and favourites of streamed songs can be synced through a repository of the user's own
(default `pipemusic-sync`, created private when missing). Everything lives in `music/sync`:

- `SyncCodec` reads and writes `pipemusic/library.json` (`format: pipemusic.library`,
  `version: 1`). A newer version or an unreadable file aborts the sync instead of being
  overwritten.
- `SyncMerger` is a pure three-way merge of the merge base (library after the last successful
  sync, kept in `files/sync/base.json`), the device library and the remote library: additions on
  either side are kept, removals on either side are applied, a change beats a deletion, and
  without a base nothing is deleted. Playlists created separately under the same name are paired.
- `LibrarySyncEngine` reads the remote file, merges, uploads with the file's blob sha as an
  optimistic lock (a `409` restarts the run with fresh data) and only then changes the device.
- `RoomSyncLocalStore` maps local playlist rows to sync uids (`files/sync/links.json`) and keeps
  local-file songs at their positions. `GitHubClient` uses the contents API (blob API for files
  over 1 MB). `SecureTokenStore` keeps the token AES-GCM encrypted with an Android Keystore key.
- `GitHubSyncManager` syncs on start, five seconds after playlist or favourite changes, when the
  app returns after ten minutes, and retries network failures with WorkManager.

Sync state and the token are excluded from Android backups. Unit tests cover the codec, merge,
engine and client (MockWebServer); `GitHubLiveSyncTest` runs against the real API when
`PIPEMUSIC_GITHUB_TEST_TOKEN` is set.

## UI layer

A single `MusicMainActivity` hosts the Compose tree. Navigation uses a sealed route with a back
stack and `BackHandler` instead of Navigation Compose. Screens: Home, Search, Library, Playlists,
Playlist detail, Profile, download-path settings, sync and theme settings, plus a persistent mini
player and a full-screen player overlay.

The shell is dark-first (new installs default to the dark mode; light/system remain selectable),
edge-to-edge and Spotify-inspired. Dark schemes use neutral nearly black surfaces (#121212) with
charcoal cards and white active navigation items; the selected theme preset still supplies accent
colours. The bottom navigation is a flat full-width bar without the previous active-icon pill, and
the mini-player is a full-width charcoal bar with a top progress line, artwork, title, artist,
play/pause and next; it is hidden under the full-screen player overlay.

- **Home** is a platform-pill row, a two-column quick-access grid (Liked Songs, Local files and up
  to six playlists) and Recently played / Recently added artwork rails. No app title or greeting.
  The Liked Songs tile opens the scrollable favourites page.
- **Search** uses a white rounded field. The empty state shows a Browse all grid of coloured
  service tiles, a Jump back in playlist rail and recent searches. Results show service pills.
- **Your Library** has download/search/Add header actions, filter pills, a hidden-until-toggled
  search field, a count/sort row and row-based song list with 4 dp artwork. Library statistics
  moved to Profile.
- **Playlists** is a row-based library list with Liked Songs pinned first, square covers, track
  counts and linked-playlist sync badges. Tapping the row opens `FavoritesScreen` (a scrollable
  list of liked songs with play all/shuffle/download all) while the row's play and shuffle icons
  remain direct playback actions. The favourites page shares `favoritesOpen` navigation state in
  `MusicApp` with a back handler and hides the bottom bar like playlist detail.
- `TileStyle` holds the brand-less gradient pairs used by quick-access and service tiles.

`MusicTheme` and `ColorSchemeFactory` provide nine preset seed colours (Emerald, Aurora, Sunset,
Forest, Ocean, Lavender, Rose, Amber, Graphite), a custom HSV picker, light/dark/system/AMOLED
modes, Android 12+ dynamic colour and optional artwork-based tinting. Colour schemes are cached
per seed and mode; `ThemeConfig` defaults to Emerald while stored user choices are kept. No Spotify
assets, logos, artwork or trademarks are used; the layout only follows generic dark-music-app
conventions.

## Entry point isolation

- The launcher intent filter belongs to `MusicMainActivity`.
- `MainActivity` is not exported and has no launcher category.
- `RouterActivity` intercepts `VIEW` and `SEND` intents, extracts the URL and forwards it to the
  music experience.
- The legacy video player service is never started, so it cannot compete for the media session.

## Logging and privacy

Logs use the tags `MusicPlayer`, `MusicSearch`, `MusicImport`, `MusicDownload` and `MusicSync`.
They record service IDs, track IDs and error types only. Cookies, tokens, signed stream URLs and
user file paths are never logged.
