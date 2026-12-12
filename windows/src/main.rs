#![cfg_attr(not(debug_assertions), windows_subsystem = "windows")]

mod app;
mod client;
mod endpoints;
mod i18n;
mod markdown;
mod models;
mod storage;
mod theme;

use app::PocketLlmApp;
use egui::ViewportBuilder;

fn main() -> eframe::Result<()> {
    let options = eframe::NativeOptions {
        viewport: ViewportBuilder::default()
            .with_title("PocketLLM")
            .with_inner_size([1120.0, 760.0])
            .with_min_inner_size([760.0, 520.0])
            .with_icon(theme::make_window_icon()),
        ..Default::default()
    };

    eframe::run_native(
        "PocketLLM",
        options,
        Box::new(|cc| Ok(Box::new(PocketLlmApp::new(cc)))),
    )
}
