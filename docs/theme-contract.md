# Theme contract

How Escale shares its look with the family's apps. Version 1.

- **Provider:** `content://local.escale.android.theme` (a debug Escale: `local.escale.android.debug.theme`).
  Read-only and open to any app: it holds colours and a corner size, nothing private.
  `ContentResolver.call(authority, "theme", null, null)` returns a `Bundle`:
  - `version`: `1`. Ignore an answer with another version.
  - `corner`: the base corner size in dp. 0 is square, 12 is Material's default.
  - `light` and `dark`: a `Bundle` each, from the role's name in Material 3's `ColorScheme`
    (`primary`, `surfaceContainer`...) to its ARGB colour. Every colour is final, also when the
    palette is the device's own.
- **Broadcast:** `local.escale.THEME_CHANGED`, sent to each app's package when the theme changes. It
  carries no data: read the provider again.
- **Client:** `core/theme-contract/client/EscaleTheme.kt`, copied unchanged into Navette, Carnet,
  Tirelire, Coffret, Echoppe, Keyboard and Courrier (which also lays it over its views). Gallery, Contacts, Phone, Messages and Calendar read the provider
  through `EscaleLook` in escale-commons, as they are built with views. The client keeps the last theme, so an app draws at once and never waits for the launcher, and
  falls back to the device's dynamic colours when Escale is not installed. Change every copy together.
  Router is written in Flutter: its own `EscaleTheme.kt` reads the provider the same way and hands the answer to Dart.

An app sizes its own corners with `rounded(16.dp)`, which scales them by `corner / 12`. Material's own
fully round parts (buttons, chips, switches) stay round at 0: no theme can change them.

A new app needs the client file, `<queries>` for Escale's package, the receiver in its manifest, and
its package in `ThemeContract.clients`.
