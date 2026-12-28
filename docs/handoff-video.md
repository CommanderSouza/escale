# Handoff: Video

Written by a Duet session on 2026-12-28 for Claude Code on Ricardo's machine. This branch, `duet/video`, lets Escale show what
the new app [Video](https://github.com/CommanderSouza/video-android) shares. The app has a handoff of its own, `docs/handoff.md` on its
branch `duet/video`, with the choices behind it and the tests on the phone.

## What is new here

- `CompanionApp.Video` and, in `Integrations`, `goingVideos`, `searchVideos`, `thumbnail(video)` and `openVideo`.
- A widget, "Continue watching": videos left in the middle and the next parts of series, in a row of 16:9 pictures.
- Videos in search, under the photos and with the filter for files. What Video shows is left out of Gallery's photos
  and of the files, so nothing comes twice.
- Video follows Escale's theme (`ThemeContract`), and the three questions it answers are in `docs/integrations.md`.

## To do before a release

1. **The certificate.** `CompanionApp.Video` has none yet, as the key exists only once it is made on Ricardo's machine. Put
   the SHA-256 of the release certificate there. While it is empty, a release Escale treats Video as not installed: the
   widget is not offered and the search asks nobody. A debug Escale already talks to a debug Video with the same key.
2. Merge the app first, then this branch.
3. `CompanionApp.kt`, `ThemeContract.kt`, `Integrations.kt`, `WidgetsService.kt`, `CompanionWidget.kt`, `WidgetPickerSheet.kt`,
   `SearchService.kt`, `SearchVM.kt`, `SearchColumn.kt`, both `strings.xml`, `README.md` and `docs/integrations.md` are also changed on
   the branches of the other new apps. Conflicts are lines next to each other: keep both sides.

## To test on the phone

- With Video installed: add the widget, tap a video, watch some, go back: the row changes within a few seconds.
- Search for a video by name; a tap plays it. The same file is not also under photos or files.
- Turn "Share with Escale" off in Video: the widget is empty and the search finds none.
- Without Video: the widget is not in the picker, and one that is there already says that the app is missing.
- Gallery can hand videos to another app in its settings; pick Video there to have one player for all.
