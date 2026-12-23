# Integrations

How Escale shows notes from Carnet, the month from Tirelire, sync from Relais, photos from Gallery, private
contacts from Contacts, calls from Phone, messages from Messages and mail from Courrier, and copies from the vault in Coffret.

## Trust

- **Escale checks the app.** It answers to a companion only when the package is signed with the
  certificate pinned in `features/integrations/.../CompanionApp.kt` (SHA-256).
- **The app checks Escale.** Each app's provider answers only `call()`, and only from
  `local.escale.android` signed with Escale's certificate. Anyone else gets a `SecurityException`.
- A debug Escale (`local.escale.android.debug`) talks only to debug apps signed with the same key.

The app's side is one file, `features/integrations/client/EscaleProvider.kt`, copied unchanged into
each app at `local/escale/integration/`. Change every copy together.

## Calls

Authority: `<package>.escale`. Every answer but Relais's `sync` has `ready`: false means the app has to be
opened first (no storage access, no account).

| App | Method | Argument and extras | Answer |
|---|---|---|---|
| Carnet | `search` | the words; `limit` | `paths`, `titles`, `excerpts` (string arrays), `modified` (ms) |
| Carnet | `recent` | `limit` | the same, newest first |
| Tirelire | `month` | `YYYY-MM`, or none for the current month | `month`, `previous`, `next`, `current`, and `amounts` when there is a budget: `in`, `carry`, `pay`, `income`, `repayments`, `out`, `bills`, `cards`, `oneoffs`, `free`, as text ready to show |
| Coffret | `search` | the words; `limit` | `ids`, `names`, `details` (string arrays), `kinds` (Bitwarden's numbers) and `offers` (what can be copied: 1 password, 2 user name, 4 one-time code, added up) |
| Coffret | `copy` | the id; `what`, one of those numbers | `done`: Coffret put it on the clipboard. Otherwise `ask`, a `PendingIntent` for the page that unlocks or confirms, then copies |
| Gallery | `recent` | `limit` | `ids` (new when the file changes), `paths`, `names`, `videos` (true for a video), `added` (ms), newest first |
| Gallery | `search` | the words; `limit` | the same, and `folderPaths`, `folderNames`, `folderCovers` (an id), `folderCounts` |
| Gallery | `thumbnail` | an id; `size` in pixels | `thumbnail`, a `Bitmap`, unless the file has none |
| Contacts | `search` | the words; `limit` | `ids` (int array), `names`, `numbers` (empty without one), of private contacts only |
| Phone | `recent` | `limit` | `numbers` (empty when hidden), `names`, `times` (ms), `types` (Android's `CallLog.Calls` numbers) and `counts` (calls in a row with one number), newest first; and `favoriteNames`, `favoriteNumbers`, `favoritePhotos` (Android's contact pictures, or empty) |
| Messages | `recent` | `limit` | `ids`, `titles`, `texts` (empty for an attachment alone), `times` (ms), `unreadCounts`, `groups` (true for one), `photos` (Android's contact pictures, or empty) and `messages` (always -1), newest first; and `unread`, the number of conversations with something unread |
| Messages | `search` | the words; `limit` | the same without `unread`: conversations by name or number first, then messages by what they say, with their id in `messages` |
| Courrier | `recent` | `limit` | `ids` (K-9's message references), `accounts` (names), `colors` (the account's, ARGB), `senders`, `subjects`, `previews`, `times` (ms) and `unreadFlags`, from the unified inbox, unread first and then newest; and `unread`, the unread count there |
| Courrier | `search` | the words; `limit` | the same without `unread`: mail in every folder whose senders, recipients, subject or preview hold every word, newest first |
| Navette | `pairs` | | `url` and `user` of its account (never the password), and per pair `names`, `locals`, `remotes` (relative to `url`), `intervals` (s), `hidden`, `ignores` (one pattern per line) and `paused`; for [Import from Navette](sync.md), Navette 0.5.1 and later |
| Relais | `status` | | `running` (Syncthing works), `paused` (stopped from Relais or Escale); per folder `names`, `states` (Syncthing's own: `idle`, `scanning`, `syncing`..., or `paused` and `error`), `errors`, `lastSync` (ms, 0 when not known), `completion` (percent), `needBytes`; per device `deviceNames`, `connected` and `deviceCompletion` (percent) |
| Relais | `sync` | | `started`: Syncthing rescans every folder; false when it is not running |
| Relais | `pause`, `resume` | | `done`: Syncthing stops, or follows Relais's run conditions again; false when Relais has to be opened |

No secret passes through Escale. Coffret's `ready` is false while its vault is locked, unless the user lets it
share the names then.

Gallery leaves out folders that are hidden, excluded or locked. With a lock on the whole app, `locked` is true and
it shares nothing.

Contacts finds nothing unless its setting to share private contacts is on; Android's own contacts Escale finds by itself.
Phone never places a call for Escale: the widget opens the dialpad, or calls through Android with Escale's own
permission when "call on tap" is on.

Messages shares what its own list shows: nothing archived, blocked or in the recycle bin. It is not `ready` until it is the
default SMS app, nor while the whole app has a lock.

Relais is not `ready` until it has been set up. While Syncthing is not running it sends no folders or devices.
It tells Escale of changes at most once a second. The sync widget shows Escale's own [folder sync](sync.md) and Relais,
each under its own name when Relais is installed; the line under the clock names a Relais folder in error, as it does a
synced folder's. Navette's own sync status is no longer asked: Escale syncs the folders itself, and asks Navette only for
its pairs, once.

Courrier is not `ready` until it has an account. It searches only what it has downloaded, not the server.

An app says its data changed with `notifyChange` on `content://<package>.escale`; Escale asks again. New photos are seen
in Android's own media store, as Gallery need not be running then.

## Screens

Explicit intents to `<package>.MainActivity`: `local.carnet.action.OPEN` (extra `path`),
`local.carnet.action.CAPTURE`, `local.coffret.action.OPEN` (extra `id`), `local.gallery.action.OPEN` (extra `path`, a file or a folder), `local.contacts.action.OPEN` (extra `id`), `local.messages.action.OPEN` (extras `id` and `message`, longs, and `title`), `local.messages.action.NEW`, `local.courrier.action.OPEN` (extra `id`, a message reference), `local.courrier.action.COMPOSE`, `local.tirelire.action.ADD`, `local.tirelire.action.MONTH`. Relais's `MainActivity` opens Relais itself.
