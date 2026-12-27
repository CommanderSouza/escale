# Calendars, contacts and tasks

Escale syncs calendars, contacts and tasks with a CalDAV and CardDAV server, such as Nextcloud, and follows
calendars published on the web. They go into Android's own storage, so every calendar and contacts
app shows them, and what you change in those apps goes back to the server. Tasks go into
[Calendar](https://github.com/CommanderSouza/calendar-android), its companion app.

Everything is under Settings > Integrations > Calendars, contacts and tasks.

## Accounts

**Add an account** asks for the server (`cloud.example.org` is enough for Nextcloud), the user name and
the password. With two-factor login, create an app password on the server and use that. Then choose
which calendars, address books and task lists to sync.

- **Past events** limits how far back events are kept on the phone. The server keeps them all.
- **Contact groups**: as categories of each contact, which Nextcloud uses, or as separate cards.
- **Remove from this phone** takes the account's calendars, contacts and tasks off the phone, not off the
  server. Changes that were not synced yet are lost.

When an event or contact changed both here and on the server, the server's version stays.

## Tasks

Task lists need [Calendar](https://github.com/CommanderSouza/calendar-android/releases), 0.4.0 or
newer. Each list then appears on its Tasks page, with its subtasks, tags, reminders and repeats, and
what you change there goes to the server.

- A calendar that can hold tasks too, as on Nextcloud, is listed under both Calendars and Task lists.
- When a task changed both here and on the server, both changes are kept. If it is the same detail,
  such as the title, the phone's stays.
- To stop syncing a list, turn it off in Escale. A list that is deleted in Calendar comes back.
- The tasks in a read-only list can not be changed.
- Places and the manual order of tasks are not synced.

Escale 0.22.0 kept the tasks in Tasks.org instead. The lists it made there stay as local lists, and
can be deleted there once they are in Calendar.

## Subscriptions

**Subscribe to a calendar** takes the address of an `.ics` file or a `webcal` link, such as public
holidays or a team's matches. Name and colour come from the calendar and can be changed. The events
are read-only, and their reminders can be turned off.

## Coming from DAVx5 or ICSx5

Add the same account or address here, compare the calendars and contacts, then remove the account in
the other app. Until then everything shows twice.

## Backups

Escale's backup holds the subscriptions, not the accounts, as they need a password. Add those again
after restoring. Their calendars, contacts and tasks come back from the server.
