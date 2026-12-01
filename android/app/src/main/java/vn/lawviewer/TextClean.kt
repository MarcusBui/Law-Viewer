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
