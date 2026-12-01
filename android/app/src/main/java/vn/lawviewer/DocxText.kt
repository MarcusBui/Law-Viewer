package vn.lawviewer

import java.io.File
import java.util.zip.ZipFile

/**
 * Một đoạn trong file DOCX, kèm style của nó.
 * style: "Heading1" | "Heading2" | "Heading3" | null (đoạn thường).
 * Giữ cách nhẹ của TuVanBan-Android (ZipFile + word/document.xml, 0 dependency,
 * KHÔNG Apache POI) nhưng KHÔNG dẹt thành text phẳng: style được giữ lại để
 * OutlineParser / LawRepository dựng cây đề mục từ Heading trước, regex chỉ
 * làm fallback khi file không có style.
 */
data class DocxParagraph(val text: String, val style: String? = null)

/** Đọc DOCX: trả từng đoạn kèm w:pStyle. File .doc cũ (không phải zip) không hỗ trợ. */
object DocxText {
    fun paragraphs(file: File): List<DocxParagraph> {
        val xml = ZipFile(file).use { z ->
            val e = z.getEntry("word/document.xml")
                ?: error("Không thấy nội dung trong file DOCX (file .doc cũ chưa hỗ trợ).")
            z.getInputStream(e).use { String(it.readBytes(), Charsets.UTF_8) }
        }
        val out = mutableListOf<DocxParagraph>()
        val cur = StringBuilder()
        var curStyle: String? = null
        var inParagraph = false
        var inPPr = false
        var skip = false // đang trong w:instrText (field code, không phải nội dung)
        var i = 0
        while (i < xml.length) {
            val c = xml[i]
            if (c == '<') {
                val end = xml.indexOf('>', i)
                if (end < 0) break
                val tag = xml.substring(i + 1, end)
                i = end + 1
                val closing = tag.startsWith("/")
                val name = tag.trimStart('/').split(' ', '/', '\t', '\n', '\r').firstOrNull() ?: ""
                when {
                    name == "w:p" && !closing -> {
                        inParagraph = true
                        cur.clear()
                        curStyle = null
                    }
                    name == "w:p" && closing -> {
                        if (inParagraph) {
                            val t = cur.toString().trim()
                            if (t.isNotEmpty()) out.add(DocxParagraph(t, curStyle))
                        }
                        inParagraph = false
                        inPPr = false
                    }
                    name == "w:pPr" -> inPPr = !closing
                    // <w:pStyle w:val="Heading1"/> nằm trong w:pPr của đoạn đó.
                    name == "w:pStyle" && !closing && inPPr -> {
                        val v = Regex("""w:val="([^"]+)"""").find(tag)?.groupValues?.getOrNull(1)
                        if (v != null && v.startsWith("Heading")) curStyle = v
                    }
                    name == "w:instrText" -> skip = !closing
                    name == "w:tab" && !closing -> cur.append(' ')
                    (name == "w:br" || name == "w:cr") && !closing -> cur.append('\n')
                }
            } else {
                if (!skip && inParagraph) cur.append(c)
                i++
            }
        }
        return out
    }

    /** Text phẳng (nối các đoạn bằng \n) — dùng khi chỉ cần toàn văn để tìm kiếm. */
    fun text(file: File): String =
        paragraphs(file).joinToString("\n") { it.text }
            .replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"")
            .replace("&apos;", "'").replace("&amp;", "&")

    /**
     * Dựng đề mục từ Heading trước, regex sau: Heading1 → Phần/Chương (tùy nội dung),
     * Heading2 → Chương/Mục, Heading3 → Điều. Trả danh sách nút đã gán lineNo theo
     * thứ tự đoạn (lineNo ở đây là chỉ số đoạn, LawRepository map lại khi lưu).
     * Nếu file không có Heading nào thì trả rỗng để caller fallback sang regex.
     */
    fun outlineFromHeadings(paras: List<DocxParagraph>): List<LawNode> {
        val nodes = mutableListOf<LawNode>()
        for ((idx, p) in paras.withIndex()) {
            val level = when (p.style) {
                "Heading1" -> 2 // thường là Chương; Phần hiếm khi là Heading1
                "Heading2" -> 3
                "Heading3" -> 4
                else -> continue
            }
            // Thử parse "Chương I. ..." / "Điều 1. ..." trong chính text của Heading.
            val single = OutlineParser.parseOutline(p.text)
            if (single.isNotEmpty()) {
                val n = single.first()
                nodes.add(n.copy(lineNo = idx))
            } else {
                nodes.add(LawNode(level = level, number = "", title = p.text, lineNo = idx))
            }
        }
        return nodes
    }
}
