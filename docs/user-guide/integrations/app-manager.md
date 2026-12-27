# App manager

Every app of the phone in one place: freeze it, uninstall it, end it, keep it out of the background, block its network,
take back its permissions or clear its data. No root is needed. Everything is under Settings > Integrations > App
manager, and **Manage** in the menu of an app (hold its icon, then the three dots) opens its page.

## With and without Shizuku

Most of it needs [Shizuku](shizuku.md) to be running, as Android keeps these things to itself and to adb.

| | Without Shizuku | With Shizuku |
|---|---|---|
| Uninstall an app you installed | yes, Android asks | yes |
| Network access | yes | yes |
| Android's own page for the app | yes | yes |
| Freeze, force stop, background, permissions, clear data | no | yes |
| Uninstall an app that came with the phone, and bring it back | no | yes |
| Several apps at once, the cache of all apps | no | yes |

What you change stays, also when Shizuku stops or the phone restarts.

## The list

**Yours** are the apps you installed, **System** those that came with the phone, and **Off** those that are frozen, and
system apps that you uninstalled. A search looks in all three, by name or package.

Hold an app, or use **Select apps** in the menu, to do something to several at once. Freezing, uninstalling and clearing
data ask once and name the apps.

## What you can do

- **Freeze** turns an app off. It keeps its data, but cannot run, notify or be opened, and it disappears from Escale.
  Android's settings call this *disabled*. For apps you installed it is also in the app's menu.
- **Uninstall.** An app that came with the phone is taken away from you, with its data; its file stays in the part of the phone
  that cannot be changed. That frees no space there, but you can always bring the app back, under Off.
- **In the background.** *As Android decides* is the usual state. *Unrestricted* takes the app out of battery saving.
  *Never* means that it only works while it is open: no jobs, no alarms, no services. Its notifications come late or not at
  all, so leave it off for messengers.
- **Force stop** ends an app now. It comes back when you or another app opens it.
- **Permissions.** A switch for each thing that Android asks about, such as the camera or the location. An app can ask
  again for what you took back. Giving the location back means while the app is open; "all the time" is on Android's page.
- **Clear data** deletes the app's accounts, settings and files for good.
- **Network** is the same rule as in [Network protection](network.md), and only works while that is on.

**Clear the cache of all apps** is in the menu of the list. Android does not let adb empty the cache of one app; its own page
for the app does.

## What stays on

Some apps cannot be frozen or uninstalled, and their page says why:

- parts of Android without which the phone does not work or does not start, the file picker included
- Escale, Shizuku, and the home screen in use; also the app that draws Recents and the gestures
- the keyboard in use, and the only one that can type a password before the phone is unlocked
- the phone app in use, and device administrators

Other system apps are yours to decide. Escale asks first, and says so when an app belongs to the phone's hardware or handles
emergency calls. Freeze an app for a few days before you uninstall it: that is easier to take back.

## If something stops working

Unfreeze the app or bring it back, under Off. If the phone does not get that far, connect it to a computer with adb:

```
adb shell pm list packages -d                      # what is frozen
adb shell pm enable PACKAGE                        # unfreeze
adb shell cmd package install-existing PACKAGE     # bring a system app back
```
