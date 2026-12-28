//! The goals window: list, one goal's days, adding and editing, and settings.

use chrono::NaiveDate;
use eframe::egui::{
    self, pos2, vec2, Align, Align2, CursorIcon, Frame, Id, Layout, Rect, RichText, ScrollArea, Sense, TextEdit, Ui, UiBuilder,
    ViewportId, WidgetInfo, WidgetType,
};

use qrcode::QrCode;

use super::{
    editor::{self, icon_button, Draft},
    icons, theme, widget,
};
use crate::{
    copy, days,
    goal::{self, Goal},
    net::{self, Server},
    platform,
    store::Store,
};

const UNDO_SECONDS: f64 = 6.0;

pub fn viewport() -> ViewportId {
    ViewportId::from_hash_of("goals")
}

pub enum Page {
    List,
    Editor(Box<Draft>),
    /// One goal's month. The note is kept here while it is typed; `stored` tells when the phone has changed it.
    Days { id: String, month: NaiveDate, day: NaiveDate, note: String, stored: String },
    Settings,
}

struct Undo {
    text: &'static str,
    goal: Goal,
    index: usize,
    until: f64,
}

pub struct GoalsState {
    pub page: Page,
    /// Put the cursor in the day's note once it is on screen.
    pub focus_note: bool,
    undo: Option<Undo>,
    problem: Option<String>,
    /// The pairing code on screen.
    code: Option<Code>,
}

struct Code {
    text: String,
    /// Rows of dark (true) and light squares.
    squares: Vec<bool>,
    width: usize,
}

impl Default for GoalsState {
    fn default() -> Self {
        Self { page: Page::List, focus_note: false, undo: None, problem: None, code: None }
    }
}

/// Puts a goal back where it was, or back out of the archive.
fn put_back(mut list: Vec<Goal>, goal: Goal, index: usize) -> Vec<Goal> {
    match list.iter_mut().find(|g| g.id == goal.id) {
        Some(stored) => stored.archived = goal.archived,
        None => list.insert(index.min(list.len()), goal),
    }
    list
}

fn now() -> i64 {
    chrono::Utc::now().timestamp_millis()
}

impl GoalsState {
    fn delete(&mut self, store: &Store, id: &str, time: f64) {
        self.set_aside(store, id, time, "Goal deleted", |list, id| goal::remove(list, id));
    }

    fn archive(&mut self, store: &Store, id: &str, time: f64) {
        self.set_aside(store, id, time, "Goal archived", |list, id| set_archived(list, id, true));
    }

    fn set_aside(&mut self, store: &Store, id: &str, time: f64, text: &'static str, f: fn(Vec<Goal>, &str) -> Vec<Goal>) {
        let goals = store.goals();
        if let Some(index) = goals.iter().position(|g| g.id == id) {
            self.undo = Some(Undo { text, goal: goals[index].clone(), index, until: time + UNDO_SECONDS });
            store.update(|list| f(list, id));
        }
        self.page = Page::List;
    }

    fn undo(&mut self, store: &Store) {
        if let Some(Undo { goal, index, .. }) = self.undo.take() {
            store.update(|list| put_back(list, goal, index));
        }
    }
}

fn set_archived(mut list: Vec<Goal>, id: &str, archived: bool) -> Vec<Goal> {
    if let Some(goal) = list.iter_mut().find(|g| g.id == id) {
        goal.archived = archived;
    }
    list
}

pub fn show(ui: &mut Ui, state: &mut GoalsState, store: &Store, net: Option<&Server>, today: NaiveDate) {
    let time = ui.input(|i| i.time);
    let colors = theme::palette(ui.ctx());
    let full = ui.max_rect();
    ui.painter().rect_filled(full, 0, colors.background);
    let undo_height = if state.undo.is_some() { 56.0 } else { 0.0 };
    let page = Rect::from_min_max(full.min, pos2(full.max.x, full.max.y - undo_height));
    ui.scope_builder(UiBuilder::new().max_rect(page), |ui| {
        ScrollArea::vertical().auto_shrink(false).show(ui, |ui| {
            Frame::new().inner_margin(20.0).show(ui, |ui| {
                ui.set_width(ui.available_width().min(560.0));
                // Taken out while drawing, so a page can switch to another one.
                match std::mem::replace(&mut state.page, Page::List) {
                    Page::List => list(ui, state, store, today, time),
                    Page::Editor(draft) => edit(ui, state, store, draft, time),
                    Page::Days { id, month, day, note, stored } => one_goal(ui, state, store, today, time, (id, month, day, note, stored)),
                    Page::Settings => settings(ui, state, store, net),
                }
            });
        });
    });
    if let Some(Undo { text, until, .. }) = &state.undo {
        let left = until - time;
        if left <= 0.0 {
            state.undo = None;
            return;
        }
        ui.ctx().request_repaint_after_secs(left as f32);
        let bar = Rect::from_min_max(pos2(full.min.x, page.max.y), full.max).shrink2(vec2(20.0, 8.0));
        ui.painter().rect_filled(bar, 10, colors.hover);
        ui.painter().text(bar.left_center() + vec2(14.0, 0.0), Align2::LEFT_CENTER, text, theme::body(14.0), colors.text);
        let button = Rect::from_min_max(pos2(bar.right() - 72.0, bar.top()), bar.max);
        let undo = egui::Button::new(RichText::new("Undo").color(colors.accent)).frame(false);
        if ui.put(button, undo).clicked() {
            state.undo(store);
        }
    }
}

/// A page's title with a back arrow. Returns true when going back.
fn title_with_back(ui: &mut Ui, title: &str) -> bool {
    let escape = ui.input(|i| i.key_pressed(egui::Key::Escape));
    let clicked = ui.horizontal(|ui| {
        let clicked = icon_button(ui, icons::BACK, "Back").clicked();
        ui.add(egui::Label::new(RichText::new(title).font(theme::heading())).truncate());
        clicked
    });
    ui.add_space(8.0);
    clicked.inner || escape
}

fn list(ui: &mut Ui, state: &mut GoalsState, store: &Store, today: NaiveDate, time: f64) {
    let colors = theme::palette(ui.ctx());
    let goals = store.goals();
    ui.horizontal(|ui| {
        ui.label(RichText::new("Goals").font(theme::heading()));
        ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
            if icon_button(ui, icons::SETTINGS, "Settings").clicked() {
                state.page = Page::Settings;
            }
            if ui.add(egui::Button::new(RichText::new("New goal").color(colors.on_accent)).fill(colors.accent)).clicked() {
                state.page = Page::Editor(Box::new(Draft::new(&goals, today)));
            }
        });
    });
    ui.add_space(12.0);
    if goals.iter().all(|g| g.archived) {
        ui.label(RichText::new("No goals yet. Add a small habit, a medium goal, or a big dream.").color(colors.muted));
    }
    for goal in goals.iter().filter(|g| !g.archived) {
        goal_row(ui, state, store, goal, today, time);
    }
    if goals.iter().any(|g| g.archived) {
        ui.add_space(20.0);
        ui.label(RichText::new("Archived").size(13.0).color(colors.muted));
        for goal in goals.iter().filter(|g| g.archived) {
            ui.horizontal(|ui| {
                ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                    if icon_button(ui, icons::BIN, "Delete").clicked() {
                        state.delete(store, &goal.id, time);
                    }
                    if ui.button("Restore").clicked() {
                        store.update(|list| set_archived(list, &goal.id, false));
                    }
                    ui.with_layout(Layout::left_to_right(Align::Center), |ui| {
                        ui.add(egui::Label::new(RichText::new(&goal.title).color(colors.muted)).truncate());
                    });
                });
            });
        }
    }
}

fn goal_row(ui: &mut Ui, state: &mut GoalsState, store: &Store, goal: &Goal, today: NaiveDate, time: f64) {
    let colors = theme::palette(ui.ctx());
    let (rect, row) = ui.allocate_exact_size(vec2(ui.available_width(), 56.0), Sense::click());
    row.widget_info(|| WidgetInfo::labeled(WidgetType::Button, true, format!("Open {}", goal.title)));
    icons::paint_state(ui.painter(), &row, colors, 11);

    let done = goal.check_ins.contains(&today);
    let tick_rect = Rect::from_center_size(pos2(rect.left() + 22.0, rect.center().y), vec2(36.0, 36.0));
    let allowed = goal.can_check_in(today, today);
    let sense = if allowed { Sense::click() } else { Sense::hover() };
    let tick = ui.interact(tick_rect, Id::new(("tick", &goal.id)), sense);
    tick.widget_info(|| WidgetInfo::selected(WidgetType::Checkbox, allowed, done, &goal.title));
    let t = ui.ctx().animate_bool_with_time_and_easing(tick.id, done, widget::TICK_SECONDS, egui::emath::easing::cubic_out);
    if allowed {
        widget::paint_tick(ui.painter(), tick_rect.center(), t, colors.ring, colors.accent, colors.on_accent);
    }

    let text_width = rect.width() - 46.0 - 84.0;
    let title = widget::one_line(ui.painter(), &goal.title, 15.0, colors.text, text_width);
    ui.painter().galley(rect.min + vec2(46.0, 10.0), title, colors.text);
    let (kept, of) = days::progress(goal, today);
    let about = if of == 0 { format!("Starts {}", goal.start.format("%-d %b")) } else { format!("{kept} of {of} days") };
    ui.painter().text(rect.min + vec2(46.0, 31.0), Align2::LEFT_TOP, about, theme::body(13.0), colors.muted);

    let buttons = Rect::from_min_max(pos2(rect.right() - 78.0, rect.top() + 12.0), rect.max);
    let mut acted = false;
    ui.scope_builder(UiBuilder::new().max_rect(buttons).layout(Layout::left_to_right(Align::Min)), |ui| {
        ui.spacing_mut().item_spacing.x = 4.0;
        if icon_button(ui, icons::PENCIL, "Edit").clicked() {
            if let Some(draft) = Draft::edit(&store.goals(), &goal.id) {
                state.page = Page::Editor(Box::new(draft));
            }
            acted = true;
        }
        if icon_button(ui, icons::BIN, "Delete").clicked() {
            state.delete(store, &goal.id, time);
            acted = true;
        }
    });
    if tick.on_hover_cursor(CursorIcon::PointingHand).clicked() {
        store.update(|list| goal::toggle(list, &goal.id, today, today, now()));
    } else if row.on_hover_cursor(CursorIcon::PointingHand).clicked() && !acted {
        state.page = open_days(goal, today, today);
    }
}

pub fn open_days(goal: &Goal, month: NaiveDate, day: NaiveDate) -> Page {
    let note = stored_note(goal, day);
    Page::Days { id: goal.id.clone(), month, day, stored: note.clone(), note }
}

fn stored_note(goal: &Goal, day: NaiveDate) -> String {
    goal.day_notes.get(&day).cloned().unwrap_or_default()
}

fn edit(ui: &mut Ui, state: &mut GoalsState, store: &Store, mut draft: Box<Draft>, time: f64) {
    if title_with_back(ui, if draft.is_new() { "New goal" } else { "Edit goal" }) {
        return;
    }
    match draft.show(ui) {
        Some(goal) => {
            store.update(|list| goal::merge_edit(list, goal));
            state.undo = state.undo.take().filter(|u| u.until > time);
        }
        None => state.page = Page::Editor(draft),
    }
}

type DaysPage = (String, NaiveDate, NaiveDate, String, String);

fn one_goal(ui: &mut Ui, state: &mut GoalsState, store: &Store, today: NaiveDate, time: f64, page: DaysPage) {
    let (id, mut month, day, mut note, mut stored) = page;
    let colors = theme::palette(ui.ctx());
    let goals = store.goals();
    // Gone when the phone deleted it.
    let Some(goal) = goals.iter().find(|g| g.id == id) else { return };
    let latest = stored_note(goal, day);
    if latest != stored {
        (note, stored) = (latest.clone(), latest);
    }
    if title_with_back(ui, &goal.title) {
        return;
    }
    if let Some(text) = &goal.note {
        ui.label(RichText::new(text).color(colors.muted));
    }
    let (kept, of) = days::progress(goal, today);
    ui.label(format!("{kept} of {of} days, {} in a row", days::current_streak(goal, today)));
    ui.add_space(8.0);
    let picked = editor::calendar(ui, &mut month, |date| editor::Day {
        enabled: goal.can_check_in(date, today),
        filled: goal.check_ins.contains(&date),
        selected: date == day,
        dot: goal.day_notes.contains_key(&date),
    });
    if goal.can_check_in(day, today) {
        ui.add_space(8.0);
        let done = goal.check_ins.contains(&day);
        if editor::tick_box(ui, done, &format!("Done on {}", day.format("%a, %-d %b"))) {
            store.update(|list| goal::set_check_in(list, &id, day, !done, today, now()));
        }
        let hint = RichText::new("A note for this day").color(colors.muted);
        let field = TextEdit::multiline(&mut note).id_salt(day).hint_text(hint).margin(vec2(12.0, 10.0)).desired_rows(2);
        let field = ui.add(field.desired_width(f32::INFINITY));
        if std::mem::take(&mut state.focus_note) {
            field.request_focus();
        }
        if field.changed() {
            note.truncate(goal::take_utf16(&note, goal::DAY_NOTE_MAX).len());
            store.update(|list| goal::set_day_note(list, &id, day, &note, today));
            stored = store.goals().iter().find(|g| g.id == id).map(|g| stored_note(g, day)).unwrap_or_default();
        }
    }
    ui.add_space(12.0);
    let mut leave = false;
    ui.horizontal(|ui| {
        if ui.button("Edit").clicked() {
            if let Some(draft) = Draft::edit(&store.goals(), &id) {
                state.page = Page::Editor(Box::new(draft));
                leave = true;
            }
        }
        if ui.button("Archive").clicked() {
            state.archive(store, &id, time);
            leave = true;
        }
        if ui.button(RichText::new("Delete").color(colors.error)).clicked() {
            state.delete(store, &id, time);
            leave = true;
        }
    });
    if !leave {
        state.page = match picked {
            Some(day) => open_days(goal, month, day),
            None => Page::Days { id, month, day, note, stored },
        };
    }
}

fn settings(ui: &mut Ui, state: &mut GoalsState, store: &Store, net: Option<&Server>) {
    if title_with_back(ui, "Settings") {
        state.problem = None;
        state.code = None;
        return;
    }
    let on = store.settings().start_at_login == Some(true);
    if editor::tick_box(ui, on, "Start OmniDot when I log in") {
        state.problem = set_start_at_login(store, !on);
    }
    if let Some(problem) = &state.problem {
        ui.colored_label(theme::palette(ui.ctx()).error, problem);
    }
    if let Some(net) = net {
        ui.add_space(16.0);
        ui.label(RichText::new("Phone").size(13.0).color(theme::palette(ui.ctx()).muted));
        phone(ui, state, net);
    }
    state.page = Page::Settings;
}

fn phone(ui: &mut Ui, state: &mut GoalsState, net: &Server) {
    let colors = theme::palette(ui.ctx());
    let status = net.status();
    match status.phone_is_newer {
        Some(true) => drop(ui.colored_label(colors.error, "Your phone has a newer OmniDot. Update OmniDot on this computer.")),
        Some(false) => drop(ui.colored_label(colors.error, "Update OmniDot on your phone, then try again.")),
        None => {}
    }
    if let Some(name) = status.phone {
        state.code = None;
        if let Some(number) = status.number {
            ui.label("Pairing over Bluetooth. Does your phone show this number?");
            ui.label(RichText::new(format!("{number:06}")).font(theme::heading()));
            ui.horizontal(|ui| {
                if ui.add(egui::Button::new(RichText::new("Yes, pair").color(colors.on_accent)).fill(colors.accent)).clicked() {
                    net.answer_question(true);
                }
                if ui.button("No").clicked() {
                    net.answer_question(false);
                }
            });
            ui.add_space(12.0);
        }
        let synced = net::synced_text(status.last_sync, now());
        ui.label(if status.connected { format!("Connected to {name}") } else { format!("Paired with {name}") });
        ui.label(RichText::new(synced).size(13.0).color(colors.muted));
        if status.nearby {
            ui.label(RichText::new("Also syncs over Bluetooth when your phone is near").size(13.0).color(colors.muted));
        }
        ui.ctx().request_repaint_after_secs(30.0);
        if ui.button("Forget this phone").clicked() {
            net.forget();
        }
        return;
    }
    if !status.listening {
        ui.label("OmniDot could not open a port for your phone. Close other copies and start it again.");
        return;
    }
    let mut wanted = false;
    match &state.code {
        Some(code) if net.code_is_valid() => {
            ui.label("On your phone, open OmniDot, then Settings, Computers, Add a computer. Scan this:");
            draw_code(ui, code);
            if ui.button("Copy as text").clicked() {
                ui.ctx().copy_text(code.text.clone());
            }
            ui.add_space(4.0);
            let help = "If it does not connect: use the same Wi-Fi on both (guest and office networks often block this), and \
                let port 47816 through this computer's firewall.";
            ui.label(RichText::new(help).size(13.0).color(colors.muted));
            // Wakes up to notice that the code has expired.
            ui.ctx().request_repaint_after_secs(5.0);
        }
        Some(_) => {
            ui.label("This code has expired.");
            wanted = ui.button("Show a new code").clicked();
        }
        None => {
            ui.label(RichText::new("Keep your goals the same here and on your phone, over your own Wi-Fi.").color(colors.muted));
            wanted = ui.button("Connect your phone").clicked();
        }
    }
    if wanted {
        state.code = net.new_code().and_then(|text| {
            let code = QrCode::new(&text).ok()?;
            let squares = code.to_colors().into_iter().map(|c| c == qrcode::Color::Dark).collect();
            Some(Code { squares, width: code.width(), text })
        });
    }
}

fn draw_code(ui: &mut Ui, code: &Code) {
    const QUIET: usize = 4;
    let across = code.width + 2 * QUIET;
    // Whole screen pixels per square keep the edges sharp for the camera.
    let pixel = ui.ctx().pixels_per_point();
    let size = (300.0 * pixel / across as f32).floor().max(1.0) / pixel;
    let (rect, _) = ui.allocate_exact_size(egui::Vec2::splat(size * across as f32), Sense::hover());
    ui.painter().rect_filled(rect, 8, egui::Color32::WHITE);
    for (i, _) in code.squares.iter().enumerate().filter(|(_, dark)| **dark) {
        let at = vec2((i % code.width + QUIET) as f32, (i / code.width + QUIET) as f32) * size;
        ui.painter().rect_filled(Rect::from_min_size(rect.min + at, egui::Vec2::splat(size)), 0, egui::Color32::BLACK);
    }
}

/// Returns what went wrong, if anything.
pub fn set_start_at_login(store: &Store, on: bool) -> Option<String> {
    match platform::set_start_at_login(on) {
        Ok(()) => {
            store.update_settings(|s| s.start_at_login = Some(on));
            None
        }
        Err(e) => Some(format!("Could not change this: {e}")),
    }
}

pub fn empty_text(store: &Store) -> &'static str {
    copy::empty_state(&store.goals())
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::goal::tests::{day, goal};

    const TODAY: &str = "2026-10-12";

    fn store(goals: Vec<Goal>) -> (tempfile::TempDir, Store) {
        let dir = tempfile::tempdir().unwrap();
        let store = Store::open(dir.path()).unwrap();
        store.update(|_| goals);
        (dir, store)
    }

    #[test]
    fn undoing_a_delete_restores_everything_in_place() {
        let today = day(TODAY);
        let b = Goal { check_ins: [today].into(), check_in_at: [(today, 5)].into(), day_notes: [(today, "Rainy".into())].into(), ..goal("b") };
        let before = vec![goal("a"), b, goal("c")];
        let (_dir, store) = store(before.clone());
        let mut state = GoalsState::default();
        state.delete(&store, "b", 0.0);
        assert_eq!(store.goals().len(), 2);
        state.undo(&store);
        assert_eq!(*store.goals(), before);
    }

    #[test]
    fn undoing_an_archive_keeps_changes_made_since() {
        let (_dir, store) = store(vec![goal("a")]);
        let mut state = GoalsState::default();
        state.archive(&store, "a", 0.0);
        assert!(store.goals()[0].archived);
        store.update(|mut list| {
            list[0].title = "From the phone".into();
            list
        });
        state.undo(&store);
        assert_eq!(*store.goals(), vec![Goal { title: "From the phone".into(), ..goal("a") }]);
    }

    /// Draws `state` at `time`, clicking whatever is at `click`.
    fn frame(ctx: &egui::Context, state: &mut GoalsState, store: &Store, time: f64, click: Option<egui::Pos2>) {
        let screen_rect = Some(Rect::from_min_size(egui::Pos2::ZERO, vec2(420.0, 640.0)));
        let button = |pos, pressed| egui::Event::PointerButton {
            pos,
            button: egui::PointerButton::Primary,
            pressed,
            modifiers: Default::default(),
        };
        let steps = match click {
            Some(p) => vec![vec![egui::Event::PointerMoved(p)], vec![button(p, true)], vec![button(p, false)]],
            None => vec![vec![]],
        };
        for events in steps {
            let input = egui::RawInput { events, screen_rect, time: Some(time), ..Default::default() };
            let _ = ctx.run_ui(input, |ui| show(ui, state, store, None, day(TODAY)));
        }
    }

    #[test]
    fn row_buttons_tick_edit_delete_and_open() {
        let ctx = egui::Context::default();
        theme::install(&ctx, true);
        let (_dir, store) = store(vec![goal("a"), goal("b")]);
        let mut state = GoalsState::default();
        frame(&ctx, &mut state, &store, 0.0, None);
        let y = 20.0 + 36.0 + 8.0 + 12.0 + 8.0 + 28.0;
        frame(&ctx, &mut state, &store, 0.1, Some(pos2(42.0, y)));
        assert!(store.goals()[0].check_ins.contains(&day(TODAY)), "tick");
        frame(&ctx, &mut state, &store, 0.2, Some(pos2(150.0, y)));
        assert!(matches!(&state.page, Page::Days { id, .. } if id == "a"), "open");
        frame(&ctx, &mut state, &store, 0.3, None);
        state.page = Page::List;
        frame(&ctx, &mut state, &store, 0.4, Some(pos2(338.0, y)));
        assert!(matches!(state.page, Page::Editor(_)), "edit");
        frame(&ctx, &mut state, &store, 0.5, None);
        state.page = Page::List;
        frame(&ctx, &mut state, &store, 0.6, Some(pos2(374.0, y)));
        assert_eq!(store.goals().iter().map(|g| g.id.as_str()).collect::<Vec<_>>(), ["b"], "delete");
        frame(&ctx, &mut state, &store, 5.0, None);
        assert!(state.undo.is_some());
        frame(&ctx, &mut state, &store, 7.0, None);
        assert!(state.undo.is_none(), "undo ends after 6 s");
        state.page = Page::Settings;
        frame(&ctx, &mut state, &store, 8.0, None);
        assert!(matches!(state.page, Page::Settings));
    }

    #[test]
    fn a_note_opened_from_the_widget_can_be_typed_at_once() {
        let ctx = egui::Context::default();
        theme::install(&ctx, true);
        let (_dir, store) = store(vec![goal("a")]);
        let today = day(TODAY);
        let mut state = GoalsState { page: open_days(&goal("a"), today, today), focus_note: true, ..Default::default() };
        frame(&ctx, &mut state, &store, 0.0, None);
        let screen_rect = Some(Rect::from_min_size(egui::Pos2::ZERO, vec2(440.0, 680.0)));
        let input = egui::RawInput { events: vec![egui::Event::Text("Rainy".into())], screen_rect, ..Default::default() };
        let _ = ctx.run_ui(input, |ui| show(ui, &mut state, &store, None, today));
        assert_eq!(store.goals()[0].day_notes[&today], "Rainy");
    }

    #[test]
    fn a_note_from_the_phone_replaces_the_one_on_screen() {
        let ctx = egui::Context::default();
        theme::install(&ctx, true);
        let (_dir, store) = store(vec![goal("a")]);
        let today = day(TODAY);
        let mut state = GoalsState { page: open_days(&goal("a"), today, today), focus_note: true, ..Default::default() };
        frame(&ctx, &mut state, &store, 0.0, None);
        let mut write = |text: &str| {
            let screen_rect = Some(Rect::from_min_size(egui::Pos2::ZERO, vec2(440.0, 680.0)));
            let input = egui::RawInput { events: vec![egui::Event::Text(text.into())], screen_rect, ..Default::default() };
            let _ = ctx.run_ui(input, |ui| show(ui, &mut state, &store, None, today));
            store.goals()[0].day_notes[&today].clone()
        };
        write("Rainy ");
        assert_eq!(write("day"), "Rainy day", "the space is not lost while typing");
        store.update(|list| goal::set_day_note(list, "a", today, "From the phone", today));
        assert_eq!(write("!"), "From the !phone", "typed where the cursor was");
    }
}
