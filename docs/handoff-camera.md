# Handoff: Camera

For Claude Code. Branch `duet/camera`, from 0.27.0 (`641ad2f`). Its other half is the new app in `camera-android`, branch
`duet/camera`, whose `docs/handoff.md` has the phone tests. Delete this file when it is merged.

## What is here

- **Camera is a companion app**: `CompanionApp.Camera`, and one of `ThemeContract.clients`.
- **A widget, "Camera"** (`CompanionWidget.Kind.Camera`, `widgets/companion/CameraWidget.kt`): four buttons that open the camera for a
  photo, a selfie, a video or a night photo, and its last four photos. A tap on one shows it in Gallery, or in another app without it.
- `Integrations`: `cameraShots`, `openCamera`, `openShot`.
- Texts in English and pt-BR, `photo_camera_24px` and `videocam_24px`, `docs/integrations.md`.

## To do when merging

1. Make Camera's release key, and put its certificate in `CompanionApp.Camera`. It is `null` now, so a release build finds no Camera.
   A debug Escale and a debug Camera signed with the same key work without it.
2. Other branches add to the same lists; see *Merging with the others*.

## Merging with the others

@@MERGE@@

## Choices

- **The photos come from Camera, not from Android's media store**: Escale would need the permission for all photos for that. Camera sends four
  JPEGs of 240 pixels with its answer, and says when there is a new one.
- **The buttons open the camera as anyone can**, by `local.camera.action.OPEN`: it only opens, and takes nothing by itself.
- **No step for Automations**: a camera that takes photos unasked is better not there.

## Never tried

Everything between the two apps on a phone: the check of the certificates, the buttons, a new photo showing in the widget by itself. The widget
was only drawn, by `CameraWidgetTest`.
