use std::sync::Arc;

use eframe::egui::{
    self,
    epaint::{
        text::{FontTweak, VariationCoords},
        Shadow,
    },
    vec2, Color32, CornerRadius, FontData, FontDefinitions, FontFamily, FontId, Stroke, TextStyle, Theme, Visuals,
};

pub struct Palette {
    pub background: Color32,
    pub text: Color32,
    pub muted: Color32,
    pub line: Color32,
    pub ring: Color32,
    pub accent: Color32,
    pub on_accent: Color32,
    pub hover: Color32,
    pub shadow: Color32,
    pub error: Color32,
}

pub const DARK: Palette = Palette {
    background: Color32::from_rgb(0x15, 0x18, 0x1A),
    text: Color32::from_rgb(0xEE, 0xF0, 0xF0),
    muted: Color32::from_rgb(0x94, 0x9B, 0x9E),
    line: Color32::from_rgb(0x2A, 0x2D, 0x2F),
    ring: Color32::from_rgb(0x69, 0x71, 0x74),
    accent: Color32::from_rgb(0x1F, 0xC7, 0xB2),
    on_accent: Color32::from_rgb(0x0B, 0x1F, 0x1C),
    hover: Color32::from_rgb(0x1E, 0x21, 0x23),
    shadow: Color32::from_black_alpha(90),
    error: Color32::from_rgb(0xFF, 0x6B, 0x5E),
};

pub const LIGHT: Palette = Palette {
    background: Color32::from_rgb(0xFB, 0xFB, 0xFA),
    text: Color32::from_rgb(0x19, 0x1C, 0x1D),
    muted: Color32::from_rgb(0x63, 0x6B, 0x6E),
    line: Color32::from_rgb(0xE4, 0xE5, 0xE4),
    ring: Color32::from_rgb(0x8D, 0x96, 0x98),
    accent: Color32::from_rgb(0x0B, 0x7A, 0x6C),
    on_accent: Color32::WHITE,
    hover: Color32::from_rgb(0xF2, 0xF3, 0xF2),
    shadow: Color32::from_black_alpha(60),
    error: Color32::from_rgb(0xC4, 0x35, 0x2A),
};

/// The desktop widget: the colours of the phone's checklist widget, which is dark in light mode too.
pub const WIDGET: Palette = Palette {
    // #161412 at the phone's 94%.
    background: Color32::from_rgba_premultiplied(0x15, 0x13, 0x11, 0xF0),
    text: Color32::from_rgb(0xF1, 0xEC, 0xE6),
    muted: Color32::from_rgb(0xAF, 0xAB, 0xA6),
    line: Color32::from_rgb(0x2E, 0x2B, 0x28),
    ring: Color32::from_rgb(0x63, 0x60, 0x5C),
    on_accent: Color32::from_rgb(0x16, 0x14, 0x12),
    hover: Color32::from_rgb(0x24, 0x21, 0x1F),
    ..DARK
};
/// A finished goal's title on the widget.
pub const WIDGET_DONE: Color32 = Color32::from_rgb(0x84, 0x80, 0x7C);

pub fn palette(ctx: &egui::Context) -> &'static Palette {
    if ctx.theme() == Theme::Dark { &DARK } else { &LIGHT }
}

const HEADING: &str = "inter-heading";

pub fn heading() -> FontId {
    FontId::new(22.0, FontFamily::Name(HEADING.into()))
}

/// The count at the top of the widget.
pub fn count() -> FontId {
    FontId::new(17.0, FontFamily::Name(HEADING.into()))
}

pub fn body(size: f32) -> FontId {
    FontId::proportional(size)
}

static INTER: &[u8] = include_bytes!("../../../app/src/main/res/font/inter.ttf");

fn fonts() -> FontDefinitions {
    let inter = |weight: f32| {
        let coords = VariationCoords::new([(b"wght", weight)]);
        Arc::new(FontData::from_static(INTER).tweak(FontTweak { coords, ..Default::default() }))
    };
    // The built-in set is kept only for its emoji, which people may type in a goal's title.
    let mut fonts = FontDefinitions::default();
    fonts.font_data.insert("inter".into(), inter(450.0));
    fonts.font_data.insert(HEADING.into(), inter(600.0));
    let family = |first: &str| vec![first.into(), "NotoEmoji-Regular".into(), "emoji-icon-font".into()];
    fonts.families.insert(FontFamily::Proportional, family("inter"));
    fonts.families.insert(FontFamily::Monospace, family("inter"));
    fonts.families.insert(FontFamily::Name(HEADING.into()), family(HEADING));
    fonts
}

fn visuals(colors: &Palette, dark: bool) -> Visuals {
    let mut v = if dark { Visuals::dark() } else { Visuals::light() };
    v.panel_fill = colors.background;
    v.window_fill = colors.background;
    v.window_stroke = Stroke::new(1.0, colors.line);
    v.window_corner_radius = CornerRadius::same(12);
    v.menu_corner_radius = CornerRadius::same(12);
    v.window_shadow = Shadow { offset: [0, 6], blur: 16, spread: 0, color: colors.shadow };
    v.popup_shadow = v.window_shadow;
    v.extreme_bg_color = colors.hover;
    v.text_edit_bg_color = Some(colors.hover);
    v.weak_text_color = Some(colors.muted);
    v.hyperlink_color = colors.accent;
    v.error_fg_color = colors.error;
    v.selection.bg_fill = colors.accent.gamma_multiply(0.35);
    v.selection.stroke = Stroke::new(1.5, colors.accent);
    let w = &mut v.widgets;
    for state in [&mut w.noninteractive, &mut w.inactive, &mut w.hovered, &mut w.active, &mut w.open] {
        state.corner_radius = CornerRadius::same(10);
        state.fg_stroke = Stroke::new(1.5, colors.text);
        state.bg_stroke = Stroke::new(1.0, colors.line);
        state.bg_fill = colors.hover;
        state.weak_bg_fill = colors.hover;
        state.expansion = 0.0;
    }
    w.hovered.bg_stroke.color = colors.ring;
    w.active.bg_stroke.color = colors.accent;
    v
}

pub fn install(ctx: &egui::Context, dark: bool) {
    ctx.set_fonts(fonts());
    ctx.set_visuals_of(Theme::Dark, visuals(&DARK, true));
    ctx.set_visuals_of(Theme::Light, visuals(&LIGHT, false));
    ctx.all_styles_mut(|style| {
        style.spacing.item_spacing = vec2(8.0, 8.0);
        style.spacing.button_padding = vec2(14.0, 8.0);
        style.spacing.interact_size.y = 36.0;
        style.spacing.menu_margin = 6.0.into();
        for font in style.text_styles.values_mut() {
            font.size = 14.0;
        }
        style.text_styles.insert(TextStyle::Small, body(13.0));
        style.text_styles.insert(TextStyle::Heading, heading());
    });
    set_dark(ctx, dark);
}

pub fn set_dark(ctx: &egui::Context, dark: bool) {
    ctx.set_theme(if dark { Theme::Dark } else { Theme::Light });
}
