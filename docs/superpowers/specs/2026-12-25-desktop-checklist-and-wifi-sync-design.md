# Desktop checklist and Wi-Fi sync: design

Status: approved by the owner on 2026-12-26. On 2026-12-28 the owner asked for a premium look with no day shape on
the desktop, and approved a mockup of the plain checklist. Items marked **(call)** were chosen by the author, not requested by the owner.

## Intent

Today's OmniDot checklist sits on the owner's Linux or Windows desktop. Ticking a goal there counts on the
phone, and the other way round. It must not create a cloud bill, and goals must stay on the user's own devices.

## Goals

- One desktop app for Linux and Windows, with a small checklist window and a goals window.
- Phone and computers sync directly over the same Wi-Fi, after pairing once with a QR code.
- Every device works fully offline and catches up at the next sync. No tick, untick, note or edit is lost
  or undone by an older copy.
- The Android app looks and behaves as it does now, apart from the new "Computers" setting.

- It feels smooth everywhere. The owner made this a firm requirement; see "Smoothness".

## Non-goals for this release

- The day shape on the desktop. The phone keeps it.
- Desktop wallpaper, then workflows that suit a computer. Each gets its own design, in that order.
- Sync away from the shared Wi-Fi, accounts, or any hosted server.
- Syncing look settings (shape, fonts, wallpaper), lock screen words, alarms or workflows. **(call)**
- macOS, Windows 11 Widgets panel, GNOME Shell extension, automatic updates, store listings.

## Anti-goals

- A checklist that takes over the desktop, steals focus or slows the computer down.
- A sync that silently brings back something the user unticked or deleted.
- A permanent notification or noticeable battery drain on the phone.

## Approaches

### Sync

| Option | Trade-off |
|---|---|
| **Direct over Wi-Fi (picked by the owner)** | No cost and private. Devices must be on together on one network; some networks block it |
| User's own Google Drive | Works anywhere, but needs Google sign-in and is not instant |
| Hosted server | Fastest anywhere, but means accounts, holding user data and possible cost |

### Desktop app

| Option | Trade-off |
|---|---|
| **Rust with egui (picked by the owner)** | Least memory and fastest start. Goal rules and drawing are rewritten, and the merge rules exist twice |
| Kotlin with Compose for Desktop | Shares code with Android and also tested smooth, but bundles Java and uses more memory |
| Web-based shell (Tauri or Electron) | Good desktop integration, but screens are rewritten in web code |
| Native widget per system | Best fit on each, but two separate codebases |

## What the user sees

### Checklist window

```
+-----------------------------+
| 2 of 4 today    (+)(pin)(x) |   +, pin and x show on hover only
| Halfway full. You showed up |
|                             |
| (v) Walk             (note) |   done: tick in the goal's colour, struck through
| (v) Read 20 pages    (note) |
| ( ) Drink water      (note) |
| ( ) Sleep by 11      (note) |
+-----------------------------+
```

- Looks like the phone's checklist widget without the day shape (owner, 2026-12-28): the same count and line, each goal's
  own colour, and a note icon on every row, in the goal's colour when there is a note today. The note icon opens today's
  note, ready to type. Clicking the header opens the goals.
- Frameless, 320 wide, 20 corner radius, soft shadow. Always dark, like the phone's: #161412 at 94%, text #F1ECE6.
- The goals window follows the system's light or dark mode. Dark: background #15181A, text #EEF0F0, muted #949B9E, tick #1FC7B2. Light: #FBFBFA, #191C1D, #636B6E, #0B7A6C.
- Inter: count 17 semibold, line 13, goals 15. Rows are 44 high with a 20 wide round tick.
- Teal ticks in the goals window only. No day shape. Vector icons, no emoji.
- Done goals fade and are struck through. A tick draws itself in over 0.24 s with no bounce.
- Shows the same goals in the same order as the phone's checklist widget (`WidgetModel`).
- Clicking a row ticks or unticks it. The list scrolls when it is long.
- Behaves like a widget on a phone's home screen: always there, not an app to open (owner, 2026-12-28). It stays
  when the desktop is shown (Super+D).
- Sits on the desktop: behind other windows, on every workspace, out of the dock and window switcher.
- Pin brings it above other windows. Unpinning puts it back on the desktop. It starts unpinned.
- Can be dragged. There is no resizing: its height follows the list, up to 12 rows, then the
  list scrolls. **(call)**
- Remembers its position and pin state, and always opens fully on a connected screen.
- Changes to the new day at midnight and after the computer wakes from sleep.
- Right-click offers "Open goals", which shows the goals window. **(call)** `x` hides the checklist; starting OmniDot again brings it back.
  A second launch shows the running copy and never starts another. **(call)**
- "Start when I log in" is offered once at first run and can be changed in settings. **(call)**

### Goals window

Goal list, add, edit, archive, delete with undo, day notes and past days, with the same rules as the phone.
Settings hold start at login, paired phone and "Forget this phone".
Workflows, alarms and lock screen settings do not appear. Goals work without pairing a phone.

### Pairing

1. The computer shows a QR code under "Connect your phone".
2. On the phone: Settings, Computers, Add a computer, scan. The camera permission is requested only here.
   If the camera is unavailable, the same code can be pasted as text.
3. Both sides show the other's name and "Connected". Existing goals on both are combined; none are dropped.

A phone can pair with several computers. Computers do not talk to each other; the phone passes changes on.
Either side can forget the other, which ends access and leaves goals in place.

### When sync happens

| Event | Result when both are reachable |
|---|---|
| Change made on the phone (app, widget or notification) | On the computer within 300 ms with the app open, within a few seconds from a widget or notification |
| Change made on the computer, phone app open | On the phone within 300 ms |
| Change made on the computer, phone app closed | At the next background check; Android sets the timing, 15 minutes at best |
| Devices apart | Both keep working and combine changes when they next meet |

The last sync time shows in plain words in the right-click menu and settings. **(call)** Being apart is normal and is never shown as an error.

## Smoothness

The owner's words: it has to be extremely smooth. The numbers are the author's targets. **(call)**

- A tick shows on the next frame. Saving and syncing happen afterwards and never block the window.
- Ticks, scrolling and dragging hold the display's refresh rate, with at most 1% of
  frames late on the owner's computer.
- Both apps open: a change on one shows on the other within 300 ms on normal home Wi-Fi.
- A change arriving from the other device animates in like a local tick. The list never flashes, jumps or loses
  its scroll position.
- The checklist appears within 2 seconds of launch, with goals already in it and no blank window first.
- When nothing is moving it draws nothing, and uses under 1% of one processor core.
- Uses under 120 MB of memory with the checklist open.
- Reduced-motion settings are respected.
- Measured on optimised builds, never debug builds. A missed target is reported with its number.

## How it works

### Code layout

- `desktop/`: a new Rust program for Linux and Windows. egui draws the windows.
- `app/`: the Android app. Its drawing and screens stay as they are, apart from the "Computers" setting.
- `fixtures/`: example inputs and expected results as JSON. Both the Kotlin and the Rust tests must pass every one.
  This is the safeguard against the two copies of the goal, merge and message rules drifting apart.
- `GoalRepository.update` is already the single place where goals are written on the phone. Change times are
  recorded there and it triggers sync, so no caller can forget to.
- On Linux the desktop app runs through XWayland, because Wayland does not let an app choose its position or layer.

### Merging

Each record carries the time it last changed. The newer change wins, separately for:

- each goal's tick on each day, including unticks
- each goal's note on each day, including removed notes
- each goal's own details as one unit (title, dates, size, colour, icon, note, archived)
- each goal's deletion; undoing a delete is a newer change, so it restores the goal

Rules:

- Merging gives the same result in any order and when repeated.
- A new change is always stamped later than the record's previous stamp, even if the clock moved back.
- Exact ties are settled by a fixed rule that is the same on every device.
- Existing data has no change times. It counts as oldest, using `checkInAt` where present. The first pairing
  therefore combines both sides.
- Goal order affects default colours, so the phone's order is used and goals new to it are added at the end.
- Deleted goals (with their content) and untick times are kept. They are tiny, and dropping them could revive old
  data or lose ticks when a delete is undone. **(call)**
- Change times are stored in addition to the current JSON, and existing saved goals still load.

After a sync that changes goals, the phone refreshes its widgets and lock screen as it does after a tick.

### Connection

- The computer listens; the phone always connects. This suits Android's limits on background work.
- The QR code holds the computer's name, id, addresses, port and a random 256-bit key made for that pairing.
- If the computer's address changes, the phone finds it again on the local network without a new pairing.
- One exchange: the phone sends its goals, the computer merges and replies, the phone merges the reply.
  The full data is sent each time because it is small. **(call)**
- While the phone app is open it keeps one connection open, so either side sends a change at once. It reconnects
  quietly if the connection drops. In the background the phone uses WorkManager.

### Security

- Every message is encrypted and authenticated with the pairing key (AES-256-GCM, fresh random nonce).
  Unreadable messages are dropped without a detailed reply.
- Message size and connection time are limited. Replaying an old message has no effect because merging ignores
  older changes.
- The phone keeps keys protected by Android Keystore and out of Android backups. The computer keeps them in a
  file only the user can read.
- An unused pairing code expires after 5 minutes.

### Failure handling

- Saved files are replaced atomically. An unreadable goals file is set aside, as the phone does today.
- Incoming data that cannot be read is rejected whole and never partly merged.
- An unknown newer message version shows "Update OmniDot on your phone/computer".
- If a firewall or network blocks the connection, pairing says so and lists what to check.

## Constraints

- No paid service. No Google Play Services requirement for scanning. **(call)**
- Linux: Ubuntu GNOME on Wayland is the tested target; a `.deb` package. **(call)**
- Windows: 10 and 11; an `.msi` installer that must be built on Windows, for example in GitHub Actions. **(call)**
  It will be unsigned, so Windows shows a warning at install. A signing certificate usually costs money.
- Development happens on Linux. Windows is unverified until someone runs it on a Windows PC.

## Test window results (owner's Ubuntu computer, 60 Hz)

| Check | Kotlin, 2026-12-25 | Rust, 2026-12-26 |
|---|---|---|
| Late frames: ticks / scroll / move | 0.81% / 1.00% / 0.42% | 1.01% / 0.67% / 0.85% |
| First frame | 1.0 to 1.8 s | 0.1 to 0.3 s |
| Idle processor use | 0 to 0.2% | 0% in one 5 s sample, 2.6% in the one before it |
| Memory (resident) | 118 to 270 MB | 86 MB |

- Free resizing was 23 to 48% late in Kotlin, so it was dropped. It was not tried in Rust.
- With several Java builds running, Rust's late frames rose to 1.18% / 2.73% / 4.31%.
- GNOME accepts pin, exact position and the desktop-widget window states.
- GNOME slows a fully covered window to about one frame a second, so smoothness is measured with the window visible.
- Super+D hid a normal window. A dock-type window kept below the others stays visible (tested 2026-12-28).
- Not tested: restoring a saved position, Windows, and the network.

## Risks to settle first

Risk 1 is settled for pin and position. Drawing meets the targets within measurement error; ticks are borderline.


1. **Smooth drawing, pin and saved position on GNOME Wayland.** Check with a tiny animated window
   before building the checklist. If drawing misses the targets, stop and revisit the desktop approach. If
   position cannot be restored, the window opens where GNOME puts it and the rest is unchanged.
2. **Network blocking.** Try phone to computer on the owner's Wi-Fi before building the sync screens.
3. **Hidden window.** egui may not wake a hidden or minimised window. Prove that starting OmniDot again brings the
   checklist back before relying on it.

## Done when

- Unit tests cover merging: order, repeats, untick against tick, delete, undo, notes, old data, clock moved back.
- All existing tests pass and the Android app works on the owner's phone with its goals intact.
- On the owner's phone and Ubuntu computer: pairing works; ticks travel both ways; changes made apart on both
  sides combine correctly; an unticked or deleted goal stays that way.
- The smoothness targets are measured on the owner's computer and phone, and the numbers reported.
- The `.deb` installs, starts at login and remembers the window.
- The Windows installer builds, and the same checks are done on a Windows PC or reported as not done.

## Build order

1. Settle the three risks.
2. Desktop checklist and goals, working alone.
3. Change times and merging on both sides.
4. Pairing and sync.
5. Linux package, then Windows installer.

## Left to the builder

Libraries for QR, scanning and discovery; message format; port; motion details within the look above.
