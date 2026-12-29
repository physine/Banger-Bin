# Frequently Asked Questions

## General

### Is Banger Bin affiliated with PipeMusic, PipePipe or NewPipe?

No. Banger Bin is a personal app name for a fork of PipeMusic. PipeMusic is an independent fork of
PipePipe, which is itself a fork of NewPipe. Upstream copyright notices and the GPL-3.0 licence are
preserved. The project, package, sync format and update channel still use the PipeMusic names.

### Why is the application ID still `InfinityLoop1309.NewPipeEnhanced`?

Changing it would break the existing update channel and make already downloaded data invisible to
the app. The ID and the `org.schabi.newpipe` package namespace are compatibility details, not the
product name. The app is labelled **Banger Bin**.

### Why does the release contain a debug APK?

The published build is produced from source with the standard debug signing key so that it is
installable without a private keystore. Functionally it is the same application; only the signing
key and the application ID suffix differ. Build your own signed release if you need a stable
application ID.

## Playback

### A service returns no results or playback fails

Some services require cookies, a login, a residential IP address or bot verification. Availability
therefore depends on your network and region. Try another service, or open the same track through a
different network.

### Playback stops after a while

Stream URLs expire. The app re-resolves the URL once and resumes at the previous position. If the
service keeps rejecting the request, wait and retry, or download the track for offline playback.

### The notification disappeared

Android may kill background services on devices with aggressive battery optimisation. Exempt
Banger Bin from battery optimisation in the system settings.

### Bluetooth or headset buttons do not work

Media buttons require an active media session. Start playback once after installing the app, and
grant the notification permission on Android 13 and above.

## Downloads and local folders

### A download fails

Common causes: the service does not expose a downloadable audio stream, the URL expired, the
request was rate limited, or the chosen SAF folder no longer allows writes. Retry from the
downloads sheet or pick the folder again in **Profile → Download paths**. HLS-only sources are
handled through FFmpeg when possible. Audio is remuxed or extracted with stream copy, never
re-encoded.

### How do I browse or play music by artist or genre?

Open **Your Library** and pick the **Artists** or **Genres** filter pill. Tap a name to open its
page; **Play all** starts every song in that group and the shuffle button randomizes them. Artist
pages list albums and their tracks; genre pages also show top artists, which open their artist page.

Genres come from embedded local-file tags and from known genre words in online service tags. A
YouTube video often has no reliable genre metadata, so its genres can be empty. Use the **⋮**
menu on any song and choose **Edit genres** to add or replace them (comma-separated, e.g.
`Hip-Hop, R&B`). Your manual genres stay in place when local folders are rescanned.

Inside any song listing (Library, Folders, a playlist, Liked Songs, an artist/genre page, Downloads
or Add songs), the genre chip row is contextual: it only offers genres attached to songs in that
listing, plus **All genres**. Pick one to filter the list; Play all and Shuffle then act on the
filtered songs. If none of those songs have genre labels, the row reads **No genres in this list**.
Genres are sorted by listening frequency: Your Library → Genres uses the all-time play count of all
songs in each genre (most played first, alphabetical on ties), and each listing's genre chips use
the same play-count order for the songs in that listing. Each genre row shows its total plays.

### Can DeepSeek clean up messy titles, artists and genres?

Yes, optionally. Open Profile → **Metadata enrichment**, save a DeepSeek API key, choose the model
from the dropdown and set a monthly token cap, then enable it. Saving the key runs a free
`GET /models` check: the screen reports **API key accepted** and loads the models available to the
account; a bad key is reported as rejected and removed, while a network problem leaves it saved as
unverified. The current model choice is kept and fallback model ids remain selectable. The app
sends batches of text
metadata only — titles, uploaders, durations, sources and optional embedded tags. It never sends
audio, file paths, cookies or stream URLs. Cleaned titles, primary/featured artists, whitelist
genres, version tags and optional album/year are written back; the original title is kept as
`rawTitle`. Results are cached by input hash so the same input is not paid for twice, and manual
edits always win. Tracks with low confidence or invalid genre output are marked for review. The key
is encrypted with the device keystore and is never shown or logged. Background work prefers Wi-Fi
and charging, and **Enrich now** runs on Wi-Fi when you choose.

### Where are downloads saved?

By default under the app-private `files/music` directory, using the audio template in
**Profile → Download paths** (default `{source}/{artist}/{album}/{title}`). Per-playlist and
per-channel rules can override the template. With **Ask where to download** enabled, the app asks
once for a single song and once for a whole playlist/batch, then writes into the selected SAF
folder. App-private downloads are removed when the app is uninstalled or cleared; files in a
folder you picked stay there.

### My local files disappeared

In-place local files are not copied into app storage and are never deleted when you remove their
library rows. A file that was moved or deleted outside the app is marked **File unavailable** after
its folder is rescanned; restore it and rescan to make it playable again. Only app-private
downloads and cached artwork are removed on uninstall. Local in-place folders keep their files,
and the audio remains in your own storage.

### Adding a local folder is slow

Scanning is recursive and reads metadata and embedded artwork for each audio document; nothing is
copied. Very large folders take time; keep the app in the foreground until the progress completes,
or cancel and add smaller subfolders. Use **Library → Folders → Rescan** to pick up changes.

## Appearance

### The theme resets after a restart

Preferences are stored in the app's private SharedPreferences. If they reset, the app data was
cleared or the device blocked writes. Reapply the theme once; it should then persist. New installs
start in the dark theme; light, system and AMOLED remain available in the theme settings.

### Dynamic colour is not available

Dynamic colour requires Android 12 or newer and a launcher that supports it. The app falls back
silently to the selected preset theme.

## Privacy

### What is logged?

Only service IDs, track IDs and error types, under the tags `MusicPlayer`, `MusicSearch`,
`MusicImport` and `MusicDownload`. Cookies, signed stream URLs and user file paths are never
logged.

### Does the app upload my library?

No. The library, playlists and history stay on the device.

## Building

See [Build and development](BUILD.md). The most common problems are a missing
`local.properties` and a JVM older than Java 25.
