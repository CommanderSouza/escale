# Integrations

How Escale shows notes from Carnet, the month from Tirelire and sync from Navette.

## Trust

- **Escale checks the app.** It answers to a companion only when the package is signed with the
  certificate pinned in `features/integrations/.../CompanionApp.kt` (SHA-256).
- **The app checks Escale.** Each app's provider answers only `call()`, and only from
  `local.escale.android` signed with Escale's certificate. Anyone else gets a `SecurityException`.
- A debug Escale (`local.escale.android.debug`) talks only to debug apps signed with the same key.

The app's side is one file, `features/integrations/client/EscaleProvider.kt`, copied unchanged into
each app at `local/escale/integration/`. Change every copy together.

## Calls

Authority: `<package>.escale`. Every answer but `sync` has `ready`: false means the app has to be
opened first (no storage access, no account).

| App | Method | Argument and extras | Answer |
|---|---|---|---|
| Carnet | `search` | the words; `limit` | `paths`, `titles`, `excerpts` (string arrays), `modified` (ms) |
| Carnet | `recent` | `limit` | the same, newest first |
| Tirelire | `month` | `YYYY-MM`, or none for the current month | `month`, `previous`, `next`, `current`, and `amounts` when there is a budget: `in`, `carry`, `pay`, `income`, `repayments`, `out`, `bills`, `cards`, `oneoffs`, `free`, as text ready to show |
| Navette | `status` | | `online`, and per folder `names`, `states`, `errors`, `lastSync` (ms), `done`, `total`, `conflicts` |
| Navette | `sync` | | `started`: false when Navette has to be opened |

An app says its data changed with `notifyChange` on `content://<package>.escale`; Escale asks again.

## Screens

Explicit intents to `<package>.MainActivity`: `local.carnet.action.OPEN` (extra `path`),
`local.carnet.action.CAPTURE`, `local.tirelire.action.ADD`, `local.tirelire.action.MONTH`,
`local.navette.action.PAIR` (extra `name`).
