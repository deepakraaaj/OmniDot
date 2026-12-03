# Yesterday check-ins and goal notes — design

## Why
Users forget to tick goals at night and want to update yesterday afterwards. Today they can only do it through a
goal's month calendar, which is hard to find. Users also want to write notes against their checklist items.

## Goals
- Tick and untick **any earlier day's** goals from the Today list, as easily as today's (asked first for yesterday,
  then for any day, e.g. Dec 1).
- **Day notes:** one note per goal per day ("ran in the rain", "skipped, sick").
- **Goal notes:** one standing note on the goal itself ("5 km, before 8 am").
- Write notes in the app and from the checklist widget.

## Non-goals
- No Yesterday mode on the widget. The widget ticks today only, and its note pop-up edits today's note only.
- No rich text, photos, search or export for notes.
- The 9 pm notification stays the same.

## Anti-goals
- A note must never be lost when someone saves the goal editor or ticks from the widget or notification at the same time
  (the same rule the existing check-ins already follow).
- Older saved goals must keep loading without changes.

## Approaches considered (yesterday)
- **A. Today / Yesterday switch on the Today list — chosen first,** then widened after use to a day stepper (below),
  because users also needed days before yesterday.
- B. A strip of the last 7 days. Rejected: takes space on a long screen and repeats the calendar.
- C. A morning "yesterday isn't finished" banner. Rejected: easy to miss, and gives no way back to yesterday once dismissed.

## Design

### Data
- `Goal` gains `note: String?` (the goal note) and `dayNotes: Map<LocalDate, String>`.
- `GoalCodec` writes `note` and `dayNotes` only when they have content. When they are missing, it reads them as empty, so
  old data keeps loading.
- A day note does not need a check-in. Blank text deletes the note.
- `GoalListOps.mergeEdit` keeps the stored `dayNotes`, as it already does for check-ins. The editor owns only `note`.
- New `GoalRepository.setDayNote(id, date, text)`. Day notes can be written for any day the goal can be checked in for:
  from its start date up to today, and never for future days.
- Note length is capped at 500 characters for day notes and 280 for the goal note (my call).

### App
- **Today section header:** a day stepper, `‹ Today ›`. The arrows move a day at a time; tapping the label opens a date
  picker. It opens on Today each time and reaches back one year; labels read Today, Yesterday, or e.g. `Tue, 1 Dec`.
  - The list shows goals active on the selected day.
  - A tap ticks or unticks the goal for that day. Long-press still opens the editor.
- **Days before a goal started:** a card offers one tap to start those goals from that day ("5 goals start on Wed, 2 Dec.
  Start them from Tue, 1 Dec"). It moves only goals that start later, only back to that day, and keeps check-ins and notes
  (`GoalListOps.startFrom`).
- **Note button (Material `EditNote` icon, no emojis) on each Today row:** opens a small dialog to edit that goal's note for the selected day. The icon is
  grey with no note and takes the goal's colour when a note exists; the row's subtitle shows the note.
- **Goal detail sheet:**
  - The goal note shows under the title.
  - A long-press on a calendar date opens that day's note.
  - Dates with a note get a small mark.
  - The month's notes are listed below the calendar; tap one to edit it.
- **Goal editor:** a multi-line "Note" field.

### Widget
- Each checklist row gets a Material `EditNote` icon. Tapping it opens a small pop-up activity over the home screen to edit **today's**
  note for that goal. Saving refreshes the widget, and the icon shows filled when a note exists.
- Tapping the row itself still ticks it, as now.
- **How both taps work without the old flicker:** a widget list has one click template, the toggle broadcast. The note
  icon's fill-in intent adds `note=true`; `ChecklistToggleReceiver` then starts `WidgetNoteActivity` directly in
  `onReceive` (allowed right after the user's widget tap). Row ticks never open an activity, so the flicker fixed in
  eff1fe4 cannot come back. The pop-up is a translucent, no-history, out-of-recents activity showing only the dialog.

### Tests
- Codec round-trips with and without notes, and old JSON with no note fields still decodes.
- `mergeEdit` keeps day notes, and blank text removes a note.
- Writing a day note for a future date is refused.
- `startFrom` moves only later starts back and keeps check-ins and notes.
- `WidgetModel` reports whether each row has a note.

## Left to the builder
- Exact dialog layout.
