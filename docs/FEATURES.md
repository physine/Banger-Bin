# Features and Usage

Banger Bin is the personal app name for this PipeMusic fork: a music player whose project, package
and sync format keep the PipeMusic names for compatibility and attribution. Video playback,
subscriptions, comments and channel pages are not part of the product UI.

Screenshots of the main screens are stored in [`images/screenshots`](images/screenshots); the
[project README](../README.md#screenshots) shows them as a gallery.

## Screens

### Home

A Spotify-inspired launcher. A horizontal row of rounded pills starts with **All** and then each
platform; tapping one opens Search for that service. Below are two-column quick-access tiles for
**Liked Songs**, **Local files** and up to six playlists, followed by horizontal **Recently played**
and **Recently added** rails with square artwork cards. Tapping **Liked Songs** opens a scrollable
favourites list rather than starting playback. There is no app title, greeting or search box on
Home. The shell is dark-first with neutral black surfaces, a flat white-active bottom
navigation bar (Home, Search, Your Library, Playlists, Profile) and a now-playing bar above it.

<img src="images/screenshots/01-discover.png" width="260" alt="Discover screen">

### Search

The search page has a large **Search** title and a white rounded search field. With an empty query
it shows a **Browse all** grid of coloured platform tiles (YouTube, SoundCloud, BiliBili, Bandcamp,
PeerTube, Niconico, media.ccc.de and others), a **Jump back in** rail of your playlists, and recent
searches. Tapping a tile selects that platform and opens the keyboard. Once a query is present, the
platform pills appear for switching and results are paginated; each row offers download and a
context menu. Pasting or sharing a link resolves the track directly. A playlist link opens the
playlist sheet (play/download/save), and the **X** button in the field clears the query and results
at once.

<img src="images/screenshots/02-search.png" width="260" alt="Search screen">

### Library

**Your Library** is a Spotify-style list; library statistics now live in Profile. The header has a
downloads shortcut while downloads are active, a search toggle and an **Add** menu with **Add
folder** and **Add file**. **Add folder** opens the system folder picker and indexes supported audio
files (mp3, m4a, aac, flac, wav, ogg, opus and more) in place through the Storage Access Framework.
No audio is copied into the app. Metadata, embedded artwork, duration, bitrate and the folder
hierarchy are stored; the folder tree is shown under **Folders**, where each scanned root can be
rescanned and each folder can be played. Rescans update changed files, skip unchanged ones and mark
files that disappeared as unavailable while keeping their playlists and statistics. Filter pills:
All, Artists, Genres, Local, Downloaded, Recently added, Favourites, Folders. Multi-selection
enables batch playlist/favourite/delete actions for songs. Removing a local in-place row never
deletes the real file.

**Artists** and **Genres** browse the normalized library. Each list shows song counts and total
duration; tapping an artist opens a page with their tracks, albums and Play all / Shuffle. A genre
page shows its songs, top artists (tappable to open the artist) and albums, again with Play all and
Shuffle. Genres are read from embedded local-file tags and from genre words in online service tags
(Bandcamp, SoundCloud, YouTube keywords); every song also has **Edit genres** in its ⋮ menu, which
replaces the song's genres manually. Genres with no remaining songs are hidden. The **Genres**
browser sorts by all-time listening frequency: the sum of play counts of every song in the genre,
most-listened first with alphabetical ties. Each genre row shows its play count, and the genre
filter chips inside a song listing use the same frequency order for the songs in that listing.

Every song listing — Library lists and Folders, playlist pages, Liked Songs, artist/genre pages,
Downloads and Add songs — has a genre chip row. Its options are limited to genres actually
attached to songs in that listing, with **All genres** first; picking a genre filters the visible
songs, and Play all / Shuffle / tapping a song follow the filtered list. A list whose songs have no
genre labels says **No genres in this list** rather than offering genres from elsewhere.

<img src="images/screenshots/03-library.png" width="260" alt="Library screen">

### Playlists

A Spotify-style list with **Liked Songs** pinned at the top and one row per playlist showing square
artwork, name, track count and a sync icon for linked playlists. Tapping the Liked Songs row opens
a scrollable favourites page with a gradient heart header, play all, shuffle, download all, and the
same song rows/actions as a playlist; the row's own play and shuffle icons still start playback
directly. A
playlist detail page offers play all, shuffle, download all, a per-playlist folder-template rule,
reordering and removal of tracks. Adding a track to a playlist can also create a new playlist on
the spot. Playlists and albums opened from search also support batch download.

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

- Spotify-style now-playing bar directly above the bottom navigation: a taller full-width charcoal
  strip with artwork, title, artist/status, a back/previous arrow, play/pause, next and a thick
  progress line. Tap to open the full player. The quality badge lives in the full player. Swipe
  the bar left or right to change song.
- Full player shows large artwork, a back arrow, title, artist, a visible source/codec/bitrate (or
  Lossless) badge, a draggable progress bar, larger shuffle/previous/play/next/repeat controls,
  an **App volume** slider, plus favourite, add to playlist, download, queue and sleep timer.
  Tap the artist name in the top bar (or the artist line under the title when there is no album) to
  open the artist page. Swipe the artwork left to play the next song or right to play the previous
  one; it follows the finger with a subtle scale/tilt, then slides out or springs back.
- Tapping the artist in the full player opens either the existing local **Artist** page (library
  albums/songs) or an online artist page with albums and top songs from the Deezer catalog. Online
  top songs resolve through the same local-first search and playback pipeline when tapped. Tapping
  a top song starts that song first; the remaining following top songs resolve in the background
  and are appended to the queue in order, so the next song plays instead of the clicked track
  looping by itself. Each top song has a **Download** button, and each album card has a **Download
  album** button. If the online lookup fails or returns no releases, the local artist page is used
  when available.
  Tapping an album card on the online artist page or the local artist page opens an **Album** page
  with the cover, artist, year, track count and track list; tapping a track plays it (local tracks
  directly, online tracks through the normal search pipeline). Online album tracks start the tapped
  song first and append the following tracks in the background; the **Download album** button and
  per-track **Download** buttons queue album/song downloads through the normal download pipeline.
  Back returns to the artist page.
- **App volume** is a persisted ExoPlayer gain from 0–100%, independent of the device's system
  media volume, so quiet listening is possible even when Android's minimum media volume is too
  loud. It applies immediately during playback, survives service restarts, and is also controlled
  by command phrases such as `volume 15`, `volume down`, `mute` and `unmute`.
- The badge describes the audio actually selected: local files are inspected for their codec, and
  remote streams follow the same selection pipeline as ExoPlayer. Source priority in Profile sets
  the order used when a track is available from several sources (cross-source fan-out is a
  follow-up); per-track and per-playlist overrides can be stored in preferences.
- Local playback uses the SAF document URI directly for in-place files; if a file was removed,
  the player shows a “rescan its folder” error instead of trying a remote URL.
- Repeat modes: off (sequential), repeat all, repeat one. Shuffle can be combined with any mode.
- Audio focus: when another app takes over audio, playback pauses rather than ducking. After a
  transient interruption (a call, prompt, navigation or another app's clip) playback resumes when
  focus returns; a permanent hand-off to another media app leaves it paused for the user to start.
- Background playback with a media notification, lock-screen controls and headset buttons.
- The next queued song's stream info is prefetched while the current song plays, so next/auto-advance
  starts without waiting for a fresh extraction; if the prefetch is missing or stale, the normal
  resolver and retry path still applies.
- Sleep timer stops playback after the selected duration.

## Downloads

Before a playlist or multi-song selection is queued, a **Download playlist** dialog offers a
maximum song-length slider from zero (No limit) to the longest selected song. Songs longer than the
chosen limit are skipped so large files do not enter the batch; the dialog shows how many songs fit
the limit before **Download** is enabled.

Failed downloads can be handled together instead of one song at a time. The downloads sheet and
any playlist that contains failed tracks show a **failed downloads** panel with the failed song
titles and **Retry all** and **Delete all**. Retry queues every retryable failed song as one
sequential batch, using the same folder rules (and playlist context when started from a playlist).
In the downloads sheet, Delete asks for confirmation and clears only the failure state, so the
failed entries leave the download
list while the songs remain in the library and playlists; they can be downloaded again. On a
playlist page, Delete asks for confirmation and removes all failed songs from that playlist; the
songs themselves remain in the library and can be added again.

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

## Metadata enrichment

Profile → **Metadata enrichment** connects an optional DeepSeek API key for text-only metadata
cleanup. The screen stores the key encrypted with the device keystore (it is never shown again or
logged), shows a live **Checking API key… / API key accepted / DeepSeek rejected this API key**
status, and sets a monthly token cap. Saving the key issues a free `GET /models` check (no model
tokens are spent) that both verifies the key and loads the models available to the account. The
model is chosen from a dropdown rather than typed; verified account models are listed first, the
current choice is always kept, and fallback choices (`deepseek-chat`, `deepseek-flash`,
`deepseek-v4-pro`) remain available. A transient network/server problem leaves the key saved and
shows an unverified notice with a retry. The screen also shows tokens used this month and songs
waiting. The toggle and **Enrich now** button schedule a WorkManager job only when a key is saved;
background runs prefer Wi-Fi and charging, while Enrich now only needs Wi-Fi. Disabling keeps
pending songs queued for later.

A run sends batches of up to 30 text records (track id, title, uploader, duration, source, optional
embedded tags) to the DeepSeek chat-completions API with temperature 0.1 and JSON output. Audio,
file paths, cookies and stream URLs are never sent. The response is validated before anything is
written:

- Titles are cleaned and the original is preserved in `rawTitle`; uploader noise such as VEVO,
  “- Topic”, Official Video/Audio, Lyrics, HD and Remastered is stripped locally before batching.
- Primary and featured artists are written to the normalized artist tables and the legacy display
  artist; featured artists are stored as FEATURED cross-references.
- Genres are restricted to the canonical whitelist (Pop, Rock, Indie, Alternative, Hip-Hop, UK Rap,
  Drill, Trap, R&B, Soul, Electronic, House, Techno, Drum & Bass, Dubstep, Lo-Fi, Ambient, Jazz,
  Classical, Metal, Punk, Folk, Acoustic, Country, Reggae, Latin, Afrobeat, Soundtrack,
  Spoken/Podcast, Unclassified). Empty or invalid output falls back to **Unclassified**.
- Mix descriptors go only into the version-tag array (Slowed, Reverb, Slowed + Reverb, Remix, Live,
  Acoustic, Instrumental, Karaoke, Cover, Sped Up, Extended, Radio Edit, Demo, Lo-Fi, Edit);
  normalized, deduplicated and never duplicated into genres.
- Album and year are written only when the model returns them; low confidence (< 0.6), missing
  required fields, invalid genres or excess values set **needsReview**.
- Local file year tags are read into the embedded-tag input when present; a null album/year from
  the model preserves the existing stored value instead of erasing it.
- Manually edited fields and manual genres always win. A fully manual track (`metadataSource =
  MANUAL`) is skipped entirely.
- Each input's result is cached by SHA-256 of the normalized title, uploader, duration, source and
  embedded-tag hash, so the same input is not paid for twice. Cached results are revalidated and
  applied without an API call, and identical inputs inside one batch are sent only once with the
  result applied to every matching song.
- If duplicate candidates exist, differing version-tag arrays leave the candidate PENDING for
  review instead of auto-merging.
- HTTP 429/5xx and network failures retry with exponential backoff; WorkManager retries later on
  network/charging constraints. Offline, disabled or cap-reached runs leave raw metadata and
  pending flags untouched.

## Discovery

Home has a **Discover** block below the quick-access tiles, with a refresh icon, pull-to-refresh on
the Home list and three rows:

- **Daily Mixes** — 3–5 local mixes built from canonical genre affinity, artist affinity, plays and
  forgotten favorites (played before, high play count, not heard for 60+ days). Tapping a mix plays
  its queue.
- **Because you played …** — similar local tracks from the same artists/genres as the current or
  last played song. Tapping plays the track; owned cards offer Add to playlist and Upgrade quality
  in their overflow.
- **Fresh for You** — external ideas with a source badge and reason chip. Tap to play; **Bin it**
  downloads through the existing search/download/path-template pipeline. Cards also offer Skip,
  Hide artist and Open source; owned cards show **In Bin** and Add to playlist / Upgrade quality.
  Renewal prioritises new (UNIQUE/VARIANT) entries and moves already-owned songs behind them.
- Tapping a **Fresh for You** or **Because you played** card queues the whole visible row, so the
  next Discover song starts when the current one ends instead of repeating the same track. A
  one-track row does not loop under repeat-all, and a multi-track row continues past repeat-one.

Sources are intentionally limited and never create a second downloader:

- `LocalDiscoveryProvider` uses only offline Room queries (Daily Mixes, Because You Played,
  Forgotten Gems, Radio Seed).
- `ExtractorDiscoveryProvider` uses YouTube related/search, SoundCloud related/chart, and Bandcamp
  tag/search through the existing extractor repositories.
- `FreeMetadataDiscoveryProvider` uses Deezer's public search/related/chart API and, when a free
  Last.fm API key is saved on Profile → Metadata enrichment (encrypted with the device keystore),
  Last.fm `track.getSimilar`, `artist.getSimilar` and `tag.getTopTracks`. Responses are cached for
  12 hours and requests are paced; a missing key simply disables Last.fm.
- `DeepSeekQueryPlanner` is used only when a DeepSeek key is configured and the monthly token cap
  has room. It turns a listening/mood prompt into a strict
  `{queries, genres, era?, excludeVersionTags}` plan, never returns URLs or track ids, caches plans
  by input hash and adds its reported usage to the same monthly token counter as enrichment. No
  audio is sent.

Before an external idea is shown, `DiscoveryResolver` resolves it through the extractor, scores the
title/artist fuzzy match, insists on compatible duration (±5s where both are known) and version
tags, then checks Room. Exact URL matches and same-version/same-duration library matches are
**OWNED**; same-title/artist entries with different version tags are **VARIANT** and never
auto-merged; a unique match is **UNIQUE**. Version tags are parsed conservatively (for example
"Live Forever" is not treated as a Live version). Skip is session-temporary; Hide artist persists.

The Discover snapshot and provider/DeepSeek caches are private JSON files under
`files/discovery/`. `DiscoveryRefreshWorker` runs daily on Wi-Fi
and charging; the app also refreshes an empty/stale cache at startup, while the refresh icon or a
pull-down gesture on Home refreshes immediately. Each refresh advances a persisted rotation through
the current song, other recently played artists and a couple of top genres, so Fresh for You keeps
surfacing different songs instead of asking providers for the same seed forever. A manual
refresh bypasses the 12-hour metadata cache and DeepSeek query-plan cache (still respecting the
monthly token cap); automatic refreshes keep the caches. Offline refreshes rebuild local mixes and
keep the cached Fresh row; an empty cache shows a hint instead of crashing. No P2P, social feed,
server backend, scrobbling UI, new bottom tab or separate Discovery page was added.

## Commands

Banger Bin has an in-app command console. A mic/command icon sits in the Home and Library top bars;
long-pressing the mini-player opens the same bottom sheet. The sheet has a text field, an Android
speech button, recent commands, example chips and a settings gear.

- **Offline fast path** (`CommandLocalParser`): play/pause/resume/next/previous/stop, volume/mute,
  sleep timer set/cancel, shuffle/repeat, `play …`, `play album …`, `search …`, `play next …`,
  `add … to queue`, `clear the queue`, `bin this`/`delete this song`, `download this`,
  like/unlike, common `create playlist …` phrasings, `open`/`rename`/`delete playlist …`,
  `add … to playlist …`, `remove … from playlist …`, `add … to my library`,
  `rename/change title|artist|album|genre …`, `show me albums from <artist>`,
  `download <artist>'s <album> album` (including several named albums), `download albums by
  <artist>`, `make a … mix, no slowed`, library filters, tag edits and `radio from this song`.
  It needs no network or API key.
- **DeepSeek planner**: commands the fast path cannot express go to the configured DeepSeek model.
  Only the command text and minimal context (current title/artist, source names, canonical genres
  and an empty plugin list) are sent. The model must return strict JSON with an allowlisted intent,
  canonical genre/version vocabularies and confidence; invalid plans are rejected. The planner
  respects the DeepSeek monthly token cap and records usage. Without a key or with the parser
  disabled, the sheet shows that the command needs the AI parser. The extended schema covers
  arbitrary artist playlists, create-and-play, playlist CRUD, song CRUD and album
  listing/downloads, so phrasing that the local fast path does not recognize is still mapped to a
  validated operation rather than only generic search.
- **Confirmation**: create-playlist, mix, bin/delete-track, delete-playlist and lossless/batch
  download actions show a preview with the resolved track count or target before running. The
  sheet displays progress (“Searching Mallgrab…”, “Creating …”) and can be cancelled. A settings
  toggle controls confirmation for destructive song/playlist/queue actions; clearing the queue
  always previews, and large playlist/mix actions always preview. Rename, add/remove-from-playlist
  and edit-metadata actions support Undo.
- **Resolution**: Room is searched with normalized/fuzzy title, artist and version tags; the
  search then falls back to the selected extractor source. Requested version tags must match
  exactly, excluded tags are never added, and untagged variants are not silently accepted.
  When 2–3 candidates share a normalized title but belong to different artists, the sheet shows a
  short choice list before playing or queueing; external choices are inserted into Room only after
  selection. Other queries queue the ranked matches.
- **Playlists and mixes**: remote candidates become normal Track rows only on Confirm; membership
  adds existing Track IDs (no duplicate AudioFiles). Playlist creation opens the playlist and shows
  an Undo snackbar action; MIX combines local library tracks with the cached discovery feed and
  honors duration, track count, mood/genre preference, excluded version tags and no-repeat.
  CREATE_PLAYLIST accepts **any artist** (resolved through the local library and then the
  extractor; default 20 songs, named `"<Artist> Playlist"` or `"<Artist> Top Songs"` when the
  request says top songs). Artist search prefers official/Topic channels and filters out
  compilations, top-N videos, long mixes and full albums before creating the playlist; locally
  known artists are fuzzy-matched so small voice-transcription errors can still resolve. It also
  accepts genre, year/decade (`2016`, `90s`, `2010s`), liked, most-played, recently-added,
  current-queue and radio sources; year/decade filtering uses track years from local metadata.
  Saying “… and start playing it” creates the playlist **and** starts playback in one command.
- **Playlist CRUD**: open/show, rename, delete (with Undo recreating the playlist and its tracks),
  add song(s), and remove song(s). `ADD_TRACK` adds a song from local/extractor search to the
  library and can optionally also add it to a playlist. Removing the playing song still follows
  the normal live-queue rules.
- **Song CRUD**: add a song from search, edit title/artist/album/genre/version tags/favorite,
  and delete (bin) a song. Edits and deletions show previews when confirmation is enabled or the
  AI is unsure; supported changes and Undo restore the previous metadata.
- **Album browsing and downloads**: `show me albums from Skepta` opens a tickable album list in
  the command sheet; selecting albums and tapping **Download selected** resolves every track
  through local search and the normal extractor/download queue. `download Skepta's Konnichiwa
  album` and multiple named albums (`…'s Konnichiwa and Ignorance Is Bliss albums`) show a
  preview with album/track counts first. Album metadata comes from Deezer's public catalog
  (artist → albums → track list); no audio is uploaded, and each track still becomes a normal
  Room track only when the download is queued. Commands are capped at 8 albums / 120 tracks at a
  time and report any track that could not be matched.
- **Downloads and binning**: `download this` reuses the normal WorkManager/path-template pipeline;
  `download the flac` / lossless upgrade checks the library and searches Bandcamp for a matching
  lossless source. `bin this and download the flac` confirms, removes the track from the library,
  playlists and live playback queue (local in-place files are not deleted; removing the playing
  track advances to the next queued song), then starts the lossless search.
- **Search**: plain `search …` checks local title/artist/album matches first. If there are local
  hits, the Library opens with a command-filter chip and the snackbar offers **Open search** for the
  online sources; otherwise the Search tab opens with the query. `search local …` always stays
  local, and naming YouTube/SoundCloud/Bandcamp goes straight to that source.
- **Filters, tags and radio**: `show my flac tracks`, `missing genre`, `downloaded last week` and
  `artists I haven't played in 3 months` open Your Library with a clearable command-filter chip.
  `set genre of this track to …` and `mark version as Live` update metadata manually (undo
  available). `radio from this song` seeds a queue from the current track, similar local tracks and
  cached discovery ideas.
- **Voice**: Android SpeechRecognizer with an `RECORD_AUDIO` permission request. Final transcripts
  with confidence below 0.6 (or noisy partials) are left in the field with a short clarification
  instead of running. Text always works; voice can be disabled in the sheet settings.
- **History/settings**: `command_history` stores raw text, transcript source, plan JSON, executed
  flag and timestamp. The sheet lists recent commands, can reinsert one for editing, and can clear
  history. Settings cover voice input, DeepSeek command parser and confirm-destructive; all are
  local preferences. When a DeepSeek key and monthly cap are configured, the command-sheet settings
  show the remaining tokens for the current month; the full DeepSeek screen shows used, cap and
  remaining together.

The command engine executes only the allowlisted intents and existing player/repository actions;
it cannot edit code, start an external server or upload audio.

## Storage and backup

In-place local library files are never copied: the library stores document URIs and small cached
artwork thumbnails, so the audio remains in your SAF folders and survives uninstall. Downloads made
with app-private storage live under `files/music`; downloads made with “Ask where to download”
live in the folder you picked. App-private files and cached artwork are excluded from Android cloud
backup and are removed on uninstall. Removing a local in-place row only forgets the library entry;
removing a download removes the file the app wrote. Back up anything important in external folders
independently of the app.

## Appearance

The shell is dark-first by default (light/system remain selectable). Dark mode uses neutral nearly
black surfaces (#121212 with charcoal cards) regardless of the chosen accent, so every preset keeps
the Spotify-inspired shell. Nine preset themes (including the default **Emerald** for new installs),
a custom accent colour with an HSV picker and hex input, light, dark, system and AMOLED modes,
Android 12+ dynamic colour and optional artwork-based tinting are available. All choices persist
across restarts. The launcher icon is an original bin-wearing cat mascot in a black/green palette,
with adaptive, legacy and monochrome variants. No Spotify or Napster logos, artwork, audio or
trademarks are included, and Banger Bin is not affiliated with either service.

<img src="images/screenshots/04-theme.png" width="260" alt="Theme and appearance settings">

## Permissions

| Permission | Why |
| --- | --- |
| Internet | Search, streaming, downloads and optional DeepSeek metadata enrichment |
| Foreground service / media playback | Background playback and the media notification |
| Notifications (Android 13+) | Playback controls and download progress |
| Post notifications | Download and import progress |
| Microphone (only when voice is used) | Android SpeechRecognizer dictation for the command sheet; requests permission at the mic button |
| Storage access framework folder access | Scanning an existing local library in place and, only when chosen, writing downloads into a folder you pick |

The app never asks for broad read access to shared storage; local scan and download-folder access
both use the system picker and persisted URI grants.
