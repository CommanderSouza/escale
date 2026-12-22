# Codes

How Escale scans and makes QR codes and barcodes. The module is `features/scan` (`local.escale.scan`);
the screens are in `app/ui`, under `ui/scan` and `ui/settings/scan`. What it does for the user:
[the guide](user-guide/integrations/codes.md).

- **Origin:** the model is [Binary Eye](https://github.com/markusfisch/BinaryEye). `UrlCheck.kt` is its
  code; the rest is new and smaller.
- **Reading** (`Reader.kt`): zxing-cpp, on camera frames of up to 1920×1080 from CameraX and on
  pictures of up to 16 megapixels. The code nearest to the middle counts. Bars must read the same in
  two frames, because a single one is easily misread.
- **Meaning** (`Content.kt`, `Card.kt`, `Payment.kt`): plain Kotlin without Android, so the tests cover
  it. Addresses such as `javascript:`, `intent:` and `file:` stay text and are never opened.
- **Making** (`Maker.kt`): ZXing's Java writers. Codes are drawn in the palette's surface colours,
  always dark on light, because many cameras cannot read the reverse.
- **History** (`History.kt`): `scans.json` in the app's no-backup folder, 200 entries. Wi-Fi codes with a
  password and one-time code secrets are never written.
- **Ways in:** `ScanActivity`, from the search bar, a gesture (`GestureAction.Scan`), a quick settings
  tile and shared pictures or text. It also answers `com.google.zxing.client.android.SCAN`, which
  other apps use to ask for a scan, with `SCAN_RESULT` and `SCAN_RESULT_FORMAT`. The search action
  "Make a code" opens it with `local.escale.action.MAKE_CODE`.

Left out of Binary Eye: driving licences, postage stamps, medicine and document seals, sending scans
to a server, and scanning many codes in a row.
