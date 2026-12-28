//! Line icons, drawn around a centre point.

use eframe::egui::{vec2, Color32, CornerRadius, Painter, Response, Shape, Stroke, StrokeKind};

use super::theme::Palette;

pub type Icon = &'static [&'static [(f32, f32)]];

pub const PIN: Icon = &[
    &[(-2.5, -5.5), (2.5, -5.5)],
    &[(-1.8, -5.5), (-1.8, -1.5), (-4.0, 1.5), (4.0, 1.5), (1.8, -1.5), (1.8, -5.5)],
    &[(0.0, 1.5), (0.0, 5.5)],
];
pub const CLOSE: Icon = &[&[(-4.0, -4.0), (4.0, 4.0)], &[(4.0, -4.0), (-4.0, 4.0)]];
pub const PLUS: Icon = &[&[(-5.0, 0.0), (5.0, 0.0)], &[(0.0, -5.0), (0.0, 5.0)]];
pub const PENCIL: Icon = &[
    &[(-5.5, 5.5), (-4.6, 1.8), (3.0, -5.8), (5.8, -3.0), (-1.8, 4.6), (-5.5, 5.5)],
    &[(1.2, -4.0), (4.0, -1.2)],
];
pub const NOTE: Icon = &[
    &[(-7.5, -4.5), (2.0, -4.5)],
    &[(-7.5, -1.0), (2.0, -1.0)],
    &[(-7.5, 2.5), (-2.0, 2.5)],
    &[(0.5, 6.8), (0.5, 4.9), (5.7, -0.3), (7.6, 1.6), (2.4, 6.8), (0.5, 6.8)],
];
pub const BIN: Icon = &[
    &[(-5.5, -3.5), (5.5, -3.5)],
    &[(-2.0, -3.5), (-2.0, -5.8), (2.0, -5.8), (2.0, -3.5)],
    &[(-4.2, -3.5), (-3.6, 5.8), (3.6, 5.8), (4.2, -3.5)],
];
pub const BACK: Icon = &[&[(2.5, -5.0), (-2.5, 0.0), (2.5, 5.0)]];
pub const NEXT: Icon = &[&[(-2.5, -5.0), (2.5, 0.0), (-2.5, 5.0)]];
pub const SETTINGS: Icon = &[
    &[(-5.5, -3.0), (0.5, -3.0)],
    &[(4.5, -3.0), (5.5, -3.0)],
    &[(2.5, -5.0), (0.5, -3.0), (2.5, -1.0), (4.5, -3.0), (2.5, -5.0)],
    &[(-5.5, 3.0), (-4.5, 3.0)],
    &[(-0.5, 3.0), (5.5, 3.0)],
    &[(-2.5, 1.0), (-4.5, 3.0), (-2.5, 5.0), (-0.5, 3.0), (-2.5, 1.0)],
];

/// The hover background and the keyboard focus ring shared by everything clickable.
pub fn paint_state(painter: &Painter, response: &Response, colors: &Palette, radius: u8) {
    if response.hovered() {
        painter.rect_filled(response.rect, CornerRadius::same(radius), colors.hover);
    }
    if response.has_focus() {
        let stroke = Stroke::new(2.0, colors.accent);
        painter.rect_stroke(response.rect, CornerRadius::same(radius), stroke, StrokeKind::Inside);
    }
}

pub fn paint(painter: &Painter, response: &Response, colors: &Palette, on: bool, icon: Icon) {
    paint_state(painter, response, colors, 8);
    let color = if on { colors.accent } else if response.hovered() { colors.text } else { colors.muted };
    paint_lines(painter, response, color, icon);
}

pub fn paint_lines(painter: &Painter, response: &Response, color: Color32, icon: Icon) {
    for line in icon {
        let points = line.iter().map(|&(x, y)| response.rect.center() + vec2(x, y)).collect();
        painter.add(Shape::line(points, Stroke::new(1.5, color)));
    }
}
