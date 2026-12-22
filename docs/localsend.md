# LocalSend

`features/localsend` speaks the [LocalSend protocol](https://github.com/localsend/protocol) v2, so
Escale exchanges files with LocalSend on any device. It is off until turned on in
Settings › Integrations › LocalSend.

- **Finding devices:** multicast on 224.0.0.167:53317, and registration over HTTPS. Only addresses
  on the local network are answered.
- **Receiving:** an HTTPS server on port 53317 with a self-signed certificate; its SHA-256 is the
  device's fingerprint. Every request waits for Accept or Decline in a notification. Files go to
  Downloads, where Escale's search finds them. A `specialUse` foreground service keeps it running and
  starts at boot.
- **Sending:** from any app's share sheet ("LocalSend"), or from a file in Escale's search.
- **One at a time:** only one app can listen on port 53317, so close or uninstall the LocalSend app.
- `core/` has no Android in it and is tested on the JVM, two instances talking to each other.

Not supported: a PIN, the web download API, and the older v1 protocol.
