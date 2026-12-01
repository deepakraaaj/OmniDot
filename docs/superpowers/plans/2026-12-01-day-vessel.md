# Day Vessel Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Each day becomes a user-chosen shape that fills with one coloured layer per finished goal, shown on the lock screen, a Glance home-screen widget, the app's Today area and a Day/Week/Month progress view, with one-tap check-in and a visible edit button.

**Architecture:** A pure-Kotlin vessel core (`com.omnidot.vessel`) holds shape outlines in a unit box, plus an area table that maps "fraction full" to a y position. It runs in JVM unit tests. A thin `android.graphics` painter draws a vessel into any `Canvas`. The lock screen engine, the widget bitmap and a Compose wrapper (which adds animation) all call that one painter. Day progress comes from goals' check-ins; there is no new per-day store.

**Tech Stack:** Kotlin 2.0.21, Jetpack Compose (BOM 2024.12.01), DataStore Preferences, WorkManager, Jetpack Glance `androidx.glance:glance-appwidget:1.1.1`, JUnit 4.

**Spec:** [docs/superpowers/specs/2026-12-01-day-vessel-design.md](../specs/2026-12-01-day-vessel-design.md). Visual references: [docs/superpowers/specs/2026-12-01-day-vessel-mockups/](../specs/2026-12-01-day-vessel-mockups/).

## Global Constraints

- minSdk 26, targetSdk 35; local-first, nothing leaves the device.
- `./gradlew testDebugUnitTest assembleDebug` passes after every task.
- Every goal counts the same: fill = done / active. Tier never changes colour or fill.
- Layers are sharp (no blending between goal colours) and ordered by check-in time that day.
- Fill is by area of the shape, not by height.
- Lock screen and widget are still images. No animation, no periodic polling.
- **Every goal change redraws the lock screen right away** whenever the user has applied it once
  (`wallpaperEnabled`). That covers a check-in or undo from the app, the widget or the notification,
  plus a goal edit, a colour change, archiving, deleting or a shape change. All of these go through
  `WallpaperRefresher.refreshIfEnabled`, followed by `WidgetRefresher.refresh` once Task 8 exists.
- In the app, respect reduced motion (`Settings.Global.ANIMATOR_DURATION_SCALE == 0f`): instant fill, no waves or pour.
- No red anywhere for missed or empty days. Empty days are a dim neutral outline.
- Old stored goal JSON must keep loading. Unknown or missing fields fall back to defaults.
- Copy is plain and warm, in sentence case. Exact strings are pinned in Task 2.
- Unit tests run on the JVM without Robolectric. `android.graphics` cannot be used in tests, so all logic worth testing lives in pure Kotlin.

## Review Focus

1. A goal added or archived partway through today changes the denominator (2 of 4 becomes 2 of 5). The fraction stays in 0..1 and the layer count equals the done count (Task 2 test `fill tracks goals added today`).
2. A goal whose end date was yesterday, or whose start date is tomorrow, doesn't count today. Archived goals still count on past days (Task 2 test `archived goals count on past days only`).
3. Undoing a check-in removes only that goal's layer and keeps the others in their order (Task 2 test `undo removes one layer and keeps order`).
4. Many goals (12) give strictly increasing layer boundaries, so no layer vanishes or overlaps (Task 3 test `twelve layers have increasing boundaries`).
5. Old JSON with no `color` and no `checkInAt` loads with palette colours by position, and the palette wraps after its last colour (Task 1 tests).

---

### Task 1: Goal colour and check-in time

**Files:**
- Modify: `app/src/main/java/com/omnidot/goals/Goal.kt`
- Modify: `app/src/main/java/com/omnidot/goals/GoalCodec.kt`
- Modify: `app/src/main/java/com/omnidot/goals/GoalListOps.kt`
- Modify: `app/src/main/java/com/omnidot/goals/GoalRepository.kt`
- Create: `app/src/main/java/com/omnidot/goals/GoalPalette.kt`
- Test: `app/src/test/java/com/omnidot/goals/GoalCodecTest.kt`, `app/src/test/java/com/omnidot/goals/GoalPaletteTest.kt`, `app/src/test/java/com/omnidot/goals/GoalListOpsTest.kt`

**Interfaces:**
- Produces:
  - `Goal.color: Int?`, the ARGB colour the user picked. `null` means "use the palette".
  - `Goal.checkInAt: Map<LocalDate, Long>`, the epoch millis when each check-in was made. It may lack entries for old data.
  - `Goal.withCheckIn(date: LocalDate, done: Boolean, today: LocalDate, at: Long = System.currentTimeMillis()): Goal` sets or clears both `checkIns` and `checkInAt`. `toggle(date, today, at)` gains the same `at` parameter.
  - `object GoalPalette { val colors: List<Int>; fun colorOf(goal: Goal, index: Int): Int; fun nextFree(existing: List<Goal>): Int }`.
  - `GoalListOps.toggle` and `GoalListOps.setCheckIn` gain `at: Long` (default `System.currentTimeMillis()`), as do the repository methods.

- [ ] **Step 1: Write the failing tests**

```kotlin
// GoalPaletteTest
@Test fun `palette has eight colours in spec order`() {
    assertEquals(0xFF6ED48A.toInt(), GoalPalette.colors[0])
    assertEquals(0xFF5FA8F0.toInt(), GoalPalette.colors[1])
    assertEquals(0xFFF2B84B.toInt(), GoalPalette.colors[2])
    assertEquals(0xFFB58CF0.toInt(), GoalPalette.colors[3])
    assertEquals(8, GoalPalette.colors.size)
}
@Test fun `colorOf uses the stored colour or wraps the palette by position`() {
    assertEquals(0x11223344, GoalPalette.colorOf(goal(color = 0x11223344), 0))
    assertEquals(GoalPalette.colors[0], GoalPalette.colorOf(goal(color = null), 8))
}
@Test fun `nextFree picks the first palette colour nobody uses`() {
    val used = listOf(goal(color = GoalPalette.colors[0]), goal(color = GoalPalette.colors[1]))
    assertEquals(GoalPalette.colors[2], GoalPalette.nextFree(used))
}

// GoalCodecTest
@Test fun `colour and check-in times round trip`() { /* encode then decode a goal with color and checkInAt; assertEquals */ }
@Test fun `old json without colour or times still loads`() {
    val raw = """[{"id":"a","title":"Read","emoji":"📖","tier":"SMALL","start":"2026-11-01","checkIns":["2026-11-02"]}]"""
    val g = GoalCodec.decode(raw).single()
    assertNull(g.color); assertTrue(g.checkInAt.isEmpty()); assertEquals(setOf(LocalDate.of(2026, 11, 2)), g.checkIns)
}

// GoalListOpsTest
@Test fun `checking in records the time and undoing clears it`() {
    val d = LocalDate.of(2026, 12, 1)
    val on = GoalListOps.setCheckIn(listOf(goal()), "id", d, true, d, at = 42L).single()
    assertEquals(42L, on.checkInAt[d])
    val off = GoalListOps.setCheckIn(listOf(on), "id", d, false, d, at = 99L).single()
    assertFalse(d in off.checkIns); assertNull(off.checkInAt[d])
}
```

- [ ] **Step 2: Run the tests and confirm they fail**

Run: `./gradlew testDebugUnitTest --tests 'com.omnidot.goals.*'`
Expected: compile errors for `color`, `checkInAt`, `GoalPalette`.

- [ ] **Step 3: Implement**

- Add `color: Int? = null` and `checkInAt: Map<LocalDate, Long> = emptyMap()` to `Goal`, after `archived`, with defaults so existing call sites compile.
- Palette values in this order: `#6ED48A #5FA8F0 #F2B84B #B58CF0 #4FD1C5 #F59BC8 #A3D977 #F0A46E`.
- Codec writes `"color"` only when non-null, and writes `"checkInAt"` as a JSON object (`{"2026-12-01": 1764583200000}`). It reads both leniently and skips bad entries.

- [ ] **Step 4: Run the tests and confirm they pass**

Run: `./gradlew testDebugUnitTest --tests 'com.omnidot.goals.*'`
Expected: PASS, including the existing `GoalCodecTest` and `GoalListOpsTest`.

- [ ] **Step 5: Commit**

```bash
git add app/src/main/java/com/omnidot/goals app/src/test/java/com/omnidot/goals
git commit -m "feat(goals): per-goal colour and check-in time"
```

---

### Task 2: Day fill, showing-up count and copy

**Files:**
- Modify: `app/src/main/java/com/omnidot/goals/GoalDays.kt`
- Modify: `app/src/main/java/com/omnidot/goals/GoalsMatrix.kt` (detail line)
- Create: `app/src/main/java/com/omnidot/goals/VesselCopy.kt`
- Test: `app/src/test/java/com/omnidot/goals/GoalDaysTest.kt`, `app/src/test/java/com/omnidot/goals/VesselCopyTest.kt`

**Interfaces:**
- Consumes: `Goal.checkInAt`, `GoalPalette.colorOf` (Task 1).
- Produces:
  - `data class DayFill(val date: LocalDate, val active: Int, val colors: List<Int>) { val done: Int get() = colors.size; val fraction: Float; val isFull: Boolean }`. `fraction` is `done / active`, or 0 when `active == 0`.
  - `GoalDays.dayFill(date: LocalDate, goals: List<Goal>, today: LocalDate): DayFill?` returns `null` for future dates and for days with no active goal.
  - `GoalDays.showedUp(goals: List<Goal>, today: LocalDate, days: Int = 21): Pair<Int, Int>` returns (days with at least one goal done, days with at least one active goal) over the last `days` days, including today.
  - `object VesselCopy { fun count(fill: DayFill): String; fun line(fill: DayFill): String; fun emptyState(hasAnyGoal: Boolean): String; fun showedUp(done: Int, of: Int, days: Int): String }`.

Rules for `dayFill`:
- A goal counts on `date` if it is in its start..end range.
- On a past date (`date < today`), archived goals also count. On today, archived goals don't.
- Colours come from the goals checked in on `date`, sorted by `checkInAt[date]`. Goals with no time come first, in list order.
- The colour of each goal is `GoalPalette.colorOf(goal, indexInFullList)`.

Exact copy:

| Case | `count` | `line` |
|---|---|---|
| done 0 | "0 of N today" | "A fresh start. Tap a goal when it's done" |
| 0 < done, done*2 < N | "d of N today" | "A start. It counts" |
| done*2 == N | "d of N today" | "Halfway full. You showed up" |
| done*2 > N, N-done ≥ 2 | "d of N today" | "Past halfway. Keep going" |
| N-done == 1 | "d of N today" | "One more and you are full" |
| done == N | "Full today" | "Every goal done today" |

`emptyState(true)` = "Nothing planned today", `emptyState(false)` = "Add a goal".
`showedUp(18, 21, 21)` = "18 of the last 21 days you showed up".

- [ ] **Step 1: Write the failing tests**

```kotlin
@Test fun `fill is done over active in check-in order`() {
    val d = LocalDate.of(2026, 12, 1)
    val a = goal("a", checks = mapOf(d to 200L)); val b = goal("b", checks = mapOf(d to 100L)); val c = goal("c")
    val fill = GoalDays.dayFill(d, listOf(a, b, c), d)!!
    assertEquals(3, fill.active); assertEquals(listOf(GoalPalette.colorOf(b, 1), GoalPalette.colorOf(a, 0)), fill.colors)
    assertEquals(2f / 3f, fill.fraction, 1e-6f)
}
@Test fun `fill tracks goals added today`() { /* 2 of 4 then add a 5th active goal → active 5, done 2, fraction .4 */ }
@Test fun `archived goals count on past days only`() { /* archived goal checked yesterday counts yesterday; not active today; end=yesterday not active today; start=tomorrow not active today */ }
@Test fun `undo removes one layer and keeps order`() { /* three checked in order a,b,c; uncheck b → colors [a,c] */ }
@Test fun `future and goal-less days have no fill`() { /* tomorrow → null; date before any start → null */ }
@Test fun `showedUp counts days with at least one done`() { /* 21-day window with known pattern → expected pair */ }
// VesselCopyTest: one assertEquals per table row above, plus emptyState and showedUp strings.
```

- [ ] **Step 2: Run the tests and confirm they fail**

Run: `./gradlew testDebugUnitTest --tests 'com.omnidot.goals.*'`
Expected: compile errors for `DayFill`, `dayFill`, `VesselCopy`.

- [ ] **Step 3: Implement** `dayFill`, `showedUp` and `VesselCopy` as specified.
- Change `GoalsMatrix.build`'s detail to `VesselCopy.showedUp(...)` computed over the matrix's past cells. Update its existing test expectation.
- Keep `DayState` and `currentStreak`: `MorningGreeting`, `AlarmActivity` and `AndroidOmniApi` still use them.

- [ ] **Step 4: Run the tests and confirm they pass**

Run: `./gradlew testDebugUnitTest`
Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git commit -am "feat(goals): day fill, showing-up count and vessel copy"
```

---

### Task 3: Vessel core: outlines and area table (Circle and Profile)

**Files:**
- Create: `app/src/main/java/com/omnidot/vessel/VesselShape.kt` (contains `VesselShape` and `ProfileVariant`)
- Create: `app/src/main/java/com/omnidot/vessel/VesselOutline.kt` (contains `PathCmd`, `VesselOutline` and `flatten`)
- Create: `app/src/main/java/com/omnidot/vessel/VesselOutlines.kt` (shape → outline)
- Create: `app/src/main/java/com/omnidot/vessel/AreaTable.kt`
- Test: `app/src/test/java/com/omnidot/vessel/VesselOutlinesTest.kt`, `app/src/test/java/com/omnidot/vessel/AreaTableTest.kt`

**Interfaces:**
- Produces:
  - `enum class VesselShape(val label: String) { CIRCLE("Circle"), PROFILE("Profile"), HEART("Heart"), SUNRISE("Sunrise"), HANDS("Hands"), FOOTSTEPS("Footsteps"), SEATED("Seated figure"); companion fun fromStored(value: String?): VesselShape /* default CIRCLE */ }`
  - `enum class ProfileVariant(val label: String) { MALE("Male"), FEMALE("Female"), NEUTRAL("Neutral"); companion fun fromStored(value: String?): ProfileVariant /* default NEUTRAL */ }`
  - `sealed interface PathCmd { data class Move(x,y); data class Line(x,y); data class Cubic(x1,y1,x2,y2,x,y); data object Close }`, with all coordinates as `Float` in a unit box where (0,0) is top-left and (1,1) is bottom-right. The outline is scaled to fit the box, keeping its aspect ratio, and centred.
  - `data class VesselOutline(val body: List<PathCmd>, val aspect: Float, val details: List<List<PathCmd>> = emptyList())`. `aspect` is width / height of the drawn shape. `details` holds open strokes drawn only at large sizes (the ear line, for example).
  - `fun VesselOutline.polygon(stepsPerCurve: Int = 12): List<List<Pair<Float, Float>>>` returns one polygon per subpath.
  - `object VesselOutlines { fun of(shape: VesselShape, variant: ProfileVariant = ProfileVariant.NEUTRAL): VesselOutline }`. In this task only CIRCLE and PROFILE are real; the other shapes return the CIRCLE outline until Task 9.
  - `class AreaTable(outline: VesselOutline, rows: Int = 256) { fun levelY(fraction: Float): Float; fun boundaries(layers: Int, of: Int): List<Float> }`. `levelY(0)` is the bottom of the shape and `levelY(1)` is the top, both in unit-box y. `boundaries(k, n)` returns the k+1 y values from the bottom up for k layers out of n, so `boundaries(k,n)[i] == levelY(i / n.toFloat())`.

Profile outlines:
- **MALE** is the path from `profile-v1.html` (the `PROFILE` constant, a 200×240 box, x 44..210, y 18..232), normalised to the unit box.
- **FEMALE** keeps the same face line, with a longer back of hair falling to the nape and a softer, rounder chin and brow.
- **NEUTRAL** keeps the same face line with a smooth, short, rounded crown and no quiff.
- All three face right and include an ear detail stroke.

- [ ] **Step 1: Write the failing tests**

```kotlin
@Test fun `every shape outline fits the unit box and is closed`() {
    for (s in VesselShape.entries) for (v in ProfileVariant.entries) {
        val poly = VesselOutlines.of(s, v).polygon().flatten()
        assertTrue(poly.all { (x, y) -> x in -1e-3f..1.001f && y in -1e-3f..1.001f })
    }
}
@Test fun `circle half full is at the middle`() {
    assertEquals(.5f, AreaTable(VesselOutlines.of(VesselShape.CIRCLE)).levelY(.5f), .01f)
}
@Test fun `level is monotonic from bottom to top`() {
    val t = AreaTable(VesselOutlines.of(VesselShape.PROFILE, ProfileVariant.MALE))
    val ys = (0..20).map { t.levelY(it / 20f) }
    assertTrue(ys.zipWithNext().all { (a, b) -> b <= a })
    assertTrue(ys.first() > .95f && ys.last() < .05f)
}
@Test fun `twelve layers have increasing boundaries`() {
    val b = AreaTable(VesselOutlines.of(VesselShape.PROFILE)).boundaries(12, 12)
    assertTrue(b.zipWithNext().all { (lower, upper) -> upper < lower })
}
@Test fun `fromStored falls back to defaults`() {
    assertEquals(VesselShape.CIRCLE, VesselShape.fromStored("nope"))
    assertEquals(ProfileVariant.NEUTRAL, ProfileVariant.fromStored(null))
}
```

- [ ] **Step 2: Run the tests and confirm they fail**

Run: `./gradlew testDebugUnitTest --tests 'com.omnidot.vessel.*'`
Expected: compile errors.

- [ ] **Step 3: Implement.** `AreaTable` scanlines the flattened polygons: for each of `rows` horizontal lines, sum the inside widths using the even-odd rule. It then builds a cumulative area from the bottom and inverts it, interpolating linearly between rows.

- [ ] **Step 4: Run the tests and confirm they pass**

Run: `./gradlew testDebugUnitTest --tests 'com.omnidot.vessel.*'`
Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git add app/src/main/java/com/omnidot/vessel app/src/test/java/com/omnidot/vessel
git commit -m "feat(vessel): shape outlines and area-based fill levels"
```

---

### Task 4: Vessel painter (Canvas) and Compose vessel

**Files:**
- Create: `app/src/main/java/com/omnidot/vessel/VesselPainter.kt`
- Create: `app/src/main/java/com/omnidot/vessel/VesselMotion.kt` (pure animation state)
- Create: `app/src/main/java/com/omnidot/ui/vessel/DayVessel.kt` (Compose)
- Test: `app/src/test/java/com/omnidot/vessel/VesselMotionTest.kt`

**Interfaces:**
- Consumes: `VesselOutline`, `AreaTable` (Task 3); `DayFill` (Task 2).
- Produces:
  - `data class VesselStyle(val outline: Int = 0x73F1ECE6, val empty: Int = 0x14F1ECE6, val todayMarker: Int = 0xFFF1ECE6.toInt(), val detailed: Boolean)`. `detailed` adds the surface line, the details strokes and the highlights. Use it when the box is wider than 48 dp.
  - `data class VesselFrame(val level: Float, val wavePhase: Float = 0f, val waveAmp: Float = 0f, val glow: Float = 0f, val pour: Pour? = null, val bubbles: List<Bubble> = emptyList())`, where `Pour(color: Int, progress: Float)` and `Bubble(x: Float, y: Float, r: Float)` are in unit-box coordinates.
  - `class VesselPainter(shape: VesselShape, variant: ProfileVariant)`. It caches the outline, the `android.graphics.Path` and the `AreaTable`. Its method is `fun draw(canvas: Canvas, box: RectF, colors: List<Int>, active: Int, frame: VesselFrame, style: VesselStyle, today: Boolean = false)`.
  - `fun VesselPainter.bitmap(widthPx: Int, heightPx: Int, fill: DayFill?, style: VesselStyle): Bitmap` draws a still image with `frame.level = fill?.fraction ?: 0f` and `glow = 1f` when full.
  - `class VesselMotion(var level: Float)` with `fun target(fraction: Float, pouring: Int?)` and `fun step(dtSeconds: Float, reducedMotion: Boolean): VesselFrame`:
    - The level eases toward the target with a time constant of 0.35 s.
    - Wave amplitude rests at 0.006 of the box height and jumps to 0.03 on a pour, decaying by half every 0.6 s.
    - A pour lasts 0.8 s, and the level only starts rising after 0.25 s of it.
    - Glow eases toward 1 when the level is above 0.98 of a full target.
    - With `reducedMotion`, the level equals the target, the amplitude is 0 and there is no pour.
  - `@Composable fun DayVessel(fill: DayFill?, shape: VesselShape, variant: ProfileVariant, modifier: Modifier, animated: Boolean = true)` runs `VesselMotion` with `withFrameNanos` and draws through `drawIntoCanvas { painter.draw(it.nativeCanvas, …) }`. A new colour at the end of `fill.colors` triggers a pour in that colour.

Drawing rules (match `profile-v1.html`):
- Clip to the body path and fill it with `style.empty`.
- Draw layer i as a solid band between `boundaries[i]` and `boundaries[i+1]`. The top band's upper edge is a sine wave: `y + sin(x·k + phase)·amp + 0.4·sin(x·1.8k − 1.3·phase)·amp`.
- Add a soft vertical shading gradient over the liquid, then stroke the outline with `style.outline`.
- When `glow > 0`, draw a warm halo (`#FFD9A8`) behind the shape, with a blur radius of 0.12 × the box's height × glow.
- When `today`, draw a small dot under the box.
- Never use red.

- [ ] **Step 1: Write the failing tests** (`VesselMotionTest`)

```kotlin
@Test fun `reduced motion jumps to target with no waves`() {
    val m = VesselMotion(0f); m.target(.5f, pouring = 0xFF00FF00.toInt())
    val f = m.step(.016f, reducedMotion = true)
    assertEquals(.5f, f.level, 1e-6f); assertEquals(0f, f.waveAmp); assertNull(f.pour)
}
@Test fun `pour delays the rise then settles near target`() {
    val m = VesselMotion(0f); m.target(.5f, pouring = 1)
    assertEquals(0f, m.step(.2f, false).level, 1e-3f)
    repeat(200) { m.step(.016f, false) }
    assertEquals(.5f, m.step(.016f, false).level, .01f)
}
@Test fun `glow rises only when full`() { /* target 1f → after 3s glow > .9; target .75f → glow stays < .05 */ }
```

- [ ] **Step 2: Run the tests and confirm they fail**

Run: `./gradlew testDebugUnitTest --tests 'com.omnidot.vessel.VesselMotionTest'`
Expected: compile errors.

- [ ] **Step 3: Implement** `VesselMotion`, `VesselPainter` and `DayVessel` as specified.

- [ ] **Step 4: Verify**

Run: `./gradlew testDebugUnitTest assembleDebug`
Expected: PASS and BUILD SUCCESSFUL.

- [ ] **Step 5: Commit**

```bash
git add app/src/main/java/com/omnidot/vessel app/src/main/java/com/omnidot/ui/vessel app/src/test/java/com/omnidot/vessel
git commit -m "feat(vessel): canvas painter and animated Compose vessel"
```

---

### Task 5: Shape setting and picker

**Files:**
- Modify: `app/src/main/java/com/omnidot/data/PreferencesManager.kt`
- Modify: `app/src/main/java/com/omnidot/ui/goals/GoalsViewModel.kt`
- Modify: `app/src/main/java/com/omnidot/ui/goals/LockscreenSection.kt`

**Interfaces:**
- Consumes: `VesselShape`, `ProfileVariant` (Task 3); `DayVessel` (Task 4).
- Produces:
  - `OmniDotPreferences.vesselShape: VesselShape = CIRCLE` and `OmniDotPreferences.profileVariant: ProfileVariant = NEUTRAL`, stored under the keys `vessel_shape` and `profile_variant`.
  - `PreferencesManager.setVesselShape(shape: VesselShape)` and `PreferencesManager.setProfileVariant(variant: ProfileVariant)`.
  - `GoalsViewModel.setVesselShape(...)` and `GoalsViewModel.setProfileVariant(...)`. These use the existing `edit {}` and then refresh the wallpaper and the widget (the widget hook arrives in Task 8; leave a call to `refresh()`).

- [ ] **Step 1: Implement**
- Add a "Day shape" picker at the top of `LockscreenSection`: a horizontal row of 7 tappable 48 dp `DayVessel`s, each shown half full with two palette colours, and the selected one outlined.
- When Profile is selected, show a 3-option segmented button for Male, Female and Neutral.
- `DotShape` and its controls stay exactly as they are for the time presets.

- [ ] **Step 2: Verify**

Run: `./gradlew testDebugUnitTest assembleDebug`
Expected: PASS and BUILD SUCCESSFUL. Manual check: install the debug APK, pick each shape and variant, and confirm the choice survives an app restart.

- [ ] **Step 3: Commit**

```bash
git commit -am "feat(goals): choose the day shape"
```

---

### Task 6: In-app Today, one-tap rows, edit button, goal colour

**Files:**
- Modify: `app/src/main/java/com/omnidot/ui/goals/GoalsScreen.kt`
- Modify: `app/src/main/java/com/omnidot/ui/goals/GoalEditorSheet.kt`
- Modify: `app/src/main/java/com/omnidot/ui/goals/GoalDetailSheet.kt`
- Modify: `app/src/main/java/com/omnidot/ui/goals/GoalsViewModel.kt`

**Interfaces:**
- Consumes: `GoalDays.dayFill`, `VesselCopy` (Task 2); `DayVessel` (Task 4); `prefs.vesselShape`, `prefs.profileVariant` (Task 5); `GoalPalette` (Task 1).
- Produces: `GoalsViewModel.toggle(goalId, date)`, unchanged in signature. It now passes `at = System.currentTimeMillis()`.

- [ ] **Step 1: Implement**

**Today section:**
- When there are goals today, put a 240 dp-high `DayVessel` above the Today rows, with `VesselCopy.count` (title style) and `VesselCopy.line` (body style) beneath it.
- `TodayRow` becomes the whole row:
  - Tap toggles today's check-in.
  - Long-press opens the editor (`combinedClickable`).
  - A leading dot in the goal's colour is filled when done.
  - A trailing pencil `IconButton` (`Icons.Rounded.Edit`, contentDescription "Edit ${goal.title}") opens the editor.
  - Remove the Mark done and Done buttons.

**All goals:**
- `GoalRow` keeps tap → detail sheet, and gains the same pencil button.
- Its secondary text drops the streak: it becomes "$done of $elapsed days".

**Detail sheet:**
- The header text drops "🔥 … in a row".
- Checked calendar days use the goal's colour instead of the tier colour.

**Goal editor:**
- Add a "Colour" row of the 8 palette swatches.
- A new goal preselects `GoalPalette.nextFree(goals)`. An existing goal preselects `colorOf`.
- Saving stores the choice in `color`.
- `GoalsScreen` passes the current goals into the editor.

- [ ] **Step 2: Verify**

Run: `./gradlew testDebugUnitTest assembleDebug`
Expected: PASS and BUILD SUCCESSFUL.

Manual check on a device:
- With 4 goals, tapping rows pours layers in tap order.
- Tapping a row again drains its layer.
- Filling all four glows.
- Long-press and the pencil both open the editor.
- With system animations off, the fill changes instantly.
- With the lock screen applied, lock the phone after each check-in and after undoing one. Today's
  shape on the lock screen shows the new fill and colours straight away, with no need to press Apply.

- [ ] **Step 3: Commit**

```bash
git commit -am "feat(goals): today vessel, one-tap check-in, edit button, goal colours"
```

---

### Task 7: Lock screen draws vessels

**Files:**
- Modify: `app/src/main/java/com/omnidot/core/AdaptiveMatrixEngine.kt` (`drawGoals`, new `todayVesselBox`)
- Test: `app/src/test/java/com/omnidot/core/AdaptiveMatrixEngineTest.kt`

**Interfaces:**
- Consumes: `VesselPainter`, `VesselStyle` (Task 4); `GoalDays.dayFill`, `VesselCopy` (Task 2); `settings.vesselShape`, `settings.profileVariant` (Task 5).
- Produces: `internal fun todayVesselBox(width: Int, height: Int, grid: GridGeometry, rows: Int, period: LockPeriod): Box?`, with `data class Box(val left: Float, val top: Float, val right: Float, val bottom: Float)`. It returns `null` for `THIS_YEAR`. Otherwise it returns a box under the grid, 0.11 × width wide, left-aligned with the grid, and fully on screen.

- [ ] **Step 1: Write the failing tests**

```kotlin
@Test fun `today vessel sits under the grid on screen for month and 12 weeks`() {
    for (period in listOf(LockPeriod.THIS_MONTH, LockPeriod.LAST_12_WEEKS)) {
        val (g, rows) = /* geometry for 1080x2400 with that period */
        val box = engine.todayVesselBox(1080, 2400, g, rows, period)!!
        assertTrue(box.top > g.top + rows * (g.cell + g.gap) - g.gap)
        assertTrue(box.bottom <= 2400f && box.left >= 0f && box.right <= 1080f)
    }
}
@Test fun `no today vessel for this year`() { assertNull(engine.todayVesselBox(1080, 2400, g, 18, LockPeriod.THIS_YEAR)) }
```

- [ ] **Step 2: Run the tests and confirm they fail**

Run: `./gradlew testDebugUnitTest --tests 'com.omnidot.core.AdaptiveMatrixEngineTest'`
Expected: compile error for `todayVesselBox`.

- [ ] **Step 3: Implement**

In `drawGoals`, for each date cell:
- If `dayFill` isn't null, draw a vessel with its colours, with `detailed = false` and `today = date == today`.
- If it's null and the date is not in the future, draw the empty outline.
- Draw future cells exactly as today (a small `INACTIVE` dot).

Remove `drawTierShape` and the tier colour constants if they're unused.

When `todayVesselBox` isn't null:
- Draw today's vessel there with `detailed = true`.
- To its right, draw `VesselCopy.count`, and under it `VesselCopy.line`, in the existing detail paint.

The title and detail lines above the grid stay as they are (the detail now reads the showing-up text from Task 2).

- [ ] **Step 4: Verify**

Run: `./gradlew testDebugUnitTest assembleDebug`
Expected: PASS and BUILD SUCCESSFUL. Manual check: apply the lock screen in each period with Circle and Profile. Small shapes stay crisp, and the today vessel and copy don't overlap the grid.

- [ ] **Step 5: Commit**

```bash
git commit -am "feat(lockscreen): goal days drawn as filling vessels"
```

---

### Task 8: Home-screen widget (Glance)

**Files:**
- Modify: `gradle/libs.versions.toml` (`glance = "1.1.1"`, library `androidx-glance-appwidget`)
- Modify: `app/build.gradle.kts`
- Create: `app/src/main/java/com/omnidot/widget/WidgetModel.kt` (pure)
- Create: `app/src/main/java/com/omnidot/widget/DayVesselWidget.kt` (`GlanceAppWidget`, `DayVesselWidgetReceiver`, `ToggleGoalAction`)
- Create: `app/src/main/java/com/omnidot/widget/WidgetRefresher.kt`
- Create: `app/src/main/res/xml/day_vessel_widget_info.xml`
- Modify: `app/src/main/AndroidManifest.xml`, `app/src/main/res/values/strings.xml`
- Modify: `app/src/main/java/com/omnidot/ui/goals/GoalsViewModel.kt` (`refresh()`), `app/src/main/java/com/omnidot/goals/reminder/CheckInReceiver.kt`, `app/src/main/java/com/omnidot/core/MatrixSyncWorker.kt`
- Test: `app/src/test/java/com/omnidot/widget/WidgetModelTest.kt`

**Interfaces:**
- Consumes: `dayFill`, `VesselCopy` (Task 2); `VesselPainter.bitmap` (Task 4); prefs shape (Task 5).
- Produces:
  - `data class WidgetGoal(val id: String, val label: String, val color: Int, val done: Boolean)`.
  - `data class WidgetModel(val fill: DayFill?, val title: String, val line: String, val goals: List<WidgetGoal>)`.
  - `WidgetModel.from(goals: List<Goal>, today: LocalDate): WidgetModel`. `label` is the goal's title, cut at 14 characters with "…". With no active goal: `fill = null`, `title = VesselCopy.emptyState(goals.any { !it.archived })`, `line = ""` and `goals` is empty.
  - `object WidgetRefresher { suspend fun refresh(context: Context) }` calls `DayVesselWidget().updateAll(context)` and swallows exceptions.

Behaviour:
- **Responsive sizes:** small is 110×110 dp (vessel bitmap and count, tap opens `MainActivity` on the Goals tab). Large is 250×110 dp and up (vessel bitmap, title, line, and a wrapping row of goal chips).
- **Chip tap:** runs `ToggleGoalAction` with the goal id. It toggles today through `GoalRepository`, then calls `WallpaperRefresher.refreshIfEnabled` and `WidgetRefresher.refresh`.
- **Image:** the vessel bitmap is rendered at 2× the dp size by `VesselPainter.bitmap` with `detailed = true`.
- **Updates:** `updatePeriodMillis="0"`, so there is no polling.
- **Refresh hooks:**
  - `GoalsViewModel.refresh()` (after every change).
  - `CheckInReceiver` after a notification check-in.
  - `MatrixSyncWorker.doWork()`: call `WidgetRefresher.refresh` **before** the `automaticUpdates` check, so the widget rolls over at midnight even with lock updates off.
  - `DayVesselWidgetReceiver.onEnabled` calls `MatrixSyncWorker.scheduleNext(context)`.

- [ ] **Step 1: Write the failing tests**

```kotlin
@Test fun `model lists today's active goals with done state`() { /* 3 active, 1 done → fill.done 1, goals.size 3, goals[0].done */ }
@Test fun `no goals shows add a goal`() { val m = WidgetModel.from(emptyList(), today); assertNull(m.fill); assertEquals("Add a goal", m.title) }
@Test fun `goals but none today shows nothing planned`() { /* only a goal starting tomorrow → "Nothing planned today" */ }
@Test fun `new day starts empty`() { /* goal checked yesterday only → today fill.done 0, line "A fresh start. Tap a goal when it's done" */ }
@Test fun `long titles are shortened`() { /* "Drink 2 litres of water" → "Drink 2 litres…" (14 chars + …) */ }
```

- [ ] **Step 2: Run the tests and confirm they fail**

Run: `./gradlew testDebugUnitTest --tests 'com.omnidot.widget.*'`
Expected: compile errors.

- [ ] **Step 3: Implement** the dependency, the model, the widget, the action, the receiver, the manifest entry (`<receiver android:name=".widget.DayVesselWidgetReceiver" android:exported="true">` with the `APPWIDGET_UPDATE` intent filter and meta-data), the widget info XML (with `previewLayout` or a `description` string) and the refresh hooks.

- [ ] **Step 4: Verify**

Run: `./gradlew testDebugUnitTest assembleDebug`
Expected: PASS and BUILD SUCCESSFUL.

Manual check on a device:
- Add both widget sizes.
- Tapping chips toggles goals, and the app and the lock screen both reflect the change. Lock the
  phone right after tapping a chip; the lock screen must already show the new fill.
- Checking in from the app updates the widget.
- The widget shows the empty states correctly.

- [ ] **Step 5: Commit**

```bash
git add gradle/libs.versions.toml app/build.gradle.kts app/src/main app/src/test/java/com/omnidot/widget
git commit -m "feat(widget): day vessel home-screen widget with one-tap check-in"
```

---

### Task 9: Progress view (Day, Week, Month)

**Files:**
- Create: `app/src/main/java/com/omnidot/goals/ProgressRange.kt`
- Create: `app/src/main/java/com/omnidot/ui/goals/ProgressCard.kt`
- Modify: `app/src/main/java/com/omnidot/ui/goals/GoalsScreen.kt`
- Test: `app/src/test/java/com/omnidot/goals/ProgressRangeTest.kt`

**Interfaces:**
- Consumes: `dayFill`, `showedUp`, `VesselCopy` (Task 2); `DayVessel` (Task 4).
- Produces:
  - `enum class ProgressView { DAY, WEEK, MONTH }`.
  - `object ProgressRange { fun week(today: LocalDate): List<LocalDate>; fun month(today: LocalDate): List<LocalDate?> }`. `week` is Monday..Sunday of today's week. `month` starts with `null` padding up to Monday, then lists every day of today's month.

Placement (the builder's call, settled here): the Today vessel from Task 6 becomes the DAY tab of a `ProgressCard` at the top of the Goals screen.
- **Tabs:** a segmented button with Day, Week and Month.
- **Header:** `VesselCopy.showedUp(...)` over 21 days.
- **Day tab:** the Task 6 hero vessel, the count and the line.
- **Week tab:** 7 vessels of 40 dp in a row, with the day letter and "d/N" under each.
- **Month tab:** a 7-column grid of 28 dp vessels.
- **Future days:** a faint dot.
- **Days with no goal:** nothing.

- [ ] **Step 1: Write the failing tests**

```kotlin
@Test fun `week runs monday to sunday`() {
    val w = ProgressRange.week(LocalDate.of(2026, 12, 1)) // Tuesday
    assertEquals(LocalDate.of(2026, 11, 30), w.first()); assertEquals(LocalDate.of(2026, 12, 6), w.last()); assertEquals(7, w.size)
}
@Test fun `month pads to monday`() {
    val m = ProgressRange.month(LocalDate.of(2026, 12, 1))
    assertNull(m[0]); assertEquals(LocalDate.of(2026, 12, 1), m[1]); assertEquals(1 + 31, m.size)
}
```

- [ ] **Step 2: Run the tests and confirm they fail**

Run: `./gradlew testDebugUnitTest --tests 'com.omnidot.goals.ProgressRangeTest'`
Expected: compile error.

- [ ] **Step 3: Implement** `ProgressRange`, then `ProgressCard`. Wire the card into `GoalsScreen`, replacing the stand-alone hero from Task 6.

- [ ] **Step 4: Verify**

Run: `./gradlew testDebugUnitTest assembleDebug`
Expected: PASS and BUILD SUCCESSFUL. Manual check: switch between the tabs, and confirm that a check-in updates every view.

- [ ] **Step 5: Commit**

```bash
git commit -am "feat(goals): day, week and month progress view"
```

---

### Task 10: Remaining shapes

**Files:**
- Modify: `app/src/main/java/com/omnidot/vessel/VesselOutlines.kt`
- Test: `app/src/test/java/com/omnidot/vessel/VesselOutlinesTest.kt`

**Interfaces:**
- Consumes and produces: `VesselOutlines.of` (Task 3), now real for every `VesselShape`.

Port each outline from its mockup in `docs/superpowers/specs/2026-12-01-day-vessel-mockups/`:
- **HEART** (`heart.html`): the slightly organic heart.
- **SUNRISE** (`sunrise.html`): the disc body. Horizon line and rays go in `details`; the painter draws the rays only when `glow > 0`.
- **HANDS** (`hands.html`): the cupped palms form the body. Fingers and thumbs go in `details`.
- **FOOTSTEPS** (`footsteps.html`): the sole and five toe ovals, as separate subpaths of the body. The area table includes the toes, so they fill last.
- **SEATED** (`silhouette.html`): the seated figure. Arms go in `details`.

Each must read as its shape at 24 px.

- [ ] **Step 1: Write the failing test**

```kotlin
@Test fun `every shape has its own outline`() {
    val circle = VesselOutlines.of(VesselShape.CIRCLE).body
    for (s in VesselShape.entries - VesselShape.CIRCLE) assertNotEquals(circle, VesselOutlines.of(s).body)
}
@Test fun `every shape fills from bottom to top`() {
    for (s in VesselShape.entries) { val t = AreaTable(VesselOutlines.of(s)); assertTrue(t.levelY(0f) > t.levelY(.5f) && t.levelY(.5f) > t.levelY(1f)) }
}
```

- [ ] **Step 2: Run the tests and confirm they fail**

Run: `./gradlew testDebugUnitTest --tests 'com.omnidot.vessel.*'`
Expected: FAIL on `every shape has its own outline`.

- [ ] **Step 3: Implement** the five outlines.

- [ ] **Step 4: Verify**

Run: `./gradlew testDebugUnitTest assembleDebug`
Expected: PASS and BUILD SUCCESSFUL. Manual check: pick each shape and view it in the app, on the lock screen and in the widget.

- [ ] **Step 5: Commit**

```bash
git commit -am "feat(vessel): heart, sunrise, hands, footsteps and seated shapes"
```
