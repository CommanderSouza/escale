# Handoff: notes widget, feed, Codes, search in apps, ntfy

Branch `duet/feed-notes-codes-ntfy`, from `main` at `9c7e221`. Written 2026-12-26. Five commits, one for
each piece, and this file. No version was raised.

## Finished

1. **Notes widget: link any note without losing its text** (`1820402`, `ui/launcher/widgets/notes`).
   - Linking opens an existing `.md` with the "open" picker, and the widget shows the file's text. If
     both have a text, it asks.
   - The file is written only to save an edit, and only while it still holds what the edit was made on. If
     it changed elsewhere, the widget asks: keep its own text, the file's, both, or unlink.
   - A file that is gone, not UTF-8 or larger than 512 KB is not written to, and the widget keeps the last
     copy. A file that was emptied does not empty the widget: it asks.
   - The note's title, the file's name without `.md`, stands on top. Long notes end in "Show all".
   - What wiped his notes was not reproduced on his phone. The old code had four ways to do it: the "create
     document" picker offers to replace the picked file; a tap in the text already rewrote the file; an
     empty read, as while a sync writes the file, was taken over and saved back; and a failed write left a
     lock held. All four are gone.
2. **Feed** (`cd736e5`): pulling down at the top refreshes. The cards above the articles are gone, with their
   settings and code. The old key in saved settings is ignored.
3. **Codes** (`8ea09db`): the camera's buttons, the lists, the result and the maker follow the roundness and
   the look rules; square at 0.
4. **Search in PipePipe and Metrolist** (`60b98a8`, `data/search-actions`): two quick actions, under Settings >
   Search > Quick actions while the app is installed. They are **off until switched on**.
5. **ntfy** (`features/ntfy`, `ui/settings/ntfy`): topics on ntfy.sh or an own server, with a login, at once or
   every 15 minutes. How it works: [ntfy.md](ntfy.md). `Secrets.kt` moved from `features/shares` to `core/base`
   and keeps its key, so saved SMB passwords should still open.

## Left out

- **UnifiedPush.** Escale does not replace the ntfy app for apps that get their push messages through it.
- Pictures in ntfy notifications, a sound for each topic, `ntfy://` links, and "broadcast" buttons (on
  purpose: a message from the network should not reach other apps with the launcher's permissions).
- The "Grant" button on the permission banner is still a pill at roundness 0. It is a shared component, used
  on many pages, and was not touched.

## What was checked

- Tests of `app/ui`, `features/ntfy`, `shares`, `feed`, `scan`, `sync`, `data/search-actions` and `core/base` pass.
  `SyncTest.anUnreadableFolderIsLeftAlone` fails when run as root, and passes otherwise.
- Pictures of the notes widget and its settings, the feed settings, Codes and the ntfy pages, light and dark,
  roundness 0 and 24, were looked at.
- `assembleDebug` and the minified `assembleRelease` (unsigned) both build.

**Never tried:** neither build was installed or started, on a phone or an emulator. Nothing met a real Carnet
vault, PipePipe, Metrolist or ntfy server; the ntfy tests talk to a small stand-in server.

## To test, in the release build

Try the notes widget on a copy of a note first.

1. **Notes:** link a note from the Carnet vault: its text stays and its title shows. Edit in the widget and
   look in Carnet; edit in Carnet and look at the widget; do both while the folder syncs. Restart the
   phone: the link still works. A widget that was linked before the update still shows its note.
2. **Feed:** pull down at the top. Scrolling up from further down, and the swipe between feed and home,
   must feel as before.
3. **Codes:** all buttons at roundness 0, with the camera running; torch and picture picker.
4. **Search:** switch both actions on, then search with PipePipe closed and with it open, and in Metrolist.
5. **Network shares:** a share saved before the update still opens without entering its password again.
6. **ntfy:** add a topic and `curl -d "Hello" ntfy.sh/<topic>`. Then: with the screen off for an hour,
   after a restart of the phone, after changing from Wi-Fi to mobile data, with "At once" off, on an own
   server with a login, and with "http" and "copy" buttons. Close Escale and open it: topics and messages are
   still there.

## Next step

Build, go through the list above, and merge. `duet/network` (DNS, firewall, WireGuard), as it stood on GitHub at
`79289dd`, merges with this branch without a conflict; the two were not built together. The branch for task sync
was not on GitHub yet. Later work on both will probably add to the same places as this one, where both sides are to
be kept: the end of both `strings.xml`, `settings.gradle.kts`, `app/app` and `app/ui` `build.gradle.kts`,
`LauncherApplication.kt`, `SettingsActivity.kt`, `IntegrationsSettingsScreen.kt` and the README.
