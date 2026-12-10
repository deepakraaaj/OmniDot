# OmniDot — Playful redesign & words on the lock screen

Date: 2026-12-09 · Status: awaiting review

Two parts, built in this order:
1. **Playful redesign**: the whole app gets a bold, tactile, rewarding feel, inspired by how Duolingo
   feels (not how it looks), with no loss of smoothness.
2. **Words on the lock screen**: a daily quote or reminder under the dots, plus a fixed, faint watermark behind them.

## 1. Intent

The owner wants OmniDot to feel *extraordinary*, the way Duolingo makes a small daily action
feel good: you tap, something pops, and your streak grows. The October redesign made the app calm and
correct. This round keeps that structure and makes it a pleasure to use. Separately, the lock screen
should *say* something every day (a quote, or a reminder you wrote) and can carry one standing
reminder as a watermark.

### Goals
- Checking in on a goal feels rewarding every time (pop, burst, haptic, streak +1).
- The streak is visible up front: the app opens on Goals with the streak at the top.
- Every screen (Goals, Workflows, Settings, sheets, dialogs) uses one new visual kit.
- The lock screen shows one line per day under the dots: a line pinned to today wins, then your own lines in rotation,
  then a built-in line.
- An optional watermark: one short phrase, huge and very faint, behind the dots.

### Non-goals
- No mascot or character.
- No Duolingo-style "path" home screen, and no Lottie or other animation library.
- No new goal or workflow features beyond the streak display. No sounds.
- Quotes do not appear in notifications or widgets this round.

### Anti-goals (a failure even if it works)
- **Jank.** Scrolling or check-ins that drop frames, or anything animating while idle.
- **A Duolingo clone.** No owl, no copy of their green (#58CC02), no Feather font, no copied layouts.
- **Dots you can't read.** A watermark or quote that competes with the dots on the lock screen.
- **A quote that changes mid-day.** Re-rendering after a check-in must show the same line all day.

## 2. Approaches considered

| | Approach | Trade-off |
|---|---|---|
| **A ✅ chosen** | New visual kit (theme, rounded font, raised "press-down" components, celebration drawn on `Canvas`); restyle existing screens; open on Goals | ~90% of the feel, low risk, keeps current navigation and logic |
| B | A + Goals rebuilt as a scrolling path of days | Most Duolingo-like; ~2× work; duplicates what the lock screen dots show |
| C | A + Lottie celebrations | Slicker out of the box; new dependency, APK weight, needs licensed animation files |

For the lock screen watermark, **A (big and faint, behind the dots)** was chosen over a small line under the clock.
From the Duolingo ingredients, the owner chose: chunky tactile UI, celebrations, and streak pride. A mascot was dropped.

## 3. Constraints

- Jetpack Compose + Material 3 (existing). minSdk 26, targetSdk 35. No new runtime libraries
  except a bundled font file.
- Performance budget (measured on the owner's phone, `releaseLocal` build, not debug):
  - `adb shell dumpsys gfxinfo com.omnidot reset`, then scroll Goals top↔bottom 5×, toggle 5 check-ins,
    switch tabs 5×. **Janky frames ≤ the current build's figure, and ≤ 5%.** Record before/after numbers in
    the PR. Measure the baseline first. If the current build is already above 5%, the bar is "no worse than
    the baseline": fixing existing jank is out of scope, but report where it comes from. *(Settled during review.)*
  - Nothing animates while the screen is idle (the existing vessel animation already pauses while scrolling; keep that).
  - Animations read their animated values in the draw/layout phase (`graphicsLayer {}`, `drawBehind {}`,
    `Modifier.offset { }`), not in composition, so a press or a burst recomposes nothing.
- Honour the system "Remove animations" setting (`Settings.Global.ANIMATOR_DURATION_SCALE == 0`):
  skip particle bursts and bounces, and keep the state change and the haptic.
- Accessibility from the October spec still holds: ≥48dp targets, content descriptions, font scaling,
  sentence-case copy.
- Dark and light themes both supported; follows the system.
- The existing `baseline-prof.txt` stays, and is extended with the new components' classes if they're hot.

## 4. Part 1 — Playful redesign

### 4.1 Visual system (`ui/theme/`)
- **Font:** Nunito (SIL OFL), bundled in `res/font/` as a variable font or as 4 static weights (Regular, SemiBold,
  Bold, ExtraBold). Use it for the whole Material type scale. Headlines are ExtraBold and titles Bold. Add the OFL
  licence text to the repo.
- **Palette (my call, adjust on device):** OmniDot's own bright identity, staying in the teal family:
  - Primary `#1FC7B2` (bright teal); its raised edge `#139C8B`.
  - Streak/flame `#FF9F1C`; celebration gold `#FFC83D`; "missed" coral `#FF6B5E`.
  - Tier colours brightened: Small `#58D36B`, Medium `#4DA3FF`, Big `#FFB020`.
  - Dark: background `#10151A`, surface `#1A2229`, raised edge `#0B0F13`. Light: background `#FFFFFF`,
    surface `#F4F7F8`, raised edge `#DDE3E6`.
  - Text contrast ≥ 4.5:1 on its background (check with a contrast tool before committing the palette).
- **No emoji anywhere the user sees (owner's rule):** UI copy, banners, chips, notifications, built-in quotes and
  the lock screen. Use vector icons instead: a custom flame `ImageVector` for streaks, Material rounded icons elsewhere.
  The workflow card's "✓ Ran 2 min ago" / "✕ Failed" glyphs become a check / error icon beside plain text
  (`WorkflowText.LastRun` keeps its `failed` flag; the glyph prefix is dropped and its tests updated). Lines the user
  types themselves are drawn as typed. Legacy goal emoji stay as stored data only (already mapped to icons by
  `GoalIconKey`).
- **Shapes:** cards 24dp radius, buttons 16dp, chips fully round. Strokes are 2dp, and borders replace the flat tonal fills.

### 4.2 Components (`ui/components/`)
- **`RaisedButton`** (primary and secondary variants): a solid face with a 4dp darker "edge" below it. On press,
  the face moves down 4dp and the edge disappears (spring, ~90ms). Uses `interactionSource.collectIsPressedAsState()`
  and `animateFloatAsState`, applied in `graphicsLayer`/`offset {}`. It replaces `Button`/`FilledTonalButton`/
  `ExtendedFloatingActionButton` app-wide (the FAB becomes a round raised button).
- **`RaisedCard`**: a card with a 2dp border and a 3dp bottom edge. Clickable cards press down like buttons.
  It replaces `SurfaceCard` and the ad-hoc `Surface(shape = RoundedCornerShape(20.dp))` rows.
- **`CheckBubble`**: the check-in control on each goal row, a 40dp circle in the goal's colour. Tapping it plays the
  celebration (4.3). Today's rows put this on the left instead of the current 16dp dot. The whole row stays
  tappable as it is today.
- **`StreakFlame`**: a flame icon + number in ExtraBold. When the number goes up, it bounces (scale 1→1.25→1) and the
  digit rolls up (`AnimatedContent` with a slide). At 0 the flame is grey.
- **Bottom bar:** a custom bar in the new style. The selected tab gets a filled pill behind its icon with a raised edge,
  and switching tabs moves the pill with a spring. The tab order becomes **Goals · Workflows · Settings**.
- **Sheets & dialogs:** the same shapes, font, and raised buttons. Segmented buttons become a row of raised chips.
  Sliders and switches use theme colours only.

### 4.3 Celebrations (Goals)
Triggered only when a goal goes from not done to done **in the day list on the Goals tab**, for whichever day the
stepper shows (today or a back-filled earlier day). Undoing, ticking from a notification, ticking in the goal detail
sheet's calendar (haptic only), and opening the app do not trigger it. *(Builder's call, settled during review.)*
The trigger lives in `GoalsViewModel`: it emits a `Celebration(day, dayComplete, streakBefore, streakAfter)` event
after the toggle is saved, so the UI does not guess.
- **Small (each check-in):** the `CheckBubble` fills with a scale pop (0.8→1.15→1 spring), a tick draws in, and
  ~16 particles burst from the bubble in the goal's colour and gold (one `Canvas` driven by a single
  `Animatable` 0→1 over ~650ms, removed when it finishes), with a haptic (`HapticFeedbackConstants.CONFIRM` on API 30+,
  `VIRTUAL_KEY` below). If it raised the day streak, the header `StreakFlame` bounces.
- **Big (last goal of the shown day done):** a full-width burst of ~60 particles from the top of the list,
  and a banner card that slides in: flame icon + "All done today · N-day streak" (for an earlier day: "Yesterday's all done" /
  "Mon, 1 Dec all done", then the streak). N is the streak after the tick, even when back-filling raised it by
  several days; the flame bounces once whenever `streakAfter > streakBefore`. It dismisses on tap or after 4s. Particle
  count is capped for performance.
- Particle positions are computed from `t` in the draw lambda (no per-particle state objects, no allocation per frame).

### 4.4 Streak
- **Day streak** (new pure function `GoalDays.dayStreak(goals, today)`): the number of consecutive days, ending today
  (or yesterday if today has nothing done yet), on which at least one goal was checked in. Days with no active goal
  neither count nor break the streak. This matches the existing "showed up" meaning. Unit tested.
- **Goals header:** a large `StreakFlame` with "day streak", and under it "Today: 2 of 3 done" (from `GoalDays.dayFill`).
  It replaces the current "Goals" title and subtitle line. The `ProgressCard` stays below.
- **Goal rows:** a small chip (flame icon + N) from the existing `GoalDays.currentStreak` when N ≥ 2.
- **Evening reminder:** when the day streak is ≥ 2 and today has nothing done, the title becomes
  "Keep your N-day streak going" (`CheckInNotifier`). The old title moves into the body: with one goal pending,
  the body is "Did you do {goal} today?" and Done / Not today stay; with several, the body is the goal list as now.
  Otherwise the copy is unchanged.

### 4.5 Screens
- **App:** opens on **Goals** by default (`MainActivity` default tab and `AppTab` order). The `open_tab` extra still works.
- **Goals:** a streak header, the day stepper restyled as raised chevron buttons, today's rows with a `CheckBubble`,
  "All goals" in `RaisedCard`s with the streak chip, and the lock screen section in `RaisedCard`s.
- **Workflows:** cards become `RaisedCard`, the trigger icon sits in a coloured rounded square, and the enable switch is
  restyled. Recipes in the empty state become big tappable raised cards. There are no logic changes.
- **Settings:** section cards become `RaisedCard`, and each section gets an icon in a coloured rounded square. There are no
  logic changes.
- **Editors/sheets** (goal editor, goal detail, workflow editor, choice sheet, note dialog): restyled with the kit, with
  no logic changes.

## 5. Part 2 — Words on the lock screen

### 5.1 Data (`data/` + new `lockwords/` package)
```kotlin
sealed interface LinePin { data object Any; data class Weekdays(val days: Set<DayOfWeek>); data class OnDate(val date: LocalDate) }
data class LockLine(val id: String, val text: String, val pin: LinePin)   // text ≤ 90 chars
```
- Stored as JSON in a new preferences key `lock_lines` (codec like `GoalCodec`, unit tested, unknown fields ignored).
- New preferences: `dailyLineEnabled` (default **true**), `watermarkEnabled` (default false), `watermarkText`
  (≤ 20 chars, default empty).

### 5.2 Picking today's line (pure, `DailyLine.pick(lines, date): String?`)
Deterministic per date: the same date always gives the same line.
1. A line pinned `OnDate(date)`; if there are several, the first in list order.
2. Else a line pinned to `date.dayOfWeek`; if there are several, rotate among them by `epochDay / 7`.
3. Else the unpinned lines, rotating `lines[epochDay mod n]`.
4. Else the built-in set: a fixed shuffle (seeded constant) indexed by `epochDay mod size`, so lines don't repeat
   until the set is used up.
- Built-in set: ~100 short lines (≤ 80 chars) in `lockwords/BuiltInLines.kt`. **They must be original or public-domain**
  (e.g. Seneca, Marcus Aurelius, Lao Tzu in public-domain translations), with attribution as "— Seneca". No modern
  copyrighted quotes.
- Unit tests cover the priority order, determinism, rotation, empty lists, and an `OnDate` line in the past being
  ignored.

### 5.3 Drawing (`AdaptiveMatrixEngine`)
- **Watermark** (drawn right after the background, before everything else): `watermarkText` uppercased, in a bold
  system sans (`sans-serif-black`), white at **~18% alpha, tuned on device** (the dots stay clearly readable).
  It's wrapped by word to at most 3 lines and sized so the block fills ~85% of the width, centred on the dot area.
- **Daily line:** centred, muted (`MUTED_TEXT`), italic-free regular sans, ~0.034 × width text size, wrapped
  with `StaticLayout` to ≤ 3 lines, with attribution on its own smaller line when present. It's placed under the
  lowest thing already drawn (the label below, today's vessel box, or the Walk copy) plus a gap. Each
  draw path returns its content bottom so this is exact, not guessed.
- **Safe area:** the line must end above **0.86 × height**, clear of the gesture bar, lock screen shortcuts, and
  fingerprint sensor. If it doesn't fit, shrink the text to a minimum of ~0.026 × width, then reduce to fewer lines with an ellipsis,
  then skip the line rather than overlap.
- **Every view makes room (owner's decision):** when the daily line is on, the line always shows. Layouts reserve
  a line block (≈ 3 lines + attribution + gap, about 5–6% of the height) ending at 0.86 × height:
  - Year in dots / Life in weeks: the grid's bottom limit becomes `0.86h − block` (whether the label is above or below;
    the label below sits above the block).
  - Goals: the grid and today's vessel box shrink/move up so the vessel box ends above `0.86h − block`
    (`TODAY_VESSEL_FLOOR` becomes dynamic).
  - Walk: the footstep band and its copy shift up / compress by the block height (`FootstepPath` gets a bottom limit).
  - With the line off, every layout is pixel-identical to today (guarded by existing and new geometry tests).
  - The shrink-then-ellipsize fallback still applies for very long lines; skipping is only a last resort when the
    user's Position offset pushes content too low.
- Both elements also appear in the in-app phone preview (it uses the same `render`).

### 5.4 Refresh
- The line changes at midnight through the existing `MatrixSyncWorker` (requires "Update every midnight" on and
  the wallpaper applied). With midnight updates off, it changes the next time the wallpaper is redrawn (a check-in
  or Apply). The UI says this in one line under the switch.
- Editing lines, pins, or the watermark refreshes the wallpaper immediately if it's applied (same as the day-shape change
  today: `refresh()` in `GoalsViewModel`).

### 5.5 UI (Goals → Lock screen section, new "Words" card in the new kit)
- **Daily line** switch, and under it "Today: “…”" showing the line that will appear.
- **Your lines:** a list of rows (text, plus a pin chip: "Any day" / "Mon, Thu" / "12 Dec"), each with edit and delete
  (Undo snackbar). "Add a line" opens a sheet with a text field (90-char counter) and "Show on" options: Any day ·
  Weekdays (7 day chips) · A date (date picker). An empty list says "Empty: OmniDot picks a quote for you."
- **Watermark** switch + a text field (20-char counter, single line).

## 6. Verification
- `./gradlew testDebugUnitTest assembleDebug` passes. New unit tests: `dayStreak`, `DailyLine.pick`, the
  `LockLine` codec, and the text-fit helper (pure function: given widths and line counts, returns the chosen size
  or skip).
- Use the owner's phone over adb with the `releaseLocal` build (never the emulator). Take screenshots of every
  screen in dark and light, a check-in celebration, the all-done banner, and the lock screen in each view (Goals, Year,
  Life, Walk) with: no words, a daily line only, a watermark only, both, and a 90-char line.
- Perf numbers from §3 before and after, recorded in the PR.
- Version bump to 1.3.0 at the end (matches the repo's `chore: version` pattern).

## 7. Calls made during review (check these)
- Celebrations fire from the Goals day list for any shown day; the detail-sheet calendar gets haptic only.
- Perf bar is "no worse than baseline" if the baseline is already over 5%; existing jank is reported, not fixed.
- Single-goal reminder: streak title, "Did you do X today?" in the body, actions kept.
- Daily line on by default; watermark off by default.
- The wallpaper keeps the system sans (the renderer has no font context); Nunito is app-only.

## 8. Left to the builder
- Exact animation curves and durations within the ranges above, and the particle look (dots, or dots + small stars).
- Final palette values after viewing on the device (keep the teal identity and the contrast rule).
- Icons for settings sections and the empty-state recipe cards (Material rounded icons).
- Where exactly the restyle stops for very rare surfaces (e.g. the code editor keeps its monospace look).

## Addendum (2026-12-09, owner feedback after first device look)

Approved by the owner in conversation.

1. **Lock screen section layout.** The preview stays pinned at the top of the screen while the Lock screen settings scroll under it. Apply and its status sit right next to the pinned preview, so the owner never has to scroll away from what they are changing. Chip and switch changes show in the preview immediately; slider changes show when the finger lifts (a full wallpaper render per drag frame would cost smoothness).
2. **Plain dots.** Year and Life already draw only dots with no goal elements. When either is chosen, the section hides the goal-only controls (Day shape, Period), and the chips read "Goals · Year dots · Life dots". There is no new view. *(Controller call: the owner asked for "only dots, like the first version". Year/Life are exactly that, so a duplicate view would only add confusion.)*
3. **Quote styles.** The daily line has a style and a size:
   - Styles: **Clean** (`sans-serif-medium`), **Classic** (serif italic), **Mono** (monospace).
   - Sizes: **S / M / L**, which scale the start and minimum sizes by 0.85 / 1.0 / 1.2.
   - Text still shrinks, then ellipsizes, to fit its block.
   - Attribution sits on its own line at 0.8× size and 70% of the muted alpha.
   - The choice applies to every view. Defaults: Clean, M.
4. **Notifications.**
   - **Sound:** OmniDot's own original chime, a short two-note sound generated in-repo with no third-party audio.
   - **Rich look:** a custom layout shows today's progress (done/total bar), the day streak with the flame, and pending goals as coloured dots with titles.
   - **Check off from it:** with 1–3 pending goals, one "Done" action per goal, labelled with the goal title. With more than 3, the first three get actions and the rest show in the list. After a tap, the notification re-posts silently with what's left, and closes when nothing is left.
   - **Streak at risk:** one extra evening nudge if the streak is 2 or more and nothing is done today, at the reminder time plus 2 h. It is skipped if that time is after 22:30. It respects the reminder on/off setting and goes on its own channel.
   - The small icon becomes a proper monochrome status icon.
5. **Logo.**
   - A new adaptive icon: a dark `#10151A` background with a 4×4 grid of round dots. The first dots are teal `#1FC7B2`, today's dot is gold `#FFC83D` with a soft ring, and the rest are muted `#2A3540`. Everything stays inside the 66dp safe zone.
   - A monochrome layer for themed icons.
   - The owner approves it from a phone screenshot before release.
6. **Later, as a separate spec:** workflow triggers (Rain, Midnight, calls/SMS/any-app notifications, Bluetooth/DND/airplane, places).

### Addendum 2 (2026-12-10): customizable watermark

Owner approved. The watermark keeps its text and gains these settings:
- **Size:** S / M / L / Fill. M is the current fit.
- **Opacity:** a slider from 6% to 40%. Default 18%.
- **Font:** Bold (default) / Clean / Classic / Mono.
- **Colour:** White (default) / Accent / Today's colour.
- **Position:** Upper / Centre (default) / Lower. Position is always inside the dot area.
- **Tilt:** an optional −12° tilt.

The defaults reproduce the current look exactly. The controls live in the Words card under the Watermark switch and are shown only while the watermark is on.
