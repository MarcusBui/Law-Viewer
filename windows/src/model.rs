//! Tiện ích chung: bỏ dấu tiếng Việt để tìm kiếm không dấu.
//! Tái dùng từ TuVanBan-PC (`src/model.rs::fold_vi`).

use unicode_normalization::UnicodeNormalization;

/// Bỏ dấu tiếng Việt + đ→d + lowercase.
/// Gõ "quyet dinh" tìm ra "Quyết định", "dieu 1" tìm ra "Điều 1".
/// NFD tách dấu thành ký tự kết hợp (U+0300–U+036F) rồi lọc bỏ;
/// đ/Đ không tách được nên đổi tay.
pub fn fold_vi(s: &str) -> String {
    s.nfd()
        .filter(|c| !('\u{0300}'..='\u{036f}').contains(c))
        .map(|c| match c {
            'đ' | 'Đ' => 'd',
            c => c,
        })
        .collect::<String>()
        .to_lowercase()
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn fold_vi_strips_diacritics() {
        assert_eq!(fold_vi("Quyết định"), "quyet dinh");
        assert_eq!(fold_vi("Điều 1. Nhiệm vụ"), "dieu 1. nhiem vu");
        assert_eq!(fold_vi("Cộng hòa xã hội chủ nghĩa Việt Nam"), "cong hoa xa hoi chu nghia viet nam");
        assert_eq!(fold_vi(""), "");
    }
}
