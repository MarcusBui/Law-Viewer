//! Parser cây đề mục văn bản luật — phần lõi của Law Viewer.
//!
//! Cấp: Phần > Chương > Mục > Điều > Khoản > Điểm.
//! Nguồn ưu tiên (xem `outline_from_paragraphs`):
//!   1. Heading style của DOCX (`w:pStyle` Heading1/2/3) — chính xác nhất.
//!   2. Regex trên text (PDF / DOCX không có style) — fallback.
//!
//! Header/footer chạy trang ("VĂN PHÒNG QUỐC HỘI", "CỘNG HÒA XÃ HỘI CHỦ
//! NGHĨA VIỆT NAM", "Độc lập - Tự do - Hạnh phúc", số trang đứng một mình,
//! "Hà Nội, ngày ...") bị loại trước khi parse để không làm bẩn cây.

use crate::extract::{HeadingStyle, Paragraph};
use crate::model::fold_vi;
use regex::Regex;
use std::sync::OnceLock;

#[derive(Debug, Clone, Copy, PartialEq, Eq, PartialOrd, Ord)]
pub enum OutlineLevel {
    Phan = 0,
    Chuong = 1,
    Muc = 2,
    Dieu = 3,
    Khoan = 4,
    Diem = 5,
    /// Phần mở đầu: quốc hiệu, tiêu ngữ, cơ quan, số hiệu, ngày, tên văn
    /// bản — không phải cấp trong hệ thống Phần/Chương/Mục/Điều nên đứng
    /// riêng (giữ giống bản Android: level 0, nút "Mở đầu").
    MoDau = 6,
}

impl OutlineLevel {
    pub fn label(self) -> &'static str {
        match self {
            OutlineLevel::Phan => "Phần",
            OutlineLevel::Chuong => "Chương",
            OutlineLevel::Muc => "Mục",
            OutlineLevel::Dieu => "Điều",
            OutlineLevel::Khoan => "Khoản",
            OutlineLevel::Diem => "Điểm",
            OutlineLevel::MoDau => "Mở đầu",
        }
    }
    /// Thụt lề trong cây đề mục (theo cấp). Phần mở đầu không thụt (như Phần).
    pub fn indent(self) -> f32 {
        match self {
            OutlineLevel::MoDau => 0.0,
            _ => (self as usize as f32) * 14.0,
        }
    }
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct LawNode {
    pub level: OutlineLevel,
    /// Số hiệu đã chuẩn hóa: Phần "1", Chương "I", Điều "1"/"1a", Mục "2", ...
    pub number: String,
    /// Tên đề mục (không gồm tiền tố "Điều 1."). Với Phần/Chương, tên là
    /// dòng IN HOA ngay sau ("NHỮNG QUY ĐỊNH CHUNG", "ĐIỀU KHOẢN CƠ BẢN").
    pub title: String,
    /// Số dòng (0-based) trong text gốc — dùng để cắt nội dung theo Điều.
    pub line_no: usize,
}

impl LawNode {
    /// Chuỗi hiển thị trong cây trái, vd "Điều 1. Nhiệm vụ của Bộ luật Hình sự".
    pub fn display(&self) -> String {
        if self.number.is_empty() {
            self.title.clone()
        } else {
            match self.level {
                OutlineLevel::Khoan => format!("{}. {}", self.number, self.title),
                OutlineLevel::Diem => format!("{}) {}", self.number, self.title),
                _ => format!("{} {}. {}", self.level.label(), self.number, self.title),
            }
        }
    }
}

macro_rules! rx {
    ($pat:expr) => {{
        static R: OnceLock<Regex> = OnceLock::new();
        R.get_or_init(|| Regex::new($pat).unwrap())
    }};
}

// ---------------------------------------------------------------------------
// Loại header/footer chạy trang + dòng không phải đề mục
// ---------------------------------------------------------------------------

fn is_header_footer(line: &str) -> bool {
    let l = line.trim();
    if l.is_empty() {
        return true;
    }
    // Số trang đứng một mình ("1", "12", "- 3 -") và "Trang 2".
    if is_page_number(l) {
        return true;
    }
    // Chân trang Công báo, vd "CÔNG BÁO/SỐ 563/Ngày 26-10-2026 4".
    if is_cong_bao(l) {
        return true;
    }
    let f = crate::model::fold_vi(l);
    let h = [
        "van phong quoc hoi",
        "cong hoa xa hoi chu nghia viet nam",
        "doc lap - tu do - hanh phuc",
        "doc lap – tu do – hanh phuc",
        "quoc hoi",
    ];
    // "Quốc hội" đứng một mình trong header thì loại, nhưng dòng
    // "Quốc hội ban hành Bộ luật Hình sự." là nội dung nên giữ.
    if h.iter().any(|x| f == *x) {
        return true;
    }
    // Dòng "Số: 01/VBHN-VPQH" và "Hà Nội, ngày ..." là metadata đầu văn bản.
    if rx!(r"(?i)^s[ốô]?\s*:").is_match(l) {
        return true;
    }
    // Dòng chỉ còn địa danh + ngày ("Hà Nội, ngày 10 tháng 07 năm 2017").
    // Phải khớp toàn dòng: nội dung Điều/Khoản cũng có thể nhắc ngày
    // (vd "có hiệu lực từ ngày 01 tháng 01 năm 2018") nên không được
    // loại chỉ vì trong dòng có ngày.
    if rx!(r"(?i)^[^,]{0,40},\s*ng[àa]y\s+\d{1,2}\s+th[áa]ng\s+\d{1,2}\s+n[ăa]m\s+\d{4}\.?$").is_match(l) {
        return true;
    }
    false
}

/// Số trang đứng một mình: "1", "12", "- 3 -", "– 3 –", "Trang 2".
fn is_page_number(line: &str) -> bool {
    let l = line.trim();
    if l.is_empty() {
        return false;
    }
    if rx!(r"^[-–—]?\s*\d{1,4}\s*[-–—]?$").is_match(l) {
        return true;
    }
    rx!(r"(?i)^trang\s+\d{1,4}$").is_match(l)
}

/// Chân trang Công báo, vd "CÔNG BÁO/SỐ 563/Ngày 26-10-2026 4".
fn is_cong_bao(line: &str) -> bool {
    let f = crate::model::fold_vi(line.trim());
    f.starts_with("cong bao") && f.contains("ngay")
}

/// Dòng rác trong phần mở đầu: chỉ số trang và chân trang Công báo.
/// Quốc hiệu, tiêu ngữ, số hiệu, ngày, tên văn bản KHÔNG phải rác — chúng
/// là nội dung phần mở đầu và phải giữ lại để viewer hiển thị.
fn is_preamble_junk(line: &str) -> bool {
    let l = line.trim();
    l.is_empty() || is_page_number(l) || is_cong_bao(l)
}

fn is_all_caps(line: &str) -> bool {
    let alpha: Vec<char> = line.chars().filter(|c| c.is_alphabetic()).collect();
    alpha.len() >= 2 && alpha.iter().all(|c| c.is_uppercase())
}

/// Chuẩn hóa số Phần: "nhất"→"1", "hai"→"2", ...; số La Mã / số giữ nguyên (in hoa).
fn normalize_phan_number(raw: &str) -> String {
    match crate::model::fold_vi(raw.trim()).as_str() {
        "nhat" => "1".into(),
        "hai" => "2".into(),
        "ba" => "3".into(),
        "bon" | "tu" => "4".into(),
        "nam" => "5".into(),
        "sau" => "6".into(),
        "bay" => "7".into(),
        "tam" => "8".into(),
        "chin" => "9".into(),
        "muoi" => "10".into(),
        _ => raw.trim().to_uppercase(),
    }
}

// ---------------------------------------------------------------------------
// parse_outline: regex trên text thuần (PDF, DOCX không có style)
// ---------------------------------------------------------------------------

/// Parse cây đề mục từ toàn văn. Trả về các node theo đúng thứ tự xuất hiện.
/// Dòng tên IN HOA ngay sau "Phần thứ nhất" / "Chương I" được lấy làm title
/// của node đó và không tạo node riêng.
/// Sửa lỗi trích text PDF tiếng Việt: dấu chấm dưới bị trích thành "•" rời.
///
/// Nguyên nhân (đã kiểm chứng bằng file thật Nghị quyết 04/2025/NQ-HĐTP, trích
/// bằng PdfBox): font của file mã hóa dấu chấm dưới thành 1 glyph riêng, bảng
/// ToUnicode map glyph đó thành U+2022 "•". Kết quả: "ệ" → "ê•", "ộ" → "ô•",
/// "ậ" → "â•", "ự" → "ư•", kèm khoảng trắng giả sau "•" ("Hiệu" thành
/// "Hiê• u", "Bộ luật" thành "Bô•  luâ• t").
/// Cách sửa (giữ giống hệt bản Android, TextClean.kt): nguyên âm không dấu +
/// "•" → nguyên âm có dấu chấm dưới; nuốt khoảng trắng sau "•": ≥ 2 trắng thì
/// giữ 1 (trắng thật giữa 2 từ), 0–1 trắng thì bỏ (trắng giả trong từ).
/// "•" không đi sau nguyên âm (bullet đầu dòng...) thì giữ nguyên.
pub fn repair_dot_below(text: &str) -> String {
    if !text.contains('•') {
        return text.to_string();
    }
    let dotted = |c: char| -> Option<char> {
        Some(match c {
            'a' => 'ạ',
            'ă' => 'ặ',
            'â' => 'ậ',
            'e' => 'ẹ',
            'ê' => 'ệ',
            'i' => 'ị',
            'o' => 'ọ',
            'ô' => 'ộ',
            'ơ' => 'ợ',
            'u' => 'ụ',
            'ư' => 'ự',
            'y' => 'ỵ',
            'A' => 'Ạ',
            'Ă' => 'Ặ',
            'Â' => 'Ậ',
            'E' => 'Ẹ',
            'Ê' => 'Ệ',
            'I' => 'Ị',
            'O' => 'Ọ',
            'Ô' => 'Ộ',
            'Ơ' => 'Ợ',
            'U' => 'Ụ',
            'Ư' => 'Ự',
            'Y' => 'Ỵ',
            _ => return None,
        })
    };
    let chars: Vec<char> = text.chars().collect();
    let mut out = String::with_capacity(text.len());
    let mut i = 0usize;
    while i < chars.len() {
        let c = chars[i];
        if c == '•' && i > 0 {
            if let Some(d) = dotted(chars[i - 1]) {
                // Nguyên âm ngay trước "•" đã đẩy vào out — thay bằng bản có dấu.
                out.pop();
                out.push(d);
                let mut spaces = 0;
                while i + 1 < chars.len() && chars[i + 1] == ' ' {
                    spaces += 1;
                    i += 1;
                }
                if spaces >= 2 {
                    out.push(' ');
                }
                i += 1;
                continue;
            }
        }
        out.push(c);
        i += 1;
    }
    out
}

/// Gộp âm tiết bị font tách ra: "v ề" → "về" (Nghị quyết 04/2025: "Điều 2. v ề
/// các tình tiết..." — font tách "Về" thành "v" + "ề" kèm trắng giả).
/// Chỉ gộp khi phụ âm đứng một mình (đầu dòng hoặc sau trắng) rồi tới nguyên âm
/// có dấu — trong tiếng Việt chuẩn, phụ âm đơn không bao giờ đứng một mình
/// thành từ nên không gộp nhầm từ thật. Giữ giống hệt bản Android
/// (TextClean.kt). Rust `regex` không có lookbehind nên khớp cả trắng trước.
pub fn repair_split_syllable(text: &str) -> String {
    rx!(r"(^|\s)([bcdfghjklmnpqrstvwxzđBCDFGHJKLMNPQRSTVWXZĐ]) ([àáảãạăắằẳẵặâấầẩẫậèéẻẽẹêếềểễệìíỉĩịòóỏõọôốồổỗộơớờởỡợùúủũụưứừửữựỳýỷỹỵ])")
        .replace_all(text, "$1$2$3")
        .into_owned()
}

/// Dọn text đã trích: sửa "•" + gộp âm tiết bị tách ("v ề" → "về").
pub fn clean_text(text: &str) -> String {
    repair_split_syllable(&repair_dot_below(text))
}

/// Viết hoa chữ cái đầu của tiêu đề ("về các tình tiết..." → "Về các tình tiết...").
/// Font một số file PDF trích chữ "Về" thành "v ề" viết thường nên tiêu đề
/// Điều hiện sai chính tả — app tự sửa lúc parse và lúc hiển thị.
pub fn capitalize_title(title: &str) -> String {
    let mut chars: Vec<char> = title.chars().collect();
    if let Some(i) = chars.iter().position(|c| c.is_alphabetic()) {
        if chars[i].is_lowercase() {
            chars[i] = chars[i].to_uppercase().next().unwrap_or(chars[i]);
        }
    }
    chars.into_iter().collect()
}

// ---------------------------------------------------------------------------
// Kiểm tra chất lượng text layer — phát hiện file có lớp chữ nhưng là OCR rác
// ---------------------------------------------------------------------------

/// Ký tự lạ không có trong văn bản tiếng Việt bình thường.
fn is_weird_char(c: char) -> bool {
    "{}|€^<>\\~@$%#*_+=".contains(c)
}

/// true nếu từ chứa chữ kề số ("c6n", "t0") hoặc ký tự lạ ("{", "|", "€").
fn is_suspicious_word(word: &str) -> bool {
    let mut prev: Option<char> = None;
    for c in word.chars() {
        if is_weird_char(c) {
            return true;
        }
        if let Some(p) = prev {
            if (p.is_alphabetic() && c.is_numeric()) || (p.is_numeric() && c.is_alphabetic()) {
                return true;
            }
        }
        prev = Some(c);
    }
    false
}

/// true khi text layer có vẻ là OCR rác của máy scan (vd máy scan Canon tự
/// nhận dạng sai rồi nhúng text sai vào PDF) — app KHÔNG được tin layer này
/// mà phải OCR lại bằng Tesseract.
///
/// Đã đo trên file thật (02/12/2026): layer rác 4313/C09-P6: 28,0% từ nghi;
/// layer sạch NQ 04/2025: 0,2%; Tesseract `vie`: 0,5%. Ngưỡng 10% (và ít
/// nhất 50 từ) tách rõ 2 nhóm. Giữ giống hệt bản Android (TextClean.kt).
pub fn is_garbage_text_layer(text: &str) -> bool {
    let clean = clean_text(text);
    let words: Vec<&str> = clean.split_whitespace().collect();
    if words.len() < 50 {
        return false;
    }
    let suspicious = words.iter().filter(|w| is_suspicious_word(w)).count();
    suspicious as f64 / words.len() as f64 > 0.10
}

/// Hoàn thiện danh sách node sau khi parse: thêm nút phần mở đầu (nếu có
/// nội dung thật trước nút đầu tiên) và viết hoa chữ cái đầu tiêu đề.
/// Dùng chung cho cả 2 đường parse (regex trên text và heading DOCX).
fn finalize_nodes(nodes: &mut Vec<LawNode>, lines: &[String]) {
    // Phần mở đầu: text trước nút đầu tiên (quốc hiệu, tiêu ngữ, cơ quan,
    // số hiệu, ngày, tên văn bản) — trước đây bị bỏ hẳn nên viewer mất quốc
    // hiệu tiêu ngữ. Nó thành nút riêng để viewer hiển thị đầu tiên và user
    // nhảy tới được như các Điều khác.
    if let Some(first) = nodes.first() {
        let first_line = first.line_no.min(lines.len());
        let has_content = lines[..first_line].iter().any(|l| !is_preamble_junk(l));
        if has_content {
            nodes.insert(
                0,
                LawNode {
                    level: OutlineLevel::MoDau,
                    number: String::new(),
                    title: "Mở đầu".to_string(),
                    line_no: 0,
                },
            );
        }
    }
    // Viết hoa chữ cái đầu tiêu đề ("về..." → "Về..."), giữ giống hệt bản
    // Android — font một số file PDF trích chữ "Về" thành "v ề" viết thường.
    for n in nodes.iter_mut() {
        n.title = capitalize_title(&n.title);
    }
}

pub fn parse_outline(text: &str) -> Vec<LawNode> {
    // Sửa lỗi trích text trước khi tách dòng để cây đề mục cũng sạch.
    let text = clean_text(text);
    // Chuẩn hóa dòng: gộp khoảng trắng, bỏ dòng trống (giữ line_no theo
    // dòng đã lọc — app cắt nội dung theo cùng danh sách dòng này).
    let lines: Vec<String> = text
        .lines()
        .map(|l| l.split_whitespace().collect::<Vec<_>>().join(" "))
        .filter(|l| !l.is_empty())
        .collect();
    let mut nodes = parse_outline_lines(&lines);
    finalize_nodes(&mut nodes, &lines);
    nodes
}

/// Tiêu đề có thể tràn sang dòng sau trong PDF (vd Điều 2 của Nghị quyết
/// 04/2025/NQ-HĐTP: dòng 1 "…quy định tại", dòng 2 "khoản 1 Điều 51 của Bộ
/// luật Hình sự"). Dòng tiếp theo là phần nối của tiêu đề khi nó bắt đầu
/// bằng chữ thường (nối tiếp câu) và không phải đề mục mới, không phải
/// Khoản/Điểm ("1.", "a)"). Gộp tối đa 2 dòng. Trả về (tiêu đề mới, chỉ số
/// dòng đã dùng tới) — giữ giống hệt bản Android (OutlineParser).
fn join_continuation(lines: &[String], i: usize, title: &str) -> (String, usize) {
    let mut t = title.to_string();
    let mut idx = i;
    let mut joined = 0;
    while joined < 2 {
        let Some(next) = lines.get(idx + 1) else {
            break;
        };
        let n = next.trim();
        if n.is_empty() || is_header_footer(n) {
            break;
        }
        let Some(first) = n.chars().next() else {
            break;
        };
        if !first.is_lowercase() {
            break;
        }
        if looks_like_heading(n) {
            break;
        }
        if rx!(r"^[a-z]\)").is_match(n) || rx!(r"^\d+[.)]").is_match(n) {
            break;
        }
        t = format!("{t} {n}").trim().to_string();
        idx += 1;
        joined += 1;
    }
    (t, idx)
}

fn parse_outline_lines(lines: &[String]) -> Vec<LawNode> {
    let mut nodes: Vec<LawNode> = Vec::new();
    let mut i = 0usize;
    // Cấp Điều hiện tại: Khoản/Điểm chỉ nhận khi đang ở trong một Điều.
    let mut in_dieu = false;

    while i < lines.len() {
        let line = lines[i].trim();
        if is_header_footer(line) {
            i += 1;
            continue;
        }

        // --- Phần: "Phần thứ nhất" (+ tên ở dòng sau) ---
        if let Some(c) = rx!(r"(?i)^Phần thứ\s+(nhất|hai|ba|bốn|tư|năm|sáu|bảy|tám|chín|mười|[IVXLCDM]+|\d+)\b\s*(?:[-–—.]\s*(.*))?$").captures(line) {
            let number = normalize_phan_number(c.get(1).map(|m| m.as_str()).unwrap_or(""));
            let mut title = c.get(2).map(|m| m.as_str().trim().to_string()).unwrap_or_default();
            if title.is_empty() {
                // Tên Phần là dòng IN HOA ngay sau, vd "NHỮNG QUY ĐỊNH CHUNG".
                if let Some(next) = lines.get(i + 1) {
                    let n = next.trim();
                    if is_all_caps(n) && !is_header_footer(n) && !looks_like_heading(n) {
                        title = n.to_string();
                        i += 1; // đã tiêu thụ dòng tên
                    }
                }
            }
            nodes.push(LawNode { level: OutlineLevel::Phan, number, title, line_no: i });
            in_dieu = false;
            i += 1;
            continue;
        }

        // --- Chương: "Chương I" (+ tên ở dòng sau) ---
        if let Some(c) = rx!(r"(?i)^Chương\s+([IVXLCDM]+|\d+)\b\s*(?:[-–—.]\s*(.*))?$").captures(line) {
            let number = c.get(1).map(|m| m.as_str().to_uppercase()).unwrap_or_default();
            let mut title = c.get(2).map(|m| m.as_str().trim().to_string()).unwrap_or_default();
            if title.is_empty() {
                if let Some(next) = lines.get(i + 1) {
                    let n = next.trim();
                    if is_all_caps(n) && !is_header_footer(n) && !looks_like_heading(n) {
                        title = n.to_string();
                        i += 1;
                    }
                }
            }
            nodes.push(LawNode { level: OutlineLevel::Chuong, number, title, line_no: i });
            in_dieu = false;
            i += 1;
            continue;
        }

        // --- Mục: "Mục 1. ..." ---
        if let Some(c) = rx!(r"(?i)^Mục\s+(\d+)\.?\s+(.+)$").captures(line) {
            let start = i;
            let (title, ni) = join_continuation(lines, i, c[2].trim());
            i = ni;
            nodes.push(LawNode {
                level: OutlineLevel::Muc,
                number: c[1].to_string(),
                title,
                line_no: start,
            });
            in_dieu = false;
            i += 1;
            continue;
        }

        // --- Điều: "Điều 1. ...", "ĐIỀU 1. ...", "Điều 1a. ..." ---
        // Lưu ý: "ĐIỀU KHOẢN CƠ BẢN" (tên Chương) không khớp vì sau "ĐIỀU"
        // không phải số — regex yêu cầu \d+ nên an toàn.
        // Dấu "." sau số là BẮT BUỘC (giống bản Android): dòng tham chiếu
        // "Điều 51 của Bộ luật Hình sự" (không có ".") ở đầu dòng KHÔNG
        // phải đề mục — nếu cho "." tùy chọn thì parser tạo nút "Điều 51"
        // giả và cắt thân Điều sai (thấy ở Nghị quyết 04/2025).
        if let Some(c) = rx!(r"(?i)^Điều\s+(\d+[a-z]?)\.\s+(.+)$").captures(line) {
            let start = i;
            let title = c[2].trim().to_string();
            // "Điều 1." đứng một mình (tên ở dòng sau) thì lấy dòng sau làm tên.
            let title = if title.is_empty() {
                lines.get(i + 1).map(|n| n.trim().to_string()).unwrap_or_default()
            } else {
                title
            };
            let (title, ni) = join_continuation(lines, i, &title);
            i = ni;
            nodes.push(LawNode {
                level: OutlineLevel::Dieu,
                number: c[1].to_string(),
                title,
                line_no: start,
            });
            in_dieu = true;
            i += 1;
            continue;
        }
        // "Điều 1." đứng một mình, tên ở dòng sau.
        if rx!(r"(?i)^Điều\s+(\d+[a-z]?)\.\s*$").is_match(line) {
            if let Some(c) = rx!(r"(?i)^Điều\s+(\d+[a-z]?)\.\s*$").captures(line) {
                let title = lines.get(i + 1).map(|n| n.trim().to_string()).unwrap_or_default();
                nodes.push(LawNode {
                    level: OutlineLevel::Dieu,
                    number: c[1].to_string(),
                    title,
                    line_no: i,
                });
                in_dieu = true;
                i += 1;
                continue;
            }
        }

        // --- Khoản / Điểm: chỉ trong thân một Điều ---
        if in_dieu {
            if let Some(c) = rx!(r"^(\d+)\.\s+(.+)$").captures(line) {
                // Tránh nhầm dòng "1. ..." là khoản khi nó thật ra là
                // danh sách đánh số trong nội dung khác — chỉ nhận khi
                // dòng đủ dài và không phải là Điều/Mục trá hình.
                if c[2].trim().chars().count() >= 3 {
                    nodes.push(LawNode {
                        level: OutlineLevel::Khoan,
                        number: c[1].to_string(),
                        title: c[2].trim().to_string(),
                        line_no: i,
                    });
                    i += 1;
                    continue;
                }
            }
            if let Some(c) = rx!(r"^([a-zđ])\)\s+(.+)$").captures(line) {
                nodes.push(LawNode {
                    level: OutlineLevel::Diem,
                    number: c[1].to_string(),
                    title: c[2].trim().to_string(),
                    line_no: i,
                });
                i += 1;
                continue;
            }
        }

        i += 1;
    }
    nodes
}

/// Dòng có phải là một đề mục (dùng để không lấy nhầm dòng đề mục làm
/// tên Phần/Chương ở dòng sau).
fn looks_like_heading(line: &str) -> bool {
    // "ĐIỀU KHOẢN CƠ BẢN" (tên Chương) bắt đầu bằng "ĐIỀU" nhưng không
    // phải đề mục vì sau ĐIỀU không có số — nên Điều chỉ tính khi có số.
    rx!(r"(?i)^(Phần thứ|Chương|Mục)\b|^Điều\s+\d").is_match(line.trim())
}

// ---------------------------------------------------------------------------
// outline_from_paragraphs: ưu tiên heading DOCX, fallback regex
// ---------------------------------------------------------------------------

/// Parse đề mục từ các đoạn DOCX đã kèm style.
/// - Đoạn có `w:pStyle` Heading1/2/3 mà text khớp regex Phần/Chương/Điều
///   thì dùng regex (chính xác nhất, có đủ số + tên).
/// - Đoạn Heading mà text không khớp regex thì tạo node theo cấp style:
///   Heading1 → Chương, Heading2 → Mục, Heading3 → Khoản
///   (trừ khi text bắt đầu bằng "Phần" thì là Phần).
/// - Đoạn không có style thì fallback regex như `parse_outline`.
pub fn outline_from_paragraphs(paras: &[Paragraph]) -> Vec<LawNode> {
    let mut nodes: Vec<LawNode> = Vec::new();
    let mut in_dieu = false;

    for (idx, p) in paras.iter().enumerate() {
        let line = p.text.trim();
        if line.is_empty() || is_header_footer(line) {
            continue;
        }
        // Thử regex trước — đúng với mọi nguồn.
        let single = parse_outline_lines(&[line.to_string()]);
        if !single.is_empty() {
            let mut n = single.into_iter().next().unwrap();
            n.line_no = idx;
            if n.level == OutlineLevel::Dieu {
                in_dieu = true;
            } else if matches!(n.level, OutlineLevel::Phan | OutlineLevel::Chuong | OutlineLevel::Muc) {
                in_dieu = false;
            }
            nodes.push(n);
            continue;
        }
        // Không khớp regex mà có heading style thì dùng style làm cấp.
        if let Some(style) = &p.style {
            let level = match style {
                HeadingStyle::Heading1 => {
                    if rx!(r"(?i)^Phần\b").is_match(line) {
                        OutlineLevel::Phan
                    } else {
                        OutlineLevel::Chuong
                    }
                }
                HeadingStyle::Heading2 => OutlineLevel::Muc,
                HeadingStyle::Heading3 => OutlineLevel::Khoan,
            };
            // Heading2 là Điều khi text bắt đầu bằng "Điều" đã được regex
            // bắt ở trên; tới đây nó là Mục/Khoản theo style.
            let _ = in_dieu;
            nodes.push(LawNode {
                level,
                number: String::new(),
                title: line.to_string(),
                line_no: idx,
            });
        }
    }
    let lines: Vec<String> = paras.iter().map(|p| p.text.clone()).collect();
    finalize_nodes(&mut nodes, &lines);
    nodes
}

/// Cắt nội dung của node thứ `idx`: từ dòng của node tới dòng của node
/// tiếp theo (không gồm dòng đó). Trả về các dòng (đã lọc trống).
///
/// BỎ các dòng tiêu đề ở đầu: viewer đã hiển thị `display()` làm tiêu đề in
/// đậm, giữ lại sẽ thành tiêu đề lặp 2 lần (xấu — thấy rõ ở Nghị quyết
/// 04.2025: "Điều 1. Phạm vi điều chỉnh" hiện 2 lần liền). Tiêu đề có thể
/// trải 2 dòng trong PDF nên bỏ dần chừng nào chúng còn là tiền tố của tiêu đề.
///
/// Đồng thời LỌC header/footer chạy trang khỏi thân từng Điều (số trang
/// "2", "- 2 -", chân trang "CÔNG BÁO/SỐ 563/Ngày 26-10-2026 4"...) —
/// trước đây không lọc gì nên chúng dính lung tung giữa nội dung. Phần mở
/// đầu chỉ lọc số trang + Công báo (quốc hiệu, tiêu ngữ, số, ngày, tên văn
/// bản phải giữ lại).
pub fn section_lines(lines: &[String], nodes: &[LawNode], idx: usize) -> Vec<String> {
    if idx >= nodes.len() {
        return Vec::new();
    }
    let start = nodes[idx].line_no.min(lines.len());
    let end = nodes
        .get(idx + 1)
        .map(|n| n.line_no.min(lines.len()))
        .unwrap_or(lines.len());
    if end <= start {
        return Vec::new();
    }
    let section = &lines[start..end];
    let kept: Vec<String> = if nodes[idx].level == OutlineLevel::MoDau {
        section
            .iter()
            .filter(|l| !is_preamble_junk(l))
            .cloned()
            .collect()
    } else {
        section
            .iter()
            .filter(|l| !is_header_footer(l))
            .cloned()
            .collect()
    };
    let drop = drop_heading_lines(&kept, &nodes[idx]);
    kept[drop..].to_vec()
}

// ---------------------------------------------------------------------------
// Nối dòng + căn chỉnh thân văn bản (góp ý user 02/12/2026)
// ---------------------------------------------------------------------------

/// Một đoạn văn đã nối dòng, sẵn để hiển thị.
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct BodyParagraph {
    pub text: String,
    /// Căn giữa (khối mở đầu: quốc hiệu, tiêu ngữ, tên văn bản...).
    pub center: bool,
    /// In đậm (khối mở đầu). Thân văn bản không đậm.
    pub bold: bool,
}

fn is_khoan_start(line: &str) -> bool {
    rx!(r"^\d+\.\s").is_match(line)
}

fn is_diem_start(line: &str) -> bool {
    rx!(r"^[a-z]\)\s").is_match(line)
}

/// Dòng kết thúc câu/đoạn: hết câu ".", hết mệnh đề ";", hết ý ":"...
fn ends_sentence(s: &str) -> bool {
    rx!(r#"[.!?;:…]["”')\]]?\s*$"#).is_match(s)
}

/// Nối các dòng PDF thành đoạn văn để hiển thị liền mạch.
///
/// Vấn đề (thấy ở Nghị quyết 04/2025, 02/12/2026): mỗi dòng PDF là 1 đoạn
/// riêng nên viewer không căn đều được — dòng cuối của mỗi đoạn không kéo
/// giãn, mép phải lởm chởm dòng ngắn dòng dài. Chỉ khi nối các dòng giữa
/// câu lại thành 1 đoạn thì viewer mới ngắt dòng theo chiều rộng màn hình
/// và kéo giãn các dòng chưa hết câu cho đều nhau (dòng hết câu với "."
/// thì được xuống dòng ngắn, đúng như user mô tả).
///
/// Quy tắc nối: dòng mới là Khoản ("1.") / Điểm ("a)") thì bắt đầu đoạn mới;
/// dòng trước kết thúc câu (".", ";", ":", "!", "?", "…") thì đoạn mới;
/// dòng trống thì ngắt đoạn. Dòng bị ngắt bằng "-" ở cuối (vd "2024-"
/// + "2025") thì nối liền không thêm trắng, còn lại nối bằng 1 trắng.
/// Giữ giống hệt bản Android (TextClean.kt).
pub fn reflow_body_lines(lines: &[String]) -> Vec<String> {
    let mut paras: Vec<String> = Vec::new();
    let mut cur = String::new();
    let flush = |cur: &mut String, paras: &mut Vec<String>| {
        if !cur.trim().is_empty() {
            paras.push(cur.trim().to_string());
        }
        cur.clear();
    };
    for raw in lines {
        let line = raw.trim();
        if line.is_empty() {
            flush(&mut cur, &mut paras);
            continue;
        }
        let starts_new = is_khoan_start(line) || is_diem_start(line);
        if !cur.trim().is_empty() && (starts_new || ends_sentence(&cur)) {
            flush(&mut cur, &mut paras);
        }
        if cur.is_empty() {
            cur.push_str(line);
        } else if cur.ends_with('-') {
            cur.push_str(line);
        } else {
            cur.push(' ');
            cur.push_str(line);
        }
    }
    flush(&mut cur, &mut paras);
    paras
}

/// Loại văn bản in hoa ở đầu phần mở đầu ("NGHỊ QUYẾT", "THÔNG TƯ"...).
const DOC_TYPES: &[&str] = &[
    "nghi quyet",
    "nghi quyet lien tich",
    "thong tu",
    "thong tu lien tich",
    "quyet dinh",
    "chi thi",
    "luat",
    "bo luat",
    "nghi dinh",
    "phap lenh",
    "hien phap",
    "lenh",
];

fn fold_flat(s: &str) -> String {
    fold_vi(s.trim())
        .split_whitespace()
        .collect::<Vec<_>>()
        .join(" ")
}

fn is_doc_type_line(line: &str) -> bool {
    // Khớp cả khi loại + tên văn bản chung 1 dòng ("BỘ LUẬT HÌNH SỰ"):
    // dòng bắt đầu bằng loại văn bản thì coi là dòng loại văn bản.
    let f = fold_flat(line);
    DOC_TYPES.iter().any(|t| f == *t || f.starts_with(&format!("{t} ")))
}

fn is_can_cu_line(line: &str) -> bool {
    fold_vi(line.trim()).starts_with("can cu")
}

fn is_so_line(line: &str) -> bool {
    fold_vi(line.trim()).starts_with("so:")
}

fn is_date_line(line: &str) -> bool {
    rx!(r"^[^,]{0,40},\s*ngay\s+\d{1,2}\s+thang\s+\d{1,2}\s+nam\s+\d{4}")
        .is_match(&fold_vi(line.trim()))
}

/// 1 ô trong đầu văn bản 2 cột: trái = cơ quan ban hành / "Số:", phải =
/// quốc hiệu / tiêu ngữ / ngày ban hành. Dòng "Số:" và dòng ngày thì
/// không đậm, còn lại (cơ quan, quốc hiệu, tiêu ngữ) in đậm như bản gốc.
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct HeaderCell {
    pub text: String,
    pub bold: bool,
}

/// 1 hàng của đầu văn bản: ô trái + ô phải (ô nào trống thì text = "").
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct HeaderRow {
    pub left: HeaderCell,
    pub right: HeaderCell,
}

/// Phần mở đầu đã xếp lại để hiển thị đúng như bản gốc:
/// - header_rows: đầu văn bản 2 cột (cơ quan | quốc hiệu...),
/// - type_line: dòng loại văn bản ("NGHỊ QUYẾT", "" nếu không nhận ra),
/// - name: tên văn bản nối thành 1 dòng ("" nếu không có),
/// - body: các đoạn thân ("Căn cứ ..." trở đi) đã nối dòng, căn đều.
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct PreambleContent {
    pub header_rows: Vec<HeaderRow>,
    pub type_line: String,
    pub name: String,
    pub body: Vec<String>,
}

/// Tách 1 dòng đầu văn bản thành (trái, phải) của 2 cột bản gốc.
///
/// Bản gốc trình bày 2 cột: trái là cơ quan ban hành, phải là quốc hiệu /
/// tiêu ngữ — nhưng text layer ghi chúng chung 1 dòng, vd "HỘI ĐỒNG THẨM
/// PHÁN CỘNG HÒA XÃ HỘI CHỦ NGHĨA VIỆT NAM". Tách tại cụm quốc hiệu, tiêu
/// ngữ (cụm cố định, khớp không dấu/hoa-thường) và tại ranh giới số hiệu /
/// ngày ban hành. Dòng đứng một mình: ngày ban hành thì thuộc cột phải,
/// còn lại (cơ quan, "Số:") thuộc cột trái.
/// Giữ giống hệt bản Android (TextClean.kt).
pub fn split_preamble_header_pair(line: &str) -> (Option<String>, Option<String>) {
    let t = line.trim();
    if t.is_empty() {
        return (None, None);
    }
    for re in [
        rx!(r"(?i)CỘNG\s+HÒA\s+XÃ\s+HỘI\s+CHỦ\s+NGHĨA\s+VIỆT\s+NAM"),
        rx!(r"(?i)Độc\s+lập\s*[-–—]\s*Tự\s+do\s*[-–—]\s*Hạnh\s+phúc"),
    ] {
        if let Some(m) = re.find(t) {
            let before = t[..m.start()].trim();
            let after = t[m.end()..].trim();
            let right = if after.is_empty() {
                m.as_str().trim().to_string()
            } else {
                format!("{} {}", m.as_str().trim(), after)
            };
            return (
                if before.is_empty() { None } else { Some(before.to_string()) },
                Some(right),
            );
        }
    }
    if let Some(c) = rx!(
        r"(?i)^(Số:\s*\S+)\s+((?:[^,]+),\s*ngày\s+\d{1,2}\s+tháng\s+\d{1,2}\s+năm\s+\d{4}.*)$"
    )
    .captures(t)
    {
        return (
            Some(c.get(1).map(|m| m.as_str().trim().to_string()).unwrap_or_default()),
            Some(c.get(2).map(|m| m.as_str().trim().to_string()).unwrap_or_default()),
        );
    }
    if is_date_line(t) {
        (None, Some(t.to_string()))
    } else {
        (Some(t.to_string()), None)
    }
}

/// Tách dòng đầu văn bản thành các dòng lẻ (trái rồi phải) — dùng khi chỉ
/// cần danh sách dòng phẳng, vd để tìm dòng loại văn bản.
pub fn split_preamble_header_line(line: &str) -> Vec<String> {
    let (left, right) = split_preamble_header_pair(line);
    [left, right]
        .into_iter()
        .flatten()
        .map(|s| s.trim().to_string())
        .filter(|s| !s.is_empty())
        .collect()
}

/// Xếp lại phần mở đầu để hiển thị đúng như bản gốc (góp ý user 02/12/2026,
/// sau khi xem ảnh chụp bản mới): đầu văn bản phải là 2 CỘT (trái: cơ quan
/// + "Số:", phải: quốc hiệu + tiêu ngữ + ngày), các dòng khít nhau — trước
/// đây mỗi dòng là 1 đoạn riêng nên khoảng cách dòng xa quá, trông không
/// giống bản gốc.
///
/// - Đầu văn bản (các dòng trước dòng loại văn bản): ghép các dòng trái/phải
///   thành từng hàng 2 cột. Dòng trái lẻ (cơ quan đứng 1 mình) thì chờ dòng
///   phải sau nó để ghép hàng; dòng phải lẻ thì ghép với trái đang chờ.
/// - Loại văn bản + tên văn bản: căn giữa, in đậm (tên nối thành 1 dòng).
/// - Phần còn lại ("Căn cứ ..." trở đi): nối dòng, căn đều như thân Điều.
///
/// Không nhận ra loại văn bản thì không có đầu 2 cột — chỉ nối dòng thân.
/// Giữ giống hệt bản Android (TextClean.kt).
pub fn format_preamble(raw_lines: &[String]) -> PreambleContent {
    let lines: Vec<String> = raw_lines
        .iter()
        .flat_map(|l| split_preamble_header_line(l))
        .collect();
    // Dòng loại văn bản chỉ tìm trong phần trước dòng "Căn cứ" đầu tiên —
    // thân sau đó có thể nhắc "Luật số ..." nhưng không phải dòng loại.
    let can_cu_first = lines.iter().position(|l| is_can_cu_line(l));
    let search_end = can_cu_first.unwrap_or(lines.len());
    let type_idx = lines[..search_end].iter().position(|l| is_doc_type_line(l));
    let Some(type_idx) = type_idx else {
        return PreambleContent {
            header_rows: Vec::new(),
            type_line: String::new(),
            name: String::new(),
            body: reflow_body_lines(&lines),
        };
    };
    // Ghép đầu văn bản (các dòng trước loại văn bản) thành từng hàng 2 cột.
    fn is_right_cell(text: &str) -> bool {
        rx!(r"(?i)CỘNG\s+HÒA\s+XÃ\s+HỘI\s+CHỦ\s+NGHĨA\s+VIỆT\s+NAM").is_match(text)
            || rx!(r"(?i)Độc\s+lập\s*[-–—]\s*Tự\s+do\s*[-–—]\s*Hạnh\s+phúc").is_match(text)
            || is_date_line(text)
    }
    fn cell(text: &str, is_right: bool) -> HeaderCell {
        let plain = if is_right { is_date_line(text) } else { is_so_line(text) };
        HeaderCell { text: text.to_string(), bold: !plain }
    }
    let mut rows: Vec<HeaderRow> = Vec::new();
    let mut pending_left: Option<HeaderCell> = None;
    for text in &lines[..type_idx] {
        if is_right_cell(text) {
            let left = pending_left.take().unwrap_or(HeaderCell {
                text: String::new(),
                bold: false,
            });
            rows.push(HeaderRow { left, right: cell(text, true) });
        } else {
            if let Some(prev) = pending_left.take() {
                rows.push(HeaderRow {
                    left: prev,
                    right: HeaderCell { text: String::new(), bold: false },
                });
            }
            pending_left = Some(cell(text, false));
        }
    }
    if let Some(left) = pending_left.take() {
        rows.push(HeaderRow {
            left,
            right: HeaderCell { text: String::new(), bold: false },
        });
    }
    let can_cu_idx = lines[type_idx + 1..]
        .iter()
        .position(|l| is_can_cu_line(l))
        .map(|p| p + type_idx + 1);
    // Không có dòng "Căn cứ" thì tên văn bản chỉ lấy 1 dòng sau loại văn bản.
    let name_end = can_cu_idx.unwrap_or((type_idx + 2).min(lines.len()));
    let name = lines[type_idx + 1..name_end].join(" ").trim().to_string();
    let body = if name_end < lines.len() {
        reflow_body_lines(&lines[name_end..])
    } else {
        Vec::new()
    };
    PreambleContent {
        header_rows: rows,
        type_line: lines[type_idx].clone(),
        name,
        body,
    }
}

/// Thân 1 Điều/mục thành các đoạn hiển thị: nối dòng để căn đều.
pub fn format_section_body(lines: &[String]) -> Vec<BodyParagraph> {
    reflow_body_lines(lines)
        .into_iter()
        .map(|t| BodyParagraph { text: t, center: false, bold: false })
        .collect()
}

/// Đếm số dòng đầu section thuộc về tiêu đề (bỏ chúng, viewer đã hiển thị).
/// Giữ giống hệt bản Android (OutlineParser.dropHeadingLines).
fn drop_heading_lines(section: &[String], node: &LawNode) -> usize {
    let mut rest = fold_vi(&node.display())
        .split_whitespace()
        .collect::<Vec<_>>()
        .join(" ");
    if rest.is_empty() {
        return 0;
    }
    let mut drop = 0;
    let mut first_non_empty = true;
    for line in section {
        let f = fold_vi(line)
            .split_whitespace()
            .collect::<Vec<_>>()
            .join(" ");
        if f.is_empty() {
            drop += 1;
            continue;
        }
        // Phần: dòng "Phần thứ nhất" khớp nút Phần số 1 dù display() ghi
        // "Phần 1. ..." (số đã chuẩn hóa từ chữ sang số) — khớp bằng số
        // gốc rồi bỏ, phần còn lại cần khớp là tên đề mục.
        if first_non_empty && node.level == OutlineLevel::Phan {
            if let Some(c) = rx!(
                r"(?i)^Phần thứ\s+(nhất|hai|ba|bốn|tư|năm|sáu|bảy|tám|chín|mười|[IVXLCDM]+|\d+)\b"
            )
            .captures(line)
            {
                let num = normalize_phan_number(c.get(1).map(|m| m.as_str()).unwrap_or(""));
                if num == node.number {
                    rest = fold_vi(&node.title)
                        .split_whitespace()
                        .collect::<Vec<_>>()
                        .join(" ");
                    drop += 1;
                    first_non_empty = false;
                    if rest.is_empty() {
                        break;
                    }
                    continue;
                }
            }
        }
        first_non_empty = false;
        // Dòng này phải là tiền tố của phần tiêu đề còn lại, dừng đúng ranh
        // giới từ (tránh "Điều 1" khớp nhầm "Điều 10..."). fold_vi cho ra
        // ASCII nên đo bằng byte được.
        let next = rest.as_bytes().get(f.len()).copied();
        if rest == f || (rest.starts_with(&f) && (next == Some(b' ') || next == Some(b'.'))) {
            rest = rest[f.len()..].trim_start_matches([' ', '.']).to_string();
            drop += 1;
            if rest.is_empty() {
                break;
            }
        } else {
            break;
        }
    }
    drop
}

/// Chia toàn văn thành các dòng đã chuẩn hóa (gộp khoảng trắng, bỏ trống)
/// — cùng cách `parse_outline` dùng để tính `line_no`, để app cắt nội
/// dung theo node không bị lệch dòng. Sửa lỗi trích text ngay ở đây để dòng
/// hiển thị sạch ("•" → dấu chấm dưới, "v ề" → "về").
pub fn clean_lines(text: &str) -> Vec<String> {
    text.lines()
        .map(|l| clean_text(l))
        .map(|l| l.split_whitespace().collect::<Vec<_>>().join(" "))
        .filter(|l| !l.is_empty())
        .collect()
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::extract::HeadingStyle;

    /// Text mẫu đúng như ảnh user gửi: VBHN 01/VBHN-VPQH, BLHS 100/2015/QH13.
    const BLHS_SAMPLE: &str = "\
VĂN PHÒNG\nQUỐC HỘI\nCỘNG HÒA XÃ HỘI CHỦ NGHĨA VIỆT NAM\nĐộc lập - Tự do - Hạnh phúc\nSố: 01/VBHN-VPQH\nHà Nội, ngày 10 tháng 07 năm 2017\nBỘ LUẬT HÌNH SỰ\nPhần thứ nhất\nNHỮNG QUY ĐỊNH CHUNG\nChương I\nĐIỀU KHOẢN CƠ BẢN\nĐiều 1. Nhiệm vụ của Bộ luật Hình sự\nBộ luật Hình sự có nhiệm vụ bảo vệ chủ quyền quốc gia.\nĐiều 2. Cơ sở của trách nhiệm hình sự\nĐiều 3. Nguyên tắc xử lý\n";

    #[test]
    fn blhs_sample_1_phan_1_chuong_3_dieu() {
        let nodes = parse_outline(BLHS_SAMPLE);
        // Nút đầu là phần mở đầu (quốc hiệu, tiêu ngữ, số, ngày, tên văn bản).
        assert_eq!(nodes.len(), 6, "nodes={nodes:?}");
        assert_eq!(nodes[0].level, OutlineLevel::MoDau);
        assert_eq!(nodes[0].title, "Mở đầu");
        let phan: Vec<_> = nodes.iter().filter(|n| n.level == OutlineLevel::Phan).collect();
        let chuong: Vec<_> = nodes.iter().filter(|n| n.level == OutlineLevel::Chuong).collect();
        let dieu: Vec<_> = nodes.iter().filter(|n| n.level == OutlineLevel::Dieu).collect();
        assert_eq!(phan.len(), 1, "nodes={nodes:?}");
        assert_eq!(chuong.len(), 1, "nodes={nodes:?}");
        assert_eq!(dieu.len(), 3, "nodes={nodes:?}");
        assert_eq!(phan[0].number, "1");
        assert_eq!(phan[0].title, "NHỮNG QUY ĐỊNH CHUNG");
        assert_eq!(chuong[0].number, "I");
        assert_eq!(chuong[0].title, "ĐIỀU KHOẢN CƠ BẢN");
        assert_eq!(dieu[0].number, "1");
        assert_eq!(dieu[0].title, "Nhiệm vụ của Bộ luật Hình sự");
        assert_eq!(dieu[1].number, "2");
        assert_eq!(dieu[1].title, "Cơ sở của trách nhiệm hình sự");
        assert_eq!(dieu[2].number, "3");
        assert_eq!(dieu[2].title, "Nguyên tắc xử lý");
        assert_eq!(dieu[0].display(), "Điều 1. Nhiệm vụ của Bộ luật Hình sự");
        // Thân phần mở đầu GIỮ quốc hiệu, tiêu ngữ, số, ngày, tên văn bản.
        let lines = clean_lines(BLHS_SAMPLE);
        let s0 = section_lines(&lines, &nodes, 0);
        assert!(s0.iter().any(|l| l.contains("CỘNG HÒA XÃ HỘI CHỦ NGHĨA VIỆT NAM")));
        assert!(s0.iter().any(|l| l.contains("Độc lập - Tự do - Hạnh phúc")));
        assert!(s0.iter().any(|l| l.contains("BỘ LUẬT HÌNH SỰ")));
    }

    #[test]
    fn dieu_uppercase_va_1a() {
        let nodes = parse_outline("ĐIỀU 1. Nhiệm vụ\nĐiều 1a. Bổ sung\nĐiều 22. Phòng vệ chính đáng\n");
        assert_eq!(nodes.len(), 3);
        assert_eq!(nodes[0].number, "1");
        assert_eq!(nodes[1].number, "1a");
        assert_eq!(nodes[2].number, "22");
        assert_eq!(nodes[2].title, "Phòng vệ chính đáng");
    }

    #[test]
    fn header_footer_khong_thanh_node() {
        let nodes = parse_outline("VĂN PHÒNG QUỐC HỘI\nCỘNG HÒA XÃ HỘI CHỦ NGHĨA VIỆT NAM\nĐộc lập - Tự do - Hạnh phúc\n1\nĐiều 1. Nhiệm vụ\n");
        // Đầu văn bản là phần mở đầu (level MoDau), không phải đề mục Phần/Chương.
        assert_eq!(nodes.len(), 2);
        assert_eq!(nodes[0].level, OutlineLevel::MoDau);
        assert_eq!(nodes[1].level, OutlineLevel::Dieu);
    }

    #[test]
    fn muc_va_khoan_diem() {
        let nodes = parse_outline("Chương II\nHIỆU LỰC CỦA BỘ LUẬT HÌNH SỰ\nMục 1. Hiệu lực theo thời gian\nĐiều 5. Hiệu lực của Bộ luật Hình sự\n1. Bộ luật có hiệu lực từ ngày 01 tháng 01 năm 2018.\na) Trường hợp thứ nhất\n");
        let muc: Vec<_> = nodes.iter().filter(|n| n.level == OutlineLevel::Muc).collect();
        assert_eq!(muc.len(), 1);
        assert_eq!(muc[0].number, "1");
        // Khoản/Điểm chỉ nhận trong thân Điều.
        assert!(nodes.iter().any(|n| n.level == OutlineLevel::Khoan && n.number == "1"));
        assert!(nodes.iter().any(|n| n.level == OutlineLevel::Diem && n.number == "a"));
    }

    #[test]
    fn docx_heading_uu_tien() {
        let paras = vec![
            Paragraph { text: "Chương I".into(), style: Some(HeadingStyle::Heading1) },
            Paragraph { text: "ĐIỀU KHOẢN CƠ BẢN".into(), style: Some(HeadingStyle::Heading1) },
            Paragraph { text: "Điều 1. Nhiệm vụ của Bộ luật Hình sự".into(), style: Some(HeadingStyle::Heading2) },
            Paragraph { text: "Nội dung điều 1.".into(), style: None },
        ];
        let nodes = outline_from_paragraphs(&paras);
        assert!(nodes.iter().any(|n| n.level == OutlineLevel::Chuong && n.number == "I"));
        assert!(nodes.iter().any(|n| n.level == OutlineLevel::Dieu && n.number == "1"));
        // Dòng tên Chương (Heading1 nhưng không khớp regex) tạo node Chương
        // theo style — không mất, nhưng không được nhầm thành Điều.
        assert!(!nodes.iter().any(|n| n.level == OutlineLevel::Dieu && n.title == "ĐIỀU KHOẢN CƠ BẢN"));
    }

    #[test]
    fn section_lines_cat_theo_dieu() {
        let text = "Điều 1. Nhiệm vụ\nNội dung 1.\nĐiều 2. Cơ sở\nNội dung 2.";
        let lines = clean_lines(text);
        let nodes = parse_outline(text);
        assert_eq!(nodes.len(), 2);
        // Thân Điều KHÔNG còn dòng tiêu đề: viewer đã hiển thị display()
        // làm tiêu đề in đậm, giữ lại sẽ lặp 2 lần (xấu, như NQ 04.2025).
        let s0 = section_lines(&lines, &nodes, 0);
        assert_eq!(s0, vec!["Nội dung 1.".to_string()]);
        let s1 = section_lines(&lines, &nodes, 1);
        assert_eq!(s1, vec!["Nội dung 2.".to_string()]);
    }

    #[test]
    fn section_lines_bo_tieu_de_2_dong() {
        // Tiêu đề Điều 2 của Nghị quyết 04/2025/NQ-HĐTP trải 2 dòng trong PDF.
        // Bản Windows còn tách Khoản thành nút riêng nên nodes = [Điều 2, Khoản 1, Điều 3].
        let text = "Điều 2. Về các tình tiết giảm nhẹ trách nhiệm hình sự quy định tại\nkhoản 1 Điều 51 của Bộ luật Hình sự\n1. “Người phạm tội đã ngăn chặn hoặc làm giảm bớt tác hại của tội phạm”\nquy định tại điểm a khoản 1 Điều 51 của Bộ luật Hình sự là thuộc một\nĐiều 3. Về tình tiết tăng nặng\nNội dung Điều 3.";
        let lines = clean_lines(text);
        let nodes = parse_outline(text);
        assert_eq!(nodes.len(), 3);
        assert_eq!(
            nodes[0].title,
            "Về các tình tiết giảm nhẹ trách nhiệm hình sự quy định tại khoản 1 Điều 51 của Bộ luật Hình sự"
        );
        // Thân Điều 2 chỉ còn dòng tiêu đề (Khoản 1 là nút riêng) → bỏ hết.
        let s0 = section_lines(&lines, &nodes, 0);
        assert!(s0.is_empty());
        // Thân Khoản 1: bỏ dòng "1. ..." (đã là tiêu đề), giữ dòng nối tiếp.
        let s1 = section_lines(&lines, &nodes, 1);
        assert_eq!(
            s1,
            vec!["quy định tại điểm a khoản 1 Điều 51 của Bộ luật Hình sự là thuộc một"
                .to_string()]
        );
        let s2 = section_lines(&lines, &nodes, 2);
        assert_eq!(s2, vec!["Nội dung Điều 3.".to_string()]);
    }

    #[test]
    fn section_lines_loc_so_trang_va_cong_bao() {
        // Thông tư 172.2026.TT-BCA: chân trang Công báo lọt giữa Điều 2–3,
        // số trang đứng một mình — cả 2 phải biến khỏi thân Điều.
        let text = "BỘ CÔNG AN\nCỘNG HÒA XÃ HỘI CHỦ NGHĨA VIỆT NAM\nĐộc lập - Tự do - Hạnh phúc\nSố: 172/2026/TT-BCA\nHà Nội, ngày 07 tháng 10 năm 2026\nTHÔNG TƯ\nChương I. QUY ĐỊNH CHUNG\nĐiều 1. Phạm vi điều chỉnh\nNội dung điều 1.\nĐiều 2. Đối tượng áp dụng\nNội dung điều 2.\nCÔNG BÁO/SỐ 563/Ngày 26-10-2026 4\n2\n- 3 -\nTrang 5\nNội dung tiếp theo của điều 2.\nĐiều 3. Giải thích từ ngữ\nNội dung điều 3.";
        let lines = clean_lines(text);
        let nodes = parse_outline(text);
        assert_eq!(nodes.len(), 5);
        assert_eq!(nodes[0].level, OutlineLevel::MoDau);
        // Phần mở đầu giữ số hiệu + tên văn bản.
        let s0 = section_lines(&lines, &nodes, 0);
        assert!(s0.iter().any(|l| l.contains("Số: 172/2026/TT-BCA")));
        assert!(s0.iter().any(|l| l.contains("THÔNG TƯ")));
        // Thân Điều 2 giữ nội dung thật, bỏ hết số trang + chân Công báo.
        let s3 = section_lines(&lines, &nodes, 3);
        assert!(s3.iter().any(|l| l.contains("Nội dung điều 2.")));
        assert!(s3.iter().any(|l| l.contains("Nội dung tiếp theo của điều 2.")));
        assert!(!s3.iter().any(|l| l.contains("CÔNG BÁO")));
        assert!(!s3.iter().any(|l| l.contains("- 3 -")));
        assert!(!s3.iter().any(|l| l.contains("Trang 5")));
    }

    #[test]
    fn tieu_de_viet_hoa_va_gop_am_tiet() {
        // Nghị quyết 04/2025: font tách "Về" thành "v ề" viết thường.
        assert_eq!(repair_split_syllable("v ề các tình tiết"), "về các tình tiết");
        assert_eq!(capitalize_title("về các tình tiết"), "Về các tình tiết");
        let nodes = parse_outline(
            "Điều 2. v ề các tình tiết giảm nhẹ trách nhiệm hình sự quy định tại\nkhoản 1 Điều 51 của Bộ luật Hình sự\nĐiều 3. về tình tiết giảm nhẹ trách nhiệm hình sự quy định tại khoản 2\nĐiều 51 của Bộ luật Hình sự\n",
        );
        assert_eq!(nodes.len(), 2);
        assert_eq!(
            nodes[0].title,
            "Về các tình tiết giảm nhẹ trách nhiệm hình sự quy định tại khoản 1 Điều 51 của Bộ luật Hình sự"
        );
        // Dòng nối "Điều 51 của Bộ luật Hình sự" bắt đầu bằng chữ hoa nên
        // KHÔNG gộp vào tiêu đề (quy tắc nối chỉ gộp dòng bắt đầu chữ thường,
        // giữ giống hệt bản Android) — nó thành dòng đầu thân Điều 3.
        assert_eq!(
            nodes[1].title,
            "Về tình tiết giảm nhẹ trách nhiệm hình sự quy định tại khoản 2"
        );
    }

    #[test]
    fn is_garbage_text_layer_phat_hien_layer_rac() {
        // Văn bản 4313/C09-P6: layer do máy scan Canon OCR, toàn ký tự lạ.
        let garbage_line = "BQ C0NG AN c0NG H0A xA HQr cHU NGHiA vrEr NAM j3.S0 B0 C09-P6 { | € 4O84";
        let garbage = std::iter::repeat(garbage_line).take(10).collect::<Vec<_>>().join("\n");
        assert!(is_garbage_text_layer(&garbage));
        // Text sạch (NQ 04.2025) thì không bị nhận nhầm.
        let clean_line = "Bộ luật Hình sự có nhiệm vụ bảo vệ chủ quyền quốc gia và trật tự an toàn xã hội.";
        let clean = std::iter::repeat(clean_line).take(10).collect::<Vec<_>>().join("\n");
        assert!(!is_garbage_text_layer(&clean));
        // Text quá ngắn thì không kết luận (tránh nhận nhầm).
        assert!(!is_garbage_text_layer(garbage_line));
    }

    #[test]
    fn repair_dot_below_nq04() {
        // Dấu chấm dưới bị trích thành "•" rời + khoảng trắng giả (file thật NQ 04.2025).
        assert_eq!(
            repair_dot_below("Hiê• u lư• c thi hành"),
            "Hiệu lực thi hành"
        );
        assert_eq!(
            repair_dot_below("Bô•  luâ• t Hình sư•"),
            "Bộ luật Hình sự"
        );
        assert_eq!(
            repair_dot_below("khoản 1 Điều 51 của Bô•  luâ• t Hình sư•"),
            "khoản 1 Điều 51 của Bộ luật Hình sự"
        );
        // "•" không đi sau nguyên âm thì giữ nguyên (bullet đầu dòng, phân cách).
        assert_eq!(
            repair_dot_below("• Nội dung\n• Mục khác"),
            "• Nội dung\n• Mục khác"
        );
        assert_eq!(repair_dot_below("a • b"), "a • b");
    }

    fn ls(lines: &[&str]) -> Vec<String> {
        lines.iter().map(|s| s.to_string()).collect()
    }

    #[test]
    fn reflow_body_lines_noi_dong_giua_cau() {
        // Góp ý user 02/12/2026: dòng chưa hết câu thì nối lại thành 1 đoạn để
        // viewer căn đều được; dòng hết câu (".", ";") thì xuống dòng.
        assert_eq!(
            reflow_body_lines(&ls(&[
                "Hướng dẫn áp dụng các tình tiết",
                "giảm nhẹ trách nhiệm hình sự.",
                "Căn cứ Luật Tổ chức",
                "Tòa án nhân dân số 34/2024/QH15;",
            ])),
            ls(&[
                "Hướng dẫn áp dụng các tình tiết giảm nhẹ trách nhiệm hình sự.",
                "Căn cứ Luật Tổ chức Tòa án nhân dân số 34/2024/QH15;",
            ]),
        );
        // Dòng trống ngắt đoạn; dòng ngắt bằng "-" nối liền không thêm trắng.
        assert_eq!(
            reflow_body_lines(&ls(&["Luật số 81/2024-", "2025 có hiệu lực.", "", "Đoạn mới."])),
            ls(&["Luật số 81/2024-2025 có hiệu lực.", "Đoạn mới."]),
        );
    }

    #[test]
    fn reflow_body_lines_giu_khoan_diem_rieng() {
        assert_eq!(
            reflow_body_lines(&ls(&[
                "1. Người phạm tội đã ngăn chặn",
                "hoặc làm giảm bớt tác hại của tội phạm.",
                "2. Người phạm tội là người có công",
                "với Nhà nước.",
                "a) Đã tự thú;",
                "b) Đã ăn năn hối cải.",
            ])),
            ls(&[
                "1. Người phạm tội đã ngăn chặn hoặc làm giảm bớt tác hại của tội phạm.",
                "2. Người phạm tội là người có công với Nhà nước.",
                "a) Đã tự thú;",
                "b) Đã ăn năn hối cải.",
            ]),
        );
    }

    #[test]
    fn split_preamble_header_pair_tach_dong_gop_2_cot() {
        // Đầu văn bản trích gộp 2 cột thành 1 dòng — tách thành (trái, phải).
        assert_eq!(
            split_preamble_header_pair("HỘI ĐỒNG THẨM PHÁN CỘNG HÒA XÃ HỘI CHỦ NGHĨA VIỆT NAM"),
            (
                Some("HỘI ĐỒNG THẨM PHÁN".to_string()),
                Some("CỘNG HÒA XÃ HỘI CHỦ NGHĨA VIỆT NAM".to_string())
            )
        );
        assert_eq!(
            split_preamble_header_pair("TÒA ÁN NHÂN DÂN TỐI CAO Độc lập - Tự do - Hạnh phúc"),
            (
                Some("TÒA ÁN NHÂN DÂN TỐI CAO".to_string()),
                Some("Độc lập - Tự do - Hạnh phúc".to_string())
            )
        );
        assert_eq!(
            split_preamble_header_pair("Số: 04/2025/NQ-HĐTP Hà Nội, ngày 30 tháng 9 năm 2025"),
            (
                Some("Số: 04/2025/NQ-HĐTP".to_string()),
                Some("Hà Nội, ngày 30 tháng 9 năm 2025".to_string())
            )
        );
        // Dòng đứng một mình: quốc hiệu/tiêu ngữ/ngày thì cột phải, còn lại cột trái.
        assert_eq!(
            split_preamble_header_pair("CỘNG HÒA XÃ HỘI CHỦ NGHĨA VIỆT NAM"),
            (None, Some("CỘNG HÒA XÃ HỘI CHỦ NGHĨA VIỆT NAM".to_string()))
        );
        assert_eq!(
            split_preamble_header_pair("Hà Nội, ngày 30 tháng 9 năm 2025"),
            (None, Some("Hà Nội, ngày 30 tháng 9 năm 2025".to_string()))
        );
        assert_eq!(
            split_preamble_header_pair("HỘI ĐỒNG THẨM PHÁN"),
            (Some("HỘI ĐỒNG THẨM PHÁN".to_string()), None)
        );
        assert_eq!(
            split_preamble_header_pair("Số: 04/2025/NQ-HĐTP"),
            (Some("Số: 04/2025/NQ-HĐTP".to_string()), None)
        );
    }

    #[test]
    fn format_preamble_nq04_hai_cot() {
        // Nghị quyết 04/2025/NQ-HĐTP: đầu văn bản trích gộp 2 cột thành 1 dòng
        // — phải xếp lại thành từng hàng 2 cột như bản gốc (trái: cơ quan +
        // "Số:", phải: quốc hiệu + tiêu ngữ + ngày), các dòng khít nhau.
        let pre = format_preamble(&ls(&[
            "HỘI ĐỒNG THẨM PHÁN CỘNG HÒA XÃ HỘI CHỦ NGHĨA VIỆT NAM",
            "TÒA ÁN NHÂN DÂN TỐI CAO Độc lập - Tự do - Hạnh phúc",
            "Số: 04/2025/NQ-HĐTP Hà Nội, ngày 30 tháng 9 năm 2025",
            "NGHỊ QUYẾT",
            "Hướng dẫn áp dụng các tình tiết giảm nhẹ trách nhiệm hình sự, các tình tiết tăng nặng",
            "trách nhiệm hình sự quy định tại Điều 51 và Điều 52 của Bộ luật Hình sự",
            "Căn cứ Luật Tổ chức Tòa án nhân dân số 34/2024/QH15 đã được sửa đổi,",
            "bổ sung một số điều theo Luật số 81/2025/QH15;",
            "Để áp dụng đúng và thống nhất quy định tại Điều 51 và Điều 52 của Bộ luật",
            "Hình sự số 100/2015/QH13 đã được sửa đổi, bổ sung một số điều theo Luật số",
            "12/2017/QH14, Luật số 59/2024/QH15 và Luật số 86/2025/QH15;",
            "Sau khi có ý kiến của Viện trưởng Viện kiểm sát nhân dân tối cao và Bộ trưởng",
            "Bộ Tư pháp;",
            "Hội đồng Thẩm phán Tòa án nhân dân tối cao ban hành Nghị quyết hướng dẫn",
            "áp dụng các tình tiết giảm nhẹ trách nhiệm hình sự, các tình tiết tăng nặng",
            "trách nhiệm hình sự.",
        ]));
        assert_eq!(
            pre.header_rows,
            vec![
                HeaderRow {
                    left: HeaderCell { text: "HỘI ĐỒNG THẨM PHÁN".into(), bold: true },
                    right: HeaderCell { text: "CỘNG HÒA XÃ HỘI CHỦ NGHĨA VIỆT NAM".into(), bold: true },
                },
                HeaderRow {
                    left: HeaderCell { text: "TÒA ÁN NHÂN DÂN TỐI CAO".into(), bold: true },
                    right: HeaderCell { text: "Độc lập - Tự do - Hạnh phúc".into(), bold: true },
                },
                HeaderRow {
                    left: HeaderCell { text: "Số: 04/2025/NQ-HĐTP".into(), bold: false },
                    right: HeaderCell { text: "Hà Nội, ngày 30 tháng 9 năm 2025".into(), bold: false },
                },
            ]
        );
        assert_eq!(pre.type_line, "NGHỊ QUYẾT");
        assert_eq!(
            pre.name,
            "Hướng dẫn áp dụng các tình tiết giảm nhẹ trách nhiệm hình sự, các tình tiết tăng nặng trách nhiệm hình sự quy định tại Điều 51 và Điều 52 của Bộ luật Hình sự"
        );
        assert_eq!(
            pre.body,
            ls(&[
                "Căn cứ Luật Tổ chức Tòa án nhân dân số 34/2024/QH15 đã được sửa đổi, bổ sung một số điều theo Luật số 81/2025/QH15;",
                "Để áp dụng đúng và thống nhất quy định tại Điều 51 và Điều 52 của Bộ luật Hình sự số 100/2015/QH13 đã được sửa đổi, bổ sung một số điều theo Luật số 12/2017/QH14, Luật số 59/2024/QH15 và Luật số 86/2025/QH15;",
                "Sau khi có ý kiến của Viện trưởng Viện kiểm sát nhân dân tối cao và Bộ trưởng Bộ Tư pháp;",
                "Hội đồng Thẩm phán Tòa án nhân dân tối cao ban hành Nghị quyết hướng dẫn áp dụng các tình tiết giảm nhẹ trách nhiệm hình sự, các tình tiết tăng nặng trách nhiệm hình sự.",
            ])
        );
    }

    #[test]
    fn format_preamble_khong_nhan_loai() {
        // Không nhận ra loại văn bản thì không có đầu 2 cột — chỉ nối dòng.
        assert_eq!(
            format_preamble(&ls(&["Dòng đầu chưa hết", "câu nên nối lại.", "Dòng sau."])),
            PreambleContent {
                header_rows: vec![],
                type_line: String::new(),
                name: String::new(),
                body: ls(&["Dòng đầu chưa hết câu nên nối lại.", "Dòng sau."]),
            }
        );
    }

    #[test]
    fn format_preamble_blhs_loai_va_ten_chung_dong() {
        // VBHN 01/VBHN-VPQH: loại + tên văn bản chung 1 dòng "BỘ LUẬT HÌNH SỰ"
        // — dòng đó vẫn là dòng loại văn bản. Tiêu ngữ đứng 1 mình thì thành
        // hàng chỉ có ô phải (ô trái trống).
        assert_eq!(
            format_preamble(&ls(&[
                "VĂN PHÒNG QUỐC HỘI",
                "CỘNG HÒA XÃ HỘI CHỦ NGHĨA VIỆT NAM",
                "Độc lập - Tự do - Hạnh phúc",
                "Số: 01/VBHN-VPQH",
                "Hà Nội, ngày 10 tháng 07 năm 2017",
                "BỘ LUẬT HÌNH SỰ",
            ])),
            PreambleContent {
                header_rows: vec![
                    HeaderRow {
                        left: HeaderCell { text: "VĂN PHÒNG QUỐC HỘI".into(), bold: true },
                        right: HeaderCell { text: "CỘNG HÒA XÃ HỘI CHỦ NGHĨA VIỆT NAM".into(), bold: true },
                    },
                    HeaderRow {
                        left: HeaderCell { text: String::new(), bold: false },
                        right: HeaderCell { text: "Độc lập - Tự do - Hạnh phúc".into(), bold: true },
                    },
                    HeaderRow {
                        left: HeaderCell { text: "Số: 01/VBHN-VPQH".into(), bold: false },
                        right: HeaderCell { text: "Hà Nội, ngày 10 tháng 07 năm 2017".into(), bold: false },
                    },
                ],
                type_line: "BỘ LUẬT HÌNH SỰ".into(),
                name: String::new(),
                body: vec![],
            }
        );
    }
}
