//! Giao diện Law Viewer (Windows) — làm lại 02/12/2026 theo skill
//! ui-ux-pro-max + token chung với bản Android (`UX_UI_REDESIGN.md` §3, §6).
//!
//! - 3 chế độ đọc: Sáng / Sepia / Tối (toàn app, lưu theo máy).
//! - Cỡ chữ đọc 14–20 (mặc định 16), đổi ngay, lưu theo máy.
//! - Thân serif (Georgia), tiêu đề sans đậm (Segoe UI Bold). Lưu ý: egui
//!   0.29 KHÔNG có bold thật (`strong()` chỉ đổi màu chữ — epaint ghi
//!   `TODO(emilk): weight (bold)`), nên chữ đậm = family riêng trỏ tới
//!   file font Bold (`segoeuib.ttf` / `georgiab.ttf`).
//! - Top bar: logo + tìm trong đề mục + cỡ chữ + theme + Mở file.
//! - Nội dung tối đa 680px căn giữa, đoạn cách đoạn, Khoản/Điểm thụt khối.
//! - Kéo-thả file vào cửa sổ để mở, Ctrl+O mở hộp chọn file.
//! - Không còn cửa sổ cmd kèm theo (xem `main.rs`).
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

/// Cỡ chữ đọc nhỏ nhất / lớn nhất (mặc định 16 — như bản Android).
const FONT_MIN: f32 = 14.0;
const FONT_MAX: f32 = 20.0;
const FONT_DEFAULT: f32 = 16.0;

/// Chế độ đọc — cùng token với bản Android (sáng/sepia/tối).
#[derive(Clone, Copy, PartialEq, Eq)]
enum Theme {
    Light,
    Sepia,
    Dark,
}

impl Default for Theme {
    fn default() -> Self {
        Self::Light
    }
}

impl Theme {
    fn name(self) -> &'static str {
        match self {
            Self::Light => "Sáng",
            Self::Sepia => "Sepia",
            Self::Dark => "Tối",
        }
    }

    fn from_str(s: &str) -> Self {
        match s.trim().to_lowercase().as_str() {
            "sepia" => Self::Sepia,
            "dark" | "tối" | "toi" => Self::Dark,
            _ => Self::Light,
        }
    }
}

/// Token màu theo theme — cùng hệ với Android (`Theme.kt`).
#[derive(Clone, Copy)]
struct Tokens {
    bg: egui::Color32,
    panel: egui::Color32,
    text: egui::Color32,
    muted: egui::Color32,
    border: egui::Color32,
    selection: egui::Color32,
    accent: egui::Color32,
    error: egui::Color32,
    error_bg: egui::Color32,
    gold: egui::Color32,
}

fn tokens(theme: Theme) -> Tokens {
    match theme {
        Theme::Light => Tokens {
            bg: egui::Color32::from_rgb(0xF7, 0xF9, 0xF8),
            panel: egui::Color32::WHITE,
            text: egui::Color32::from_rgb(0x0F, 0x17, 0x2A),
            muted: egui::Color32::from_rgb(0x47, 0x55, 0x69),
            border: egui::Color32::from_rgb(0xE2, 0xE8, 0xF0),
            selection: egui::Color32::from_rgb(0xE3, 0xF2, 0xEA),
            accent: egui::Color32::from_rgb(0x1F, 0x51, 0x36),
            error: egui::Color32::from_rgb(0xB4, 0x23, 0x18),
            error_bg: egui::Color32::from_rgb(0xFE, 0xF3, 0xF2),
            gold: egui::Color32::from_rgb(0xD9, 0x8E, 0x04),
        },
        Theme::Sepia => Tokens {
            bg: egui::Color32::from_rgb(0xFD, 0xF6, 0xE3),
            panel: egui::Color32::from_rgb(0xFF, 0xFD, 0xF6),
            text: egui::Color32::from_rgb(0x43, 0x34, 0x22),
            muted: egui::Color32::from_rgb(0x7A, 0x6A, 0x53),
            border: egui::Color32::from_rgb(0xE8, 0xDC, 0xC3),
            selection: egui::Color32::from_rgb(0xF5, 0xE6, 0xC8),
            accent: egui::Color32::from_rgb(0x1F, 0x51, 0x36),
            error: egui::Color32::from_rgb(0xB4, 0x23, 0x18),
            error_bg: egui::Color32::from_rgb(0xFD, 0xF0, 0xE0),
            gold: egui::Color32::from_rgb(0x8A, 0x6D, 0x1B),
        },
        Theme::Dark => Tokens {
            bg: egui::Color32::from_rgb(0x10, 0x16, 0x13),
            panel: egui::Color32::from_rgb(0x1B, 0x21, 0x1D),
            text: egui::Color32::from_rgb(0xE8, 0xED, 0xE9),
            muted: egui::Color32::from_rgb(0x9A, 0xA7, 0x9E),
            border: egui::Color32::from_rgb(0x2C, 0x38, 0x31),
            selection: egui::Color32::from_rgb(0x16, 0x3B, 0x27),
            accent: egui::Color32::from_rgb(0x7B, 0xC8, 0xA4),
            error: egui::Color32::from_rgb(0xF9, 0x70, 0x66),
            error_bg: egui::Color32::from_rgb(0x2A, 0x1B, 0x18),
            gold: egui::Color32::from_rgb(0xF2, 0xB5, 0x44),
        },
    }
}

fn visuals_for(theme: Theme) -> egui::Visuals {
    let t = tokens(theme);
    let mut v = match theme {
        Theme::Dark => egui::Visuals::dark(),
        _ => egui::Visuals::light(),
    };
    v.panel_fill = t.panel;
    v.extreme_bg_color = t.bg;
    v.window_fill = t.panel;
    v.override_text_color = Some(t.text);
    // `weak_text_color` là method tính từ widgets.noninteractive — muốn
    // chữ mờ (muted) thì đặt fg_stroke của noninteractive.
    v.widgets.noninteractive.fg_stroke = egui::Stroke::new(1.0_f32, t.muted);
    v.hyperlink_color = t.accent;
    v.error_fg_color = t.error;
    v.warn_fg_color = t.gold;
    v.selection.bg_fill = t.selection;
    v.selection.stroke = egui::Stroke::NONE;
    v.window_stroke = egui::Stroke::new(1.0_f32, t.border);
    // Nút: nền cùng panel + viền mờ, hover/active = xanh nhạt (tint chọn).
    for w in [&mut v.widgets.inactive, &mut v.widgets.hovered, &mut v.widgets.active] {
        w.bg_stroke = egui::Stroke::new(1.0_f32, t.border);
        w.fg_stroke = egui::Stroke::new(1.0_f32, t.text);
    }
    v.widgets.inactive.bg_fill = t.panel;
    v.widgets.inactive.weak_bg_fill = t.panel;
    v.widgets.hovered.bg_fill = t.selection;
    v.widgets.hovered.weak_bg_fill = t.selection;
    v.widgets.active.bg_fill = t.selection;
    v.widgets.active.weak_bg_fill = t.selection;
    v.widgets.active.bg_stroke = egui::Stroke::new(1.0_f32, t.accent);
    v
}

/// Cỡ chữ toàn app theo `font_size` (Heading/Body/Button/Small/Monospace).
fn apply_text_size(ctx: &egui::Context, font_size: f32) {
    let mut style = (*ctx.style()).clone();
    let sans_bold = egui::FontFamily::Name("sans-bold".into());
    style.text_styles.insert(
        egui::TextStyle::Heading,
        egui::FontId::new(font_size + 4.0, sans_bold),
    );
    style.text_styles.insert(
        egui::TextStyle::Body,
        egui::FontId::new(font_size, egui::FontFamily::Proportional),
    );
    style.text_styles.insert(
        egui::TextStyle::Button,
        egui::FontId::new(font_size, egui::FontFamily::Proportional),
    );
    style.text_styles.insert(
        egui::TextStyle::Small,
        egui::FontId::new((font_size - 3.0).max(11.0), egui::FontFamily::Proportional),
    );
    style.text_styles.insert(
        egui::TextStyle::Monospace,
        egui::FontId::new((font_size - 1.0).max(11.0), egui::FontFamily::Monospace),
    );
    style.spacing.item_spacing = egui::vec2(8.0, 6.0);
    style.spacing.button_padding = egui::vec2(10.0, 6.0);
    style.spacing.indent = 20.0;
    ctx.set_style(style);
}

fn serif(size: f32) -> egui::FontId {
    egui::FontId::new(size, egui::FontFamily::Name("serif".into()))
}

fn serif_bold(size: f32) -> egui::FontId {
    egui::FontId::new(size, egui::FontFamily::Name("serif-bold".into()))
}

fn sans_bold(size: f32) -> egui::FontId {
    egui::FontId::new(size, egui::FontFamily::Name("sans-bold".into()))
}

/// File lưu theme + cỡ chữ: `%APPDATA%\LawViewer\settings.txt`
/// (Linux: `~/.config/law-viewer/settings.txt`). Dạng `key=value` mỗi dòng.
fn settings_path() -> Option<PathBuf> {
    if let Ok(appdata) = std::env::var("APPDATA") {
        if !appdata.is_empty() {
            return Some(PathBuf::from(appdata).join("LawViewer").join("settings.txt"));
        }
    }
    std::env::var("HOME")
        .ok()
        .map(|h| PathBuf::from(h).join(".config").join("law-viewer").join("settings.txt"))
}

fn load_settings() -> (Theme, f32, String) {
    let mut theme = Theme::Light;
    let mut font_size = FONT_DEFAULT;
    let mut gemini_key = String::new();
    if let Some(path) = settings_path() {
        if let Ok(text) = fs::read_to_string(&path) {
            for line in text.lines() {
                let (k, v) = match line.split_once('=') {
                    Some(kv) => kv,
                    None => continue,
                };
                match k.trim() {
                    "theme" => theme = Theme::from_str(v),
                    "font_size" => {
                        if let Ok(n) = v.trim().parse::<f32>() {
                            if (FONT_MIN..=FONT_MAX).contains(&n) {
                                font_size = n;
                            }
                        }
                    }
                    // Key API Gemini của user — lưu trên máy này như Android
                    // lưu SharedPreferences, app chỉ gửi tới API của Google.
                    "gemini_api_key" => gemini_key = v.trim().to_string(),
                    _ => {}
                }
            }
        }
    }
    (theme, font_size, gemini_key)
}

fn save_settings(theme: Theme, font_size: f32, gemini_key: &str) {
    let Some(path) = settings_path() else {
        return;
    };
    if let Some(parent) = path.parent() {
        let _ = fs::create_dir_all(parent);
    }
    let _ = fs::write(
        &path,
        format!(
            "theme={}\nfont_size={}\ngemini_api_key={}\n",
            theme.name().to_lowercase(),
            font_size,
            gemini_key.trim()
        ),
    );
}

/// 1 ô đầu văn bản 2 cột: ô trống thì chừa 1 dòng trắng để hàng thẳng
/// với ô còn lại (vd tiêu ngữ đứng 1 mình, cột trái trống).
fn header_cell(ui: &mut egui::Ui, cell: &HeaderCell, font_size: f32) {
    if cell.text.is_empty() {
        ui.label(" ");
    } else if cell.bold {
        ui.label(egui::RichText::new(&cell.text).font(serif_bold(font_size)));
    } else {
        ui.label(egui::RichText::new(&cell.text).font(serif(font_size)));
    }
}

/// Độ thụt khối của 1 đoạn thân (xấp xỉ thụt treo của bản gốc — egui
/// không thụt treo được nên thụt cả khối): Khoản "1. ..." → 24,
/// Điểm "a) ..." → 48, đoạn thường → 0.
fn para_indent(text: &str) -> f32 {
    let t = text.trim_start();
    // Khoản: token đầu là số (tối đa 3 chữ số) + '.' + khoảng trắng.
    if let Some(first) = t.split(' ').next() {
        if first.len() >= 2
            && first.len() <= 4
            && first.ends_with('.')
            && first[..first.len() - 1].chars().all(|c| c.is_ascii_digit())
        {
            return 24.0;
        }
    }
    // Điểm: 1 chữ thường + ')' + khoảng trắng.
    let mut cs = t.chars();
    if let (Some(c1), Some(c2), Some(c3)) = (cs.next(), cs.next(), cs.next()) {
        if c1.is_ascii_lowercase() && c2 == ')' && c3 == ' ' {
            return 48.0;
        }
    }
    0.0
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
    /// Chế độ đọc + cỡ chữ — lưu theo máy (xem `settings_path`).
    theme: Theme,
    font_size: f32,
    /// Theme/cỡ chữ đã áp lên `egui::Context` (áp lại khi đổi).
    applied_theme: Theme,
    applied_font_size: f32,
    /// Logo app (icon 256px) để hiện ở top bar + màn hình trống.
    logo: Option<egui::TextureHandle>,
    // --- "Hỏi Gemini" (như bản Android, xem `gemini.rs`) ---
    /// Số trang PDF (1-based) để gửi Gemini — nhập theo file PDF gốc.
    gemini_page_no: usize,
    /// Key API Gemini của user (lưu trên máy, xem `settings_path`).
    gemini_key: String,
    /// Đang chờ Gemini trả kết quả (luồng riêng).
    gemini_busy: bool,
    /// Đang hiện dialog nhập key Gemini.
    gemini_show_key_dialog: bool,
    /// Ô nhập key trong dialog (chưa lưu).
    gemini_key_draft: String,
    /// Đang hiện dialog kết quả Gemini.
    gemini_show_result: bool,
    /// Text Gemini trả về (chỉ xem, không ghi cho tới khi bấm Lưu).
    gemini_result_text: String,
    /// Trang PDF của kết quả đang xem.
    gemini_result_page: usize,
    /// Preview kết quả Gemini: (dòng, node) — chưa ghi vào cache.
    gemini_preview: Option<(Vec<String>, Vec<LawNode>)>,
    /// Kênh nhận kết quả từ thread gọi Gemini (poll mỗi frame).
    gemini_rx: Option<std::sync::mpsc::Receiver<crate::gemini::GeminiOutcome>>,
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
            theme: Theme::Light,
            font_size: FONT_DEFAULT,
            applied_theme: Theme::Light,
            applied_font_size: 0.0,
            logo: None,
            gemini_page_no: 1,
            gemini_key: String::new(),
            gemini_busy: false,
            gemini_show_key_dialog: false,
            gemini_key_draft: String::new(),
            gemini_show_result: false,
            gemini_result_text: String::new(),
            gemini_result_page: 1,
            gemini_preview: None,
            gemini_rx: None,
        }
    }
}

impl LawViewerApp {
    pub fn new(cc: &eframe::CreationContext<'_>) -> Self {
        setup_fonts(&cc.egui_ctx);
        let (theme, font_size, gemini_key) = load_settings();
        let logo = cc.egui_ctx.load_texture(
            "law-viewer-logo",
            egui::ColorImage::from_rgba_unmultiplied(
                [256, 256],
                include_bytes!("../assets/icon_256.rgba"),
            ),
            egui::TextureOptions::default(),
        );
        let mut app = Self {
            theme,
            font_size,
            applied_theme: theme,
            applied_font_size: font_size,
            logo: Some(logo),
            gemini_key,
            ..Self::default()
        };
        cc.egui_ctx.set_visuals(visuals_for(theme));
        apply_text_size(&cc.egui_ctx, font_size);
        app.status = "Chưa mở file. Bấm “Mở file PDF / DOCX” để xem văn bản luật.".into();
        app
    }

    /// Đổi theme/cỡ chữ + lưu ngay theo máy.
    fn set_theme(&mut self, theme: Theme) {
        if self.theme != theme {
            self.theme = theme;
            save_settings(self.theme, self.font_size, &self.gemini_key);
        }
    }

    fn set_font_size(&mut self, font_size: f32) {
        let clamped = font_size.clamp(FONT_MIN, FONT_MAX);
        if (self.font_size - clamped).abs() > f32::EPSILON {
            self.font_size = clamped;
            save_settings(self.theme, self.font_size, &self.gemini_key);
        }
    }

    /// Mở file, trích text + parse outline 1 lần, cache lại.
    /// PDF scan: nếu chưa cài Tesseract thì báo rõ + nút mở trang tải,
    /// không trả text rỗng lặng lẽ.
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
                if e.garbage_layer && is_pdf {
                    self.error = Some(
                        "Text trong file này có vẻ bị lỗi (nhiều ký tự lạ — có thể \
                        do máy scan tự nhận dạng sai). Đã thử OCR mà vẫn không đọc \
                        sạch được — thử file PDF khác rõ hơn."
                            .into(),
                    );
                } else if e.scan_suspect && is_pdf {
                    self.error = Some(if ocr_available() {
                        "File này có vẻ là bản scan mà OCR vẫn đọc được rất ít chữ — \
                        có thể file quá mờ hoặc là PDF rỗng."
                            .into()
                    } else {
                        "File này có vẻ là bản scan (trích text được rất ít chữ). \
                        Bản này không kèm OCR — dùng bản đầy đủ trên GitHub Actions \
                        (đã kèm OCR) rồi cài thêm Tesseract 1 lần."
                            .into()
                    });
                } else if e.scan_suspect || e.garbage_layer {
                    self.error = Some(
                        "File này trích được rất ít chữ / nhiều ký tự lạ — có thể \
                        file gần như trống hoặc bị lỗi."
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
    // "Hỏi Gemini" — như bản Android (xem `gemini.rs`): bấm nút là app
    // tự gửi ảnh 1 trang PDF tới API Gemini và tự lấy kết quả về.
    // ---------------------------------------------------------------

    /// Bấm nút "Hỏi Gemini": kiểm tra file/key, render trang ra PNG rồi
    /// gọi API trên thread riêng (không đóng băng UI). Kết quả về qua
    /// `gemini_rx`, `update()` poll mỗi frame.
    fn on_gemini_clicked(&mut self, ctx: &egui::Context) {
        let Some(path) = self.file_path.clone() else {
            self.status = "Chưa mở file nào.".into();
            return;
        };
        if !path.extension().map(|e| e.eq_ignore_ascii_case("pdf")).unwrap_or(false) {
            self.status = "Hỏi Gemini chỉ gửi được file PDF — DOCX/TXT thì copy text rồi gửi cho Muse.".into();
            return;
        }
        if self.gemini_key.trim().is_empty() {
            self.gemini_key_draft = String::new();
            self.gemini_show_key_dialog = true;
            return;
        }
        if self.gemini_busy {
            return;
        }
        // Render trang ra PNG (cần feature ocr + pdfium.dll).
        let page_no = self.gemini_page_no.max(1);
        let stamp = std::time::SystemTime::now()
            .duration_since(std::time::UNIX_EPOCH)
            .map(|d| d.as_millis())
            .unwrap_or(0);
        let dir = std::env::temp_dir().join("LawViewer").join(format!("gemini-{stamp}"));
        if let Err(e) = fs::create_dir_all(&dir) {
            self.status = format!("Không tạo được thư mục tạm: {e}");
            return;
        }
        let png_path = dir.join(format!("trang-{page_no}.png"));
        if let Err(e) = render_page_png(&path, page_no - 1, &png_path) {
            self.status = e;
            return;
        }
        let png_bytes = match fs::read(&png_path) {
            Ok(b) => b,
            Err(e) => {
                self.status = format!("Không đọc được file PNG vừa xuất: {e}");
                return;
            }
        };
        let (tx, rx) = std::sync::mpsc::channel::<crate::gemini::GeminiOutcome>();
        self.gemini_rx = Some(rx);
        self.gemini_busy = true;
        self.status = format!("Đang hỏi Gemini (trang {page_no})…");
        let key = self.gemini_key.clone();
        let title = self.file_name.clone().unwrap_or_default();
        // Context phải clone thành owned mới đưa được vào thread (`'static`).
        let ctx_owned = egui::Context::clone(ctx);
        std::thread::spawn(move || {
            let outcome = match crate::gemini::ask_gemini(&key, &png_bytes, &title, page_no) {
                Ok(text) => crate::gemini::GeminiOutcome::Done(text),
                Err(msg) => crate::gemini::GeminiOutcome::Failed(msg),
            };
            let _ = tx.send(outcome);
            ctx_owned.request_repaint();
        });
    }

    /// Lưu kết quả Gemini vào cache (chỉ khi user xem preview rồi bấm Lưu).
    fn save_gemini_result(&mut self) {
        if let Some((new_lines, new_nodes)) = self.gemini_preview.take() {
            let sel = apply_imported(
                &mut self.lines,
                &mut self.outline,
                self.selected,
                new_lines,
                new_nodes,
            );
            self.selected = sel;
            self.gemini_result_text.clear();
            self.gemini_show_result = false;
            self.status = format!(
                "{} — {} đề mục ({} Điều), {} dòng. (đã nhập từ Gemini, trang {})",
                self.file_name.as_deref().unwrap_or(""),
                self.outline.len(),
                self.outline.iter().filter(|n| n.level == OutlineLevel::Dieu).count(),
                self.lines.len(),
                self.gemini_result_page
            );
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
    /// Đặt trong 1 card (theo `UX_UI_REDESIGN.md` §5) thay vì trôi giữa màn hình.
    fn ui_muse_assist(&mut self, ui: &mut egui::Ui) {
        if self.lines.is_empty() || !needs_muse_help(self.scan_suspect, self.current_section_alpha()) {
            return;
        }
        ui.add_space(8.0);
        egui::Frame::group(ui.style()).show(ui, |ui| {
            ui.label(egui::RichText::new("Nhờ Muse đọc hộ").font(sans_bold(self.font_size + 1.0)));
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
        });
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
        let t = tokens(self.theme);
        ui.horizontal(|ui| {
            ui.label(egui::RichText::new("Đề mục").font(sans_bold(15.0)));
            ui.label(
                egui::RichText::new(format!("{} mục", self.outline.len()))
                    .small()
                    .color(t.muted),
            );
        });
        ui.add_space(2.0);
        ui.separator();
        if self.outline.is_empty() {
            ui.add_space(8.0);
            ui.label(egui::RichText::new("Chưa có đề mục.").color(t.muted));
            ui.label(
                egui::RichText::new("Mở file PDF/DOCX có chữ để xem cây Phần / Chương / Điều.")
                    .small()
                    .color(t.muted),
            );
            return;
        }
        egui::ScrollArea::vertical().auto_shrink([false, false]).show(ui, |ui| {
            ui.style_mut().spacing.item_spacing.y = 2.0;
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
                    let text = if node.level <= OutlineLevel::Muc {
                        egui::RichText::new(node.display()).font(sans_bold(14.0))
                    } else {
                        egui::RichText::new(node.display()).size(14.0)
                    };
                    let text = if selected { text.color(t.accent) } else { text };
                    if ui.selectable_label(selected, text).clicked() {
                        self.selected = Some(idx);
                        self.show_full_text = false;
                    }
                });
            }
        });
    }

    /// 1 đoạn thân: serif, cỡ chữ đọc; Khoản/Điểm thụt khối trái.
    fn ui_para(&self, ui: &mut egui::Ui, text: &str) {
        let indent = para_indent(text);
        let label = egui::RichText::new(text).font(serif(self.font_size));
        if indent > 0.0 {
            egui::Frame::none()
                .inner_margin(egui::Margin {
                    left: indent,
                    right: 0.0,
                    top: 0.0,
                    bottom: 0.0,
                })
                .show(ui, |ui| {
                    ui.label(label);
                });
        } else {
            ui.label(label);
        }
    }

    fn ui_content(&mut self, ui: &mut egui::Ui) {
        let t = tokens(self.theme);
        if self.file_name.is_none() {
            self.ui_empty(ui);
            return;
        }
        let title = self.file_name.clone().unwrap_or_else(|| "Law Viewer".into());
        ui.horizontal(|ui| {
            ui.label(egui::RichText::new(&title).font(sans_bold(self.font_size + 4.0)));
            ui.with_layout(egui::Layout::right_to_left(egui::Align::Center), |ui| {
                ui.checkbox(&mut self.show_full_text, "Xem toàn văn");
            });
        });
        let n_dieu = self.outline.iter().filter(|n| n.level == OutlineLevel::Dieu).count();
        ui.label(
            egui::RichText::new(format!("{} đề mục • {} Điều", self.outline.len(), n_dieu))
                .small()
                .color(t.muted),
        );
        // Hàng "Hỏi Gemini" — luôn hiện khi đã mở file (như bản Android):
        // gửi đúng 1 trang PNG đang xem tới API Gemini, tự lấy kết quả về.
        ui.add_space(4.0);
        ui.horizontal(|ui| {
            let busy = self.gemini_busy;
            let label = if busy { "✦ Đang hỏi Gemini…" } else { "✦ Hỏi Gemini" };
            if ui
                .add_enabled(
                    !busy,
                    egui::Button::new(egui::RichText::new(label).color(egui::Color32::WHITE)).fill(t.accent),
                )
                .clicked()
            {
                let ctx = ui.ctx().clone();
                self.on_gemini_clicked(&ctx);
            }
            ui.label("Trang:");
            ui.add(egui::DragValue::new(&mut self.gemini_page_no).range(1..=9999));
            if ui.button("Đổi key").clicked() {
                self.gemini_key_draft = self.gemini_key.clone();
                self.gemini_show_key_dialog = true;
            }
            if busy {
                ui.spinner();
            }
        });
        ui.add_space(4.0);
        ui.separator();

        if let Some(err) = &self.error {
            let err = err.clone();
            let show_tess = err.contains("Tesseract");
            egui::Frame::none()
                .fill(t.error_bg)
                .stroke(egui::Stroke::new(1.0_f32, t.error))
                .inner_margin(egui::Margin::same(12.0))
                .show(ui, |ui| {
                    ui.label(egui::RichText::new(&err).color(t.error));
                    if show_tess {
                        ui.add_space(8.0);
                        ui.horizontal(|ui| {
                            if ui.button("Hướng dẫn cài Tesseract OCR (mở trang tải)").clicked() {
                                let _ = open::that("https://github.com/UB-Mannheim/tesseract/wiki");
                            }
                            ui.label(
                                egui::RichText::new("Cài 1 lần, tick ngôn ngữ Vietnamese — xong mở lại file là đọc được bản scan.")
                                    .small()
                                    .color(t.muted),
                            );
                        });
                    }
                });
            ui.add_space(8.0);
        }
        if self.lines.is_empty() {
            ui.label("Chưa mở file nào.\n\nMở file PDF hoặc DOCX của văn bản luật (vd. Bộ luật Hình sự) để xem cây đề mục bên trái và nội dung từng Điều bên phải.");
            return;
        }
        egui::ScrollArea::vertical().auto_shrink([false, false]).show(ui, |ui| {
            // Nội dung tối đa 680px, căn giữa (như bản Android).
            let avail = ui.available_width();
            let w = avail.min(680.0);
            let pad = ((avail - w) / 2.0).max(0.0);
            ui.horizontal(|ui| {
                ui.add_space(pad);
                ui.vertical(|ui| {
                    ui.set_max_width(w);
                    if self.show_full_text {
                        for line in &self.lines {
                            ui.label(egui::RichText::new(line).font(serif(self.font_size)));
                        }
                        return;
                    }
                    match self.selected {
                        Some(idx) if idx < self.outline.len() => {
                            let node = self.outline[idx].clone();
                            // Phần mở đầu không hiện tiêu đề "Mở đầu" trong nội dung —
                            // trong cây đề mục ghi "Mở đầu" là đủ, thân bắt đầu luôn
                            // bằng quốc hiệu, tiêu ngữ (góp ý user 02/12/2026).
                            if node.level != OutlineLevel::MoDau {
                                ui.label(egui::RichText::new(node.display()).font(sans_bold(self.font_size + 2.0)));
                                ui.add_space(6.0);
                            }
                            let section = section_lines(&self.lines, &self.outline, idx);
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
                                            header_cell(ui, &row.left, self.font_size);
                                        });
                                        cols[1].vertical_centered(|ui| {
                                            header_cell(ui, &row.right, self.font_size);
                                        });
                                    }
                                });
                                if !pre.type_line.is_empty() {
                                    ui.add_space(8.0);
                                    ui.vertical_centered(|ui| {
                                        ui.label(egui::RichText::new(&pre.type_line).font(sans_bold(self.font_size + 1.0)));
                                    });
                                }
                                if !pre.name.is_empty() {
                                    ui.add_space(4.0);
                                    ui.vertical_centered(|ui| {
                                        ui.label(egui::RichText::new(&pre.name).font(sans_bold(self.font_size + 2.0)));
                                    });
                                    ui.add_space(8.0);
                                }
                                for (i, para) in pre.body.iter().enumerate() {
                                    if i > 0 {
                                        ui.add_space(10.0);
                                    }
                                    self.ui_para(ui, para);
                                }
                            } else {
                                // Thân đã nối dòng thành đoạn (reflow) để đọc liền mạch.
                                for (i, para) in format_section_body(&section).iter().enumerate() {
                                    if i > 0 {
                                        ui.add_space(10.0);
                                    }
                                    self.ui_para(ui, &para.text);
                                }
                            }
                        }
                        _ => {
                            ui.label("Chọn một Điều trong cây đề mục bên trái để xem nội dung.");
                        }
                    }
                });
            });
        });
        self.ui_muse_assist(ui);
    }

    /// Màn hình trống: logo + tên app + nút mở file + gợi ý kéo-thả.
    fn ui_empty(&mut self, ui: &mut egui::Ui) {
        let t = tokens(self.theme);
        ui.vertical_centered(|ui| {
            ui.add_space(48.0);
            if let Some(logo) = &self.logo {
                ui.add(egui::Image::new((logo.id(), egui::vec2(72.0, 72.0))));
            }
            ui.add_space(12.0);
            ui.label(egui::RichText::new("Law Viewer").font(sans_bold(26.0)).color(t.accent));
            ui.add_space(4.0);
            ui.label(
                egui::RichText::new("Xem văn bản luật PDF / DOCX — cây đề mục Phần / Chương / Điều, tìm không dấu.")
                    .color(t.muted),
            );
            ui.add_space(20.0);
            if ui
                .add(
                    egui::Button::new(egui::RichText::new("Mở file PDF / DOCX").color(egui::Color32::WHITE))
                        .fill(t.accent)
                        .min_size(egui::vec2(220.0, 40.0)),
                )
                .clicked()
            {
                self.pick_file();
            }
            ui.add_space(12.0);
            ui.label(
                egui::RichText::new("hoặc kéo thả file vào cửa sổ • Ctrl+O")
                    .small()
                    .color(t.muted),
            );
        });
    }
}

impl eframe::App for LawViewerApp {
    fn update(&mut self, ctx: &egui::Context, _frame: &mut eframe::Frame) {
        // Ctrl+O: mở hộp chọn file.
        if ctx.input_mut(|i| i.consume_key(egui::Modifiers::COMMAND, egui::Key::O)) {
            self.pick_file();
        }
        // Kéo-thả file vào cửa sổ để mở (lấy file đầu tiên).
        let dropped: Vec<PathBuf> = ctx
            .input(|i| i.raw.dropped_files.iter().filter_map(|f| f.path.clone()).collect());
        if let Some(path) = dropped.into_iter().next() {
            self.open_file(path);
        }
        // Áp theme/cỡ chữ khi đổi (mới mở app đã áp 1 lần ở `new`).
        if self.theme != self.applied_theme || (self.font_size - self.applied_font_size).abs() > 0.01 {
            ctx.set_visuals(visuals_for(self.theme));
            apply_text_size(ctx, self.font_size);
            self.applied_theme = self.theme;
            self.applied_font_size = self.font_size;
        }
        // Poll kết quả Gemini từ thread riêng (không chặn UI).
        let mut gemini_done: Option<crate::gemini::GeminiOutcome> = None;
        if let Some(rx) = &self.gemini_rx {
            if let Ok(outcome) = rx.try_recv() {
                gemini_done = Some(outcome);
            }
        }
        if let Some(outcome) = gemini_done {
            self.gemini_rx = None;
            self.gemini_busy = false;
            match outcome {
                crate::gemini::GeminiOutcome::Done(text) => {
                    let preview = preview_imported(&text);
                    self.gemini_preview = Some(preview);
                    self.gemini_result_text = text;
                    self.gemini_result_page = self.gemini_page_no.max(1);
                    self.gemini_show_result = true;
                    self.status = "Gemini đã trả kết quả — xem trước rồi bấm Lưu nếu đúng.".into();
                }
                crate::gemini::GeminiOutcome::Failed(msg) => {
                    self.status = msg;
                }
            }
        }

        let t = tokens(self.theme);
        egui::TopBottomPanel::top("top").show(ctx, |ui| {
            ui.horizontal(|ui| {
                if let Some(logo) = &self.logo {
                    ui.add(egui::Image::new((logo.id(), egui::vec2(28.0, 28.0))));
                }
                ui.vertical(|ui| {
                    ui.label(egui::RichText::new("Law Viewer").font(sans_bold(18.0)).color(t.accent));
                    ui.label(
                        egui::RichText::new("Văn bản luật PDF / DOCX")
                            .small()
                            .color(t.muted),
                    );
                });
                ui.add_space(12.0);
                ui.label("Tìm:");
                let resp = ui.add(
                    egui::TextEdit::singleline(&mut self.search)
                        .hint_text("Tìm trong đề mục — gõ không dấu cũng được, vd: dieu 1")
                        .desired_width(280.0),
                );
                if resp.changed() {
                    self.search_folded = fold_vi(&self.search);
                }
                if !self.search.is_empty() && ui.button("✕").clicked() {
                    self.search.clear();
                    self.search_folded.clear();
                }
                ui.with_layout(egui::Layout::right_to_left(egui::Align::Center), |ui| {
                    // Thứ tự thêm = ngược với thứ tự hiện (phải → trái).
                    if ui
                        .add(
                            egui::Button::new(egui::RichText::new("Mở file").color(egui::Color32::WHITE))
                                .fill(t.accent),
                        )
                        .clicked()
                    {
                        self.pick_file();
                    }
                    for th in [Theme::Dark, Theme::Sepia, Theme::Light] {
                        let selected = self.theme == th;
                        let btn = if selected {
                            egui::Button::new(egui::RichText::new(th.name()).color(egui::Color32::WHITE))
                                .fill(t.accent)
                        } else {
                            egui::Button::new(th.name())
                        };
                        if ui.add(btn).clicked() {
                            self.set_theme(th);
                        }
                    }
                    if ui
                        .add_enabled(self.font_size < FONT_MAX, egui::Button::new("A+"))
                        .clicked()
                    {
                        self.set_font_size(self.font_size + 1.0);
                    }
                    ui.label(format!("{}", self.font_size as i32));
                    if ui
                        .add_enabled(self.font_size > FONT_MIN, egui::Button::new("A-"))
                        .clicked()
                    {
                        self.set_font_size(self.font_size - 1.0);
                    }
                });
            });
        });

        egui::TopBottomPanel::bottom("status").show(ctx, |ui| {
            ui.horizontal(|ui| {
                ui.label(egui::RichText::new(&self.status).small().color(t.muted));
                ui.with_layout(egui::Layout::right_to_left(egui::Align::Center), |ui| {
                    ui.label(
                        egui::RichText::new(if ocr_available() { "OCR: bật" } else { "OCR: tắt" })
                            .small()
                            .color(t.muted),
                    );
                    if let Some(idx) = self.selected {
                        if idx < self.outline.len() {
                            let node = &self.outline[idx];
                            if node.level == OutlineLevel::Dieu {
                                let total = self.outline.iter().filter(|n| n.level == OutlineLevel::Dieu).count();
                                let pos = self.outline[..=idx]
                                    .iter()
                                    .filter(|n| n.level == OutlineLevel::Dieu)
                                    .count();
                                ui.label(
                                    egui::RichText::new(format!("Điều {pos} / {total}"))
                                        .small()
                                        .color(t.muted),
                                );
                            } else {
                                ui.label(
                                    egui::RichText::new(format!("Mục {} / {}", idx + 1, self.outline.len()))
                                        .small()
                                        .color(t.muted),
                                );
                            }
                        }
                    }
                });
            });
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

        // Đang kéo file vào cửa sổ: hiện gợi ý thả file ở giữa màn hình.
        if ctx.input(|i| !i.raw.hovered_files.is_empty()) {
            egui::Area::new(egui::Id::new("drop-hint"))
                .anchor(egui::Align2::CENTER_CENTER, egui::vec2(0.0, 0.0))
                .show(ctx, |ui| {
                    egui::Frame::none()
                        .fill(t.accent)
                        .inner_margin(egui::Margin::same(16.0))
                        .show(ui, |ui| {
                            ui.label(
                                egui::RichText::new("Thả file PDF / DOCX vào đây để mở")
                                    .font(sans_bold(16.0))
                                    .color(egui::Color32::WHITE),
                            );
                        });
                });
        }

        // Dialog nhập key Gemini (mở khi bấm "Hỏi Gemini" mà chưa có key,
        // hoặc bấm "Đổi key"). Key lưu trên máy, xem `settings_path`.
        if self.gemini_show_key_dialog {
            egui::Window::new("Key API Gemini")
                .collapsible(false)
                .resizable(false)
                .anchor(egui::Align2::CENTER_CENTER, egui::vec2(0.0, 0.0))
                .show(ctx, |ui| {
                    ui.label(
                        "Lấy key miễn phí tại Google AI Studio (aistudio.google.com → Get API key). \
                        Key chỉ lưu trên máy này, app chỉ gửi đúng 1 trang PDF đang xem tới API của Google, cần mạng.",
                    );
                    ui.add(
                        egui::TextEdit::singleline(&mut self.gemini_key_draft)
                            .password(true)
                            .hint_text("Dán key Gemini vào đây…")
                            .desired_width(360.0),
                    );
                    ui.horizontal(|ui| {
                        if ui.button("Lưu key rồi hỏi Gemini").clicked() {
                            let key = self.gemini_key_draft.trim().to_string();
                            if key.is_empty() {
                                self.status = "Key đang trống — dán key rồi bấm lại.".into();
                            } else {
                                self.gemini_key = key;
                                save_settings(self.theme, self.font_size, &self.gemini_key);
                                self.gemini_show_key_dialog = false;
                                self.on_gemini_clicked(ctx);
                            }
                        }
                        if ui.button("Hủy").clicked() {
                            self.gemini_show_key_dialog = false;
                        }
                    });
                });
        }

        // Dialog kết quả Gemini: xem text + preview cây Điều, bấm Lưu mới ghi.
        if self.gemini_show_result {
            let page = self.gemini_result_page;
            egui::Window::new(format!("Kết quả từ Gemini (trang {page})"))
                .collapsible(false)
                .resizable(true)
                .default_size(egui::vec2(560.0, 420.0))
                .anchor(egui::Align2::CENTER_CENTER, egui::vec2(0.0, 0.0))
                .show(ctx, |ui| {
                    egui::ScrollArea::vertical().auto_shrink([false, false]).show(ui, |ui| {
                        ui.add(
                            egui::TextEdit::multiline(&mut self.gemini_result_text)
                                .interactive(false)
                                .desired_rows(12)
                                .desired_width(f32::INFINITY),
                        );
                        if let Some((_, nodes)) = &self.gemini_preview {
                            ui.label(format!("Preview: {} mục", nodes.len()));
                            for n in nodes {
                                ui.label(format!("  • {}", n.display()));
                            }
                        }
                    });
                    ui.horizontal(|ui| {
                        let can_save = !self.gemini_result_text.trim().is_empty()
                            && self
                                .gemini_preview
                                .as_ref()
                                .map_or(false, |(_, n)| !n.is_empty());
                        if ui.add_enabled(can_save, egui::Button::new("Lưu vào luật")).clicked() {
                            self.save_gemini_result();
                        }
                        if ui.button("Hủy (không ghi gì)").clicked() {
                            self.gemini_show_result = false;
                            self.gemini_preview = None;
                        }
                    });
                });
        }
    }
}

/// Phông tiếng Việt + chữ đậm (family riêng — xem ghi chú đầu file).
/// Sans: Segoe UI (Windows) / DejaVu Sans (Linux);
/// Serif: Georgia (Windows) / DejaVu Serif (Linux).
fn setup_fonts(ctx: &egui::Context) {
    let mut fonts = egui::FontDefinitions::default();
    let sans_pairs: [(&str, &str); 2] = [
        ("C:\\Windows\\Fonts\\segoeui.ttf", "C:\\Windows\\Fonts\\segoeuib.ttf"),
        (
            "/usr/share/fonts/truetype/dejavu/DejaVuSans.ttf",
            "/usr/share/fonts/truetype/dejavu/DejaVuSans-Bold.ttf",
        ),
    ];
    let serif_pairs: [(&str, &str); 2] = [
        ("C:\\Windows\\Fonts\\georgia.ttf", "C:\\Windows\\Fonts\\georgiab.ttf"),
        (
            "/usr/share/fonts/truetype/dejavu/DejaVuSerif.ttf",
            "/usr/share/fonts/truetype/dejavu/DejaVuSerif-Bold.ttf",
        ),
    ];
    // Đăng ký 1 cặp (thường + đậm): family `regular`, family `bold`.
    // `as_default` = true thì đưa `regular` lên đầu Proportional (chữ giao diện).
    // File đậm thiếu thì family đậm trỏ lại file thường (không vỡ).
    let register = |fonts: &mut egui::FontDefinitions,
                        pairs: &[(&str, &str)],
                        regular: &str,
                        bold: &str,
                        as_default: bool| {
        for (reg, b) in pairs {
            if let Ok(bytes) = fs::read(reg) {
                fonts.font_data.insert(regular.to_owned(), egui::FontData::from_owned(bytes));
                let bold_ok = match fs::read(b) {
                    Ok(bold_bytes) => {
                        fonts.font_data.insert(bold.to_owned(), egui::FontData::from_owned(bold_bytes));
                        true
                    }
                    Err(_) => false,
                };
                if as_default {
                    if let Some(list) = fonts.families.get_mut(&egui::FontFamily::Proportional) {
                        list.insert(0, regular.to_owned());
                    }
                } else {
                    fonts.families.insert(
                        egui::FontFamily::Name(regular.into()),
                        vec![regular.to_owned()],
                    );
                }
                fonts.families.insert(
                    egui::FontFamily::Name(bold.into()),
                    vec![if bold_ok { bold.to_owned() } else { regular.to_owned() }],
                );
                break;
            }
        }
    };
    register(&mut fonts, &sans_pairs, "sans", "sans-bold", true);
    register(&mut fonts, &serif_pairs, "serif", "serif-bold", false);
    ctx.set_fonts(fonts);
}
