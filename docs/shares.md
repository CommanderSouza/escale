# Network shares

How SMB shares get into Android's file picker. The module is `features/shares`
(`local.escale.shares`); its settings are in `app/ui`, under `ui/settings/shares`. What it does for
the user: [the guide](user-guide/integrations/network-shares.md).

- **Origin:** the idea and the behaviour come from
  [CIFS Documents Provider](https://github.com/wa2c/cifs-documents-provider). The code is new and
  much smaller: SMB 2 and 3 only, through [smbj](https://github.com/hierynomus/smbj).
- **The provider** (`SharesProvider.kt`) is a `DocumentsProvider`: every share is a root, and a
  document is the share's id with the path inside it. Only the system can call it, and apps get the
  files a person picks. `PlacesProvider.kt` lets Files, the family's file manager, into all of it
  ([integrations](integrations.md)).
- **Connections** (`Smb.kt`): one per share. It opens by itself, is checked when it was idle for more
  than 10 seconds, and closes after a minute without use. smbj's directory leasing is off, because
  it then answers from its own copy of a folder and misses changes.
- **Files** (`SharedFile.kt`) open through a proxy file descriptor, so apps can seek. Reads are
  fetched ahead; writes go straight to the server. "w" empties the file first, as many apps
  expect. Appending is refused, as a proxy descriptor cannot do it.
- **Copy, move and rename** inside a share happen on the server. Nothing is ever replaced: a taken
  name gets a number, or an error on rename.
- **Storage:** `shares.json` in the app's private files, with the passwords encrypted by a key in the
  Android Keystore. Backups hold the shares without passwords.

- **WebDAV** (`WebDavDocuments.kt`): the WebDAV folder of file search (`libs/webdav`, one login
  for both) is one more root, with the id `webdav`, while its "Show in Files" switch is on. Listing
  is a PROPFIND with depth 1; create is PUT with `If-None-Match: *` or MKCOL; delete, rename, move
  and copy are DELETE, MOVE and COPY with `Overwrite: F`. A file opened for reading is fetched
  whole into the cache, as apps expect to seek; one opened for writing is uploaded with PUT when the
  app closes it, unless it did not change. A failed upload is logged and shown as a notification.
  Search results open through this root, so editors save back to the server.
  A picture's thumbnail is the small one inside a photo, from its first 128 KB; larger pictures
  without one get none, so that a list doesn't fetch them all.

Left out of CIFS Documents Provider: SMB 1, FTP, SFTP, sending files from other apps, and Kerberos.

Tests: `./gradlew :features:shares:testDebugUnitTest`. For the rest, a private `smbd` on a high port
and an emulator with `adb reverse` are enough.
