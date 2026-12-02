//! Law Viewer (Windows) — xem văn bản luật PDF/DOCX có cây đề mục.
//! Không license/khóa kích hoạt. Bản phát hành kèm OCR (pdfium.dll +
//! Tesseract cài 1 lần) — xem README.
//!
//! Không hiện cửa sổ cmd kèm theo: bản release chạy với subsystem
//! "windows" (dòng `windows_subsystem` dưới). Bản debug giữ console
//! để còn thấy log khi chạy `cargo test` / `cargo run`.

#![cfg_attr(not(debug_assertions), windows_subsystem = "windows")]

mod app;
mod extract;
mod gemini;
mod model;
mod muse_assist;
mod outline;

fn main() -> eframe::Result<()> {
    let options = eframe::NativeOptions {
        viewport: egui::ViewportBuilder::default()
            .with_inner_size([1100.0, 750.0])
            .with_title("Law Viewer")
            // Icon cửa sổ (taskbar/title bar) — cùng file icon với .exe.
            .with_icon(eframe::egui::IconData {
                rgba: include_bytes!("../assets/icon_256.rgba").to_vec(),
                width: 256,
                height: 256,
            }),
        ..Default::default()
    };
    eframe::run_native(
        "Law Viewer",
        options,
        Box::new(|cc| Ok(Box::new(app::LawViewerApp::new(cc)))),
    )
}
