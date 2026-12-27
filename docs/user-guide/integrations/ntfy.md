# ntfy

[ntfy](https://ntfy.sh) sends notifications to your phone from scripts, servers and other apps.
Escale receives them itself, from ntfy.sh or from a server of your own, without the ntfy app.

## Add a topic

Under Settings > Integrations > ntfy, tap **Add a topic**:

- **Topic**: its name. On ntfy.sh, whoever knows the name can read and send, so choose one that is
  hard to guess. It has to be exactly the sender's, capitals too. A whole address, such as
  `ntfy.sh/your-topic`, works as well.
- **Server**: leave ntfy.sh, or enter the address of your own server.
- **Name**: what to call it on this phone, if you like.
- **User name** and **Password or access token**: only if the server wants a login. For a token, leave
  the user name empty. The login counts for all topics of that server, and is stored encrypted.

Then send something from a computer:

```sh
curl -d "Backup done" ntfy.sh/your-topic
```

## Receive

- **At once** keeps a connection open, and Android shows a quiet notification for it. If messages come
  late while the phone sleeps, let Escale run without battery limits; the page asks for it. Without
  **At once**, Escale asks every 15 minutes.
- Each priority has its own kind of notification. Sounds and vibration are set in Android's settings
  for Escale's notifications.
- Each topic can have an **Icon**: open the topic, then its settings, and choose a picture.
- A message sent with an [icon](https://docs.ntfy.sh/publish/#icons) shows that one instead. Escale fetches the picture from its
  address.
- Tapping a message opens its link, or else its topic. Buttons that open a link, call an address or
  copy a text work; buttons that send a broadcast to other apps do not.

## Topics

Tap a topic to read its last 100 messages and to send one. There you can also mute it, hear only of
messages from a certain priority on, delete its messages, or leave it.

## Keep the ntfy app if…

…other apps get their push messages through it (UnifiedPush). Escale does not do that. Both can
receive the same topics; each then shows its own notification.
