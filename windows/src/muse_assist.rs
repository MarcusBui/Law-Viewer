//! "Nhờ Muse đọc hộ" — luồng hỗ trợ thủ công qua chat, KHÔNG phải API.
//!
//! Không có SDK nhúng chính thức của Muse, nên app KHÔNG tự gửi gì đi
//! đâu cả. Luồng thật, triển khai được:
//!   1. User bấm nút (chỉ hiện khi trang hiện tại trích text được ít ký
//!      tự / OCR local độ tin cậy thấp — file scan khó).
//!   2. App hiện cảnh báo riêng tư 1 lần: chỉ gửi đúng trang này, cần
//!      mạng để user tự gửi trong chat. User xác nhận mới tiếp tục.
//!   3. App xuất trang đó ra PNG (cần feature `ocr` để render bằng
//!      pdfium; không có ocr thì báo cần bật ocr) + tạo file prompt kèm
//!      theo, rồi mở thư mục chứa 2 file để user tự gửi cho Muse.
//!   4. User paste text Muse trả về vào ô "Nhập kết quả từ Muse" →
//!      chạy lại `parse_outline` → hiện preview cây Điều → user bấm
//!      Lưu mới ghi vào cache, không tự ghi.
//!
//! Logic thuần (không phụ thuộc egui) nằm ở đây để test được.

use crate::outline::{clean_lines, parse_outline, LawNode};

/// Ngưỡng ký tự chữ/số của một mục (Điều) để coi là "đọc được".
/// Dưới ngưỡng này thì trang hiện tại gần như chắc chắn là scan khó.
pub const MIN_SECTION_CHARS: usize = 50;

/// Có nên hiện nút "Nhờ Muse đọc hộ" không?
/// Hiện khi file là scan (`scan_suspect`) HOẶC mục đang xem trích được
/// quá ít chữ. OCR local độ tin cậy thấp cũng rơi vào trường hợp này:
/// text trích/OCR được ít ký tự thì `section_alpha_chars` nhỏ.
pub fn needs_muse_help(scan_suspect: bool, section_alpha_chars: usize) -> bool {
    scan_suspect || section_alpha_chars < MIN_SECTION_CHARS
}

/// Đếm ký tự chữ/số trong một đoạn text.
pub fn alpha_chars(text: &str) -> usize {
    text.chars().filter(|c| c.is_alphanumeric()).count()
}

/// Nội dung file prompt đi kèm PNG. Hướng dẫn Muse trả lại đúng text
/// + cây Điều ở định dạng text thường để `parse_outline` dùng lại được.
pub fn export_prompt(file_name: &str, page_no: usize) -> String {
    format!(
        "Bạn là trợ lý đọc văn bản luật. Tôi gửi kèm ảnh 1 trang (trang {page_no}) \
của file \"{file_name}\" — trang này là bản scan nên máy tôi trích text không được.\n\
\n\
Hãy đọc ảnh và trả lại ĐÚNG nội dung chữ trong ảnh, theo các quy tắc sau:\n\
1. Giữ nguyên dấu tiếng Việt và số hiệu, ngày tháng, tên cơ quan.\n\
2. Mỗi đề mục nằm trên 1 dòng riêng, đúng định dạng sau:\n\
   - Phần: \"Phần thứ nhất\" rồi dòng sau là tên Phần viết IN HOA (vd \"NHỮNG QUY ĐỊNH CHUNG\").\n\
   - Chương: \"Chương I\" rồi dòng sau là tên Chương viết IN HOA (vd \"ĐIỀU KHOẢN CƠ BẢN\").\n\
   - Mục: \"Mục 1. <tên mục>\".\n\
   - Điều: \"Điều 1. <tên điều>\" (vd \"Điều 1. Nhiệm vụ của Bộ luật Hình sự\").\n\
   - Khoản: \"1. <nội dung khoản>\"; Điểm: \"a) <nội dung điểm>\".\n\
3. Nội dung từng Điều viết ngay sau dòng Điều, giữ nguyên từng khoản/điểm.\n\
4. KHÔNG thêm giải thích, KHÔNG tóm tắt, KHÔNG bịa thêm Điều nào không có trong ảnh.\n\
   Nếu có chữ đọc không chắc, giữ nguyên chữ đó và thêm [?] ngay sau.\n\
5. Chỉ trả lại text thường theo đúng định dạng trên, không dùng markdown, không dùng bảng.\n"
    )
}

/// Xem trước kết quả Muse trả về: chia dòng + parse cây đề mục.
/// Chưa ghi gì vào cache — chỉ để preview.
pub fn preview_imported(imported_text: &str) -> (Vec<String>, Vec<LawNode>) {
    let lines = clean_lines(imported_text);
    let nodes = parse_outline(imported_text);
    (lines, nodes)
}

/// Ghi kết quả đã preview vào cache (chỉ gọi khi user bấm Lưu).
/// Thay nội dung của mục đang chọn (hoặc toàn văn nếu chưa chọn mục nào)
/// bằng text Muse trả về, và thay các node đề mục trong khoảng đó bằng
/// các node mới đã parse. Các node sau đó được dời `line_no` theo độ
/// lệch số dòng. Trả về index node mới nên chọn (node Điều đầu tiên
/// trong phần nhập, nếu có).
pub fn apply_imported(
    lines: &mut Vec<String>,
    outline: &mut Vec<LawNode>,
    selected_idx: Option<usize>,
    imported_lines: Vec<String>,
    imported_nodes: Vec<LawNode>,
) -> Option<usize> {
    // Khoảng dòng sẽ thay: mục đang chọn, hoặc toàn văn.
    let (start, end, insert_at) = match selected_idx {
        Some(idx) if idx < outline.len() => {
            let start = outline[idx].line_no.min(lines.len());
            let end = outline
                .get(idx + 1)
                .map(|n| n.line_no.min(lines.len()))
                .unwrap_or(lines.len());
            // Vị trí chèn node mới: node đầu tiên trong khoảng thay.
            let insert_at = outline.iter().position(|n| n.line_no >= start && n.line_no < end.max(start + 1)).unwrap_or(idx);
            (start, end, insert_at)
        }
        _ => (0, lines.len(), 0),
    };

    let old_len = end.saturating_sub(start);
    let delta: isize = imported_lines.len() as isize - old_len as isize;

    // 1. Thay dòng.
    lines.splice(start..end, imported_lines.iter().cloned());

    // 2. Bỏ các node cũ trong khoảng thay (trừ node ở đúng `start` nếu
    // khoảng rỗng — splice trên đã xử lý).
    let mut kept: Vec<LawNode> = Vec::new();
    for n in outline.iter() {
        if n.line_no >= start && n.line_no < end {
            continue;
        }
        let mut n = n.clone();
        if n.line_no >= end {
            n.line_no = (n.line_no as isize + delta).max(0) as usize;
        }
        kept.push(n);
    }

    // 3. Chèn node mới (line_no đã tính theo text nhập, dời theo `start`).
    let mut new_nodes: Vec<LawNode> = imported_nodes
        .into_iter()
        .map(|mut n| {
            n.line_no += start;
            n
        })
        .collect();
    let insert_at = insert_at.min(kept.len());
    let new_selected = if new_nodes.is_empty() {
        None
    } else {
        // Ưu tiên chọn Điều đầu tiên trong phần nhập.
        let first_dieu = new_nodes.iter().position(|n| n.level == crate::outline::OutlineLevel::Dieu);
        Some(insert_at + first_dieu.unwrap_or(0))
    };
    kept.splice(insert_at..insert_at, new_nodes.drain(..));
    *outline = kept;
    new_selected
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::outline::OutlineLevel;

    #[test]
    fn needs_help_khi_scan_hoac_muc_ngan() {
        assert!(needs_muse_help(true, 1000));
        assert!(needs_muse_help(false, 10));
        assert!(needs_muse_help(false, 0));
        assert!(!needs_muse_help(false, 200));
    }

    #[test]
    fn prompt_huong_dan_dung_dinh_dang_parse_duoc() {
        let p = export_prompt("BLHS.pdf", 3);
        assert!(p.contains("trang 3"));
        assert!(p.contains("BLHS.pdf"));
        assert!(p.contains("Điều 1. <tên điều>"));
        assert!(p.contains("KHÔNG bịa"));
        // Prompt phải đủ để parse_outline dùng lại text trả về.
        assert!(p.contains("text thường"));
    }

    #[test]
    fn preview_parse_lai_duoc_cay_dieu() {
        let pasted = "Điều 1. Nhiệm vụ của Bộ luật Hình sự\nNội dung điều 1.\nĐiều 2. Cơ sở của trách nhiệm hình sự\nNội dung điều 2.";
        let (lines, nodes) = preview_imported(pasted);
        assert_eq!(lines.len(), 4);
        assert_eq!(nodes.len(), 2);
        assert_eq!(nodes[0].level, OutlineLevel::Dieu);
        assert_eq!(nodes[0].number, "1");
        assert_eq!(nodes[1].title, "Cơ sở của trách nhiệm hình sự");
    }

    #[test]
    fn preview_rong_khi_khong_co_dieu() {
        let (_, nodes) = preview_imported("xin chào, đây là text thường không có đề mục.");
        assert!(nodes.is_empty());
    }

    #[test]
    fn apply_imported_chi_thay_muc_dang_chon() {
        let mut lines = clean_lines("Điều 1. Nhiệm vụ\nNội dung cũ.\nĐiều 2. Cơ sở\nNội dung 2.");
        let mut outline = parse_outline("Điều 1. Nhiệm vụ\nNội dung cũ.\nĐiều 2. Cơ sở\nNội dung 2.");
        assert_eq!(outline.len(), 2);
        let (new_lines, new_nodes) =
            preview_imported("Điều 1. Nhiệm vụ của Bộ luật Hình sự\nNội dung mới, đọc từ ảnh.");
        let sel = apply_imported(&mut lines, &mut outline, Some(0), new_lines, new_nodes);
        assert_eq!(sel, Some(0));
        assert_eq!(lines[0], "Điều 1. Nhiệm vụ của Bộ luật Hình sự");
        assert_eq!(lines[1], "Nội dung mới, đọc từ ảnh.");
        // Điều 2 còn nguyên, line_no đã dời theo độ lệch (bằng 0 ở đây).
        assert_eq!(outline.len(), 2);
        assert_eq!(outline[1].number, "2");
        assert_eq!(outline[1].title, "Cơ sở");
        assert_eq!(lines[outline[1].line_no], "Điều 2. Cơ sở");
    }

    #[test]
    fn apply_imported_khong_chon_thi_thay_toan_van() {
        let mut lines = clean_lines("Text cũ không có đề mục.");
        let mut outline = parse_outline("Text cũ không có đề mục.");
        assert!(outline.is_empty());
        let (new_lines, new_nodes) = preview_imported("Điều 5. Hiệu lực\nNội dung.");
        let sel = apply_imported(&mut lines, &mut outline, None, new_lines, new_nodes);
        assert_eq!(sel, Some(0));
        assert_eq!(outline.len(), 1);
        assert_eq!(outline[0].number, "5");
    }
}
