package vn.lawviewer

import java.text.Normalizer

/**
 * Parser cây đề mục Phần / Chương / Mục / Điều từ text đã trích (PDF text layer
 * hoặc DOCX). Cùng logic với bản Windows — regex và thứ tự xử lý giữ giống hệt
 * để 2 bản parse ra cùng một cây trên cùng một file.
 *
 * Quy tắc:
 * - Chạy trên từng dòng đã trim + gộp khoảng trắng; loại header/footer chạy trang
 *   ("VĂN PHÒNG QUỐC HỘI", "CỘNG HÒA XÃ HỘI CHỦ NGHĨA VIỆT NAM",
 *   "Độc lập - Tự do - Hạnh phúc", "Số: .../VBHN-...", "Hà Nội, ngày ...")
 *   trước khi parse, kẻo chúng chui vào cây.
 * - "Phần thứ nhất" / "Chương I" có thể đứng một mình một dòng, tên (IN HOA) nằm
 *   ở dòng ngay sau — lấy dòng sau làm title.
 * - "Điều 1." có thể đứng một mình, tên ở dòng sau — xử lý tương tự.
 * - Biến thể chấp nhận: "Điều 1.", "ĐIỀU 1.", "Điều 1a.", "Điều 1. Nhiệm vụ...".
 *   "ĐIỀU KHOẢN CƠ BẢN" (không có số) KHÔNG phải Điều — regex Điều bắt buộc có số.
 */
object OutlineParser {
    private val IC = RegexOption.IGNORE_CASE

    private val PART = Regex("""^Phần\s+thứ\s+(.+?)\.?\s*$""", IC)
    private val CHAPTER = Regex("""^Chương\s+([IVXLCDM]+|\d+)\.?\s*(.*)$""", IC)
    private val SECTION = Regex("""^Mục\s+(\d+)\.?\s*(.*)$""", IC)
    private val ARTICLE = Regex("""^Điều\s+(\d+[a-zA-Z]?)\.\s*(.*)$""", IC)

    private val ORDINALS = mapOf(
        "nhất" to "1", "nhat" to "1",
        "hai" to "2", "ba" to "3", "bốn" to "4", "bon" to "4", "tư" to "4", "tu" to "4",
        "năm" to "5", "nam" to "5", "sáu" to "6", "sau" to "6",
        "bảy" to "7", "bay" to "7", "tám" to "8", "tam" to "8",
        "chín" to "9", "chin" to "9", "mười" to "10", "muoi" to "10",
    )

    private val ROMAN = mapOf(
        'I' to 1, 'V' to 5, 'X' to 10, 'L' to 50, 'C' to 100, 'D' to 500, 'M' to 1000,
    )

    fun romanToInt(s: String): Int {
        var total = 0
        var prev = 0
        for (c in s.uppercase().reversed()) {
            val v = ROMAN[c] ?: return -1
            if (v < prev) total -= v else total += v
            prev = v
        }
        return total
    }

    private fun partNumber(raw: String): String {
        val t = raw.trim().lowercase()
        ORDINALS[t]?.let { return it }
        if (t.all { it.isDigit() }) return t
        if (t.all { it.uppercaseChar() in ROMAN }) {
            val v = romanToInt(t)
            if (v > 0) return v.toString()
        }
        return raw.trim()
    }

    /** true nếu dòng là header/footer chạy trang, cần bỏ trước khi parse. */
    fun isHeaderFooter(line: String): Boolean {
        val t = line.trim()
        if (t.isEmpty()) return true
        val folded = foldVi(t)
        return when {
            folded.contains("van phong quoc hoi") -> true
            folded.contains("cong hoa xa hoi chu nghia viet nam") -> true
            folded.contains("doc lap") && folded.contains("tu do") && folded.contains("hanh phuc") -> true
            folded.startsWith("so:") && folded.contains("vbh") -> true
            Regex("""^ha noi,?\s+ngay\s+\d+""", IC).containsMatchIn(t) -> true
            // Số trang đứng một mình, vd: "1", "12".
            t.all { it.isDigit() } && t.length <= 3 -> true
            else -> false
        }
    }

    private fun isAllCapsTitle(s: String): Boolean {
        val letters = s.filter { it.isLetter() }
        return letters.length >= 2 && letters.all { it.isUpperCase() }
    }

    /**
     * Parse toàn bộ text thành cây đề mục, giữ nguyên thứ tự xuất hiện.
     * Chỉ trả Phần/Chương/Mục/Điều (level 1–4); Khoản/Điểm nằm trong thân Điều.
     */
    fun parseOutline(rawText: String): List<LawNode> {
        val text = Normalizer.normalize(rawText, Normalizer.Form.NFC)
        val lines = text.lines()
            .map { it.trim().split(Regex("\\s+")).joinToString(" ") }
        val nodes = mutableListOf<LawNode>()
        var i = 0
        while (i < lines.size) {
            val line = lines[i]
            if (isHeaderFooter(line)) {
                i++
                continue
            }
            val part = PART.find(line)
            if (part != null) {
                val start = i
                val number = partNumber(part.groupValues[1])
                // Tên Phần thường nằm ở dòng IN HOA ngay sau.
                var title = ""
                val next = lines.getOrNull(i + 1)?.trim() ?: ""
                if (next.isNotEmpty() && isAllCapsTitle(next) && !isHeaderFooter(next)) {
                    title = next
                    i++
                }
                nodes.add(LawNode(level = 1, number = number, title = title, lineNo = start))
                i++
                continue
            }
            val chapter = CHAPTER.find(line)
            if (chapter != null) {
                val start = i
                val number = chapter.groupValues[1].uppercase()
                var title = chapter.groupValues[2].trim().trimEnd('.', ' ')
                if (title.isEmpty()) {
                    val next = lines.getOrNull(i + 1)?.trim() ?: ""
                    if (next.isNotEmpty() && isAllCapsTitle(next) && !isHeaderFooter(next)) {
                        title = next
                        i++
                    }
                }
                nodes.add(LawNode(level = 2, number = number, title = title, lineNo = start))
                i++
                continue
            }
            val section = SECTION.find(line)
            if (section != null) {
                val start = i
                var title = section.groupValues[2].trim().trimEnd('.', ' ')
                if (title.isEmpty()) {
                    val next = lines.getOrNull(i + 1)?.trim() ?: ""
                    if (next.isNotEmpty() && !isHeaderFooter(next)) {
                        title = next
                        i++
                    }
                }
                nodes.add(LawNode(level = 3, number = section.groupValues[1], title = title, lineNo = start))
                i++
                continue
            }
            val article = ARTICLE.find(line)
            if (article != null) {
                val start = i
                var title = article.groupValues[2].trim()
                if (title.isEmpty()) {
                    val next = lines.getOrNull(i + 1)?.trim() ?: ""
                    if (next.isNotEmpty() && !isHeaderFooter(next) &&
                        PART.find(next) == null && CHAPTER.find(next) == null &&
                        SECTION.find(next) == null && ARTICLE.find(next) == null
                    ) {
                        title = next
                        i++
                    }
                }
                nodes.add(LawNode(level = 4, number = article.groupValues[1], title = title, lineNo = start))
                i++
                continue
            }
            i++
        }
        return nodes
    }

    /**
     * Cắt thân của từng nút: text từ lineNo của nút tới lineNo của nút tiếp theo
     * (cùng hoặc cao hơn không quan trọng — thân Điều chỉ tới Điều/Phần/Chương/Mục
     * kế tiếp). Trả map theo vị trí nút trong danh sách.
     */
    fun sectionBodies(rawText: String, nodes: List<LawNode>): List<String> {
        val lines = Normalizer.normalize(rawText, Normalizer.Form.NFC).lines()
        return nodes.mapIndexed { idx, node ->
            val end = nodes.getOrNull(idx + 1)?.lineNo ?: lines.size
            lines.subList(node.lineNo.coerceAtMost(lines.size), end.coerceAtMost(lines.size))
                .joinToString("\n").trim()
        }
    }
}
