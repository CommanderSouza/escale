# Automations

Escale can do things by itself: Do Not Disturb at night, a WireGuard tunnel away from home, the ringer on vibrate during
meetings, a message from a script read out loud. Nothing leaves the phone for it, and while no automation is on, nothing runs.

Under Settings > Integrations > Automations.

## Start with an example

The **Examples** are complete. Tap one to add it. It stays off until you turn it on, and you can change all of it. What it
needs first, such as access to Do Not Disturb, shows at the top of its page with a button. With
[Shizuku](shizuku.md) running, that button is all it takes; without it, Android asks or opens the right page.

## Make your own

An automation has up to three parts:

- **When**: what it waits for. There are two sorts:
  - Something that **lasts**: a time of the day, a charger, a Wi-Fi, a place, an app on the screen, an event in the calendar.
    With several, all of them have to be so at the same time. Each can be turned around with **When it is not so**.
  - A **moment**: an alarm time, sunset, a notification, an ntfy message, an NFC tag. With several, each of them starts it. If
    there are lasting ones too, they have to be so at that moment.
- **Do**: the steps, one after the other.
- **When it is over**: steps for the end, for what lasts. Android does not put anything back by itself, so say here what
  should be so again.

Without a condition, it only runs by hand: from its page, or from an icon on the home screen (⋮ > **Add to the home screen**).

While its page is open, an automation does not start by itself. It begins to work once you leave the page. **Try this step**,
on a step's page, does that one step right away.

### Steps

- **Only if** leaves a step out when a comparison does not hold. **Stop here** with an "Only if" ends the run early.
- When a step fails, the rest is left out, unless **Go on if this fails** is on.
- **Wait** can also be long: the phone sleeps meanwhile. If the phone restarts during a wait, the rest does not run.
- Under **Options** you decide what happens when it starts again while its steps still run, and how often it may run.

### What needs Shizuku

Android does not let apps switch Wi-Fi, mobile data, Bluetooth, airplane mode, NFC, location, battery saver or the dark theme, nor lock
the screen, turn it on, take a screenshot, close or freeze an app or restart the phone. With Shizuku running, Escale does it. Without,
such a step fails and the log says why. After a restart of the phone, Shizuku has to be started again.

## Values and variables

The **{ }** button in a text puts in a value, such as `{{time}}`, `{{battery}}` or, after a notification, `{{event.title}}`. **Variables**
are values of your own: a step sets them, and any text or condition can use them.

- `{{count | default: 0 | add: 1}}` counts up. There are also `sub`, `mul`, `div`, `round`, `floor`, `upper`, `lower`, `trim` and `count`
  (the number of characters).
- `{{answer.rooms[0].name}}` reads a part of a variable that holds JSON, such as the answer to **Call a web address**.
  `{{answer.rooms[#]}}` is how many there are.
- In a link, what a message says is encoded, and so is every value after the `?`. In JSON to send, values are escaped. Only a value
  that begins the link, or is all of the text, is used as it is.

## Your scripts can start one

Let an automation wait for a message of an [ntfy topic](ntfy.md). Then, on a computer:

```sh
curl -d "Backup done" ntfy.sh/your-topic
```

A message that comes more than ten minutes late, as after a time without a connection, starts nothing.

Whoever knows the name of the topic can do the same, so choose one that is hard to guess, or use a server with a login.
An automation that waits for a notification starts with any that fits, and other people can bring those about, as with a chat
message. Beyond that, no other app can start or change an automation.

## Battery

- Times, NFC tags, notifications and ntfy messages cost nothing: Android or something that already runs wakes Escale.
- Chargers, networks, headphones and the like make Escale stay awake, with a quiet notification. It only listens.
- **An app is open** makes Escale ask every one and a half seconds, but only while the screen is on and another app is on it.
- **At a place** asks for the position, less often the farther away you are.

If something comes late or not at all, let Escale run without battery limits. The page asks for it.

## When something does not work

The row of an automation shows what went wrong the last time, and **Log** has the last 200 runs, each step with its result. If an automation
keeps starting itself, Escale turns it off after 20 times in a minute. When it is messages, notifications or tags that start it so often, it
stays on, and the rest of that minute is left out.

- *Only possible while Escale is your home screen*: Android lets only the home screen open other apps from the background.
- *Not allowed yet*: open the automation, the button is at the top.

## Backup

Escale's own backup has the automations with their switches, and the variables. Access tokens of web addresses
only open on the phone they were entered on.
