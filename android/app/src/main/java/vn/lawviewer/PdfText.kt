package vn.lawviewer

import android.content.Context
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.outline.PDOutlineNode
import com.tom_roush.pdfbox.text.PDFTextStripper
import java.io.File

/** Một trang PDF đã trích text (pageIndex 0-based). */
data class PdfPageText(val pageIndex: Int, val text: String)

/** Kết quả trích text PDF, để LawRepository quyết định có cần OCR không. */
sealed class PdfExtractResult {
    /** Trích được text (có thể ít — caller kiểm tra charCount). */
    data class Text(val pages: List<PdfPageText>, val pageCount: Int) : PdfExtractResult() {
        val fullText: String get() = pages.joinToString("\n") { it.text }
        val letterCount: Int get() = fullText.count { it.isLetterOrDigit() }
    }

    /** File không mở được / không phải PDF hợp lệ. */
    data class Error(val message: String) : PdfExtractResult()
}

interface PdfTextExtractor {
    fun extract(file: File): PdfExtractResult
    fun pageCount(file: File): Int
    /**
     * Đề mục có sẵn trong PDF (bookmark/outline), nếu file có. Best-effort:
     * bookmark thường là "Điều 1. ..." nên parse được bằng OutlineParser; bookmark
     * nào không parse được thì giữ nguyên tiêu đề ở level 4. Trả rỗng nếu file
     * không có outline — caller fallback sang parseOutline(fullText).
     */
    fun bookmarkOutline(file: File): List<LawNode>
}

/**
 * Trích text PDF bằng PdfBox-Android (com.tom-roush:pdfbox-android:2.0.27.0,
 * Apache-2.0, Java thuần, không kèm .so OCR nên gọn hơn ML Kit rất nhiều).
 *
 * KHÔNG dùng android.graphics.pdf.PdfRenderer để trích text: PdfRenderer chỉ
 * render trang thành bitmap, không có API lấy text layer — bản TuVanBan-Android
 * cũ phải OCR cả trang chỉ để lấy vài dòng metadata, vừa chậm vừa sai dấu.
 * PdfRenderer chỉ còn dùng ở engine OCR (PlayServicesOcrEngine.kt) để render
 * trang scan thành bitmap cho ML Kit, đúng vai trò của nó.
 *
 * Lưu ý: PDF scan (không có text layer) sẽ trích được ~0 chữ — đó KHÔNG phải lỗi,
 * LawRepository sẽ báo "file scan, cần bật OCR" thay vì trả text rỗng lặng lẽ.
 */
class PdfBoxTextExtractor(private val context: Context) : PdfTextExtractor {

    init {
        // Bắt buộc gọi 1 lần trước khi dùng PDFBox trên Android.
        PDFBoxResourceLoader.init(context.applicationContext)
    }

    override fun pageCount(file: File): Int {
        return try {
            PDDocument.load(file).use { it.numberOfPages }
        } catch (e: Exception) {
            0
        }
    }

    override fun extract(file: File): PdfExtractResult {
        return try {
            PDDocument.load(file).use { doc ->
                val pages = mutableListOf<PdfPageText>()
                val stripper = PDFTextStripper().apply {
                    sortByPosition = true
                    lineSeparator = "\n"
                }
                for (i in 0 until doc.numberOfPages) {
                    // PDFTextStripper dùng số trang 1-based.
                    stripper.startPage = i + 1
                    stripper.endPage = i + 1
                    val t = try {
                        // Sửa dấu chấm dưới bị trích thành "•" rời (xem TextClean.kt):
                        // "Hiệ• u lự• c" → "Hiệu lực". Làm ngay lúc trích để text
                        // lưu vào máy + cây đề mục đều sạch ngay từ đầu.
                        repairDotBelow(stripper.getText(doc))
                    } catch (e: Exception) {
                        ""
                    }
                    pages.add(PdfPageText(i, t))
                }
                PdfExtractResult.Text(pages, doc.numberOfPages)
            }
        } catch (e: Exception) {
            PdfExtractResult.Error(e.message ?: "Không mở được file PDF.")
        }
    }

    override fun bookmarkOutline(file: File): List<LawNode> {
        return try {
            PDDocument.load(file).use { doc ->
                val outline = doc.documentCatalog.documentOutline ?: return emptyList()
                val nodes = mutableListOf<LawNode>()
                // PDOutlineItem kế thừa PDOutlineNode; duyệt đệ quy từ root outline.
                fun walk(node: PDOutlineNode) {
                    var child = node.firstChild
                    while (child != null) {
                        val title = child.title?.trim().orEmpty()
                        if (title.isNotEmpty()) {
                            val parsed = OutlineParser.parseOutline(title)
                            if (parsed.isNotEmpty()) {
                                nodes.add(parsed.first())
                            } else {
                                // Bookmark không theo mẫu Phần/Chương/Điều — giữ tiêu đề,
                                // coi như nút Điều để viewer vẫn nhảy tới được (pageIndex
                                // để -1 vì PdfBox-Android không expose page index của
                                // outline một cách ổn định).
                                nodes.add(LawNode(level = 4, number = "", title = title, lineNo = nodes.size))
                            }
                        }
                        walk(child)
                        child = child.nextSibling
                    }
                }
                walk(outline)
                nodes
            }
        } catch (e: Exception) {
            emptyList()
        }
    }
}
