# Day vessel: filling shapes, widget, dashboard, easy editing

Date: 2026-12-01
Status: draft for approval (builder check done; calls marked "My call" settle its questions)

## Why

The user's own words about what goes wrong with goals today:

1. "I forget my goals."
2. "I quit after missing a day."
3. "The UI gets annoying after a while": the same screen every day and too many taps.

They want OmniDot to be motivating, to feel human, and to look good. The answer we arrived at is a
**day vessel**: each day is one shape that fills with coloured liquid as goals get done. You see it
where your eyes already go (the lock screen and a home-screen widget), a part-full day still looks
like showing up, and finishing a goal takes one tap.

## What the user asked for (original list)

1. A home-screen widget that shows goal status.
2. Status can be full or partial for a day.
3. It should look like liquid filling, in the colours we define, and explain itself at a glance.
4. A visible goal edit button.
5. An in-app dashboard: day, week and month views.

## Decisions made in the conversation

- **Fill = share of today's goals done.** Any number of goals; every goal counts the same
  (4 goals, 2 done = half full). Goal size (small/medium/big) does **not** change how much it fills.
- **Each goal pours its own colour** as a separate layer, in the order the goals were completed,
  so you can see which goals were done. Layers stay sharp (not blended).
- **The shape is the user's choice.** Options: Circle (plain), Profile (side-view head, with male,
  female and neutral outlines), Heart, Sunrise, Hands, Footsteps, Seated figure. Reference mockups are in
  [2026-12-01-day-vessel-mockups/](2026-12-01-day-vessel-mockups/) (`profile-v1.html` is the one the
  user drove; the user's reference for the profile is a classic black side-profile of a head and neck).
- **Outside the app everything is still.** The lock screen is a static image redrawn on check-in and
  at midnight. The widget is a light still picture plus tap buttons, redrawn only when something
  changes. No animation, no background polling.
- **Inside the app the shape animates:** the colour pours in, the surface sloshes, bubbles rise, and a
  full day gets a small celebration (glow).
- **Approach A (chosen):** one shared drawing engine draws any shape at any fill level with any
  colours. The lock screen, the widget and the app all use it.
- **Widget built with Jetpack Glance.**

## Approaches considered

| | Approach | Trade-off | Verdict |
|---|---|---|---|
| A | One shared drawing engine; each shape is an outline + fill rules | Shapes are drawn in code, so outlines need care | **Chosen**: one look everywhere, adding a shape = adding an outline |
| B | Separate drawing code per screen | Faster start, but 7 shapes × 3 places drift apart | Rejected |
| C | Pre-made image assets per shape | Easier art polish, but accurate liquid layers inside a fixed image are hard and the APK grows | Rejected |

Earlier visual directions the user rejected, so the builder doesn't revisit them: plain drinking
glasses ("cheap"), potions/alchemy with named brews ("not human enough").

## Goals

- One-tap check-in from the widget and from the app's Today list.
- Glanceable status on the lock screen and widget that reads correctly at about 24–30 px per day.
- A partial day reads as progress, never as failure. No red, no guilt copy.
- The user can choose the shape; Circle stays available.
- A dashboard with Day, Week and Month views.
- Goal editing reachable in one obvious step.

## Non-goals

- Weighting goals by tier.
- Sub-tasks or checklists inside a goal (asked and ruled out: "n things" meant any number of goals).
- Social features, sharing, accounts or sync.
- Animated lock screen or animated widget.
- Potion names or other collection mechanics.

## Anti-goals (would be a failure even if it works)

- A missed day that looks like a broken streak or a red mark: that is exactly what makes the user quit.
- A widget that wakes the phone on a timer or noticeably costs battery.
- Shapes that look like clip-art or stock icons.

## Design

### 1. Day progress model

- Today's fill = `done / active`, where `active` is the number of goals active on that date
  (`Goal.activeOn`) and `done` is how many of those have a check-in on that date.
- Layer order = the order goals were checked in that day. Storage today only records the date of a
  check-in, not the time. **Builder's call:** add check-in order (for example a per-day ordered list
  or a timestamp) in `GoalCodec`, staying backward-compatible with existing data; when order is
  unknown (old data), fall back to the goal list order.
- `DayState` gains a fill fraction and ordered colours; the "biggest tier wins" rule is replaced.
- **My call on history:** when filling past days, archived goals still count, using their start and end
  dates, so archiving a goal doesn't rewrite your past. A deleted goal disappears from history; that's
  what delete means. Today and future days ignore archived goals, as they do now. This needs no new
  stored structure.

### 2. Goal colour

- Each goal gets its own colour (new field on `Goal`, persisted by `GoalCodec`, with a default chosen
  from a palette that avoids neighbours clashing). The mockups use
  green `#6ED48A`, blue `#5FA8F0`, amber `#F2B84B` and violet `#B58CF0`; the palette needs more entries
  for more goals.
- The goal editor gets a colour picker (palette swatches).
- **My call:** keep the tier (small/medium/big) as a label and emoji default only. It no longer drives
  colour or fill. The user can overrule this.

### 3. Shared vessel engine

- Pure-Kotlin core: input = shape outline, fill fraction, ordered layer colours, plus a "today" marker
  and a "full" flag. Output is drawn on an `android.graphics.Canvas`, so the lock screen and widget
  bitmaps use it directly and Compose uses it via `drawIntoCanvas`.
- **Fill by area, not height:** each goal fills an equal share of the shape's *area* (the mockups do
  this with a per-row area table), so half full looks half full in irregular shapes.
- Animation inputs (wave phase, slosh energy, bubbles, glow amount) are optional and only used in the app.
- At small sizes, drop fine detail (wave line, bubbles, inner highlights) so the shape stays crisp.
- Shapes: Circle, Profile (male, female and neutral outlines), Heart, Sunrise, Hands, Footsteps,
  Seated figure. Each shape is one outline path plus optional decoration (rays for a full sun,
  ear line on the profile, toes on footsteps).
- **My call: the shape is a new, separate setting** (for example `VesselShape`). It's shared by the
  lock screen, the widget and the app, and lives in the Goals screen's lock screen section next to the
  preset picker. Profile is one entry with a male, female or neutral sub-option. New default: Circle.
  The existing `DotShape` setting stays as it is and only affects Year in dots and Life in weeks.

### 4. Lock screen

- The Goals preset in `AdaptiveMatrixEngine.drawGoals` draws each day with the vessel engine instead
  of tier shapes. The existing period options (This month, Last 12 weeks, This year) stay. **My call:** no
  new layout settings for the Goals preset in this work. It keeps its current fixed spacing and
  ignores the spacing, height, label and colour controls, as it does today.
- **My call, following the `profile-v1.html` mockup:** for This month and Last 12 weeks, draw a larger
  vessel for today below the grid, with its count and one line of copy. For This year there isn't room,
  so draw only the grid with a today marker and the count line.
- Days with nothing done draw as an empty outline (dim, neutral, never red). Future days stay as today.
- Today is marked (ring or dot).
- The detail line under the grid changes to plain progress copy, for example "Today 2 of 4".
- Still image, redrawn on check-in and at midnight (existing `WallpaperRefresher` and `MatrixSyncWorker`).

### 5. Home-screen widget (Glance)

- **Large size:** today's vessel as a still image, the count ("2 of 4 today"), a short line of
  encouraging copy, and one button per active goal. Tapping a button toggles that goal for today.
- **Small size:** today's vessel and the count; tap opens the app.
- Any number of goals: the list scrolls or wraps within the widget.
- **My call on no goals today:** whether there are no goals at all or none is active today, show no
  vessel, only "Add a goal" (with no goals) or "Nothing planned today" (none active). Tapping opens the app.
  An empty vessel here would read as failure.
- Updates are pushed: on every check-in (from the app, widget or notification), at midnight, and when goals
  change. No periodic polling.
- Checking in from the widget also refreshes the lock screen, the same way checking in from the app does.

### 6. In-app Today

- Today's vessel is large at the top of the Goals screen, above the goal list.
- **My call on rows:** the screen keeps its two lists.
  - *Today* rows check in on one tap.
  - *All goals* rows still open `GoalDetailSheet` on tap, for past days, archive and delete.
- Tapping a Today row checks it in with one tap: the colour pours in, the surface sloshes, and the
  level rises. Tapping again undoes it and the layer drains.
- Full day: glow and a short celebration, then calm.
- Respect the system's reduced-motion setting: no waves, no pour animation, instant fill.

### 7. Dashboard

- A Progress view with Day, Week and Month tabs.
  - **Day:** today's vessel large, with the goal list.
  - **Week:** 7 vessels in a row, with each day's count.
  - **Month:** a calendar grid of small vessels.
- Lead with a forgiving number, for example "18 of the last 21 days you showed up" (any day with
  at least one goal done counts), instead of a streak.
- **Builder's call:** where the Progress view lives (a section at the top of the Goals tab, or its own
  tab in `AppTab`).

### 8. Edit button

- Every goal row, in both lists, gets a visible edit (pencil) button that opens the existing `GoalEditorSheet`.
- Long-press on a Today row also opens the editor. A tap there checks the goal in, so the long-press
  gives a second way to edit.

### 9. Motivation changes (agreed in conversation)

- Streak is no longer the headline anywhere; replace "🔥 n in a row" with the forgiving count above.
- Copy is warm and short at every fill level ("Halfway full. You showed up", "One more and you are full").
- The 9 pm check-in reminder fires only if today isn't full. This already works:
  `ReminderSchedule.pendingToday` skips the reminder once every goal is done.

## Constraints

- Android, Kotlin, Jetpack Compose, minSdk 26, targetSdk 35. Local-first: nothing leaves the device.
- New dependency: Jetpack Glance (`androidx.glance:glance-appwidget`).
- Existing stored goal data must keep loading (`GoalCodec` is forgiving today; keep it that way).
- `./gradlew testDebugUnitTest assembleDebug` must pass.

## Left to the builder

- Exact outline paths for each shape (match the quality of the mockups; the profile should follow the
  user's reference image).
- Palette size and default colour assignment for new goals.
- How check-in order is stored.
- Dashboard placement.
- Glance layout details and the widget preview image.
- Delivery order. Suggested: day model + goal colour → vessel engine (Circle + Profile first) →
  in-app Today + edit button → lock screen → widget → dashboard → remaining shapes.
