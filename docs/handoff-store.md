# Handoff: the store, on Escale's side

Written on 2026-12-27 by Duet. The store is an app of its own, [Echoppe](https://github.com/CommanderSouza/echoppe-android),
labelled *Store*. Its own `docs/handoff-store.md` has the choices, the risks and the phone tests. This branch, `duet/store`
from 0.24.0, only makes Escale know it:

- `ThemeContract.clients`: the store hears when the palette or the roundness changes.
- `CompanionApp.Store`: Escale trusts it, once its certificate is pinned.
- The widget "App updates" (`CompanionWidget.Kind.Updates`): the first four updates and how many more there are. A tap opens
  the app in the store. It is offered when the store is installed.
- Texts in English and Brazilian Portuguese, `docs/integrations.md`, `docs/theme-contract.md`, the README.

Nothing about Escale's own Shizuku helper changed, and the store does not go through it.

## Before merging

1. Merge and release nothing until Echoppe's release key exists. Put the SHA-256 of its certificate into
   `CompanionApp.Store`, which is empty now, and take out the comment above it. An empty one trusts nobody; debug builds
   know each other by their common key.
2. `gradle :app:ui:testDebugUnitTest :core:theme-contract:testDebugUnitTest`, and look at `widget_updates*` after
   `gradle :app:ui:recordRoborazziDebug --tests '*UpdatesWidgetTest'`.
3. Merge into main. There is no change to the version here.

To try on the phone: the widget with updates, without any, with the store missing, and before its first start; and the
roundness at 0, 12 and 24 with the store open.

Escale's search can already hand its words to the store: Settings > Search > Quick actions, add an app, choose Store.
