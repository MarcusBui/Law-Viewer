package vn.lawviewer

/**
 * Một nút trong cây đề mục của một bộ luật.
 * Giống hệt logic bên Windows (shared/parser-spec): cùng tên field, cùng cấp.
 *
 * level: 1 = Phần, 2 = Chương, 3 = Mục, 4 = Điều.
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
            1 -> "Phần"
            2 -> "Chương"
            3 -> "Mục"
            else -> "Điều"
        }

    /** Tiêu đề nút đã sửa lỗi "•" (dấu chấm dưới bị trích rời) — cho luật đã
     *  import trước bản sửa, hiển thị sạch mà không cần import lại file. */
    fun cleaned(): LawNode =
        if (title.contains('•')) copy(title = repairDotBelow(title)) else this

    /** Tiêu đề hiển thị trong cây, vd: "Điều 1. Nhiệm vụ của Bộ luật Hình sự". */
    val displayTitle: String
        get() = when (level) {
            1 -> "Phần thứ $number. $title"
            2 -> "Chương $number. $title"
            3 -> "Mục $number. $title"
            else -> "Điều $number. $title"
        }.trim().trimEnd('.', ' ')
}
