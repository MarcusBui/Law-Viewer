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

// ---------------------------------------------------------------------------
// Nối dòng + căn đều thân văn bản (góp ý user 02/12/2026)
// ---------------------------------------------------------------------------

/** Một đoạn văn đã nối dòng, sẵn để hiển thị. */
data class BodyParagraph(
    val text: String,
    /** Căn giữa (khối mở đầu: quốc hiệu, tiêu ngữ, tên văn bản...). */
    val center: Boolean = false,
    /** In đậm (khối mở đầu). Thân văn bản không đậm. */
    val bold: Boolean = false,
)

private val KHOAN_START_REGEX = Regex("""^\d+\.\s""")
private val DIEM_START_REGEX = Regex("""^[a-z]\)\s""")
/** Dòng kết thúc câu/đoạn: hết câu ".", hết mệnh đề ";", hết ý ":"... */
private val SENTENCE_END_REGEX = Regex("""[.!?;:…]["”')\]]?\s*$""")

fun isKhoanStart(line: String): Boolean = KHOAN_START_REGEX.containsMatchIn(line)
fun isDiemStart(line: String): Boolean = DIEM_START_REGEX.containsMatchIn(line)
private fun endsSentence(s: String): Boolean = SENTENCE_END_REGEX.containsMatchIn(s)

/**
 * Nối các dòng PDF thành đoạn văn để hiển thị căn đều 2 bên.
 *
 * Vấn đề (thấy ở Nghị quyết 04/2025, 02/12/2026): mỗi dòng PDF là 1 đoạn
 * riêng nên TextAlign.Justify không có tác dụng — dòng cuối của mỗi đoạn
 * không được kéo giãn, mép phải lởm chởm dòng ngắn dòng dài. Chỉ khi nối
 * các dòng giữa câu lại thành 1 đoạn thì viewer mới ngắt dòng theo chiều
 * rộng màn hình và kéo giãn các dòng chưa hết câu cho đều nhau (dòng hết
 * câu với "." thì được xuống dòng ngắn, đúng như user mô tả).
 *
 * Quy tắc nối: dòng mới là Khoản ("1.") / Điểm ("a)") thì bắt đầu đoạn mới;
 * dòng trước kết thúc câu (".", ";", ":", "!", "?", "…") thì đoạn mới;
 * dòng trống thì ngắt đoạn. Dòng bị ngắt bằng "-" ở cuối (vd "2024-"
 * + "2025") thì nối liền không thêm trắng, còn lại nối bằng 1 trắng.
 * Giữ giống hệt bản Windows (outline.rs).
 */
fun reflowBodyLines(lines: List<String>): List<String> {
    val paras = mutableListOf<String>()
    var cur = ""
    fun flush() {
        if (cur.isNotBlank()) paras.add(cur.trim())
        cur = ""
    }
    for (raw in lines) {
        val line = raw.trim()
        if (line.isEmpty()) {
            flush()
            continue
        }
        val startsNew = isKhoanStart(line) || isDiemStart(line)
        if (cur.isNotBlank() && (startsNew || endsSentence(cur))) flush()
        cur = when {
            cur.isEmpty() -> line
            cur.endsWith('-') -> cur + line
            else -> "$cur $line"
        }
    }
    flush()
    return paras
}

// ---------------------------------------------------------------------------
// Khối mở đầu: tách dòng gộp 2 cột + căn giữa như bản gốc
// ---------------------------------------------------------------------------

/** Loại văn bản in hoa ở đầu phần mở đầu ("NGHỊ QUYẾT", "THÔNG TƯ"...). */
private val DOC_TYPES = setOf(
    "nghi quyet", "nghi quyet lien tich",
    "thong tu", "thong tu lien tich",
    "quyet dinh", "chi thi", "luat", "bo luat",
    "nghi dinh", "phap lenh", "hien phap", "lenh",
)

private fun foldFlat(s: String): String =
    foldVi(s.trim()).split(Regex("\\s+")).joinToString(" ")

private fun isDocTypeLine(line: String): Boolean {
    // Khớp cả khi loại + tên văn bản chung 1 dòng ("BỘ LUẬT HÌNH SỰ"):
    // dòng bắt đầu bằng loại văn bản thì coi là dòng loại văn bản.
    val f = foldFlat(line)
    return DOC_TYPES.any { f == it || f.startsWith("$it ") }
}

private fun isCanCuLine(line: String): Boolean =
    foldVi(line.trim()).startsWith("can cu")

private fun isSoLine(line: String): Boolean =
    foldVi(line.trim()).startsWith("so:")

private fun isDateLine(line: String): Boolean =
    Regex("""^[^,]{0,40},\s*ngay\s+\d{1,2}\s+thang\s+\d{1,2}\s+nam\s+\d{4}""")
        .containsMatchIn(foldVi(line.trim()))

// Chú ý: (?i) của Java chỉ gập ASCII — phải thêm (?u) thì "cộng" mới khớp
// "CỘNG" (lỗi đã gặp ở DocParser bên Tủ văn bản). (?u) gập Unicode đầy đủ.
private val QUOC_HIEU_REGEX =
    Regex("""(?iu)CỘNG\s+HÒA\s+XÃ\s+HỘI\s+CHỦ\s+NGHĨA\s+VIỆT\s+NAM""")
private val TIEU_NGU_REGEX =
    Regex("""(?iu)Độc\s+lập\s*[-–—]\s*Tự\s+do\s*[-–—]\s*Hạnh\s+phúc""")
private val SO_DATE_REGEX =
    Regex("""(?iu)^(Số:\s*\S+)\s+((?:[^,]+),\s*ngày\s+\d{1,2}\s+tháng\s+\d{1,2}\s+năm\s+\d{4}.*)$""")

/** Tách 1 dòng tại vị trí khớp regex: [phần trước, phần khớp, phần sau]. */
private fun splitAt(line: String, regex: Regex): List<String> {
    val m = regex.find(line) ?: return listOf(line)
    val before = line.substring(0, m.range.first).trim()
    val after = line.substring(m.range.last + 1).trim()
    return listOfNotNull(before.ifEmpty { null }, m.value.trim(), after.ifEmpty { null })
}

/** Tách dòng "Số: ... <địa danh>, ngày ...": số hiệu 1 dòng, ngày 1 dòng. */
private fun splitSoDate(line: String): List<String> {
    val m = SO_DATE_REGEX.find(line) ?: return listOf(line)
    return listOf(m.groupValues[1].trim(), m.groupValues[2].trim())
}

/**
 * Tách dòng đầu văn bản bị gộp 2 cột khi trích PDF.
 *
 * Bản gốc trình bày 2 cột: trái là cơ quan ban hành, phải là quốc hiệu /
 * tiêu ngữ — nhưng text layer ghi chúng chung 1 dòng, vd "HỘI ĐỒNG THẨM
 * PHÁN CỘNG HÒA XÃ HỘI CHỦ NGHĨA VIỆT NAM". Tách tại cụm quốc hiệu, tiêu
 * ngữ (cụm cố định, khớp không dấu/hoa-thường) và tại ranh giới số hiệu /
 * ngày ban hành. Giữ giống hệt bản Windows (outline.rs).
 */
fun splitPreambleHeaderLine(line: String): List<String> {
    var parts = listOf(line)
    parts = parts.flatMap { splitAt(it, QUOC_HIEU_REGEX) }
    parts = parts.flatMap { splitAt(it, TIEU_NGU_REGEX) }
    parts = parts.flatMap { splitSoDate(it) }
    return parts.map { it.trim() }.filter { it.isNotEmpty() }
}

/**
 * Xếp lại phần mở đầu để hiển thị đúng như bản gốc (góp ý user 02/12/2026):
 * - Cơ quan ban hành, quốc hiệu, tiêu ngữ, loại + tên văn bản: mỗi dòng 1
 *   đoạn, căn giữa, in đậm (dòng "Số:" và dòng ngày thì căn giữa, không đậm).
 * - Tên văn bản (các dòng sau loại văn bản tới trước "Căn cứ"): nối thành
 *   1 đoạn, căn giữa, in đậm.
 * - Phần còn lại ("Căn cứ ..." trở đi): nối dòng + căn đều như thân Điều.
 *
 * Không nhận ra loại văn bản thì không căn giữa gì cả — chỉ nối dòng thân.
 */
fun formatPreambleBody(rawLines: List<String>): List<BodyParagraph> {
    val lines = rawLines.flatMap { splitPreambleHeaderLine(it) }
    // Dòng loại văn bản chỉ tìm trong phần trước dòng "Căn cứ" đầu tiên —
    // thân sau đó có thể nhắc "Luật số ..." nhưng không phải dòng loại.
    val canCuFirst = lines.indexOfFirst { isCanCuLine(it) }
    val searchEnd = if (canCuFirst >= 0) canCuFirst else lines.size
    val typeIdx = lines.subList(0, searchEnd).indexOfFirst { isDocTypeLine(it) }
    if (typeIdx < 0) {
        return reflowBodyLines(lines).map { BodyParagraph(it) }
    }
    val out = mutableListOf<BodyParagraph>()
    for (i in 0..typeIdx) {
        val line = lines[i]
        val plain = isSoLine(line) || isDateLine(line)
        out.add(BodyParagraph(line, center = true, bold = !plain))
    }
    val canCuIdx = lines.subList(typeIdx + 1, lines.size).indexOfFirst { isCanCuLine(it) }
        .let { if (it < 0) -1 else it + typeIdx + 1 }
    // Không có dòng "Căn cứ" thì tên văn bản chỉ lấy 1 dòng sau loại văn bản.
    val nameEnd = if (canCuIdx >= 0) canCuIdx else minOf(typeIdx + 2, lines.size)
    val nameLines = lines.subList(typeIdx + 1, nameEnd)
    if (nameLines.isNotEmpty()) {
        out.add(BodyParagraph(nameLines.joinToString(" ").trim(), center = true, bold = true))
    }
    if (nameEnd < lines.size) {
        reflowBodyLines(lines.subList(nameEnd, lines.size)).forEach {
            out.add(BodyParagraph(it))
        }
    }
    return out
}

/** Thân 1 Điều/mục thành các đoạn hiển thị: mở đầu thì xếp lại, còn lại nối dòng. */
fun formatSectionBody(body: String, isPreamble: Boolean): List<BodyParagraph> {
    val lines = body.lines()
    return if (isPreamble) formatPreambleBody(lines)
    else reflowBodyLines(lines).map { BodyParagraph(it) }
}
