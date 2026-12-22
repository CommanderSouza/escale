# Calendars and contacts

Escale syncs calendars and contacts with a CalDAV and CardDAV server, such as Nextcloud, and follows
calendars published on the web. They go into Android's own storage, so every calendar and contacts
app shows them, and what you change in those apps goes back to the server.

Everything is under Settings > Integrations > Calendars and contacts.

## Accounts

**Add an account** asks for the server (`cloud.example.org` is enough for Nextcloud), the user name and
the password. With two-factor login, create an app password on the server and use that. Then choose
which calendars and address books to sync.

- **Past events** limits how far back events are kept on the phone. The server keeps them all.
- **Contact groups**: as categories of each contact, which Nextcloud uses, or as separate cards.
- **Remove from this phone** takes the account's calendars and contacts off the phone, not off the
  server. Changes that were not synced yet are lost.

When an event or contact changed both here and on the server, the server's version stays.

Task lists are not synced.

## Subscriptions

**Subscribe to a calendar** takes the address of an `.ics` file or a `webcal` link, such as public
holidays or a team's matches. Name and colour come from the calendar and can be changed. The events
are read-only, and their reminders can be turned off.

## Coming from DAVx5 or ICSx5

Add the same account or address here, compare the calendars and contacts, then remove the account in
the other app. Until then everything shows twice.

## Backups

Escale's backup holds the subscriptions, not the accounts, as they need a password. Add those again
after restoring. Their calendars and contacts come back from the server.
