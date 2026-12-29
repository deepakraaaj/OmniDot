use std::sync::Arc;

use chrono::NaiveDate;
use eframe::egui::{
    self,
    containers::scroll_area::{DragScroll, ScrollSource},
    emath::easing::cubic_out,
    epaint::Shadow,
    lerp, pos2,
    text::{LayoutJob, TextWrapping},
    vec2, Align2, Color32, CornerRadius, CursorIcon, Galley, Id, Painter, Pos2, Rect, ScrollArea, Sense, Shape, Stroke, Ui, UiBuilder, Vec2, WidgetInfo, WidgetType,
};

use super::{
    icons,
    theme::{self, Palette},
};
use crate::copy::{self, Row};

const CARD_WIDTH: f32 = 320.0;
/// Room around the card for its shadow.
pub const MARGIN: f32 = 32.0;
const HEADER: f32 = 68.0;
/// A row with a name on one line.
pub const ROW: f32 = 44.0;
const BOTTOM: f32 = 12.0;
/// From the card's edge to its text and ticks.
const PADDING: f32 = 18.0;
/// Beside the rows.
const SIDE: f32 = 8.0;
/// A list taller than this many short rows scrolls.
const MAX_ROWS: usize = 12;
/// The question about starting at login.
const QUESTION: f32 = 56.0;
pub const TICK_SECONDS: f32 = 0.24;

#[derive(Debug, PartialEq)]
pub enum Action {
    Toggle { id: String, date: NaiveDate },
    /// Open today's note on this goal.
    Note(String),
    NewGoal,
    OpenGoals,
    OpenSettings,
    StartAtLogin(bool),
    Pin(bool),
    Hide,
    DragStart,
    DragEnd,
}

pub struct View<'a> {
    pub rows: &'a [Row],
    /// Shown when there are no rows.
    pub empty: &'a str,
    pub today: NaiveDate,
    pub pinned: bool,
    pub ask_login: bool,
    /// When the phone last synced, in words, if one is paired.
    pub synced: Option<String>,
    pub reduced_motion: bool,
}

/// `list` is the height of all rows together.
pub fn window_size(list: f32, ask_login: bool) -> Vec2 {
    let question = if ask_login { QUESTION } else { 0.0 };
    vec2(CARD_WIDTH, HEADER + list.clamp(ROW, MAX_ROWS as f32 * ROW) + BOTTOM + question) + Vec2::splat(2.0 * MARGIN)
}

/// Moves a saved position so that the whole card is on one of `screens`. All in screen pixels.
pub fn clamp_position(position: Pos2, size: Vec2, margin: f32, screens: &[Rect]) -> Pos2 {
    let card = Rect::from_min_size(position, size).shrink(margin);
    if screens.iter().any(|s| s.contains_rect(card)) {
        return position;
    }
    let distance = |s: &Rect| s.distance_sq_to_pos(card.center());
    let Some(screen) = screens.iter().min_by(|a, b| distance(a).total_cmp(&distance(b))) else { return position };
    let last = (screen.max - card.size()).max(screen.min);
    card.min.clamp(screen.min, last) - Vec2::splat(margin)
}

/// The first `t` (0 to 1) of a line through `points`, measured by length.
fn partial_line(points: &[Pos2], t: f32) -> Vec<Pos2> {
    let total: f32 = points.windows(2).map(|p| p[0].distance(p[1])).sum();
    let mut left = total * t.clamp(0.0, 1.0);
    let mut out = vec![points[0]];
    for p in points.windows(2) {
        let length = p[0].distance(p[1]);
        if left < length {
            out.push(p[0].lerp(p[1], left / length));
            break;
        }
        out.push(p[1]);
        left -= length;
    }
    out
}

pub fn show(ui: &mut Ui, view: &View) -> Vec<Action> {
    let View { rows, pinned, reduced_motion, .. } = *view;
    let mut actions = Vec::new();
    let colors = &theme::WIDGET;
    let card = ui.max_rect().shrink(MARGIN);
    let radius = CornerRadius::same(20);

    // Added first, so rows and buttons on top of it win the pointer.
    let handle = ui.interact(card, Id::new("card"), Sense::click_and_drag());
    if handle.drag_started() {
        actions.push(Action::DragStart);
    }
    if handle.drag_stopped() {
        actions.push(Action::DragEnd);
    }

    let painter = ui.painter().clone();
    let shadow = Shadow { offset: [0, 8], blur: 24, spread: 0, color: colors.shadow };
    painter.add(shadow.as_shape(card, radius));
    painter.rect_filled(card, radius, colors.background);

    let bottom = card.bottom() - BOTTOM - if view.ask_login { QUESTION } else { 0.0 };
    if rows.is_empty() {
        let area = Rect::from_min_max(card.min + Vec2::splat(BOTTOM), pos2(card.right() - BOTTOM, bottom));
        let response = ui.interact(area, Id::new("empty"), Sense::click()).on_hover_cursor(CursorIcon::PointingHand);
        response.widget_info(|| WidgetInfo::labeled(WidgetType::Button, true, view.empty));
        icons::paint_state(&painter, &response, colors, 11);
        painter.text(area.center(), Align2::CENTER_CENTER, view.empty, theme::body(15.0), colors.text);
        if response.clicked() {
            actions.push(Action::NewGoal);
        }
    } else {
        let done = rows.iter().filter(|r| r.done).count();
        let (title, line) = copy::header(done, rows.len(), view.today);
        let text = card.min + vec2(PADDING, 16.0);
        painter.text(text, Align2::LEFT_TOP, title, theme::count(), colors.text);
        painter.text(text + vec2(0.0, 25.0), Align2::LEFT_TOP, line, theme::body(13.0), colors.muted);
        let header = card.with_max_y(card.top() + HEADER);
        if handle.clicked() && handle.interact_pointer_pos().is_some_and(|p| header.contains(p)) {
            actions.push(Action::OpenGoals);
        }
    }

    let buttons = [
        (92.0, icons::PLUS, "New goal", false, Action::NewGoal),
        (62.0, icons::PIN, "Pin on top", pinned, Action::Pin(!pinned)),
        (32.0, icons::CLOSE, "Hide", false, Action::Hide),
    ]
    .map(|(x, icon, name, on, action)| {
        let rect = Rect::from_center_size(pos2(card.right() - x, card.top() + 26.0), Vec2::splat(28.0));
        let response = ui.interact(rect, Id::new(name), Sense::click());
        response.widget_info(|| WidgetInfo::selected(WidgetType::Button, true, on, name));
        (response, icon, on, action)
    });
    let wanted = ui.rect_contains_pointer(card) || buttons.iter().any(|b| b.0.has_focus());
    let shown = ui.ctx().animate_bool_with_time(Id::new("controls"), wanted, if reduced_motion { 0.0 } else { 0.16 });
    let mut faded = painter.clone();
    faded.multiply_opacity(shown);
    for (response, icon, on, action) in buttons {
        icons::paint(&faded, &response, colors, on, icon);
        if response.on_hover_cursor(CursorIcon::PointingHand).clicked() {
            actions.push(action);
        }
    }

    let area = Rect::from_min_max(pos2(card.left() + SIDE, card.top() + HEADER), pos2(card.right() - SIDE, bottom));
    let wheel_only = ScrollSource { drag: DragScroll::Never, ..ScrollSource::ALL };
    ui.scope_builder(UiBuilder::new().max_rect(area), |ui| {
        ui.spacing_mut().item_spacing.y = 0.0;
        let scroll = ScrollArea::vertical().id_salt("rows").auto_shrink(false).scroll_source(wheel_only);
        scroll.show(ui, |ui| {
            for row in rows {
                let height = row_height(&title(ui.ctx(), row, colors.text));
                let (_, rect) = ui.allocate_space(vec2(area.width(), height));
                if let Some(action) = show_row(ui, rect, row, view, colors) {
                    actions.push(action);
                }
            }
        });
    });

    if view.ask_login {
        let y = bottom + QUESTION / 2.0 + 4.0;
        painter.hline(card.x_range().shrink(PADDING), bottom + 6.0, Stroke::new(1.0, colors.line));
        painter.text(pos2(card.left() + PADDING, y), Align2::LEFT_CENTER, "Start when you log in?", theme::body(13.0), colors.muted);
        for (x, name, yes) in [(92.0, "No", false), (44.0, "Yes", true)] {
            let rect = Rect::from_center_size(pos2(card.right() - x, y), vec2(44.0, 30.0));
            let response = ui.interact(rect, Id::new(("login", yes)), Sense::click());
            response.widget_info(|| WidgetInfo::labeled(WidgetType::Button, true, name));
            icons::paint_state(&painter, &response, colors, 8);
            let color = if yes { colors.accent } else { colors.text };
            painter.text(rect.center(), Align2::CENTER_CENTER, name, theme::body(14.0), color);
            if response.on_hover_cursor(CursorIcon::PointingHand).clicked() {
                actions.push(Action::StartAtLogin(yes));
            }
        }
    }

    handle.context_menu(|ui| {
        for (name, action) in [("New goal", Action::NewGoal), ("Open goals", Action::OpenGoals), ("Settings", Action::OpenSettings)] {
            if ui.add(egui::Button::new(name).frame_when_inactive(false).min_size(vec2(140.0, 32.0))).clicked() {
                actions.push(action);
                ui.close();
            }
        }
        if let Some(synced) = &view.synced {
            ui.add_space(4.0);
            ui.label(egui::RichText::new(synced).size(12.0).color(theme::palette(ui.ctx()).muted));
        }
    });
    actions
}

fn show_row(ui: &mut Ui, rect: Rect, row: &Row, view: &View, colors: &Palette) -> Option<Action> {
    let response = ui.interact(rect, Id::new(("row", &row.id)), Sense::click()).on_hover_cursor(CursorIcon::PointingHand);
    response.widget_info(|| WidgetInfo::selected(WidgetType::Checkbox, true, row.done, &row.title));
    if response.gained_focus() {
        response.scroll_to_me(None);
    }
    let name = if row.has_note { format!("Edit today's note on {}", row.title) } else { format!("Add a note to {}", row.title) };
    let note_rect = Rect::from_center_size(pos2(rect.right() - 20.0, rect.center().y), vec2(36.0, 36.0));
    let note = ui.interact(note_rect, Id::new(("note", &row.id)), Sense::click()).on_hover_cursor(CursorIcon::PointingHand);
    note.widget_info(|| WidgetInfo::labeled(WidgetType::Button, true, &name));
    if note.gained_focus() {
        note.scroll_to_me(None);
    }
    let seconds = if view.reduced_motion { 0.0 } else { TICK_SECONDS };
    let t = ui.ctx().animate_bool_with_time_and_easing(response.id, row.done, seconds, cubic_out);
    if ui.is_rect_visible(rect) {
        icons::paint_state(ui.painter(), &response, colors, 11);
        let [_, r, g, b] = row.color.to_be_bytes();
        let color = Color32::from_rgb(r, g, b);
        paint_tick(ui.painter(), pos2(rect.left() + 20.0, rect.center().y), t, color, color, colors.on_accent);
        let title = title(ui.ctx(), row, colors.text.lerp_to_gamma(theme::WIDGET_DONE, t));
        let at = pos2(rect.left() + 41.0, rect.center().y - title.size().y / 2.0);
        ui.painter().galley(at, title.clone(), colors.text);
        if t > 0.0 {
            for line in &title.rows {
                let line = line.rect().translate(at.to_vec2());
                let struck = line.left()..=line.left() + line.width() * t;
                ui.painter().hline(struck, line.center().y + 1.0, Stroke::new(1.0, theme::WIDGET_DONE));
            }
        }
        icons::paint_state(ui.painter(), &note, colors, 8);
        let ink = if row.has_note { color } else if note.hovered() { colors.text } else { colors.ring };
        icons::paint_lines(ui.painter(), &note, ink, icons::NOTE);
    }
    if note.clicked() {
        return Some(Action::Note(row.id.clone()));
    }
    response.clicked().then(|| Action::Toggle { id: row.id.clone(), date: view.today })
}

/// A goal's name, on more lines when it is long.
fn title(ctx: &egui::Context, row: &Row, color: Color32) -> Arc<Galley> {
    wrapped(ctx, &row.title, 15.0, color, CARD_WIDTH - 2.0 * SIDE - 82.0, 3)
}

/// Text on at most `rows` lines; what does not fit ends in an ellipsis.
pub fn wrapped(ctx: &egui::Context, text: &str, size: f32, color: Color32, max_width: f32, max_rows: usize) -> Arc<Galley> {
    let mut job = LayoutJob::simple(text.into(), theme::body(size), color, 0.0);
    job.wrap = TextWrapping { max_width, max_rows, ..Default::default() };
    ctx.fonts_mut(|f| f.layout_job(job))
}

fn row_height(title: &Galley) -> f32 {
    (title.size().y + 26.0).ceil().max(ROW)
}

/// The height of all rows together.
pub fn list_height(ctx: &egui::Context, rows: &[Row]) -> f32 {
    rows.iter().map(|r| row_height(&title(ctx, r, Color32::WHITE))).sum()
}

/// The round tick, `t` of the way (0 to 1) to being done.
pub fn paint_tick(painter: &Painter, center: Pos2, t: f32, ring: Color32, fill: Color32, check_color: Color32) {
    let mix = |a: Color32, b: Color32| a.lerp_to_gamma(b, t);
    painter.circle(center, 9.5, mix(Color32::TRANSPARENT, fill), Stroke::new(1.8, mix(ring, fill)));
    if t > 0.0 {
        let check = [vec2(-4.1, 0.3), vec2(-1.4, 3.0), vec2(4.1, -2.8)].map(|v| center + v);
        painter.add(Shape::line(partial_line(&check, t), Stroke::new(lerp(1.0..=2.1, t), check_color)));
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn rows(done: &[bool]) -> Vec<Row> {
        done.iter().enumerate().map(|(i, &done)| Row { id: i.to_string(), title: "x".into(), color: 0, done, has_note: false }).collect()
    }

    #[test]
    fn window_height_follows_the_list_up_to_twelve_rows() {
        let height = |rows: u8| window_size(rows as f32 * ROW, false).y;
        assert_eq!(height(5) - height(4), ROW);
        assert_eq!(height(0), height(1));
        assert_eq!(height(12), height(40));
    }

    #[test]
    fn position_off_screen_is_pulled_back() {
        let size = window_size(4.0 * ROW, false);
        let screen = |x: f32| Rect::from_min_size(pos2(x, 0.0), vec2(1920.0, 1200.0));
        let clamp = |x, y, screens: &[Rect]| clamp_position(pos2(x, y), size, MARGIN, screens);
        let pulled = clamp(2500.0, 100.0, &[screen(0.0)]);
        assert_eq!(pulled, pos2(1920.0 - size.x + MARGIN, 100.0));
        assert_eq!(clamp(-900.0, 5000.0, &[screen(0.0)]), pos2(-MARGIN, 1200.0 - size.y + MARGIN));
        assert_eq!(clamp(2500.0, 100.0, &[screen(0.0), screen(1920.0)]), pos2(2500.0, 100.0));
        assert_eq!(clamp(-MARGIN, -MARGIN, &[screen(0.0)]), pos2(-MARGIN, -MARGIN), "the card may touch the edge");
        assert_eq!(clamp(7.0, 7.0, &[]), pos2(7.0, 7.0));
    }

    #[test]
    fn partial_line_stops_at_its_share_of_the_length() {
        let l = [pos2(0.0, 0.0), pos2(2.0, 0.0), pos2(2.0, 2.0)];
        assert_eq!(partial_line(&l, 0.75), vec![pos2(0.0, 0.0), pos2(2.0, 0.0), pos2(2.0, 1.0)]);
        assert_eq!(partial_line(&l, 1.0), l.to_vec());
    }

    const DAY_1: NaiveDate = NaiveDate::from_ymd_opt(2026, 12, 28).unwrap();
    const DAY_2: NaiveDate = NaiveDate::from_ymd_opt(2026, 12, 29).unwrap();

    struct Harness {
        ctx: egui::Context,
        rows: Vec<Row>,
        today: NaiveDate,
        ask_login: bool,
    }

    impl Harness {
        fn new(rows: Vec<Row>) -> Self {
            let ctx = egui::Context::default();
            theme::install(&ctx, true);
            let harness = Self { ctx, rows, today: DAY_1, ask_login: false };
            harness.frame(vec![]);
            harness
        }

        fn frame(&self, events: Vec<egui::Event>) -> Vec<Action> {
            let size = window_size(self.rows.len() as f32 * ROW, self.ask_login);
            let screen_rect = Some(Rect::from_min_size(Pos2::ZERO, size));
            let input = egui::RawInput { events, screen_rect, ..Default::default() };
            let Self { ref rows, today, ask_login, .. } = *self;
            let view = View { rows, empty: "Add a goal", today, pinned: false, ask_login, synced: None, reduced_motion: true };
            let mut actions = Vec::new();
            let _ = self.ctx.run_ui(input, |ui| actions.extend(show(ui, &view)));
            actions
        }

        fn button(&self, pos: Pos2, pressed: bool) -> Vec<Action> {
            let button = egui::PointerButton::Primary;
            self.frame(vec![egui::Event::PointerButton { pos, button, pressed, modifiers: Default::default() }])
        }

        /// Presses at `from`, moves to `to` and releases there; returns everything the widget asked for.
        fn press(&self, from: Pos2, to: Pos2) -> Vec<Action> {
            let moved = |p| self.frame(vec![egui::Event::PointerMoved(p)]);
            [moved(from), self.button(from, true), moved(to), self.button(to, false)].into_iter().flatten().collect()
        }
    }

    fn at(x: f32, y: f32) -> Pos2 {
        pos2(MARGIN + x, MARGIN + y)
    }

    #[test]
    fn clicks_land_on_what_is_under_the_pointer() {
        let mut h = Harness::new(rows(&[true, false, false]));
        let click = |h: &Harness, p| h.press(p, p);
        assert_eq!(click(&h, at(260.0, HEADER + 1.5 * ROW)), [Action::Toggle { id: "1".into(), date: DAY_1 }]);
        assert_eq!(click(&h, at(292.0, HEADER + 1.5 * ROW)), [Action::Note("1".into())]);
        assert_eq!(click(&h, at(228.0, 26.0)), [Action::NewGoal]);
        assert_eq!(click(&h, at(258.0, 26.0)), [Action::Pin(true)]);
        assert_eq!(click(&h, at(288.0, 26.0)), [Action::Hide]);
        assert_eq!(click(&h, at(60.0, 40.0)), [Action::OpenGoals]);
        h.ask_login = true;
        h.frame(vec![]);
        let y = HEADER + 3.0 * ROW + 32.0;
        assert_eq!(click(&h, at(276.0, y)), [Action::StartAtLogin(true)]);
        assert_eq!(click(&h, at(228.0, y)), [Action::StartAtLogin(false)]);
        let empty = Harness::new(vec![]);
        assert_eq!(click(&empty, at(100.0, HEADER + 20.0)), [Action::NewGoal]);
    }

    #[test]
    fn the_card_drags_from_the_header_and_from_a_row() {
        let h = Harness::new(rows(&[true, false]));
        for from in [at(60.0, 40.0), at(60.0, HEADER + 20.0)] {
            assert_eq!(h.press(from, from + vec2(30.0, 20.0)), [Action::DragStart, Action::DragEnd]);
        }
    }

    #[test]
    fn click_after_midnight_uses_new_day() {
        let mut h = Harness::new(rows(&[false]));
        let row = at(60.0, HEADER + 20.0);
        h.button(row, true);
        h.today = DAY_2;
        assert_eq!(h.button(row, false), [Action::Toggle { id: "0".into(), date: DAY_2 }]);
    }

    #[test]
    fn remote_change_keeps_scroll() {
        let mut h = Harness::new(rows(&[false; 30]));
        h.frame(vec![egui::Event::PointerMoved(at(60.0, HEADER + 60.0))]);
        h.frame(vec![egui::Event::MouseWheel {
            unit: egui::MouseWheelUnit::Point,
            delta: vec2(0.0, -4.0 * ROW),
            phase: egui::TouchPhase::Move,
            modifiers: Default::default(),
        }]);
        for _ in 0..60 {
            h.frame(vec![]);
        }
        let first_row = |h: &Harness| match &h.press(at(60.0, HEADER + 22.0), at(60.0, HEADER + 22.0))[..] {
            [Action::Toggle { id, .. }] => id.parse::<usize>().unwrap(),
            other => panic!("{other:?}"),
        };
        let before = first_row(&h);
        assert!(before > 0, "scrolled");
        h.rows[20].done = true;
        h.rows[2].title = "Changed on the phone".into();
        assert_eq!(first_row(&h), before);
    }

    #[test]
    fn a_long_title_makes_its_row_taller() {
        let mut long = rows(&[false, false]);
        let h = Harness::new(vec![]);
        assert_eq!(list_height(&h.ctx, &long), 2.0 * ROW);
        long[0].title = "Read twenty pages of a real book before looking at any screen".into();
        assert!(list_height(&h.ctx, &long) > 2.0 * ROW + 15.0);
        assert!(!title(&h.ctx, &long[0], Color32::WHITE).elided, "the longest name allowed is shown in full");
    }
}
