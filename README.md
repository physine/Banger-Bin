# Banger Bin

> **GitHub:** [physine/Banger-Bin](https://github.com/physine/Banger-Bin)

Banger Bin is a music-first Android fork of PipeMusic, which is built on top of the PipePipe
codebase. It keeps the multi-platform extraction and download engine, but replaces the
video-oriented interface with a focused listening experience: search for music, stream audio,
download tracks for offline use, add local folders in place, organize playlists, and personalize
the interface with themes.

## Overview

Banger Bin is an audio-first Android music app for people who want one place to listen to,
download and organise music without a subscription, an account, or a proprietary backend. It can
stream from the services supported by PipeMusicExtractor or download tracks for offline listening,
index local music files in place, and manage a library of artists, albums, genres, playlists,
favourites and listening history. The **Discover** shelves use that local history to surface mixes
and new songs, while a built-in command console adds optional text and voice control for playback,
search, library editing, playlist/song CRUD and album downloads.

The app is built on the NewPipe → PipePipe → PipeMusic extraction and playback pipeline, with the
legacy video-oriented interface replaced by a single-activity Jetpack Compose shell: Home, Search,
Your Library, Playlists, Profile, a persistent mini-player and a full-screen player. Playback runs
through an audio-only ExoPlayer service with media notification and lock-screen controls. The design
priorities are **local ownership** (your files, playlists and listening data remain on the phone),
**offline-first playback** where possible, and **privacy by default**: Banger Bin operates no server,
requires no account, has no social feed and never uploads audio. Optional network features such as
DeepSeek enrichment/command planning, Deezer album metadata, Last.fm suggestions and fresh discovery
ideas use the user's own keys where required and are only contacted when those features are used.

Banger Bin remains an independent, open-source GPL-3.0 fork and is not affiliated with or endorsed
by the NewPipe, PipePipe, PipeMusic, Spotify or Napster projects. The extraction engine and upstream
copyright notices are retained; the application ID, package namespace and sync format keep the
PipeMusic names for compatibility with the existing update channel. Behaviour of third-party music
services can change over time, so streaming and download availability depends on the network,
region and current upstream extractor support.

## Screenshots

| Home | Full player |
| :---: | :---: |
| <img src="docs/images/screenshots/banger-bin-home.png" width="300" alt="Banger Bin Home with quick tiles, Discover rows and the mini-player"> | <img src="docs/images/screenshots/banger-bin-player.png" width="300" alt="Banger Bin full player with artwork, larger playback controls and in-app volume"> |

## Highlights

- **Music-first Android app** — dark Compose UI with a persistent mini-player, full-screen player,
  queue editing, sleep timer, background playback, and an independent **in-app volume** that can go
  quieter than the phone's minimum media volume. Tap the artist name in the full player to open an
  artist page with albums and top songs; tap an album to open its track list.
- **Multi-service streaming and downloads** — YouTube, SoundCloud, Bandcamp, BiliBili, Niconico,
  PeerTube and media.ccc.de through the PipeMusicExtractor engine; configurable folder templates,
  per-playlist/per-channel rules, sequential batch downloads, and failed-download retry/cleanup.
- **Your own library** — local files indexed in place through the Storage Access Framework,
  artist/album/genre browsing, liked songs, playlists, listening history, recently played/added,
  genre filters, and local-first search. Artist names in the full player open a details screen:
  online catalog albums and top songs, or the existing local artist page when the artist is in your
  library or the catalog has no releases for them. Album cards open an album page with the track
  list; tapping a track plays it and continues through the remaining tracks instead of looping the
  same song. Songs and albums have download buttons, and the next queued song's stream is prefetched
  so skips start quickly.
- **Discover** — Daily Mixes, Because You Played and Fresh for You built from listening history,
  local library data and optional online ideas. Pull-to-refresh rotates recent artists/genres,
  deprioritises owned songs and bypasses provider caches.
- **Voice and text commands** — offline fast path plus an optional DeepSeek planner covering
  playback, search, queue, volume, sleep, like, download/bin, any-artist playlists,
  create-and-play, playlist/song CRUD, album browsing and album downloads. Includes previews,
  undo, candidate choices, history and a tickable album picker.
- **Album browsing and downloads** — say `show me albums from Skepta` and tick the releases to
  download, or `download Skepta's Konnichiwa album` / multiple named albums, with album and track
  counts confirmed before downloading.
- **Themes** — nine presets, custom accent colour, light/dark/system/AMOLED modes, Android 12+
  dynamic colour and optional artwork tinting.
- **Privacy-conscious** — no backend server, social feed or audio upload; GPL-3.0. Optional
  DeepSeek, Deezer and Last.fm lookups only happen when their features are used/configured.

The repository, Gradle modules, package ID, sync format (`pipemusic.library`) and release channel
retain the PipeMusic names for update compatibility and to keep upstream attribution clear; the
launcher label and user-facing app name are **Banger Bin**. The original PipePipe project remains
the upstream source for the extraction engine and much of the low-level platform integration.

## Relationship to PipePipe and NewPipe

```text
NewPipe  ->  PipePipe  ->  PipeMusic  ->  Banger Bin (app name)
```

- **NewPipe** is the original libre YouTube/streaming client.
- **PipePipe** is a feature-rich fork of NewPipe. It provides the multi-platform extractor,
  download infrastructure and the legacy Android client that PipeMusic is derived from.
- **PipeMusic** is an independent, music-focused fork of PipePipe. It uses PipePipe's extractor
  and playback/download primitives, while the user-facing Android app is a new Compose-based
  music player. Video playback, subscriptions, comments and channel pages are not exposed in the
  product UI.
- **Banger Bin** is the display name of this PipeMusic fork. The underlying project, package and
  sync protocol are still PipeMusic, and the app remains GPL-3.0.

Banger Bin / this repository is **not affiliated with or endorsed by** the PipeMusic, PipePipe or
NewPipe projects. The interface follows the general black/charcoal layout conventions of modern
music apps and is not affiliated with or endorsed by Spotify. The launcher icon is an original
cat-with-a-bin mascot in the same black/green palette; it is not the Napster logo or artwork, and
Banger Bin is not affiliated with Napster. Upstream copyright notices and the GPL-3.0 license are
preserved.

English is the primary language of this repository. A Chinese companion document is available at
[README.zh-CN.md](README.zh-CN.md); when the two differ, the English version is authoritative.

### What is reused

- `PipeMusicExtractor`: the PipePipeExtractor engine, including service definitions, search,
  stream extraction, cookies, request headers and platform-specific handling.
- The existing downloader, cookie store, playback data-source and FFmpeg integrations.
- The upstream application namespace and application ID, to keep compatibility with the
  existing codebase and update channel.

### What changed in PipeMusic

- A new launcher icon: an original white cat with green eyes wearing a tilted green bin on its
  head, on a near-black background with a soft green glow. It is an adaptive icon with legacy and
  monochrome variants.
- A new single-activity Jetpack Compose interface: Home, Search, Your Library, Playlists and
  Profile, with a docked now-playing bar and a full-screen player. The shell is dark-first,
  edge-to-edge and Spotify-inspired: pure black/charcoal surfaces, platform pill shortcuts,
  quick-access tiles, a white search bar with browse tiles, and white active navigation items.
- An audio-only `MusicPlayerService` built on ExoPlayer 2.18.7 and `MediaSessionCompat`. It owns
  audio focus: another app's audio pauses it, and playback resumes after a transient interruption
  when focus returns.
- A separate Room database for logical tracks, physical audio files, artists, genres, albums,
  playlists, stats, duplicate candidates, provenance, play history, search history, command
  history and the DeepSeek result cache (v6, with explicit v1→v2, v2→v3, v3→v4, v4→v5 and
  v5→v6 migrations; no destructive fallback).
- In-place local library scanning: user-selected SAF folders are indexed recursively without
  copying audio into app storage. Metadata, embedded artwork, folder hierarchy, rescan, incremental
  updates and missing-file handling are included.
- Browse and play music by artist or genre: Your Library lists artists and genres, with detail
  pages showing tracks, albums, top artists and Play all / Shuffle. Every song listing also has a
  genre chip row limited to the genres present in that list, filtering the visible songs. Genres
  are read from local and service tags and can be edited from any song's ⋮ menu.
- Optional DeepSeek metadata enrichment: Profile → Metadata enrichment takes an API key, model and
  monthly token cap. It cleans titles and uploader noise, extracts primary/featured artists and
  canonical whitelist genres, puts mix descriptors into version tags, caches every paid result by
  input hash and respects manual edits. Only text is sent; audio never leaves the phone.
- Home **Discover**: Daily Mixes, Because You Played and Fresh for You built from local play
  history plus offline Room mixes and optional extractor, Deezer, Last.fm and DeepSeek ideas.
  **Bin it** uses the normal download/path-template pipeline, while a fuzzy
  title/artist/duration and version-tag guard shows **In Bin**, **Add to playlist** and
  **Upgrade quality** instead of duplicating owned songs. A daily WorkManager refresh prefers
  Wi-Fi and charging, stale caches refresh when the app opens, pull-to-refresh or the refresh icon
  rotates Fresh for You through recent artists/genres and bypasses provider caches, and offline
  refreshes keep cached picks and local mixes. Last.fm suggestions are optional and use a key saved on the
  Metadata enrichment screen; no server, social features or audio upload are involved.
- In-app **Command** engine: a mic button on Home and Library, a long-press on the mini-player, and
  a bottom-sheet console with text, Android speech recognition, example chips and recent commands.
  An offline fast path handles playback/volume/sleep/like/bin/download/search and common
  playlist/mix phrasing; complex commands use the saved DeepSeek key to produce a strict,
  allowlisted JSON plan. Commands can create a playlist for any artist, create-and-play it, perform
  playlist/song CRUD (open, rename, delete, add/remove, add from search, edit metadata, delete),
  and browse or download albums (by name, several names, or from a tickable list). Destructive and
  large actions show a preview with track counts before Confirm; playlists are deduplicated by
  Track ID and can be undone. Command history is stored in Room; settings, including voice, AI
  parser, destructive-confirm toggles and the remaining monthly DeepSeek tokens, live in the sheet.
- Playlist management, favorites, recently played, recently added, queue editing, sequential,
  repeat-all, repeat-one and shuffle playback, plus a persisted in-app playback volume independent
  of the device's system media volume.
- Nine preset themes (Emerald is the default for new installs), custom accent color,
  light/dark/system/AMOLED modes, Android 12+ dynamic color, artwork tinting and persistent
  preferences. Dark mode uses neutral black surfaces so every accent keeps the same shell.
- Background playback, media notification, lock-screen controls, headset controls and a sleep
  timer.
- A visible source/quality badge for the selected stream (source, codec, bitrate/lossless) and a
  configurable source-priority skeleton (per-track/per-playlist override hooks are stored for the
  follow-up cross-source resolver).
- Configurable download path templates, per-playlist and per-channel folder rules, optional
  “ask where to download”, and collision-safe placement into app storage or a user-picked SAF tree.
- Unit-tested pure logic for playlist ordering, the player queue, local folder trees, download
  templates/rules and the source-priority resolver. A maximum song-length slider filters long
  playlist items before a download is queued.

## Download

Prebuilt APKs, when published, are attached to the
[releases page](https://github.com/physine/Banger-Bin/releases). Pick `universal` if you are not
sure which ABI your device uses, or the `arm64-v8a` build for most modern phones. Signed
`-release.apk` files are listed first; `-debug.apk` files are debug-signed builds from the same
source tree and install as a separate app (`.debug` application ID). Until a release is published,
build from source using [Build](#build).

## Features

- Search across the services supported by PipeMusicExtractor, including YouTube, SoundCloud,
  Bandcamp, BiliBili, Niconico, PeerTube and media.ccc.de.
- Stream search results directly and add them to the playback queue.
- Enter a YouTube (or other supported service) playlist link in Search to open it, play or
  download it, or save it as a linked local playlist. Linked playlists take the remote title by
  default, refresh every 12 hours and have a **Sync now** action; manually renamed playlists and
  songs added by hand survive refreshes. The search box also has an **X** button to clear it.
- A Spotify-inspired dark UI: black/charcoal surfaces, platform pills at the top of Home,
  Liked Songs / Local files / playlist quick tiles, Recently played and Recently added rails,
  a white search bar with coloured browse tiles, a row-based Your Library, and a compact
  now-playing bar above the bottom navigation. Tapping Liked Songs opens a scrollable list
  instead of starting playback; the separate play and shuffle icons still start it directly.
- Before a playlist batch is queued, a slider from zero (no limit) to the longest song lets you
  skip long songs that would take too much space.
- Failed downloads can be retried together as one batch, cleared together from the download list,
  or, inside a playlist, removed from that playlist all at once; the songs stay in the library.
- Audio pauses when another app takes audio focus and resumes after transient interruptions.
- Download audio where the source exposes a downloadable audio stream. Files are staged and then
  placed into the app library using the configured folder template, or into a folder you pick.
  HLS-only sources are handled through FFmpeg when possible; audio is not re-encoded.
- Add an entire local folder: its audio files are indexed where they are through the Storage
  Access Framework and can be browsed as a folder tree, with rescans and missing-file markers.
  Local files are never copied into app storage and are not deleted when you remove their library
  rows.
- See the source and codec/bitrate badge on the player; choose the source priority order in
  Profile and edit audio/video folder templates, playlist rules and channel rules in
  Profile → Download paths.
- Create, rename and delete playlists; add, remove and reorder tracks.
- Favorite tracks and browse listening history.
- Control playback from the notification, lock screen or a wired/Bluetooth headset.

## Project layout

```text
Banger-Bin/                # repository root; see the note below
├── PipeMusicClient/       # Android app, Compose UI, music services
│   ├── app/
│   └── gradle/
├── PipeMusicExtractor/    # PipePipeExtractor engine (composite build)
├── fastlane/              # Store metadata
└── README.md
```

The module directories in this fork are `PipeMusicClient` and `PipeMusicExtractor`. If you
already have an older clone, use these new directory names (or rename the old directories) before
running the build. The name of the enclosing checkout directory does not matter to Gradle; it can
still be the upstream name `PipePipe` in an existing working copy. A fresh clone can use
`Banger-Bin` as the checkout directory name.

The Android client includes the new music implementation in:

```text
PipeMusicClient/app/src/main/java/org/schabi/newpipe/music/
├── data/        # Room database, repository and preferences
├── local/       # folder scanning, metadata and import worker
├── playback/    # queue, service, controller and notification
├── stream/      # search, audio selection and download worker
└── ui/          # Compose theme, screens, components and view model
```

## Documentation

| Document | Contents |
| --- | --- |
| [docs/README.md](docs/README.md) | Documentation index |
| [docs/BUILD.md](docs/BUILD.md) | Requirements, SDK setup, Gradle tasks, tests |
| [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) | Modules, data layer, playback, workers, UI |
| [docs/FEATURES.md](docs/FEATURES.md) | Screens, playback, downloads, import, themes |
| [docs/LINKED_PLAYLISTS.md](docs/LINKED_PLAYLISTS.md) | Playlist links, linked-playlist sync, Room v3 migration and tests |
| [docs/PHASE1_NORMALIZED_LIBRARY.md](docs/PHASE1_NORMALIZED_LIBRARY.md) | Room v4 track/audio-file split, repositories, quality scoring and dedupe merge |
| [docs/FAQ.md](docs/FAQ.md) | Known limitations and troubleshooting |
| [docs/RELEASE.md](docs/RELEASE.md) | Versioning, APK variants and publishing |
| [CONTRIBUTING.md](CONTRIBUTING.md) | Workflow, code style and pull requests |
| [TRANSLATION.md](TRANSLATION.md) | Translating app strings |
| [CHANGELOG.md](CHANGELOG.md) | Release history |

Chinese translations of the guides are available under [docs/zh-CN/](docs/zh-CN/README.md).

## Build

Requirements:

- JDK 25
- Android SDK with compile SDK 37 and build tools accepted by the project
- Windows, macOS or Linux

Create `PipeMusicClient/local.properties` if your SDK is not in the default location:

```properties
sdk.dir=/path/to/Android/Sdk
```

Build the debug APK from the repository root:

```bash
cd PipeMusicClient
./gradlew :app:assembleDebug
```

On Windows:

```powershell
cd PipeMusicClient
.\gradlew.bat :app:assembleDebug
```

The APK is written to `PipeMusicClient/app/build/outputs/apk/debug/`. The ABI-split and universal
debug variants are generated by the project configuration. See [docs/BUILD.md](docs/BUILD.md) for
signing, tests and troubleshooting.

Run the unit tests and lint:

```bash
./gradlew :app:testDebugUnitTest :app:lintDebug
```

## Compatibility notes

- The application ID is intentionally still `InfinityLoop1309.NewPipeEnhanced` (with `.debug` for
  debug builds). Changing it would break the existing update channel and installed-data
  compatibility.
- The Java/Kotlin package namespace is still `org.schabi.newpipe` for the same reason. This is a
  source-level compatibility detail, not the product name.
- The Gradle project names and module directories are `PipeMusic`, `PipeMusicClient` and
  `PipeMusicExtractor`. The extractor Maven coordinate is
  `com.github.InfinityLoop1308.PipeMusicExtractor:extractor`.
- The top-level directory name is independent from the Gradle project name. Existing clones may
  still have a `PipePipe` checkout folder; only the module names inside it were changed in this
  rebranding.
- Existing git history and upstream copyright notices are retained. The git submodule names in
  `.gitmodules` may still reference upstream repository names; their checkout paths are updated
  for this fork.

## Known limitations

- Some services require login, cookies, a residential IP address or bot verification. Playback
  and download availability can therefore vary by network and region.
- By default downloads are saved in the app's private storage and are removed when the app is
  uninstalled. If “Ask where to download” is enabled, files are written into the folder you pick
  and remain there independently of the app. Local in-place library files always remain owned by
  you.
- The application is delivered as a debug APK from source; it is not an official PipeMusic,
  PipePipe or NewPipe release.

## License

Banger Bin is a fork of PipeMusic and is distributed under the GNU General Public License v3.0.
See [LICENSE](LICENSE).

Upstream projects:

- [PipePipe](https://github.com/InfinityLoop1308/PipePipe)
- [NewPipe](https://github.com/TeamNewPipe/NewPipe)

All project documentation in this repository is maintained in English.
