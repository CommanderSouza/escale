# Handoff: Settings open Shizuku

For Claude Code, from a cloud session that had no phone. Branch `duet/shizuku`, from `main` at 0.27.0. Delete this file once it is dealt with.

Asked for: Shizuku reached from Escale's settings like Keyboard, also one that shows no icon among the apps.

## What is new

- **`ShizukuAccess`** (`features/shizuku`): `running` says the version and whether it has root, `settings()` opens Shizuku the way Android opens any app, and
  `isWithoutIcon()` says whether the installed one has nothing of the category `LAUNCHER`.
- **Settings > Integrations > Shizuku** has a first row while it runs, with its version, that opens Shizuku's own pages. While it does not run, the banner
  opened it already, and still does.
- **Settings** has a row *Shizuku* below *Keyboard*, only when the installed one has no icon. With the usual one nothing changes here.
- Three texts in English and Brazilian Portuguese, and the two pages in `docs/`.

No name or ID of an app is checked or compared: whatever provides Shizuku's permission counts, as before.

## Merging

It touches few lines, and `git merge-tree` finds no conflict with `duet/companions`, `duet/router`, `duet/camera`, `duet/files` or `duet/syncthing-look`, so its
place among them does not matter. Last is simplest. After it, run the tests of `app/ui` and `features/shizuku`.

## Checked here

`OpenShizukuTest` (3), `SettingsPagesTest` (2) and `AppManagerScreensTest` (88) pass. Never ran on a phone.

## On the phone

1. With a Shizuku that has an icon: Settings has no row for it. Integrations > Shizuku shows its version and opens it.
2. With one that has none: the row stands below Keyboard, says how it runs, and opens it. Stop the service there, come back: the row says so.
3. The app manager, network shares and every other page that uses Shizuku work as before.
