package vn.lawviewer

import java.security.SecureRandom
import java.text.Normalizer
import java.time.Instant
import java.time.LocalDate
import java.time.format.DateTimeFormatter

// Model tối giản cho Law Viewer — chỉ xem luật, không quản lý văn bản hành chính
// như Tủ văn bản, nên không có loại/lĩnh vực/người ký/quan hệ/thùng rác.
// Tái dùng foldVi / ngày tháng từ Model.kt của TuVanBan-Android (giữ nguyên logic).

data class LawDoc(
    val id: String = "",
    val code: String = "", // vd: 100/2015/QH13, 01/VBHN-VPQH
    val title: String = "", // vd: Bộ luật Hình sự
    val issuer: String = "",
    val date: String = "", // ISO yyyy-MM-dd hoặc rỗng
    val fileName: String? = null,
    val fileType: String? = null, // application/pdf | ...wordprocessingml...
    val hasFile: Boolean = false,
    val pageCount: Int = 0,
    /** true khi file là scan (trích text được quá ít chữ) — cần bật OCR mới đọc được. */
    val needsOcr: Boolean = false,
    val updatedAt: String = "",
)

fun nowIso(): String = Instant.now().toString()

private val rng = SecureRandom()

fun newId(prefix: String): String =
    "${prefix}_${System.currentTimeMillis()}_${Integer.toHexString(rng.nextInt()).padStart(8, '0')}"

private val VN_DATE_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("dd/MM/yyyy")

fun isoToVn(iso: String): String {
    if (iso.isEmpty()) return ""
    return try {
        LocalDate.parse(iso).format(VN_DATE_FMT)
    } catch (e: Exception) {
        ""
    }
}

fun formatDate(iso: String): String = if (iso.isEmpty()) "---" else isoToVn(iso).ifEmpty { "---" }

/** "" nếu rỗng, ISO nếu hợp lệ, null nếu sai định dạng / ngày không tồn tại. */
fun vnToIso(s: String): String? {
    val t = s.trim()
    if (t.isEmpty()) return ""
    val p = t.split("/")
    if (p.size != 3 || p[2].length != 4) return null
    val d = p[0].toIntOrNull() ?: return null
    val m = p[1].toIntOrNull() ?: return null
    val y = p[2].toIntOrNull() ?: return null
    return try {
        LocalDate.of(y, m, d).toString()
    } catch (e: Exception) {
        null
    }
}

/** Chuẩn hóa tiếng Việt không dấu, chữ thường để tìm kiếm linh hoạt. */
fun foldVi(s: String): String {
    if (s.isEmpty()) return ""
    val nfd = Normalizer.normalize(s, Normalizer.Form.NFD)
    val sb = StringBuilder(nfd.length)
    for (c in nfd) {
        when {
            Character.getType(c) == Character.NON_SPACING_MARK.toInt() -> {}
            c == 'đ' || c == 'Đ' -> sb.append('d')
            else -> sb.append(c.lowercaseChar())
        }
    }
    return sb.toString()
}

fun haystack(doc: LawDoc): String =
    foldVi(listOf(doc.title, doc.code, doc.issuer).filter { it.isNotEmpty() }.joinToString(" "))

fun guessMime(name: String): String {
    val ext = name.substringAfterLast('.', "").lowercase()
    return when (ext) {
        "pdf" -> "application/pdf"
        "docx" -> "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
        "txt" -> "text/plain"
        else -> "application/octet-stream"
    }
}
