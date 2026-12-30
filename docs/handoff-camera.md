# Handoff: Camera

For Claude Code. Branch `duet/camera`, from 0.27.0 (`641ad2f`). Its other half is the new app in `camera-android`, branch
`duet/camera`, whose `docs/handoff.md` has the phone tests. Delete this file when it is merged.

## What is here

- **Camera is a companion app**: `CompanionApp.Camera`, and one of `ThemeContract.clients`.
- **A widget, "Camera"** (`CompanionWidget.Kind.Camera`, `widgets/companion/CameraWidget.kt`): four buttons that open the camera for a
  photo, a selfie, a video or a night photo, and its last four photos. A tap on one shows it in Gallery, or in another app without it.
- `Integrations`: `cameraShots`, `openCamera`, `openShot`.
- `docs/look.md`: the camera's shutter is round at every roundness, his one exception to the corners.
- Texts in English and pt-BR, `photo_camera_24px` and `videocam_24px`, `docs/integrations.md`.

## To do when merging

1. Make Camera's release key, and put its certificate in `CompanionApp.Camera`. It is `null` now, so a release build finds no Camera.
   A debug Escale and a debug Camera signed with the same key work without it.
2. Other branches add to the same lists; see *Merging with the others*.

## Merging with the others

Order: `duet/companions`, then `duet/router`, then this one. `duet/syncthing-look` and `main` (0.27.0) have no conflicts with it, in any order.

- **After `duet/companions`** twelve files conflict, with or without `duet/router`: `README.md`, `docs/handoff.md`, `docs/integrations.md`,
  `docs/theme-contract.md`, `strings.xml` twice, `ThemeContract.kt`, `CompanionWidget.kt` in `data/widgets` and in `app/ui`,
  `WidgetPickerSheet.kt`, `Integrations.kt` and `WidgetsService.kt`. In each, both sides only add to the same place: keep both.
- A union merge is not enough in `Integrations.kt`: `readShots` and the reader above it end in the same brace, so one of the two needs its own.
  Of the comment above `class Integrations`, keep the one from `duet/companions`. In `ThemeContract.clients`, keep
  `"local.echoppe.android", "local.keyboard.android"` once.
- `CompanionApp.certificate` that may be `null`, and its check in `Companions.kt`, are the same change in all three branches.

The merge was tried here file by file, and not compiled.

## Choices

- **The photos come from Camera, not from Android's media store**: Escale would need the permission for all photos for that. Camera sends four
  JPEGs of 240 pixels with its answer, and says when there is a new one.
- **The buttons open the camera as anyone can**, by `local.camera.action.OPEN`: it only opens, and takes nothing by itself.
- **No step for Automations**: a camera that takes photos unasked is better not there.

## Tried, and not

Ricardo tried the widget on his phone on 2026-12-30, with a test Escale and a test Camera signed with one key, and it works. **Never tried:** the check
of the certificate, which only a release does.

`gradle :app:app:assembleDebug` builds. The widget was looked at on an emulator with made-up photos, light and dark, roundness 0 and 24.
`gradle :app:ui:testDebugUnitTest --tests '*CameraWidgetTest'` compiles but never ran here, since Maven Central limits Robolectric's Android
from where this was made; nor did the other tests on this branch. Run `gradle testDebugUnitTest` once.
