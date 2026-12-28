# Escale

Escale is a search-first Android launcher. It is a fork of
[Kvaesitso](https://github.com/MM2-0/Kvaesitso), made into the hub of a small family of
apps: [Carnet](https://github.com/CommanderSouza/carnet-android) (notes),
[Tirelire](https://github.com/CommanderSouza/tirelire-android) (budget),
[Coffret](https://github.com/CommanderSouza/coffret-android) (passwords),
[Gallery](https://github.com/CommanderSouza/gallery-android) (photos and videos),
[Video](https://github.com/CommanderSouza/video-android) (films and series),
[Contacts](https://github.com/CommanderSouza/contacts-android),
[Phone](https://github.com/CommanderSouza/phone-android),
[Messages](https://github.com/CommanderSouza/messages-android),
[Courrier](https://github.com/CommanderSouza/courrier-android) (mail),
[Documents](https://github.com/CommanderSouza/documents-android) (PDF, text and office files),
[Clock](https://github.com/CommanderSouza/clock-android),
[Calculator](https://github.com/CommanderSouza/calculator-android),
[Music](https://github.com/CommanderSouza/music-android),
[Recorder](https://github.com/CommanderSouza/recorder-android) (sound),
[Video](https://github.com/CommanderSouza/video-android) (films and series),
[Weather](https://github.com/CommanderSouza/weather-android) and
[Echoppe](https://github.com/CommanderSouza/echoppe-android) (the app store). It also builds
in the things those apps leave to others: a news feed, calendar and contact sync, folder sync with
a WebDAV server (once the [Navette](https://github.com/CommanderSouza/navette-android) app), Syncthing
(once the [Relais](https://github.com/CommanderSouza/relais-android) app), and LocalSend.

<img src="docs/screenshot.png" alt="Escale: the home screen, and a search with a note and photos" width="620">

**Status: phase 6, the last one planned.** The launcher is forked from Kvaesitso 1.42.2 and rebranded. Carnet,
Tirelire, Coffret, Gallery, Contacts, Phone, Messages, Courrier, Echoppe, Documents, Clock, Calculator, Music, Recorder, Video and Weather follow its palette and roundness
([the contract](docs/theme-contract.md)) and show up in its search and widgets ([integrations](docs/integrations.md)). [LocalSend](docs/localsend.md), the
[feed](docs/feed.md), [calendar, contact and task sync](docs/dav.md),
[network shares](docs/shares.md), [folder sync](docs/sync.md), [Syncthing](docs/syncthing.md), [network protection](docs/network.md), the
[notification light](docs/light.md), a [code scanner](docs/scan.md), [ntfy](docs/ntfy.md) and
[automations](docs/automations.md) are built in.

## What it will be

- **A launcher first.** Kvaesitso's search, favourites and widgets, restyled with Material 3
  Expressive, dynamic colours and Material Symbols. No Google Play services, Firebase or
  other non-free libraries.
- **A feed on the left.** Swipe right from home for a news page in the style of Google
  Discover, built from [Nunti](https://gitlab.com/ondrejfoltyn/nunti)'s ideas: RSS and Atom
  feeds, OPML import, articles kept for offline reading, a reader view, and a ranking that
  learns from what you read, all on the device.
- **Calendar, contact and task sync built in.** CalDAV and CardDAV accounts from
  [DAVx5](https://github.com/bitfireAT/davx5-ose) and webcal subscriptions from
  [ICSx5](https://github.com/bitfireAT/icsx5), in one place in the settings, syncing into
  Android's own calendar and contacts. Task lists go into
  [Calendar](https://github.com/CommanderSouza/calendar-android), its companion app.
- **Network shares built in.** Folders on a computer in your network (SMB) appear in the Files app
  and wherever an app opens or saves a file.
- **Files on a WebDAV server in search.** One folder on Nextcloud, ownCloud, copyparty or any other
  WebDAV server; a tap downloads and opens a file ([how](docs/user-guide/integrations/webdav.md)).
- **Folder sync built in.** Folders on the phone in two-way sync with folders on the same WebDAV
  account, with Navette's rules: conflicts kept as copies, filters, an activity log. Files shared
  from any app go up to the cloud too ([how](docs/user-guide/integrations/folder-sync.md)).
- **Syncthing built in, if you turn it on.** Folders kept the same on all your devices, directly
  between them and without a server. Run conditions, versioning, conflicts, the web GUI, and an
  import that keeps the device ID ([how](docs/user-guide/integrations/syncthing.md)).
- **ntfy built in.** Notifications from your own scripts, servers and apps, from ntfy.sh or your own
  server, without another app ([how](docs/user-guide/integrations/ntfy.md)).
- **Network protection, if you turn it on.** The DNS server you choose, blocklists against ads and trackers, rules
  for apps and domains, and WireGuard, over the engine of RethinkDNS
  ([how](docs/user-guide/integrations/network.md)).
- **Claude, or another assistant.** Holding the power button opens it, and the search bar can hand it
  what you typed ([how](docs/user-guide/integrations/assistant.md)).
- **Codes, scanned and made.** QR codes and barcodes from the camera or a picture, with what to do
  next: join the Wi-Fi, save the contact, check where a link leads, pay a Pix
  ([how](docs/user-guide/integrations/codes.md)).
- **An app manager, without root.** Freeze, uninstall or stop apps, those that came with the phone included, keep them
  out of the background, block their network and take back their permissions
  ([how](docs/user-guide/integrations/app-manager.md)).
- **Shizuku, if you use it.** Escale gives itself the permissions it needs, runs the app manager, and sets or
  repairs the app behind the power button ([how](docs/user-guide/integrations/shizuku.md)).
- **Automations.** What the phone does by itself, when: at a time, on a charger, in a Wi-Fi, at a place, during a
  meeting, after a notification or a message from your scripts. With examples to start from, and without another app
  ([how](docs/user-guide/integrations/automations.md)).
- **OpenPGP, if you turn it on.** Escale keeps your keys, and mail apps such as K-9 Mail use them to
  encrypt, sign and decrypt. It opens and makes encrypted files too
  ([how](docs/user-guide/integrations/openpgp.md)).
- **A notification light.** A ring, a dot or another shape on the always-on display, in the colour
  of the app that has something new.
- **LocalSend built in.** A Kotlin implementation of the
  [LocalSend protocol](https://github.com/localsend/protocol), compatible with LocalSend on
  other devices. It finds nearby devices, receives in the background, sends from any file or
  search result and from the share sheet, and asks before accepting a transfer.
- **Built-in plugins for the family.** The apps stay, and Escale shows them where you already look:
  - Carnet: notes in search, a quick note, a recent-notes widget.
  - Tirelire: a month-summary widget.
  - Coffret: passwords in search. A tap copies one, and Escale never sees it.
  - Gallery: photos and folders in search, a recent-photos widget.
  - Video: videos in search, a widget to continue watching.
  - Contacts: its private contacts in search, if you allow it there.
  - Phone: a widget with your favourites and the latest calls.
  - Messages: a widget with the latest conversations, conversations and messages in search.
  - Courrier: a mail widget with the unread count, mail in search. Its OpenPGP keys come from Escale.
  - Echoppe: a widget with the app updates that wait.
  - Documents: a widget with the documents opened lately, a button for any other and one for the PDF tools.
  - Clock: a widget with alarms, timers and the stopwatch; a timer that runs shows under the clock.
  - Calculator: its answers in search, in place of Escale's own.
  - Music: artists, albums, playlists and songs in search.
  - Recorder: a widget with the newest recordings, which begins, pauses and stops one.
  - Weather: the forecast of the weather widget, and places in search.
- **One theme for every app.** Escale publishes its palette and a roundness setting, where 0
  means square corners, and the family's apps follow them. Without Escale, they keep the
  device's dynamic colours.

## Plan

Each phase ends in a release.

0. **Fork, rebrand, restyle.** Bring in Kvaesitso's code with Escale's own package
   (`local.escale.android`), name and icon. Remove the non-free parts and apply the Material 3
   Expressive look.
1. **Theme contract.** Palette and roundness settings. A read-only provider
   (`local.escale.android.theme`) with the colour roles and the corner size, plus a
   `local.escale.THEME_CHANGED` broadcast. Each app carries one small client file,
   `EscaleTheme.kt`.
2. **Integrations.** Carnet, Tirelire, Navette, Coffret, Gallery, Contacts, Phone, Messages, Courrier, Echoppe, Documents, Clock, Calculator, Music, Recorder, Video and Weather each expose a small
   provider. Escale checks each app's signing certificate before trusting it. LocalSend gets its own module and
   service.
3. **Feed.** The left page, its feeds, offline cache, reader and ranking.
4. **DAV sync.** DAVx5's sync code and ICSx5's subscriptions in one module, using Escale's own
   account types. Upstream fixes are brought in by hand.
5. **Network shares.** SMB shares in Android's file picker, after
   [CIFS Documents Provider](https://github.com/wa2c/cifs-documents-provider).
6. **Notification light** on the always-on display, after
   [AODLed](https://github.com/7Ds7/AODLed).

New work lives in its own modules (`core/theme-contract`, `features/integrations`,
`features/localsend`, `features/feed`, `features/dav`, `features/shares`, `features/sync`, `features/syncthing`, `features/network`, `features/light`, `features/shizuku`,
`features/openpgp`, `features/ntfy`, `features/automations`). Escale goes its own way from
Kvaesitso and picks up upstream fixes from new releases.

## Build

The toolchain is pinned in `mise.toml`; the Android SDK path goes in `local.properties`.

```sh
mise exec -- gradle testDebugUnitTest assembleDebug
```

The first build fetches Syncthing and compiles it with the pinned Go, which needs the Android NDK and
the network; everything stays in `features/syncthing/build`.

The Kotlin packages keep Kvaesitso's names (`de.mm20.launcher2`), so its fixes still apply.
Kvaesitso backups can be restored in Escale. The [user guide](docs/user-guide) is in this repo.

## Licence

GPL-3.0-or-later. See [LICENSE](LICENSE).

## Credits

Thanks to these open source projects:

- [Kvaesitso](https://github.com/MM2-0/Kvaesitso) by MM2-0 (GPL-3.0; plugin SDK Apache-2.0):
  the launcher Escale is forked from.
- [Nunti](https://gitlab.com/ondrejfoltyn/nunti) by Ondřej Foltýn (GPL-3.0): the ideas behind
  the feed and its ranking.
- [Readability4J](https://github.com/dankito/Readability4J) (Apache-2.0) and
  [jsoup](https://github.com/jhy/jsoup) (MIT): the reader view and reading feeds.
- [DAVx5](https://github.com/bitfireAT/davx5-ose) and [ICSx5](https://github.com/bitfireAT/icsx5)
  by bitfire web engineering (GPL-3.0), with synctools and
  [dav4jvm](https://github.com/bitfireAT/dav4jvm) (MPL-2.0): calendar and contact sync and
  webcal subscriptions.
- [iCal4j](https://github.com/ical4j/ical4j) and [ez-vcard](https://github.com/mangstadt/ez-vcard)
  (BSD): reading and writing calendars and contacts.
- [OkHttp](https://github.com/square/okhttp) (Apache-2.0): folder sync's WebDAV client, from Navette.
- [Syncthing](https://github.com/syncthing/syncthing) by the Syncthing Authors (MPL-2.0): the engine that
  keeps folders the same between devices.
- [Syncthing-Fork](https://github.com/researchxxl/syncthing-android) by researchxxl, Catfriend1, Nutomic and
  others (MPL-2.0): running Syncthing on Android, in `features/syncthing`.
- [Firestack](https://github.com/celzero/firestack), the engine of
  [RethinkDNS](https://github.com/celzero/rethink-app), by its authors (MPL-2.0): DNS, firewall and WireGuard.
- [Zip4j](https://github.com/srikanth-lingala/zip4j), [Volley](https://github.com/google/volley),
  [Gson](https://github.com/google/gson) and [jBCrypt](https://github.com/jeremyh/jBCrypt)
  (Apache-2.0, ISC): what it is built with.
- [CIFS Documents Provider](https://github.com/wa2c/cifs-documents-provider) by wa2c (MIT): the
  idea and the model for network shares.
- [AODLed](https://github.com/7Ds7/AODLed) by BinaryUnit (GPL-3.0): the notification light, itself
  after [HoleyLight](https://github.com/Chainfire/HoleyLight) by Chainfire.
- [Binary Eye](https://github.com/markusfisch/BinaryEye) by Markus Fisch (MIT): the model for the code
  scanner, and its checks for misleading web addresses.
- [zxing-cpp](https://github.com/zxing-cpp/zxing-cpp) and [ZXing](https://github.com/zxing/zxing)
  (Apache-2.0): reading and making codes.
- [ntfy](https://github.com/binwiederhier/ntfy) by Philipp C. Heckel (Apache-2.0, GPL-2.0): the protocol
  and server behind the messages from topics.
- [gemoji](https://github.com/wooorm/gemoji) by Titus Wormer (MIT): the emojis behind ntfy's tags.
- [Shizuku](https://github.com/RikkaApps/Shizuku) and its
  [API](https://github.com/RikkaApps/Shizuku-API) (MIT) by RikkaApps: the Shizuku integration.
- [App Manager](https://github.com/MuntashirAkon/AppManager) by Muntashir Al-Islam (GPL-3.0-or-later): the model for
  Escale's app manager, which has none of its code.
- [OpenTasker](https://github.com/vaimalaviya1233/OpenTasker) by SysAdminDoc (MIT): what the automations started from, and their
  templates and sunrise calculation.
- [PGPainless](https://github.com/pgpainless/pgpainless) (Apache-2.0): OpenPGP.
- [OpenKeychain](https://github.com/open-keychain/open-keychain) and its
  [API](https://github.com/open-keychain/openpgp-api) (Apache-2.0), in the version of
  [K-9 Mail](https://github.com/thunderbird/thunderbird-android) (Apache-2.0): how other apps use the keys.
- [smbj](https://github.com/hierynomus/smbj) (Apache-2.0),
  [Bouncy Castle](https://www.bouncycastle.org) and
  [MBassador](https://github.com/bennidi/mbassador) (MIT): the SMB client.
- [LocalSend](https://github.com/localsend/localsend) and its
  [protocol](https://github.com/localsend/protocol) (MIT): nearby file sharing.
- [Jetpack Compose and Material 3](https://developer.android.com/jetpack/androidx) and
  [Material Symbols](https://github.com/google/material-design-icons) (Apache-2.0): the
  interface and the icons.

Escale is not affiliated with any of these projects. It uses none of their names or logos.
