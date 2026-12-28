# Handoff: seven new companion apps

For Claude Code, from cloud sessions that had no phone. Branch `duet/companions`, from 0.27.0 (`641ad2f`). It joins `duet/documents`, `duet/clock`,
`duet/calculator`, `duet/music`, `duet/recorder`, `duet/video` and `duet/weather`, each as a merge with its commits, and takes the place of their
handoffs. Those seven branches need no review of their own and can go once this one is merged. Delete this file then, and the link to it in
[handoff.md](handoff.md).

Each app has a repository of its own with everything on one branch, no `main` yet, and a handoff in its `docs/`: how it is made, the choices behind it,
the riskiest files, what was never tried, and its own phone tests. This file is about Escale's side.

| App | Repository, branch | In Escale |
|---|---|---|
| Documents (Documentos) | `documents-android`, `duet/documents` | a widget with the starred and latest documents, the file picker and the PDF tools |
| Clock (Relógio) | `clock-android`, `duet/clock` | a widget with alarms, timers and the stopwatch; a running timer under the clock |
| Calculator (Calculadora) | `calculator-android`, `duet/calculator` | its answer in the search, in place of Escale's own |
| Music (Música) | `music-android`, `duet/music` | artists, albums, playlists and songs in the search |
| Recorder (Gravador) | `recorder-android`, `duet/recorder` | a widget that records, and plays the last recordings |
| Video (Vídeo) | `video-android`, `duet/video` | a widget to go on watching, videos in the search |
| Weather (Tempo) | `weather-android`, `duet/weather` | a provider for the weather widget, and places among the apps to search in |

All of them follow the palette and the roundness (`ThemeContract.clients`). What Escale asks and what they answer is in
[integrations.md](integrations.md).

## Order

1. Review an app, make `main` from its branch and make it the default branch on GitHub, which took the first one it got.
2. Make its release key (`~/.secrets/<app>-android.jks` with the app's name as alias, and `.pass`) and build its release.
3. Put the SHA-256 of the certificate into `CompanionApp.kt` here, in place of `null`: 64 digits, lower case, no colons.

   ```sh
   keytool -list -v -keystore ~/.secrets/music-android.jks -storepass:file ~/.secrets/music-android.pass | grep SHA256
   ```

4. When all seven are there, or as many as are ready, merge this branch. An app whose certificate is still `null` does no harm: a release
   of Escale does not see it. A debug Escale and debug apps signed with the same key need no certificates at all, so test with those first.

## What joining them changed

- **No made-up certificates.** The branches had 64 zeros or an empty text. Now it is `null`, and `Companions.isInstalled` says no without asking
  Android. `CompanionAppTest` refuses anything that is no SHA-256, a placeholder, or one that stands there twice.
- **Every app is asked on a lane of its own** (`Lanes.kt`). All shared four threads before, and a search now asks nine apps at every key: one that
  hung would have taken all four within a few keys, and then notes, mail and the widgets had waited as well. A question from a search that
  was typed past is no longer put.
- **The pictures kept in memory** are counted in bytes (32 MB) and no longer as 60 pieces, since photos, videos and covers share that place.
- **Videos stand under the photos, then music.** Photos, videos and songs that have a place of their own are left out of the files, and
  videos out of the photos.

## Read these first

1. `Lanes.kt` and `Companions.kt`: everything that Escale asks any companion goes through them, also the older ones.
2. `SearchService.kt` and `SearchVM.kt`: nine questions beside the searches of Escale's own; what is kept from the last search until an answer comes, and what is
   left out where.
3. `WeatherRepository.kt`: while Weather is the provider, each change that it reports makes Escale ask again at once, whatever the interval. Weather tells only
   news (`Station.fetch` there); if it told more, the two would go round for ever. A change told in
   the moment that the last forecast is being saved is overwritten by `setLastUpdate` and waits for the next interval; rare, but look at it.
4. `ClockContent.kt` and `TimerPartProvider.kt`: they count the seconds themselves, four times a second, while a timer runs and Escale is in front.
5. `RecordingsWidget.kt`: the page that begins a recording is a `PendingIntent` of Recorder's, opened with Escale's right to do so.
6. `CompanionWeatherProvider.kt`: units. Weather tells °C, m/s, hPa and mm in an hour; Escale keeps kelvin.

## Choices

- **A calculation of Calculator's takes the place of Escale's.** mXparser stays for when Calculator is missing or has no answer, and for hexadecimal, octal and
  binary numbers. The setting that turns off the search's calculator turns off both. A tap opens the formula of the row, not what stands in the field by then.
- **Recordings and documents are not in the search twice**: the file search finds them already.
- **The next alarm under the clock stays Android's**, and so do the search's actions for alarms and timers. Clock takes part in both without Escale's help.
- **The music widget is as it was**: it controls Music as it does any player.
- **With Weather as provider, Escale's own place does not count**; the app's first place does, and a tap on the widget opens the app.
- **No steps for Automations** yet: Recorder could not begin with the screen off, and Clock's `alarm`, `timer` and `stopwatch` are what a step would use.

## Checked here

- **The whole Escale builds**, for the first time with all seven: debug, and the minified release without a key (43.6 MB), Syncthing and the network engine included.
- **All 980 unit tests pass.** Run as root, `SyncTest.anUnreadableFolderIsLeftAlone` fails, on `main` too: root reads every folder. Without that right it passes.
- Two tests fail now and then in a full run, and did so on `main` as well: `NoteBodyTest` (an exception that the preferences of the test before it left behind) and
  `AutomationsTest`, "two that bring each other about are turned off". A second run passes.
- **Pictures** (`:app:ui:recordRoborazziDebug`), light and dark, square and round. The 40 new ones, of the widgets and of music and calculations in the search, were
  looked at. The 294 older ones are as on `main`, but for the time of day in two logs and a turning circle.
- Not drawn: the row for Weather in the weather settings, and a whole search with all the apps' answers together.

## Never tried

**Nothing ran on a phone or an emulator, and no two of these apps ever spoke to each other.** On both sides the calls were compared by reading: the names and kinds
of everything that is asked and answered, the actions and extras that open a page, and the two files that each app copies from here (`EscaleProvider.kt`,
`EscaleTheme.kt`), which are the same to the byte. Neither release was started: R8 went through, no more.

## Phone tests

First with a debug Escale and debug apps, all signed with one key. The numbers in brackets lead to the tests of the app itself.

**Before the apps**

1. Install this Escale over the one that is there. Home screen, widgets, search and settings are as before; notes, photos, messages and mail still show up.
2. *Add widget*: none of the new ones is offered yet. Type quickly in the search: no slower than before.

**One app after the other.** Install it, and it is there without restarting Escale.

3. **Clock.** Add *Alarms and timers*. Turn an alarm off and on, and look in the app. Start a timer in the app: it shows in the widget at once and under Escale's
   clock; pause and stop it there. The stopwatch. *+* opens a new alarm. Then [Clock, all of it], and keep the old clock's alarms until 1 to 4 there have passed.
4. **Recorder.** Add *Recordings*. Record from the widget, the first time with the question for the microphone; the time runs; pause, go on, stop. A tap plays
   one. Begin one from Recorder's tile: the widget shows it. [Recorder 1 to 7]
5. **Documents.** Add *Documents*. A tap opens one where it was left; the folder opens the file picker, the tools their page. Star one in the app: it
   comes first here. [Documents 1 to 19]
6. **Calculator.** Search `1234.5*2`: "1,234.5×2" and "= 2,469". Type on quickly: the row neither flickers nor stays behind. `sin(30)` says "Degrees"; choose radians in
   the app, search again: "Radians". Tap: the formula opens there, also while Calculator is open, and Back leads here. Hold: the result is copied.
7. `255` and `0xff` still show the other number systems. A word, a name and a telephone number bring no calculation. Turn the calculator off in the search's
   settings: neither answer shows. [Calculator 1 to 12]
8. **Music.** Search a part of an artist's name, without its accents: artists, albums, songs with covers, and no song a second time among the files. An album opens there,
   its play button plays it, a song plays at once. The music widget shows it, with heart, shuffle and repeat. [Music 1 to 12]
9. Take Music's permission away: no music in the search, and nothing hangs.
10. **Video.** Add *Continue watching*. Watch some of a video and come back: it is there within seconds, with the right picture. Search one by name: it stands in a row of
    its own under the photos, and not among them or the files. Turn off *Share with Escale* in the app: both are empty. [Video 1 to 9]
11. **Weather.** The app's own first test comes first: its sites were never asked. Then choose *Weather app* in Escale's weather settings: the row for the place names
    the app's first place and opens it. The widget shows the same numbers as the app; a tap opens it. Change the first place there: the widget follows at once.
12. Leave the weather widget on the screen for a minute with `adb logcat -s WeatherUpdateWorker`: a line now and then, not one after the other. Turn on *Weather* among the
    search actions, and look for a town. [Weather 1 to 7]

**All of them together**

13. Search `ma`, `mar`, `maria` with every companion installed, first right after a restart of the phone: apps and contacts come at once, and the rest follows
    without the list jumping about.
14. Stop one of them from answering: `adb shell run-as local.music.android.debug kill -STOP PID`. Search on for a while: all the others still answer. `kill -CONT` afterwards.
15. Scroll through many photos, videos and covers in the search, back and forth: the pictures stay, and Escale does not run out of memory.
16. Change the palette and the roundness (0, 12, 24): all seven follow, also those that are open.
17. Uninstall Calculator and Video: Escale's own calculation is back, and the widget says that the app is missing.
18. Everything in Portuguese once: the widgets' names, *Tempo* in the weather settings, the row of the calculation.

**The release**

19. With the certificates in place, release builds of Escale and the apps: 3 to 11 once more in short. If an app is missing here, its certificate in
    `CompanionApp.kt` is wrong.
