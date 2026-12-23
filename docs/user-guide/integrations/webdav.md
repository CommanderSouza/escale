# WebDAV files in search

Escale can search the files in one folder on a WebDAV server: Nextcloud, ownCloud, copyparty,
Apache, rclone and most other file servers speak WebDAV.

Everything is under Settings > Integrations > WebDAV.

## Add the folder

Give three things, then tap **Check and save**:

- **Folder address**: the WebDAV address of the folder to search, starting with `https://` (or
  `http://` in your own network). Escale searches that folder and everything inside it.
  - Nextcloud: `https://cloud.example.org/remote.php/dav/files/USER/`, where `USER` is your user
    name. Nextcloud shows it under Files > Settings > WebDAV.
  - copyparty, Apache and others: the address of the shared folder, such as `http://nas:3923/`.
- **User name** and **password**. For Nextcloud, make an app password under Settings > Security >
  Devices & sessions and use that, not your own password. It also works with two-factor login.

**Check and save** asks the server for the folder and says what is wrong: a refused password, an
address with nothing there, an address that is a file, a server that does not speak WebDAV, or a
secure connection that failed. When it works, file search starts looking in the folder.

**Sign out** forgets the address and the login.

The login is kept encrypted on the phone. Backups and moving to a new phone leave it out; add it
again afterwards.

## How search works

Search results from WebDAV are online results: they show when the "Online results" filter is on
(see [Filters](../search/filters.md)), from three letters on.

- Servers that can search (Nextcloud, ownCloud) are asked directly with each search.
- Other servers get an index: Escale walks the folder once and keeps the names on the phone. It
  renews the index in the background when it is older than 6 hours, and searches the old one
  meanwhile. Hidden files and folders (starting with a dot) are left out, and so is what is past
  20 000 entries or 12 folders deep. The first search after adding the folder waits for the index.

Search ignores case and accents: `relatorio` finds `Relatório.pdf`.

## Opening a result

- A **file** is downloaded into Escale's cache and opened with an app that can show it. Downloads
  are cleared after a day. If no app on the phone can open that kind of file, Escale says so.
- A **folder** opens in the browser, which asks for the login itself.
