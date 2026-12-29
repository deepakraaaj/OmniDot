//! Workflows in the goals window: the ones in use, ready-made ones, and the page to change one.

use eframe::egui::{
    self, pos2, vec2, Align, Align2, Button, Color32, ComboBox, CursorIcon, DragValue, Frame, Id, Layout, Rect, RichText, Sense, TextEdit,
    Ui, WidgetInfo, WidgetType,
};

use std::sync::Arc;

use super::{
    editor::{self, icon_button},
    icons, theme, widget,
};
use crate::{
    copy,
    system::{self, App, Flows},
    workflow::{self, clock, parse_clock, Step, When, Workflow},
};

/// A workflow while it is being changed.
pub struct Draft {
    flow: Workflow,
    saved: bool,
    /// Times as typed, which may not be a time yet.
    at: String,
    after: String,
    search: String,
    apps: Vec<App>,
    wifi_now: Vec<String>,
    wifis: Vec<String>,
    projects: Vec<String>,
}

pub enum Next {
    Stay,
    Edit(Box<Draft>),
    Done,
    AskDelete(String),
}

impl Draft {
    pub fn new(mut flow: Workflow) -> Self {
        let saved = !flow.id.is_empty();
        if !saved {
            flow.id = editor::new_id();
        }
        let at = if let When::Time { at } = flow.when { clock(at) } else { "09:00".into() };
        let after = clock(flow.after.unwrap_or(21 * 60));
        let (wifi_now, wifis) = system::wifis();
        Self { saved, at, after, search: String::new(), apps: system::apps(), wifi_now, wifis, projects: system::projects(), flow }
    }

    pub fn id(&self) -> &str {
        &self.flow.id
    }

    pub fn is_new(&self) -> bool {
        !self.saved
    }
}

fn blank() -> Workflow {
    let mut flow = workflow::recipes("").remove(0).workflow;
    flow.name.clear();
    (flow.when, flow.steps) = (When::Unlock, vec![]);
    (flow.weekdays, flow.once_a_day) = (false, false);
    flow
}

fn color(category: usize) -> Color32 {
    let [_, r, g, b] = copy::PALETTE[category % copy::PALETTE.len()].to_be_bytes();
    Color32::from_rgb(r, g, b)
}

fn muted(ui: &Ui, text: impl Into<String>) -> RichText {
    RichText::new(text).size(13.0).color(theme::palette(ui.ctx()).muted)
}

/// A name with a line under it, that can be clicked. `right` is the room kept free at the end.
fn row(ui: &mut Ui, name: &str, about: &str, dot: Option<Color32>, right: f32) -> (Rect, bool) {
    let colors = theme::palette(ui.ctx());
    let left = if dot.is_some() { 30.0 } else { 12.0 };
    let width = ui.available_width() - left - right - 8.0;
    let title = widget::wrapped(ui.ctx(), name, 15.0, colors.text, width, 1);
    let line = widget::wrapped(ui.ctx(), about, 13.0, colors.muted, width, 2);
    let height = title.size().y + line.size().y + 20.0;
    let (rect, response) = ui.allocate_exact_size(vec2(ui.available_width(), height), Sense::click());
    response.widget_info(|| WidgetInfo::labeled(WidgetType::Button, true, format!("{name}. {about}")));
    icons::paint_state(ui.painter(), &response, colors, 11);
    let top = rect.min + vec2(left, 9.0);
    if let Some(dot) = dot {
        ui.painter().circle_filled(pos2(rect.left() + 15.0, top.y + title.size().y / 2.0), 4.0, dot);
    }
    let below = top + vec2(0.0, title.size().y + 2.0);
    ui.painter().galley(top, title, colors.text);
    ui.painter().galley(below, line, colors.muted);
    (rect, response.on_hover_cursor(CursorIcon::PointingHand).clicked())
}

/// A switch at the right end of `row`. Returns true when it was clicked.
fn switch(ui: &mut Ui, row: Rect, id: &str, name: &str, on: bool) -> bool {
    let colors = theme::palette(ui.ctx());
    let rect = Rect::from_center_size(pos2(row.right() - 30.0, row.center().y), vec2(36.0, 20.0));
    let response = ui.interact(rect.expand(6.0), Id::new(("switch", id)), Sense::click());
    response.widget_info(|| WidgetInfo::selected(WidgetType::Checkbox, true, on, name));
    let t = ui.ctx().animate_bool_with_time(response.id, on, 0.14);
    ui.painter().rect_filled(rect, 10, colors.ring.lerp_to_gamma(colors.accent, t));
    ui.painter().circle_filled(pos2(egui::lerp(rect.left() + 10.0..=rect.right() - 10.0, t), rect.center().y), 7.0, Color32::WHITE);
    if response.has_focus() {
        ui.painter().rect_stroke(rect.expand(3.0), 13, egui::Stroke::new(2.0, colors.accent), egui::StrokeKind::Inside);
    }
    response.on_hover_cursor(CursorIcon::PointingHand).clicked()
}

/// The page with all workflows. `category` is the shelf that is open.
pub fn list(ui: &mut Ui, flows: &Arc<Flows>, category: &mut usize) -> Next {
    let mut next = Next::Stay;
    let mine = flows.list();
    if mine.is_empty() {
        ui.label(muted(ui, "Let your laptop do things by itself. Pick one to start."));
    }
    ui.scope(|ui| {
        ui.spacing_mut().item_spacing.y = 2.0;
        for flow in &mine {
            let about = match flows.result(&flow.id) {
                Some(result) => format!("{}. {result}", flow.when.text()),
                None => flow.when.text(),
            };
            let busy = flows.is_running(&flow.id);
            let button = flow.when == When::Button;
            let (rect, clicked) = row(ui, &flow.name, &about, None, 64.0);
            if button {
                let at = Rect::from_center_size(pos2(rect.right() - 34.0, rect.center().y), vec2(52.0, 30.0));
                if ui.put(at, Button::new(if busy { "Stop" } else { "Run" }).wrap_mode(egui::TextWrapMode::Extend)).clicked() {
                    if busy {
                        flows.stop(&flow.id);
                    } else {
                        flows.run(flow.clone(), None);
                    }
                    continue;
                }
            } else if switch(ui, rect, &flow.id, &flow.name, flow.on) {
                save(flows, |list| list.iter_mut().filter(|f| f.id == flow.id).for_each(|f| f.on = !flow.on));
                if flow.on {
                    flows.stop(&flow.id);
                }
                continue;
            }
            if clicked {
                next = Next::Edit(Box::new(Draft::new(flow.clone())));
            }
        }
    });

    ui.add_space(14.0);
    ui.label(RichText::new("Ready to use").font(theme::count()));
    ui.horizontal_wrapped(|ui| {
        ui.spacing_mut().item_spacing = vec2(6.0, 6.0);
        ui.spacing_mut().button_padding = vec2(11.0, 6.0);
        ui.spacing_mut().interact_size.y = 30.0;
        for (i, name) in workflow::CATEGORIES.iter().enumerate() {
            if ui.add(Button::new(*name).selected(*category == i)).clicked() {
                *category = i;
            }
        }
    });
    ui.scope(|ui| {
        ui.spacing_mut().item_spacing.y = 2.0;
        for recipe in workflow::recipes("") {
            if recipe.category != workflow::CATEGORIES[*category] || mine.iter().any(|f| f.name == recipe.workflow.name) {
                continue;
            }
            let (rect, clicked) = row(ui, &recipe.workflow.name, recipe.about, Some(color(*category)), 24.0);
            let colors = theme::palette(ui.ctx());
            for line in icons::PLUS {
                let center = pos2(rect.right() - 18.0, rect.center().y);
                let points = line.iter().map(|&(x, y)| center + vec2(x, y)).collect();
                ui.painter().add(egui::Shape::line(points, egui::Stroke::new(1.5, colors.muted)));
            }
            if clicked {
                let mut draft = Draft::new(recipe.workflow);
                if let (When::WifiJoined { name } | When::WifiLeft { name }, Some(now)) = (&mut draft.flow.when, draft.wifi_now.first()) {
                    name.clone_from(now);
                }
                next = Next::Edit(Box::new(draft));
            }
        }
    });
    ui.add_space(6.0);
    if ui.add_sized(vec2(ui.available_width(), 38.0), Button::new("Make your own")).clicked() {
        next = Next::Edit(Box::new(Draft::new(blank())));
    }
    next
}

fn save(flows: &Flows, f: impl FnOnce(&mut Vec<Workflow>)) {
    if let Err(e) = flows.update(f) {
        eprintln!("omnidot-desktop: workflows: {e}");
    }
}

/// Everything "When" can be, with a sensible start value.
fn moments(wifi: &str) -> Vec<(&'static str, When)> {
    vec![
        ("I join a Wi-Fi", When::WifiJoined { name: wifi.into() }),
        ("I leave a Wi-Fi", When::WifiLeft { name: wifi.into() }),
        ("I unlock the laptop", When::Unlock),
        ("I lock the laptop", When::Lock),
        ("It is a certain time", When::Time { at: 540 }),
        ("Every few minutes", When::Every { minutes: 60 }),
        ("I come back from a break", When::Back),
        ("I plug in my phone", When::Phone),
        ("I sit too long", When::Sitting { minutes: 60 }),
        ("I plug in a monitor", When::Monitor),
        ("I plug in a USB drive", When::Drive),
        ("The charger goes in", When::PluggedIn),
        ("The charger comes out", When::Unplugged),
        ("The battery gets low", When::BatteryBelow { percent: 25 }),
        ("The battery is charged", When::BatteryAbove { percent: 80 }),
        ("A download finishes", When::Download),
        ("The disk gets full", When::DiskFull { percent: 90 }),
        ("Every goal is done", When::GoalsDone),
        ("I press Run", When::Button),
    ]
}

/// Everything a workflow can do.
fn abilities() -> Vec<(&'static str, Step)> {
    vec![
        ("Open apps", Step::Apps { ids: vec![] }),
        ("Open a project in VS Code", Step::Project { folder: String::new() }),
        ("Open links", Step::Links { text: String::new() }),
        ("Show a notification", Step::Notify { text: String::new() }),
        ("Say something aloud", Step::Say { text: String::new() }),
        ("Bring my goals to the front", Step::Checklist),
        ("Morning briefing", Step::Brief),
        ("Check for unpushed code", Step::OpenWork),
        ("Do not disturb", Step::DoNotDisturb { on: true }),
        ("Dark mode", Step::DarkMode { on: true }),
        ("Night light", Step::NightLight { on: true }),
        ("Sound", Step::Sound { on: false }),
        ("Microphone", Step::Microphone { on: false }),
        ("Power saver", Step::PowerSaver { on: true }),
        ("Wait", Step::Wait { minutes: 10 }),
        ("Volume", Step::Volume { percent: 50 }),
        ("Pause the music", Step::PauseMusic),
        ("Check a website", Step::CheckSite { url: String::new() }),
        ("Show my biggest folders", Step::BigFolders),
        ("Tidy downloads", Step::TidyDownloads),
        ("Lock the screen", Step::LockScreen),
        ("Run a command", Step::Command { line: String::new() }),
    ]
}

/// (name, Monday to Friday, one day)
fn days() -> [(&'static str, bool, Option<u8>); 10] {
    let one = |name, day| (name, false, Some(day));
    [
        ("Every day", false, None),
        ("Monday to Friday", true, None),
        one("Weekend", 7),
        one("Monday", 0),
        one("Tuesday", 1),
        one("Wednesday", 2),
        one("Thursday", 3),
        one("Friday", 4),
        one("Saturday", 5),
        one("Sunday", 6),
    ]
}

fn same_kind<T>(a: &T, b: &T) -> bool {
    std::mem::discriminant(a) == std::mem::discriminant(b)
}

fn field(text: &mut String, hint: &str, ui: &mut Ui, lines: usize) {
    let hint = RichText::new(hint).color(theme::palette(ui.ctx()).muted);
    let edit = if lines > 1 { TextEdit::multiline(text).desired_rows(lines) } else { TextEdit::singleline(text) };
    ui.add(edit.hint_text(hint).margin(vec2(12.0, 10.0)).desired_width(f32::INFINITY));
}

/// A time as text. Gives the time when it is one.
fn time_field(ui: &mut Ui, text: &mut String) -> Option<u16> {
    let time = parse_clock(text);
    let colors = theme::palette(ui.ctx());
    let color = if time.is_some() { colors.text } else { colors.error };
    let edit = ui.add(TextEdit::singleline(text).margin(vec2(12.0, 10.0)).desired_width(64.0).text_color(color));
    if let (true, Some(time)) = (edit.lost_focus(), time) {
        *text = clock(time);
    }
    time
}

impl Draft {
    /// Draws the fields and buttons.
    pub fn show(&mut self, ui: &mut Ui, flows: &Arc<Flows>) -> Next {
        let colors = theme::palette(ui.ctx());
        editor::label(ui, "Name");
        field(&mut self.flow.name, "Work mode", ui, 1);

        editor::label(ui, "When");
        self.when(ui);

        editor::label(ui, "Then");
        let mut remove = None;
        for i in 0..self.flow.steps.len() {
            if self.step(ui, i) {
                remove = Some(i);
            }
        }
        if let Some(i) = remove {
            self.flow.steps.remove(i);
        }
        ComboBox::from_id_salt("add step").selected_text("Add something to do").width(ui.available_width()).height(320.0).show_ui(ui, |ui| {
            for (name, step) in abilities() {
                if ui.selectable_label(false, name).clicked() {
                    self.flow.steps.push(step);
                }
            }
        });

        if self.flow.when != When::Button {
            editor::label(ui, "Only");
            let flow = &mut self.flow;
            ui.scope(|ui| {
                ui.spacing_mut().item_spacing.y = 0.0;
                let all = days();
                let now = all.iter().find(|(_, weekdays, day)| (*weekdays, *day) == (flow.weekdays, flow.day)).map_or("Every day", |d| d.0);
                ComboBox::from_id_salt("days").selected_text(now).width(ui.available_width()).height(320.0).show_ui(ui, |ui| {
                    for (name, weekdays, day) in all {
                        if ui.selectable_label(name == now, name).clicked() {
                            (flow.weekdays, flow.day) = (weekdays, day);
                        }
                    }
                });
                ui.add_space(6.0);
                flow.once_a_day ^= editor::tick_box(ui, flow.once_a_day, "The first time each day");
                flow.goals_left ^= editor::tick_box(ui, flow.goals_left, "If a goal is still open");
                if editor::tick_box(ui, flow.after.is_some(), "After a certain time") {
                    flow.after = if flow.after.is_some() { None } else { parse_clock(&self.after) };
                }
            });
            if flow.after.is_some() {
                if let Some(time) = time_field(ui, &mut self.after) {
                    flow.after = Some(time);
                }
            }
        }

        ui.add_space(10.0);
        let bad_time = matches!(self.flow.when, When::Time { .. }) && parse_clock(&self.at).is_none()
            || self.flow.after.is_some() && parse_clock(&self.after).is_none();
        let missing = if bad_time { Some("Write the time like 9:30") } else { self.flow.missing() };
        if let Some(note) = missing.map(str::to_owned).or_else(|| flows.result(&self.flow.id)) {
            ui.label(muted(ui, note));
        }
        let mut next = Next::Stay;
        ui.add_enabled_ui(missing.is_none(), |ui| {
            let half = (ui.available_width() - 8.0) / 2.0;
            ui.horizontal(|ui| {
                let busy = flows.is_running(&self.flow.id);
                if ui.add_sized(vec2(half, 40.0), Button::new(if busy { "Stop" } else { "Try it now" })).clicked() {
                    if busy {
                        flows.stop(&self.flow.id);
                    } else {
                        flows.run(self.flow.clone(), None);
                    }
                }
                let text = if self.saved { "Save" } else { "Turn on" };
                let button = Button::new(RichText::new(text).color(colors.on_accent)).fill(colors.accent);
                if ui.add_sized(vec2(half, 40.0), button).clicked() {
                    self.flow.name = self.flow.name.trim().into();
                    let mut flow = self.flow.clone();
                    flow.steps.retain(|s| !s.is_empty());
                    save(flows, |list| match list.iter_mut().find(|f| f.id == flow.id) {
                        // It may have run while this page was open.
                        Some(old) => *old = Workflow { last_run: old.last_run.take(), on: old.on, ..flow },
                        None => list.push(flow),
                    });
                    next = Next::Done;
                }
            });
        });
        if self.saved && ui.add(Button::new(RichText::new("Delete").color(colors.error)).frame(false)).clicked() {
            next = Next::AskDelete(self.flow.id.clone());
        }
        next
    }

    fn when(&mut self, ui: &mut Ui) {
        let wifi = self.wifi_now.first().map_or("", String::as_str);
        let all = moments(wifi);
        let current = all.iter().find(|(_, w)| same_kind(w, &self.flow.when)).map_or("", |(name, _)| name);
        ComboBox::from_id_salt("when").selected_text(current).width(ui.available_width()).height(320.0).show_ui(ui, |ui| {
            for (name, when) in all {
                if ui.selectable_label(name == current, name).clicked() {
                    self.flow.when = when;
                }
            }
        });
        match &mut self.flow.when {
            When::WifiJoined { name } | When::WifiLeft { name } => {
                let shown = if name.is_empty() { "Pick a Wi-Fi" } else { name.as_str() }.to_owned();
                ComboBox::from_id_salt("wifi").selected_text(shown).width(ui.available_width()).height(280.0).show_ui(ui, |ui| {
                    for one in self.wifi_now.iter().chain(self.wifis.iter().filter(|w| !self.wifi_now.contains(w))) {
                        let text = if self.wifi_now.contains(one) { format!("{one} (now)") } else { one.clone() };
                        if ui.selectable_label(name == one, text).clicked() {
                            name.clone_from(one);
                        }
                    }
                });
            }
            When::Time { at } => {
                if let Some(time) = time_field(ui, &mut self.at) {
                    *at = time;
                }
            }
            When::Sitting { minutes } => drop(ui.add(DragValue::new(minutes).range(5..=600).suffix(" minutes"))),
            When::Every { minutes } => drop(ui.add(DragValue::new(minutes).range(1..=1440).suffix(" minutes"))),
            When::BatteryBelow { percent } | When::BatteryAbove { percent } | When::DiskFull { percent } => {
                ui.add(DragValue::new(percent).range(5..=100).suffix("%"));
            }
            _ => {}
        }
    }

    /// One thing to do. Returns true to remove it.
    fn step(&mut self, ui: &mut Ui, index: usize) -> bool {
        let colors = theme::palette(ui.ctx());
        let step = &mut self.flow.steps[index];
        let name = abilities().into_iter().find(|(_, s)| same_kind(s, step)).map_or("", |(name, _)| name);
        let mut remove = false;
        let frame = Frame::new().stroke(egui::Stroke::new(1.0, colors.line)).corner_radius(12).inner_margin(egui::Margin { left: 12, right: 6, top: 4, bottom: 6 });
        frame.show(ui, |ui| {
            ui.push_id(index, |ui| {
                ui.horizontal(|ui| {
                    ui.label(name);
                    ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                        remove = icon_button(ui, icons::CLOSE, "Remove").clicked();
                        if let Step::DoNotDisturb { on }
                        | Step::DarkMode { on }
                        | Step::NightLight { on }
                        | Step::Sound { on }
                        | Step::Microphone { on }
                        | Step::PowerSaver { on } = step
                        {
                            ui.spacing_mut().interact_size.y = 28.0;
                            ui.spacing_mut().button_padding = vec2(12.0, 5.0);
                            for (text, value) in [("Off", false), ("On", true)] {
                                if ui.add(Button::new(text).selected(*on == value)).clicked() {
                                    *on = value;
                                }
                            }
                        }
                    });
                });
                let inner = ui.available_width() - 6.0;
                ui.scope(|ui| {
                    ui.set_max_width(inner);
                    match step {
                        Step::Apps { ids } => pick_apps(ui, ids, &mut self.search, &self.apps),
                        Step::Project { folder } => pick_project(ui, folder, &self.projects),
                        Step::Links { text } => field(text, "github.com\nmail.google.com", ui, 3),
                        Step::Notify { text } | Step::Say { text } => field(text, "What should it say?", ui, 1),
                        Step::CheckSite { url } => field(url, "mysite.com", ui, 1),
                        Step::Wait { minutes } => drop(ui.add(DragValue::new(minutes).range(1..=600).suffix(" minutes"))),
                        Step::Volume { percent } => drop(ui.add(DragValue::new(percent).range(0..=100).suffix("%"))),
                        Step::Command { line } => field(line, "cd ~/shop && docker compose up -d", ui, 1),
                        _ => {}
                    }
                });
            });
        });
        remove
    }
}

const LEFT_OFF: &str = "Where I left off";

fn pick_project(ui: &mut Ui, folder: &mut String, projects: &[String]) {
    let name = |path: &str| path.rsplit('/').next().unwrap_or(path).to_owned();
    let shown = if folder.is_empty() { LEFT_OFF.into() } else { name(folder) };
    ComboBox::from_id_salt("project").selected_text(shown).width(ui.available_width()).height(320.0).show_ui(ui, |ui| {
        if ui.selectable_label(folder.is_empty(), LEFT_OFF).clicked() {
            folder.clear();
        }
        for path in projects {
            if ui.selectable_label(folder == path, name(path)).on_hover_text(path).clicked() {
                folder.clone_from(path);
            }
        }
    });
}

fn repaint(ui: &Ui) -> impl FnOnce() + Send + 'static {
    let (ctx, window) = (ui.ctx().clone(), ui.ctx().viewport_id());
    move || ctx.request_repaint_of(window)
}

/// The voice in the settings.
pub fn voice(ui: &mut Ui, store: &crate::store::Store, flows: &Arc<Flows>) {
    ui.add_space(16.0);
    ui.label(muted(ui, "Voice"));
    if !flows.has_voices() {
        ui.label(muted(ui, "For natural voices, run desktop/packaging/install-voice.sh"));
        return;
    }
    let now = store.settings().voice.unwrap_or_else(|| system::VOICES[0].1.into());
    let all = system::VOICES.into_iter().chain([("Simple", "")]);
    let name = all.clone().find(|v| v.1 == now).map_or("", |v| v.0);
    let mut chosen = None;
    ui.horizontal(|ui| {
        ComboBox::from_id_salt("voice").selected_text(name).width(200.0).height(320.0).show_ui(ui, |ui| {
            for (name, key) in all {
                if ui.selectable_label(key == now, name).clicked() {
                    chosen = Some(key.to_owned());
                }
            }
        });
        if ui.add_enabled(!flows.is_trying_voice(), Button::new("Listen")).clicked() {
            flows.try_voice(repaint(ui));
        }
    });
    if let Some(key) = chosen {
        store.update_settings(|s| s.voice = Some(key.clone()));
        flows.set_voice(Some(key));
        flows.try_voice(repaint(ui));
    }
}

/// Programs to offer before anything is typed.
const COMMON: [&str; 12] = [
    "code", "terminal", "chrome", "firefox", "slack", "teams", "studio", "postman", "spotify", "files", "calendar", "whatsapp",
];

fn pick_apps(ui: &mut Ui, ids: &mut Vec<String>, search: &mut String, apps: &[App]) {
    let colors = theme::palette(ui.ctx());
    let name = |id: &String| apps.iter().find(|a| a.id == *id).map_or(id.clone(), |a| a.name.clone());
    ui.spacing_mut().button_padding = vec2(11.0, 6.0);
    ui.spacing_mut().interact_size.y = 30.0;
    ui.spacing_mut().item_spacing = vec2(6.0, 6.0);
    if !ids.is_empty() {
        ui.horizontal_wrapped(|ui| {
            let mut remove = None;
            for id in ids.iter() {
                let button = Button::new(RichText::new(name(id)).color(colors.on_accent)).fill(colors.accent);
                if ui.add(button).on_hover_text("Click to remove").clicked() {
                    remove = Some(id.clone());
                }
            }
            if let Some(id) = remove {
                ids.retain(|i| *i != id);
            }
        });
    }
    field(search, "Search your apps", ui, 1);
    let free = |a: &&App| !ids.contains(&a.id);
    let typed = search.trim().to_lowercase();
    let found: Vec<&App> = if typed.is_empty() {
        COMMON.iter().filter_map(|c| apps.iter().filter(free).find(|a| a.name.to_lowercase().split(' ').any(|w| w.starts_with(c)))).take(6).collect()
    } else {
        apps.iter().filter(free).filter(|a| a.name.to_lowercase().contains(&typed)).take(6).collect()
    };
    let mut add = None;
    ui.horizontal_wrapped(|ui| {
        let mut seen = std::collections::HashSet::new();
        for app in found.into_iter().filter(|a| seen.insert(&a.id)) {
            if ui.button(&app.name).clicked() {
                add = Some(app.id.clone());
            }
        }
    });
    if let Some(id) = add {
        ids.push(id);
        search.clear();
    }
}

/// The way in, at the bottom of the goals.
pub fn entry(ui: &mut Ui, flows: &Flows) -> bool {
    let colors = theme::palette(ui.ctx());
    let on = flows.list().iter().filter(|f| f.on && f.when != When::Button).count();
    let (rect, response) = ui.allocate_exact_size(vec2(ui.available_width(), 44.0), Sense::click());
    response.widget_info(|| WidgetInfo::labeled(WidgetType::Button, true, "Workflows"));
    icons::paint_state(ui.painter(), &response, colors, 11);
    ui.painter().text(rect.left_center() + vec2(12.0, 0.0), Align2::LEFT_CENTER, "Workflows", theme::body(15.0), colors.text);
    let about = if on == 0 { "Let the laptop do it".into() } else { format!("{on} on") };
    ui.painter().text(rect.right_center() - vec2(28.0, 0.0), Align2::RIGHT_CENTER, about, theme::body(13.0), colors.muted);
    let arrow = icons::NEXT[0].iter().map(|&(x, y)| pos2(rect.right() - 14.0, rect.center().y) + vec2(x, y) * 0.8).collect();
    ui.painter().add(egui::Shape::line(arrow, egui::Stroke::new(1.5, colors.muted)));
    response.on_hover_cursor(CursorIcon::PointingHand).clicked()
}
