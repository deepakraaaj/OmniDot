# Desktop Checklist and Wi-Fi Sync Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Put today's OmniDot checklist on the Linux and Windows desktop and keep it in step with the phone directly over Wi-Fi.

**Architecture:** A new Rust program in `desktop/` has its own goal store, a widget window and a goals window. Phone and computer each keep the time of every change and merge with the same newest-wins rules. The computer listens; the phone connects with a key from a QR code. JSON fixtures in `fixtures/` run in both test suites and hold the Kotlin and Rust copies together.

**Tech Stack:** Rust 1.94, eframe/egui 0.35.0 (glow, x11), serde_json, chrono, aes-gcm; Kotlin 2.0.21, WorkManager, Android Keystore, zxing-android-embedded; JUnit 4.

**Spec:** `docs/superpowers/specs/2026-12-25-desktop-checklist-and-wifi-sync-design.md`

## Global Constraints

- No paid service, no hosted server, no Google Play Services dependency.
- Installed Rust stays at 1.94: set `rust-version = "1.94"`, pin `eframe = "=0.35.0"`, commit `Cargo.lock`.
- Android: minSdk 26, targetSdk 35. The only new library is `com.journeyapps:zxing-android-embedded:4.3.0`.
- Android looks and behaves as now, apart from Settings > Computers. `goals_json` keeps its current format.
- No emoji in any UI text; vector icons. Sentence-case copy. Text drawn by the user is shown as typed.
- The desktop look is the spec's "Checklist window": its colours, one teal, bundled Inter with `FontTweak.coords` for weight, no day shape. Goal rules and order match the phone's `WidgetModel`.
- Smoothness, on release builds: late frames (over 25 ms at 60 Hz) at most 1% for ticks, scroll and drag; tick shown next frame; first frame under 2 s; idle under 1% of a core with no redraws; under 120 MB resident; 300 ms between devices with both apps open.
- Saving and network work never run on the window thread. Reduced-motion settings are respected.
- Measure on an otherwise quiet computer and record its load. Report misses with their numbers.
- Android checks use the owner's phone over adb with `releaseLocal`, never an emulator or debug build.
- Git: work on a new branch `desktop-sync`. No Claude or AI attribution in commits or PRs.
- Desktop tests: `cargo test --manifest-path desktop/Cargo.toml`. Android tests: `./gradlew testDebugUnitTest`.

## Review Focus

1. **A phone clock that is wrong or moves back**: a later untick on the same device must still win over its earlier tick (Task 6, `clock moved back still wins`).
2. **Midnight or sleep while the checklist is open**: a click just after midnight must tick the new day, never yesterday (Task 4, `click_after_midnight_uses_new_day`).
3. **The saved position is on a monitor that is now unplugged**: the widget must open on a visible screen (Task 4, `position_off_screen_is_pulled_back`).
4. **Power loss or a full disk during a save**: the previous goals must still load (Task 2, `interrupted_save_keeps_previous`).
5. **Connection dropped halfway through a message**: nothing is applied, and the next sync succeeds (Task 7, `truncated_frame_changes_nothing`).

## File Map

| Path | Responsibility |
|---|---|
| `desktop/src/goal.rs`, `days.rs`, `copy.rs` | Goal model and edits, day fill and streaks, palette, texts and widget model |
| `desktop/src/codec.rs`, `store.rs` | Goals JSON, atomic files, settings |
| `desktop/src/ui/{theme,icons,widget,goals,editor,settings}.rs` | Windows |
| `desktop/src/platform.rs` | Window layer, workspaces, single instance, start at login |
| `desktop/src/sync/{state,merge}.rs` | Change times and merge |
| `desktop/src/net/{frame,pairing,server}.rs` | Encryption, QR content, listener and discovery |
| `app/.../sync/{SyncMeta,SyncRecorder,SyncMerge,SyncCodec}.kt` | The same change times and merge |
| `app/.../sync/{Frames,PairCode,ComputerStore,SyncClient,SyncSession,SyncWorker}.kt` | Phone side of the connection |
| `app/.../ui/settings/ComputersCard.kt` | Pair, status, forget |
| `fixtures/{days,merge,frames}/*.json` | Shared examples and expected results |

`app/...` means `app/src/main/java/com/omnidot`; tests go under `app/src/test/java/com/omnidot`.

---

# Part 1: Checklist on the desktop

### Task 1: Project skeleton and the remaining window risks

**Files:** Create `desktop/Cargo.toml`, `desktop/Cargo.lock`, `desktop/src/main.rs`, `desktop/src/platform.rs`, `desktop/src/ui/{mod,theme,widget}.rs`, `docs/superpowers/perf/2026-12-26-desktop.md`; modify `.gitignore` (add `/desktop/target/`).

**Interfaces:**
- Produces: `Layer { Desktop, Pinned }`; `Command { Show, Hide, Pin, Unpin }`; `platform::Window::{new(cc), apply_layer(ctx, layer), layer(), drag(ctx, start), hide(ctx), show(ctx)}`; `platform::acquire_or_signal(dir, command) -> io::Result<Option<InstanceGuard>>` (`None` means a running copy was given the command); `InstanceGuard::on_command(f: impl Fn(Command) + Send + 'static)`.

- [x] **Step 1:** Create the crate with a frameless, transparent, non-resizable window in the approved look, with sample goals. On Linux remove `WAYLAND_DISPLAY` before eframe starts, so it uses XWayland. Send the window level after the first frame: the tested build ignored a level set only at creation.
- [x] **Step 2:** `apply_layer(Desktop)` sets `AlwaysOnBottom`, and on X11 also `STICKY`, `SKIP_TASKBAR` and `SKIP_PAGER` with x11rb. On Windows use `with_taskbar(false)`.
  Verify: `xprop -id <window> _NET_WM_STATE` lists all four; after pinning it lists `ABOVE` and not `BELOW`.
- [x] **Step 3:** Single instance over a loopback-only socket whose port and random token are stored in a user-only file. A second launch sends the token and exits.
  Verify: launch twice; `pgrep -c omnidot-desktop` prints `1`.
- [x] **Step 4:** Prove `hide` then a second launch brings the window back within 1 s, 10 times in a row. If egui does not wake a hidden window, map it directly through x11rb and `ShowWindow` on Windows.
- [x] **Step 5:** Test Super+D by hand. If the widget disappears, try the X11 window types `UTILITY`, `DOCK` and `DESKTOP`, in that order, keeping the first that stays visible and still accepts clicks, drag and typing. If none does, record it as a known limit.
- [ ] **Step 6:** From the owner's phone, on the same Wi-Fi, open `http://<computer address>:47816` against `python3 -m http.server 47816`. Record whether it loads. If blocked, check `sudo ufw status` with the owner before changing anything.
- [ ] **Step 7:** Record results in the perf file. Commit `feat(desktop): window that lives on the desktop`.

### Task 2: Goal rules and storage

> Built 2026-12-28. The rules only the day shape used were left out on the desktop. `fixtures/days` now covers rows, empty text, progress and streaks.

**Files:** Create `desktop/src/{goal,days,copy,codec,store}.rs`, `fixtures/days/*.json`, `app/src/test/java/com/omnidot/fixtures/DaysFixtureTest.kt`.

**Interfaces:**
- Produces: `Goal` with the fields of `Goal.kt` (`NaiveDate`, `BTreeSet`, `BTreeMap`, colour as `i32`); `goal::{upsert, merge_edit, remove, set_check_in, toggle, set_day_note, start_from}` with the argument order of `GoalListOps`; `days::{day_fill, showed_up, day_streak, current_streak, progress}`; `copy::{widget_model, count, line, empty_state, color_of, next_free}`; `codec::{encode, decode, is_corrupt}`; `Store::open(dir: &Path) -> io::Result<Store>`, `Store::goals(&self) -> Arc<Vec<Goal>>`, `Store::update(&self, f: impl FnOnce(Vec<Goal>) -> Vec<Goal>)`, `Store::settings/update_settings`.
- `Settings { x, y, pinned, start_at_login: Option<bool> }`.

- [x] **Step 1:** Write fixtures as `{ "goals": <goals_json>, "today", "date", "expect": { active, colors, showedUp, dayStreak, count, line } }`. Cover: no goals; future day; partial; full; tick order by `checkInAt`; missing `checkInAt`; archived goal on past and current days; ended goal; streak with a gap; empty today; nine goals so palette colours wrap.
- [x] **Step 2:** `DaysFixtureTest` runs every file against the existing Kotlin code. Run it; expected PASS, since Kotlin defines the truth. Correct the fixture, never the Kotlin code.
- [x] **Step 3:** Write the Rust test over the same files, plus the cases in `GoalListOpsTest`, `GoalNotesTest` and `GoalCodecTest`. Run; expected FAIL.
- [x] **Step 4:** Implement the four rule and codec modules. Run; expected PASS.
- [x] **Step 5:** Write store tests: `interrupted_save_keeps_previous` (a leftover temporary file beside a valid one loads the valid one), `corrupt_file_is_set_aside` (the raw text survives under `goals.corrupt-<ms>.json`), `rapid_updates_all_survive` (200 toggles from two threads).
- [x] **Step 6:** Implement `Store`: memory changes at once; one writer thread saves the latest state by temporary file, `fsync`, rename. Files are user-only, in the system's data folder (`directories` crate). Flush on exit. Run; expected PASS.
- [x] **Step 7:** Commit `feat(desktop): goal rules and storage, checked against the phone's`.

### Task 3: Removed

The owner dropped the day shape from the desktop on 2026-12-28. Later task numbers are unchanged.

### Task 4: The checklist widget

> Built 2026-12-28. The app drags the window itself, on its own thread. `desktop/packaging/install-local.sh` installs it for one user.

**Files:** Create `desktop/src/ui/{theme,icons,widget}.rs`; modify `main.rs`, `platform.rs`.

**Interfaces:**
- Consumes: Tasks 1 and 2.
- Produces: `Model { goals, today, last_sync: Option<Instant> }`; `widget::show(ui, &mut WidgetState, &Model) -> Vec<Action>`; `Action { Toggle { id, date }, OpenGoals, Hide, Pin(bool) }`; `platform::set_start_at_login(bool) -> io::Result<()>`; `widget::clamp_position(pos, size, screens: &[Rect]) -> Pos2`.

- [x] **Step 1:** Write tests: `click_after_midnight_uses_new_day` (clock passed in; model built on day 1, click handled on day 2 toggles day 2), `position_off_screen_is_pulled_back` (saved x 2500 with one 1920 x 1200 screen gives a fully visible window), `remote_change_keeps_scroll`, `long_title_is_shortened`. Run; expected FAIL.
- [x] **Step 2:** Implement the theme (light and dark from the system), icons and layout from the spec. The window height follows the list up to 12 rows, then the list scrolls. "Open goals" and the last sync time are in the right-click menu. Empty states use `copy::empty_state`. Task 1 already has the theme and layout; still to add: following a light or dark change while running. Letters Inter does not have, such as Tamil or Hindi, are out of scope for now (owner, 2026-12-28).
- [x] **Step 3:** A tick draws itself in over 0.24 s with no bounce, and changes from outside use the same animation. The whole row is clickable, reachable by keyboard and named for screen readers.
- [x] **Step 4:** Refresh the day at midnight and on wake: a background thread compares the date every 30 s and only then wakes the window.
- [x] **Step 5:** Save position after a drag ends, not during it. First run asks "Start OmniDot when you log in?". Linux uses `~/.config/autostart/omnidot.desktop`; Windows uses the current user's Run key. Declining writes nothing.
- [x] **Step 6:** Run tests; expected PASS. Add `--bench` with the phases of the throwaway test. Run it three times on the quiet computer and record every run. Late ticks were borderline in the test window (1.01%), so check whether uploading only on change and skipping hidden rows brings them down.
- [x] **Step 7:** Install it for the owner to try, with a screenshot. Commit `feat(desktop): checklist widget`.

### Task 5: The goals window

> Built 2026-12-28. Icons are chosen by name, because the pictures are only on the phone. A day is picked in the month view, then ticked or given a note below it.

**Files:** Create `desktop/src/ui/{goals,editor,settings}.rs`.

**Interfaces:**
- Consumes: `Store`, `Action`. Until this task the app uses sample goals in a `preview` folder; this task removes them and opens the real one.
- Produces: `goals::show(ctx, &mut GoalsState, &Model)`; `editor::Draft::from(goal: Option<&Goal>)`, `Draft::build(&self) -> Result<Goal, FieldError>`.

- [x] **Step 1:** Write tests: a title is trimmed, required and at most 60 characters; note at most 280 and day note at most 500; the end date cannot precede the start; editing keeps ticks made since the editor opened; undoing a delete restores ticks and notes; future days cannot be ticked. Run; expected FAIL.
- [x] **Step 2:** Implement the list, editor (title, note, size, icon, colour, dates), month view with ticks and day notes, archive, restore, and delete with a 6 s undo. Field names and copy follow `GoalEditorSheet`, `GoalDetailSheet` and `GoalsScreen`.
- [x] **Step 3:** Settings: start at login, and an empty "Phone" section that Task 8 fills.
- [x] **Step 4:** Run tests; expected PASS. Run `--bench` with this window open too: two windows must not halve the frame rate.
- [x] **Step 5:** Show the owner. Commit `feat(desktop): goals window`.

---

# Part 2: Wi-Fi sync

### Task 6: Change times and merging, on both sides

> Built 2026-12-28. Changes from the text below: the Rust code is one file, `sync.rs`; `trash` is kept by goal id; equal details are compared as the fields joined by a zero character, because the two JSON writers escape differently.

**Files:** Create `app/.../sync/{SyncMeta,SyncRecorder,SyncMerge,SyncCodec}.kt`, `desktop/src/sync/{state,merge}.rs`, `fixtures/merge/*.json`, `MergeFixtureTest.kt`, `SyncRecorderTest.kt`; modify `goals/GoalRepository.kt`, `desktop/src/store.rs`.

**Interfaces:**
- Produces, Kotlin:
```kotlin
data class GoalStamps(val edited: Long = 0, val deleted: Long? = null,
    val unticks: Map<LocalDate, Long> = emptyMap(), val notes: Map<LocalDate, Long> = emptyMap())
data class SyncMeta(val stamps: Map<String, GoalStamps> = emptyMap(), val trash: List<Goal> = emptyList())
data class SyncState(val goals: List<Goal>, val meta: SyncMeta)
object SyncRecorder { fun record(before: SyncState, after: List<Goal>, now: Long): SyncState }
object SyncMerge { fun merge(phone: SyncState, other: SyncState): SyncState }
object SyncCodec { fun encode(s: SyncState): String; fun decode(raw: String): SyncState? }
```
- Produces, on `GoalRepository`: `suspend fun syncState(): SyncState`, `suspend fun mergeRemote(other: SyncState): Boolean` (true when goals changed), `val localChanges: SharedFlow<Unit>`.
- Produces, Rust: `SyncState`, `GoalStamps`, `record`, `merge`, `encode`, `decode` with the same shapes; `Store::sync_state()`, `Store::merge_remote(phone: SyncState) -> bool`, `Store::on_local_change(f)`.

**Rules (both sides):**
- A ticked day's time is `checkInAt[date]`, or 0 when missing. An unticked day's time is `unticks[date]`.
- Each new time is `max(now, previous time of that record + 1)`; a new tick also stores it in `checkInAt`.
- `edited` covers title, emoji, tier, start, end, archived, colour, icon and note, as one unit.
- A goal is deleted when `deleted >= edited`. Its full content moves to `trash` and still takes part in merging.
- Newest wins. On equal times: ticked beats unticked; for notes and details, the larger UTF-8 byte string wins, comparing `SyncCodec`'s compact JSON with details in the field order above.
- Order: the phone's goals in their order, then goals only the other side has, in its order.
- JSON: `{"v":1,"goals":[...],"trash":[...],"stamps":{"<id>":{"edited":0,"deleted":0,"unticks":{},"notes":{}}}}`, with goals as `GoalCodec` writes them. Reject the whole state if any goal or time cannot be read.

- [x] **Step 1:** Write merge fixtures `{ "phone", "other", "expect" }`: tick against older untick; untick against older tick; delete against older edit; edit against older delete; undone delete keeps ticks; note removed against older note; both sides ticked different days; first pairing of old data without times; each tie rule; order of goals.
- [x] **Step 2:** Write `SyncRecorderTest`: every `GoalListOps` change sets only its own time; an unchanged list sets none; `clock moved back still wins` (tick at 1000, untick with now = 500 gives untick time 1001). Mirror it in Rust. Run both suites; expected FAIL.
- [x] **Step 3:** Implement recorder, merge and codec in both languages. Add a seeded random test on each side: 1,000 sets of three states where any merge order gives the same goals, times and trash (ignoring list order), and merging twice changes nothing. Run; expected PASS.
- [x] **Step 4:** In `GoalRepository.update`, record times and store them under a new key `goals_sync` in the same `edit` block, so goals and times cannot separate. Emit `localChanges` after a local write only, never after `mergeRemote`. Do the same in `Store`.
- [ ] **Step 5:** Run all Android tests; expected PASS. Export the owner's goals first, install `releaseLocal`, and confirm that goals, ticks, notes and widgets are unchanged.
- [x] **Step 6:** Commit `feat(sync): change times and one set of merge rules`.

### Task 7: Encrypted messages and the computer's listener

> Built 2026-12-28. Changes: `net.rs` is one file; `hello` also carries the phone's own id, so a photographed code cannot connect a second phone; the windows read `Server::status()` instead of events.

**Files:** Create `desktop/src/net/{frame,pairing,server}.rs`, `app/.../sync/{Frames,PairCode}.kt`, `fixtures/frames/*.json`, `FramesFixtureTest.kt`.

**Interfaces:**
- Produces, Rust: `frame::{seal, open}`; `PairCode { id: [u8; 16], key: [u8; 32], name, port, addresses }` with `to_uri()`; `Server::start(store, events: Sender<NetEvent>) -> io::Result<Server>`; `Server::{new_code() -> PairCode, forget(), notify_change()}`; `NetEvent { Paired(name), Synced(Instant), Forgotten, UpdateNeeded(Side), PortsBusy }`.
- Produces, Kotlin: `Frames.seal/open`; `PairCode.parse(text: String): PairCode?`; `sealed interface Message`.

**Format:**
- Frame: 4-byte big-endian length of the rest, 16-byte pairing id, 12-byte random nonce, AES-256-GCM ciphertext with its 16-byte tag. Associated data: `"ODOT1"`, pairing id, one direction byte (0 phone to computer, 1 back). Largest frame 4 MiB.
- Messages: `{"type":"hello","v":1,"name":""}`, `{"type":"state","state":{}}`, `{"type":"ping"}`, `{"type":"forget"}`.
- Port 47816 for TCP and UDP, or the next free pair up to 47825.
- Discovery: the phone broadcasts a sealed `{"type":"where"}` to those UDP ports; only the computer holding that key answers, with a sealed `{"type":"here","port":0}`.
- Pairing text: `omnidot-pair://v1?id=<base64url>&k=<base64url>&n=<percent-encoded>&p=<port>&a=<comma-separated IPv4>`. Leave out loopback, container and virtual adapters, such as this computer's `docker0` and `br-*`.

- [x] **Step 1:** Write frame fixtures with fixed key, nonce, plaintext and expected bytes in hex, produced by a third tool (Python `cryptography`), plus rejects: changed byte, wrong direction, wrong key. Both suites run them; expected FAIL.
- [x] **Step 2:** Implement frames and pairing text on both sides. Round-trip names with spaces, `&` and non-Latin letters. Run; expected PASS.
- [x] **Step 3:** Write server tests on loopback: a valid sync merges and replies; `truncated_frame_changes_nothing` (cut the connection mid-frame, goals unchanged, next sync works); an oversized length closes at once without allocating it; an unknown id gets no reply; a code used after 5 minutes is refused; a used code cannot pair a second phone; a silent connection closes after 10 s, or after 40 s without a ping once paired; `v: 2` gives `UpdateNeeded`.
- [x] **Step 4:** Implement the server on its own threads, with at most 8 connections. The key is stored in a user-only file. On a local change it sends its state over the open connection. `forget()` deletes the key and tells a connected phone.
- [x] **Step 5:** Run; expected PASS. Commit `feat(sync): encrypted connection and computer listener`.

### Task 8: Pairing and sync on the phone

> Built 2026-12-28. Changes: paired computers are stored in Android's no-backup folder, so no backup rule files are needed. Pairing on a real phone is still to be tested.

**Files:** Create `app/.../sync/{ComputerStore,SyncClient,SyncSession,SyncWorker}.kt`, `app/.../ui/settings/ComputersCard.kt`, `app/src/main/res/xml/{backup_rules,data_extraction_rules}.xml`; modify `MainActivity.kt`, `OmniDotApplication.kt`, `ui/settings/SettingsScreen.kt`, `AndroidManifest.xml`, `app/build.gradle.kts`, `gradle/libs.versions.toml`, `desktop/src/ui/{settings,widget}.rs`.

**Interfaces:**
- Consumes: `GoalRepository.{syncState, mergeRemote, localChanges}`, `Frames`, `PairCode`, `Server`, `NetEvent`.
- Produces: `Computer(id, name, addresses, port, lastSync)`; `ComputerStore.{all, add, remove, keyOf}`; `SyncClient.syncOnce(computer): SyncResult`; `SyncSession.run()`; `SyncWorker.{enqueueNow, ensurePeriodic, cancelAll}`; `SyncResult { Synced(changed), Unreachable, Refused, UpdateNeeded }`.

- [x] **Step 1:** Write tests with a fake connection: tries the last address, then the others, then discovery; saves a new address once found; one failing computer does not stop the others; a change arriving during a sync causes one more sync; reconnect waits 1, 2, 5, then 15 s; an incoming merge does not send itself back in a loop. Run; expected FAIL.
- [x] **Step 2:** Implement the client. `ComputerStore` encrypts keys with an Android Keystore key in its own file, which both backup rule files exclude; goals stay in backups as now.
- [x] **Step 3:** `SyncSession` runs while `MainActivity` is started and holds one connection per computer, pinging every 15 s. `OmniDotApplication` collects `localChanges` and calls `SyncWorker.enqueueNow`, which covers widget and notification ticks. The periodic worker runs every 15 minutes on an unmetered network, and only while a computer is paired.
- [x] **Step 4:** When `mergeRemote` returns true, call `WidgetRefresher.refresh` and `WallpaperRefresher.refreshIfEnabled`, as a tick does.
- [x] **Step 5:** Phone UI: Settings > Computers with name, last sync in plain words, "Add a computer" (scan or paste) and "Forget". Ask for the camera only on scan, and mark it as not required in the manifest. Computer UI: QR code, "Connected to <phone>", "Forget this phone", and "Synced 2 min ago" in the right-click menu. If pairing fails, list: same Wi-Fi, firewall, guest or office network.
- [x] **Step 6:** Run all tests and `./gradlew assembleRelease`; expected PASS, with the scanner working in the minified build.
- [ ] **Step 7:** On the owner's phone and computer, record each result: pair; tick, untick, note, edit, delete and undo in both directions; airplane-mode changes on both sides, then reconnect; phone app closed; widget tick; router giving a new address; computer sleep and wake; forget from each side.
- [ ] **Step 8:** Measure 30 ticks each way with both apps open, timed on one device as a round trip and halved. Target 300 ms. Record median and worst.
- [x] **Step 9:** Commit `feat(sync): phone and computer stay in step over Wi-Fi`.

---

# Part 3: Installers

### Task 9: Linux package and Windows installer

**Files:** Create `desktop/packaging/{omnidot.desktop,omnidot.svg,omnidot.ico}`, `desktop/wix/main.wxs`, `.github/workflows/desktop.yml`; modify `desktop/Cargo.toml`, `README.md`.

- [ ] **Step 1:** Configure `cargo-deb` with the program, menu entry, icon, font licence and Apache licence. Verify with the owner's agreement: install, launch from the app menu, log out and in, remove. Goals survive removal.
- [ ] **Step 2:** Configure `cargo-wix` for a per-user install with a Start menu entry and no console window. The workflow runs `cargo test` and builds both installers on `ubuntu-latest` and `windows-latest`. Ask the owner before pushing it.
- [ ] **Step 3:** Run every widget and sync check from Tasks 1, 4, 5 and 8 on a Windows PC. If none is available, write "Windows: built, not tested" in the README and the final report.
- [ ] **Step 4:** Update the README: desktop app, pairing, the Camera permission, "goals stay on your own devices", and the unsigned-installer warning.
- [ ] **Step 5:** Repeat the smoothness, idle and memory measurements on the installed build. One review of the whole branch, then fix what it finds. Commit `feat(desktop): installers for Linux and Windows`.
