# Playful Redesign & Lock Screen Words Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Restyle OmniDot with a bold, tactile, rewarding visual kit (raised press-down components, check-in celebrations, a day streak), and add a daily line and a faint watermark to the lock screen wallpaper.

**Architecture:** Part 1 adds a theme + `ui/components` kit and restyles existing screens without changing navigation or logic; celebration triggers come from a pure `CelebrationRules` function emitted by `GoalsViewModel`. Part 2 adds a pure `lockwords` package (model, codec, picker, text fitting) that `AdaptiveMatrixEngine.render` uses, with a reserved "words block" in every lock screen layout.

**Tech Stack:** Kotlin 2.0.21, Jetpack Compose (BOM 2024.12.01) + Material 3, DataStore Preferences, WorkManager, org.json, JUnit 4.

**Spec:** `docs/superpowers/specs/2026-12-09-playful-redesign-and-lock-words-design.md`

## Global Constraints

- minSdk 26, targetSdk 35. No new runtime libraries; the only addition is the bundled Nunito font (SIL OFL) + its licence text.
- **No emoji anywhere the user sees**: UI copy, banners, chips, notifications, built-in quotes, lock screen. Vector icons instead. User-typed text is drawn as typed.
- No Duolingo assets: no owl, no `#58CC02`, no Feather font.
- Animated values are read in draw/layout phase only (`graphicsLayer {}`, `drawBehind {}`, `Modifier.offset {}`); nothing animates while idle.
- When `Settings.Global.ANIMATOR_DURATION_SCALE == 0`: no particle bursts or bounces; state change and haptic stay.
- ≥48dp touch targets, content descriptions on icons, sentence-case copy, font scaling respected.
- Palette (starting values): primary `#1FC7B2` / edge `#139C8B`; flame `#FF9F1C`; gold `#FFC83D`; missed coral `#FF6B5E`; tiers Small `#58D36B`, Medium `#4DA3FF`, Big `#FFB020`; dark bg `#10151A`, surface `#1A2229`, edge `#0B0F13`; light bg `#FFFFFF`, surface `#F4F7F8`, edge `#DDE3E6`. Text contrast ≥ 4.5:1.
- Shapes: cards 24dp, buttons 16dp, chips fully round, 2dp strokes.
- Daily line: text ≤ 90 chars; watermark ≤ 20 chars; watermark ~18% white alpha, tuned on device; daily line ends above `0.86 × height`, tuned on device; daily line on by default, watermark off.
- Built-in lines: ~100, ≤ 80 chars, original or public-domain only, attribution like "Seneca".
- Device checks use the owner's phone over adb with the `releaseLocal` build, never the emulator, never debug for perf.
- Commits: no Claude / AI attribution lines.
- Build/test command: `./gradlew testDebugUnitTest assembleDebug` (from repo root).

## Review Focus

1. **Position slider pushed low with the daily line on**: content must never overlap the line, and the line never goes below 0.86h. It shrinks, ellipsizes, then skips (Task 14 test `extreme offset never puts words below the safe line`).
2. **A 20-char watermark with no spaces** ("DRINKWATERDRINKWATER") must fit within ~85% width on one line, not overflow (Task 13 test `unbroken watermark shrinks to fit`).
3. **Whitespace, newlines, or blank lines entered by the user**: trimmed, newlines collapsed, blank lines never saved or picked (Task 12 tests `blank lines are dropped` and `newlines collapse`).
4. **Stale pins**: a date pin in the past, or a weekday pin with no days, must not break picking. Past dates are ignored, and an empty weekday set decodes as Any (Task 12 tests).
5. **Rapid on/off taps on one goal**: only not-done→done celebrates, and undo never does (Task 4 test `undo does not celebrate`). In the UI a new burst restarts the animation instead of stacking (Task 5 step).

---

# Part 1 — Playful redesign

### Task 0: Baseline performance measurement

**Files:**
- Create: `docs/superpowers/perf/2026-12-09-baseline.md`

- [ ] **Step 1: Build and install releaseLocal on the phone**

Run: `./gradlew installReleaseLocal` (phone connected via adb; `adb devices` shows exactly one device).
Expected: `Installed on 1 device.`

- [ ] **Step 2: Measure.** Run `adb shell dumpsys gfxinfo com.omnidot reset`. Then by hand: scroll Goals top↔bottom 5×, toggle 5 check-ins (and undo them), switch tabs 5×. Then run `adb shell dumpsys gfxinfo com.omnidot | grep -E "Total frames|Janky frames|90th|95th|99th"`.
- [ ] **Step 3: Record** the numbers and the phone model in the baseline file. If janky > 5%, add one line on where the jank shows up (scroll/toggle/tabs). Fixing it is out of scope.
- [ ] **Step 4: Commit** `docs: record performance baseline`.

### Task 1: Theme — palette, Nunito, typography, shapes

**Files:**
- Create: `app/src/main/res/font/nunito.ttf` (variable font, from `https://github.com/google/fonts/raw/main/ofl/nunito/Nunito%5Bwght%5D.ttf`)
- Create: `licenses/Nunito-OFL.txt` (from `https://github.com/google/fonts/raw/main/ofl/nunito/OFL.txt`; `res/font` accepts only font files)
- Create: `app/src/main/java/com/omnidot/ui/theme/Type.kt`, `ui/theme/Shape.kt`
- Modify: `ui/theme/Color.kt`, `ui/theme/Theme.kt`

**Interfaces:**
- Produces: `val Nunito: FontFamily`; `val OmniTypography: Typography`; `val OmniShapes: Shapes`; colour vals `Primary, PrimaryEdge, Flame, Gold, Coral, TierSmall, TierMedium, TierBig`; `data class OmniExtras(val edge: Color, val flame: Color, val gold: Color, val coral: Color)` exposed as `val LocalOmniExtras: ProvidableCompositionLocal<OmniExtras>` and `MaterialTheme.extras` (`@Composable get() = LocalOmniExtras.current`). `OmniDotTheme` provides it.

- [ ] **Step 1: Download the font and licence** to the paths above with `curl -L --fail -o`. Verify with `file app/src/main/res/font/nunito.ttf` → `TrueType Font data`.
- [ ] **Step 2: Write `Type.kt`.** `Nunito = FontFamily(Font(R.font.nunito, FontWeight.X, variationSettings = FontVariation.Settings(FontVariation.weight(X.weight))))` for Normal, SemiBold, Bold, ExtraBold. Typography: every M3 style uses Nunito; display/headline = ExtraBold; title = Bold; body = Normal; label = SemiBold.
- [ ] **Step 3: Write `Shape.kt`** (small 16dp, medium 24dp, large 24dp, extraLarge 28dp). Update `Color.kt` with the palette from Global Constraints. Keep `TierSmall/TierMedium/TierBig` names (they're referenced elsewhere) with the new values. Remove `Teal`/`TealDeep` only if they become unreferenced (`grep -rn "Teal\b\|TealDeep"`).
- [ ] **Step 4: Update `Theme.kt`** with both colour schemes built from the new palette (surface vs background as in Global Constraints; `outline` = edge colour). Pass `typography = OmniTypography, shapes = OmniShapes`, and wrap in `CompositionLocalProvider(LocalOmniExtras provides ...)` with dark/light edge colours.
- [ ] **Step 5: Run** `./gradlew testDebugUnitTest assembleDebug`. Expected: BUILD SUCCESSFUL.
- [ ] **Step 6: Commit** `feat(theme): bright palette, Nunito type and rounder shapes`.

### Task 2: Component kit

**Files:**
- Create: `ui/components/Pressable.kt`, `ui/components/RaisedButton.kt`, `ui/components/RaisedCard.kt`, `ui/components/FlameIcon.kt`, `ui/components/StreakFlame.kt`, `ui/components/Motion.kt`
- Modify: `ui/components/Common.kt` (`SurfaceCard` delegates to `RaisedCard`; `SectionHeader` uses `titleMedium` Bold)

**Interfaces:**
- Consumes: `MaterialTheme.extras` (Task 1).
- Produces:
  - `@Composable fun rememberReducedMotion(): Boolean` (reads `Settings.Global.ANIMATOR_DURATION_SCALE`, true when 0f)
  - `fun Modifier.pressDown(interactionSource: MutableInteractionSource, edge: Dp = 4.dp): Modifier`: the face offset is animated with `animateFloatAsState(spring(stiffness = Spring.StiffnessHigh))` and applied in `offset {}`
  - `@Composable fun RaisedButton(onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, color: Color = MaterialTheme.colorScheme.primary, edgeColor: Color = MaterialTheme.extras.edge /* primary uses PrimaryEdge */, content: @Composable RowScope.() -> Unit)` and `RaisedOutlineButton(...)` (surface face, 2dp outline, same signature minus colours)
  - `@Composable fun RaisedIconButton(onClick: () -> Unit, icon: ImageVector, contentDescription: String, modifier: Modifier = Modifier, size: Dp = 56.dp)` (round, replaces the FAB)
  - `@Composable fun RaisedCard(modifier: Modifier = Modifier, onClick: (() -> Unit)? = null, onLongClick: (() -> Unit)? = null, contentPadding: PaddingValues = PaddingValues(16.dp), content: @Composable ColumnScope.() -> Unit)`: 2dp border, 3dp bottom edge; presses down only when clickable
  - `val Icons.Rounded.Flame: ImageVector` (hand-built `ImageVector.Builder` path, 24×24)
  - `@Composable fun StreakFlame(count: Int, modifier: Modifier = Modifier, size: Dp = 40.dp, bounceKey: Any? = null)`: flame grey at 0, `extras.flame` otherwise; number rolls with `AnimatedContent` slide-up; bounce 1→1.25→1 via `Animatable` in `graphicsLayer` when `bounceKey` changes (skipped under reduced motion)
  - `@Composable fun RaisedChip(selected: Boolean, onClick: () -> Unit, label: String, modifier: Modifier = Modifier)` (replaces segmented buttons)

- [ ] **Step 1: Implement the files above.** The raised edge is drawn with `drawBehind` (a rounded rect offset down by `edge`). The face is a `Box` with `pressDown`. Measure the edge into the layout height (`padding(bottom = edge)`) so pressing never shifts neighbours.
- [ ] **Step 2: Add `@Preview`s** in each file (dark + light) for visual review in the IDE.
- [ ] **Step 3: Run** `./gradlew assembleDebug`. Expected: BUILD SUCCESSFUL.
- [ ] **Step 4: Commit** `feat(ui): raised button, card, chip and streak flame components`.

### Task 3: Day streak

**Files:**
- Modify: `app/src/main/java/com/omnidot/goals/GoalDays.kt`
- Test: `app/src/test/java/com/omnidot/goals/GoalDaysTest.kt`

**Interfaces:**
- Produces: `fun GoalDays.dayStreak(goals: List<Goal>, today: LocalDate): Int`

- [ ] **Step 1: Write the failing tests** (the existing goal builders in `GoalDaysTest` are reused):
  - `day streak counts consecutive days with any check-in`: check-ins on today, −1, −2 (across two goals) → `3`
  - `day streak starts yesterday when today is empty`: check-ins −1, −2 only → `2`
  - `a day with goals and nothing done breaks it`: check-ins today and −2, goal active on −1 → `1`
  - `days with no active goal neither count nor break`: goal A runs to −4 (end date) with a check-in on −4; goal B starts −1 with check-ins on −1 and today; no goal is active on −3..−2 → `3`
  - `no goals gives zero` → `0`
  - `long streaks are counted fully`: one goal started 1,200 days ago with a check-in every day → `1201`
- [ ] **Step 2: Run** `./gradlew testDebugUnitTest --tests '*GoalDaysTest*'`. Expected: FAIL (unresolved `dayStreak`).
- [ ] **Step 3: Implement** by walking back day by day from today (or yesterday if today has goals and no check-in). Reuse `countsOn(date, past = date < today)`. Skip days with no counted goal. Stop at the first counted day without a check-in, or before the earliest `startDate`.
- [ ] **Step 4: Run** the same test command. Expected: PASS.
- [ ] **Step 5: Commit** `feat(goals): day streak across goals`.

### Task 4: Celebration rules + view-model event

**Files:**
- Create: `app/src/main/java/com/omnidot/goals/Celebration.kt`
- Modify: `app/src/main/java/com/omnidot/ui/goals/GoalsViewModel.kt`
- Test: `app/src/test/java/com/omnidot/goals/CelebrationTest.kt`

**Interfaces:**
- Consumes: `GoalDays.dayStreak` (Task 3), `GoalDays.dayFill`.
- Produces:
  - `data class Celebration(val goalId: String, val day: LocalDate, val dayComplete: Boolean, val streakBefore: Int, val streakAfter: Int)`
  - `object CelebrationRules { fun after(before: List<Goal>, after: List<Goal>, goalId: String, day: LocalDate, today: LocalDate): Celebration? }`
  - `GoalsViewModel.celebrations: SharedFlow<Celebration>` (`MutableSharedFlow(extraBufferCapacity = 1)`)
  - `GoalsViewModel.checkIn(goalId: String, date: LocalDate)`: the day-list toggle, which may celebrate. Existing `toggle` stays for the detail sheet (no celebration).

- [ ] **Step 1: Write the failing tests:**
  - `ticking today celebrates`: one goal, none done → after toggle → `Celebration(id, today, dayComplete = true, 0, 1)`
  - `undo does not celebrate`: done → not done → `null`
  - `day complete only when every goal is done`: two goals, tick one → `dayComplete == false`; tick the second → `true`
  - `back-filling yesterday reports the joined streak`: check-ins on today and −2; tick −1 → `streakBefore = 1`, `streakAfter = 3`, `day = today - 1`
  - `unknown goal id returns null`
- [ ] **Step 2: Run** `./gradlew testDebugUnitTest --tests '*CelebrationTest*'`. Expected: FAIL.
- [ ] **Step 3: Implement `CelebrationRules.after`** (returns null unless `day ∉ before.checkIns && day ∈ after.checkIns` for that goal). Implement `checkIn`: snapshot `repository.current()`, call `repository.toggle`, read again, emit `CelebrationRules.after(...)` if non-null, then `refresh()`.
- [ ] **Step 4: Run** the test command. Expected: PASS.
- [ ] **Step 5: Commit** `feat(goals): celebration event after a check-in`.

### Task 5: Celebration UI — CheckBubble, burst, all-done banner, haptics

**Files:**
- Create: `ui/goals/CheckBubble.kt`, `ui/components/ParticleBurst.kt`, `ui/goals/AllDoneBanner.kt`
- Modify: `ui/goals/GoalsScreen.kt` (collect `vm.celebrations`; overlay)

**Interfaces:**
- Consumes: `Celebration`, `GoalsViewModel.celebrations`, `checkIn` (Task 4); `rememberReducedMotion`, `StreakFlame`, `Icons.Rounded.Flame` (Task 2).
- Produces:
  - `@Composable fun CheckBubble(done: Boolean, color: Color, onClick: () -> Unit, contentDescription: String, modifier: Modifier = Modifier)`: 40dp visual inside a 48dp target. On false→true: pop scale 0.8→1.15→1 (spring) and the tick path draws in (`trimPathEnd`-style via `PathMeasure` in `drawWithCache`)
  - `class BurstState { fun fire(origin: Offset, colors: List<Color>, count: Int) }` + `@Composable fun rememberBurstState(): BurstState` + `@Composable fun ParticleBurstLayer(state: BurstState, modifier: Modifier)`: one `Animatable(0f)` 0→1 over 650ms (`count = 16`) or 900ms (`count = 60`); particle i's angle/speed/size come from a fixed seeded table (no per-frame allocation). The layer is only in the tree while it's running, and `fire` during a run restarts it.
  - `@Composable fun AllDoneBanner(text: String, streak: Int, visible: Boolean, onDismiss: () -> Unit)`: slides in from the top, auto-dismisses after 4s

- [ ] **Step 1: Implement the three files.** Haptic: `LocalView.current.performHapticFeedback(if (SDK_INT >= 30) HapticFeedbackConstants.CONFIRM else HapticFeedbackConstants.VIRTUAL_KEY)`. It fires on every celebration, even with reduced motion.
- [ ] **Step 2: Wire into `GoalsScreen`.** Day-list rows call `vm.checkIn`. The bubble reports its centre via `onGloballyPositioned` (stored per goal id in a `remember { mutableMapOf<String, Offset>() }`, not state). On a `Celebration`: a small burst at the bubble in `[goal colour, extras.gold]` when not reduced motion. If `dayComplete`, also run a 60-particle burst from the top centre and show the banner. Banner text: `"All done today"` / `"Yesterday's all done"` / `"${day.format("EEE, d MMM")} all done"`, followed by `" · $streakAfter-day streak"`. The header flame `bounceKey` = the latest celebration where `streakAfter > streakBefore`.
- [ ] **Step 3: Run** `./gradlew assembleDebug`, install `releaseLocal` on the phone, tick and untick goals rapidly. Expected: one burst at a time, no burst on undo, and the banner shows when the last goal is ticked.
- [ ] **Step 4: Commit** `feat(goals): check-in celebrations`.

### Task 6: Goals screen restyle

**Files:**
- Modify: `ui/goals/GoalsScreen.kt`, `ui/goals/ProgressCard.kt`, `ui/goals/LockscreenSection.kt`, `ui/goals/GoalVisuals.kt` (if badge styling lives there)

**Interfaces:**
- Consumes: Tasks 2–5.

- [ ] **Step 1: Header.** Replace the "Goals" title and subtitle with a row of `StreakFlame(dayStreak)` + "day streak" (`titleLarge`), and under it "Today: $done of $active done" from `GoalDays.dayFill(today, …)` (omit when null).
- [ ] **Step 2: Rows.** In `TodayRow`, replace the 16dp dot with `CheckBubble`, and render the row as a `RaisedCard(onClick = check-in, onLongClick = edit)`. In `GoalRow`, render a `RaisedCard`, plus a chip (`Icons.Rounded.Flame` 14dp + N, `labelLarge`) when `GoalDays.currentStreak ≥ 2`. The day stepper chevrons become `RaisedIconButton` (40dp visual / 48dp target). Restyle `StartFromCard` and the archived rows with `RaisedCard`/`RaisedButton`. Replace the FAB with `RaisedIconButton(Icons.Rounded.Add, "New goal")`.
- [ ] **Step 3: ProgressCard.** Replace the segmented buttons with a row of `RaisedChip`s. Leave the vessel animation pause-on-scroll unchanged.
- [ ] **Step 4: LockscreenSection.** Use `RaisedCard` for cards, `RaisedChip` for segmented choices, and `RaisedButton` for "Apply to lock screen".
- [ ] **Step 5: Run** `./gradlew testDebugUnitTest assembleDebug`. Expected: BUILD SUCCESSFUL.
- [ ] **Step 6: Commit** `feat(goals): playful goals screen`.

### Task 7: Bottom bar, tab order, open on Goals

**Files:**
- Modify: `ui/OmniDotApp.kt`, `MainActivity.kt:48-51`

- [ ] **Step 1:** Order the `AppTab` entries `GOALS, WORKFLOWS, SETTINGS`. `MainActivity`: `"workflows" -> AppTab.WORKFLOWS`, `"settings" -> AppTab.SETTINGS`, `else -> AppTab.GOALS`.
- [ ] **Step 2:** Replace `NavigationBar` with a custom `OmniBottomBar(selected: AppTab, onSelect: (AppTab) -> Unit)`. Each tab is ≥48dp with icon + label. The selected tab gets a pill (primary container + 3dp edge) whose x position animates with `animateFloatAsState(spring())` and is applied in `drawBehind`. Add `Modifier.selectableGroup()` and `Role.Tab` semantics.
- [ ] **Step 3: Run** `./gradlew assembleDebug`. On the phone, a cold start opens on Goals, and a check-in notification tap opens Goals.
- [ ] **Step 4: Commit** `feat(ui): raised bottom bar, open on Goals`.

### Task 8: Workflows restyle + drop ✓/✕ glyphs

**Files:**
- Modify: `automation/WorkflowText.kt:52-68`, `ui/workflows/WorkflowCard.kt`, `ui/workflows/WorkflowsScreen.kt`, `ui/workflows/WorkflowEditor.kt`, `ui/workflows/ChoiceSheet.kt`, `ui/workflows/CodeEditor.kt` (chrome only; the editor body stays monospace)
- Test: `app/src/test/java/com/omnidot/automation/WorkflowTextTest.kt:28-32`

- [ ] **Step 1: Update the tests** to the glyph-free text: `LastRun("Ran just now", false)`, `LastRun("Ran 5 min ago", false)`, `LastRun("boom", true)`, `LastRun("bad", true)` (the stored legacy `"✕ Failed: bad"` must still parse).
- [ ] **Step 2: Run** `./gradlew testDebugUnitTest --tests '*WorkflowTextTest*'`. Expected: FAIL.
- [ ] **Step 3: Drop the glyph prefixes** in `lastRun` (keep `removePrefix("✕")` for legacy input). In `WorkflowCard`, put `Icons.Rounded.CheckCircle` (primary) or `Icons.Rounded.Error` (error) before the text when `lastRunTime != 0`.
- [ ] **Step 4: Run** the test command. Expected: PASS.
- [ ] **Step 5: Restyle.** Cards become `RaisedCard`, the trigger icon sits in a 40dp rounded square tinted with the primary container, recipe cards in the empty state become large clickable `RaisedCard`s, the FAB becomes `RaisedIconButton`, editor sticky bar buttons become `RaisedOutlineButton` (Test) + `RaisedButton` (Save), and choice-sheet category tabs become `RaisedChip`s. No logic changes.
- [ ] **Step 6: Run** `./gradlew testDebugUnitTest assembleDebug`. Expected: BUILD SUCCESSFUL.
- [ ] **Step 7: Commit** `feat(workflows): playful workflow screens, icon status marks`.

### Task 9: Settings, goal sheets and dialogs restyle

**Files:**
- Modify: `ui/settings/SettingsScreen.kt`, `ui/goals/GoalEditorSheet.kt`, `ui/goals/GoalDetailSheet.kt`, `ui/goals/NoteDialog.kt`

- [ ] **Step 1: Restyle Settings.** Each section is a `RaisedCard` whose header has an icon in a 32dp rounded square: Voice `RecordVoiceOver`, Check-in reminder `NotificationsActive`, Permissions `Shield`, Remote trigger `Key`, About `Info`. Voice segmented buttons become `RaisedChip`s, and Preview, the time button, Copy and New key become raised buttons.
- [ ] **Step 2: Restyle the sheets and dialog** with the kit: tier choices become `RaisedCard`s with a 3dp primary border when selected, and actions become raised buttons. In the detail sheet, calendar ticks get a haptic (`VIRTUAL_KEY`) and no burst.
- [ ] **Step 3: Run** `./gradlew testDebugUnitTest assembleDebug`. Expected: BUILD SUCCESSFUL.
- [ ] **Step 4: Commit** `feat(ui): playful settings, sheets and dialogs`.

### Task 10: Streak-aware evening reminder

**Files:**
- Create: `app/src/main/java/com/omnidot/goals/reminder/ReminderCopy.kt`
- Modify: `goals/reminder/CheckInNotifier.kt`, `goals/reminder/CheckInReminderWorker.kt` (pass the streak)
- Test: `app/src/test/java/com/omnidot/goals/ReminderCopyTest.kt`

**Interfaces:**
- Produces: `data class ReminderText(val title: String, val body: String?)`; `object ReminderCopy { fun of(pending: List<Goal>, streak: Int, anyDoneToday: Boolean): ReminderText }`. `CheckInNotifier.show(context, pending, today, streak: Int, anyDoneToday: Boolean)`.

- [ ] **Step 1: Write the failing tests:**
  - one pending, streak 0 → `ReminderText("Did you do Read today?", null)`
  - several pending, streak 1 → `ReminderText("2 goals to check in", "Read · Run")`
  - one pending, streak 5, nothing done → `ReminderText("Keep your 5-day streak going", "Did you do Read today?")`
  - several pending, streak 5, nothing done → `ReminderText("Keep your 5-day streak going", "Read · Run")`
  - streak 5 but something done today → the plain copy (same as the streak 0 cases)
- [ ] **Step 2: Run** `./gradlew testDebugUnitTest --tests '*ReminderCopyTest*'`. Expected: FAIL.
- [ ] **Step 3: Implement `ReminderCopy.of`**, use it in `CheckInNotifier` (the Done / Not today actions stay for one pending goal), and compute `streak`/`anyDoneToday` in the worker from `GoalDays.dayStreak` and today's check-ins.
- [ ] **Step 4: Run** the test command. Expected: PASS.
- [ ] **Step 5: Commit** `feat(goals): streak-aware evening reminder`.

### Task 11: Part 1 device check + performance after

**Files:**
- Modify: `docs/superpowers/perf/2026-12-09-baseline.md` (add "After Part 1")

- [ ] **Step 1:** Install `releaseLocal`. Take screenshots (`adb exec-out screencap -p > …`) of Goals, Workflows, Settings, the goal editor, the workflow editor, a burst mid-flight, and the banner, each in dark and light (`adb shell cmd uimode night yes|no`). Save them outside the repo and review each one: no emoji, no clipped text, and the pressed state is visible.
- [ ] **Step 2:** Repeat the Task 0 perf script and record the result. Expected: janky% ≤ the baseline and ≤ 5% (or ≤ the baseline if the baseline was > 5%). If it fails, profile the offending screen before continuing.
- [ ] **Step 3:** Run `grep -rnP "[\x{1F300}-\x{1FAFF}\x{2600}-\x{27BF}]" app/src/main --include=*.kt`. Expected: only `GoalIconKey.kt` (legacy mapping), `LinkDetector.kt` (WhatsApp parsing) and the legacy `"✕"` parse in `WorkflowText.kt`.
- [ ] **Step 4: Commit** `docs: performance after the redesign`.

# Part 2 — Words on the lock screen

### Task 12: LockLine model, codec, picker, built-in lines

**Files:**
- Create: `app/src/main/java/com/omnidot/lockwords/LockLine.kt`, `lockwords/LockLineCodec.kt`, `lockwords/DailyLine.kt`, `lockwords/BuiltInLines.kt`
- Test: `app/src/test/java/com/omnidot/lockwords/LockLineCodecTest.kt`, `lockwords/DailyLineTest.kt`

**Interfaces:**
- Produces:
  - `sealed interface LinePin { data object Any : LinePin; data class Weekdays(val days: Set<DayOfWeek>) : LinePin; data class OnDate(val date: LocalDate) : LinePin }`
  - `data class LockLine(val id: String, val text: String, val pin: LinePin = LinePin.Any) { companion object { const val MAX = 90; fun clean(raw: String): String } }`: `clean` collapses all whitespace runs (including newlines) to a single space, trims, and truncates to `MAX`
  - `object LockLineCodec { fun encode(lines: List<LockLine>): String; fun decode(json: String?): List<LockLine> }`: JSON `[{"id","text","pin":{"type":"any"|"weekdays"|"date","days":["MONDAY"],"date":"2026-12-12"}}]`. Unknown fields are ignored. Bad entries are skipped. Empty weekdays become `Any`. Blank text is dropped.
  - `data class Quote(val text: String, val by: String?)`; `object BuiltInLines { val all: List<Quote> }`
  - `object DailyLine { fun pick(lines: List<LockLine>, date: LocalDate, builtIn: List<Quote> = BuiltInLines.all): Quote? }`: user lines return `Quote(text, null)`. The shuffle is a fixed permutation seeded with the constant `0x0D07L` (`java.util.Random(seed)` Fisher–Yates over indices), computed once.

- [ ] **Step 1: Write the failing codec tests:** `round trip keeps every pin kind`, `blank lines are dropped` (`"   "` → absent), `newlines collapse` (`clean("a\n\n b ") == "a b"`), `text over 90 chars is cut to 90`, `empty weekdays decode as any`, `malformed json gives empty list` (`decode("{oops") == emptyList()`), `null gives empty list`.
- [ ] **Step 2: Write the failing picker tests** (date `2026-12-14`, a Monday):
  - `date pin wins over weekday and any`
  - `two date pins on the same day: first in list order`
  - `weekday pin wins over any`; `two Monday pins rotate by week` (`pick` on 2026-12-14 ≠ `pick` on 2026-12-21, and they're equal two weeks apart)
  - `past date pins are ignored` (pin 2026-12-01 only, plus one Any line → the Any line)
  - `unpinned lines rotate daily` (3 lines: consecutive days give 3 different lines, cycling back on day 4)
  - `same date always gives the same line` (100 calls are equal)
  - `empty list falls back to a built-in line with attribution`
  - `built-in lines don't repeat within one cycle` (`BuiltInLines.all.size` consecutive days → all distinct)
  - `built-in lines are short and emoji-free` (every `text.length ≤ 80`, no code point in `0x1F300..0x1FAFF` or `0x2600..0x27BF`)
- [ ] **Step 3: Run** `./gradlew testDebugUnitTest --tests '*lockwords*'`. Expected: FAIL.
- [ ] **Step 4: Implement the four files.** `BuiltInLines`: write ~100 lines. They're either original (author `null`) or public-domain translations from Seneca, Marcus Aurelius, Epictetus, Lao Tzu, Confucius, Thoreau, Emerson. Keep them short and calm. No emoji.
- [ ] **Step 5: Run** the test command. Expected: PASS.
- [ ] **Step 6: Commit** `feat(lockwords): lines, pins and the daily pick`.

### Task 13: Text fitting for the daily line and the watermark

**Files:**
- Create: `app/src/main/java/com/omnidot/lockwords/TextFit.kt`
- Test: `app/src/test/java/com/omnidot/lockwords/TextFitTest.kt`

**Interfaces:**
- Produces:
  - `data class LineFit(val size: Float, val maxLines: Int, val ellipsize: Boolean)`
  - `object TextFit { fun dailyLine(heightAt: (size: Float, maxLines: Int) -> Float, room: Float, start: Float, min: Float): LineFit? }`: tries `maxLines = 3` from `start` down to `min` in 1px steps (no ellipsis). Then at `min`, tries maxLines 2, then 1, with ellipsis. Returns null if even one line at `min` exceeds `room`. `heightAt` must include the attribution line when present.
  - `fun watermarkLines(text: String, maxLines: Int = 3): List<String>`: uppercases and splits on spaces into ≤ `maxLines` lines with balanced lengths (greedy on `ceil(len / lines)`). A single word stays one line.
  - `fun watermarkSize(widthAt: (size: Float) -> Float, targetWidth: Float, maxSize: Float): Float`: the largest size whose widest line ≤ `targetWidth`, capped at `maxSize` (binary search, 20 iterations)

- [ ] **Step 1: Write the failing tests** with a fake measurer (`height = size * 1.25f * lines`, `width = size * 0.6f * chars`):
  - `fits at full size when room allows` → `LineFit(start, 3, false)`
  - `shrinks before ellipsizing`
  - `ellipsizes at minimum size when still too tall` → `LineFit(min, 2, true)` or `(min, 1, true)`
  - `returns null when not even one line fits`
  - `watermark splits into balanced lines` (`"drink more water"` → `["DRINK", "MORE", "WATER"]`; `"no sugar"` → `["NO", "SUGAR"]`)
  - `unbroken watermark shrinks to fit` (`"DRINKWATERDRINKWATER"`, target 918f (0.85 × 1080) → `widthAt(size) ≤ 918f`)
  - `blank watermark gives no lines`
- [ ] **Step 2: Run** `./gradlew testDebugUnitTest --tests '*TextFitTest*'`. Expected: FAIL.
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run** the test command. Expected: PASS.
- [ ] **Step 5: Commit** `feat(lockwords): fit the daily line and watermark`.

### Task 14: Preferences + reserved words block in every layout

**Files:**
- Modify: `data/PreferencesManager.kt`, `core/AdaptiveMatrixEngine.kt` (`gridGeometry`, `todayVesselBox`, `drawWalk`), `core/FootstepPath.kt` (`band`, `layout`)
- Test: `app/src/test/java/com/omnidot/core/AdaptiveMatrixEngineTest.kt`, `core/FootstepPathTest.kt`

**Interfaces:**
- Consumes: `LockLine`, `LockLineCodec` (Task 12).
- Produces:
  - `OmniDotPreferences` gains `dailyLineEnabled: Boolean = true`, `watermarkEnabled: Boolean = false`, `watermarkText: String = ""`, `lockLines: List<LockLine> = emptyList()`. Keys: `daily_line_enabled`, `watermark_enabled`, `watermark_text`, `lock_lines`. Setters: `setDailyLineEnabled(Boolean)`, `setWatermarkEnabled(Boolean)`, `setWatermarkText(String)` (trim, newlines removed, ≤ 20), `setLockLines(List<LockLine>)`.
  - `object WordsBlock { const val SAFE_BOTTOM = .86f; const val HEIGHT = .075f; fun fraction(settings: OmniDotPreferences): Float = if (settings.dailyLineEnabled) HEIGHT else 0f }` in `core/WordsBlock.kt`
  - `FootstepPath.layout(width, height, count, verticalOffset, matrixScale, wordsBlock: Float = 0f)` and `band(…, wordsBlock: Float = 0f)`
  - `AdaptiveMatrixEngine.todayVesselBox(width, height, grid, rows, period, wordsBlock: Float = 0f)`
  - `gridGeometry` reads `WordsBlock.fraction(settings)` itself

**Geometry rules** (block = `WordsBlock.fraction`, all fractions of height; block 0 = today's exact numbers):
- `gridGeometry`: when block > 0, `screenBottom = min(current, SAFE_BOTTOM − block − labelRoom)` where `labelRoom = .05` if the label is below and 0 otherwise, and `bottom = min(current, SAFE_BOTTOM − block)`.
- `todayVesselBox`: the floor is `TODAY_VESSEL_FLOOR` when block = 0, else `SAFE_BOTTOM − block`.
- `FootstepPath.band`: `floor = h * (.96 − COPY_ROOM)` when block = 0, else `h * (SAFE_BOTTOM − block − COPY_ROOM)`. The bottom is clamped the same way.

- [ ] **Step 1: Write the failing tests:**
  - `line off leaves every layout unchanged` (geometry, vessel box and band equal the values at `dailyLineEnabled = false` for each existing test case; all existing tests pass with the default `wordsBlock = 0f`)
  - `goals grid and vessel end above the words block` (1080×2400, THIS_MONTH and LAST_12_WEEKS, line on → the box isn't null and `box.bottom ≤ 2400 × (0.86 − 0.075)`)
  - `time matrices end above the words block` (YEAR_PROGRESS and LIFE_IN_WEEKS, label BELOW and ABOVE → grid bottom (+ label room when below) ≤ `h × (0.86 − 0.075)`)
  - `walk and its copy end above the words block` (every screen × setting in `FootstepPathTest` → `maxOf(cy + reach) ≤ h × (0.86 − 0.075 − COPY_ROOM) + 0.5`)
  - `extreme offset never puts words below the safe line` (offset 0.15, scale 1.6, every view → content bottom ≤ `0.86h − block`, or the today vessel is null)
- [ ] **Step 2: Run** `./gradlew testDebugUnitTest --tests '*AdaptiveMatrixEngineTest*' --tests '*FootstepPathTest*'`. Expected: FAIL.
- [ ] **Step 3: Implement** the prefs fields and the geometry rules. `drawWalk` passes the block to `FootstepPath.layout`.
- [ ] **Step 4: Run** `./gradlew testDebugUnitTest`. Expected: PASS (all tests).
- [ ] **Step 5: Commit** `feat(lockscreen): reserve room for the daily line`.

### Task 15: Draw the watermark and daily line

**Files:**
- Modify: `core/AdaptiveMatrixEngine.kt` (`render`, `drawTimeMatrix`, `drawGoals`, `drawWalk`, `drawLabelBelow` return a content bottom in px)
- Test: `app/src/test/java/com/omnidot/core/AdaptiveMatrixEngineTest.kt`

**Interfaces:**
- Consumes: Tasks 12–14.
- Produces: `internal fun wordsTop(contentBottom: Float, height: Int): Float = contentBottom + height * .02f`. The draw functions return `Float` (the lowest y drawn).

- [ ] **Step 1: Write the failing test:** `words start below content and leave room` (for `contentBottom = 2400 × .80f` → `wordsTop` = `1968f`, and `SAFE_BOTTOM × 2400 − wordsTop ≥ 0`).
- [ ] **Step 2: Run** it. Expected: FAIL.
- [ ] **Step 3: Implement.** In `render`, the watermark is drawn after `drawColor` when `watermarkEnabled && watermarkText.isNotBlank()`: `TextFit.watermarkLines`, `Typeface.create("sans-serif-black", NORMAL)`, colour `0x14FFFFFF` (8%), size from `watermarkSize(targetWidth = 0.85w, maxSize = 0.22w)`, lines centred on the middle of the dot area (`(gridTop + contentBottom)/2`; for Walk, the band centre). Then the view is drawn, which returns `contentBottom`. Then, when `dailyLineEnabled`, `DailyLine.pick(lockLines, today)` is drawn with `StaticLayout` (centred, `MUTED_TEXT`, `sans-serif`, start size `0.032w`, min `0.026w`, width `w − 2 × 0.075w`). The fit comes from `TextFit.dailyLine(room = SAFE_BOTTOM × h − wordsTop)`. Attribution goes on its own line at 0.8× size, prefixed "— ". Skip if `null`.
- [ ] **Step 4: Run** `./gradlew testDebugUnitTest assembleDebug`. Expected: PASS / BUILD SUCCESSFUL.
- [ ] **Step 5: Commit** `feat(lockscreen): draw the daily line and watermark`.

### Task 16: Words card in the Lock screen section

**Files:**
- Create: `ui/goals/WordsCard.kt`, `ui/goals/LineEditorSheet.kt`
- Modify: `ui/goals/LockscreenSection.kt`, `ui/goals/GoalsViewModel.kt`

**Interfaces:**
- Consumes: prefs fields/setters (Task 14), `DailyLine.pick`, `LockLine.clean`, kit (Task 2).
- Produces: `GoalsViewModel.setDailyLineEnabled(Boolean)`, `setWatermarkEnabled(Boolean)`, `setWatermarkText(String)`, `saveLine(LockLine)`, `deleteLine(LockLine)`, `restoreLine(LockLine, index: Int)`. Each saves, then calls `refresh()` (the wallpaper is redrawn if applied), and resets `applyStatus` to Idle.

- [ ] **Step 1: Build `WordsCard`** as a `RaisedCard` titled "Words". It has a "Daily line" switch. Under it, "Today: “…”" (from `DailyLine.pick`) and the hint "Changes at midnight when Update every midnight is on." The list rows show text plus a pin chip ("Any day" / "Mon, Thu" with `TextStyle.SHORT` day names / "12 Dec") with edit and delete icons. Deleting shows a snackbar with Undo → `restoreLine`. Empty state: "Empty: OmniDot picks a quote for you." Then "Add a line" (`RaisedOutlineButton`), the "Watermark" switch, and a single-line text field with a 20-char counter (saved on IME Done and focus loss, not per keystroke).
- [ ] **Step 2: Build `LineEditorSheet`** (`ModalBottomSheet`): a text field with a 90-char counter, then "Show on" as three `RaisedChip`s (Any day · Weekdays · A date). Weekdays shows 7 day chips; a date opens `DatePickerDialog` with min date = today. Save is disabled while `LockLine.clean(text)` is blank or Weekdays has no day picked.
- [ ] **Step 3: Insert `WordsCard`** into `LockscreenSection` after the existing settings card. The preview updates automatically because it re-renders from `prefs`.
- [ ] **Step 4: Run** `./gradlew testDebugUnitTest assembleDebug`. Expected: BUILD SUCCESSFUL.
- [ ] **Step 5: Commit** `feat(lockscreen): words card with daily lines and watermark`.

### Task 17: Final device verification, version bump

**Files:**
- Modify: `app/build.gradle.kts` (`versionCode = 6`, `versionName = "1.3.0"`), `README.md` (one bullet for lock screen words), `docs/superpowers/perf/2026-12-09-baseline.md`

- [ ] **Step 1:** Install `releaseLocal`, apply the wallpaper, and lock the phone. Take screenshots of the lock screen for each view (Goals month, Goals 12 weeks, Walk, Year in dots, Life in weeks) × (no words, line only, watermark only, both, a 90-char line, and Position at max). Check each one: the line is above the fingerprint/shortcut area, the dots are clearly readable through the watermark, and nothing overlaps.
- [ ] **Step 2:** Tune the watermark alpha and palette if the screenshots require it, then re-run `./gradlew testDebugUnitTest assembleDebug`.
- [ ] **Step 3:** Repeat the perf script and record "After Part 2". Expected: within the bar from Task 11.
- [ ] **Step 4:** Bump the version and update the README.
- [ ] **Step 5: Commit** `chore: version 1.3.0`.

---

# Part 3 — Addendum tasks (spec Addendum, added mid-run)

Run order: 6c → 14b → 15 (with the 14b style inputs) → 16 (plus the style chips below) → 18 → 19 → 17.

### Task 6c: Pinned preview + plain dots controls

**Files:** Modify `ui/goals/GoalsScreen.kt`, `ui/goals/LockscreenSection.kt`, `ui/components/Common.kt` (`PhonePreview` gains a `width: Dp` parameter).

**Interfaces:** Produces `fun LazyListScope.lockscreenItems(prefs, goals, status, vm)`, which replaces the single `item(key = "lockscreen")`. Its keys: `"lockscreen-header"` (section title), `"lockscreen-pinned"` (sticky), `"lockscreen-look"`, `"lockscreen-fit"`, `"lockscreen-updates"`. Task 16 adds `"lockscreen-words"` after `"lockscreen-look"`.

- [ ] **Step 1: Pin the preview.** `"lockscreen-pinned"` is a `stickyHeader`, so it stays at the top of the viewport while the cards below it scroll.
  - Contents: a row on an opaque background-colour strip with a 1dp bottom divider and 8dp vertical padding.
    - Left: `PhonePreview` at 112dp wide, with height following the screen aspect.
    - Right, in a column, start-aligned: the view name in titleMedium ("Goals" / "Year dots" / "Life dots"), the status line (Applied / Applying… / error) in bodySmall, then a full-width `RaisedButton` reading "Apply" / "Applying…".
  - Remove the old big preview and the bottom Apply button.
  - The FAB rule (Ruling 12) now keys on `"lockscreen-pinned"`. Hide the FAB when that item is visible and its offset is below half the viewport.
- [ ] **Step 2: Live preview.**
  - Chips and switches already write prefs, so the preview re-renders.
  - Sliders keep the save-on-release pattern. The preview updates on release; there is no per-frame render.
  - The preview render must run off the main thread (`withContext(Dispatchers.Default)` inside `produceState`/`LaunchedEffect` keyed on the prefs that affect drawing), scaled to the 112dp size. Keep the last bitmap on screen while the next one renders.
- [ ] **Step 3: Plain dots controls.**
  - Show chips: "Goals · Year dots · Life dots".
  - When the preset is not `GOALS`, hide Day shape and Period. AnimatedVisibility is fine; content animates by layout, not per-frame state reads in composition.
  - When it is `GOALS`, hide the time-view-only controls exactly as today.
- [ ] **Step 4: Run** `./gradlew testDebugUnitTest assembleDebug`. Expected: BUILD SUCCESSFUL.
- [ ] **Step 5: Commit** `feat(goals): pin the lock screen preview next to Apply`.

### Task 14b: Quote style and size preferences

**Files:** Modify `data/PreferencesManager.kt`. Create `lockwords/LineStyle.kt`. Test: `app/src/test/java/com/omnidot/lockwords/LineStyleTest.kt`.

**Interfaces:**
- Produces: `enum class LineFont(val label: String) { CLEAN("Clean"), CLASSIC("Classic"), MONO("Mono") }` and `enum class LineSize(val label: String, val scale: Float) { S("S", .85f), M("M", 1f), L("L", 1.2f) }`, each with `fromStored(String?)` that defaults to CLEAN / M.
- `OmniDotPreferences` gains `lineFont: LineFont = LineFont.CLEAN` and `lineSize: LineSize = LineSize.M`. Keys: `line_font`, `line_size`. Setters: `setLineFont`, `setLineSize`.

- [ ] **Step 1: Tests:** `unknown stored values fall back to defaults` (null / "X" → CLEAN, M) and `sizes scale in order` (S < M < L, M == 1f).
- [ ] **Step 2: Implement.** Run `./gradlew testDebugUnitTest`. Expected: PASS.
- [ ] **Step 3: Commit** `feat(lockwords): quote style and size preferences`.

**Task 15 amendment:** the daily line typeface comes from `lineFont`:
- CLEAN → `Typeface.create("sans-serif-medium", NORMAL)`
- CLASSIC → `Typeface.create(Typeface.SERIF, ITALIC)`
- MONO → `Typeface.MONOSPACE`

Start and minimum sizes are multiplied by `lineSize.scale`. The attribution line is drawn at 0.8× size with 70% of `MUTED_TEXT` alpha. Add the test `large size still ends above the safe line` (L, 90-char line, every view → the fitted text bottom ≤ `0.86h`).

**Task 16 amendment:** under the Daily line switch, the Words card shows two chip rows: "Style" (Clean · Classic · Mono) and "Size" (S · M · L). Add `GoalsViewModel.setLineFont` and `setLineSize`; each saves, refreshes, and resets `applyStatus`.

### Task 18: Rich check-in notification, own sound, streak at risk

**Files:**
- Modify: `goals/reminder/CheckInNotifier.kt`, `CheckInReceiver.kt`, `CheckInReminderWorker.kt`, `ReminderSchedule.kt`
- Create: `res/raw/omnidot_chime.ogg` (or `.wav`), `res/layout/notification_checkin_small.xml`, `res/layout/notification_checkin_big.xml`, `res/drawable/ic_stat_omnidot.xml`, `goals/reminder/StreakRisk.kt`, and `tools/chime/make_chime.py` (stdlib only; documents how the sound was made)
- Test: `app/src/test/java/com/omnidot/goals/reminder/StreakRiskTest.kt`, `ReminderScheduleTest.kt`

**Interfaces:**
- `object StreakRisk { fun shouldNudge(streak: Int, anyDoneToday: Boolean, reminderEnabled: Boolean): Boolean; fun time(reminder: LocalTime): LocalTime? }`
  - `shouldNudge` = streak ≥ 2 && !anyDoneToday && reminderEnabled.
  - `time` = reminder + 2h, or null if that is after 22:30 or wraps past midnight.
- Channels:
  - `goal_checkins_v2` "Goal check-ins": default importance, with the chime.
  - `streak_alerts` "Streak at risk": high importance, with the chime.
  - Delete the old `goal_checkins` channel on first post. A channel's sound can't change after creation, hence the new id.

- [ ] **Step 1: Tests.** StreakRisk covers: streak 1 → false; done today → false; reminder off → false; 19:00 → 21:00; 21:00 → null; 23:30 → null.
- [ ] **Step 2: Chime.**
  - `make_chime.py` writes a 0.9 s mono 22050 Hz two-note sine chime: E6 then A6 with an exponential decay, plus a soft second harmonic and a 5 ms fade-in.
  - Commit both the script and the output.
  - Encode to ogg if `ffmpeg`/`oggenc` exists; otherwise keep the 16-bit wav.
  - Channel audio attributes: `USAGE_NOTIFICATION`.
- [ ] **Step 3: Rich layout.** Use `NotificationCompat.DecoratedCustomViewStyle`.
  - Small view: "3 of 5 done" + a `ProgressBar` (horizontal, teal) + the flame and "6-day streak". Hide the streak when it is below 2.
  - Big view: the same, plus up to 5 pending goals, one per row as a coloured dot (the goal colour, via `setInt(…, "setColorFilter")`) and the title. If more remain: "+2 more".
  - Title and body text come from `ReminderCopy`.
  - Use the system notification text appearances (`TextAppearance.Compat.Notification.*`), so it reads in both light and dark.
  - `setColor(#1FC7B2)`, small icon `ic_stat_omnidot` (white 24dp dot grid vector).
- [ ] **Step 4: Actions.**
  - Add one "Done: <title, ≤18 chars + …>" action for each of the first 3 pending goals. Request codes must be unique per goal: use the goal's index in the list.
  - The existing single-goal "Not today" stays when exactly 1 goal is pending.
  - `CheckInReceiver` on DONE: save, then recompute pending for today. If any are left, re-post with `setOnlyAlertOnce(true)`. Otherwise cancel. Refresh the widget and wallpaper as today.
- [ ] **Step 5: Streak at risk.**
  - `ReminderSchedule` also schedules a one-shot work at `StreakRisk.time(reminder)` every day it schedules the reminder.
  - The worker posts on `streak_alerts` (id 4202) only when `shouldNudge`.
  - Copy: title "Your N-day streak ends tonight", body "One check-in keeps it going." It uses the same rich layout and actions.
- [ ] **Step 6: Run** `./gradlew testDebugUnitTest assembleDebug`. Expected: PASS / BUILD SUCCESSFUL.
- [ ] **Step 7: Commit** `feat(reminders): rich check-in notification with its own chime and a streak alert`.

### Task 19: New app logo

**Files:**
- Modify: `res/drawable/ic_launcher_background.xml`, `ic_launcher_foreground.xml`, `res/mipmap-anydpi-v26/ic_launcher.xml` (add `<monochrome>`), and any `ic_launcher_round` equivalent if present
- Create: `res/drawable/ic_launcher_monochrome.xml`

- [ ] **Step 1: Background.** Solid `#10151A`.
- [ ] **Step 2: Foreground** (108 viewport, art inside the centred 66dp safe zone, so the dots span x/y 30–78):
  - A 4×4 grid of circles, radius 4.6, centres at 33.6, 46.5, 59.4, 72.3 on both axes (row-major).
  - Dots 1–10 are teal `#1FC7B2`.
  - Dot 11 is gold `#FFC83D`, with a ring (stroke 1.6, `#FFC83D` at 45% alpha, radius 7.4).
  - Dots 12–16 are `#2A3540`.
- [ ] **Step 3: Monochrome.** The same 16 dots plus the ring, all `#FFFFFFFF`. Dots 12–16 are at 40% alpha.
- [ ] **Step 4: Run** `./gradlew assembleDebug`. Expected: BUILD SUCCESSFUL.
- [ ] **Step 5: Commit** `feat: new app icon`.

**Task 17 amendment:**
- Screenshot the launcher icon, a check-in notification (collapsed and expanded), and the streak alert. Show the icon screenshot to the owner before the version bump.
- Lock screen screenshots also cover the three quote styles at size L.
