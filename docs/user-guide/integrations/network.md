# Network protection

Escale can be the phone's VPN, one that stays on the phone. All traffic passes through it, so it can use the DNS
server you choose, block ads and trackers in every app, keep single apps or domains off the network, and connect
to WireGuard. It is off until you turn it on.

Everything is under Settings > Integrations > Network protection.

## Start

1. Turn on **Protect this phone**. Android asks whether Escale may set up a VPN.
2. Choose a **DNS server**, or leave it on Automatic.

Android allows one VPN at a time: this one ends when you turn on RethinkDNS, the WireGuard app or a VPN provider's app, and
the other way round. Set your tunnels up in Escale instead.

## DNS server

AdGuard, Quad9, Mullvad and Cloudflare are one tap away. **Another server** takes:

- `https://…` for DNS over HTTPS, such as `https://dns.adguard-dns.com/dns-query` or your private AdGuard address
- `tls://…` for DNS over TLS
- an IP address for plain DNS

If the server does not answer, no website opens: Escale never quietly asks another one. The page says so.

**Automatic** is the server of the WireGuard tunnel if its file names one, or else the network's own.

## Blocklists

A list blocks the domains of ads and trackers, in browsers and apps alike. HaGeZi Light is on at first; Normal and Pro
block more, and sometimes something you need. **Add a list** takes the address of any list in the hosts, Adblock or
plain format. Lists are looked at once a day on Wi-Fi.

Lists cannot remove ads that come from the same domain as the content, as on YouTube.

## Apps

Tap an app to choose:

- **Allowed:** with your DNS server, lists and tunnels
- **Only on Wi-Fi:** not over mobile data
- **Blocked:** no network at all
- **Left out:** goes around Escale, for apps that refuse to work with a VPN, such as some banks

The ⋮ menu shows system apps.

## Domains

Your own rules, stronger than the lists. A rule covers the domain and everything under it; the one closest to
the name wins.

## WireGuard

Add a tunnel from its `.conf` file, from the `.zip` that the WireGuard app exports (it adds all of them), from its QR code or by hand, then turn it on. Several can run at once:

- A tunnel for some networks (`AllowedIPs = 192.168.1.0/24`) leads only those through it. The rest goes out directly.
- A tunnel for everything (`0.0.0.0/0, ::/0`) takes all of it. DNS goes through it as
  well when the file has a `DNS` line or you chose a server; otherwise the network you are on still answers the names.

At home, a tunnel to your home often gets no answer, as many routers do not let their own public address be reached from
inside. Then Escale pauses it after about 12 seconds and reaches your devices directly, and tries it again on the next
network. This is only for tunnels that lead to private networks and nowhere else.

Endpoints by name, such as DuckDNS, work. `IncludedApplications` and `ExcludedApplications` count too.

## Widget and tile

The **Network protection** widget shows the DNS questions and how many were blocked, the DNS server, and every tunnel with
its traffic. The tile for Android's quick settings (**Add to quick settings** on the page) names the tunnel in use and,
under it, the DNS server. Tap it to turn protection on or off, hold it for the page.

## Activity

The last 300 connections and blocked questions, in memory only. If an app or a page stops working, look under **Blocked** and
tap the domain to let it through.

## The local network

**Leave the local network alone** lets printers, casting and other devices be reached directly. Tunnels still get the
networks they name.
