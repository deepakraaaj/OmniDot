//! The goals window: list, one goal's days, adding and editing, and settings.

use std::sync::Arc;

use chrono::NaiveDate;
use eframe::egui::{
    self,
    text::{LayoutJob, TextWrapping},
    containers::scroll_area::{DragScroll, ScrollSource},
    epaint::Shadow,
    pos2, vec2, Align, Align2, Color32, CursorIcon, Frame, Id, Layout, Rect, RichText, ScrollArea, Sense, Stroke, StrokeKind, TextEdit, Ui, UiBuilder,
    Vec2, ViewportCommand, ViewportId, WidgetInfo, WidgetType,
};

use qrcode::QrCode;

use super::{
    editor::{self, icon_button, Draft},
    flows, icons, theme,
    widget::{self, MARGIN},
};
use crate::{
    copy, days,
    goal::{self, Goal},
    net::{self, Server},
    platform,
    store::Store,
    system::Flows,
};

const UNDO_SECONDS: f64 = 6.0;
const WIDTH: f32 = 400.0;
const RADIUS: u8 = 20;
/// The top of the window moves it.
const HANDLE: f32 = 60.0;
/// Room for the question about deleting, when the list is shorter than that.
const CONFIRM_HEIGHT: f32 = 220.0;

pub fn viewport() -> ViewportId {
    ViewportId::from_hash_of("goals")
}

/// The window before its content has been measured.
pub fn first_size() -> Vec2 {
    vec2(WIDTH, 480.0) + Vec2::splat(2.0 * MARGIN)
}

pub enum Page {
    List,
    Editor(Box<Draft>),
    /// One goal's month. The note is kept here while it is typed; `stored` tells when the phone has changed it.
    Days { id: String, month: NaiveDate, day: NaiveDate, note: String, stored: String },
    Settings,
    Flows,
    Flow(Box<flows::Draft>),
}

struct Undo {
    text: &'static str,
    goal: Goal,
    index: usize,
    until: f64,
}

/// The question before a goal or workflow is deleted.
struct Confirm {
    id: String,
    /// A workflow, not a goal.
    flow: bool,
    /// Not drawn yet, so "Cancel" still has to get the keyboard.
    new: bool,
}

pub struct GoalsState {
    pub page: Page,
    /// Put the cursor in the day's note once it is on screen.
    pub focus_note: bool,
    undo: Option<Undo>,
    confirm: Option<Confirm>,
    /// The shelf of ready-made workflows that is open.
    category: usize,
    /// Height of the page and the undo bar when last drawn.
    height: Option<f32>,
    /// The window size last asked for, and the real size at that moment.
    size: (Vec2, Vec2),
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
        Self { page: Page::List, focus_note: false, undo: None, confirm: None, category: 0, height: None, size: Default::default(), problem: None, code: None }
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
    fn ask_delete(&mut self, id: &str) {
        self.confirm = Some(Confirm { id: id.into(), flow: false, new: true });
    }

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

pub fn show(ui: &mut Ui, state: &mut GoalsState, store: &Store, net: Option<&Server>, flows: Option<&Arc<Flows>>, today: NaiveDate) {
    let time = ui.input(|i| i.time);
    let colors = theme::palette(ui.ctx());
    let window = ui.max_rect().shrink(MARGIN);
    // As tall as the content, also in the moment before the window itself has that size.
    let full = window.with_max_y(state.height.map_or(window.max.y, |h| window.max.y.min(window.min.y + h)));
    let shadow = Shadow { offset: [0, 8], blur: 24, spread: 0, color: colors.shadow };
    ui.painter().add(shadow.as_shape(full, RADIUS));
    ui.painter().rect(full, RADIUS, colors.background, Stroke::new(1.0, colors.line), StrokeKind::Inside);
    // Added first, so buttons on top of it win the pointer. Senses clicks so that a drag only starts once the pointer
    // moves: pressing a button must not move the window.
    let handle = ui.interact(full.with_max_y(full.min.y + HANDLE), Id::new("move window"), Sense::click_and_drag());
    if handle.drag_started() {
        ui.ctx().send_viewport_cmd(ViewportCommand::StartDrag);
        // The window manager keeps the release to itself, so without this the button would seem held down afterwards.
        ui.ctx().stop_dragging();
        ui.input_mut(|i| i.pointer = Default::default());
    }
    // Asked first, so that Escape closes the question and not also the page behind it.
    confirm_delete(ui, state, store, flows, time);
    let undo_height = if state.undo.is_some() { 56.0 } else { 0.0 };
    let page = Rect::from_min_max(full.min, pos2(full.max.x, full.max.y - undo_height));
    let wheel_only = ScrollSource { drag: DragScroll::Never, ..ScrollSource::ALL };
    let content = ui.scope_builder(UiBuilder::new().max_rect(page), |ui| {
        ScrollArea::vertical().auto_shrink(false).scroll_source(wheel_only).show(ui, |ui| {
            Frame::new().inner_margin(20.0).show(ui, |ui| {
                ui.set_width(ui.available_width().min(560.0));
                // Taken out while drawing, so a page can switch to another one.
                match std::mem::replace(&mut state.page, Page::List) {
                    Page::List => list(ui, state, store, flows, today),
                    Page::Editor(draft) => edit(ui, state, store, draft, time),
                    Page::Days { id, month, day, note, stored } => one_goal(ui, state, store, today, time, (id, month, day, note, stored)),
                    Page::Settings => settings(ui, state, store, net, flows),
                    Page::Flows => flow_list(ui, state, flows),
                    Page::Flow(draft) => flow(ui, state, flows, draft),
                }
            });
        })
        .content_size
        .y
    });
    fit_window(ui, state, content.inner + undo_height);
    if state.confirm.is_some() {
        ui.painter().rect_filled(full, RADIUS, Color32::from_black_alpha(110));
    }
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

/// Makes the window as tall as its content, up to most of the screen; more than that scrolls.
fn fit_window(ui: &Ui, state: &mut GoalsState, content: f32) {
    let screen = ui.input(|i| i.viewport().monitor_size).map_or(900.0, |s| s.y);
    let least = if state.confirm.is_some() { CONFIRM_HEIGHT } else { 0.0 };
    let height = content.max(least).min(screen * 0.9 - 2.0 * MARGIN).ceil();
    if state.height != Some(height) {
        state.height = Some(height);
        ui.ctx().request_repaint();
    }
    let size = vec2(WIDTH, height) + Vec2::splat(2.0 * MARGIN);
    let actual = ui.ctx().viewport_rect().size();
    // Asks once per change, so a refused size does not repeat forever.
    if (size, actual) != state.size {
        state.size = (size, actual);
        if (size - actual).abs().max_elem() > 1.0 {
            ui.ctx().send_viewport_cmd(ViewportCommand::InnerSize(size));
        }
    }
}

fn close_button(ui: &mut Ui) {
    if icon_button(ui, icons::CLOSE, "Close").clicked() {
        ui.ctx().send_viewport_cmd(ViewportCommand::Close);
    }
}

fn confirm_delete(ui: &mut Ui, state: &mut GoalsState, store: &Store, flows: Option<&Arc<Flows>>, time: f64) {
    let Some(Confirm { id, flow, new }) = state.confirm.take() else { return };
    let goals = store.goals();
    // Gone when the phone deleted it.
    let name = if flow {
        flows.and_then(|f| f.list().into_iter().find(|f| f.id == id)).map(|f| f.name)
    } else {
        goals.iter().find(|g| g.id == id).map(|g| g.title.clone())
    };
    let Some(name) = name else { return };
    let colors = theme::palette(ui.ctx());
    let escape = ui.input_mut(|i| i.consume_key(egui::Modifiers::NONE, egui::Key::Escape));
    let frame = Frame::new().fill(colors.background).stroke(Stroke::new(1.0, colors.line)).corner_radius(16).inner_margin(20.0);
    let modal = egui::Modal::new(Id::new("confirm delete")).frame(frame).backdrop_color(Color32::TRANSPARENT).show(ui.ctx(), |ui| {
        ui.set_width(280.0);
        ui.label(RichText::new(if flow { "Delete this workflow?" } else { "Delete this goal?" }).font(theme::count()));
        ui.label(name);
        if !flow {
            ui.label(RichText::new("Its ticked days and notes are deleted too.").size(13.0).color(colors.muted));
        }
        ui.add_space(8.0);
        ui.horizontal(|ui| {
            let cancel = ui.button("Cancel");
            if new {
                cancel.request_focus();
            }
            let delete = egui::Button::new(RichText::new("Delete").color(colors.background)).fill(colors.error);
            (cancel.clicked(), ui.add(delete).clicked())
        })
        .inner
    });
    let (cancel, delete) = modal.inner;
    if delete && flow {
        let delete = |f: &Arc<Flows>| {
            f.stop(&id);
            f.update(|list| list.retain(|f| f.id != id))
        };
        if let Some(Err(e)) = flows.map(delete) {
            eprintln!("omnidot-desktop: workflows: {e}");
        }
        state.page = Page::Flows;
    } else if delete {
        state.delete(store, &id, time);
    } else if !(cancel || escape || modal.backdrop_response.clicked()) {
        state.confirm = Some(Confirm { id, flow, new: false });
    }
}

/// A page's title with a back arrow. Returns true when going back.
fn title_with_back(ui: &mut Ui, title: &str) -> bool {
    let escape = ui.input(|i| i.key_pressed(egui::Key::Escape));
    let clicked = ui.horizontal(|ui| {
        let clicked = icon_button(ui, icons::BACK, "Back").clicked();
        ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
            close_button(ui);
            ui.with_layout(Layout::left_to_right(Align::Center), |ui| {
                ui.add(egui::Label::new(RichText::new(title).font(theme::heading())).selectable(false).truncate());
            });
        });
        clicked
    });
    ui.add_space(8.0);
    clicked.inner || escape
}

fn list(ui: &mut Ui, state: &mut GoalsState, store: &Store, flows: Option<&Arc<Flows>>, today: NaiveDate) {
    let colors = theme::palette(ui.ctx());
    let goals = store.goals();
    let rows = copy::widget_model(&goals, today);
    let done = rows.iter().filter(|r| r.done).count();
    let (title, line) = if rows.is_empty() { ("Goals".into(), "") } else { copy::header(done, rows.len(), today) };
    ui.horizontal(|ui| {
        ui.add(egui::Label::new(RichText::new(title).font(theme::heading())).selectable(false));
        ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
            close_button(ui);
            if icon_button(ui, icons::SETTINGS, "Settings").clicked() {
                state.page = Page::Settings;
            }
            if ui.add(egui::Button::new(RichText::new("New goal").color(colors.on_accent)).fill(colors.accent)).clicked() {
                state.page = Page::Editor(Box::new(Draft::new(&goals, today)));
            }
        });
    });
    if !rows.is_empty() {
        ui.label(RichText::new(line).size(13.0).color(colors.muted));
    }
    ui.add_space(12.0);
    if goals.iter().all(|g| g.archived) {
        ui.label(RichText::new("No goals yet. Add a small habit, a medium goal, or a big dream.").color(colors.muted));
    }
    ui.scope(|ui| {
        ui.spacing_mut().item_spacing.y = 2.0;
        for (index, goal) in goals.iter().enumerate().filter(|(_, g)| !g.archived) {
            let [_, r, g, b] = copy::color_of(goal, index).to_be_bytes();
            goal_row(ui, state, store, goal, Color32::from_rgb(r, g, b), today);
        }
    });
    if let Some(flows) = flows {
        ui.add_space(4.0);
        ui.separator();
        if flows::entry(ui, flows) {
            state.page = Page::Flows;
        }
    }
    if goals.iter().any(|g| g.archived) {
        ui.add_space(20.0);
        ui.label(RichText::new("Archived").size(13.0).color(colors.muted));
        for goal in goals.iter().filter(|g| g.archived) {
            ui.horizontal(|ui| {
                ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                    if icon_button(ui, icons::BIN, "Delete").clicked() {
                        state.ask_delete(&goal.id);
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

/// Counts only the days that were kept, never the ones that were missed.
fn days_done(goal: &Goal, today: NaiveDate) -> String {
    match days::progress(goal, today).0 {
        _ if today < goal.start => format!("Starts {}", goal.start.format("%-d %b")),
        0 if goal.can_check_in(today, today) => "Start today".into(),
        0 => String::new(),
        1 => "1 day done".into(),
        kept => format!("{kept} days done"),
    }
}

fn goal_row(ui: &mut Ui, state: &mut GoalsState, store: &Store, goal: &Goal, color: Color32, today: NaiveDate) {
    let colors = theme::palette(ui.ctx());
    let mut job = LayoutJob::simple(goal.title.clone(), theme::body(15.0), colors.text, 0.0);
    job.wrap = TextWrapping { max_width: ui.available_width() - 46.0 - 112.0, max_rows: 3, ..Default::default() };
    let title = ui.painter().layout_job(job);
    let height = title.size().y + 26.0;
    let (rect, row) = ui.allocate_exact_size(vec2(ui.available_width(), height), Sense::click());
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
        // Goal colours are light in both themes, so the check on them is always dark.
        widget::paint_tick(ui.painter(), tick_rect.center(), t, color, color, theme::DARK.on_accent);
    }

    ui.painter().galley(rect.min + vec2(46.0, 13.0), title, colors.text);
    let about = match days::current_streak(goal, today) {
        streak if streak > 1 => format!("{streak} in a row"),
        _ => days_done(goal, today),
    };

    let [pencil, bin] = [(60.0, "edit", "Edit"), (20.0, "delete", "Delete")].map(|(x, key, name)| {
        let area = Rect::from_center_size(pos2(rect.right() - x, rect.center().y), vec2(36.0, 36.0));
        let button = ui.interact(area, Id::new((key, &goal.id)), Sense::click()).on_hover_text(name);
        button.widget_info(|| WidgetInfo::labeled(WidgetType::Button, true, format!("{name} {}", goal.title)));
        button.on_hover_cursor(CursorIcon::PointingHand)
    });
    // The buttons take the place of the days while the row is in use.
    if ui.rect_contains_pointer(rect) || [&row, &tick, &pencil, &bin].iter().any(|r| r.has_focus()) {
        icons::paint(ui.painter(), &pencil, colors, false, icons::PENCIL);
        icons::paint(ui.painter(), &bin, colors, false, icons::BIN);
    } else {
        let at = rect.right_center() - vec2(10.0, 0.0);
        ui.painter().text(at, Align2::RIGHT_CENTER, about, theme::body(13.0), colors.muted);
    }

    if pencil.clicked() {
        if let Some(draft) = Draft::edit(&store.goals(), &goal.id) {
            state.page = Page::Editor(Box::new(draft));
        }
    } else if bin.clicked() {
        state.ask_delete(&goal.id);
    } else if tick.on_hover_cursor(CursorIcon::PointingHand).clicked() {
        store.update(|list| goal::toggle(list, &goal.id, today, today, now()));
    } else if row.on_hover_cursor(CursorIcon::PointingHand).clicked() {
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
    let done = days_done(goal, today);
    ui.label(match days::current_streak(goal, today) {
        streak if streak > 1 => format!("{done}, {streak} in a row"),
        _ => done,
    });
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
            state.ask_delete(&id);
        }
    });
    if !leave {
        state.page = match picked {
            Some(day) => open_days(goal, month, day),
            None => Page::Days { id, month, day, note, stored },
        };
    }
}

fn flow_list(ui: &mut Ui, state: &mut GoalsState, flows: Option<&Arc<Flows>>) {
    let Some(flows) = flows else { return };
    if title_with_back(ui, "Workflows") {
        return;
    }
    state.page = match flows::list(ui, flows, &mut state.category) {
        flows::Next::Edit(draft) => Page::Flow(draft),
        _ => Page::Flows,
    };
}

fn flow(ui: &mut Ui, state: &mut GoalsState, flows: Option<&Arc<Flows>>, mut draft: Box<flows::Draft>) {
    let Some(flows) = flows else { return };
    state.page = Page::Flows;
    // Deleted after the question.
    let gone = !draft.is_new() && flows.list().iter().all(|f| f.id != draft.id());
    if gone || title_with_back(ui, if draft.is_new() { "New workflow" } else { "Edit workflow" }) {
        return;
    }
    let next = draft.show(ui, flows);
    if let flows::Next::AskDelete(id) = &next {
        state.confirm = Some(Confirm { id: id.clone(), flow: true, new: true });
    }
    if !matches!(next, flows::Next::Done) {
        state.page = Page::Flow(draft);
    }
}

fn settings(ui: &mut Ui, state: &mut GoalsState, store: &Store, net: Option<&Server>, flows: Option<&Arc<Flows>>) {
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
    if let Some(flows) = flows {
        flows::voice(ui, store, flows);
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
            let _ = ctx.run_ui(input, |ui| show(ui, state, store, None, None, day(TODAY)));
        }
    }

    fn press(ctx: &egui::Context, state: &mut GoalsState, store: &Store, time: f64, key: egui::Key) {
        let screen_rect = Some(Rect::from_min_size(egui::Pos2::ZERO, vec2(420.0, 640.0)));
        for pressed in [true, false] {
            let event = egui::Event::Key { key, physical_key: None, pressed, repeat: false, modifiers: Default::default() };
            let input = egui::RawInput { events: vec![event], screen_rect, time: Some(time), ..Default::default() };
            let _ = ctx.run_ui(input, |ui| show(ui, state, store, None, None, day(TODAY)));
        }
    }

    #[test]
    fn window_height_follows_the_content() {
        let ctx = egui::Context::default();
        theme::install(&ctx, true);
        let height = |goals: usize| {
            let (_dir, store) = store((0..goals).map(|i| goal(&i.to_string())).collect());
            let mut state = GoalsState::default();
            for i in 0..3 {
                frame(&ctx, &mut state, &store, i as f64, None);
            }
            state.height.unwrap()
        };
        let (two, seven) = (height(2), height(7));
        assert!((220.0..240.0).contains(&(seven - two)), "five more rows: {two} to {seven}");
        assert_eq!(height(60), (900.0 * 0.9 - 2.0 * MARGIN).ceil(), "a long list scrolls");
    }

    #[test]
    fn a_goal_counts_what_was_done_not_what_was_missed() {
        let today = day(TODAY);
        let with = |ticks: &[&str]| Goal { check_ins: ticks.iter().map(|d| day(d)).collect(), ..goal("a") };
        assert_eq!(days_done(&with(&[]), today), "Start today");
        assert_eq!(days_done(&with(&["2026-10-02"]), today), "1 day done");
        assert_eq!(days_done(&with(&["2026-10-02", "2026-10-05"]), today), "2 days done");
        assert_eq!(days_done(&Goal { start: day("2026-10-20"), ..goal("a") }, today), "Starts 20 Oct");
        assert_eq!(days_done(&Goal { end: Some(day("2026-10-05")), ..goal("a") }, today), "");
    }

    #[test]
    fn escape_closes_the_question_but_not_the_page() {
        let ctx = egui::Context::default();
        theme::install(&ctx, true);
        let (_dir, store) = store(vec![goal("a")]);
        let mut state = GoalsState { page: open_days(&goal("a"), day(TODAY), day(TODAY)), ..Default::default() };
        state.ask_delete("a");
        frame(&ctx, &mut state, &store, 0.0, None);
        press(&ctx, &mut state, &store, 0.1, egui::Key::Escape);
        assert!(state.confirm.is_none() && store.goals().len() == 1);
        assert!(matches!(state.page, Page::Days { .. }), "still on the goal");
    }

    #[test]
    fn row_buttons_tick_edit_delete_and_open() {
        let ctx = egui::Context::default();
        theme::install(&ctx, true);
        let (_dir, store) = store(vec![goal("a"), goal("b")]);
        let mut state = GoalsState::default();
        frame(&ctx, &mut state, &store, 0.0, None);
        let at = |key: &str| ctx.read_response(Id::new((key, "a"))).unwrap().rect.center();
        frame(&ctx, &mut state, &store, 0.1, Some(at("tick")));
        assert!(store.goals()[0].check_ins.contains(&day(TODAY)), "tick");
        frame(&ctx, &mut state, &store, 0.2, Some(at("tick") + vec2(100.0, 0.0)));
        assert!(matches!(&state.page, Page::Days { id, .. } if id == "a"), "open");
        frame(&ctx, &mut state, &store, 0.3, None);
        state.page = Page::List;
        frame(&ctx, &mut state, &store, 0.4, Some(at("edit")));
        assert!(matches!(state.page, Page::Editor(_)), "edit");
        frame(&ctx, &mut state, &store, 0.5, None);
        state.page = Page::List;
        frame(&ctx, &mut state, &store, 0.6, Some(at("delete")));
        assert!(state.confirm.is_some() && store.goals().len() == 2, "delete asks first");
        frame(&ctx, &mut state, &store, 0.65, None);
        press(&ctx, &mut state, &store, 0.7, egui::Key::Enter);
        assert!(state.confirm.is_none() && store.goals().len() == 2, "Enter cancels");
        state.ask_delete("a");
        frame(&ctx, &mut state, &store, 0.8, None);
        press(&ctx, &mut state, &store, 0.9, egui::Key::Tab);
        press(&ctx, &mut state, &store, 1.0, egui::Key::Enter);
        assert_eq!(store.goals().iter().map(|g| g.id.as_str()).collect::<Vec<_>>(), ["b"], "delete");
        frame(&ctx, &mut state, &store, 5.0, None);
        assert!(state.undo.is_some());
        frame(&ctx, &mut state, &store, 7.5, None);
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
        let _ = ctx.run_ui(input, |ui| show(ui, &mut state, &store, None, None, today));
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
            let _ = ctx.run_ui(input, |ui| show(ui, &mut state, &store, None, None, today));
            store.goals()[0].day_notes[&today].clone()
        };
        write("Rainy ");
        assert_eq!(write("day"), "Rainy day", "the space is not lost while typing");
        store.update(|list| goal::set_day_note(list, "a", today, "From the phone", today));
        assert_eq!(write("!"), "From the !phone", "typed where the cursor was");
    }
}
