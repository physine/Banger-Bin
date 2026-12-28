# Phase 1 report

This report covers the five Phase 1 work packages for the personal, non-distributed PipeMusic
research build. It follows the per-task format requested for the work: plan, files, change
summary, Room migration, test steps and risks/follow-ups.

No Spotify logos, assets or trademarks are used or copied. The UI follows only generic
dark-music-app layout patterns (dark surfaces, docked bottom navigation, mini-player, rounded
cards). No DRM bypass, closed-source SDK or paid/private stream access was added. The project stays
GPL-3.0; existing `LICENSE` files and copyright/licence notices are unchanged.

## Branches and integration

All feature branches are stacked off the `phase1` integration branch (cut from `main`) and merged
with `--no-ff`, so every package can be reviewed separately in the history.

| Branch | Purpose |
| --- | --- |
| `docs/phase1-architecture-map` | Pre-change architecture map and work-package plan |
| `feat/inplace-local-library` | In-place SAF indexing, Room v2, folder tree |
| `feat/source-quality-badge` | Source priority skeleton, quality model and playback badge |
| `feat/download-templates` | Templates, rules, SAF destination choices, settings and batch flows |
| `feat/spotify-shell` | Dark-first docked navigation shell, mini-player polish, Home/Profile labels |

The checked-out integration branch is `phase1`. `main` is intentionally untouched.

## Task 0 — Architecture map

**Plan.** Inspect the existing music client, data layer, extractor wiring, playback service,
download/import workers and shell before changing code, then record the integration points and
feature gaps.

**File added.** `docs/PHASE1_ARCHITECTURE.md` (plus this report).

**Result.** The map identifies the existing architecture, highlights that the old importer copied
files into `files/music` and that downloads used a single flat folder, and names the exact tables,
workers, services and screens each Phase 1 package touches. `docs/ARCHITECTURE.md` is updated to
the post-Phase-1 state.

**Room migration.** None.

**Verification.** Inspected `MusicGraph`, `MusicRepository`, `MusicDatabase`, `MusicDaos`,
`MusicPlayerService`, `MusicPlayerController`, `AudioStreamResolver`, `AudioDownloadWorker`,
`LocalImportWorker`, `FolderScanner`, `AudioMetadataReader`, `MusicApp`, `MusicViewModel`,
screens, components, preferences and the extractor service list. Baseline JVM tests passed before
code changes.

---

## Task 1 — Source/quality badge and source-priority resolver skeleton

**Plan.**
1. Add a pure Kotlin quality/source model independent of Android and extractors.
2. Add a pure priority resolver with default source ordering, override behaviour, availability
   fallback and codec/bitrate tie-breaks.
3. Describe the exact stream ExoPlayer actually selected, plus local-file codecs, and publish that
   description through `PlayerUiState`.
4. Render a visible badge in the full player and mini-player, and add a Source priority setting.

**Files added.**
- `PipeMusicClient/app/src/main/java/org/schabi/newpipe/music/quality/PlaybackSource.kt`
- `.../quality/AudioCodec.kt`
- `.../quality/AudioQuality.kt`
- `.../quality/SourcePriorityResolver.kt`
- `.../quality/StreamQualityMapper.kt`
- `.../playback/LocalAudioQuality.kt`
- `.../ui/components/QualityBadge.kt`
- `PipeMusicClient/app/src/test/java/org/schabi/newpipe/music/SourcePriorityResolverTest.kt`

**Files changed.**
- `.../playback/PlayerUiState.kt`, `MusicPlayerService.kt`
- `.../stream/AudioStreamResolver.kt`
- `.../data/MusicPreferences.kt` (source priority order, per-track/per-playlist override storage)
- `.../ui/MusicApp.kt`, `ui/components/FullPlayer.kt`, `ui/components/MiniPlayer.kt`,
  `ui/screens/ProfileScreen.kt`
- `PipeMusicClient/app/src/main/res/values/strings_music.xml`

**What changed.**
- `PlaybackSource.defaultPriority` implements the suggested order: local → Bandcamp →
  SoundCloud → Deezer → YouTube → BiliBili → Niconico → PeerTube → media.ccc.de → other.
- `SourcePriorityResolver.choose(candidates, overrideSource)` picks the best available candidate:
  explicit override first (falling back to the normal order when absent), then source priority;
  within one source it prefers lossless, then bitrate, then Opus/AAC/Vorbis/MP3, then stable input
  order. It is pure Kotlin and covered by JVM tests.
- `MusicPreferences` persists the configured order (`source_priority`), and stores optional
  per-track (`track:<id>`) and per-playlist (`playlist:<id>`) override hooks. The hooks are ready
  for the cross-source resolver to consume; no override UI is exposed yet.
- `AudioStreamResolver.resolve` mirrors `AudioPlaybackResolver`'s filter and selection pipeline
  (torrent removal, unsupported-format filter, the same `AudioStreamSelector` preference inputs)
  and returns `ResolvedAudio.quality`. This keeps the badge truthful even when the selected
  language or quality differs from a naive "highest bitrate" guess.
- `MusicPlayerService` publishes local quality through `LocalAudioQuality.describe` (stored MIME
  fallback plus first-track MIME from `MediaExtractor`) and remote quality from the resolved
  stream. Quality is cleared while resolving or after failure.
- The full-player badge shows `source · codec · bitrate` or `source · codec · Lossless`; the
  compact mini-player badge shows codec/bitrate (lossless for lossless) and exposes the complete
  source text to accessibility.
- `Profile → Source priority` opens a reorder dialog with reset-to-default. The dialog explains
  that it is used when several sources are available.

**Data model / Room migration.** No Room change. Source-priority order, override hooks and download
metadata added later are `MusicPreferences` keys; defaults are used when keys are absent.

**Tests.**
- JVM: `SourcePriorityResolverTest` — default order, unavailable candidates, override and fallback,
  custom order normalization, lossless/bitrate/codec selection, stable ties, preference
  round-trip, codec/MIME/suffix mapping, quality labels and bitrate conversion.
- Manual:
  1. Play a local FLAC/MP3 or ALAC file and open the full player: badge shows Local, codec and
     bitrate/Lossless.
  2. Play a YouTube result and wait for resolution: badge shows YouTube + Opus/AAC + bitrate.
  3. Play a SoundCloud/Bandcamp/BiliBili result: source label and codec/bitrate match the selected
     stream.
  4. Open Profile → Source priority, reorder sources, press Done; reopen and confirm the order
     persisted. (Playback from a single service is unchanged until cross-source fan-out exists.)
  5. Confirm the mini-player shows a compact codec/bitrate chip while a track resolves/plays.

**Risks / follow-ups.**
- Cross-source search and actual multi-candidate selection are not implemented yet. The resolver is
  a tested skeleton plus description pipeline; the current playback path only has candidates from
  the track's own source or its local file. Per-track/per-playlist override UI and a Bandcamp
  lossless purchasing badge remain for the discovery/source phase.
- Audio language/quality preferences used by the upstream selector are shared with legacy prefs;
  local `MediaExtractor` detection is best-effort and falls back to stored MIME if a provider
  refuses direct extraction.

---

## Task 2 — Download path templates

**Plan.**
1. Add a pure template/sanitisation engine with a default audio template and a separate video
   template setting.
2. Persist per-playlist, per-playlist-name and per-channel rules and resolve them in specificity
   order.
3. Make the download worker stage bytes, then commit without re-encoding into either the private
   library (template path) or a user-picked SAF tree.
4. Add “Ask where to download” for single items, and one prompt per batch/playlist.
5. Add settings UI, playlist-rule UI, playlist download-all and batch context plumbing.

**Files added.**
- `PipeMusicClient/app/src/main/java/org/schabi/newpipe/music/download/DownloadPathTemplate.kt`
- `.../download/DownloadRules.kt`
- `.../download/DownloadDestinations.kt`
- `.../ui/screens/DownloadSettingsScreen.kt`
- `PipeMusicClient/app/src/test/java/org/schabi/newpipe/music/DownloadPathTemplateTest.kt`

**Files changed.**
- `.../stream/AudioDownloadWorker.kt`, `AudioStreamResolver.kt`
- `.../data/MusicPreferences.kt`, `MusicRepository.kt`, `data/db/MusicDaos.kt`
- `.../quality/PlaybackSource.kt`, `StreamQualityMapper.kt`
- `.../ui/MusicApp.kt`, `ui/screens/ProfileScreen.kt`, `ui/screens/PlaylistDetailScreen.kt`,
  `ui/viewmodel/MusicViewModel.kt`
- `PipeMusicClient/app/src/main/res/values/strings_music.xml`

**What changed.**
- `DownloadPathTemplate` supports `{source}`, `{artist}`, `{album}`, `{title}`, `{playlist}` and
  `{channel}`, `/` or `\` separators and extension appending. Each rendered segment is sanitised:
  illegal/reserved characters, controls, trailing dots/spaces, Windows reserved names, empty
  optional segments and an 80-character segment limit. Template validation reports empty, missing
  placeholder, unknown placeholder and `.`/`..` segments. Invalid stored templates fall back safely
  to the default.
- `RenderedDownloadPath` adds ` (2)`, ` (3)`, … collision suffixes before the extension.
- `DownloadRuleResolver` resolves: playlist-id rule → playlist-name rule → channel rule → global
  audio template. Blank or invalid rules are ignored.
- `AppPrivateDownloadDestination` writes under `files/music` using the rendered path, expanding
  collision-free names under a commit mutex. `SafDownloadDestination` creates the directory chain
  and file under the user-picked tree with `DocumentsContract`, handles collisions, copies the
  staged bytes and returns a tree document URI stored as `Track.mediaUri`.
- `AudioDownloadWorker` now stages into `files/music/.staging/<trackId>` (SABR, HLS, direct
  progressive and FFmpeg audio extraction all end there), then commits to the chosen destination.
  Stream bytes are preserved; FFmpeg is only called with `-c:a copy` (and `-vn`), so nothing is
  re-encoded. The final path/URI, size, MIME type and selected stream bitrate are stored on the
  track on success.
- Batch downloads pass playlist id/name (and optional channel) through WorkManager input data. A
  single download asks for a folder when “Ask where” is enabled; linked playlists, local playlists
  and part lists ask once for their batch and reuse that tree URI for every worker.
- Playlist detail now has a Download all action and a per-playlist folder-rule dialog. The new
  Download paths screen edits audio/video templates, toggles “Ask where to download”, edits
  per-playlist rules and adds/removes/edits channel rules. It validates templates and shows a
  rendered preview.
- Linked-playlist batches use the playlist title as playlist context; channel rules match the
  uploader/artist name stored on the track. Download retries and duplicate suppression still use
  the existing WorkManager + Room queue.
- `AudioStreamResolver.chooseByQuality` uses bitrate first and then codec preference, so equal
  bitrate YouTube choices prefer Opus (itag 251) over AAC (itag 140) instead of list order.

**Data model / Room migration.** No table or schema change. `completeDownload` DAO query now also
stores `bitrateBps`; this is a DAO query change only, not a schema migration. Settings, templates,
"ask where" and rules live in `MusicPreferences` (`download_audio_template`,
`download_video_template`, `download_ask_where`, `download_rules`). `SharedPreferences` defaults are
used for existing installs, so no preference migration is needed.

**Tests.**
- JVM: `DownloadPathTemplateTest` — default audio path, separate video default, playlist template
  and optional segment dropping, illegal/reserved/long segment sanitisation, null-character and
  traversal-pattern safety, template validation errors, stable fallbacks, collision suffixing and
  length limits, rule precedence/name normalization, invalid/blank rule handling.
- Manual:
  1. Profile → Download paths: edit Audio template to `{source}/{artist}/{album}/{title}` (or a
     custom value), press Save; download a track and verify the file appears under the exact
     nested path in the app library.
  2. Set the Audio template to `{playlist}/{artist} - {title}`; download a local playlist with
     Download all and verify all files land in the playlist folder.
  3. Add a channel rule for an uploader/channel name and download a single result from that
     channel; verify the channel rule beats the global template. Add a playlist rule and verify
     it beats the channel rule.
  4. Enable “Ask where to download”. Download one song; pick a SAF folder and verify the file is
     written there and appears in the library/downloads, with playback working after app restart
     (permission persisted).
  5. With “Ask where” enabled, download a playlist or linked playlist: confirm one folder prompt
     opens for the whole batch, then every queued worker writes into that tree. Cancel the picker
     and confirm nothing is queued.
  6. Check the Downloads screen for progress, cancel and retry on a batch.
  7. Verify two songs with the same template title in one directory get `Title` and `Title (2)`
     rather than overwriting each other.
  8. With “Ask where” off, set `Download quality` to High on a YouTube-only track and confirm the
     downloaded audio is Opus when offered, with no re-encode.

**Risks / follow-ups.**
- SAF providers vary in how they create documents with MIME/extension hints; destination errors
  are surfaced as a failed download with a permission/generic message, but provider-specific
  quirks may need device testing.
- Video template is stored and validated but no video-download UI exists yet (the app remains
  audio-only); it is reserved for the future video path.
- Batch playlist context is passed for the initial download. Retrying an individual failed song
  from the Downloads screen has no playlist id, so it uses the channel rule or global template
  instead of the original playlist rule.
- Merging multi-part videos expects app-private file paths; parts downloaded into a SAF tree
  cannot currently be merged (an error is reported) and can still be played individually.
- Very long paths beneath arbitrarily deep user templates are limited per segment but total path
  length is left to the provider/filesystem.
- No free-space pre-check is implemented.

---

## Task 3 — In-place local library scanning

**Plan.**
1. Treat user-granted SAF trees as library roots instead of copying audio.
2. Store document URIs, root/folder hierarchy, MIME, bitrate, size, modified time and missing state
   on track rows; store scan roots in a dedicated table.
3. Make metadata reading work from a content URI and keep artwork in app-private cache only.
4. Make repository/playback URI-aware so in-place documents play, while user-owned files are never
   deleted.
5. Add incremental rescan, missing-file markers, per-root rescan, and Library → Folders tree.

**Files added.**
- `PipeMusicClient/app/src/main/java/org/schabi/newpipe/music/local/LocalFolderTree.kt`
- `.../local/LocalLibraryMetadata.kt`
- `PipeMusicClient/app/schemas/org.schabi.newpipe.music.data.db.MusicDatabase/2.json`
- `PipeMusicClient/app/src/test/java/org/schabi/newpipe/music/FolderTreeTest.kt`

**Files changed.**
- `.../data/db/Entities.kt`, `MusicDaos.kt`, `MusicDatabase.kt`
- `.../data/MusicRepository.kt`
- `.../local/FolderScanner.kt`, `AudioMetadataReader.kt`, `LocalImportWorker.kt`,
  `ImportStatus.kt`
- `.../playback/MusicPlayerService.kt`, `playback/PlayerUiState.kt` (missing local error path)
- `.../ui/MusicApp.kt`, `ui/screens/LibraryScreen.kt`, `ui/screens/HomeScreen.kt`,
  `ui/screens/ProfileScreen.kt`, `ui/components/Common.kt`, `ui/viewmodel/MusicViewModel.kt`
- `PipeMusicClient/app/build.gradle` (Room schema export/kapt arg)
- `PipeMusicClient/app/src/main/res/values/strings_music.xml`

**What changed.**
- `FolderScanner` walks each tree once with `DocumentsContract`, carries the relative folder path
  and immediate folder display name, records last-modified time and returns the tree's display
  name. It does not copy files.
- `LocalImportWorker` indexes tree documents and single documents in place. Content URI is stored
  in both `mediaUri` and `sourceUri`; `identity` stays `local|<document uri>`. Metadata and embedded
  picture are read with `MediaMetadataRetriever.setDataSource(context, uri)`; only the artwork
  thumbnail is written under `files/artwork`. Bitrate comes from metadata or a size/duration
  estimate.
- Rescan: unchanged files (same document URI, tree, path, size, modified time, MIME) only update
  `lastScannedAt`/clear missing; changed files refresh metadata and shift old app-private copies
  to the in-place URI; new files are added. After a complete scan, rows from that tree with an older
  scan token become `isMissing = 1` but keep their ids, playlists, favourites, play counts and
  history. A later scan that sees them again clears the flag.
- Local roots are persisted in `music_local_folders` (`treeUri` primary key, name, addedAt,
  lastScannedAt) and shown as a tree using `LocalFolderTree.build` / `flatten`. Roots and subfolders
  start expanded; each root has a rescan action and each folder has play/info counts. The tree
  excludes missing files; missing local rows remain visible in the normal library lists with a
  “File unavailable” subtitle and can be deleted (which only forgets the row).
- `MusicRepository.localSourceUri` handles absolute app-private paths, `file://` and `content://`
  document URIs. `MusicPlayerService` plays that URI via ExoPlayer's content data source and shows
  a dedicated missing-file error for local rows with no URI. `localFile` remains only for the
  app-private merge workflow. `isDownloaded`/download checks use the URI-aware helper.
- `deleteTracks` only calls `deleteOwnedFile` for in-place local rows, so user documents are never
  deleted; old app-private copies made by the pre-Phase-1 importer are still cleaned up. Downloaded
  remote audio is handled separately (see Task 2).
- Library now has a Folders filter with scanned-root rescan, nested tree, folder play and song
  rows; UI copy for scan progress/summary and deletion reflects in-place behaviour.

**Room migration (v1 → v2).**
`MusicDatabase` version is 2 and exports the schema to
`PipeMusicClient/app/schemas/org.schabi.newpipe.music.data.db.MusicDatabase/2.json`.
`MIGRATION_1_2` runs:

```sql
ALTER TABLE music_tracks ADD COLUMN treeUri TEXT;
ALTER TABLE music_tracks ADD COLUMN relativePath TEXT;
ALTER TABLE music_tracks ADD COLUMN rootName TEXT;
ALTER TABLE music_tracks ADD COLUMN bitrateBps INTEGER NOT NULL DEFAULT 0;
ALTER TABLE music_tracks ADD COLUMN isMissing INTEGER NOT NULL DEFAULT 0;
ALTER TABLE music_tracks ADD COLUMN sourceModifiedAt INTEGER NOT NULL DEFAULT 0;
ALTER TABLE music_tracks ADD COLUMN lastScannedAt INTEGER NOT NULL DEFAULT 0;
CREATE INDEX IF NOT EXISTS index_music_tracks_treeUri ON music_tracks (treeUri);
CREATE TABLE IF NOT EXISTS music_local_folders (
  treeUri TEXT NOT NULL, name TEXT NOT NULL, addedAt INTEGER NOT NULL,
  lastScannedAt INTEGER NOT NULL, PRIMARY KEY(treeUri)
);
```

Existing rows keep working: old absolute `mediaUri` values still resolve, new numeric columns
default to 0/false, and rescanning the original tree converts matching old copied rows to in-place
documents. No legacy NewPipe/AppDatabase schema is touched. Downgrading without a down-migration
would require clearing app data, which is acceptable for this personal research build.

**Tests.**
- JVM: `FolderTreeTest` — nested folder tree building, root files, missing/other-root exclusion,
  expand/collapse flatten order and depths, traversal-segment handling, bitrate estimation.
- Manual:
  1. Fresh install/upgrade; add a SAF folder with `Artist/Album/01.flac` etc. Confirm no audio
     files are duplicated under app-private storage (only artwork thumbnails are cached).
  2. Library → Local and Library → Folders: root and nested subfolders, counts and songs appear.
  3. Play a local FLAC from the folder tree with screen off; confirm background playback and
     lock-screen metadata.
  4. Rescan the root: unchanged summary, no duplicate rows. Add a new file and rescan: it appears;
     metadata-only change updates the row. Delete a file and rescan: row shows “File unavailable”
     while remaining in a playlist; restore the file and rescan: it is playable again.
  5. Rename a folder or move a file and rescan; tree updates, stale entries marked missing.
  6. Remove app-private copies from an old install by rescanning that tree; confirm rows now play
     from their document URIs rather than private copies.
  7. Verify deleting a local in-place row from the library does not delete the real file, while
     deleting an old app-private imported row still removes the app-owned copy.

**Risks / follow-ups.**
- Availability is updated on a complete rescan, not by a continuous file observer. Until rescan,
  a deleted document surfaces as a playback error rather than `isMissing`.
- MediaMetadataRetriever support varies by container/provider; failed reads fall back to filename
  metadata with duration 0 and are still indexed.
- STORAGE ACCESS FRAMEWORK permissions depend on the provider keeping persisted grants; revocation
  requires re-picking the folder.
- No dedicated Albums/Artists tabs or tag editor are included in this phase.

---

## Task 4 — Dark-first Spotify-inspired shell

**Plan.** Keep the single-activity/no-Navigation-Compose architecture, but move the shell to a
dark-first, edge-to-edge docked navigation bar with a clear active indicator and a mini-player
docked above it.

**Files changed.**
- `.../data/MusicPreferences.kt` (theme default)
- `.../ui/MusicApp.kt`
- `.../ui/components/BottomNav.kt`, `MiniPlayer.kt`
- `.../ui/screens/PlaylistDetailScreen.kt`
- `PipeMusicClient/app/src/main/res/values/strings_music.xml` (Home/Profile labels)

**What changed.**
- Default theme is dark for new configs (`darkMode = 2`; comment documents 0 system, 1 light,
  2 dark). Light/system and AMOLED/dynamic colour remain user options.
- Bottom navigation is now a full-width docked Surface with a hairline top divider, active-icon
  pill, accessible tab selection and navigation-bar inset applied inside the bar so its background
  extends behind the gesture bar. Tabs are Home, Search, Library, Playlists, Profile.
- Mini-player is a rounded card directly above the dock, animated in/out, with artwork, title,
  artist/status, compact quality badge, progress bar, play/pause and next. Its inset handling
  changes when the playlist-detail screen hides the bottom bar (mini-player sits above the system
  navigation inset there). Snackbar bottom padding accounts for the dock/mini-player state.
- Playlist detail content pads for navigation-bar insets when it is shown without the dock.
- English labels for the first/profile tabs are Home/Profile; other locales keep their existing
  translations until translators update them.

**Room migration.** None.

**Tests.**
- JVM: existing tests plus all new tests pass (see Verification).
- Manual:
  1. Fresh launch (clear app data): app opens in dark mode; status/navigation bars render with
     light icons and no content under the system bars.
  2. Tap each bottom tab: active pill/label moves, Home/Search/Library/Playlists/Profile content
     matches the selection; Back returns to Home.
  3. Play any track, go to Search/Library/Profile: mini-player stays docked above nav; tap card
     expands the full player; play/pause/next work from both.
  4. Open a playlist: bottom nav hides, mini-player (if playing) remains above system nav, list
     content is not hidden behind it.
  5. Open a sheet/dialog/full player: mini-player/nav stay underneath or hide as appropriate;
     snackbars remain visible above the dock.
  6. Confirm Profile → Theme still switches light/system/AMOLED and dynamic colour; changing back
     to dark restores the dock look.

**Risks / follow-ups.**
- The tab switch itself is not a shared-element/transition animation; only the mini-player and
  full-player transitions are animated. More elaborate motion can be added without changing the
  route model.
- Navigation Compose is intentionally not introduced, preserving the existing manual back stack.
- English-only label changes for Home/Profile rely on Android fallback/old translations elsewhere.

---

## Verification

Commands from `PipeMusicClient/` (JDK 25 from Android Studio JBR on the development machine):

```powershell
$env:JAVA_HOME = 'C:\Program Files\Android\Android Studio\jbr'
.\gradlew.bat :app:assembleDebug :app:testDebugUnitTest :app:lintDebug --console=plain
```

See `docs/PHASE1_VERIFICATION.md` for the exact run results, APK paths and lint notes. On this
machine Gradle had to be run unsandboxed because the sandboxed JDK reports writable workspace
folders as non-writable (Gradle's `File.canWrite` check), not because of project code.

Device tests still to run on an emulator/phone are the manual steps above. The JVM suite covers the
pure logic (queue, playlists, parts, sync, source resolver, quality/codec mapping, folder tree,
template/rules). Instrumented Room migration tests are not added because the project had no
androidTest harness; the v2 schema is exported and the migration SQL is documented above.

## Known limitations and next-phase work

- Source priority is a resolver skeleton: actual cross-source fan-out, matching a track across
  services, override UI and Bandcamp lossless purchase links are Phase 3 work.
- Video template is stored but video downloads are not implemented.
- Parts merge only supports app-private files, not downloads placed in a SAF tree.
- Per-channel/per-playlist rules match stored metadata, not platform channel IDs.
- Missing-file detection is scan-driven; a background observer and a dedicated missing-files screen
  are follow-ups.
- Phase 2 features (queue persistence beyond the existing snapshot, ReplayGain, lyrics, tag
  editor, smart playlists) were deliberately not implemented in this change.
