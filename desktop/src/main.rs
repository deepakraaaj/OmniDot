#![cfg_attr(not(debug_assertions), windows_subsystem = "windows")]

mod platform;
mod ui;

use eframe::egui;
use platform::{Command, Layer};
use ui::widget::{self, Action, Row};

struct App {
    window: platform::Window,
    rows: Vec<Row>,
    frames: u8,
    reduced_motion: bool,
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
        let pinned = self.window.layer() == Layer::Pinned;
        let today = chrono::Local::now().date_naive();
        for action in widget::show(ui, &self.rows, today, pinned, self.reduced_motion) {
            match action {
                Action::Toggle(i) => self.rows[i].done = !self.rows[i].done,
                Action::Pin(true) => self.window.apply_layer(&ctx, Layer::Pinned),
                Action::Pin(false) => self.window.apply_layer(&ctx, Layer::Desktop),
                Action::Hide => self.window.hide(&ctx),
                Action::Drag => ctx.send_viewport_cmd(egui::ViewportCommand::StartDrag),
            }
        }
    }

    fn clear_color(&self, _visuals: &egui::Visuals) -> [f32; 4] {
        [0.0; 4]
    }
}

/// Stand-ins until the goal store exists.
fn sample_rows() -> Vec<Row> {
    [("Walk", true), ("Read 20 pages", true), ("Drink water", false), ("Sleep by 11", false)]
        .map(|(title, done)| Row { title: title.into(), done })
        .into()
}

fn main() -> Result<(), Box<dyn std::error::Error>> {
    // Wayland does not let an app choose its position or layer, so run through XWayland.
    #[cfg(target_os = "linux")]
    std::env::remove_var("WAYLAND_DISPLAY");

    let command = match std::env::args().nth(1).as_deref() {
        Some("--hide") => Command::Hide,
        Some("--pin") => Command::Pin,
        Some("--unpin") => Command::Unpin,
        _ => Command::Show,
    };
    let dirs = directories::ProjectDirs::from("com", "omnidot", "omnidot").ok_or("no home folder")?;
    let Some(instance) = platform::acquire_or_signal(dirs.data_local_dir(), command)? else {
        return Ok(());
    };

    let rows = sample_rows();
    let viewport = egui::ViewportBuilder::default()
        .with_title("OmniDot")
        .with_app_id("omnidot-desktop")
        .with_inner_size(widget::window_size(rows.len()))
        .with_decorations(false)
        .with_transparent(true)
        .with_resizable(false)
        .with_taskbar(false)
        .with_active(false);
    let options = eframe::NativeOptions { viewport, ..Default::default() };
    eframe::run_native(
        "omnidot-desktop",
        options,
        Box::new(move |cc| {
            ui::theme::install(&cc.egui_ctx, platform::prefers_dark());
            let window = platform::Window::new(cc)?;
            let (ctx, remote) = (cc.egui_ctx.clone(), window.clone());
            instance.on_command(move |command| {
                match command {
                    Command::Show => remote.show(&ctx),
                    Command::Hide => remote.hide(&ctx),
                    Command::Pin => remote.apply_layer(&ctx, Layer::Pinned),
                    Command::Unpin => remote.apply_layer(&ctx, Layer::Desktop),
                }
                ctx.request_repaint();
            });
            Ok(Box::new(App {
                window,
                rows,
                frames: 0,
                reduced_motion: platform::reduced_motion(),
            }))
        }),
    )?;
    Ok(())
}
