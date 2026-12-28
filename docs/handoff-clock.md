# Handoff: Clock

For Claude Code. Branch `duet/clock`, from 0.27.0 (`641ad2f`). Its other half is the new app in `clock-android`, branch
`duet/clock`, whose `docs/handoff.md` has the phone tests. Delete this file when it is merged.

## What is here

- **Clock is a companion app**: `CompanionApp.Clock`, and one of `ThemeContract.clients`.
- **A widget, "Alarms and timers"** (`CompanionWidget.Kind.Clock`, `widgets/companion/ClockContent.kt`): the next alarms, each with its switch, the timers
  that were started, with pause and stop, and the stopwatch. A tap opens Clock where that thing is.
- **A timer that runs shows under the clock** (`widgets/clock/parts/TimerPartProvider.kt`), without a setting of its own.
- `features/integrations/.../Clock.kt`: `clock`, `setAlarm`, `setTimer` and the pages to open, as extensions of `Integrations`, so that
  `Integrations.kt` itself hardly changes.
- Texts in English and pt-BR, `docs/integrations.md`.

## To do when merging

1. Make Clock's release key, and put its certificate in `CompanionApp.Clock`. It is all zeros now, so a release build finds no Clock. A
   debug Escale and a debug Clock signed with the same key work without it.
2. Branches of the other new companion apps change the same lists (`CompanionApp`, `ThemeContract.clients`, `CompanionWidget.Kind`,
   `WidgetsService`, `WidgetPickerSheet`, `docs/`) and make some of the same private functions internal: keep every side. The README's
   list of apps was left alone for the same reason: add all of them at once.

## Choices

- **The next alarm under the clock stays Android's**, as before: Clock sets its alarms so that Android names the next one, whichever clock it is from.
- **The seconds are counted here.** Clock only tells when something starts, stops or is due.
- **The search's timer and alarm actions stay Android's intents.** Clock answers them, and so does any other clock.
- **No step for Automations**: `duet/automations` is a branch of its own. The provider's `alarm`, `timer` and `stopwatch` are what a step would use.

## Never tried

Everything between the two apps on a phone: the check of the certificates, the switch of an alarm, the line under the clock, and whether the
widget hears at once of a timer that began in Clock. The widget was only drawn, by `ClockWidgetTest`.
