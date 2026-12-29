#![cfg_attr(not(debug_assertions), windows_subsystem = "windows")]

mod bench;
mod bluetooth;
mod codec;
mod copy;
mod days;
mod goal;
mod net;
mod platform;
mod store;
mod sync;
mod system;
mod ui;
mod workflow;

use std::{
    sync::{
        atomic::{AtomicBool, Ordering::Relaxed},
        Arc, Mutex, OnceLock,
    },
    thread,
    time::Duration,
};

use bench::{Bench, Step};
use chrono::NaiveDate;
use eframe::egui::{self, ViewportCommand, ViewportId};
use net::Server;
use platform::{Command, Layer};
use store::Store;
use system::Flows;
use ui::{
    editor::Draft,
    goals::{self, GoalsState, Page},
    widget::{self, Action, View},
};

/// What both windows use.
struct Shared {
    store: Arc<Store>,
    /// Set once the windows exist.
    net: OnceLock<Server>,
    /// Not on systems where they were never tried.
    flows: Option<Arc<Flows>>,
    goals_open: AtomicBool,
    goals_state: Mutex<GoalsState>,
    reduced_motion: AtomicBool,
}

struct App {
    shared: Arc<Shared>,
    window: platform::Window,
    frames: u8,
    /// The size last asked for, and the window's real size at that moment.
    size: (egui::Vec2, egui::Vec2),
    bench: Option<Bench>,
    wheel: f32,
    /// The Bluetooth pairing number the goals window was last opened for.
    asked: Option<u32>,
}

fn now() -> i64 {
    chrono::Utc::now().timestamp_millis()
}

fn today() -> NaiveDate {
    chrono::Local::now().date_naive()
}

impl App {
    fn open_goals(&self, ctx: &egui::Context, page: Page) {
        self.shared.goals_state.lock().unwrap().page = page;
        self.shared.goals_open.store(true, Relaxed);
        ctx.send_viewport_cmd_to(goals::viewport(), ViewportCommand::Focus);
        ctx.request_repaint_of(goals::viewport());
        ctx.request_repaint();
    }

    fn act(&self, ctx: &egui::Context, action: Action) {
        let store = &self.shared.store;
        match action {
            Action::Toggle { id, date } => {
                store.update(|goals| goal::toggle(goals, &id, date, date, now()));
                ctx.request_repaint();
                ctx.request_repaint_of(goals::viewport());
            }
            Action::Pin(pinned) => {
                self.window.apply_layer(ctx, if pinned { Layer::Pinned } else { Layer::Desktop });
                store.update_settings(|s| s.pinned = pinned);
            }
            Action::Hide => self.window.hide(ctx),
            Action::DragStart => self.window.start_drag(ctx),
            Action::DragEnd => {
                if let Some((x, y)) = self.window.end_drag(ctx) {
                    store.update_settings(|s| (s.x, s.y) = (Some(x), Some(y)));
                }
            }
            Action::NewGoal => self.open_goals(ctx, Page::Editor(Box::new(Draft::new(&store.goals(), today())))),
            Action::Note(id) => {
                if let Some(goal) = store.goals().iter().find(|g| g.id == id) {
                    self.shared.goals_state.lock().unwrap().focus_note = true;
                    self.open_goals(ctx, goals::open_days(goal, today(), today()));
                }
            }
            Action::OpenGoals => self.open_goals(ctx, Page::List),
            Action::OpenSettings => self.open_goals(ctx, Page::Settings),
            Action::StartAtLogin(on) => {
                if let Some(problem) = goals::set_start_at_login(store, on) {
                    eprintln!("omnidot-desktop: {problem}");
                    store.update_settings(|s| s.start_at_login = Some(false));
                }
                ctx.request_repaint();
            }
        }
    }

    fn show_goals_window(&self, ctx: &egui::Context) {
        let builder = egui::ViewportBuilder::default()
            .with_title("OmniDot goals")
            .with_app_id("omnidot-desktop")
            .with_inner_size(goals::first_size())
            .with_decorations(false)
            .with_transparent(true)
            .with_resizable(false);
        let shared = self.shared.clone();
        ctx.show_viewport_deferred(goals::viewport(), builder, move |ui, _| {
            let before = shared.store.version();
            goals::show(ui, &mut shared.goals_state.lock().unwrap(), &shared.store, shared.net.get(), shared.flows.as_ref(), today());
            let closed = ui.input(|i| i.viewport().close_requested());
            if closed {
                shared.goals_open.store(false, Relaxed);
            }
            if closed || shared.store.version() != before {
                ui.ctx().request_repaint_of(ViewportId::ROOT);
                ui.ctx().request_repaint();
            }
        });
    }

    fn run_bench(&mut self, ctx: &egui::Context) {
        let Some(bench) = &mut self.bench else { return };
        ctx.request_repaint();
        match bench.step() {
            Step::Tick(row) => {
                let id = self.shared.store.goals()[row].id.clone();
                self.act(ctx, Action::Toggle { id, date: today() });
            }
            Step::Scroll(points) => self.wheel = points,
            Step::Nothing => {}
            Step::Finished => {
                bench.report();
                self.bench = None;
                ctx.send_viewport_cmd(ViewportCommand::Close);
            }
        }
    }
}

impl eframe::App for App {
    fn ui(&mut self, ui: &mut egui::Ui, _frame: &mut eframe::Frame) {
        let ctx = ui.ctx().clone();
        if self.frames < 2 {
            // GNOME ignores a layer that is only set before the window appears, so set it again on frame two.
            self.frames += 1;
            if self.frames == 2 {
                self.window.apply_layer(&ctx, self.window.layer());
            }
            ctx.request_repaint();
        }
        self.run_bench(&ctx);
        let shared = self.shared.clone();
        let today = today();
        let rows = copy::widget_model(&shared.store.goals(), today);
        let ask_login = self.bench.is_none() && shared.store.settings().start_at_login.is_none();
        let size = widget::window_size(widget::list_height(&ctx, &rows), ask_login);
        // At login the display scale can change after the window opens, which leaves the window at its old size.
        // Asks once per change, so a refused size does not repeat forever.
        let actual = ctx.viewport_rect().size();
        if (size, actual) != self.size {
            self.size = (size, actual);
            if (size - actual).abs().max_elem() > 1.0 {
                ctx.send_viewport_cmd(ViewportCommand::InnerSize(size));
            }
        }
        let status = shared.net.get().map(Server::status);
        let number = status.as_ref().and_then(|s| s.number);
        if number != self.asked {
            self.asked = number;
            if number.is_some() {
                self.open_goals(&ctx, Page::Settings);
            }
        }
        let view = View {
            rows: &rows,
            empty: goals::empty_text(&shared.store),
            today,
            pinned: self.window.layer() == Layer::Pinned,
            ask_login,
            synced: status.filter(|s| s.phone.is_some()).map(|s| net::synced_text(s.last_sync, now())),
            reduced_motion: shared.reduced_motion.load(Relaxed),
        };
        for action in widget::show(ui, &view) {
            self.act(&ctx, action);
        }
        if shared.goals_open.load(Relaxed) {
            self.show_goals_window(&ctx);
        }
    }

    fn raw_input_hook(&mut self, _ctx: &egui::Context, input: &mut egui::RawInput) {
        if self.wheel != 0.0 {
            input.events.push(egui::Event::PointerMoved(egui::pos2(100.0, 200.0)));
            input.events.push(bench::wheel(self.wheel));
        }
    }

    fn clear_color(&self, _visuals: &egui::Visuals) -> [f32; 4] {
        [0.0; 4]
    }
}

/// Wakes the windows when the day changes, including after the computer sleeps.
fn watch_day(ctx: egui::Context) {
    thread::spawn(move || {
        let mut shown = today();
        loop {
            thread::sleep(Duration::from_secs(30));
            if today() != shown {
                shown = today();
                ctx.request_repaint_of(ViewportId::ROOT);
                ctx.request_repaint_of(goals::viewport());
            }
        }
    });
}

fn bench_goals() -> Vec<goal::Goal> {
    let goals = (1..=30).map(|n| serde_json::json!({ "id": n.to_string(), "title": format!("Goal number {n}"), "start": "2026-01-01" }));
    goals.filter_map(|g| codec::decode_one(&g)).collect()
}

fn main() -> Result<(), Box<dyn std::error::Error>> {
    // Wayland does not let an app choose its position or layer, so run through XWayland.
    system::remember_display();
    #[cfg(target_os = "linux")]
    std::env::remove_var("WAYLAND_DISPLAY");

    let argument = std::env::args().nth(1);
    let command = match argument.as_deref() {
        Some("--hide") => Command::Hide,
        Some("--pin") => Command::Pin,
        Some("--unpin") => Command::Unpin,
        Some("--goals") => Command::Goals,
        _ => Command::Show,
    };
    let bench = argument.as_deref() == Some("--bench");
    let dirs = directories::ProjectDirs::from("com", "omnidot", "omnidot").ok_or("no home folder")?;
    let dir = if bench {
        std::env::temp_dir().join(format!("omnidot-bench-{}", std::process::id()))
    } else {
        dirs.data_local_dir().to_owned()
    };
    let Some(instance) = platform::acquire_or_signal(&dir, command)? else {
        return Ok(());
    };
    let store = Arc::new(Store::open(&dir)?);
    if bench {
        store.update(|_| bench_goals());
    }

    let settings = store.settings();
    let rows = copy::widget_model(&store.goals(), today());
    // Long names are measured once there is a window; it is resized then.
    let size = widget::window_size(rows.len() as f32 * widget::ROW, !bench && settings.start_at_login.is_none());
    let viewport = egui::ViewportBuilder::default()
        .with_title("OmniDot")
        .with_app_id("omnidot-desktop")
        .with_inner_size(size)
        .with_decorations(false)
        .with_transparent(true)
        .with_resizable(false)
        .with_taskbar(false)
        .with_active(false);
    let options = eframe::NativeOptions { viewport, ..Default::default() };
    let shared = Arc::new(Shared {
        store,
        net: OnceLock::new(),
        flows: if system::AVAILABLE && !bench { Some(Arc::new(Flows::open(&dir)?)) } else { None },
        goals_open: AtomicBool::new(command == Command::Goals),
        goals_state: Mutex::default(),
        reduced_motion: AtomicBool::new(false),
    });
    let net_dir = dir.clone();
    eframe::run_native(
        "omnidot-desktop",
        options,
        Box::new(move |cc| {
            let ctx = cc.egui_ctx.clone();
            let look = {
                let (ctx, shared) = (ctx.clone(), shared.clone());
                platform::watch_look(move |look| {
                    shared.reduced_motion.store(look.reduced_motion, Relaxed);
                    ui::theme::set_dark(&ctx, look.dark);
                    ctx.request_repaint_of(ViewportId::ROOT);
                    ctx.request_repaint_of(goals::viewport());
                })
            };
            shared.reduced_motion.store(look.reduced_motion, Relaxed);
            ui::theme::install(&ctx, look.dark);
            let layer = if bench || settings.pinned { Layer::Pinned } else { Layer::Desktop };
            let window = platform::Window::new(cc, settings.x.zip(settings.y), layer)?;
            watch_day(ctx.clone());
            if !bench {
                let (ctx, window, windows) = (ctx.clone(), window.clone(), shared.clone());
                let server = Server::start(shared.store.clone(), &net_dir, move || {
                    // A hidden window draws nothing, so it could not open the page that asks about the number.
                    if windows.net.get().is_some_and(|net| net.status().number.is_some()) {
                        window.show(&ctx);
                    }
                    ctx.request_repaint_of(ViewportId::ROOT);
                    ctx.request_repaint_of(goals::viewport());
                });
                let _ = shared.net.set(server);
            }
            #[cfg(target_os = "linux")]
            if let Some(flows) = &shared.flows {
                flows.set_voice(shared.store.settings().voice);
                let (counted, front, settings) = (shared.clone(), window.clone(), shared.clone());
                let (front_ctx, changed_ctx) = (ctx.clone(), ctx.clone());
                let goals = move || {
                    let rows = copy::widget_model(&counted.store.goals(), today());
                    (rows.iter().filter(|r| !r.done).count(), rows.len())
                };
                let show = move || {
                    front.show(&front_ctx);
                    front.apply_layer(&front_ctx, Layer::Pinned);
                    front_ctx.request_repaint_of(ViewportId::ROOT);
                    thread::sleep(Duration::from_secs(15));
                    if !settings.store.settings().pinned {
                        front.apply_layer(&front_ctx, Layer::Desktop);
                    }
                };
                flows.watch(goals, show, move || changed_ctx.request_repaint_of(goals::viewport()));
            }
            let (remote, opened) = (window.clone(), shared.clone());
            let command_ctx = ctx.clone();
            instance.on_command(move |command| {
                match command {
                    Command::Show => remote.show(&command_ctx),
                    Command::Hide => remote.hide(&command_ctx),
                    Command::Pin => remote.apply_layer(&command_ctx, Layer::Pinned),
                    Command::Unpin => remote.apply_layer(&command_ctx, Layer::Desktop),
                    Command::Goals => {
                        remote.show(&command_ctx);
                        opened.goals_open.store(true, Relaxed);
                        command_ctx.send_viewport_cmd_to(goals::viewport(), ViewportCommand::Focus);
                    }
                }
                command_ctx.request_repaint_of(ViewportId::ROOT);
            });
            let bench = bench.then(Bench::new);
            Ok(Box::new(App { shared, window, frames: 0, size: (size, size), bench, wheel: 0.0, asked: None }))
        }),
    )?;
    if bench {
        std::fs::remove_dir_all(dir)?;
    }
    Ok(())
}
