# Folder sync

How folders on the phone are kept in two-way sync with folders in the WebDAV account, and how shared
files go up to it. The module is `features/sync` (`local.escale.sync`); its settings are in `app/ui`,
under `ui/settings/sync`, and the share target is `ui/sync/CloudShareActivity.kt`. What it does for the
user: [the guide](user-guide/integrations/folder-sync.md).

- **Origin:** this is [Navette for Android](https://github.com/CommanderSouza/navette-android), the
  author's own app, moved into Escale so that it can be retired. The engine,
  `local/navette/sync/` (`Sync.kt`, `WebDav.kt`, `Filter.kt`), is a straight copy that keeps its package
  name, so that fixes go both ways; its rules are those of Navette on the desktop. Its tests
  (`src/test/java/local/navette/sync/`, with `tests/webdav_server.py`) came along with it.
  `FolderSync.kt` is Navette's `Hub`, `SyncService.kt` its service, `Journal.kt` and `Watcher.kt`
  its log and watcher.
- **One account.** Folder sync uses the WebDAV account of `libs/webdav`, the one file search and
  Files use: no second login. A pair's server folder is relative to that account's folder. There is
  no second server: a pair that needs one cannot be made.
- **How it syncs:** each pair is compared by SHA-256 here and ETag on the server against the last
  sync. Text changed on both sides is merged line by line; otherwise the server's version is kept and
  yours is beside it as `name (conflict DATE).ext`. A file deleted on the server goes to the sync
  trash (`Android/data/local.escale.android/files/Trash`, 30 days). A run that would delete more than a
  quarter of the files waits for "Force the sync". The state of each pair (hashes, ETags, base copies,
  listing cache) is in `files/sync/state/<pair>`; the pairs are in `files/sync/pairs.json`, the log in
  `files/sync/log.jsonl`. None of it is in backups.
- **When it syncs:** a `FileObserver` per folder syncs 3 seconds after changes settle; the server is
  checked on the pair's interval (120 s by default, 30 at least) and when the network comes back.
- **Service:** `SyncService` is a "special use" foreground service, as in Navette: the "data sync"
  type is cut off after 6 hours a day on Android 15. It runs while there is a WebDAV account and a pair
  that is not paused, and starts at boot, after an update and when Escale comes to the front. Its
  notification and the problem notices (deletions that wait; a pair failing for half an hour) use
  Escale's palette.
- **Home screen:** `FolderSync.overview()` feeds the sync widget and the line under the clock
  directly, beside [Syncthing](syncthing.md).
- **Files**, the family's file manager, shows the pairs and their state, and can ask for a sync now
  (`SyncedProvider.kt`, [integrations](integrations.md)). It warns before something leaves a synced folder.
- **Upload to cloud:** a share target. Files are opened while the activity lives, then uploaded by
  `CloudUpload` under a short "data sync" foreground service, with a progress notification. The folder
  is made when missing; a taken name gets a number (`name (2).ext`); nothing is replaced. A failure
  is a notification.
- **Import from Navette:** asks Navette's provider for `pairs` (address, user and pairs, never the
  password; Navette 0.5.1 and later) and maps each pair's server folder from Navette's address to
  Escale's account folder (`planImport` in `NavetteImport.kt`). Pairs outside that folder, on another
  server or under another user are left out and named. Imported pairs come in paused: the screen asks
  to uninstall Navette before they are resumed, so that two apps never sync one folder. Navette's sync
  state stays in Navette, so the first sync compares both sides and deletes nothing.

Tests: `gradle :features:sync:testDebugUnitTest` (the engine in memory and against the local test
server, the store and the import mapping).
