# Folder sync

Escale keeps folders on the phone in two-way sync with folders on your WebDAV server (Nextcloud,
ownCloud and others), and reacts to every change. It is the Navette app, built in.

Everything is under Settings > Integrations > Folder sync.

## Before you start

Folder sync uses the login of [WebDAV](webdav.md): set that up first. Folders on the server are
chosen inside its folder. There is one account: folders on another server cannot be synced.

Allow what the screen asks for: **all files access** (to read and write real folders such as
`Documents`), **no battery restrictions** (to sync on every change) and **notifications**.

## Add a folder

Tap **Add a folder**, choose the folder on this phone and the folder on the server, then **Start
syncing**. You can also set:

- **Check the server every**: changes on the phone sync a few seconds after you make them; this is
  how often the server is asked for its changes. 120 seconds unless you change it, 30 at least.
- **Leave out**: patterns such as `*.tmp, node_modules`. Editor leftovers (`*~`, `*.swp`, `*.part`)
  are always left out.
- **Hidden files**: sync files and folders whose name starts with a dot.

## What happens

- Only what changed moves, in the right direction.
- A text file changed on both sides is merged. When both changed the same lines, the server's
  version is kept and yours is beside it as `name (conflict DATE).ext`. The folder's page lists these
  copies: **Keep file** drops the copy, **Use copy** puts it in the file's place.
- A file deleted on one side is deleted on the other. On the phone it goes to the sync trash
  (`Android/data/local.escale.android/files/Trash`) for 30 days.
- If one sync would delete more than a quarter of the files, those deletions wait for **Force the
  sync**, and a notification tells you.
- A folder that fails for half an hour gets a notification too.

A folder's page has **Sync now**, **Pause** and its activity, file by file. The sync widget and the
line under the clock show the same state; a tap opens the folder's page. Below the folders, the
widget lists the last three files that were synced; a tap there opens the whole activity.

## Upload to cloud

Share files from any app and pick **Upload to cloud**: they go to the upload folder (set it on the
Folder sync screen, `Uploads` at first), or to another one you choose there. A file never replaces
another: it gets a number instead. A notification shows the progress, and says if something failed.

## Moving from Navette

With Navette 0.5.1 or later installed, tap **Import from Navette**. Escale adds Navette's folders,
paused, and says which it left out: a folder Escale already syncs, or one on another server or
outside the WebDAV folder. Then uninstall Navette, so that it does not sync the same folders too, and
resume each folder. The first sync compares both sides and deletes nothing; a file that differs on
the two sides keeps the server's version, with yours beside it.
