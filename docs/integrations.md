# Integrations

How Escale shows notes from Carnet, the month from Tirelire, photos from Gallery, private
contacts from Contacts, calls from Phone, messages from Messages, mail from Courrier, app updates from Store, copies from the vault in Coffret, tasks from Calendar, documents from Documents, alarms and timers from Clock, answers from Calculator, music from Music, recordings from Recorder, videos from Video and the forecast from Weather.

## Trust

- **Escale checks the app.** It answers to a companion only when the package is signed with the
  certificate pinned in `features/integrations/.../CompanionApp.kt` (SHA-256).
- **The app checks Escale.** Each app's provider answers only `call()`, and only from
  `local.escale.android` signed with Escale's certificate. Anyone else gets a `SecurityException`.
- A debug Escale (`local.escale.android.debug`) talks only to debug apps signed with the same key.

The app's side is one file, `features/integrations/client/EscaleProvider.kt`, copied unchanged into
each app at `local/escale/integration/`. Change every copy together.

## Keyboard

Keyboard is a fork of [FUTO Keyboard](https://github.com/futo-org/android-keyboard). It is an app of its
own because its license does not mix with Escale's GPL, but it has no icon: Escale leaves it out of the
apps, and **Settings > Keyboard** opens its settings while it is installed and genuine.

## Calls

Authority: `<package>.escale`. Every answer has `ready`: false means the app has to be
opened first (no storage access, no account).

| App | Method | Argument and extras | Answer |
|---|---|---|---|
| Carnet | `search` | the words; `limit` | `paths`, `titles`, `excerpts` (string arrays), `modified` (ms) |
| Carnet | `recent` | `limit` | the same, newest first |
| Tirelire | `month` | `YYYY-MM`, or none for the current month | `month`, `previous`, `next`, `current`, and `amounts` when there is a budget: `in`, `carry`, `pay`, `income`, `repayments`, `out`, `bills`, `cards`, `oneoffs`, `free`, as text ready to show |
| Coffret | `search` | the words; `limit` | `ids`, `names`, `details` (string arrays), `kinds` (Bitwarden's numbers) and `offers` (what can be copied: 1 password, 2 user name, 4 one-time code, added up) |
| Coffret | `copy` | the id; `what`, one of those numbers | `done`: Coffret put it on the clipboard. Otherwise `ask`, a `PendingIntent` for the page that unlocks or confirms, then copies |
| Calculator | `calculate` | what was typed; `room`, the most characters to show of the result | nothing more than `ready` when it is nothing to calculate, otherwise `formula` and `result` as text ready to show, `copy` (up to 20 decimals) and, where there are angles, `degrees` (false for radians) |
| Gallery | `recent` | `limit` | `ids` (new when the file changes), `paths`, `names`, `videos` (true for a video), `added` (ms), newest first |
| Gallery | `search` | the words; `limit` | the same, and `folderPaths`, `folderNames`, `folderCovers` (an id), `folderCounts` |
| Gallery | `thumbnail` | an id; `size` in pixels | `thumbnail`, a `Bitmap`, unless the file has none |
| Video | `going` | `limit` | `ids`, `titles`, `folders`, `positions` and `durations` (ms, 0 when not known) and `nexts` (true for the next part of a series, not begun), the latest first |
| Video | `search` | the words; `limit` | the same without `positions` and `nexts`; a match in the name before one in the folder |
| Video | `thumbnail` | an id; `size` in pixels | `thumbnail`, a `Bitmap` of the frame where the video was left or one that stands for it, unless there is none |
| Contacts | `search` | the words; `limit` | `ids` (int array), `names`, `numbers` (empty without one), of private contacts only |
| Phone | `recent` | `limit` | `numbers` (empty when hidden), `names`, `times` (ms), `types` (Android's `CallLog.Calls` numbers) and `counts` (calls in a row with one number), newest first; and `favoriteNames`, `favoriteNumbers`, `favoritePhotos` (Android's contact pictures, or empty) |
| Messages | `recent` | `limit` | `ids`, `titles`, `texts` (empty for an attachment alone), `times` (ms), `unreadCounts`, `groups` (true for one), `photos` (Android's contact pictures, or empty) and `messages` (always -1), newest first; and `unread`, the number of conversations with something unread |
| Messages | `search` | the words; `limit` | the same without `unread`: conversations by name or number first, then messages by what they say, with their id in `messages` |
| Courrier | `recent` | `limit` | `ids` (K-9's message references), `accounts` (names), `colors` (the account's, ARGB), `senders`, `subjects`, `previews`, `times` (ms) and `unreadFlags`, from the unified inbox, unread first and then newest; and `unread`, the unread count there |
| Courrier | `search` | the words; `limit` | the same without `unread`: mail in every folder whose senders, recipients, subject or preview hold every word, newest first |
| Music | `search` | the words; `limit` for each kind | `ids` (its keys, such as `phone/album/12`), `kinds` (0 song, 1 album, 2 artist, 3 genre, 4 playlist), `titles`, `details`, `paths` (a song's file, else empty) and `covers` (true where there may be a picture): artists, albums, playlists, then songs |
| Music | `cover` | an id; `size` in pixels | `cover`, a `Bitmap`, unless there is none |
| Store | `updates` | `limit` | `count` (how many there are), and the first of them: `packages`, `names`, `versions` (empty where the source names none) |
| Documents | `recent` | `limit` | the starred documents, then those opened last: `paths` (a file, or the address another app gave), `names`, `kinds` (`Pdf`, `Words`, `Sheet`, `Slides`, `Text`, `Web`), `folders` (the name alone, empty where there is none), `opened` (ms, 0 for a star never opened) and `stars` |
| Clock | `now` | `limit`, of the alarms | the alarms that ring next, and then those that are off: `alarmIds`, `alarmTimes` (`HH:MM`), `alarmLabels`, `alarmNext` (ms, 0 when off), `alarmRinging`, `alarmSnoozed`; the timers that were started, the one that ends first in front: `timerIds`, `timerLabels`, `timerLeft` and `timerAll` (ms, below zero after its end), `timerGoing`; and `stopwatchGoing`, `stopwatchTime` (ms) |
| Clock | `alarm` | the id; `on` | turns it on or off, and answers like `now` |
| Clock | `timer` | the id; `do`: `start`, `pause`, `more` (a minute) or `stop` | the same |
| Clock | `stopwatch` | `do`: `start`, `pause` or `stop` | the same |
| Recorder | `recent` | `limit` | the finished recordings, newest first: `ids` and `times` and `lengths` (long arrays, ms; a length is 0 while Android has not read the file) and `names`; and the one being made: `phase` (0 none, 1 recording, 2 paused, 3 saving), `elapsed` (ms recorded at `since`, which is on the clock of `SystemClock.elapsedRealtime()`) and `wanted` (paused, but only for a call) |
| Recorder | `record` | | `ask`, a `PendingIntent` for the page that begins a recording: Android gives the microphone only to an app on the screen |
| Recorder | `pause`, `resume`, `stop` | | `done` |
| Navette | `pairs` | | `url` and `user` of its account (never the password), and per pair `names`, `locals`, `remotes` (relative to `url`), `intervals` (s), `hidden`, `ignores` (one pattern per line) and `paused`; for [Import from Navette](sync.md), Navette 0.5.1 and later |
| Weather | `forecast` | | `place`, `source` and `link` (who made it), `taken` (ms), and one entry for each hour from the one before this on: `times` (ms), `icons` (Escale's own numbers, `Forecast.icon`), `conditions` (text), `nights`, `temperatures` (°C), `rain` (mm in an hour), `winds` (m/s), `directions` (degrees the wind comes from), `pressures` (hPa), `uv`, and `chances`, `humidities` and `clouds` (percent). NaN and -1 stand for what the source does not tell |

Calculator is asked only while the search's own calculator is on, and its answer takes the place of Escale's. Plain numbers
and hexadecimal, octal and binary ones stay with Escale.

No secret passes through Escale. Coffret's `ready` is false while its vault is locked, unless the user lets it
share the names then.

Gallery leaves out folders that are hidden, excluded or locked. With a lock on the whole app, `locked` is true and
it shares nothing.

Video shares nothing while its setting for that is off, and leaves out the folders that are hidden in it. It is not `ready`
until it may see videos. In search, what Video shows is left out of Gallery's photos and of the files.

Contacts finds nothing unless its setting to share private contacts is on; Android's own contacts Escale finds by itself.
Phone never places a call for Escale: the widget opens the dialpad, or calls through Android with Escale's own
permission when "call on tap" is on.

Messages shares what its own list shows: nothing archived, blocked or in the recycle bin. It is not `ready` until it is the
default SMS app, nor while the whole app has a lock.

The sync widget and the line under the clock need no companion app: they read Escale's own [folder sync](sync.md) and
[Syncthing](syncthing.md) directly. Navette is only asked for its pairs, once.

Documents tells of nothing that was only passed to it by another app once, as it could not open that again.

Store (its project is Echoppe) is not `ready` until its sources were chosen. It answers from its last look and never asks a source for
the widget.

Clock tells Escale nothing of the seconds that pass, only when something is started, stopped or due; Escale counts by itself. The line under
the clock shows a timer that runs. The next alarm there comes from Android, so it needs no companion, and neither do the actions for a
timer or an alarm in the search: they use Android's `AlarmClock` intents, which Clock answers.

Weather is a provider of Escale's own weather widget, so only one of the two asks a weather service. It is not `ready` until its first
place has a forecast. A question makes it look again when what it has is older than 20 minutes: it answers with that at once, and says so when
the new one is here. The place is the first in the app; Escale's own location setting does not count then.

Courrier is not `ready` until it has an account. It searches only what it has downloaded, not the server.

Music is not `ready` until it may read the phone's audio files. It answers with the music on the phone alone: words typed into Escale
go to none of its servers. The music widget needs nothing from it, as it controls every player through Android.

Recorder tells Escale when a recording begins, pauses or ends, and not every second: the widget counts by itself. Its files are in
`Recordings/`, so the search finds them as files, without asking Recorder.

An app says its data changed with `notifyChange` on `content://<package>.escale`; Escale asks again. New photos are seen
in Android's own media store, as Gallery need not be running then.

## Tasks

Calendar has no `<package>.escale`. It keeps the tasks, which Escale both shows and syncs, behind a content provider with
rows: `<package>.tasks`, for Escale only. `Companions.tasks()` finds it. Null values and SQL are refused; writing changes
just what is written.

- `lists` and `lists/<id>`: `title`, `color`, `account`, `key` (which list on a server it is, empty for one that is only in
  Calendar) and `read_only`.
- `tasks` and `tasks/<id>`: `list_id`, `created` and `modified` (ms, not writable), `title`, `notes`, `priority` (0 none to
  3 high), `due` and `start` (ms, 0 for none) with `due_all_day` and `start_all_day` (then the start of the day in UTC),
  `completed` (ms or 0), `recurrence` (an RRULE), `parent_id`, `tags` (a JSON array) and `reminders` (a JSON array of
  `kind`, `value`, `repeat` and `interval`). Parameters: `list_id`, `parent_id`, `due_from`, `due_until`, `completed` and
  `search`.
- `local.escale.tasks.TaskEditActivity` with `content://<package>.tasks/tasks/<id>` opens a task.

## Screens

Explicit intents to `<package>.MainActivity`: `local.carnet.action.OPEN` (extra `path`),
`local.carnet.action.CAPTURE`, `local.coffret.action.OPEN` (extra `id`), `local.gallery.action.OPEN` (extra `path`, a file or a folder), `local.contacts.action.OPEN` (extra `id`), `local.messages.action.OPEN` (extras `id` and `message`, longs, and `title`), `local.messages.action.NEW`, `local.courrier.action.OPEN` (extra `id`, a message reference), `local.courrier.action.COMPOSE`, `local.tirelire.action.ADD`, `local.tirelire.action.MONTH`,
`local.documents.action.OPEN` (extra `path`), `local.documents.action.PICK` (Android's file picker), `local.documents.action.TOOL` (the PDF tools, or the one in the extra `tool`),
`local.clock.action.ALARMS`, `…TIMERS`, `…STOPWATCH`, `…NEW_ALARM` and `…NEW_TIMER`,
`local.calculator.action.OPEN` (extra `formula`, as it was typed),
`local.music.action.OPEN` and `local.music.action.PLAY` (extra `id`; opening a song plays it),
`local.recorder.action.OPEN` and `local.recorder.action.PLAY` (extra `id`, a long),
`local.video.action.OPEN` (extra `id`),
`local.echoppe.action.UPDATES`, and Android's own `SHOW_APP_INFO` (extra `android.intent.extra.PACKAGE_NAME`) for one app in Store. Weather takes Android's `SEARCH` (extra `query`) to look for a place. Relais's `MainActivity` opens Relais itself.
