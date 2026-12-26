# Handoff: network protection

For Claude Code on Ricardo's machine. Branch `duet/network`, from `main` at `9c7e221`. Written 2026-12-26 by a Duet session.
How it works is in [network.md](network.md), what the user sees in [the guide](user-guide/integrations/network.md).

## What was asked, and what became of it

DNS of the user's choice, a firewall for apps and domains, WireGuard, and list-based ad and tracker blocking, on
RethinkDNS's backend rather than one written from scratch.

- **Kept:** any DNS server (HTTPS, TLS or plain), rules for apps and for domains, blocklists on the phone, WireGuard with several
  tunnels at once, "leave the local network alone" (RethinkDNS's "do not route private IPs"), a short activity log.
- **Left out:** Orbot and other proxies, rules for a domain in one app only, RethinkDNS's own lists and servers. The last
  message asked for something simple, and RethinkDNS's engine speaks no VPN protocol but WireGuard. Orbot could come later as
  a SOCKS proxy, which the engine supports.

## The choice of engine

| | |
|---|---|
| **firestack as a library** (chosen) | RethinkDNS's engine without its app. MPL-2.0, published on Maven Central, signed. DNS, firewall hooks and WireGuard in one, in use in RethinkDNS today. About 20 MB unpacked. |
| Fork RethinkDNS into Escale | Some 330,000 lines of Kotlin with its own database, service and screens. Every update of it would be a merge. |
| Keep RethinkDNS as an app and control it | It offers other apps no way to do that: nothing in its manifest is open to them but the VPN itself and its tile. |
| wireguard-android plus a DNS proxy of our own | WireGuard only. Two things cannot both be the phone's VPN, so DNS and firewall would have to be written anyway. |

What is ours is small: about 1,900 lines for the service, the rules, the lists and the WireGuard file reader, and the screens.

## Finished

- `features/network`: service in its own process, rules, lists, WireGuard. Three broken starts in a row turn it off instead of
  leaving the phone without a connection.
- Screens under Settings > Integrations > Network protection, English and pt-BR.
- Guide, technical page, README and the licence entry.

## Checked here

- `:app:app:assembleDebug` builds, and the release variant compiles and goes through R8 (`minifyReleaseWithR8`). The classes and
  methods the engine calls by name kept their names. The unit tests of `features/network`, `app/ui` and `app/app` pass.
- The screens were drawn with `NetworkScreensTest` (light with roundness 24, dark with 0) and looked at.
- `Engine.kt` ran against the real engine, built for a PC from the pinned commit, in a network of its own with made-up servers:
  48 checks. DNS over HTTPS, TLS and plain, no quiet fallback, lists with subdomains and CNAME, app rules, a
  split tunnel without DNS, a tunnel for everything with and without DoH, a new interface, a change of network, 200 MB
  and 300 sites at once.
- The real lists compile in under a second on a PC: HaGeZi Light 103,799 domains in 0.8 MB, Pro 241,079 in 1.9 MB.
- **Why the "Home" tunnel failed in RethinkDNS:** the engine answers `proxy: invalid config` to any WireGuard file
  without a `DNS` line. That was reproduced, and `WireGuardConfig.toEngine` avoids it.

## Not checked

- **Nothing ran on a phone.** There was no emulator. That leaves everything Android does: the VPN permission, routes, telling
  whose a connection is, `protect`, the notification, restarts and always-on.
- **The release build was never signed or run.** It is the one to try: `config.json` and the binder's JSON use
  `@Serializable` classes.
- IPv6, battery use, and memory on a phone.

## To test on the phone

Use the **release** build. Turn RethinkDNS and the WireGuard app off first: Android allows one VPN.

1. **Start.** Turn on "Protect this phone", allow the VPN. The key symbol and the notification show; websites and apps work.
2. **DNS.** Choose AdGuard DNS, open <https://adguard.com/test.html>: it says you use AdGuard DNS. Then "Another server" with
   your own address.
3. **A wrong server.** Type `https://dns.example.com/dns-query`: no site opens, and the page says that the server does not answer.
4. **Lists.** Blocklists shows a number of domains under HaGeZi Light. An app or a site with ads has fewer; the blocked names are in Activity.
5. **An app.** Block one: it is offline, others are not. Set it to "Only on Wi-Fi" and turn Wi-Fi off and on.
6. **A domain.** Block `example.com` and open it; let it through again from Activity.
7. **The Home tunnel.** Import the file that failed in RethinkDNS and turn it on. On **mobile data**, open the home server by its
   address, then a normal site. The tunnel's page says Connected.
8. **Escale through the tunnel.** Still on mobile data: folder sync, network shares or a server only reachable at home.
9. **DNS with the tunnel.** DoH chosen and Home on, both at once.
10. **Change of network.** With Home on, walk from Wi-Fi to mobile data and back: both the tunnel and sites go on within seconds.
11. **At home.** Printers, casting and LocalSend still find each other, with "Leave the local network alone" on.
12. **Survival.** Restart the phone, install Escale over itself, and force stop it: the first two come back by themselves; the
    last one comes back when Escale opens, and until then the phone is online without it.
13. **Another VPN.** Turn on RethinkDNS or WireGuard: Escale's turns off and a notification says why.
14. **Always-on.** Turn it on in Android's settings. Only if you want it: "Block connections without VPN", and repeat 12.
15. **A day of use.** Battery for Escale compared with RethinkDNS, calls over Wi-Fi, banking apps (try "Left out" if one complains),
    notifications arriving with the screen off.

If it fails: `adb logcat | grep -E "Network(Service|Engine|Lists)|GoLog"`.

## Next step

Merged with `duet/feed-notes-codes-ntfy`, only `README.md` conflicts: keep both sides.

1. Build the release variant and go through 1 to 7. Merge only after that.
2. If the release build cannot read `config.json` or shows no state, look at R8 first.
3. Later, if wanted: Orbot as a proxy, a quick settings tile, what was blocked per app.
