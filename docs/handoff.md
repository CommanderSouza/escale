# Handoff

For a Duet session working from the GitHub copies while Claude Code on Ricardo's machine rests.
Updated 2026-12-28.

## The apps

| App | Repository (`CommanderSouza/…`) | What it is |
|---|---|---|
| Escale | `escale` | the launcher (Kvaesitso fork, Compose), with sync, feed, OpenPGP and WebDAV built in |
| Courrier | `courrier-android` | mail (K-9 fork) |
| Calendar | `calendar-android` | Etar fork (views) |
| Contacts, Phone, Messages, Gallery | `contacts-android`, `phone-android`, `messages-android`, `gallery-android` | Fossify forks (views) over the submodule `escale-commons` |
| Tirelire, Carnet, Coffret, Echoppe | `tirelire-android`, `carnet-android`, `coffret-android`, `echoppe-android` | his own (Compose); Echoppe is the app store, called Store on the phone |
| Documents, Clock, Calculator, Music, Recorder, Video, Weather | `documents-android`, `clock-android`, `calculator-android`, `music-android`, `recorder-android`, `video-android`, `weather-android` | his own (Compose), new and not released: see [handoff-companions.md](handoff-companions.md) |
| Relais | `relais-android` | Syncthing as an app; retired once Escale's own Syncthing is in use |

Every app follows [look.md](look.md).

## What to do next, in this order

1. **What the second look pass never drew**, in its screenshot tests, fixing what looks off: Gallery's folder grid, viewer and
   editor; Calendar's day view, pickers and widgets; Phone's contacts, favourites and incoming call; Messages' archive,
   recycle bin and blocked numbers; Contacts' favourites and group members. Calendar 0.2.1 is the example.
2. **The web GUI, advanced and share pages of Syncthing** (`app/ui/.../settings/syncthing`): add them to `SyncthingScreensTest`
   and fix what looks off.

Not now: the "Veilleuse" light app, new features.

## Rules

- Work on `duet/<what>`, one commit per finished piece, tests passing. Never force-push, never push to `main`, no tags or
  releases: the signing keys are only on Ricardo's machine, and Claude Code merges, builds and publishes.
- Do not raise versions. English everywhere in code, comments and commits; interface texts in English **and** pt-BR.
- GPL-3.0-or-later; keep the licence headers of upstream files, and credit borrowed code in the README.
- Remove code that is no longer used. No trackers, no closed libraries.
- Look at every changed screen as a picture (Roborazzi, `:app:recordRoborazziDebug`, light and dark, roundness 0 and 24).

## Traps

- A `@Serializable` class must not have a `private companion object`: tests pass, but the minified release cannot
  reach its serializer. It hid the feeds in 0.20.0.
- Whatever changes how data is stored needs a try in the release build on a phone. Say so under "To test".
- A settings page opened from a notification or a widget is the only page: it may close itself, and the settings
  window then finishes (`SettingsActivity`).
- Fossify forks: run `rm -rf app/build/kspCaches` between two Gradle runs, and clear the RecyclerView's layout animation
  before a capture. A change in `escale-commons` needs the submodule moved in each app.
- Escale's first build of Syncthing needs network, the NDK and Go (pinned in `mise.toml`).

## The prompt

> Work on my Android apps from GitHub (`CommanderSouza/escale` and its companions). Read `docs/handoff.md` and `docs/look.md` in
> `escale` first, and follow both. Start with item 1 of "What to do next". Work on a branch `duet/<what>` in each
> repository, commit each finished piece with tests passing, and push the branch to GitHub. I can't test right now, so
> decide small things yourself and write down what I have to test. When you stop, update "Where it stopped" in
> `docs/handoff.md` on your branch: what is finished, what is half done, and the next step.

## Where it stopped

- **`duet/weather`** (2026-12-28) ties in Weather, a new app whose own `docs/handoff.md` has the order of merging, what was never
  tried and the tests for a phone. Finished here: `Integrations.forecast`, `CompanionWeatherProvider`, the widget's tap, the row in
  the weather settings, and Weather among the apps to search in.
  - **Before a release:** `CompanionApp.Weather` holds zeros in place of its certificate, since the key is made on Ricardo's machine.
  - Read `WeatherRepository.kt` first: while Weather is the provider, each change it reports makes Escale ask again at once.
  - Other `duet/` branches of new apps add to the same lists; keep every entry.
  - The whole launcher was not put together here, only the modules with changes, and the new row in the settings was not drawn.
- Duet's three branches (the notes widget, codes, ntfy and feeds; task sync; network protection with
  WireGuard) are reviewed and merged in 0.22.0.
- 0.23.0 keeps synced tasks in Calendar (0.4.0 or newer) instead of Tasks.org, and adds a widget and a tile for network
  protection. Open question: whether a tunnel for everything should carry DNS when its file
  names no DNS server. Now those questions go to the network's own server, outside the tunnel.
