use std::sync::Arc;

use eframe::egui::{
    self,
    epaint::text::{FontTweak, VariationCoords},
    Color32, FontData, FontDefinitions, FontFamily, FontId, Theme,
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
};

pub fn palette(ctx: &egui::Context) -> &'static Palette {
    if ctx.theme() == Theme::Dark { &DARK } else { &LIGHT }
}

const HEADING: &str = "inter-heading";

pub fn heading() -> FontId {
    FontId::new(22.0, FontFamily::Name(HEADING.into()))
}

pub fn body(size: f32) -> FontId {
    FontId::proportional(size)
}

pub fn install(ctx: &egui::Context, dark: bool) {
    static INTER: &[u8] = include_bytes!("../../../app/src/main/res/font/inter.ttf");
    let inter = |weight: f32| {
        let coords = VariationCoords::new([(b"wght", weight)]);
        Arc::new(FontData::from_static(INTER).tweak(FontTweak { coords, ..Default::default() }))
    };
    let mut fonts = FontDefinitions::empty();
    fonts.font_data.insert("inter".into(), inter(450.0));
    fonts.font_data.insert(HEADING.into(), inter(600.0));
    fonts.families.insert(FontFamily::Proportional, vec!["inter".into()]);
    fonts.families.insert(FontFamily::Monospace, vec!["inter".into()]);
    fonts.families.insert(FontFamily::Name(HEADING.into()), vec![HEADING.into()]);
    ctx.set_fonts(fonts);
    ctx.set_theme(if dark { Theme::Dark } else { Theme::Light });
}
