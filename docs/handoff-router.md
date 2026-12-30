# Handoff: Router in Escale

For Claude Code on Ricardo's machine. Written 2026-12-30. Router is the OpenWrt app forked from LuCI Mobile: `luCI-android`, branch
`duet/escale`, whose `docs/handoff.md` has what the app does, how to make its key, the order of both releases and the tests of the
app itself. This branch, `duet/router`, starts at `main` (641ad2ff, 0.27.0) and raises no version.

## What changed

- `CompanionApp.Router` (`local.luci.android`). **Its certificate is `null`** until the release key exists: a release of Escale then treats
  Router as missing. A debug Escale needs none.
- A widget, *Routers*: each saved router with "Internet works", "No internet" or "Out of reach", the number of devices and since when
  it is on. A tap opens that router in Router. While the widget is on the screen, Escale asks Router to look once a minute.
- A search action, *Router*, which looks for a device there.
- Router is in `ThemeContract.clients`, so that it follows a change of the look at once.
- `docs/integrations.md`, `theme-contract.md`, the README and the user guide say so. Texts are in English and pt-BR.

## Read these most carefully

1. `Integrations.routers()`: `refresh` may take 20 seconds, and Escale's own wait ends after 5. The answer then comes by Router's
   `notifyChange`, and `status` is asked again. Android gives Router the network only while the call lasts.
2. `CompanionApp.kt` and `Companions.isInstalled`: an app without a certificate is never trusted by a release.
3. `RoutersContent` and `routerState` in `widgets/companion/CompanionWidget.kt`.

## Build and test

```sh
gradle :app:app:assembleDebug
gradle testDebugUnitTest
gradle :app:ui:testDebugUnitTest --tests '*Routers*' --tests '*SearchInAppsTest'
gradle :app:ui:recordRoborazziDebug --tests '*RoutersWidgetTest'   # app/ui/build/screenshots/widget_routers_*
```

930 unit tests ran here, `RoutersTest` and `RoutersWidgetTest` among them. Two needed a word: `SyncTest.anUnreadableFolderIsLeftAlone` fails when the tests run as root, as they did here, and
`AutomationsTest`, *many messages at once do not turn it off*, failed once on a busy machine and passed alone. This branch touches neither.
The widget was looked at as a picture, light and dark, roundness 0 and 24.

## Never tried

The widget with a real Router in one Escale on a phone: the simulated phone here was too slow to draw Escale, which only started there,
without a crash, and told Router that the look had changed. Router's own answers were tried against an app that posed as Escale, and
Escale's reading of them in `RoutersTest`. Nor was a release of Escale built on this branch.

## To test on the phone

The tests of the two together are numbers 4 to 9 in `luCI-android/docs/handoff.md`. Here besides:

1. Add *Routers* from the widget list: it has its icon, and is only listed while Router is installed.
2. Without a router saved in Router, the widget says that Router has to be opened first; uninstalled, that it is missing.
3. Switch on *Router* among the search actions, search a device's name, tap it.
4. Leave the home screen for an hour with the widget on it: Router does not show up in the battery use.

## Merging

- **`main` and `duet/syncthing-look`:** no conflicts, in any order.
- **`duet/companions`** (and the smaller branches it is made of): merge it first, then this one. Thirteen files conflict, and in each both sides
  only add to the same list, so keep both: `README.md`, `docs/handoff.md`, `docs/integrations.md`, `docs/user-guide/search/quickactions.md`,
  `SearchInAppsTest.kt`, `strings.xml` twice, `ThemeContract.kt`, `SearchInAppAction.kt` (one comma and one semicolon between the two
  entries), `CompanionWidget.kt` in `data/widgets` (the same), `CompanionApp.kt`, `Integrations.kt` and `WidgetsService.kt`. The `null`
  certificate is the same change in both.
- After merging, delete `duet/router` and this file.
