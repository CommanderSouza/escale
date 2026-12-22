# Notification light

How the light gets onto the always-on display. The module is `features/light` (`local.escale.light`);
its settings and the editor are in `app/ui`, under `ui/settings/light`. What it does for the user:
[the guide](user-guide/integrations/notification-light.md).

- **Origin:** adapted from [AODLed](https://github.com/7Ds7/AODLed) at commit 8ce22c5: the drawing
  (`render/`), the geometry, `PendingTracker`, `OverlayController` and their tests.
- **No services of its own.** Escale's notification listener passes on what arrives
  (`LightNotifications`), and Escale's accessibility service opens the window (`LightOverlay`), as
  only that kind of window shows on the always-on display. Turned off, neither does any work.
- **What lights up** (`Qualify.kt`): notifications that can be dismissed, are not silent, pass Do Not
  Disturb and the choice of apps. The colour is a role of the launcher's dark palette, from
  `ThemePublisher`.
- **Drawing in doze:** the display sleeps between frames, so each redraw takes a short wake lock,
  with a hidden level that lets the frame reach the panel. A still light is drawn once.
- **Burn-in:** the light moves a little every three minutes and each time the screen turns off.
- **Settings:** `light.json` in the app's private files. Backups leave out the positions, which are
  pixels of one phone's screen.

Left out of AODLed: colours of its own, Samsung's One UI workarounds, and pulses that flash more than three times a second.

Tests: `./gradlew :features:light:testDebugUnitTest`. The emulator has no always-on display. To see the
light there, make `LightOverlay.evaluate` pass `false`, which shows it over everything.
