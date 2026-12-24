# Syncthing

[Syncthing](https://syncthing.net) keeps folders the same on your phone, computers and other devices,
directly between them, without a server. It is built into Escale and off until you turn it on. For folders
on a WebDAV server there is [Folder sync](folder-sync.md).

Everything is under Settings > Integrations > Syncthing.

## Start

1. Turn on **Use Syncthing** and allow what the screen asks for: **all files access**, **no battery
   restrictions** and **notifications**.
2. On **Devices**, add another device: scan the QR code it shows, choose one found on your network, or type
   its ID. Your own ID and code are on the same page. The other device has to accept.
3. On **Folders**, add a folder, choose where it is on this phone and which devices share it.

A folder another device offers comes as a notification.

## Moving from Relais

Your other devices notice nothing: the device ID stays the same.

1. In Relais, open Settings > Import and Export, set a **Config protection password**, and tap **Export
   Configuration**. The file is `backups/syncthing/config.zip` in the phone's storage.
2. In Escale, open Syncthing, **Import a setup**, choose that file and type the password.
3. Read what the import says. A folder kept inside Relais itself (`Android/data/local.relais.android`) is
   deleted by Android with Relais: move its files first.
4. Uninstall Relais. Escale does not start Syncthing before that, because two copies with one identity
   would confuse your devices.
5. Turn on **Use Syncthing**. The first scan reads every file and takes a while. A folder that is not on
   the phone starts paused, so that nothing is deleted on your other devices.
6. Delete `config.zip`.

Syncthing-Fork's export works too; uninstall or stop it yourself.

## When it runs

On **Status**, three buttons choose: **follow conditions**, **always run** or **stop**. The run conditions
are in Syncthing's settings: Wi-Fi, metered or chosen networks, mobile data, charging, battery level, battery
saver and a schedule. A folder or device can have its own sync conditions.

Only if you choose certain Wi-Fi networks does Escale ask for the location, all the time: Android tells the
name of the network to nobody else.

## Every day

- A folder's menu rescans, pauses or opens it. Its page has the folder type, old versions, ignore patterns and
  conflicts.
- **Recent changes** lists what came in from other devices or changed here.
- The sync widget shows folders, devices and the last three files. The line under the clock tells when a
  folder failed.
- Share files from any app and pick **Save to Syncthing** to put them into a folder. They never replace a
  file.
- Syncthing's settings also have the web GUI, the log, the advanced options, an encrypted export of the
  setup and **Forget the setup**.
