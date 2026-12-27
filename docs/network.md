# Network protection

How Escale runs its DNS, firewall, blocklists and WireGuard. The module is `features/network`; its screens are in
`app/ui`, under `ui/settings/network`. What it does for the user:
[the guide](user-guide/integrations/network.md).

- **The engine** is [firestack](https://github.com/celzero/firestack), the one of
  [RethinkDNS](https://github.com/celzero/rethink-app): a Go library (MPL-2.0) that reads the VPN's packets, answers DNS,
  opens the connections on the apps' behalf and speaks WireGuard. It comes from Maven Central,
  `com.celzero:firestack`, pinned to the commit RethinkDNS itself uses.
- **Not the app.** RethinkDNS's own service, database and screens are not used: only the engine is.
- **Files:**
  - `Network` is the only door for the rest of Escale.
  - `NetworkService` is Android's `VpnService`: the interface, its routes, the network below, notifications.
  - `Engine` translates between the engine's callbacks and `Policy`.
  - `Policy` decides what happens to a question or a connection. It is plain Kotlin without Android, as are
    `WireGuardConfig`, `Domains`, `DnsServer` and `Cidr`, and has the tests.
  - `Lists` fetches and compiles the blocklists, in the launcher's process.

## Two processes

The service runs in `:network`. A crash of the launcher leaves the connection up, and one of the engine leaves the
launcher up. `LauncherApplication` returns at once in that process: no Koin, nothing of the launcher.

- They share the files in `no_backup/network`: `config.json` (written by the launcher only), `lists/*.bin`, `on` (the
  switch, which both may move) and `problem` (why it ended). WireGuard's private keys are in `config.json`, so it is out of
  Android's backup and of Escale's own.
- The launcher starts the service after each change, and it reads the config again. Status and activity come back over
  the binder `INetwork`, as JSON, once a second and only while a screen shows them.

## What happens when

| | |
|---|---|
| The engine crashes, or Android kills the process | Android starts the service again (`START_STICKY`). Until then the phone uses the network directly. |
| It breaks down three times within three minutes | `StartGuard` turns it off and a notification says so. |
| Another VPN is turned on | Android ends this one (`onRevoke`): it turns off and a notification says so. |
| Escale is updated, or the phone restarts | `NetworkBootReceiver` starts it. Always-on VPN does it earlier. |
| "Block connections without VPN" is on in Android | No connection at all while the service is down. Apps that are left out go through it. |

## Decisions worth knowing

- **DNS:** every question on port 53 is answered by the engine, whichever server an app names. Without an answer from the
  chosen server there is none; no other one is asked. The server's own address and WireGuard's endpoints are looked up through
  the network's DNS, outside the tunnels. Names of a local network (`.lan`) always go there.
- **Split tunnels without DNS:** the engine refuses a WireGuard config without a DNS server with
  `proxy: invalid config`, and routes any server it gets into the tunnel. `WireGuardConfig.toEngine` gives it the
  tunnel's own address, which satisfies it and changes nothing.
- **Escale's own traffic:** the engine always lets its own user ID out directly, and it shares that with the launcher.
  Under an alias (`Engine.OWN_ALIAS`) the launcher is an app like any other, so its sync reaches a server behind
  WireGuard. The engine's sockets are kept out of the VPN with `protect`.
- **IPv6:** the interface only has an address when the network below or a tunnel has IPv6. Without one, Android blocks it, so it
  never goes around the VPN. A tunnel that takes all IPv4 but no IPv6 blocks IPv6 as well.
- **Lists:** compiled into sorted 64-bit hashes that are mapped into memory, not loaded. An Adblock rule covers the
  subdomains, a line of a hosts file only itself. The names an answer leads on to (CNAME) are checked too.
- **No server of Rethink's** is ever asked: `onPrequery` returns null, or the engine would fetch how popular a domain is.
- **ABI:** only `arm64-v8a` is packed, as with Syncthing.

## Limits

- Android asks DNS questions on the apps' behalf, so the activity does not say which app a question came from. A blocked app
  can still look up names; it cannot connect.
- Before Android 10 no app's rule but "Left out" works: Android does not tell whose a connection is.
- An app with DNS over HTTPS of its own goes past the lists. A strict Private DNS setting in Android does so for the
  whole phone; the page warns about it.
- The private space and a work profile have networks of their own, without this VPN.
- WireGuard only. No AmneziaWG, SOCKS or Orbot.

## Update the engine

Take the commit that RethinkDNS pins (`firestackCommit` in
[its gradle.properties](https://github.com/celzero/rethink-app/blob/main/gradle.properties)) and set `firestack` in
`gradle/libs.versions.toml`. The API has no stable version: `Engine` implements its `Bridge`, so what changed shows
when it compiles, but read the engine's history for settings whose meaning changed. Then try DNS, a list, a
blocked app and a split tunnel on a phone.
