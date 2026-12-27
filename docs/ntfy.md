# ntfy

How Escale receives [ntfy](https://ntfy.sh) messages. The module is `features/ntfy`
(`local.escale.ntfy`); its pages are in `app/ui`, under `ui/settings/ntfy`. What it does for the
user: [the guide](user-guide/integrations/ntfy.md).

- **Origin:** written for Escale from ntfy's [description of its API](https://docs.ntfy.sh/subscribe/api/).
  It shares no code with ntfy's own app. `res/raw/emojis.txt`, the emojis behind tags such as
  `warning`, comes from [gemoji](https://github.com/wooorm/gemoji).
- **Rules** (`core/`): plain Kotlin without Android. `Model.kt` has the settings, topics and
  messages, `Wire.kt` reads what a server says and waits longer after each failure, and `Inbox.kt`
  says what a new message does: which one it replaces, which ones it takes back, and from where to
  ask again.
- **Connections** (`Client.kt`, `Ntfy.kt`): one HTTP stream of JSON lines for each server, for all of
  its topics. It is opened again when the network or the topics change. Each server has a cursor, so
  what was sent in between still arrives, once.
- **Running** (`NtfyService.kt`): with "At once", a foreground service holds the connections. Its type
  is `specialUse`, as Android stops `dataSync` after six hours a day. `NtfyWorker` runs every 15
  minutes in any case: it starts the service again if Android ended it, and asks the servers that have
  no connection.
- **Notifications** (`Notifications.kt`): one channel for each of ntfy's five priorities, so Android's
  own settings decide on sound and vibration.
- **Buttons:** "view", "http" and "copy". "http" needs the phone unlocked. "broadcast" does nothing:
  the launcher has many permissions, and a message from the network should not reach other apps
  through it.
- **Storage:** `files/ntfy/settings.json` and `inbox.json`, with the last 100 messages of each topic.
  Passwords and tokens are encrypted by a key in the Android Keystore (`core/base`, `Secrets.kt`,
  shared with network shares). Backups hold the topics; the logins in them only open on the phone
  they were made on.
- **Icons:** a message's `icon` is fetched after its notification is shown, up to 1 MB, and added to it.

Left out of ntfy's own app: **UnifiedPush** (receiving push messages for other apps), pictures inside
notifications, a sound for each topic, and `ntfy://` links.

Tests: `./gradlew :features:ntfy:testDebugUnitTest`. They talk to a small server that answers as ntfy
does. For the real thing, `curl -d "Hello" ntfy.sh/<topic>`.
