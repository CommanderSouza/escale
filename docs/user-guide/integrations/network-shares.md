# Network shares

Escale puts folders shared by a computer, NAS or router in your network (SMB, Samba, Windows) into
Android's Files app. They also show up wherever an app lets you pick or save a file.

Everything is under Settings > Integrations > Network shares.

The WebDAV folder of file search shows up there too, named after its server, when "Show in
Files" is on in its settings ([WebDAV](webdav.md)).

Files, the file manager of the same family, opens all of them by itself.

## Add a share

**Add a share** asks for the address, such as `\\192.168.1.10\Public` or `smb://nas/Photos/2026`,
and the login. Leave the user name empty for a guest. For a Windows domain, write `DOMAIN\user`.

Android may ask to let Escale reach devices on the local network. Without it, no share can open.

- **Check the connection** tries it and says what is wrong.
- **Read-only** keeps apps from changing anything on the share.
- **Remove** takes the share off the phone. The files stay where they are.

Old devices that only speak SMB 1 do not work.

## Coming from CIFS Documents Provider

Add the same address here, then remove the other app. Apps that kept a file or folder open from it
need to pick it again.

## Backups

Escale's backup holds the shares without their passwords. Type them again after restoring.
