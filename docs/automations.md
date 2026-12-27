# Automations

How Escale does things by itself. The module is `features/automations` (`local.escale.automations`); its pages are in `app/ui`, under
`ui/settings/automations`. What it does for the user: [the guide](user-guide/integrations/automations.md).

- **Origin:** made in place of [OpenTasker](https://github.com/vaimalaviya1233/OpenTasker) (MIT). `core/Template.kt` and `core/Sun.kt` are
  after it; the rest is written for Escale.
- **Model** (`core/Model.kt`): an `Automation` has conditions, steps, and steps for the end. A `Condition` or `Step` is a `kind` with
  text `values`, so what a newer version adds survives an older one. `Kinds.kt` lists every kind with its fields and what it needs; the
  pages are drawn from that list. **A new step is an entry there, a branch in `Actions.run`, and its texts.**
- **Rules** (`core/`, no Android): `Facts` is what is known about the phone. `Rules` says whether a condition holds, and when a clock
  could change that; "not known" is an answer of its own and changes nothing. `Judge` turns that into starts and ends. Its `Memory` is on the
  disk, so an automation that was active is still so after Escale was restarted.
- **Watching** (`Phone.kt`): one flow for each part of `Facts`, followed only while an enabled automation asks for it. All of them wait for
  Android, but one: the app on the screen is read from the usage events every 1.5 seconds, while the screen is on and Escale is not in front.
- **The clock:** one exact alarm for whatever comes next, long waits included.
- **Running** (`Automations.kt`): everything is decided on one thread. A run holds a wake lock, but not during a wait of a minute or more. A
  foreground service (`specialUse`) runs only while something has to be watched or a run takes longer than two seconds.
- **Asleep:** without an enabled automation there is no service, no alarm, and the receivers and the NFC page are disabled components.
- **Steps** (`Actions.kt`): Android's own interfaces where it allows it, else the helper of `features/shizuku`, which knows a fixed command for
  each. Close and freeze go through `PhoneApps`, with the app manager's rules.
- **From outside:** nothing takes orders. `TagActivity` has to be open to everyone, as NFC starts it; it only passes on a tag's number.
  `RunActivity`, behind the icons on the home screen, is not exported. The "intent" step never reaches Escale itself.
- **Texts from outside** go through `Template`'s `Fit` in links and JSON, so a message cannot change the request around it.
- **Storage:** `files/automations/automations.json` (with the variables), `memory.json`, and `log.json` with the last 200 runs. Access tokens are
  encrypted by `core/base`'s `Secrets`. Backups hold `automations.0000`.
- **While its page is open** an automation is held back (`Automations.hold`), so nothing starts from half a condition.

Tests: `./gradlew :features:automations:testDebugUnitTest`, and the pages as pictures with
`./gradlew :app:ui:recordRoborazziDebug --tests '*AutomationsScreensTest*'`.
