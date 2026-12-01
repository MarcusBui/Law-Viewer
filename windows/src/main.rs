//! Law Viewer (Windows) — xem văn bản luật PDF/DOCX có cây đề mục.
//! Không license/khóa kích hoạt, không kèm OCR mặc định (xem README).

mod app;
mod extract;
mod model;
mod muse_assist;
mod outline;

fn main() -> eframe::Result<()> {
    let options = eframe::NativeOptions {
        viewport: egui::ViewportBuilder::default()
            .with_inner_size([1100.0, 750.0])
            .with_title("Law Viewer"),
        ..Default::default()
    };
    eframe::run_native(
        "Law Viewer",
        options,
        Box::new(|cc| Ok(Box::new(app::LawViewerApp::new(cc)))),
    )
}
