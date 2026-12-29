//! Adding and editing one goal.

use chrono::{Datelike, Days, Months, NaiveDate};
use eframe::egui::{
    self, pos2, vec2, Align2, Color32, CornerRadius, CursorIcon, Rect, RichText, Sense, Stroke, StrokeKind, TextEdit, Ui, WidgetInfo,
    WidgetType,
};

use super::{icons, theme, widget};
use crate::{
    codec, copy,
    goal::{self, Goal, Tier},
};

#[derive(Clone, Copy, Debug, PartialEq)]
pub enum FieldError {
    TitleMissing,
    EndBeforeStart,
}

#[derive(Clone, Copy, PartialEq)]
enum Picking {
    Start,
    End,
}

pub struct Draft {
    original: Option<Goal>,
    pub title: String,
    pub note: String,
    pub tier: Tier,
    /// `None` lets the phone choose.
    pub icon: Option<String>,
    icon_chosen: bool,
    pub color: i32,
    pub start: NaiveDate,
    pub end: Option<NaiveDate>,
    picking: Option<(Picking, NaiveDate)>,
}

fn default_icon(tier: Tier) -> &'static str {
    match tier {
        Tier::Small => "PLANT",
        Tier::Medium => "WAVES",
        Tier::Big => "MOUNTAIN",
    }
}

pub fn new_id() -> String {
    let mut b = [0u8; 16];
    getrandom::fill(&mut b).expect("the system gives random numbers");
    b[6] = b[6] & 0x0F | 0x40;
    b[8] = b[8] & 0x3F | 0x80;
    let hex: String = b.iter().map(|b| format!("{b:02x}")).collect();
    format!("{}-{}-{}-{}-{}", &hex[..8], &hex[8..12], &hex[12..16], &hex[16..20], &hex[20..])
}

impl Draft {
    pub fn new(goals: &[Goal], today: NaiveDate) -> Self {
        let shown = goals.iter().enumerate();
        let shown: Vec<Goal> = shown.map(|(i, g)| Goal { color: Some(copy::color_of(g, i)), ..g.clone() }).collect();
        Self {
            original: None,
            title: String::new(),
            note: String::new(),
            tier: Tier::Small,
            icon: Some(default_icon(Tier::Small).into()),
            icon_chosen: false,
            color: copy::next_free(&shown),
            start: today,
            end: None,
            picking: None,
        }
    }

    pub fn edit(goals: &[Goal], id: &str) -> Option<Self> {
        let index = goals.iter().position(|g| g.id == id)?;
        let goal = goals[index].clone();
        Some(Self {
            title: goal.title.clone(),
            note: goal.note.clone().unwrap_or_default(),
            tier: goal.tier,
            icon: goal.icon.clone(),
            icon_chosen: true,
            color: copy::color_of(&goal, index),
            start: goal.start,
            end: goal.end,
            picking: None,
            original: Some(goal),
        })
    }

    pub fn is_new(&self) -> bool {
        self.original.is_none()
    }

    pub fn build(&self) -> Result<Goal, FieldError> {
        let title = goal::take_utf16(self.title.trim(), goal::TITLE_MAX).trim_end();
        if title.is_empty() {
            return Err(FieldError::TitleMissing);
        }
        if self.end.is_some_and(|end| end < self.start) {
            return Err(FieldError::EndBeforeStart);
        }
        let note = goal::take_utf16(self.note.trim(), goal::NOTE_MAX).trim_end();
        let base = self.original.clone().unwrap_or_else(|| Goal {
            id: new_id(),
            title: String::new(),
            emoji: codec::default_emoji(self.tier).into(),
            tier: self.tier,
            start: self.start,
            end: None,
            check_ins: Default::default(),
            archived: false,
            color: None,
            check_in_at: Default::default(),
            icon: None,
            note: None,
            day_notes: Default::default(),
        });
        Ok(Goal {
            title: title.into(),
            note: Some(note.to_owned()).filter(|n| !n.is_empty()),
            tier: self.tier,
            icon: self.icon.clone(),
            color: Some(self.color),
            start: self.start,
            end: self.end,
            ..base
        })
    }

    /// Draws the fields. Returns the goal when it is saved.
    pub fn show(&mut self, ui: &mut Ui) -> Option<Goal> {
        let colors = theme::palette(ui.ctx());

        label(ui, "Goal");
        let hint = RichText::new("Run 5 km").color(colors.muted);
        let title = ui.add(TextEdit::singleline(&mut self.title).hint_text(hint).margin(vec2(12.0, 10.0)).desired_width(f32::INFINITY));
        if title.changed() {
            self.title.truncate(goal::take_utf16(&self.title, goal::TITLE_MAX).len());
        }
        let entered = title.lost_focus() && ui.input(|i| i.key_pressed(egui::Key::Enter));
        if self.is_new() && self.title.is_empty() && ui.memory(|m| m.focused().is_none()) {
            title.request_focus();
        }

        label(ui, "Note");
        let hint = RichText::new("What counts, when, why it matters").color(colors.muted);
        let note = TextEdit::multiline(&mut self.note).hint_text(hint).margin(vec2(12.0, 10.0)).desired_rows(2);
        if ui.add(note.desired_width(f32::INFINITY)).changed() {
            self.note.truncate(goal::take_utf16(&self.note, goal::NOTE_MAX).len());
        }

        label(ui, "Size");
        ui.horizontal(|ui| {
            for (tier, name) in [(Tier::Small, "Small"), (Tier::Medium, "Medium"), (Tier::Big, "Big")] {
                if ui.add(egui::Button::new(name).selected(self.tier == tier).min_size(vec2(84.0, 36.0))).clicked() {
                    self.tier = tier;
                    if !self.icon_chosen {
                        self.icon = Some(default_icon(tier).into());
                    }
                }
            }
        });

        label(ui, "Colour and icon on your phone");
        ui.horizontal(|ui| {
            ui.spacing_mut().item_spacing.x = 2.0;
            for (color, name) in copy::PALETTE.into_iter().zip(copy::COLOR_NAMES) {
                let (rect, response) = ui.allocate_exact_size(vec2(32.0, 32.0), Sense::click());
                let chosen = self.color == color;
                response.widget_info(|| WidgetInfo::selected(WidgetType::RadioButton, true, chosen, name));
                let [_, r, g, b] = color.to_be_bytes();
                ui.painter().circle_filled(rect.center(), 9.0, Color32::from_rgb(r, g, b));
                if chosen || response.has_focus() {
                    ui.painter().circle_stroke(rect.center(), 13.0, Stroke::new(1.5, colors.text));
                }
                if response.on_hover_cursor(CursorIcon::PointingHand).on_hover_text(name).clicked() {
                    self.color = color;
                }
            }
        });
        let current = copy::ICONS.iter().find(|(key, _)| Some(*key) == self.icon.as_deref()).map_or("Automatic", |i| i.1);
        egui::ComboBox::from_id_salt("icon").selected_text(current).width(180.0).show_ui(ui, |ui| {
            for (key, name) in copy::ICONS {
                if ui.selectable_label(self.icon.as_deref() == Some(key), *name).clicked() {
                    self.icon = Some((*key).into());
                    self.icon_chosen = true;
                }
            }
        });

        label(ui, "Dates");
        ui.horizontal(|ui| {
            let start = format!("Starts {}", self.start.format("%-d %b %Y"));
            let end = self.end.map_or("No end date".into(), |d| format!("Ends {}", d.format("%-d %b %Y")));
            for (which, text) in [(Picking::Start, start), (Picking::End, end)] {
                let open = self.picking.is_some_and(|(p, _)| p == which);
                if ui.add(egui::Button::new(text).selected(open)).clicked() {
                    let date = if which == Picking::Start { self.start } else { self.end.unwrap_or(self.start + Days::new(29)) };
                    self.picking = (!open).then_some((which, date));
                }
            }
            if self.end.is_some() && ui.add(egui::Button::new("Clear").frame(false)).clicked() {
                self.end = None;
            }
        });
        if let Some((which, mut month)) = self.picking {
            let chosen = if which == Picking::Start { Some(self.start) } else { self.end };
            let picked = calendar(ui, &mut month, |date| Day {
                enabled: which == Picking::Start || date >= self.start,
                filled: chosen == Some(date),
                ..Default::default()
            });
            self.picking = Some((which, month));
            if let Some(date) = picked {
                match which {
                    Picking::Start => {
                        self.start = date;
                        self.end = self.end.map(|end| end.max(date));
                    }
                    Picking::End => self.end = Some(date),
                }
                self.picking = None;
            }
        }

        ui.add_space(12.0);
        let built = self.build();
        let save = egui::Button::new(RichText::new("Save goal").color(colors.on_accent)).fill(colors.accent);
        let size = vec2(ui.available_width(), 40.0);
        let clicked = ui.add_enabled_ui(built.is_ok(), |ui| ui.add_sized(size, save).clicked()).inner;
        built.ok().filter(|_| clicked || entered)
    }
}

pub fn label(ui: &mut Ui, text: &str) {
    ui.add_space(6.0);
    ui.label(RichText::new(text).size(13.0).color(theme::palette(ui.ctx()).muted));
}

#[derive(Default)]
pub struct Day {
    pub enabled: bool,
    pub filled: bool,
    pub selected: bool,
    pub dot: bool,
}

/// One month across the full width, Monday first, with arrows. Returns the day that was clicked.
pub fn calendar(ui: &mut Ui, month: &mut NaiveDate, state: impl Fn(NaiveDate) -> Day) -> Option<NaiveDate> {
    const CELL: f32 = 40.0;
    let colors = theme::palette(ui.ctx());
    let column_width = ui.available_width() / 7.0;
    let first = month.with_day(1).expect("every month has a first day");
    ui.horizontal(|ui| {
        let previous = icon_button(ui, icons::BACK, "Previous month").clicked();
        let width = 7.0 * column_width - 2.0 * (32.0 + ui.spacing().item_spacing.x);
        let (rect, _) = ui.allocate_exact_size(vec2(width, 32.0), Sense::hover());
        ui.painter().text(rect.center(), Align2::CENTER_CENTER, first.format("%B %Y"), theme::body(14.0), colors.text);
        let next = icon_button(ui, icons::NEXT, "Next month").clicked();
        if previous {
            *month = first - Months::new(1);
        } else if next {
            *month = first + Months::new(1);
        }
    });
    let offset = first.weekday().num_days_from_monday();
    let days = (first + Months::new(1) - first).num_days() as u32;
    let (grid, _) = ui.allocate_exact_size(vec2(7.0 * column_width, 24.0 + (offset + days).div_ceil(7) as f32 * CELL), Sense::hover());
    for (i, name) in ["M", "T", "W", "T", "F", "S", "S"].into_iter().enumerate() {
        let at = grid.min + vec2((i as f32 + 0.5) * column_width, 12.0);
        ui.painter().text(at, Align2::CENTER_CENTER, name, theme::body(12.0), colors.muted);
    }
    let mut clicked = None;
    for n in 0..days {
        let (column, row) = ((offset + n) % 7, (offset + n) / 7);
        let center = grid.min + vec2((column as f32 + 0.5) * column_width, 24.0 + (row as f32 + 0.5) * CELL);
        let date = first + Days::new(n.into());
        let day = state(date);
        let sense = if day.enabled { Sense::click() } else { Sense::hover() };
        let rect = Rect::from_center_size(center, vec2(CELL - 4.0, CELL - 4.0));
        let response = ui.interact(rect, ui.id().with(date), sense);
        let spoken = date.format("%-d %B").to_string();
        response.widget_info(|| WidgetInfo::selected(WidgetType::Button, day.enabled, day.filled, &spoken));
        let painter = ui.painter();
        if day.filled {
            painter.circle_filled(center, 15.0, colors.accent);
        } else if day.enabled && response.hovered() {
            painter.circle_filled(center, 15.0, colors.hover);
        }
        if day.selected || response.has_focus() {
            painter.rect_stroke(rect, CornerRadius::same(18), Stroke::new(1.5, colors.ring), StrokeKind::Inside);
        }
        let color = match day {
            Day { filled: true, .. } => colors.on_accent,
            Day { enabled: true, .. } => colors.text,
            _ => colors.muted.gamma_multiply(0.5),
        };
        painter.text(center, Align2::CENTER_CENTER, n + 1, theme::body(13.0), color);
        if day.dot {
            painter.circle_filled(pos2(center.x, center.y + 11.0), 1.5, color);
        }
        if response.clicked() {
            clicked = Some(date);
        }
    }
    clicked
}

/// A round tick with a label. Returns true when it was clicked.
pub fn tick_box(ui: &mut Ui, on: bool, text: &str) -> bool {
    let colors = theme::palette(ui.ctx());
    let (rect, response) = ui.allocate_exact_size(vec2(ui.available_width(), 36.0), Sense::click());
    response.widget_info(|| WidgetInfo::selected(WidgetType::Checkbox, true, on, text));
    icons::paint_state(ui.painter(), &response, colors, 8);
    let t = ui.ctx().animate_bool_with_time(response.id, on, widget::TICK_SECONDS);
    widget::paint_tick(ui.painter(), rect.left_center() + vec2(14.0, 0.0), t, colors.ring, colors.accent, colors.on_accent);
    ui.painter().text(rect.left_center() + vec2(36.0, 0.0), Align2::LEFT_CENTER, text, theme::body(14.0), colors.text);
    response.on_hover_cursor(CursorIcon::PointingHand).clicked()
}

pub fn icon_button(ui: &mut Ui, icon: icons::Icon, name: &str) -> egui::Response {
    let (_, response) = ui.allocate_exact_size(vec2(32.0, 32.0), Sense::click());
    response.widget_info(|| WidgetInfo::labeled(WidgetType::Button, true, name));
    icons::paint(ui.painter(), &response, theme::palette(ui.ctx()), false, icon);
    response.on_hover_cursor(CursorIcon::PointingHand).on_hover_text(name)
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::goal::tests::{day, goal};

    fn draft(title: &str) -> Draft {
        Draft { title: title.into(), ..Draft::new(&[], day("2026-10-12")) }
    }

    #[test]
    fn title_is_trimmed_required_and_limited() {
        assert_eq!(draft("  Walk ").build().unwrap().title, "Walk");
        assert_eq!(draft("   ").build(), Err(FieldError::TitleMissing));
        assert_eq!(draft(&"x".repeat(90)).build().unwrap().title.len(), 60);
        let long_note = Draft { note: "x".repeat(400), ..draft("a") };
        assert_eq!(long_note.build().unwrap().note.unwrap().len(), 280);
        assert_eq!(Draft { note: "  ".into(), ..draft("a") }.build().unwrap().note, None);
    }

    #[test]
    fn end_cannot_come_before_start() {
        let d = Draft { end: Some(day("2026-10-11")), ..draft("a") };
        assert_eq!(d.build(), Err(FieldError::EndBeforeStart));
        assert!(Draft { end: Some(day("2026-10-12")), ..draft("a") }.build().is_ok());
    }

    #[test]
    fn a_new_goal_reads_back_the_same_and_gets_its_own_id_and_colour() {
        let first = draft("a").build().unwrap();
        assert_eq!(codec::decode_one(&codec::encode_one(&first)), Some(first.clone()));
        assert_eq!(first.id.len(), 36);
        let second = Draft::new(&[first.clone()], day("2026-10-12"));
        assert_ne!(second.color, first.color.unwrap());
        assert_ne!(new_id(), new_id());
    }

    #[test]
    fn editing_keeps_what_the_editor_does_not_show() {
        let d = day("2026-10-02");
        let stored = Goal { check_ins: [d].into(), archived: true, icon: None, ..goal("a") };
        let list = [goal("z"), stored.clone()];
        let edited = Draft { title: "New".into(), ..Draft::edit(&list, "a").unwrap() }.build().unwrap();
        assert_eq!(edited, Goal { title: "New".into(), color: Some(copy::PALETTE[1]), ..stored });
        assert!(Draft::edit(&list, "gone").is_none());
    }
}
