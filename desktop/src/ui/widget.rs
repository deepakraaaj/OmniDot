use chrono::NaiveDate;
use eframe::egui::{
    self, emath::easing::cubic_out, epaint::Shadow, lerp, pos2, vec2, Align2, Color32, CornerRadius, CursorIcon, Id,
    Painter, Pos2, Rect, Response, Sense, Shape, Stroke, StrokeKind, Ui, Vec2, WidgetInfo, WidgetType,
};

use super::theme::{self, Palette};
use crate::copy::Row;

const CARD_WIDTH: f32 = 320.0;
/// Room around the card for its shadow.
const MARGIN: f32 = 32.0;
const HEADER: f32 = 89.0;
const ROW: f32 = 44.0;
const BOTTOM: f32 = 14.0;
const TICK_SECONDS: f32 = 0.24;

#[derive(Debug, PartialEq)]
pub enum Action {
    Toggle(String),
    Pin(bool),
    Hide,
    /// Sent on every frame of a drag; true on the first.
    Drag(bool),
}

pub fn window_size(rows: usize) -> Vec2 {
    vec2(CARD_WIDTH, HEADER + rows as f32 * ROW + BOTTOM) + Vec2::splat(2.0 * MARGIN)
}

fn subtitle(today: NaiveDate, rows: &[Row]) -> String {
    let date = today.format("%-d %B");
    match rows.iter().filter(|r| !r.done).count() {
        0 => format!("{date}, all done"),
        left => format!("{date}, {left} left"),
    }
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

pub fn show(ui: &mut Ui, rows: &[Row], today: NaiveDate, pinned: bool, reduced_motion: bool) -> Vec<Action> {
    let mut actions = Vec::new();
    let colors = theme::palette(ui.ctx());
    let card = ui.max_rect().shrink(MARGIN);
    let radius = CornerRadius::same(20);
    let seconds = if reduced_motion { 0.0 } else { TICK_SECONDS };

    // Added first, so rows and buttons on top of it win the pointer.
    let handle = ui.interact(card, Id::new("card"), Sense::click_and_drag());
    if handle.dragged() {
        actions.push(Action::Drag(handle.drag_started()));
    }

    let painter = ui.painter().clone();
    let shadow = Shadow { offset: [0, 8], blur: 24, spread: 0, color: colors.shadow };
    painter.add(shadow.as_shape(card, radius));
    painter.rect(card, radius, colors.background, Stroke::new(1.0, colors.line), StrokeKind::Inside);

    let text = card.min + vec2(24.0, 24.0);
    painter.text(text, Align2::LEFT_TOP, today.format("%A"), theme::heading(), colors.text);
    painter.text(text + vec2(0.0, 31.0), Align2::LEFT_TOP, subtitle(today, rows), theme::body(13.0), colors.muted);

    let button = |x: f32| Rect::from_center_size(pos2(card.right() - x, card.top() + 34.0), Vec2::splat(28.0));
    let pin = ui.interact(button(62.0), Id::new("pin"), Sense::click());
    let hide = ui.interact(button(32.0), Id::new("hide"), Sense::click());
    pin.widget_info(|| WidgetInfo::selected(WidgetType::Button, true, pinned, "Pin on top"));
    hide.widget_info(|| WidgetInfo::labeled(WidgetType::Button, true, "Hide"));
    let wanted = ui.rect_contains_pointer(card) || pin.has_focus() || hide.has_focus();
    let shown = ui.ctx().animate_bool_with_time(Id::new("controls"), wanted, if reduced_motion { 0.0 } else { 0.16 });
    if shown > 0.0 {
        let mut faded = painter.clone();
        faded.multiply_opacity(shown);
        paint_button(&faded, &pin, colors, pinned, &[&[(-2.5, -5.5), (2.5, -5.5)],
            &[(-1.8, -5.5), (-1.8, -1.5), (-4.0, 1.5), (4.0, 1.5), (1.8, -1.5), (1.8, -5.5)], &[(0.0, 1.5), (0.0, 5.5)]]);
        paint_button(&faded, &hide, colors, false, &[&[(-4.0, -4.0), (4.0, 4.0)], &[(4.0, -4.0), (-4.0, 4.0)]]);
    }
    if pin.on_hover_cursor(CursorIcon::PointingHand).clicked() {
        actions.push(Action::Pin(!pinned));
    }
    if hide.on_hover_cursor(CursorIcon::PointingHand).clicked() {
        actions.push(Action::Hide);
    }

    for (i, row) in rows.iter().enumerate() {
        let min = pos2(card.left() + 12.0, card.top() + HEADER + i as f32 * ROW);
        let rect = Rect::from_min_size(min, vec2(card.width() - 24.0, ROW));
        let response = ui.interact(rect, Id::new(("row", &row.id)), Sense::click()).on_hover_cursor(CursorIcon::PointingHand);
        response.widget_info(|| WidgetInfo::selected(WidgetType::Checkbox, true, row.done, &row.title));
        let t = ui.ctx().animate_bool_with_time_and_easing(response.id, row.done, seconds, cubic_out);
        paint_row(&painter, &response, row, t, colors);
        if response.clicked() {
            actions.push(Action::Toggle(row.id.clone()));
        }
    }
    actions
}

fn paint_focus(painter: &Painter, response: &Response, colors: &Palette, radius: u8) {
    if response.hovered() {
        painter.rect_filled(response.rect, CornerRadius::same(radius), colors.hover);
    }
    if response.has_focus() {
        let stroke = Stroke::new(2.0, colors.accent);
        painter.rect_stroke(response.rect, CornerRadius::same(radius), stroke, StrokeKind::Inside);
    }
}

fn paint_button(painter: &Painter, response: &Response, colors: &Palette, on: bool, lines: &[&[(f32, f32)]]) {
    paint_focus(painter, response, colors, 8);
    let color = if on { colors.accent } else if response.hovered() { colors.text } else { colors.muted };
    for line in lines {
        let points = line.iter().map(|&(x, y)| response.rect.center() + vec2(x, y)).collect();
        painter.add(Shape::line(points, Stroke::new(1.5, color)));
    }
}

fn paint_row(painter: &Painter, response: &Response, row: &Row, t: f32, colors: &Palette) {
    paint_focus(painter, response, colors, 11);
    let rect = response.rect;
    let center = pos2(rect.left() + 22.0, rect.center().y);
    let mix = |a: Color32, b: Color32| a.lerp_to_gamma(b, t);
    painter.circle(center, 9.5, mix(Color32::TRANSPARENT, colors.accent), Stroke::new(1.5, mix(colors.ring, colors.accent)));
    if t > 0.0 {
        let check = [vec2(-3.4, 0.3), vec2(-1.1, 2.6), vec2(3.4, -2.4)].map(|v| center + v);
        painter.add(Shape::line(partial_line(&check, t), Stroke::new(lerp(1.0..=1.9, t), colors.on_accent)));
    }
    let mut job = egui::text::LayoutJob::simple_singleline(row.title.clone(), theme::body(15.0), mix(colors.text, colors.muted));
    job.wrap = egui::text::TextWrapping::truncate_at_width(rect.width() - 46.0 - 12.0);
    let galley = painter.layout_job(job);
    let at = pos2(rect.left() + 46.0, rect.center().y - galley.size().y / 2.0);
    painter.galley(at, galley, colors.text);
}

#[cfg(test)]
mod tests {
    use super::*;

    fn rows(done: &[bool]) -> Vec<Row> {
        done.iter().enumerate().map(|(i, &done)| Row { id: i.to_string(), title: "x".into(), done }).collect()
    }

    #[test]
    fn subtitle_counts_what_is_left() {
        let day = NaiveDate::from_ymd_opt(2026, 12, 28).unwrap();
        assert_eq!(subtitle(day, &rows(&[true, false, false])), "28 December, 2 left");
        assert_eq!(subtitle(day, &rows(&[true])), "28 December, all done");
    }

    #[test]
    fn window_height_follows_the_list() {
        assert_eq!(window_size(5).y - window_size(4).y, ROW);
    }

    #[test]
    fn partial_line_stops_at_its_share_of_the_length() {
        let l = [pos2(0.0, 0.0), pos2(2.0, 0.0), pos2(2.0, 2.0)];
        assert_eq!(partial_line(&l, 0.75), vec![pos2(0.0, 0.0), pos2(2.0, 0.0), pos2(2.0, 1.0)]);
        assert_eq!(partial_line(&l, 1.0), l.to_vec());
    }

    /// Presses at `from`, moves to `to` and releases there; returns everything the widget asked for.
    fn press(rows: &[Row], from: Pos2, to: Pos2) -> Vec<Action> {
        let ctx = egui::Context::default();
        theme::install(&ctx, true);
        let day = NaiveDate::from_ymd_opt(2026, 12, 28).unwrap();
        let button = |pos, pressed| egui::Event::PointerButton {
            pos,
            button: egui::PointerButton::Primary,
            pressed,
            modifiers: Default::default(),
        };
        let mut actions = Vec::new();
        for events in [
            vec![],
            vec![egui::Event::PointerMoved(from)],
            vec![button(from, true)],
            vec![egui::Event::PointerMoved(to)],
            vec![button(to, false)],
        ] {
            let screen_rect = Some(Rect::from_min_size(Pos2::ZERO, window_size(rows.len())));
            let input = egui::RawInput { events, screen_rect, ..Default::default() };
            let _ = ctx.run_ui(input, |ui| actions.extend(show(ui, rows, day, false, true)));
        }
        actions
    }

    #[test]
    fn clicks_land_on_what_is_under_the_pointer() {
        let rows = rows(&[true, false, false]);
        let at = |x: f32, y: f32| pos2(MARGIN + x, MARGIN + y);
        let click = |p| press(&rows, p, p);
        assert_eq!(click(at(290.0, HEADER + 1.5 * ROW)), vec![Action::Toggle("1".into())]);
        assert_eq!(click(at(258.0, 34.0)), vec![Action::Pin(true)]);
        assert_eq!(click(at(288.0, 34.0)), vec![Action::Hide]);
        assert_eq!(click(at(60.0, 40.0)), vec![]);
        assert_eq!(press(&rows, at(60.0, 40.0), at(90.0, 60.0)), vec![Action::Drag(true)]);
    }
}
