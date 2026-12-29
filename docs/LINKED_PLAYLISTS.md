# Linked Playlists and Search Clear

This feature lets a YouTube playlist link (or a playlist link from another service supported by
PipeMusicExtractor) be opened from the Banger Bin search bar, then played, downloaded, or saved as
a local playlist that follows the remote playlist over time.

## Behaviour

1. Paste a playlist link into Search and press Enter or the search icon. The existing link button
   (**Open link**) also works. Track links continue to resolve directly.
2. The playlist sheet lists the remote playlist name and songs:
   - **Play all/selected** and **Download all/selected** work as before.
   - **Save playlist to library** creates a local playlist whose default name is exactly the remote
     playlist title. The action then becomes **Sync playlist now**.
3. The saved playlist appears in Playlists with a sync badge. Its detail page shows
   **Synced with YouTube** and the last sync time, plus **Sync now**.
4. A periodic WorkManager job refreshes linked playlists every 12 hours while the device has
   network access. Each sync fetches up to 500 songs (the same limit as the link sheet).
5. A refresh mirrors remote additions, removals and ordering. Songs added to the playlist by hand
   are kept after the remote songs; a manual local rename is preserved. If the user has not
   renamed the playlist, the local name follows the remote title.
6. A failed, partial or empty remote fetch never clears the existing playlist. Removed remote songs
   leave the playlist but stay in the library.
7. The search box has an **X** button while it contains text. Pressing it clears the query, cancels
   any search in flight and returns to recent searches.

## Database migration

`MusicDatabase` moves from version 2 to 3 (`MIGRATION_2_3`, exported schema
`app/schemas/org.schabi.newpipe.music.data.db.MusicDatabase/3.json`):

```sql
ALTER TABLE music_playlists ADD COLUMN remoteKey TEXT;
ALTER TABLE music_playlists ADD COLUMN remoteServiceId INTEGER;
ALTER TABLE music_playlists ADD COLUMN remoteUrl TEXT;
ALTER TABLE music_playlists ADD COLUMN remoteName TEXT;
ALTER TABLE music_playlists ADD COLUMN lastSyncedAt INTEGER NOT NULL DEFAULT 0;
CREATE UNIQUE INDEX IF NOT EXISTS `index_music_playlists_remoteKey`
    ON `music_playlists` (`remoteKey`);
ALTER TABLE music_playlist_tracks ADD COLUMN remoteManaged INTEGER NOT NULL DEFAULT 0;
```

Existing playlists migrate as ordinary local playlists (`remoteKey` NULL, `remoteManaged` 0), so
no existing membership changes meaning.

## Files

- `music/linked/PlaylistLinks.kt` — link detection, normalization, YouTube playlist ID extraction
  and canonical key/URL.
- `music/linked/LinkedPlaylistMerge.kt` — pure remote/manual membership and title merge rules.
- `music/linked/LinkedPlaylistSyncer.kt` — paginated remote fetch, track registration, Room apply,
  and the shared sync mutex.
- `music/linked/LinkedPlaylistSyncWorker.kt` — 12-hour periodic network-constrained worker and
  scheduling entry point.
- `music/data/db/Entities.kt`, `MusicDaos.kt`, `MusicDatabase.kt` — Room v3 fields, indexes, DAO
  queries and migration.
- `music/data/MusicRepository.kt` — linked-playlist lookup, transactional apply and defaults.
- `music/sync/RoomSyncLocalStore.kt` — preserves `remoteManaged` across GitHub sync.
- `music/MusicGraph.kt`, `ui/MusicMainActivity.kt` — syncer wiring and periodic worker scheduling.
- `ui/viewmodel/MusicViewModel.kt` — link resolution, sheet save/sync state, manual sync.
- `ui/screens/SearchScreen.kt` — automatic link submit, playlist hint, clear button.
- `ui/components/Sheets.kt` — save/sync button in the playlist sheet.
- `ui/screens/PlaylistsScreen.kt` — linked badge on playlist cards.
- `ui/screens/PlaylistDetailScreen.kt` — linked sync row and last-sync time.
- `ui/MusicApp.kt` — callbacks and feedback.
- `res/values/strings_music.xml` — English strings.
- `test/.../LinkedPlaylistTest.kt` — canonical link, merge, manual-add and name-rule tests.

## Tests

JVM unit tests:

```powershell
cd PipeMusicClient
.\gradlew.bat :app:testDebugUnitTest
```

Pre-PR check:

```powershell
.\gradlew.bat :app:assembleDebug :app:testDebugUnitTest :app:lintDebug
```

Manual device test (requires a public YouTube playlist and network):

1. Install the debug build, open **Search**.
2. Paste `https://www.youtube.com/playlist?list=...`, press Enter. Confirm the playlist name and
   songs appear in the sheet.
3. Check **Play all** starts a song from the list; check **Download all** queues the songs with
   the playlist name used for download rules.
4. Tap **Save playlist to library**. Confirm the toast reports the saved name/song count and the
   button becomes **Sync playlist now**.
5. Close the sheet, open **Playlists**. Confirm the playlist has the exact YouTube title and a
   sync badge. Open it; confirm **Synced with YouTube**, a last-sync time, track list and
   **Sync now**.
6. Tap **Sync now**; confirm the row shows **Syncing playlist…** and the last-sync time updates.
7. Add a hand-picked local or downloaded song to the playlist. Remove a different song from the
   remote playlist and add one new song on YouTube. Tap **Sync now**; confirm the remote removal
   and addition are mirrored and the hand-picked song remains.
8. Rename the playlist locally, change the remote title, sync again; confirm the local rename is
   kept. On a fresh save, confirm the default name is the remote title.
9. Clear the search field with the **X** while it has text and while a search is loading; confirm
   the text and results clear and recent searches return.
10. Start a sync, then enable airplane mode before it finishes; confirm the current playlist is
    unchanged and an error is reported. Turn networking back on and retry.

The periodic refresh can be inspected in WorkManager's `pipemusic-linked-playlist-sync` unique
periodic work (12-hour interval, network connected). It does not run while the app is force-stopped
by the user; it resumes on the next app start.

## Risks and follow-ups

- YouTube rate limits or anti-bot checks can make a background refresh fail; the job retries on
  the next WorkManager run. Only a successful, complete fetch is applied.
- Playlists longer than 500 songs mirror only the first 500, matching the existing link sheet.
- The link metadata and remote-managed flags are device-local. GitHub sync carries the local
  playlist contents (format version 1 unchanged) but not the remote link itself, so another
  device sees a normal local playlist until it saves the link too.
- Manual reordering of a linked playlist is overwritten by the next refresh (remote order wins);
  manual additions remain. This is intentional mirror behaviour.
- Removing the local linked playlist stops future refreshes. Re-saving the same canonical remote
  link creates it again with the remote title.
