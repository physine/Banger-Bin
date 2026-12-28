# Phase 1 architecture map

This document maps the existing PipeMusic client as found before Phase 1, identifies the gaps
against the Phase 1 goals, and records where each Phase 1 change belongs. It is a working map,
not a replacement for [ARCHITECTURE.md](ARCHITECTURE.md).

PipeMusic is a personal, non-distributed fork of PipePipe (which is based on NewPipe) and stays
under GPL-3.0. No brand assets, trademarks, DRM bypasses or closed-source SDKs are introduced.

## 1. Repository layout

```text
PipeMusic/
├── PipeMusicClient/                  Android application (:app, :ffmpeg)
│   ├── app/src/main/java/org/schabi/newpipe/music/
│   │   ├── MusicGraph.kt             manual dependency container
│   │   ├── data/
│   │   │   ├── MusicRepository.kt    library / playlist / history reads and writes
│   │   │   ├── MusicPreferences.kt   SharedPreferences-backed UI and playback options
│   │   │   └── db/                   MusicDatabase (pipemusic.db), entities, DAOs
│   │   ├── local/                    SAF scanner, metadata reader, local import worker
│   │   ├── playback/                 queue, ExoPlayer service, controller, UI state
│   │   ├── stream/                   search, stream resolution, download workers
│   │   ├── sync/                     GitHub library sync
│   │   ├── update/                   release checker
│   │   └── ui/                       Compose theme, shell, screens, components, view model
│   ├── app/src/test/java/...         JVM tests for pure logic
│   ├── app/schemas/                  Room exported schemas (after Phase 1)
│   └── ffmpeg/                       prebuilt FFmpeg kit wrapper
├── PipeMusicExtractor/               extraction engine, consumed as a Gradle composite build
├── docs/                             architecture, build, release and feature documentation
└── fastlane/                         store metadata (upstream compatibility)
```

The legacy `org.schabi.newpipe` NewPipe/PipePipe client is retained for the extractor helpers and
media playback plumbing, but the launcher entry point and all new music work live in
`org.schabi.newpipe.music`.

## 2. Runtime dependency graph

```mermaid
flowchart LR
  Shell[MusicMainActivity / MusicApp / screens] --> VM[MusicViewModel]
  Shell --> Ctrl[MusicPlayerController]
  VM --> Repo[MusicRepository]
  VM --> Search[MusicSearchRepository]
  VM --> WM[WorkManager]
  Repo --> DB[(Room pipemusic.db)]
  Repo --> Prefs[MusicPreferences]
  WM --> Import[LocalImportWorker]
  WM --> Download[AudioDownloadWorker]
  WM --> Merge[PartsMergeWorker]
  Import --> Scanner[FolderScanner]
  Import --> Meta[AudioMetadataReader]
  Import --> Repo
  Download --> Resolver[AudioStreamResolver]
  Download --> Repo
  Merge --> Resolver
  Ctrl --> Svc[MusicPlayerService]
  Svc --> Exo[ExoPlayer]
  Svc --> Resolver
  Svc --> Repo
  Svc --> Prefs
  Resolver --> Extractor[PipeMusicExtractor]
  Search --> Extractor
```

`MusicGraph` initialises one `MusicDatabase`, `MusicRepository`, `MusicPreferences`,
`MusicSearchRepository`, `MusicAccountManager` and `GitHubSyncManager` per process.

## 3. Where each Phase 1 concern lives today

| Concern | Current location | Current behaviour | Phase 1 gap |
| --- | --- | --- | --- |
| App shell / navigation | `ui/MusicMainActivity.kt`, `ui/MusicApp.kt`, `ui/components/BottomNav.kt` | Single activity, Compose root, manual tab + detail state and `BackHandler`; floating pill bottom bar with Discover, Search, Library, Playlists, Me; mini-player above it; full player is an overlay | Tabs and transitions are functional but need a more consistent dark, Spotify-inspired hierarchy and an obvious persistent mini-player. |
| Home | `ui/screens/HomeScreen.kt` | Greeting, search entry, hero card, source chips, recently played, recently added | Keep local reco simple; improve visual hierarchy and quality/source affordances. |
| Library | `ui/screens/LibraryScreen.kt` | Flat list with filter chips (All/Local/Downloaded/Recent/Favorites), search, sort, bulk selection | No folder tree, no scanned-root management, no missing-file state. |
| Playlists | `ui/screens/PlaylistsScreen.kt`, `PlaylistDetailScreen.kt` | CRUD playlists, favourites, sort, multi-select, add songs, reorder | No batch download action from a user playlist yet. |
| Settings | `ui/screens/ProfileScreen.kt`, `ui/theme/ThemeSettingsSheet.kt` | Theme, language, download quality, sleep timer, history, accounts, sync, updates | No path templates, source priority, or "ask where to download". |
| Data model | `data/db/Entities.kt`, `MusicDatabase.kt`, `MusicDaos.kt` | `Track`, `Playlist`, `PlaylistTrack`, `PlayHistory`, `SearchHistory`; DB version 1 | No folder/root/missing/bitrate fields, no local folder roots table, no download rules. |
| Repository | `data/MusicRepository.kt` | One entry point for tracks/playlists/history; deletes only app-owned files | Assumes local audio is an app-private absolute path; cannot play a content URI or report missing tracks. |
| Preferences | `data/MusicPreferences.kt` | Theme, language, quality, preferred service, queue snapshot, grouping, update checks | No source priority/override, no path templates, no "ask where". |
| Local scanning | `local/FolderScanner.kt`, `AudioMetadataReader.kt`, `LocalImportWorker.kt` | SAF tree walk, copies every audio file into `files/music`, reads metadata from copied file, de-dupes by source URI, stores absolute path | Violates the in-place requirement; no incremental metadata refresh, no missing-file handling, no rescan roots, no folder path. |
| Playback quality | `stream/AudioStreamResolver.kt`, `playback/MusicPlayerService.kt`, `playback/PlayerUiState.kt` | Resolver returns an ExoPlayer `MediaSource`; UI state carries no selected codec/bitrate/source | No quality badge and no priority resolver. |
| Downloads | `stream/AudioDownloadWorker.kt`, `ui/components/DownloadsSheet.kt` | Single `files/music` directory, flat names with track id suffix; queue/progress/cancel/retry handled through WorkManager + Room | No path templates, collision-safe relative paths, SAF destination, playlist/channel context, or per-playlist rule. |
| Sources | `stream/MusicSearchRepository.kt`, `PipeMusicExtractor/` | Search via configured extractor services, single-source page listing | No cross-source lookup yet; Phase 1 builds the rank/override model, it does not yet fan out searches. |

## 4. Existing data model and invariants

`MusicDatabase` is deliberately independent from the legacy NewPipe database. The Phase 1
migration must not touch legacy entities.

- `music_tracks` uses a unique `identity`. Local tracks today are `local|<SAF document uri>` and
  streams are `stream|<serviceId>|<url>`. Playback, playlists, history and sync all key off this.
- `mediaUri` is currently an absolute app-private file path. `sourceUri` is the SAF document URI.
- `downloadState` is one of `NONE`, `QUEUED`, `DOWNLOADING`, `COMPLETED`, `FAILED`; progress and
  error live on the track row so the UI can observe Room.
- `MusicRepository.deleteOwnedFile` deletes only files whose canonical path is inside
  `files/music` or `files/artwork`. In-place local files must never be deleted by library
  deletion, only forgotten.
- The queue is persisted in `MusicPreferences` and restored by the service. The service owns the
  single `MediaSessionCompat`; the legacy video service must stay unused.

## 5. Phase 1 work packages

Branches are stacked off `phase1` (the integration branch cut from `main`). Each package is
merged with `--no-ff` so the review history stays readable.

| Order | Branch | Main files | Data change |
| --- | --- | --- | --- |
| 0 | `docs/phase1-architecture-map` | `docs/PHASE1_ARCHITECTURE.md` | none |
| 1 | `feat/inplace-local-library` | `local/*`, `data/db/*`, `data/MusicRepository.kt`, `ui/screens/LibraryScreen.kt`, `ui/viewmodel/MusicViewModel.kt`, `ui/MusicApp.kt` | DB v1→2: local index columns and `music_local_folders` |
| 2 | `feat/source-quality-badge` | `quality/*` (new), `stream/AudioStreamResolver.kt`, `playback/*`, `ui/components/QualityBadge.kt`, full/mini player | none (uses stored bitrate/mime) |
| 3 | `feat/download-templates` | `download/*` (new), `stream/AudioDownloadWorker.kt`, `stream/AudioStreamResolver.kt` (download choice), `data/MusicPreferences.kt`, `ui/screens/ProfileScreen.kt`, `ui/screens/PlaylistDetailScreen.kt`, `ui/components/Sheets.kt`, shell download prompts | preferences only (rules stored as JSON in `MusicPreferences`) |
| 4 | `feat/spotify-shell` | `ui/MusicApp.kt`, `ui/components/BottomNav.kt`, `MiniPlayer.kt`, `HomeScreen.kt`, `LibraryScreen.kt`, theme tokens | none |

### 5.1 In-place local library

- `FolderScanner` walks the SAF tree once, records the relative folder path, modified time, MIME,
  size, and the root display name, and returns audio documents in tree order.
- `LocalImportWorker` stops copying. It reads metadata through
  `MediaMetadataRetriever.setDataSource(context, uri)`, stores the content URI in `mediaUri`,
  saves only embedded artwork into app-private storage, and writes a `Track` row.
- A stored tree is registered in `music_local_folders`. A rescan refreshes metadata, adds new
  files, skips unchanged files (same size and modified time), and marks previously indexed files
  that were not seen as `isMissing = 1`. Deleted/missing tracks are kept with their playlists and
  stats so a later rescan can restore them.
- `MusicRepository` gains URI-aware helpers (`localSourceUri`, `isLocalAvailable`) and all local
  playback uses a `Uri` instead of a `File`. Deleting a local track only removes the row; it never
  deletes a user-owned file.
- Library gets a Songs/Folders switch. Folders shows the persisted roots and a collapsible tree
  built from `relativePath`, with per-root rescan and folder play actions.

### 5.2 Source priority and quality badge

- New `quality` package contains pure Kotlin models: `PlaybackSource`, `AudioCodec`,
  `AudioQuality`, `SourceCandidate`, and `SourcePriorityResolver`.
- The default order is local lossless → Bandcamp owned/lossless → SoundCloud → Deezer → YouTube
  → other services. Overrides and the user-configured order are inputs to the resolver; the
  resolver falls back to the remaining order when an override has no available candidate.
- Playback integration mirrors `AudioPlaybackResolver`'s actual filter/selection pipeline to
  describe the stream ExoPlayer is about to load. Local playback describes the stored file from
  its MIME type/bitrate. The result is published in `PlayerUiState.audioQuality` and rendered as
  a `source · codec · bitrate/lossless` badge in the full player and mini-player.
- Cross-service fan-out and per-track/playlist override UI are intentionally left as the skeleton's
  documented follow-up; the resolver and preference hooks accept them without changing callers.

### 5.3 Download path templates

- New pure Kotlin template engine renders templates such as
  `{source}/{artist}/{album}/{title}` with per-segment sanitisation, reserved-name handling,
  traversal protection and collision suffixing. Audio and video templates are separate settings.
- Playlist/channel rules are stored by `MusicPreferences`; the worker receives a template context
  (`source`, `artist`, `album`, `title`, optional `playlist`/`channel`) in its WorkManager input.
- `AudioDownloadWorker` resolves its final relative path from the template/rules. App-private
  destinations use the template under the library root; when the user picks a SAF folder
  ("ask where to download", single items, or once per batch) files are written into that tree
  via `DocumentsContract`, and the resulting content URI is stored in `mediaUri`.
- Downloads remain no-re-encode: the selected stream suffix and bytes are preserved; FFmpeg is
  only used with `-c:a copy` when extraction/remux is required. Playlist download actions pass
  the playlist name (and channel context when available) to the batch.

### 5.4 Shell polish

- Keep the single-activity, no-Navigation-Compose model but make bottom navigation a more
  conventional dark bar with a clear active indicator, tighter spacing, and an anchored
  mini-player with quality/source hint, progress and queue entry.
- Home uses a consistent section rhythm, top quick actions and a more legible hero surface.
- Library keeps all existing bulk actions and adds the folder view from 5.1.

## 6. Migration and rollout plan

- `MusicDatabase` moves to version 2 with an explicit `MIGRATION_1_2` adding local index columns
  and the `music_local_folders` table. `exportSchema` is enabled so `app/schemas/` records v2.
- Existing copied local tracks stay valid (absolute paths still resolve). Re-scanning their tree
  converts matching rows to in-place content URIs and does not duplicate them.
- Existing downloads in `files/music` stay valid; new downloads use the default template.
- No migration is needed for preferences: missing keys fall back to defaults.
- Rollback is a checkout of `main`; DB v2 data would require clearing app data if downgraded
  without a down-migration, which is acceptable for a personal debug/research build.

## 7. Verification

Automated JVM tests are added for the pure logic: folder tree construction, template rendering
and sanitisation, source ranking and overrides, quality description, and download-rule selection.
Device/emulator checks are listed per feature in the Phase 1 PR notes and the final report.

Commands from `PipeMusicClient/` (Windows, JDK 25):

```powershell
.\gradlew.bat :app:assembleDebug
.\gradlew.bat :app:testDebugUnitTest
.\gradlew.bat :app:lintDebug
```
