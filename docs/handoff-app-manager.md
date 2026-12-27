# Handoff: app manager

For Claude Code on Ricardo's machine. Branch `duet/app-manager`, from `main` at `8b5c2ebba` (0.23.0). Written 2026-12-27 by a
Duet session. What the user sees is in [the guide](user-guide/integrations/app-manager.md).

## What was asked, and what became of it

A built-in app manager like App Manager 4.1.1, with the basics only and without root.

- **Done:** freeze (disable), uninstall, no background work, network per app, force stop, permissions, clear data; most of it
  for several apps at once.
- **Not possible:** clearing the cache of **one** app. `pm clear --cache-only` needs `INTERNAL_DELETE_CACHE_FILES`, which adb
  does not have; Android 16 then never answers, and the command hangs. In its place there is "Clear the cache of all apps" (`pm trim-caches`)
  and Android's own page for the app.
- **Left out, as he chose:** tracker scan, debloat list, and the rest of App Manager. Blocking single services or
  receivers and backing up data need root.

## How it is built

- `features/shizuku`: `Helper`/`IHelper` got the new commands (`ShizukuAccess.VERSION` is 3), `PhoneApps` reads the apps and is
  the only way to change one, `AppGuard.kt` says what has to stay on, `AppPermissions.kt` groups permissions.
- `app/ui/.../settings/appmanager`: the list, an app's page, its permissions, and the actions for several apps (`Batch.kt`).
- The network rules are those of `features/network` (`Network.change`, the same dialog). There is no second list.
- No code of App Manager is in it. Its way of holding an app back (`RUN_IN_BACKGROUND` and `RUN_ANY_IN_BACKGROUND` on ignore) is
  the same; Escale also takes the app off battery saving's exceptions, as Android's settings do.

## Choices he may want to change

1. **One word: Freeze.** App Manager freezes in four ways: disable, suspend, hide, and suspend with a force stop. Escale's old Freeze was
   already the first (`pm disable-user`), the strongest that adb can do: hiding needs root, and a suspended app can still work in the
   background. So Freeze and Disable are one switch, called Freeze. The list of frozen apps moved from the Shizuku page to the app
   manager, under Off.
2. **System apps can go, parts of Android cannot.** Kept: whatever shares an ID with Android's core, always runs, or comes in an
   Android module; what Android looks for at its start and does not start without (installer, permission controller, fused location, …);
   the providers of contacts, calendars, files and downloads; WebView. Also whatever is in use: home screen, Recents, keyboard, phone app, device
   administrators, Shizuku. The reasons show on the app's page. The rules are in `AppGuard.kt`.
3. **The phone app in use can no longer be frozen**, also from the app's menu, where it could before.
4. Freezing an app you installed does not ask. Freezing or uninstalling a system app does, and clearing data always does.
   Force stop and "Never in the background" do not.
5. An app you installed is uninstalled in Android's own dialog, which works without Shizuku. Only several at once go through Shizuku, after one question.
6. Giving the location back means "while the app is open". "All the time" is left to Android's page.
7. "Manage" is new in an app's menu in the launcher. Freeze and Uninstall stay there as well.
8. Work profiles and the private space are left alone.

## Checked here

- Debug build, and the release variant through R8; the unit tests of `features/shizuku`, `features/network` and `app/ui`; the screens as pictures in light and dark at roundness 0 and 24, some in pt-BR.
- **On an Android 16 emulator** (API 36, AOSP, no Google apps, very slow):
  - Escale's own `Helper` class ran with adb's rights: every command did what it says, and the errors read well.
  - Escale's debug build, with a small program in Shizuku's place that handed its calls to that `Helper` (not in the branch): freeze and unfreeze,
    background, force stop, permissions, clear data, uninstall and bring back were tapped on the pages, and two system apps frozen
    at once. The questions, the calls and the pages afterwards were right.
  - It read uninstalled, frozen, held back and unrestricted system apps correctly after adb changed them. Of the 99 apps there
    it keeps about half on as parts of Android.
  - `appops … default` for `RUN_ANY_IN_BACKGROUND` counts as **restricted** on Android 16, so the helper sets `allow`.
  - `pm revoke` of a permission fixed by the system answers "ok" and does nothing, so `PhoneApps.permit` looks again.
- LineageOS 23.2's source was read for each command, since the emulator is not LineageOS.

## Not checked

- **Never with the real Shizuku.** Only the connection to it is untested, and that code is as before.
- Nothing ran on a phone, on LineageOS, or on the Nothing Phone's own system apps. The release build was never signed or run.
- On the emulator, "Clear the cache of all apps", network rules and uninstalling an app in Android's own dialog were not tapped.
- Whether freezing any particular system app is harmless there.

## To test on the phone

Use the **release** build, with Shizuku running.

1. **The list.** Settings > Integrations > App manager opens within a second or two. Apps frozen before are under Off.
2. **Freeze** an app you installed, from its page: it is gone from Escale. Unfreeze it: it is back, with its data.
3. **A system app** you do not need, such as the calculator or a wallpaper app: freeze it (it asks), then unfreeze. Then uninstall it, and
   bring it back under Off.
4. **What stays on.** The pages of Settings, Trebuchet, your keyboard, your phone app and Shizuku have no Freeze and say why.
5. **Background.** Set a messenger you can spare to Never, close it, send yourself a message: it comes late or when you open it. Android's
   battery page for the app shows "Restricted". Set it back.
6. **Network.** Block an app here: Network protection > Apps shows the same rule. With protection off, the page says that the rule has no effect yet.
7. **Force stop** a music player while it plays.
8. **Permissions.** Take the camera from an app and open it: it asks again. Try one of a system app that Android keeps: a message says so.
9. **Clear data** of an app you can spare: it asks, then the app starts as new.
10. **Several at once.** Hold an app, choose two more, one of them a system app, and freeze them from the menu. Unfreeze them the same way.
11. **Clear the cache of all apps**, from the menu of the list: it says how much was freed. Escale still works after it.
12. **Uninstall** an app you installed from its page: Android asks, and the page closes when the app is gone.
13. **Without Shizuku** (stop it): the banner says what still works, the rest is grey, and 6 and 12 still work.
14. **From the launcher.** Hold an app's icon, three dots, **Manage**: its page opens, and back leads to the launcher.

If Shizuku answers with something odd after the update, it may still run the old helper: stop and start Shizuku.
If it fails: `adb logcat | grep -E "Shizuku|AndroidRuntime"`.

## Next step

Build the release variant and go through 1 to 5. Then merge, and delete this file.
