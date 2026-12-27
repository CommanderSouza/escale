# Handoff: automations

For Claude Code on Ricardo's machine. Branch `duet/automations`, from `main` at `30cd1aad9` (0.25.0), with 0.25.1 merged in
afterwards. Written 2026-12-27 by a
Duet session. What the user sees is in [the guide](user-guide/integrations/automations.md), how it works in [automations.md](automations.md).

## What was asked, and what became of it

A feature like Tasker built into Escale, in Escale's design, in place of [OpenTasker](https://github.com/vaimalaviya1233/OpenTasker), which
he wants to remove. He has no automations in it yet, so there is no import; there are eight examples to start from instead, all off.

- **When** (21): a time, sunrise or sunset, every so often, a notification, an ntfy message, an NFC tag, the phone's start; between two times, dark,
  a calendar event, charging, battery level, screen, an app on the screen, a mode, a variable, Wi-Fi, a place, a Bluetooth device, headphones, internet.
- **Do** (45): tell (notification, toast, speech, sound, vibration, ntfy, text message), sound, screen, connections and power, apps, Escale itself
  (network protection, a WireGuard tunnel, folder sync, another automation), web and files, and the flow (wait, set a variable, stop, log).
- Variables that stay, texts with values in them, "only if" for each step, steps for the end, a log, icons on the home screen, Escale's backup.

### What OpenTasker has and this does not

| Left out | Why |
|---|---|
| Import of its or Tasker's files | He has none. |
| Sending SMS without a tap | A launcher should not hold that permission. The step opens the messages app with the text in it. |
| Incoming calls and SMS as triggers | OpenTasker declares the SMS one, but nothing ever reaches it. A notification of the phone or messages app does the same. |
| Loops, labels, jumps, sub-tasks with parameters | "Only if", "Stop here" and "Run another automation" cover what is usual; loops are what makes a phone hot. |
| Scenes (own windows), the flow graph, the share library | Much code for what a list already shows. |
| Locale/Tasker plugins, both ways, and Termux scripts | Would let other apps run things with the launcher's rights. The "intent" step reaches apps that document one. |
| Free shell commands | The helper only knows fixed commands, as in the rest of Escale. |
| Deleting, moving and listing files, ping, downloads | Not worth the risk or rarely used. Reading and writing a text file is there. |
| Quick settings tiles for tasks, a widget | Icons on the home screen do it. |

### Why so little of its code

The review of 0.2.59 (`c2412ad7`) found that much of it does not work yet: saved variables are never written or read; several forms store other
names than the actions read (brightness, files, variables, web requests); the triggers for SMS and start never fire; states flap, as each source
reports only its part; speech, sounds, screenshots, locking, radios and closing apps are stubs. It also asks for the app on the screen twice a second and for the
time every second. So the engine is new. From it are the template syntax with its limits (`core/Template.kt`, shorter) and the sunrise calculation (`core/Sun.kt`), both
credited (`LICENSE-OpenTasker`, README, licences page). The original repository, `SysAdminDoc/OpenTasker`, could not be read from here; it may be newer.

## How it is built

- `features/automations` is new. Start with `core/Model.kt`, `core/Judge.kt`, `Kinds.kt`, then `Automations.kt`.
- `app/ui/.../settings/automations` has the pages; `FieldInput.kt` draws every form from the fields in `Kinds.kt`.
- Changed elsewhere:
  - `features/shizuku`: `turn`, `wake`, `screenshot`, `restart` and `allowQuiet` in the helper, `ShizukuAccess.VERSION` is 4.
  - `NotificationRepository.posted` and `Ntfy.arrived`: flows of what arrives.
  - `BaseActivity.onResume` calls `Automations.ensureRunning()`, like the other services.
  - New permissions in the manifest: Bluetooth, NFC, exact alarms, Do Not Disturb, usage data, change settings. None is asked for before an automation needs it.

## Choices he may want to change

1. **One thing, not two.** Tasker has profiles and tasks; here an automation is both.
2. **No order from outside.** Other apps can neither start nor change an automation. The ways in are an ntfy topic he chose and an NFC tag he scanned. If he
   wants a door for scripts on the phone (adb, Termux), it should be off at first and ask for a secret.
3. **A failing step ends the run** unless it says otherwise.
4. **Turning an automation off while it is active runs its steps for the end**; deleting it does not.
5. **Alarms are exact** (`USE_EXACT_ALARM`). Android then grants it without asking; Google Play would want a reason, which does not matter here.
6. **Do Not Disturb** set by a step is Escale's own rule on Android 15 and newer: "off" ends that rule, not one he turned on himself.
7. **After more than 20 starts in a minute** an automation is turned off.
8. **Toggle** steps look at the phone first, and radio steps look again afterwards, as some of the commands say nothing when nothing changed.

## Checked here

- Unit tests: `:features:automations` (rules, sun against another calculation, engine, templates, forms, what Android tells), `:features:shizuku`, `:features:ntfy`.
  The pages as pictures, in English and Portuguese, light and dark, roundness 0 and 24 (`AutomationsScreensTest`).
- The **minified release** (before 0.25.1 was merged in; tests and builds ran again after) on an emulator with Android 16 (no Play services), Escale as the home app:
  - These started, and ended where they last: every so often, charging, battery level, screen, airplane mode, battery saver, Do Not Disturb, a notification,
    an app on the screen, a place, a calendar event, the phone's start (as a broadcast with a new count of starts, not a real restart).
  - These steps did what they say: variable, log, wait of 70 s, volume, brightness, screen timeout, rotation, Do Not Disturb, vibration, copy, toast, notification, write and read
    a file, home screen, web request with an answer in JSON, torch, sound, and opening an app while another one was in front.
  - Without a voice, without Shizuku and with an app that is not there, the log says so in plain words.
  - With all of them off, no alarm, no service and none of its receivers was left.
  - A condition was added on the pages, and was there afterwards.
- Found and fixed that way: following the app on the screen ended Escale; stopping Escale in the settings counted as a start of the phone, as Android 15 and newer
  then send the same message.
- The helper's commands for Wi-Fi, airplane mode, location, dark theme, Bluetooth, screenshot, waking the screen and Do Not Disturb access, typed into adb by hand.

## Not checked

- **Shizuku itself**, so every step that needs it has only been seen refusing without it. Mobile data, NFC and battery saver by command could not be tried at all.
- NFC tags, Bluetooth devices, headphones, Wi-Fi as a trigger, internet as a trigger, text-to-speech with a voice, ntfy from a real server, folder sync and the tunnel as steps.
- A real restart of the phone, a night in deep sleep, battery use over a day, LineageOS.
- An update from 0.25.1 with his data. Nothing existing is stored in another way; the new files are in `files/automations`.

## To test on the phone (Nothing Phone 2, LineageOS 23.2, release build)

1. Settings > Integrations > Automations: the page, and the eight examples. All are off, and no new notification is there.
2. Turn on the example that fits best. Only what it needs is asked for; the banner goes once it is allowed.
3. Something at a time, five minutes ahead, screen off, phone unplugged. It should come on the minute.
4. Between two times overnight with Do Not Disturb. In the morning: did it end, and what does Android say about Escale's battery use?
5. Headphones or a Bluetooth device with a volume. Connect, then disconnect: the steps for the end come.
6. An app on the screen, for example rotation on in a video app and off again after.
7. With Shizuku running, one after the other with "Try this step": Wi-Fi, mobile data, Bluetooth, NFC, location, airplane mode, battery saver, dark theme, screenshot, close an app.
   Wi-Fi off and on again must leave Escale's other Shizuku features working.
8. The same with Shizuku stopped: the log says that it is needed, and the rest of the automation behaves as chosen.
9. An NFC tag with the screen on and unlocked. Another tag must do nothing.
10. Restart the phone, do not open Escale's settings: an automation with "the phone has started" and one at a time still come.
11. A place: at home, then leave. It may take some minutes, as it saves battery.
12. Back up Escale, delete an automation, restore: it is back, with its variables.
13. Turn everything off: the quiet "Automations" notification goes.

## Next step

Review the branch, fix what the tests above show, merge, raise the version, and delete this file. `docs/automations.md` and the guide stay.
