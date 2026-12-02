//! Đọc nội dung file luật (PDF có chữ, DOCX, TXT).
//!
//! Nguyên tắc nhanh/chính xác (học pipeline PB434, không bê stack Python):
//! trích text có sẵn trước, OCR chỉ là fallback cho file scan.
//!
//! - Mặc định (không feature `ocr`): chỉ trích text. PDF scan (trích được
//!   < 50 ký tự chữ/số) được báo rõ là file scan, cần bật OCR — không lặng
//!   lẽ trả text rỗng.
//! - Feature `ocr`: thêm `OcrEngine` (mặc định `TesseractEngine`, tái dùng
//!   code TuVanBan-PC: pdfium render tối đa 4 trang đầu/cuối, Tesseract
//!   PSM 3 rồi fallback PSM 6). Trait này để sau thay bằng WinRT OCR
//!   có sẵn của Windows mà không sửa app.
//!
//! DOCX: đọc `word/document.xml` trong zip, trả về từng đoạn kèm style
//! `w:pStyle` (Heading1/2/3) thay vì text phẳng — outline ưu tiên heading
//! DOCX, fallback regex (xem `outline::outline_from_paragraphs`).

use std::{
    fs,
    io::{Cursor, Read},
    path::Path,
};
use unicode_normalization::UnicodeNormalization;

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum HeadingStyle {
    Heading1,
    Heading2,
    Heading3,
}

#[derive(Debug, Clone, Default)]
pub struct Paragraph {
    pub text: String,
    pub style: Option<HeadingStyle>,
}

impl Paragraph {
    pub fn plain(text: impl Into<String>) -> Self {
        Paragraph { text: text.into(), style: None }
    }
}

#[derive(Debug, Clone)]
pub struct Extracted {
    /// Toàn văn đã chuẩn hóa NFC, các đoạn nối bằng "\n".
    pub text: String,
    /// Các đoạn (DOCX giữ style heading; PDF/TXT thì style None).
    pub paragraphs: Vec<Paragraph>,
    /// Cách đọc được, vd "PDF (văn bản)", "DOCX", "PDF (OCR)".
    pub method: String,
    /// true khi text trích được quá ít — có thể là file scan.
    pub scan_suspect: bool,
    /// true khi text layer có vẻ là OCR rác của máy scan (vd Canon tự nhận
    /// dạng sai, 28% từ nghi — xem outline::is_garbage_text_layer): đủ chữ
    /// nhưng toàn ký tự lạ, không được tin layer này mà phải OCR lại.
    pub garbage_layer: bool,
}

impl Extracted {
    fn from_paragraphs(paragraphs: Vec<Paragraph>, method: impl Into<String>) -> Self {
        let text: String = paragraphs
            .iter()
            .map(|p| p.text.as_str())
            .collect::<Vec<_>>()
            .join("\n")
            .nfc()
            .collect();
        let alpha = text.chars().filter(|c| c.is_alphanumeric()).count();
        Extracted {
            text: text.clone(),
            paragraphs,
            method: method.into(),
            // Ngưỡng scan: dưới MIN_TEXT_CHARS ký tự chữ/số thì gần như
            // chắc chắn không có lớp chữ (file scan / PDF rỗng).
            scan_suspect: alpha < MIN_TEXT_CHARS,
            // Layer rác: đủ chữ nhưng nhiều ký tự lạ (máy scan tự OCR sai).
            garbage_layer: crate::outline::is_garbage_text_layer(&text),
        }
    }
}

/// Ngưỡng ký tự chữ/số tối thiểu để coi là "đọc được text".
pub const MIN_TEXT_CHARS: usize = 50;

pub fn extract_file(path: &Path) -> Result<Extracted, String> {
    let ext = path
        .extension()
        .map(|e| e.to_string_lossy().to_lowercase())
        .unwrap_or_default();
    match ext.as_str() {
        "pdf" => extract_pdf(path),
        "docx" => extract_docx(path),
        "txt" => {
            let raw = fs::read(path).map_err(|e| e.to_string())?;
            let text = String::from_utf8_lossy(&raw).into_owned();
            let paras = text.lines().map(Paragraph::plain).collect::<Vec<_>>();
            Ok(Extracted::from_paragraphs(paras, "TXT"))
        }
        _ => Err("Chỉ hỗ trợ PDF, DOCX, TXT.".into()),
    }
}

// ---------------------------------------------------------------- PDF

pub fn extract_pdf(path: &Path) -> Result<Extracted, String> {
    let text = pdf_extract::extract_text(path).map_err(|e| format!("Không đọc được PDF: {e}"))?;
    let paras = text.lines().map(Paragraph::plain).collect::<Vec<_>>();
    let mut out = Extracted::from_paragraphs(paras, "PDF (văn bản)");
    if out.scan_suspect {
        // Không trả text rỗng lặng lẽ: báo rõ để app hiển thị hướng dẫn bật OCR.
        out.method = "PDF (có thể là bản scan — trích text được rất ít)".into();
    } else if out.garbage_layer {
        out.method = "PDF (text layer có vẻ bị lỗi — nhiều ký tự lạ)".into();
    }
    Ok(out)
}

/// Trích text PDF rồi, nếu là file scan hoặc text layer rác, OCR bù
/// (chỉ có khi bật feature `ocr`). Mặc định trả Err rõ ràng để app báo user.
pub fn extract_pdf_with_ocr_fallback(path: &Path) -> Result<Extracted, String> {
    let first = extract_pdf(path)?;
    if !first.scan_suspect && !first.garbage_layer {
        return Ok(first);
    }
    #[cfg(feature = "ocr")]
    {
        let engine = TesseractEngine::default();
        let method = format!("PDF (OCR {})", engine.name());
        let ocr_text = engine.ocr_pdf(path)?;
        let paras = ocr_text.lines().map(Paragraph::plain).collect::<Vec<_>>();
        return Ok(Extracted::from_paragraphs(paras, method));
    }
    #[cfg(not(feature = "ocr"))]
    {
        if first.garbage_layer {
            return Err("Text trong file này có vẻ bị lỗi (nhiều ký tự lạ — có thể \
                do máy scan tự nhận dạng sai). Bản này không kèm OCR — hãy dùng bản \
                đầy đủ trên GitHub Actions (đã kèm OCR) rồi cài thêm Tesseract 1 lần, \
                hoặc dùng file PDF có lớp chữ tốt."
                .into());
        }
        Err("File này có vẻ là bản scan (trích text được rất ít chữ). \
            Bản này không kèm OCR — hãy dùng bản đầy đủ trên GitHub Actions (đã kèm OCR) \
            rồi cài thêm Tesseract 1 lần, hoặc dùng file PDF có lớp chữ."
            .into())
    }
}

// ---------------------------------------------------------------- DOCX

/// Đọc DOCX: từng đoạn `<w:p>` kèm `w:pStyle` (Heading1/2/3).
/// Tái dùng cách parse tay của TuVanBan-PC (`extract.rs::docx_text`),
/// mở rộng thêm: không vứt `w:pStyle` nữa.
pub fn extract_docx(path: &Path) -> Result<Extracted, String> {
    let paras = docx_paragraphs(path)?;
    Ok(Extracted::from_paragraphs(paras, "DOCX"))
}

pub fn docx_paragraphs(path: &Path) -> Result<Vec<Paragraph>, String> {
    let bytes = fs::read(path).map_err(|e| e.to_string())?;
    let mut zr = zip::ZipArchive::new(Cursor::new(bytes))
        .map_err(|_| "File DOCX không hợp lệ (file .doc cũ chưa hỗ trợ).".to_string())?;
    let mut xml = String::new();
    zr.by_name("word/document.xml")
        .map_err(|_| "Không thấy nội dung trong file DOCX.".to_string())?
        .read_to_string(&mut xml)
        .map_err(|e| e.to_string())?;
    Ok(parse_docx_xml(&xml))
}

/// Parse `word/document.xml` thành các đoạn kèm heading style.
/// Không dùng crate XML để giữ nhẹ: quét tag thủ công như bản PC.
fn parse_docx_xml(xml: &str) -> Vec<Paragraph> {
    let mut paras: Vec<Paragraph> = Vec::new();
    let mut cur_text = String::new();
    let mut cur_style: Option<HeadingStyle> = None;
    let mut in_para = false;
    let mut skip = false; // trong <w:instrText> (field code, vd PAGEREF)
    let mut chars = xml.chars().peekable();

    let unescape = |s: &str| {
        s.replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&quot;", "\"")
            .replace("&apos;", "'")
            .replace("&amp;", "&")
    };

    while let Some(c) = chars.next() {
        if c == '<' {
            let mut tag = String::new();
            for t in chars.by_ref() {
                if t == '>' {
                    break;
                }
                tag.push(t);
            }
            let closing = tag.starts_with('/');
            let name = tag
                .trim_start_matches('/')
                .split(|ch: char| ch.is_whitespace() || ch == '/')
                .next()
                .unwrap_or("");
            match (name, closing) {
                ("w:p", false) => {
                    in_para = true;
                    cur_text.clear();
                    cur_style = None;
                }
                ("w:p", true) => {
                    if in_para {
                        let text = unescape(cur_text.trim());
                        if !text.is_empty() {
                            paras.push(Paragraph { text, style: cur_style });
                        }
                    }
                    in_para = false;
                    cur_text.clear();
                    cur_style = None;
                }
                ("w:pStyle", false) => {
                    // <w:pStyle w:val="Heading1"/> — lấy val trong tag.
                    if let Some(v) = tag_value(&tag, "w:val") {
                        cur_style = match v.as_str() {
                            "Heading1" | "Title" => Some(HeadingStyle::Heading1),
                            "Heading2" | "Subtitle" => Some(HeadingStyle::Heading2),
                            "Heading3" => Some(HeadingStyle::Heading3),
                            _ => None,
                        };
                    }
                }
                ("w:instrText", false) => skip = true,
                ("w:instrText", true) => skip = false,
                ("w:tab", false) => {
                    if in_para {
                        cur_text.push(' ');
                    }
                }
                ("w:br", false) | ("w:cr", false) => {
                    if in_para {
                        cur_text.push('\n');
                    }
                }
                _ => {}
            }
        } else if !skip && in_para {
            cur_text.push(c);
        }
    }
    // Đoạn cuối không có </w:p> đóng (file cắt ngang) vẫn giữ lại.
    if in_para {
        let text = unescape(cur_text.trim());
        if !text.is_empty() {
            paras.push(Paragraph { text, style: cur_style });
        }
    }
    paras
}

/// Lấy giá trị thuộc tính `w:val="..."` trong chuỗi tag.
fn tag_value(tag: &str, attr: &str) -> Option<String> {
    let pat = format!("{attr}=\"");
    let start = tag.find(&pat)? + pat.len();
    let end = tag[start..].find('"')?;
    Some(tag[start..start + end].to_string())
}

// ---------------------------------------------------------------- OCR
// Chỉ biên dịch khi bật feature `ocr`. Mặc định không link pdfium-render,
// không cần pdfium.dll / Tesseract trong bộ cài.

/// Động cơ OCR: trích text từ file PDF scan (hoặc ảnh) thành text.
/// Để sau này thay Tesseract bằng WinRT OCR có sẵn của Windows thì chỉ
/// cần implement trait này, không sửa app.
#[cfg(feature = "ocr")]
pub trait OcrEngine {
    fn name(&self) -> &'static str;
    fn ocr_pdf(&self, path: &Path) -> Result<String, String>;
}

#[cfg(feature = "ocr")]
#[derive(Default)]
pub struct TesseractEngine;

#[cfg(feature = "ocr")]
impl TesseractEngine {
    fn find_tess() -> Result<Tess, String> {
        use std::path::PathBuf;
        use std::process::Command;
        let mut cands: Vec<PathBuf> = vec![];
        if let Ok(p) = std::env::var("TESSERACT") {
            cands.push(PathBuf::from(p));
        }
        if let Ok(exe) = std::env::current_exe() {
            if let Some(d) = exe.parent() {
                let t = d.join("tesseract").join("tesseract.exe");
                if t.exists() {
                    cands.push(t);
                }
            }
        }
        cands.push(PathBuf::from(r"C:\Program Files\Tesseract-OCR\tesseract.exe"));
        cands.push(PathBuf::from(r"C:\Program Files (x86)\Tesseract-OCR\tesseract.exe"));
        cands.push(PathBuf::from("tesseract"));
        let mut saw_file = false;
        for exe in cands {
            if exe.exists() {
                saw_file = true;
            }
            let mut c = Command::new(&exe);
            c.arg("--version");
            hide_window(&mut c);
            if c.output().map(|o| o.status.success()).unwrap_or(false) {
                return Ok(Tess { exe, lang: "vie+eng".into() });
            }
        }
        if saw_file {
            Err("Đã thấy file tesseract.exe nhưng không chạy được (có thể thiếu file kèm theo).".into())
        } else {
            Err("Chưa cài Tesseract OCR. Cài bản UB Mannheim (github.com/UB-Mannheim/tesseract/wiki), tick ngôn ngữ \"Vietnamese\".".into())
        }
    }

    fn run_tess(t: &Tess, img: &Path) -> Result<String, String> {
        // PSM 3 trước (tự động); đọc được quá ít chữ thì thử lại PSM 6.
        // Luật có đầu trang 2 cột nên PSM 6 đọc sai vài chỗ ("Hướng dân",
        // "chât lượng", "Pó6" thay vì "4313/C09-P6") — đã đo trên file thật
        // 4313/C09-P6 (02/12/2026), PSM 3 sạch hơn PSM 6 một chút.
        let first = run_tess_psm(t, img, 3)?;
        let n = first.chars().filter(|c| c.is_alphanumeric()).count();
        if n >= 20 {
            return Ok(first);
        }
        match run_tess_psm(t, img, 6) {
            Ok(second)
                if second.chars().filter(|c| c.is_alphanumeric()).count() > n =>
            {
                Ok(second)
            }
            _ => Ok(first),
        }
    }
}

#[cfg(feature = "ocr")]
struct Tess {
    exe: std::path::PathBuf,
    lang: String,
}

#[cfg(feature = "ocr")]
fn hide_window(cmd: &mut std::process::Command) {
    #[cfg(windows)]
    {
        use std::os::windows::process::CommandExt;
        cmd.creation_flags(0x0800_0000); // CREATE_NO_WINDOW
    }
    #[cfg(not(windows))]
    let _ = cmd;
}

#[cfg(feature = "ocr")]
fn run_tess_psm(t: &Tess, img: &Path, psm: u8) -> Result<String, String> {
    use std::process::Command;
    let mut cmd = Command::new(&t.exe);
    cmd.arg(img)
        .arg("stdout")
        .arg("-l")
        .arg(&t.lang)
        .arg("--psm")
        .arg(psm.to_string());
    hide_window(&mut cmd);
    let out = cmd.output().map_err(|e| format!("Không chạy được Tesseract: {e}"))?;
    if !out.status.success() {
        let err: String = String::from_utf8_lossy(&out.stderr).chars().take(300).collect();
        return Err(format!("Tesseract báo lỗi: {err}"));
    }
    Ok(String::from_utf8_lossy(&out.stdout).into_owned())
}

#[cfg(feature = "ocr")]
fn ocr_page_indices(n: usize) -> Vec<usize> {
    // Tối đa 4 trang: đầu, 2, 3 rồi cuối — đủ lấy số/ngày/tiêu đề/người ký.
    // (Tái dùng TuVanBan-PC; OCR cả bộ luật thì quá chậm nên không làm.)
    let mut idxs: Vec<usize> = vec![];
    for i in [0usize, 1, 2] {
        if i < n && !idxs.contains(&i) {
            idxs.push(i);
        }
    }
    if n > 0 && !idxs.contains(&(n - 1)) {
        idxs.push(n - 1);
    }
    idxs
}

#[cfg(feature = "ocr")]
fn bind_pdfium() -> Result<pdfium_render::prelude::Pdfium, String> {
    use pdfium_render::prelude::*;
    use std::path::PathBuf;
    let mut dirs: Vec<PathBuf> = vec![];
    if let Ok(exe) = std::env::current_exe() {
        if let Some(d) = exe.parent() {
            dirs.push(d.to_path_buf());
        }
    }
    dirs.push(PathBuf::from("."));
    let mut found_file = false;
    for d in &dirs {
        let lib = d.join(Pdfium::pdfium_platform_library_name());
        if lib.exists() {
            found_file = true;
            if let Ok(b) = Pdfium::bind_to_library(&lib) {
                return Ok(Pdfium::new(b));
            }
        }
    }
    if let Ok(b) = Pdfium::bind_to_system_library() {
        return Ok(Pdfium::new(b));
    }
    if found_file {
        Err("Đã thấy file pdfium.dll cạnh exe nhưng Windows không nạp được nó.".into())
    } else {
        Err("PDF scan cần file pdfium.dll đặt cạnh law-viewer.exe (tải bản win-x64 tại github.com/bblanchon/pdfium-binaries).".into())
    }
}

#[cfg(feature = "ocr")]
impl OcrEngine for TesseractEngine {
    fn name(&self) -> &'static str {
        "Tesseract (vie+eng)"
    }

    fn ocr_pdf(&self, path: &Path) -> Result<String, String> {
        use pdfium_render::prelude::*;
        let tess = Self::find_tess()?;
        let pdfium = bind_pdfium()?;
        let doc = pdfium
            .load_pdf_from_file(path, None)
            .map_err(|e| format!("Không mở được PDF: {e}"))?;
        let n = doc.pages().len() as usize;
        if n == 0 {
            return Err("PDF không có trang nào.".into());
        }
        let pages = doc.pages();
        let tmp = std::env::temp_dir().join("LawViewer");
        let _ = fs::create_dir_all(&tmp);
        let mut text = String::new();
        for (k, i) in ocr_page_indices(n).iter().enumerate() {
            let page = pages.get(*i as u16).map_err(|e| format!("Không đọc được trang PDF: {e}"))?;
            let bmp = page
                .render_with_config(&PdfRenderConfig::new().set_target_width(2000))
                .map_err(|e| format!("Không chuyển trang PDF thành ảnh: {e}"))?;
            let (w, h) = (bmp.width() as usize, bmp.height() as usize);
            let rgba = bmp.as_rgba_bytes();
            let mut ppm = format!("P6\n{w} {h}\n255\n").into_bytes();
            for px in rgba.chunks_exact(4) {
                ppm.extend_from_slice(&px[..3]);
            }
            let f = tmp.join(format!("ocr_{}_{}.ppm", std::process::id(), k));
            fs::write(&f, &ppm).map_err(|e| e.to_string())?;
            let r = Self::run_tess(&tess, &f);
            let _ = fs::remove_file(&f);
            text.push_str(&r?);
            text.push('\n');
        }
        Ok(text)
    }
}

/// Xuất 1 trang PDF ra PNG (dùng cho "Nhờ Muse đọc hộ").
/// Chỉ có khi bật feature `ocr` (cần pdfium để render trang).
/// `page_index` là 0-based.
#[cfg(feature = "ocr")]
pub fn render_page_png(pdf_path: &Path, page_index: usize, out_path: &Path) -> Result<(), String> {
    use pdfium_render::prelude::*;
    let pdfium = bind_pdfium()?;
    let doc = pdfium
        .load_pdf_from_file(pdf_path, None)
        .map_err(|e| format!("Không mở được PDF: {e}"))?;
    let n = doc.pages().len() as usize;
    if page_index >= n {
        return Err(format!("PDF chỉ có {n} trang, không có trang {}.", page_index + 1));
    }
    let page = doc
        .pages()
        .get(page_index as u16)
        .map_err(|e| format!("Không đọc được trang PDF: {e}"))?;
    let bmp = page
        .render_with_config(&PdfRenderConfig::new().set_target_width(2000))
        .map_err(|e| format!("Không chuyển trang PDF thành ảnh: {e}"))?;
    // pdfium-render trả width/height dạng i32, png cần u32.
    let (w, h) = (bmp.width().max(0) as u32, bmp.height().max(0) as u32);
    let rgba = bmp.as_rgba_bytes().to_vec();
    let file = fs::File::create(out_path).map_err(|e| e.to_string())?;
    let mut encoder = png::Encoder::new(std::io::BufWriter::new(file), w, h);
    encoder.set_color(png::ColorType::Rgba);
    encoder.set_depth(png::BitDepth::Eight);
    let mut writer = encoder.write_header().map_err(|e| e.to_string())?;
    writer.write_image_data(&rgba).map_err(|e| e.to_string())?;
    Ok(())
}

/// Không có feature `ocr` thì không render được trang PDF thành ảnh:
/// báo rõ để app hiển thị, thay vì lặng lẽ thất bại.
#[cfg(not(feature = "ocr"))]
pub fn render_page_png(_pdf_path: &Path, _page_index: usize, _out_path: &Path) -> Result<(), String> {
    Err("Xuất ảnh trang PDF cần bản OCR (pdfium render). \
        Dùng bản đầy đủ trên GitHub Actions rồi mở lại file."
        .into())
}

/// Bản nhẹ không có OCR: báo rõ cho app hiển thị, thay vì im lặng.
#[cfg(not(feature = "ocr"))]
pub fn ocr_available() -> bool {
    false
}

#[cfg(feature = "ocr")]
pub fn ocr_available() -> bool {
    true
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn docx_giu_heading_style() {
        // document.xml tối thiểu, tự build zip trong bộ nhớ.
        let xml = r#"<?xml version="1.0"?><w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main"><w:body><w:p><w:pPr><w:pStyle w:val="Heading1"/></w:pPr><w:r><w:t>Chương I</w:t></w:r></w:p><w:p><w:pPr><w:pStyle w:val="Heading2"/></w:pPr><w:r><w:t>Điều 1. Nhiệm vụ</w:t></w:r></w:p><w:p><w:r><w:t>Nội dung điều 1.</w:t></w:r></w:p></w:body></w:document>"#;
        let paras = parse_docx_xml(xml);
        assert_eq!(paras.len(), 3, "{paras:?}");
        assert_eq!(paras[0].style, Some(HeadingStyle::Heading1));
        assert_eq!(paras[0].text, "Chương I");
        assert_eq!(paras[1].style, Some(HeadingStyle::Heading2));
        assert_eq!(paras[1].text, "Điều 1. Nhiệm vụ");
        assert_eq!(paras[2].style, None);
    }

    #[test]
    fn docx_bo_instr_text_va_unescape() {
        let xml = r#"<w:document xmlns:w="urn:x"><w:body><w:p><w:r><w:instrText> PAGEREF </w:instrText></w:r><w:r><w:t>A &amp; B &lt;C&gt;</w:t></w:r></w:p></w:body></w:document>"#;
        let paras = parse_docx_xml(xml);
        assert_eq!(paras.len(), 1);
        assert_eq!(paras[0].text, "A & B <C>");
    }

    #[test]
    fn scan_suspect_khi_text_qua_it() {
        let out = Extracted::from_paragraphs(vec![Paragraph::plain("abc")], "PDF (văn bản)");
        assert!(out.scan_suspect);
        let long = Extracted::from_paragraphs(
            vec![Paragraph::plain("Bộ luật Hình sự ".repeat(10))],
            "PDF (văn bản)",
        );
        assert!(!long.scan_suspect);
    }

    #[test]
    fn tag_value_doc_dung() {
        assert_eq!(
            tag_value(r#"w:pStyle w:val="Heading2""#, "w:val").as_deref(),
            Some("Heading2")
        );
        assert_eq!(tag_value(r#"w:pStyle"#, "w:val"), None);
    }
}
