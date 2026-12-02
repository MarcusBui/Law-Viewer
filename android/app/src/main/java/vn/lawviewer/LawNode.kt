package vn.lawviewer

/**
 * Một nút trong cây đề mục của một bộ luật.
 * Giống hệt logic bên Windows (shared/parser-spec): cùng tên field, cùng cấp.
 *
 * level: 0 = Mở đầu (quốc hiệu, tiêu ngữ, số, ngày, tên văn bản),
 * 1 = Phần, 2 = Chương, 3 = Mục, 4 = Điều.
 * Khoản (1., 2., ...) và Điểm (a), b), ...) KHÔNG làm nút cây — chúng nằm
 * trong thân của Điều, để cây không bị loãng (một bộ luật ~300 Điều đã đủ dài).
 * number: "1" (Phần thứ nhất), "I" (Chương I), "3" (Mục 3), "1" / "1a" (Điều 1).
 * lineNo: số dòng (0-based) trong text đã trích mà nút này bắt đầu — viewer dùng
 * nó để cắt thân Điều và để nhảy tới đúng Điều.
 * pageIndex: số trang (0-based) chứa nút, -1 nếu không biết (trích từ DOCX/text).
 */
data class LawNode(
    val level: Int,
    val number: String,
    val title: String,
    val lineNo: Int,
    val pageIndex: Int = -1,
) {
    val levelName: String
        get() = when (level) {
            0 -> "Mở đầu"
            1 -> "Phần"
            2 -> "Chương"
            3 -> "Mục"
            else -> "Điều"
        }

    /**
     * Sửa lỗi trích text trong tiêu đề đã lưu (luật import trước bản sửa vẫn
     * hiển thị sạch mà không cần import lại): dấu chấm dưới bị trích thành
     * "•" rời, âm tiết bị tách ("v ề" → "về"), chữ cái đầu viết thường
     * ("về..." → "Về..."). Nút mở đầu cũ tên "Lời mở đầu" thì đổi thành
     * "Mở đầu" (góp ý user 02/12/2026: trong cây đề mục chỉ cần ghi "Mở đầu").
     */
    fun cleaned(): LawNode {
        var t = title
        if (level == 0 && t.trim() == "Lời mở đầu") t = "Mở đầu"
        if (t.contains('•')) t = repairDotBelow(t)
        t = repairSplitSyllable(t)
        t = capitalizeTitle(t)
        return if (t != title) copy(title = t) else this
    }

    /** Tiêu đề hiển thị trong cây, vd: "Điều 1. Nhiệm vụ của Bộ luật Hình sự". */
    val displayTitle: String
        get() = when (level) {
            0 -> title
            1 -> "Phần thứ $number. $title"
            2 -> "Chương $number. $title"
            3 -> "Mục $number. $title"
            else -> "Điều $number. $title"
        }.trim().trimEnd('.', ' ')
}
