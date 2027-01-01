# Shizuku

[Shizuku](https://shizuku.rikka.app/) is a separate app that lets other apps do what a computer
connected with adb may do. With it, Escale can change things that Android otherwise keeps for its own
settings pages. Escale works without it. Everything is under Settings > Integrations > Shizuku.

## Setting it up

1. Install Shizuku or a fork of it, such as Shizuku-Next.
2. Start it, following the steps in the app. On Android 11 and later this works with wireless
   debugging, without a computer.
3. In Escale, tap **Allow**.

Shizuku stops when the phone restarts and has to be started again, unless your version of it starts
by itself. What Escale has already changed stays.

While Shizuku runs, the first row says its version and opens its own pages. A Shizuku that shows no icon among the apps has a
row in Escale's settings too, below Keyboard, so that there is always a way to it.

## What Escale may do

The page lists the permissions Escale uses. Tap one to allow it, or **Allow all** for the ones that
are missing. This includes notification access, which Android blocks for apps installed outside a
store until you allow restricted settings. The accessibility service is not on the list: banking apps
refuse to run while one is on, so it is only asked for by the notification light.

To take a permission back, use Android's settings.

## Apps

Freezing, uninstalling, stopping and holding back apps is in the [App manager](app-manager.md).

## Also

- **Assistant.** The app behind the power button can be chosen inside Escale
  ([Assistant](assistant.md)).
- **Gestures.** The gestures that lock the screen or open Recents work without the accessibility
  service. Opening the power menu still needs it.

## What runs

Escale starts a small helper through Shizuku, and that helper only knows the actions on this page
and in the app manager.
It takes no commands from other apps.
