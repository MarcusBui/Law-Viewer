//! Giao diện Law Viewer: 2 cột như ảnh mẫu.
//!
//! Trái: ô tìm kiếm (không dấu qua `fold_vi`) + cây đề mục Phần/Chương/
//! Mục/Điều — bấm nhảy tới Điều, Phần/Chương gập/mở được.
//! Phải: nội dung text của Điều đang chọn (cắt theo `line_no`, không
//! render toàn văn mỗi frame).
//!
//! Nhanh: outline + text được parse **1 lần lúc mở file** và cache trong
//! `LawViewerApp` (`lines`, `outline`); `update()` chỉ vẽ từ cache, không
//! parse lại. Tìm kiếm chỉ lọc cây đã cache (chuỗi fold tính 1 lần).

use crate::{
    extract::{extract_file, extract_pdf_with_ocr_fallback, ocr_available, render_page_png, Extracted},
    model::fold_vi,
    muse_assist::{alpha_chars, apply_imported, export_prompt, needs_muse_help, preview_imported},
    outline::{clean_lines, format_preamble, format_section_body, outline_from_paragraphs, parse_outline, section_lines, HeaderCell, LawNode, OutlineLevel},
};
use std::{collections::HashSet, fs, path::PathBuf};

/// 1 ô đầu văn bản 2 cột: ô trống thì chừa 1 dòng trắng để hàng thẳng
/// với ô còn lại (vd tiêu ngữ đứng 1 mình, cột trái trống).
fn header_cell(ui: &mut egui::Ui, cell: &HeaderCell) {
    if cell.text.is_empty() {
        ui.label(" ");
    } else if cell.bold {
        ui.label(egui::RichText::new(&cell.text).strong());
    } else {
        ui.label(&cell.text);
    }
}

pub struct LawViewerApp {
    file_name: Option<String>,
    file_path: Option<PathBuf>,
    scan_suspect: bool,
    /// Text layer có vẻ là OCR rác của máy scan (đủ chữ nhưng toàn ký tự lạ).
    garbage_layer: bool,
    // --- "Nhờ Muse đọc hộ" (luồng thủ công qua chat, không phải API) ---
    /// Số trang PDF (1-based) để xuất PNG. App chưa map Điều→số trang nên
    /// user nhập theo file PDF gốc.
    muse_page_no: usize,
    /// Đã hiện + user đã xác nhận cảnh báo riêng tư 1 lần trong phiên này.
    muse_warned: bool,
    /// Đang hiện bảng cảnh báo riêng tư, chờ user xác nhận/hủy.
    muse_show_warning: bool,
    muse_export_dir: Option<PathBuf>,
    muse_status: String,
    muse_import_text: String,
    /// Preview kết quả paste từ Muse: (dòng, node) — chưa ghi vào cache.
    muse_import_preview: Option<(Vec<String>, Vec<LawNode>)>,
    /// Toàn văn đã chuẩn hóa, chia dòng (cùng cách parse_outline tính line_no).
    lines: Vec<String>,
    /// Cây đề mục — parse 1 lần lúc mở file.
    outline: Vec<LawNode>,
    /// Chuỗi tìm kiếm đã fold (tính 1 lần khi gõ, không tính lại mỗi frame).
    search: String,
    search_folded: String,
    /// Index node đang chọn trong `outline`.
    selected: Option<usize>,
    /// Index các node Phần/Chương đang gập (mặc định mở hết).
    collapsed: HashSet<usize>,
    /// Hiện toàn văn thay vì chỉ Điều đang chọn.
    show_full_text: bool,
    status: String,
    error: Option<String>,
}

impl Default for LawViewerApp {
    fn default() -> Self {
        Self {
            file_name: None,
            file_path: None,
            scan_suspect: false,
            garbage_layer: false,
            muse_page_no: 1,
            muse_warned: false,
            muse_show_warning: false,
            muse_export_dir: None,
            muse_status: String::new(),
            muse_import_text: String::new(),
            muse_import_preview: None,
            lines: Vec::new(),
            outline: Vec::new(),
            search: String::new(),
            search_folded: String::new(),
            selected: None,
            collapsed: HashSet::new(),
            show_full_text: false,
            status: "Chưa mở file. Bấm “Mở file PDF / DOCX” để xem văn bản luật.".into(),
            error: None,
        }
    }
}

impl LawViewerApp {
    pub fn new(cc: &eframe::CreationContext<'_>) -> Self {
        setup_fonts(&cc.egui_ctx);
        cc.egui_ctx.set_visuals(egui::Visuals::light());
        Self::default()
    }

    /// Mở file, trích text + parse outline 1 lần, cache lại.
    /// PDF scan: nếu bản nhẹ không có OCR thì báo rõ, không trả text rỗng lặng lẽ.
    fn open_file(&mut self, path: PathBuf) {
        self.error = None;
        self.selected = None;
        self.collapsed.clear();
        self.show_full_text = false;
        self.file_path = Some(path.clone());
        self.scan_suspect = false;
        self.garbage_layer = false;
        self.muse_show_warning = false;
        self.muse_export_dir = None;
        self.muse_status.clear();
        self.muse_import_text.clear();
        self.muse_import_preview = None;
        self.muse_page_no = 1;
        let name = path.file_name().map(|n| n.to_string_lossy().into_owned()).unwrap_or_default();
        let is_pdf = path.extension().map(|e| e.eq_ignore_ascii_case("pdf")).unwrap_or(false);

        let extracted: Result<Extracted, String> = if is_pdf {
            // PDF: thử trích text trước; scan thì fallback OCR (nếu có feature ocr).
            match extract_pdf_with_ocr_fallback(&path) {
                Ok(e) => Ok(e),
                Err(msg) => Err(msg),
            }
        } else {
            extract_file(&path)
        };

        match extracted {
            Ok(e) => {
                self.lines = clean_lines(&e.text);
                // DOCX: ưu tiên heading style; PDF/TXT: regex trên text.
                self.outline = if !e.paragraphs.is_empty()
                    && e.paragraphs.iter().any(|p| p.style.is_some())
                {
                    outline_from_paragraphs(&e.paragraphs)
                } else {
                    parse_outline(&e.text)
                };
                // Chọn Điều đầu tiên (nếu có) để phải có nội dung ngay.
                self.selected = self
                    .outline
                    .iter()
                    .position(|n| n.level == OutlineLevel::Dieu)
                    .or_else(|| if self.outline.is_empty() { None } else { Some(0) });
                let n_dieu = self.outline.iter().filter(|n| n.level == OutlineLevel::Dieu).count();
                self.file_name = Some(name);
                self.scan_suspect = e.scan_suspect;
                self.garbage_layer = e.garbage_layer;
                self.status = format!(
                    "{} — {} đề mục ({} Điều), {} dòng. {}",
                    self.file_name.as_deref().unwrap_or(""),
                    self.outline.len(),
                    n_dieu,
                    self.lines.len(),
                    e.method
                );
                if e.garbage_layer {
                    self.error = Some(
                        "Text trong file này có vẻ bị lỗi (nhiều ký tự lạ — có thể \
                        do máy scan tự nhận dạng sai). Bản nhẹ này không kèm OCR; \
                        hãy mở bằng bản OCR (cargo build --release --features ocr)."
                            .into(),
                    );
                } else if e.scan_suspect {
                    self.error = Some(
                        "File trích được rất ít chữ — có thể là bản scan. \
                        Bản nhẹ này không kèm OCR; hãy mở bằng bản OCR \
                        (cargo build --release --features ocr)."
                            .into(),
                    );
                }
            }
            Err(msg) => {
                self.lines.clear();
                self.outline.clear();
                self.file_name = Some(name);
                self.error = Some(msg);
                self.status = "Không mở được file.".into();
            }
        }
    }

    fn pick_file(&mut self) {
        if let Some(path) = rfd::FileDialog::new()
            .add_filter("Văn bản luật", &["pdf", "docx", "txt"])
            .add_filter("PDF", &["pdf"])
            .add_filter("DOCX", &["docx"])
            .pick_file()
        {
            self.open_file(path);
        }
    }

    // ---------------------------------------------------------------
    // "Nhờ Muse đọc hộ" — luồng thủ công qua chat, không phải API.
    // ---------------------------------------------------------------

    /// Số ký tự chữ/số của mục đang xem (hoặc toàn văn nếu chưa chọn mục).
    fn current_section_alpha(&self) -> usize {
        match self.selected {
            Some(idx) if idx < self.outline.len() => {
                let section = section_lines(&self.lines, &self.outline, idx);
                alpha_chars(&section.join("\n"))
            }
            _ => alpha_chars(&self.lines.join("\n")),
        }
    }

    /// Xuất trang PDF hiện tại ra PNG + file prompt, mở thư mục chứa 2 file.
    /// Chỉ gọi sau khi user đã xác nhận cảnh báo riêng tư.
    fn do_muse_export(&mut self) {
        let Some(path) = self.file_path.clone() else {
            self.muse_status = "Chưa mở file nào.".into();
            return;
        };
        if !path.extension().map(|e| e.eq_ignore_ascii_case("pdf")).unwrap_or(false) {
            self.muse_status = "Chỉ xuất được trang PDF ra PNG. File DOCX/TXT thì copy text rồi gửi cho Muse.".into();
            return;
        }
        let page_no = self.muse_page_no.max(1);
        let stamp = std::time::SystemTime::now()
            .duration_since(std::time::UNIX_EPOCH)
            .map(|d| d.as_millis())
            .unwrap_or(0);
        let dir = std::env::temp_dir().join("LawViewer").join(format!("muse-{stamp}"));
        if let Err(e) = fs::create_dir_all(&dir) {
            self.muse_status = format!("Không tạo được thư mục tạm: {e}");
            return;
        }
        let png_path = dir.join(format!("trang-{page_no}.png"));
        // Không có feature `ocr` thì render_page_png trả Err rõ ràng
        // ("cần bật ocr để xuất ảnh") — app chỉ hiển thị lại, không bịa.
        if let Err(e) = render_page_png(&path, page_no - 1, &png_path) {
            self.muse_status = e;
            return;
        }
        let prompt = export_prompt(
            self.file_name.as_deref().unwrap_or(""),
            page_no,
        );
        let prompt_path = dir.join("prompt-gui-muse.txt");
        if let Err(e) = fs::write(&prompt_path, prompt) {
            self.muse_status = format!("Không ghi được file prompt: {e}");
            return;
        }
        self.muse_export_dir = Some(dir.clone());
        self.muse_status = format!(
            "Đã xuất trang {page_no} ra PNG + file prompt. App không tự gửi đi đâu — bồ tự gửi 2 file này cho Muse trong chat."
        );
        if let Err(e) = open::that(&dir) {
            self.muse_status = format!("{}. Không mở được thư mục tự động ({e}), đường dẫn: {}", self.muse_status, dir.display());
        }
    }

    /// Khối "Nhờ Muse đọc hộ" ở cuối cột nội dung. Chỉ hiện khi trang
    /// hiện tại trích text được ít ký tự / OCR local độ tin cậy thấp.
    fn ui_muse_assist(&mut self, ui: &mut egui::Ui) {
        if self.lines.is_empty() || !needs_muse_help(self.scan_suspect, self.current_section_alpha()) {
            return;
        }
        ui.separator();
        ui.heading("Nhờ Muse đọc hộ");
        ui.label(
            "Trang này trích text được rất ít chữ (có thể là bản scan) nên máy đọc không chắc. \
            Bồ có thể nhờ Muse đọc ảnh trang này hộ — app chỉ chuẩn bị file, không tự gửi gì đi.",
        );
        ui.horizontal(|ui| {
            ui.label("Trang PDF cần xuất:");
            ui.add(egui::DragValue::new(&mut self.muse_page_no).range(1..=9999));
            ui.label("(nhập số trang theo file PDF gốc — app chưa map Điều→số trang)");
        });
        if ui.button("Nhờ Muse đọc hộ — xuất trang này ra PNG").clicked() {
            if self.muse_warned {
                self.do_muse_export();
            } else {
                self.muse_show_warning = true;
            }
        }
        if self.muse_show_warning {
            ui.separator();
            ui.colored_label(
                egui::Color32::DARK_RED,
                "⚠ Riêng tư — đọc kỹ trước khi tiếp tục:\n\
                • Chỉ gửi đúng 1 trang này (file PNG + file prompt), không gửi toàn bộ văn bản.\n\
                • Cần mạng: bồ tự gửi 2 file cho Muse trong chat, app không tự gửi đi đâu.\n\
                • Trang luật có thể chứa thông tin nhạy cảm — chỉ gửi khi bồ đồng ý.",
            );
            ui.horizontal(|ui| {
                if ui.button("Tôi hiểu, chỉ gửi đúng trang này — xuất file").clicked() {
                    self.muse_warned = true;
                    self.muse_show_warning = false;
                    self.do_muse_export();
                }
                if ui.button("Hủy").clicked() {
                    self.muse_show_warning = false;
                }
            });
        }
        if let Some(dir) = self.muse_export_dir.clone() {
            ui.label(format!("Đã xuất vào: {}", dir.display()));
            if ui.button("Mở lại thư mục đã xuất").clicked() {
                let _ = open::that(&dir);
            }
        }
        if !self.muse_status.is_empty() {
            ui.label(&self.muse_status);
        }

        // --- Nhập kết quả từ Muse ---
        ui.separator();
        ui.label("Nhập kết quả từ Muse:");
        ui.label("Paste text Muse trả về vào ô dưới, bấm “Xem trước cây Điều” để kiểm tra, rồi bấm “Lưu vào cache” mới ghi — xem trước không ghi gì.");
        ui.add(
            egui::TextEdit::multiline(&mut self.muse_import_text)
                .hint_text("Paste text Muse trả về vào đây…")
                .desired_rows(6)
                .desired_width(f32::INFINITY),
        );
        if ui.button("Xem trước cây Điều").clicked() {
            if self.muse_import_text.trim().is_empty() {
                self.muse_status = "Ô nhập đang trống — paste text Muse trả về rồi bấm lại.".into();
                self.muse_import_preview = None;
            } else {
                let preview = preview_imported(&self.muse_import_text);
                if preview.1.is_empty() {
                    self.muse_status = "Không parse được Điều nào từ text đã paste — kiểm tra lại định dạng (mỗi Điều 1 dòng: “Điều 1. …”). Chưa ghi gì.".into();
                } else {
                    self.muse_status = format!("Xem trước: parse được {} đề mục.", preview.1.len());
                }
                self.muse_import_preview = Some(preview);
            }
        }
        if let Some((_, nodes)) = &self.muse_import_preview {
            ui.label("Preview cây Điều (chưa lưu):");
            for n in nodes {
                ui.label(format!("  • {}", n.display()));
            }
            if ui.button("Lưu vào cache").clicked() {
                if let Some((new_lines, new_nodes)) = self.muse_import_preview.take() {
                    let sel = apply_imported(
                        &mut self.lines,
                        &mut self.outline,
                        self.selected,
                        new_lines,
                        new_nodes,
                    );
                    self.selected = sel;
                    self.muse_import_text.clear();
                    self.muse_status = "Đã lưu kết quả từ Muse vào cache (chỉ mục đang xem được thay).".into();
                    self.status = format!(
                        "{} — {} đề mục ({} Điều), {} dòng. (đã nhập từ Muse)",
                        self.file_name.as_deref().unwrap_or(""),
                        self.outline.len(),
                        self.outline.iter().filter(|n| n.level == OutlineLevel::Dieu).count(),
                        self.lines.len()
                    );
                }
            }
        }
    }

    /// Node có hiện trong cây không: khớp tìm kiếm + không nằm trong
    /// nhánh Phần/Chương đang gập.
    fn node_visible(&self, idx: usize) -> bool {
        if !self.search_folded.is_empty() {
            let n = &self.outline[idx];
            let hay = fold_vi(&n.display());
            if !hay.contains(&self.search_folded) {
                // Vẫn hiện Phần/Chương cha nếu có con khớp tìm kiếm.
                let level = n.level;
                if matches!(level, OutlineLevel::Phan | OutlineLevel::Chuong) {
                    return self.outline[idx + 1..].iter().take_while(|m| m.level > level).any(|m| {
                        fold_vi(&m.display()).contains(&self.search_folded)
                    });
                }
                return false;
            }
            return true;
        }
        // Kiểm tra cha gần nhất là Phần/Chương có đang gập không.
        let level = self.outline[idx].level;
        for j in (0..idx).rev() {
            let p = &self.outline[j];
            if p.level < level && self.collapsed.contains(&j) {
                return false;
            }
            if p.level < level {
                break;
            }
        }
        true
    }

    fn ui_outline(&mut self, ui: &mut egui::Ui) {
        ui.heading("Đề mục");
        ui.separator();
        if self.outline.is_empty() {
            ui.label("Chưa có đề mục.\nMở file PDF/DOCX có chữ để xem cây Phần / Chương / Điều.");
            return;
        }
        egui::ScrollArea::vertical().auto_shrink([false, false]).show(ui, |ui| {
            // Clone index để tránh borrow checker khi selected thay đổi trong vòng lặp.
            let indices: Vec<usize> = (0..self.outline.len()).filter(|&i| self.node_visible(i)).collect();
            for idx in indices {
                let node = self.outline[idx].clone();
                let is_parent = matches!(node.level, OutlineLevel::Phan | OutlineLevel::Chuong);
                let collapsed = self.collapsed.contains(&idx);
                let selected = self.selected == Some(idx);
                ui.horizontal(|ui| {
                    ui.add_space(node.level.indent());
                    if is_parent {
                        let label = if collapsed { "▸" } else { "▾" };
                        if ui.small_button(label).clicked() {
                            if collapsed {
                                self.collapsed.remove(&idx);
                            } else {
                                self.collapsed.insert(idx);
                            }
                        }
                    } else {
                        ui.add_space(14.0);
                    }
                    if ui.selectable_label(selected, node.display()).clicked() {
                        self.selected = Some(idx);
                        self.show_full_text = false;
                    }
                });
            }
        });
    }

    fn ui_content(&mut self, ui: &mut egui::Ui) {
        let title = self.file_name.clone().unwrap_or_else(|| "Law Viewer".into());
        ui.heading(&title);
        ui.horizontal(|ui| {
            ui.checkbox(&mut self.show_full_text, "Xem toàn văn");
            if ui.button("Mở file PDF / DOCX").clicked() {
                self.pick_file();
            }
        });
        ui.separator();

        if let Some(err) = &self.error {
            ui.colored_label(egui::Color32::DARK_RED, err);
            ui.separator();
        }
        if self.lines.is_empty() {
            ui.label("Chưa mở file nào.\n\nMở file PDF hoặc DOCX của văn bản luật (vd. Bộ luật Hình sự) để xem cây đề mục bên trái và nội dung từng Điều bên phải.");
            return;
        }
        if self.show_full_text {
            egui::ScrollArea::vertical().auto_shrink([false, false]).show(ui, |ui| {
                for line in &self.lines {
                    ui.label(line);
                }
            });
            self.ui_muse_assist(ui);
            return;
        }
        match self.selected {
            Some(idx) if idx < self.outline.len() => {
                let node = self.outline[idx].clone();
                // Phần mở đầu không hiện tiêu đề "Mở đầu" trong nội dung —
                // trong cây đề mục ghi "Mở đầu" là đủ, thân bắt đầu luôn
                // bằng quốc hiệu, tiêu ngữ (góp ý user 02/12/2026).
                if node.level != OutlineLevel::MoDau {
                    ui.heading(node.display());
                    ui.separator();
                }
                let section = section_lines(&self.lines, &self.outline, idx);
                egui::ScrollArea::vertical().auto_shrink([false, false]).show(ui, |ui| {
                    if node.level == OutlineLevel::MoDau {
                        // Đầu văn bản 2 cột như bản gốc: trái = cơ quan +
                        // "Số:", phải = quốc hiệu + tiêu ngữ + ngày. Mỗi cột
                        // là 1 cột dọc, mỗi ô căn giữa trong nửa của mình.
                        // (egui không căn đều 2 bên được như Android nên
                        // thân chỉ nối dòng cho liền mạch, mép phải vẫn
                        // chưa đều được.)
                        let pre = format_preamble(&section);
                        ui.columns(2, |cols| {
                            for row in &pre.header_rows {
                                cols[0].vertical_centered(|ui| {
                                    header_cell(ui, &row.left);
                                });
                                cols[1].vertical_centered(|ui| {
                                    header_cell(ui, &row.right);
                                });
                            }
                        });
                        if !pre.type_line.is_empty() {
                            ui.vertical_centered(|ui| {
                                ui.label(egui::RichText::new(&pre.type_line).strong());
                            });
                        }
                        if !pre.name.is_empty() {
                            ui.vertical_centered(|ui| {
                                ui.label(egui::RichText::new(&pre.name).strong());
                            });
                        }
                        for para in pre.body {
                            ui.label(&para);
                        }
                    } else {
                        // Thân đã nối dòng thành đoạn (reflow) để đọc liền mạch.
                        for para in format_section_body(&section) {
                            ui.label(&para.text);
                        }
                    }
                });
            }
            _ => {
                ui.label("Chọn một Điều trong cây đề mục bên trái để xem nội dung.");
            }
        }
        self.ui_muse_assist(ui);
    }
}

impl eframe::App for LawViewerApp {
    fn update(&mut self, ctx: &egui::Context, _frame: &mut eframe::Frame) {
        egui::TopBottomPanel::top("top").show(ctx, |ui| {
            ui.horizontal(|ui| {
                ui.heading("Law Viewer");
                ui.label("— xem văn bản luật PDF / DOCX");
                ui.with_layout(egui::Layout::right_to_left(egui::Align::Center), |ui| {
                    if ui.button("Mở file PDF / DOCX").clicked() {
                        self.pick_file();
                    }
                });
            });
            ui.horizontal(|ui| {
                ui.label("Tìm:");
                let mut changed = false;
                let resp = ui.add(
                    egui::TextEdit::singleline(&mut self.search)
                        .hint_text("gõ không dấu cũng được, vd: dieu 1, nhiem vu")
                        .desired_width(320.0),
                );
                if resp.changed() {
                    changed = true;
                }
                if changed {
                    self.search_folded = fold_vi(&self.search);
                }
                if !self.search.is_empty() && ui.button("✕").clicked() {
                    self.search.clear();
                    self.search_folded.clear();
                }
                ui.label(if ocr_available() { "OCR: bật" } else { "OCR: tắt (bản nhẹ)" });
            });
        });

        egui::TopBottomPanel::bottom("status").show(ctx, |ui| {
            ui.label(&self.status);
        });

        egui::SidePanel::left("outline")
            .resizable(true)
            .default_width(320.0)
            .width_range(220.0..=520.0)
            .show(ctx, |ui| {
                self.ui_outline(ui);
            });

        egui::CentralPanel::default().show(ctx, |ui| {
            self.ui_content(ui);
        });
    }
}

/// Phông tiếng Việt: thử Segoe UI / Tahoma / Arial (Windows), rồi
/// DejaVu / Noto (Linux). Không có file nào thì dùng phông mặc định.
/// Tái dùng từ TuVanBan-PC (`src/app.rs::setup_fonts`).
fn setup_fonts(ctx: &egui::Context) {
    let mut fonts = egui::FontDefinitions::default();
    let candidates = [
        "C:\\Windows\\Fonts\\segoeui.ttf",
        "C:\\Windows\\Fonts\\tahoma.ttf",
        "C:\\Windows\\Fonts\\arial.ttf",
        "/usr/share/fonts/truetype/dejavu/DejaVuSans.ttf",
        "/usr/share/fonts/truetype/noto/NotoSans-Regular.ttf",
    ];
    for p in candidates {
        if let Ok(bytes) = fs::read(p) {
            fonts.font_data.insert("vn".to_owned(), egui::FontData::from_owned(bytes));
            for fam in [egui::FontFamily::Proportional, egui::FontFamily::Monospace] {
                if let Some(list) = fonts.families.get_mut(&fam) {
                    list.insert(0, "vn".to_owned());
                }
            }
            break;
        }
    }
    ctx.set_fonts(fonts);
}
