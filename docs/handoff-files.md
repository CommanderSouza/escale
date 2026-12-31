# Handoff: Escale's half of Files

For Claude Code, from a cloud session that had no phone. Branch `duet/files`, from `main` at 0.27.0. The app itself is `files-android`, branch
`duet/files`; its `docs/handoff.md` has the whole story, the order of the releases and the phone tests. Delete this file once it is dealt with.

## What is new

- **`PlacesProvider`** (`features/shares`): hands Escale's network shares and WebDAV folder to Files, so that they are open there without
  Android's picker. It answers only `CompanionApp.Files` with the right certificate, by the name that Android vouches for. Review this one most carefully.
- **`CompanionApp.Files`**, without a certificate until the release key is made: a release of Escale takes no app for Files until then.
  `Companions.isInstalled` says so.
- **The Files widget** (`FilesWidget.kt`): the phone's free space, the places, the four files that changed last, and a search button. A tap opens a file in the
  app that Files opens it with, or the place in Files.
- **Search**: *Files* is a quick action like Store, by Android's `ACTION_SEARCH`. A file found on the phone has *Show in Files* in its details.
  A folder found there opens in Files on a tap, by the intent that Escale always sent and no app answered.
- `ThemeContract.clients` has the new app, or it would not hear of a change of colours.

## Merging

After `duet/companions`, `duet/router` and `duet/camera`. All four add to the same lists, so keep both sides everywhere: `CompanionApp`, `Integrations` (data classes, calls,
`read…`), `CompanionWidget.Kind`, `CompanionWidget.kt`, `WidgetPickerSheet`, `WidgetsService`, `ThemeContract`, `SearchableApp`, both `strings.xml`, `docs/integrations.md`, `docs/theme-contract.md`,
`docs/handoff.md`, `README.md` and `quickactions.md`. Three spots are the same change in several branches, to be kept once:

- the nullable certificate in `CompanionApp` and the line for it in `Companions`;
- `androidSearch` in `SearchInAppAction.kt`, whose comment then names Store, Weather, Router and Files;
- `Action`, `OpenApp` and `WhenReady` in `CompanionWidget.kt`, `internal` here.

`SearchActionIcon.Folder` has the number 27, as `duet/router` takes 26. These numbers are saved, so they must not change after a release.

## Checked here

See the table in `files-android/docs/handoff.md`. Never ran on a phone.
