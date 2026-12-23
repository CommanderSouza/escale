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

## What Escale may do

The page lists the permissions Escale uses. Tap one to allow it, or **Allow all** for the ones that
are missing. This includes notification access and the accessibility service, which Android blocks
for apps installed outside a store until you allow restricted settings.

To take a permission back, use Android's settings.

## Freezing apps

**Freeze** is in the menu of an app: hold its icon, then the three dots. A frozen app keeps its data
but cannot run, notify or be opened, and it disappears from Escale. Unfreeze it on the Shizuku page,
or in Android's settings, where it is called disabled.

System apps, Escale, Shizuku, the keyboard in use and device administrators cannot be frozen.

## Also

- **Assistant.** The app behind the power button can be chosen inside Escale
  ([Assistant](assistant.md)).
- **Screen lock.** The gesture that locks the screen works without the accessibility service.

## What runs

Escale starts a small helper through Shizuku, and that helper only knows the actions on this page.
It takes no commands from other apps.
