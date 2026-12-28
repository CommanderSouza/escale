# Handoff: Recorder

For Claude Code. Branch `duet/recorder`, from 0.27.0 (`641ad2f`). Its other half is the new app in `recorder-android`, branch
`duet/recorder`, whose `docs/handoff.md` has the phone tests. Delete this file when it is merged.

## What is here

- **Recorder is a companion app**: `CompanionApp.Recorder`, and one of `ThemeContract.clients`.
- **A widget, "Recordings"** (`CompanionWidget.Kind.Recordings`, `widgets/companion/RecordingsWidget.kt`): begins, pauses and
  stops a recording, shows the one that is being made and the last four. A tap plays one in Recorder.
- `Integrations`: `recordings`, `record`, `pauseRecording`, `stopRecording`, `playRecording`.
- Texts in English and pt-BR, `mic_24px` and `stop_24px`, `docs/integrations.md`.

## To do when merging

1. Make Recorder's release key, and put its certificate in `CompanionApp.Recorder`. It is all zeros now, so a release build
   finds no Recorder. A debug Escale and a debug Recorder signed with the same key work without it.
2. Branches of the other new companion apps change the same lists (`CompanionApp`, `ThemeContract.clients`, `CompanionWidget.Kind`,
   `WidgetsService`, `WidgetPickerSheet`, `docs/`): keep every side. The README's opening list of apps was left alone for the same
   reason: add all of them at once.

## Choices

- **Beginning goes by a page.** Android gives the microphone only to an app on the screen. Recorder's provider hands Escale a
  `PendingIntent` for a page nobody sees, which begins and closes. That page is not exported, so no other app can begin one.
- **The widget counts by itself** from `elapsed` and `since`. Recorder only tells when something begins, pauses or ends.
- **No recordings in the search**: the files are in `Recordings/`, and the file search finds them already.
- **No step for Automations**: with the screen off or locked, Android would not give the microphone, so it would fail in silence.

## Never tried

Everything between the two apps on a phone: the check of the certificates, the page opening from the widget, the widget hearing of
a recording that the tile began. The widget was only drawn, by `RecordingsWidgetTest`.
