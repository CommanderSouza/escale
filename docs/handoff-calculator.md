# Handoff: Calculator in Escale

For Claude Code, from a cloud session that had no phone. Branch `duet/calculator` here; the app is on the branch of the same
name in `calculator-android`, with its own `docs/handoff.md`. Delete this file once it is dealt with, and the link to it in
`handoff.md`.

## What is new

- Calculator is a companion: it gets the theme (`ThemeContract.clients`), and Escale can ask it (`CompanionApp.Calculator`).
- What is typed into the search goes to Calculator (`Integrations.calculate`). When it answers, `CalculationItem` takes the
  place of Escale's own `CalculatorItem`. A tap opens the calculation there, holding it copies the result.
- Without Calculator, or when it has no answer, the search is as it was. mXparser stays for that, and for hexadecimal,
  octal and binary numbers.

## Before it is merged

1. **The certificate in `CompanionApp.Calculator` is 64 zeros**, which no app can have: a release Escale does not find
   Calculator until the SHA-256 of its real certificate stands there. A debug Escale finds the debug app without it, when both
   were signed with the same debug key.
2. The other new apps' branches add to the same places: `CompanionApp`, `ThemeContract.clients`, `Integrations`, the strings and
   `docs/integrations.md`. Expect small conflicts, and keep both sides.

## To look at

- `SearchService`: the call to Calculator runs beside the other searches at every key, from two characters on. Until the new answer is
  there, the last one stays, with the formula it belongs to. A tap opens what is shown (`Calculation.query`), not what stands in the
  search field by then.
- The setting that turns the search's calculator off turns this off as well (`CalculatorRepository.enabled`).

## Tested here

`CalculationScreensTest` draws the row in light and dark, square and round. The modules this touches compile, and
`ThemeContractTest` passes. **The two apps never spoke to each other**: Calculator's answer is tested in Calculator, and Escale reads
it by the names in [integrations.md](integrations.md).

## Phone tests

With both apps installed (two debug builds, or two release builds with the certificate in place):

1. Type `1234.5*2`: "1,234.5×2" and "= 2,469". Type on quickly: the row neither flickers nor stays behind.
2. `sin(30)` says "Degrees" and 0.5. Choose radians in Calculator, search again: "Radians".
3. Tap the row: Calculator opens with the formula, and Back leads to Escale. Do it again while Calculator is already open.
4. Hold the row: the result is on the clipboard.
5. `255` and `0xff` still show the binary, hexadecimal and octal numbers. A word, a name and a phone number bring no
   calculation that was not there before.
6. Turn the calculator off in the search settings: neither answer shows.
7. Uninstall Calculator: Escale's own answer is back.
8. Change Escale's colours and roundness: Calculator follows.
