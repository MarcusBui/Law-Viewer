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
        }
    }
    /// Thụt lề trong cây đề mục (theo cấp).
    pub fn indent(self) -> f32 {
        (self as usize as f32) * 14.0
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
    // Số trang đứng một mình ("1", "12", "- 3 -").
    if rx!(r"^-?\s*\d{1,4}\s*-?$").is_match(l) {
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
pub fn parse_outline(text: &str) -> Vec<LawNode> {
    // Chuẩn hóa dòng: gộp khoảng trắng, bỏ dòng trống (giữ line_no theo
    // dòng đã lọc — app cắt nội dung theo cùng danh sách dòng này).
    let lines: Vec<String> = text
        .lines()
        .map(|l| l.split_whitespace().collect::<Vec<_>>().join(" "))
        .filter(|l| !l.is_empty())
        .collect();
    parse_outline_lines(&lines)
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
            nodes.push(LawNode {
                level: OutlineLevel::Muc,
                number: c[1].to_string(),
                title: c[2].trim().to_string(),
                line_no: i,
            });
            in_dieu = false;
            i += 1;
            continue;
        }

        // --- Điều: "Điều 1. ...", "ĐIỀU 1. ...", "Điều 1a. ..." ---
        // Lưu ý: "ĐIỀU KHOẢN CƠ BẢN" (tên Chương) không khớp vì sau "ĐIỀU"
        // không phải số — regex yêu cầu \d+ nên an toàn.
        if let Some(c) = rx!(r"(?i)^Điều\s+(\d+[a-z]?)\.?\s+(.+)$").captures(line) {
            let title = c[2].trim().to_string();
            // "Điều 1." đứng một mình (tên ở dòng sau) thì lấy dòng sau làm tên.
            let title = if title.is_empty() {
                lines.get(i + 1).map(|n| n.trim().to_string()).unwrap_or_default()
            } else {
                title
            };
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
        // "Điều 1." đứng một mình, tên ở dòng sau.
        if rx!(r"(?i)^Điều\s+(\d+[a-z]?)\.?\s*$").is_match(line) {
            if let Some(c) = rx!(r"(?i)^Điều\s+(\d+[a-z]?)\.?\s*$").captures(line) {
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
    nodes
}

/// Cắt nội dung của node thứ `idx`: từ dòng của node tới dòng của node
/// tiếp theo (không gồm dòng đó). Trả về các dòng (đã lọc trống).
pub fn section_lines<'a>(lines: &'a [String], nodes: &[LawNode], idx: usize) -> &'a [String] {
    if idx >= nodes.len() {
        return &[];
    }
    let start = nodes[idx].line_no.min(lines.len());
    let end = nodes
        .get(idx + 1)
        .map(|n| n.line_no.min(lines.len()))
        .unwrap_or(lines.len());
    if end <= start {
        &[]
    } else {
        &lines[start..end]
    }
}

/// Chia toàn văn thành các dòng đã chuẩn hóa (gộp khoảng trắng, bỏ trống)
/// — cùng cách `parse_outline` dùng để tính `line_no`, để app cắt nội
/// dung theo node không bị lệch dòng.
pub fn clean_lines(text: &str) -> Vec<String> {
    text.lines()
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
        assert_eq!(nodes.len(), 1);
        assert_eq!(nodes[0].level, OutlineLevel::Dieu);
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
        let s0 = section_lines(&lines, &nodes, 0);
        assert_eq!(s0, &["Điều 1. Nhiệm vụ".to_string(), "Nội dung 1.".to_string()]);
        let s1 = section_lines(&lines, &nodes, 1);
        assert_eq!(s1, &["Điều 2. Cơ sở".to_string(), "Nội dung 2.".to_string()]);
    }
}
