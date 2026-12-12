use crate::models::ThemeMode;
use egui::{
    Color32, Context, CursorIcon, FontData, FontDefinitions, FontFamily, FontId, IconData, Pos2,
    Rect, Response, Rounding, Sense, Stroke, Ui, Vec2, Visuals,
};
use std::sync::Arc;

#[derive(Debug, Clone, Copy)]
pub struct TermColors {
    pub is_dark: bool,
    pub bg: Color32,
    pub bar: Color32,
    pub raised: Color32,
    pub line: Color32,
    pub text: Color32,
    pub dim: Color32,
    pub faint: Color32,
    pub accent: Color32,
    pub on_accent: Color32,
    pub danger: Color32,
    pub ok: Color32,
    pub code_bg: Color32,
}

pub const DARK_TERM: TermColors = TermColors {
    is_dark: true,
    bg: Color32::from_rgb(0x0B, 0x14, 0x22),
    bar: Color32::from_rgb(0x0F, 0x1B, 0x2D),
    raised: Color32::from_rgb(0x16, 0x26, 0x3D),
    line: Color32::from_rgb(0x22, 0x36, 0x4F),
    text: Color32::from_rgb(0xD3, 0xDC, 0xE8),
    dim: Color32::from_rgb(0x7A, 0x8C, 0xA8),
    faint: Color32::from_rgb(0x5A, 0x6D, 0x8C),
    accent: Color32::from_rgb(0xFF, 0xB5, 0x47),
    on_accent: Color32::from_rgb(0x1B, 0x12, 0x04),
    danger: Color32::from_rgb(0xFF, 0x7A, 0x7A),
    ok: Color32::from_rgb(0x8A, 0xD8, 0xA0),
    code_bg: Color32::from_rgb(0x08, 0x10, 0x1C),
};

pub const LIGHT_TERM: TermColors = TermColors {
    is_dark: false,
    bg: Color32::from_rgb(0xEE, 0xF2, 0xF7),
    bar: Color32::from_rgb(0xE3, 0xE9, 0xF1),
    raised: Color32::from_rgb(0xD7, 0xDF, 0xEA),
    line: Color32::from_rgb(0xC3, 0xCE, 0xDC),
    text: Color32::from_rgb(0x13, 0x21, 0x3A),
    dim: Color32::from_rgb(0x52, 0x63, 0x7F),
    faint: Color32::from_rgb(0x83, 0x91, 0xA8),
    accent: Color32::from_rgb(0x9A, 0x5A, 0x00),
    on_accent: Color32::from_rgb(0xFF, 0xFF, 0xFF),
    danger: Color32::from_rgb(0xB8, 0x32, 0x32),
    ok: Color32::from_rgb(0x24, 0x72, 0x4A),
    code_bg: Color32::from_rgb(0xE6, 0xEC, 0xF3),
};

pub fn colors_for(mode: ThemeMode) -> TermColors {
    match mode {
        ThemeMode::Dark => DARK_TERM,
        ThemeMode::Light => LIGHT_TERM,
    }
}

pub fn font_title() -> FontId {
    FontId::new(15.0, FontFamily::Monospace)
}

pub fn font_body() -> FontId {
    FontId::new(14.0, FontFamily::Monospace)
}

pub fn font_small() -> FontId {
    FontId::new(12.5, FontFamily::Monospace)
}

pub fn font_tiny() -> FontId {
    FontId::new(11.5, FontFamily::Monospace)
}

/// Loads embedded JetBrains Mono plus Windows CJK fallback (Microsoft JhengHei / YaHei)
/// so both Latin/code and Traditional/Simplified Chinese render crisply without tofu boxes.
pub fn configure_fonts(ctx: &Context) {
    let mut fonts = FontDefinitions::default();

    fonts.font_data.insert(
        "jetbrains_mono".to_owned(),
        Arc::new(FontData::from_static(include_bytes!(
            "../assets/JetBrainsMono-Regular.ttf"
        ))),
    );

    let cjk_candidates = [
        r"C:\Windows\Fonts\msjh.ttc",
        r"C:\Windows\Fonts\msyh.ttc",
        r"C:\Windows\Fonts\mingliub.ttc",
        r"C:\Windows\Fonts\simhei.ttf",
    ];
    let mut loaded_cjk = false;
    for path in cjk_candidates {
        if let Ok(bytes) = std::fs::read(path) {
            fonts
                .font_data
                .insert("win_cjk".to_owned(), Arc::new(FontData::from_owned(bytes)));
            loaded_cjk = true;
            break;
        }
    }

    for family in [FontFamily::Monospace, FontFamily::Proportional] {
        let entry = fonts.families.entry(family).or_default();
        if loaded_cjk {
            entry.insert(0, "win_cjk".to_owned());
        }
        entry.insert(0, "jetbrains_mono".to_owned());
    }

    ctx.set_fonts(fonts);
}

pub fn apply_theme(ctx: &Context, mode: ThemeMode) {
    let c = colors_for(mode);
    let mut visuals = if c.is_dark {
        Visuals::dark()
    } else {
        Visuals::light()
    };

    visuals.panel_fill = c.bg;
    visuals.window_fill = c.bar;
    visuals.faint_bg_color = c.bar;
    visuals.extreme_bg_color = c.code_bg;
    visuals.code_bg_color = c.raised;
    visuals.override_text_color = Some(c.text);
    visuals.hyperlink_color = c.accent;
    visuals.error_fg_color = c.danger;
    visuals.warn_fg_color = c.accent;

    visuals.selection.bg_fill = Color32::from_rgba_unmultiplied(
        c.accent.r(),
        c.accent.g(),
        c.accent.b(),
        75,
    );
    visuals.selection.stroke = Stroke::new(1.0_f32, c.accent);

    visuals.window_rounding = Rounding::same(4.0);
    visuals.window_stroke = Stroke::new(1.0_f32, c.line);
    visuals.window_shadow = egui::epaint::Shadow::NONE;
    visuals.popup_shadow = egui::epaint::Shadow::NONE;

    visuals.widgets.noninteractive.bg_fill = c.bg;
    visuals.widgets.noninteractive.weak_bg_fill = c.bar;
    visuals.widgets.noninteractive.bg_stroke = Stroke::new(1.0_f32, c.line);
    visuals.widgets.noninteractive.fg_stroke = Stroke::new(1.0_f32, c.text);
    visuals.widgets.noninteractive.rounding = Rounding::same(3.0);

    visuals.widgets.inactive.bg_fill = c.code_bg;
    visuals.widgets.inactive.weak_bg_fill = c.raised;
    visuals.widgets.inactive.bg_stroke = Stroke::new(1.0_f32, c.line);
    visuals.widgets.inactive.fg_stroke = Stroke::new(1.0_f32, c.text);
    visuals.widgets.inactive.rounding = Rounding::same(3.0);

    visuals.widgets.hovered.bg_fill = c.raised;
    visuals.widgets.hovered.weak_bg_fill = c.raised;
    visuals.widgets.hovered.bg_stroke = Stroke::new(1.0_f32, c.accent);
    visuals.widgets.hovered.fg_stroke = Stroke::new(1.0_f32, c.text);
    visuals.widgets.hovered.rounding = Rounding::same(3.0);

    visuals.widgets.active.bg_fill = c.raised;
    visuals.widgets.active.weak_bg_fill = c.raised;
    visuals.widgets.active.bg_stroke = Stroke::new(1.0_f32, c.accent);
    visuals.widgets.active.fg_stroke = Stroke::new(1.0_f32, c.accent);
    visuals.widgets.active.rounding = Rounding::same(3.0);

    visuals.widgets.open.bg_fill = c.raised;
    visuals.widgets.open.bg_stroke = Stroke::new(1.0_f32, c.accent);

    ctx.set_visuals(visuals);

    let mut style = (*ctx.style()).clone();
    style.spacing.scroll = egui::style::ScrollStyle {
        bar_width: 6.0,
        floating: true,
        ..egui::style::ScrollStyle::thin()
    };
    ctx.set_style(style);
}

/// Generates a crisp 64x64 RGBA window icon matching PocketLLM's deep ink-blue + amber `>█` mark.
pub fn make_window_icon() -> IconData {
    let size = 64usize;
    let mut rgba = vec![0u8; size * size * 4];
    let bg = [0x0Bu8, 0x14, 0x22, 0xFF];
    let fg = [0xFFu8, 0xB5, 0x47, 0xFF];

    for y in 0..size {
        for x in 0..size {
            let idx = (y * size + x) * 4;
            rgba[idx..idx + 4].copy_from_slice(&bg);
        }
    }

    let mut put = |x: i32, y: i32| {
        if x >= 0 && y >= 0 && (x as usize) < size && (y as usize) < size {
            let idx = (y as usize * size + x as usize) * 4;
            rgba[idx..idx + 4].copy_from_slice(&fg);
        }
    };

    // Draw sharp amber chevron `>`
    for step in 0..=11 {
        let cx = 16 + step;
        let cy_top = 20 + step;
        let cy_bot = 42 - step;
        for dy in -2..=2 {
            for dx in -2..=2 {
                put(cx + dx, cy_top + dy);
                put(cx + dx, cy_bot + dy);
            }
        }
    }

    // Draw solid amber block cursor `█`
    for y in 25..=44 {
        for x in 37..=48 {
            put(x, y);
        }
    }

    IconData {
        rgba,
        width: size as u32,
        height: size as u32,
    }
}

pub fn term_token(ui: &mut Ui, label: &str, selected: bool, c: TermColors) -> Response {
    let galley = ui
        .painter()
        .layout_no_wrap(label.to_string(), font_small(), if selected { c.on_accent } else { c.text });
    let desired = galley.size() + Vec2::new(18.0, 10.0);
    let (rect, resp) = ui.allocate_exact_size(desired, Sense::click());
    let hovered = resp.hovered();

    let fill = if selected {
        c.accent
    } else if hovered {
        c.raised
    } else {
        Color32::TRANSPARENT
    };
    let border = if selected || hovered { c.accent } else { c.line };

    let painter = ui.painter();
    painter.rect(rect, Rounding::same(3.0), fill, Stroke::new(1.0_f32, border));
    let text_pos = Pos2::new(
        rect.center().x - galley.size().x * 0.5,
        rect.center().y - galley.size().y * 0.5,
    );
    painter.galley(text_pos, galley, if selected { c.on_accent } else { c.text });
    resp.on_hover_cursor(CursorIcon::PointingHand)
}

pub fn term_text_action(
    ui: &mut Ui,
    label: &str,
    color: Color32,
    enabled: bool,
    c: TermColors,
) -> Response {
    let text = format!("[{label}]");
    let draw_color = if enabled { color } else { c.faint };
    let galley = ui
        .painter()
        .layout_no_wrap(text, font_small(), draw_color);
    let desired = galley.size() + Vec2::new(10.0, 6.0);
    let sense = if enabled { Sense::click() } else { Sense::hover() };
    let (rect, resp) = ui.allocate_exact_size(desired, sense);

    if enabled && resp.hovered() {
        ui.painter()
            .rect_filled(rect, Rounding::same(2.0), c.raised);
    }
    let pos = Pos2::new(
        rect.left() + 5.0,
        rect.center().y - galley.size().y * 0.5,
    );
    ui.painter().galley(pos, galley, draw_color);
    if enabled {
        resp.on_hover_cursor(CursorIcon::PointingHand)
    } else {
        resp
    }
}

pub fn term_button(
    ui: &mut Ui,
    label: &str,
    filled: bool,
    enabled: bool,
    min_width: f32,
    c: TermColors,
) -> Response {
    let fg = if !enabled {
        c.faint
    } else if filled {
        c.on_accent
    } else {
        c.text
    };
    let galley = ui.painter().layout_no_wrap(label.to_string(), font_body(), fg);
    let desired = Vec2::new((galley.size().x + 28.0).max(min_width), 36.0);
    let sense = if enabled { Sense::click() } else { Sense::hover() };
    let (rect, resp) = ui.allocate_exact_size(desired, sense);

    let bg = match (filled, enabled, resp.hovered()) {
        (true, true, false) => c.accent,
        (true, true, true) => Color32::from_rgb(
            c.accent.r().saturating_add(14),
            c.accent.g().saturating_add(10),
            c.accent.b().saturating_add(10),
        ),
        (true, false, _) => c.raised,
        (false, true, true) => c.raised,
        (false, _, _) => Color32::TRANSPARENT,
    };
    let stroke_col = if filled && enabled {
        c.accent
    } else if filled {
        c.raised
    } else if enabled && resp.hovered() {
        c.accent
    } else {
        c.line
    };

    let painter = ui.painter();
    painter.rect(rect, Rounding::same(3.0), bg, Stroke::new(1.0_f32, stroke_col));
    let pos = Pos2::new(
        rect.center().x - galley.size().x * 0.5,
        rect.center().y - galley.size().y * 0.5,
    );
    painter.galley(pos, galley, fg);
    if enabled {
        resp.on_hover_cursor(CursorIcon::PointingHand)
    } else {
        resp
    }
}

/// Custom flat terminal fader: 1px rail, 5 quarter ticks, 2px amber active fill, sharp rectangular thumb.
pub fn term_range_bar(ui: &mut Ui, value: &mut f32, c: TermColors) {
    let width = ui.available_width().max(120.0);
    let (rect, resp) = ui.allocate_exact_size(Vec2::new(width, 26.0), Sense::click_and_drag());
    let thumb_w = 6.0;
    let thumb_h = 16.0;
    let pad = thumb_w * 0.5;
    let usable = (rect.width() - thumb_w).max(1.0);

    if resp.clicked() || resp.dragged() {
        if let Some(pos) = resp.interact_pointer_pos() {
            let f = ((pos.x - (rect.left() + pad)) / usable).clamp(0.0, 1.0);
            *value = ((f * 2.0) * 10.0).round() / 10.0;
        }
    }

    let frac = (*value / 2.0).clamp(0.0, 1.0);
    let mid_y = rect.center().y;
    let thumb_x = rect.left() + pad + frac * usable;
    let painter = ui.painter();

    painter.line_segment(
        [Pos2::new(rect.left() + pad, mid_y), Pos2::new(rect.right() - pad, mid_y)],
        Stroke::new(1.0_f32, c.line),
    );
    for i in 0..=4 {
        let tx = rect.left() + pad + (i as f32 / 4.0) * usable;
        let col = if tx <= thumb_x { c.accent } else { c.line };
        painter.line_segment(
            [Pos2::new(tx, mid_y - 3.5), Pos2::new(tx, mid_y + 3.5)],
            Stroke::new(1.0_f32, col),
        );
    }
    painter.line_segment(
        [Pos2::new(rect.left() + pad, mid_y), Pos2::new(thumb_x, mid_y)],
        Stroke::new(2.0_f32, c.accent),
    );
    painter.rect_filled(
        Rect::from_center_size(Pos2::new(thumb_x, mid_y), Vec2::new(thumb_w, thumb_h)),
        Rounding::ZERO,
        c.accent,
    );
    let _ = resp.on_hover_cursor(CursorIcon::PointingHand);
}

pub fn draw_blinking_cursor(ui: &mut Ui, c: TermColors) {
    let time = ui.input(|i| i.time);
    let on = (time % 1.0) < 0.5;
    let (rect, _) = ui.allocate_exact_size(Vec2::new(8.0, 15.0), Sense::hover());
    if on {
        ui.painter().rect_filled(rect, Rounding::ZERO, c.accent);
    }
}

pub fn ascii_spinner_char(time: f64) -> &'static str {
    const FRAMES: [&str; 4] = ["|", "/", "-", "\\"];
    FRAMES[((time * 9.0) as usize) % 4]
}

pub fn hairline_h(ui: &mut Ui, c: TermColors) {
    let (rect, _) = ui.allocate_exact_size(Vec2::new(ui.available_width(), 1.0), Sense::hover());
    ui.painter().rect_filled(rect, Rounding::ZERO, c.line);
}
