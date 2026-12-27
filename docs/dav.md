# Calendar, contact and task sync

How the sync works. The module is `features/dav` (`local.escale.dav`); its settings are in `app/ui`,
under `ui/settings/dav`. What it does for the user:
[the guide](user-guide/integrations/calendars-contacts.md).

- **Origin:** the sync code comes from [DAVx5](https://github.com/bitfireAT/davx5-ose), as
  adapted copies in `remote/`, `local/` and `sync/`. The requests are made by dav4jvm. `libs/synctools`
  is DAVx5's own library, which turns iCalendar and vCard into Android's rows and back. Fixes are
  picked by hand: its README names the commit it is at. Subscriptions follow the idea of ICSx5.
- **Accounts:** Android wants an owner for each calendar and contact. Every server account is an
  Android account (`local.escale.dav`) that owns its calendars and keeps the password, every address
  book is one of its own (`local.escale.dav.contacts`), and one more owns all subscriptions
  (`local.escale.ics`). The rest is in `dav.json`, in the app's private files.
- **A sync** (`sync/CollectionSync.kt`) sends local changes first, then fetches the server's. Where
  both changed, the server wins. With a limit on past events, calendars are listed and compared by
  ETag; address books, and calendars without the limit, ask for the changes only (RFC 6578).
- **When:** Android calls the sync adapter about half a minute after an edit. WorkManager syncs every
  few hours. "Sync now" also reads the list of calendars again and compares everything.
- **Care with data:** a calendar missing from the server's list is only dropped here when the server
  says it is gone (404 or 410). A subscription that answers with something other than a calendar
  keeps its old events.
- **Certificates:** the phone's authorities and those the user installed.
- **Time zones:** Android has no custom zones, so an event's own zone becomes the system zone with
  the same name or the same rules (`SystemZoneFinder`).

## Tasks

- **Where they are kept:** Android has no storage for tasks, so they go into Calendar, Escale's
  companion app, which keeps tasks of its own. Its content provider answers only Escale
  (`tasks/TasksApp.kt`, [integrations.md](integrations.md#tasks)).
- **Lists:** each task list on the server is a list in Calendar with a `key` that says which one it
  is. A calendar that takes both events and tasks is offered twice, as a calendar and as a task list.
- **What changed:** Calendar does not tell, so `tasks/TaskStore.kt` (`tasks.db`) remembers each task
  as it was after the last sync, and the server's file. A list is scanned and compared with that
  before a sync. Only the fields that changed are written into the server's file, so what Calendar
  does not know stays in it.
- **Where both changed**, each side's changes are kept. Where both changed the same field, the
  phone's stays. A task changed on one side and deleted on the other comes back.
- **Writing only writes:** completing a task through the provider neither completes its subtasks nor
  moves one that repeats to its next date. Calendar does that for what someone does in it.
- **When Calendar was installed again** or lost its data, its lists are filled again from the
  server. Missing tasks then do not count as deleted: the list has to have the known id and key.
  When Escale lost its data instead, the old list stays in Calendar as one of its own.
- **When:** as the others, and about 15 seconds after an edit in Calendar while Escale runs, as
  Android has no sync adapter there.
- **Not synced:** places, the manual order and snoozed reminders. They stay as they are on their side. Only the task itself is
  synced, not changed single occurrences of one that repeats.

Left out of DAVx5: journals, OAuth logins, client certificates, WebDAV files, push and
finding servers through DNS.

Tests: `./gradlew :features:dav:testDebugUnitTest :libs:synctools:testDebugUnitTest`. For the whole
sync, a local [Radicale](https://radicale.org) and an emulator with `adb reverse` are enough.
