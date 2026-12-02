package vn.lawviewer

/**
 * Sửa lỗi trích text PDF tiếng Việt: dấu chấm dưới (.) bị trích thành "•" rời.
 *
 * Nguyên nhân (đã kiểm chứng bằng file thật Nghị quyết 04/2025/NQ-HĐTP, trích
 * bằng PdfBox): font của file mã hóa dấu chấm dưới thành 1 glyph riêng, bảng
 * ToUnicode của font map glyph đó thành U+2022 "•". Kết quả:
 * - Nguyên âm mất dấu chấm dưới: "ệ" → "ê•", "ộ" → "ô•", "ậ" → "â•", "ự" → "ư•".
 * - PdfBox chèn thêm khoảng trắng giả sau "•" (do khoảng cách glyph): "Hiệu"
 *   thành "Hiê• u", "luật" thành "luâ• t", còn "Bộ luật" thành "Bô•  luâ• t"
 *   (1 trắng giả + 1 trắng thật giữa 2 từ).
 *
 * Cách sửa: nguyên âm không dấu + "•" → nguyên âm có dấu chấm dưới, đồng thời
 * nuốt khoảng trắng đi sau "•": nuốt hết nếu có ≥ 2 trắng (1 giả + 1 thật thì
 * giữ lại đúng 1 trắng thật), nuốt 1 trắng nếu sau đó là chữ (trắng giả trong
 * từ). "•" không đi sau nguyên âm (bullet đầu dòng, dấu phân cách...) thì giữ
 * nguyên, không đụng vào.
 *
 * Cùng họ lỗi font: âm tiết đầu bị tách thành phụ âm + nguyên âm có dấu riêng
 * ("Về" → "v ề", "về"), xem [repairSplitSyllable].
 */
private val DOT_BELOW: Map<Char, Char> = mapOf(
    'a' to 'ạ', 'ă' to 'ặ', 'â' to 'ậ',
    'e' to 'ẹ', 'ê' to 'ệ',
    'i' to 'ị',
    'o' to 'ọ', 'ô' to 'ộ', 'ơ' to 'ợ',
    'u' to 'ụ', 'ư' to 'ự',
    'y' to 'ỵ',
    'A' to 'Ạ', 'Ă' to 'Ặ', 'Â' to 'Ậ',
    'E' to 'Ẹ', 'Ê' to 'Ệ',
    'I' to 'Ị',
    'O' to 'Ọ', 'Ô' to 'Ộ', 'Ơ' to 'Ợ',
    'U' to 'Ụ', 'Ư' to 'Ự',
    'Y' to 'Ỵ',
)

/** "•" đi sau nguyên âm nào thì là dấu chấm dưới bị trích rời, sửa lại. */
private val DOT_BELOW_REGEX = Regex("([aăâeêioôơuưyAĂÂEÊIOÔƠUƯY])•( *)")

fun repairDotBelow(text: String): String {
    if (!text.contains('•')) return text
    return DOT_BELOW_REGEX.replace(text) { m ->
        val dotted = DOT_BELOW[m.groupValues[1][0]] ?: return@replace m.value
        // Sau "•" có ≥ 2 trắng = 1 trắng giả + 1 trắng thật giữa 2 từ → giữ 1.
        // Có 0–1 trắng = trắng giả trong từ (vd "Hiê• u") hoặc cuối dòng → bỏ.
        dotted.toString() + if (m.groupValues[2].length >= 2) " " else ""
    }
}

/**
 * Gộp âm tiết bị font tách ra: "v ề" → "về" (Nghị quyết 04/2025: "Điều 2. v ề
 * các tình tiết..." — font tách "Về" thành "v" + "ề" kèm trắng giả).
 * Chỉ gộp khi phụ âm đứng một mình (đầu text hoặc sau trắng) rồi tới nguyên âm
 * có dấu — trong tiếng Việt chuẩn, phụ âm đơn không bao giờ đứng một mình
 * thành từ nên không gộp nhầm từ thật.
 */
private val SPLIT_SYLLABLE_REGEX =
    Regex("""(?<!\S)([bcdfghjklmnpqrstvwxzđBCDFGHJKLMNPQRSTVWXZĐ]) ([àáảãạăắằẳẵặâấầẩẫậèéẻẽẹêếềểễệìíỉĩịòóỏõọôốồổỗộơớờởỡợùúủũụưứừửữựỳýỷỹỵ])""")

fun repairSplitSyllable(text: String): String {
    return SPLIT_SYLLABLE_REGEX.replace(text, "$1$2")
}

/** Dọn text đã trích: sửa "•" + gộp âm tiết bị tách ("v ề" → "về"). */
fun cleanExtractedText(text: String): String = repairSplitSyllable(repairDotBelow(text))

/**
 * Viết hoa chữ cái đầu của tiêu đề ("về các tình tiết..." → "Về các tình tiết...").
 * Font một số file PDF mã hóa chữ "Về" thành "v ề" viết thường nên tiêu đề
 * Điều hiện sai chính tả — app tự sửa lúc parse và lúc hiển thị (luật đã
 * import trước vẫn sạch mà không cần import lại). Chỉ sửa chữ cái đầu tiên,
 * phần còn lại của tiêu đề giữ nguyên.
 */
fun capitalizeTitle(title: String): String {
    val idx = title.indexOfFirst { it.isLetter() }
    if (idx < 0) return title
    val c = title[idx]
    if (!c.isLowerCase()) return title
    return title.substring(0, idx) + c.uppercaseChar() + title.substring(idx + 1)
}

// ---------------------------------------------------------------------------
// Kiểm tra chất lượng text layer — phát hiện file có lớp chữ nhưng là OCR rác
// ---------------------------------------------------------------------------

/** Ký tự lạ không có trong văn bản tiếng Việt bình thường. */
private const val WEIRD_CHARS = "{}|€^<>\\~@$%#*_+="

/** true nếu từ chứa chữ kề số ("c6n", "t0") hoặc ký tự lạ ("{", "|", "€"). */
private fun isSuspiciousWord(word: String): Boolean {
    if (word.any { it in WEIRD_CHARS }) return true
    var prev: Char? = null
    for (c in word) {
        val p = prev
        if (p != null) {
            if ((p.isLetter() && c.isDigit()) || (p.isDigit() && c.isLetter())) return true
        }
        prev = c
    }
    return false
}

/**
 * true khi text layer có vẻ là OCR rác của máy scan (vd máy scan Canon tự
 * nhận dạng rồi nhúng text sai vào PDF) — app KHÔNG được tin layer này mà
 * phải OCR lại bằng Tesseract.
 *
 * Đã đo trên file thật (02/12/2026): layer rác 4313/C09-P6: 28,0% từ nghi;
 * layer sạch NQ 04/2025: 0,2%; Tesseract `vie`: 0,5%. Ngưỡng 10% (và ít
 * nhất 50 từ) tách rõ 2 nhóm. Giữ giống hệt bản Windows (extract.rs).
 */
fun isGarbageTextLayer(text: String): Boolean {
    val words = cleanExtractedText(text).split(Regex("\\s+")).filter { it.isNotEmpty() }
    if (words.size < 50) return false
    val suspicious = words.count { isSuspiciousWord(it) }
    return suspicious.toDouble() / words.size > 0.10
}
