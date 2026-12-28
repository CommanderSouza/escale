# Handoff: Documents

For Claude Code. Branch `duet/documents`, from 0.27.0 (`641ad2f`). Its other half is the new app in `documents-android`, branch
`duet/documents`, whose `docs/handoff.md` has the choices behind it and the phone tests. Delete this file when it is merged.

## What is here

- **Documents is a companion app**: `CompanionApp.Documents`, and one of `ThemeContract.clients`.
- **A widget, "Documents"** (`CompanionWidget.Kind.Documents`, `widgets/companion/DocumentsWidget.kt`): the starred documents and
  those opened last, five in all. A tap opens one where it was left. Two buttons: Android's file picker, and the PDF tools.
- `Integrations`: `recentDocuments`, `openDocument`, `pickDocument`, `pdfTools`.
- Texts in English and pt-BR, `picture_as_pdf_24px` and `construction_24px`, `docs/integrations.md`.

## To do when merging

1. Merge the app first. Make its release key, and put its certificate in `CompanionApp.Documents`. It is all zeros now, so a
   release build finds no Documents. A debug Escale and a debug Documents signed with the same key work without it.
2. Branches of the other new companion apps change the same lists (`CompanionApp`, `Integrations`, `ThemeContract.clients`,
   `CompanionWidget.Kind`, `WidgetsService`, `WidgetPickerSheet`, both `strings.xml`, `docs/`, the README): keep every side. Some of them also
   make `OpenApp` and `WhenReady` in `CompanionWidget.kt` `internal`; that is the same change. The README's opening list of apps was left alone: add
   all of them at once.

## Choices

- **No documents in the search**: the file search finds them already, and Android opens them with Documents once it is chosen for that kind.
- **A document that another app only showed once is not in the widget**, as Documents could not open it again.

## Never tried

Everything between the two apps on a phone: the check of the certificates, opening from the widget, the widget hearing of a new document. The
widget was only drawn, by `DocumentsWidgetTest`.
