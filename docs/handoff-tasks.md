# Handoff: task sync

By a Duet session, on `duet/tasks`. The other half, showing the tasks in Calendar, is `docs/handoff-tasks.md` on the
branch of the same name in `calendar-android`. Either works without the other.

## Finished

- **Task lists of a CalDAV account** sync like its calendars and address books, under Settings > Integrations >
  Calendars, contacts and tasks. They go into the Tasks.org app (15.12 or newer) as local lists of it.
  [dav.md](dav.md#tasks) says how it works, [the guide](user-guide/integrations/calendars-contacts.md#tasks) what it does.
- A calendar that takes events and tasks is found twice, as a calendar and as a task list, so collections are now told
  apart by kind and address (`DavCollection.key`).
- New code: `features/dav/.../tasks` and `sync/TaskSync.kt`. A new file on the phone: `tasks.db`.

## Why through Tasks.org's own interface

DAVx5 writes into Tasks.org's OpenTasks store. Tasks.org shows only the lists there of the sync apps in a list in its code
(`OpenTaskProvider`), and Escale is not in it. So Escale uses the content provider that Tasks.org opened to other apps in
15.12. It is marked `v0`, unstable: when task sync breaks after a Tasks.org update, look at its changelog first. All of it is
behind `TasksApp.kt`. The other way would be to ask Tasks.org to add `local.escale.dav` to its list, and then to write
into the OpenTasks store as DAVx5 does.

## How it was tested

- The 40 tests of the `tasks` package pass, 39 of them on an emulator with Android 11 and the last one on the JVM. They use a
  stand-in for Tasks.org's provider, written after its documentation, and a stand-in server.
- The debug app was built without Syncthing (`-x :features:syncthing:buildSyncthing`) and run on an emulator with Android 12,
  with the stand-in as a separate app and a real Radicale server: adding the account, turning on a task list, the permission,
  the list arriving, and a changed title reaching the server. A calendar with events and tasks shows up under both headings.

Not tried: the real Tasks.org app, Nextcloud, a release build, and the pt-BR texts on the screen. The tests did not run in
Robolectric here, because Maven Central refused the Android image that they need.

On a narrow phone the title "Calendars, contacts and tasks" is cut off at the top of its page.

## To test on a phone

Changes how data is stored, so please use the release build, and an account or a list that you can lose first.

1. Sync now, then turn on a task list. It should ask for Tasks.org's permission and fill a list there: titles, notes,
   dates, priority, tags, reminders, repeats and subtasks.
2. In Tasks.org: add, change, complete and delete tasks, and move one to another synced list. With Escale running, the
   server has them after about 15 seconds.
3. Change the same task on the server and on the phone before a sync. Both changes should be there afterwards.
4. Complete a task that repeats, on either side.
5. Turn the list off. It leaves Tasks.org, and the server keeps it. Turn it on again.
6. If Tasks.org or DAVx5 already syncs the same list, Escale should refuse it with a message, not show it twice.
7. Clear Tasks.org's data and sync: the tasks come back, and nothing is deleted on the server.
8. Without Tasks.org, or with an old one, the account's page offers to install it.

## Known limits

- Places, the manual order, collapsed subtasks, random and snoozed reminders and "repeat from completion" are not synced.
- Tasks added to a read-only list stay on the phone.
- Changes in Tasks.org reach the server at once only while Escale runs, and otherwise with the next regular sync.

## Next step

Run the tests in Robolectric (`gradle :features:dav:testDebugUnitTest`), test on a phone, and merge.
With `duet/feed-notes-codes-ntfy` and `duet/network`, only the README conflicts: keep the lines of both sides.
