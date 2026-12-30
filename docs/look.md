# Escale look

The rules every companion app follows so it looks like part of Escale (this repository,
`app/ui/.../component/preferences`, `settings/shares`, `component/SearchBar.kt`, `LauncherCard.kt`).
Colours and corners come from `EscaleTheme.kt` (Compose) or `EscaleLook` (views, escale-commons);
copy the code into each app, no shared library.

## Corners: one scale from the roundness

Escale's roundness `r` (0 to 24, default 12) is the `medium` corner. Every other size is a
multiple of it (`EscaleTheme.shapes()`), so `r = 0` is square everywhere and `r = 24` is round
everywhere:

| Role | Shape | r=12 |
|---|---|---|
| list rows inside a group, outlined text fields (Material's default) | `extraSmall` (r/3) | 4 |
| chips, small buttons, inner corners of a button group | `small` (2r/3) | 8 |
| cards, preference groups, the search/filter field, snackbars | `medium` (r) | 12 |
| outer corners of a button group, FABs, large cards | `large` (4r/3) | 16 |
| dialogs, bottom sheets, side panels (open edge) | `extraLarge` (7r/3) | 28 |

- No full pills (`CircleShape`, `50%`, Material's default `SegmentedButton`, `ButtonGroupDefaults`
  pill ends) unless Escale draws that very control as a pill. Pass shapes from the scale.
- **Exception:** the shutter in Camera is a circle at every roundness, as Ricardo asked: square, it no longer looks like one.
- Views: `EscaleLook` sets `shapeAppearance*` and the corner values in `res/values/escale.xml`;
  any drawable with a hard-coded radius uses those dimens instead.

## Controls and heights

- One height per row of controls: a button next to a field has the field's height and corner.
- Search or filter: **one** field, Escale's search bar: 48 dp (56 dp in a top bar), filled
  `surfaceContainerHigh`, no outline, `medium` corners, search icon leading, clear icon trailing.
  A scope (folder, account, calendar) is a small chip or icon **inside** the field, leading or
  trailing, never a separate button beside it.
- Choosing a view or pane: a connected button group (`ToggleButton`s) with `large` outer and
  `small` inner corners, 40 dp, or tabs in the top bar. Never Material's pill segmented row.
- Buttons: filled for the main action, tonal for the second, text buttons in dialogs. Buttons in
  a screen's content (not dialogs) take `medium` corners and 48 dp, like the search field. Text
  fields: outlined, Material's default `extraSmall` corners, in dialogs and forms only; an action
  on the field (browse, show password) is a trailing icon inside it.
- FAB: one per screen, for the main "new" action, `large` corners, primary container.

## Screens

- **Top app bar:** `surfaceContainer`, turns `surfaceContainerHigh` when scrolled; back arrow on
  sub-screens; title `titleLarge`. Settings, About and rare actions in the ⋮ menu.
- **No hamburger drawers.** Views go in the top bar (a title menu or button group) or a bottom
  navigation bar. A side panel that is the content itself (Carnet's file tree) is opened by a
  content icon (folder), not ☰, and holds no Settings or About.
- **Background:** screens are `surfaceContainer`; content sits on `surfaceBright` cards. The
  view-based forks (Contacts, Messages, Phone, Gallery) do the same through escale-commons: lists set
  `app:escaleCards="true"`, rows in a layout use `EscaleGroup` with `EscaleCards.group()`.
- **Lists as Escale's preferences:** rows grouped in a card (`medium` corners for the group,
  `extraSmall` per row, 2 dp gaps between rows, 12 dp screen margins, 12 dp between groups).
  Row: 56 dp min, 16 dp padding, leading Material Symbol in `primary` in a 56 dp slot,
  title `titleMedium`, summary `bodyMedium` `onSurfaceVariant`, trailing control.
  Group title: `titleSmall` in `secondary`, padded 16/16/16/8.
  Long content lists (messages, notes) may be flat on `surface`, but with the same row metrics.
- **People** are round at every roundness. A person's page: a 120 dp photo, the name, one row of equal
  buttons (the main one filled), then the details as cards with an icon on the first row of each kind.
  An index of letters stands in a 32 dp gutter beside the cards.
- **Forms:** one card per kind of field, outlined fields with the type inside, "+" as the card's last row.
- **Settings screens** are exactly Escale's `PreferenceScreen`: centred top bar, groups as above,
  switches trailing. The Fossify forks get this from escale-commons' `EscaleSettings`, which
  regroups any `settings_holder` at run time (upstream layouts untouched).
- **Dialogs:** `AlertDialog`, `extraLarge` corners, `surfaceContainerHigh`, text buttons.
  Sheets: `extraLarge` top corners, drag handle.
- **Empty states:** a 64 dp Material Symbol in `onSurfaceVariant`, 24 dp gap, `bodyMedium`
  centred text (Escale's `LargeMessage`), plus one button when there is an obvious next step.
- **Status/progress:** a card with a leading icon and one short line, never raw text dumps.
- **Icons:** Material Symbols Rounded (`sym_*.xml`), 24 dp, the same symbol for the same action
  across the family. Menus have leading icons.
- **Type:** Material 3 roles only: `titleLarge` bar titles, `titleMedium` row titles, `bodyMedium`
  summaries, `labelLarge` buttons, `titleSmall` section titles.
- **Spacing:** 4 dp grid; 12 dp screen margins, 16 dp inside cards, 8 dp between controls.
- **Colours:** every colour from the palette roles; meaning colours (calendars, labels) excepted.

## Checking

Roborazzi (Compose) or Robolectric captures (views) of the main screens with sample data, light
and dark, roundness 0 and 24, in `app/src/test/screenshots/`. Escale's theme is injected by
writing the `escale_theme` preference before drawing.
