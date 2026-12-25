# Notes Widget

The notes widget allows you to write down quick notes on your home screen. It is not enabled by
default, but you can add it by tapping on the "Edit widgets" button at the bottom of the home screen
and selecting "Add widget" > "Notes".

## Usage

### Editing

The notes widget consists of a text field that you can use to write down notes. Basic markdown
syntax is supported:

<details>

- `**Bold**`
- `*Italic*`
- `` `Monospace` ``
- `# Heading 1`
- `## Heading 2`
- `### Heading 3`
- `#### Heading 4`
- `##### Heading 5`
- `###### Heading 6`
- `--- Horizontal rule`
- `> Quote`
- ` ``` Code block ``` `
- `- List item`
- `1. Ordered list item`
- `- [ ] Unchecked task`
- `- [x] Checked task`
- `[Link](https://example.com)`

</details>

### Export notes

Notes can be exported as markdown files. To do so, tap the <span class="material-symbols-rounded">
more_vert</span> icon in the top right corner and select "Save".

### Add notes

A new instance of the notes widget can be added by tapping
the <span class="material-symbols-rounded">more_vert</span> in an existing notes widget and
selecting "New note".

### Dismiss notes

Notes can be dismissed by tapping the <span class="material-symbols-rounded">more_vert</span> icon
in the top right corner and
selecting "Dismiss". If you dismiss a note, the widget will be removed, unless it is the last
instance
of a note widget. In this case the note widget's content will be cleared instead.

## Link a note

A notes widget can show and edit a file, such as any note of your Carnet vault. Tap the
<span class="material-symbols-rounded">link</span> icon, or **Link a note** in the menu, and pick the
file. Its text stays as it is, and its title is shown at the top of the widget. What you type is saved
to the file about a second later, and what changes in the file shows up when you come back to the home
screen.

Nothing is ever written over a text you have not seen:

- If the widget already has a text of its own, you are asked which one to keep, or to keep both, the
  widget's after the file's.
- If the file was changed elsewhere while you typed, you are asked in the same way.
- If the file cannot be read, what you type is kept in the launcher until it can.

Long notes are cut after a few lines: **Show all** opens them up, and a tap on the text edits it.

To link another file, tap **Link another note** in the menu. **Unlink the note** leaves the file as it
is and its text in the widget. Files larger than 512 KB cannot be linked.
