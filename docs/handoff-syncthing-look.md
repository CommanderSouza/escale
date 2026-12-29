# Handoff: the look of Syncthing's web, advanced and share pages

For Claude Code, from a cloud session that had no phone. Branch `duet/syncthing-look`, from 0.27.0 (`641ad2f`). It is item 2 of "What to do
next" in [handoff.md](handoff.md). Delete this file and that item when it is merged; the item is still there because other branches change that file.

Nothing about syncing or about how settings are stored has changed.

## What changed

| Page | Before | Now |
|---|---|---|
| Advanced | Rows with and without an icon in one group, so their titles did not line up. "Environment variables" had an empty line. Rows that need the engine were grey without a reason. | Every row has an icon. No variables say "None". Grey rows say "Only while Syncthing runs". |
| Web GUI | A failure was one small text. When Syncthing had just stopped, the page loaded forever. White until loaded. Light or dark came from Android, even when Escale is set to the other. | An icon, the reason and "Try again". "Start Syncthing to open the web GUI" while it is off. The page stays behind the loading sign until it is there, and follows Escale's light or dark. |
| Save to Syncthing (share sheet) | Pill buttons at every roundness, the file name outside the group, "No folders yet" in red with no way on. The sheet stopped at half the screen, and Save was below the edge. | One group: file name or number of files, folder, subfolder. Buttons with the corners of a card. Without a folder, a button that adds one. The sheet opens at its full height. |

Two faults, fixed:

- **Advanced:** a change made before the settings were read would have saved the defaults over all the others (commit of its own).
- **Share sheet:** Save out of sight when it opens (`SaveSheetTest` failed before and passes now).

## Choices

- `TextPreference` takes an icon, optional and last, so no other page changes. **Syncthing Options** had the same crooked rows and got icons too.
- `DismissableBottomSheet` has `skipHalf`, off by default. Only the Syncthing sheet uses it.
- The web page itself keeps Syncthing's own design. Only its light or dark, its background and what stands around it are Escale's.
- Names in Title Case ("Reset Database") are Syncthing-Fork's, all over these pages, and stayed.
- New texts are in English and pt-BR. Other languages fall back to English, as for Escale's other own texts.

## Review with the most care

1. `settings/syncthing/SyncthingToolScreens.kt`, from "web GUI" on: the states, and that `page()` is called in one place only. Two calls would make
   the WebView again when the page is there. The check of the engine's certificate (`Client`) is untouched.
2. `component/DismissableBottomSheet.kt`: shared by all of Escale's sheets.
3. `sync/SyncthingShareActivity.kt`: `SaveSheet`, and `onAddFolder`, which opens the settings and drops the shared files.
4. `settings/syncthing/SyncthingOptionsScreen.kt`: `AdvancedScreen` was taken out of `SyncthingAdvancedScreen`; the work it starts is the same code.

## Checked

- All tests of `:app:ui` (436) and `:features:syncthing` (28) pass, and the debug app and the minified release (unsigned) build with the engine (v2.2.0). The release was not started.
- Looked at as pictures, light and dark, roundness 0 and 24: advanced (as it starts, and in use without the engine), the choice of what to trace,
  the web page's loading, failed and off, the share sheet with one file, with several, without a folder and loading, and Syncthing Options.
- The three pages once in pt-BR too: nothing is cut off.

**Never run on a phone or an emulator.** In particular the web page was never opened: the engine is built for ARM only, and the
pictures show just what is around it. That it follows Escale's light and dark rests on Syncthing's style sheet, which asks for
`prefers-color-scheme`, and on Android's documentation, which takes that from the theme of the WebView's context.

```sh
gradle :app:ui:recordRoborazziDebug --tests '*SyncthingScreensTest*'   # pictures in app/ui/build/screenshots
gradle :app:ui:testDebugUnitTest :features:syncthing:testDebugUnitTest
gradle :app:app:assembleDebug
```

## Merging

Merges with `main` (`641ad2f`) and with `duet/companions` without conflicts, tried on 2026-12-29. No file is changed by both, so the order does not
matter. `duet/automations` is already in `main` (0.26.0). `duet/syncthing-look` needs nothing from the other repositories, no key and no version raise.

## Traps

- `ScreenTest` draws light and dark, 0 and 24. `SyncthingScreensTest` had a copy of its own with only light 12 and dark 0; that copy is gone.
- A picture of `LocalFolderDialog` shows its folders only now and then, as it reads them in the background. `SaveSheetTest` waits for them instead.

## To test on a phone, the most important first

1. **Web GUI:** with Syncthing running, open it from ⋮. The loading sign, then the page, with no white flash. Tap around in it, open a folder's
   "Edit", go back with the gesture.
2. **Web GUI, colours:** set Escale to dark while Android is light, and the other way round. The page follows Escale.
3. **Share one file** from Files to "Save to Syncthing". Cancel and Save are in sight at once. Rename it, choose another folder and subfolder, save, and
   look for it in that folder.
4. **Share with the keyboard open:** tap the file name. Save can still be reached, by scrolling if need be. Then share several files.
5. **Advanced:** change the verbose log, leave and come back: it and the proxies are as you left them. With Syncthing stopped, two rows are grey and say why.
6. **Web GUI, keyboard:** tap a text field at the bottom of a form. It moves above the keyboard without a gap.
7. **Without any folder** (only if easy to try): the share sheet offers "Add Folder" and opens that page.

"Start Syncthing to open the web GUI" is hard to reach on purpose, as the menu entry is grey while Syncthing is off: it is for an engine that stopped
just before, or a page that Android brings back.

## Seen, not changed

- "Upload to cloud" (`CloudShareActivity`) and LocalSend's share sheet still have pill buttons, and the first shows an error as a line in red.
- Syncthing's log page and its settings page are in no picture yet.
