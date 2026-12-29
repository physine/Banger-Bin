# Features and Usage

Banger Bin is the personal app name for this PipeMusic fork: a music player whose project, package
and sync format keep the PipeMusic names for compatibility and attribution. Video playback,
subscriptions, comments and channel pages are not part of the product UI.

Screenshots of the main screens are stored in [`images/screenshots`](images/screenshots); the
[project README](../README.md#screenshots) shows them as a gallery.

## Screens

### Home

A compact launcher with only the platform shortcuts, laid out as wrapping chips. Tapping a platform
opens Search for that service; **All** opens Search with the default service. There is no greeting,
brand heading, search box or media carousel on Home — those live in the Search, Library and
Playlists tabs, the mini-player and Profile. The shell is dark-first with a docked bottom navigation
bar (Home, Search, Library, Playlists, Profile) and a mini-player above it.

<img src="images/screenshots/01-discover.png" width="260" alt="Discover screen">

### Search

Type a query to search the selected service. Use the service chips to switch between YouTube,
SoundCloud, Bandcamp, BiliBili, Niconico, PeerTube, media.ccc.de and the other services provided by
the extractor. Results are paginated; each row offers download and a context menu. Pasting or
sharing a link into the app resolves the track directly. A playlist link opens the playlist sheet
(play/download/save), and the **X** button in the field clears the query and results at once.

<img src="images/screenshots/02-search.png" width="260" alt="Search screen">

### Library

Shows track count, total duration and storage used. **Add folder** opens the system folder picker
and indexes supported audio files (mp3, m4a, aac, flac, wav, ogg, opus and more) in place through
the Storage Access Framework. No audio is copied into the app. Metadata, embedded artwork, duration,
bitrate and the folder hierarchy are stored; the folder tree is shown under **Folders**, where each
scanned root can be rescanned and each folder can be played. Rescans update changed files, skip
unchanged ones and mark files that disappeared as unavailable while keeping their playlists and
statistics. Filters: All, Local, Downloaded, Recently added, Favourites, Folders. Multi-selection
enables batch playlist/favourite/delete actions for songs. Removing a local in-place row never
deletes the real file.

<img src="images/screenshots/03-library.png" width="260" alt="Library screen">

### Playlists

Favourites plus user playlists shown as a mosaic grid. A playlist detail page offers play all,
shuffle, download all, a per-playlist folder-template rule, reordering and removal of tracks.
Adding a track to a playlist can also create a new playlist on the spot. Playlists and albums
opened from search also support batch download.

A playlist link can be saved as a linked local playlist named after the remote playlist. Its
remote songs are mirrored in remote order (additions, removals and reordering), while manual
renames and songs added by hand are kept. Linked playlists refresh every 12 hours in the
background and on demand with **Sync now**; they are marked with a sync badge on the grid and show
the last sync time in their detail page.

### Profile

Header with library statistics, a live theme preview that opens the theme sheet, and settings for
appearance, download quality, **Source priority**, **Download paths** (audio/video templates,
“Ask where to download”, playlist rules and channel rules), playback/storage, language, accounts,
GitHub sync, supported services, open source licences and version information.

## Playback

- Docked mini player directly above the bottom navigation with artwork, title, artist/status, a
  compact codec/bitrate badge, play/pause, next and a thin progress line. Tap to open the full
  player.
- Full player shows large artwork, title, artist, a visible source/codec/bitrate (or Lossless)
  badge, a draggable progress bar, shuffle, previous, play/pause, next and repeat, plus favourite,
  add to playlist, download, queue and sleep timer.
- The badge describes the audio actually selected: local files are inspected for their codec, and
  remote streams follow the same selection pipeline as ExoPlayer. Source priority in Profile sets
  the order used when a track is available from several sources (cross-source fan-out is a
  follow-up); per-track and per-playlist overrides can be stored in preferences.
- Local playback uses the SAF document URI directly for in-place files; if a file was removed,
  the player shows a “rescan its folder” error instead of trying a remote URL.
- Repeat modes: off (sequential), repeat all, repeat one. Shuffle can be combined with any mode.
- Background playback with a media notification, lock-screen controls and headset buttons.
- Sleep timer stops playback after the selected duration.

## Downloads

Downloads run as foreground work and survive leaving the screen. A playlist or other batch is
downloaded by one worker song after song, so Android is not asked to start dozens of foreground
workers at once; cancelling one song skips just that song. Progress, cancel and retry are shown in
the downloads sheet. If a process death or a stopped worker leaves a row stuck as queued or
downloading, opening the app checks WorkManager and turns the orphaned row into a retryable
“interrupted” failure. When a service exposes a direct audio stream, the original container and
codec are kept; otherwise the audio track is extracted or remuxed with FFmpeg using stream copy
(`-c:a copy`). Audio is never re-encoded.

Files are staged and then committed using the configured audio template, for example
`{source}/{artist}/{album}/{title}` or `{playlist}/{artist} - {title}`. Placeholders are `{source}`,
`{artist}`, `{album}`, `{title}`, `{playlist}` and `{channel}`. Names are sanitised for illegal
characters, reserved Windows names, trailing dots, length and traversal; collisions get
` (2)`, ` (3)` suffixes. A separate video template is stored for future video downloads.

Per-playlist rules (set on the playlist or in Download paths) beat per-playlist-name rules, which
beat per-channel rules, which beat the global audio template. With **Ask where to download**
enabled, a single song opens the system folder picker once; a playlist or other batch opens it
once and the queued batch writes into that same SAF tree. Downloads stay in app-private
`files/music` (and artwork in `files/artwork`) unless a SAF folder was picked. Retry after a batch
may fall back to the channel/global rule because the playlist context is not persisted on the
track.

## First launch

A short guide introduces the app and lets you pick the language, a theme and, optionally, GitHub
sync. Every step can be skipped; the guide can be shown again from Profile → About → Welcome guide.

## GitHub sync

Profile → Cloud sync → GitHub sync keeps playlists and favourites in a GitHub repository of your own:

1. Create a personal access token: a classic token with the `repo` scope, or a fine-grained token
   with read/write access to Contents (and Administration if the app should create the
   repository). The “Create a token on GitHub” button opens a prefilled page.
2. Enter the repository: a name (`pipemusic-sync` by default, created as a **private**
   repository if it does not exist) or `owner/name` of an existing repository.

The library is stored as readable JSON in `pipemusic/library.json`. Syncs run on start, shortly
after playlist changes and when you come back to the app, or with “Sync now”. Changes from
several devices are merged; songs added anywhere are kept and songs removed anywhere are removed.
Only online songs are synced: downloads and imported files stay on the device. The token is
stored encrypted on the device and only sent to GitHub; “Disconnect” removes it.

## Storage and backup

In-place local library files are never copied: the library stores document URIs and small cached
artwork thumbnails, so the audio remains in your SAF folders and survives uninstall. Downloads made
with app-private storage live under `files/music`; downloads made with “Ask where to download”
live in the folder you picked. App-private files and cached artwork are excluded from Android cloud
backup and are removed on uninstall. Removing a local in-place row only forgets the library entry;
removing a download removes the file the app wrote. Back up anything important in external folders
independently of the app.

## Appearance

The shell is dark-first by default (light/system remain selectable). Eight preset themes, a custom
accent colour with an HSV picker and hex input, light, dark, system and AMOLED modes, Android 12+
dynamic colour, and optional artwork-based tinting on the player screen. All choices persist
across restarts. No Spotify logos, assets or trademarks are included; only generic dark-music-app
layout patterns are used.

<img src="images/screenshots/04-theme.png" width="260" alt="Theme and appearance settings">

## Permissions

| Permission | Why |
| --- | --- |
| Internet | Search, streaming and downloads |
| Foreground service / media playback | Background playback and the media notification |
| Notifications (Android 13+) | Playback controls and download progress |
| Post notifications | Download and import progress |
| Storage access framework folder access | Scanning an existing local library in place and, only when chosen, writing downloads into a folder you pick |

The app never asks for broad read access to shared storage; local scan and download-folder access
both use the system picker and persisted URI grants.
