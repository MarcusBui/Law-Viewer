package vn.lawviewer

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.paging.Pager
import androidx.paging.PagingConfig
import androidx.paging.PagingData
import androidx.paging.map
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.io.File
import java.security.MessageDigest

/** Kết quả import một file luật. */
sealed class ImportResult {
    /** Import xong, đã parse + cache đề mục. */
    data class Done(val doc: LawDoc, val nodeCount: Int) : ImportResult()

    /**
     * File scan: trích text được quá ít chữ (dưới ngưỡng) nên chưa có đề mục.
     * App PHẢI báo rõ cho user "file scan, cần bật OCR" (xem OcrEngine.kt),
     * không được lặng lẽ lưu luật rỗng. User bật OCR xong thì gọi
     * [LawRepository.importScannedPdf] để OCR từng trang rồi parse lại.
     *
     * [badLayer] = true khi file CÓ text layer nhưng là OCR rác của máy scan
     * (vd máy scan Canon tự nhận dạng sai, 28% từ nghi — xem TextClean.kt):
     * app cũng hỏi OCR lại bằng Tesseract thay vì tin layer rác đó.
     */
    data class ScanDetected(val doc: LawDoc, val pageCount: Int, val badLayer: Boolean = false) : ImportResult()
    data class Failed(val message: String) : ImportResult()
}

/** Ngưỡng chữ để coi là "có text": dưới ngưỡng này thì coi file là scan. */
const val MIN_LETTERS_FOR_TEXT = 20

/**
 * Kho dữ liệu Law Viewer: Room + file đính kèm trong files/ (tái dùng cách làm
 * của Store.kt TuVanBan-Android, bỏ phần sao lưu JSON/ZIP và license).
 *
 * Luồng import (trích text TRƯỚC, OCR chỉ khi cần — pipeline học từ PB434):
 * 1. Copy file vào files/<id>.<ext>, tính SHA-256 để chống trùng.
 * 2. PDF → PdfBox trích text theo trang; DOCX → DocxText (giữ Heading).
 * 3. Nếu đủ chữ: parse đề mục (bookmark PDF trước, rồi Heading DOCX, rồi regex
 *    trên toàn văn), lưu text trích vào files/<id>.txt + nodes vào Room, xong.
 * 4. Nếu quá ít chữ (PDF scan): lưu doc với needsOcr=true, trả ScanDetected.
 *    OCR không chạy ngầm ở đây — user phải bật module OCR rồi gọi importScannedPdf.
 */
class LawRepository(private val context: Context, private val db: LawDatabase) {
    private val dao get() = db.lawDao()
    private val filesDir = File(context.filesDir, "files").apply { mkdirs() }
    private val pdfExtractor: PdfTextExtractor = PdfBoxTextExtractor(context)

    fun pagedLaws(kw: String, sortByTitle: Boolean): Flow<PagingData<LawDoc>> {
        val folded = foldVi(kw.trim())
        return Pager(
            config = PagingConfig(pageSize = 50, prefetchDistance = 10, enablePlaceholders = false),
            pagingSourceFactory = {
                if (sortByTitle) dao.pagingTitleAsc(folded) else dao.pagingUpdatedDesc(folded)
            },
        ).flow.map { pagingData -> pagingData.map { it.toDoc() } }
    }

    fun lawFlow(id: String): Flow<LawDoc?> = dao.lawFlow(id).map { it?.toDoc() }
    suspend fun getLaw(id: String): LawDoc? = dao.getLaw(id)?.toDoc()
    fun lawCountFlow(): Flow<Int> = dao.lawCountFlow()
    suspend fun getNodes(docId: String): List<LawNode> =
        dao.getNodes(docId).map { it.toNode().cleaned() }
    fun nodesFlow(docId: String): Flow<List<LawNode>> =
        dao.nodesFlow(docId).map { list -> list.map { it.toNode().cleaned() } }
    suspend fun searchNodes(docId: String, query: String): List<LawNode> =
        dao.searchNodes(docId, foldVi(query.trim())).map { it.toNode().cleaned() }

    /** Text đã trích, lưu cạnh file gốc — viewer đọc file này, không parse lại. */
    fun extractedTextFile(id: String): File = File(filesDir, "txt_${safe(id)}.txt")
    fun attachmentFile(id: String, fileName: String): File =
        File(filesDir, "${safe(id)}.${extOf(fileName)}")

    fun readExtractedText(id: String): String {
        val f = extractedTextFile(id)
        // Luật đã import trước bản sửa lỗi trích text (vd Nghị quyết 04.2025)
        // vẫn còn text bẩn trong máy — sửa lúc đọc để hiển thị sạch mà không
        // cần import lại file. Luật import mới đã sạch ngay lúc trích (PdfText.kt).
        return if (f.exists()) cleanExtractedText(f.readText()) else ""
    }

    private fun safe(s: String) = s.map { if (it.isLetterOrDigit() && it.code < 128 || it == '_' || it == '-') it else '_' }.joinToString("")
    private fun extOf(name: String): String =
        name.substringAfterLast('.', "").lowercase().takeIf { it.isNotEmpty() && it.length <= 10 && it.all { c -> c.isLetterOrDigit() } } ?: "bin"

    private fun sha256(b: ByteArray) =
        MessageDigest.getInstance("SHA-256").digest(b).joinToString("") { "%02x".format(it) }

    fun displayNameOf(uri: Uri): String? {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) return c.getString(0)
        }
        return uri.lastPathSegment?.substringAfterLast('/')
    }

    /** Tìm luật đã import theo tên file — mở file từ ngoài mà đã có thì mở thẳng, không import trùng. */
    suspend fun findByFileName(name: String): LawDoc? = withContext(Dispatchers.IO) {
        dao.findByFileName(name)?.toDoc()
    }

    suspend fun importLaw(uri: Uri): ImportResult = withContext(Dispatchers.IO) {
        try {
            val name = displayNameOf(uri) ?: "luat"
            val ext = name.substringAfterLast('.', "").lowercase()
            if (ext != "pdf" && ext != "docx" && ext != "txt") {
                return@withContext ImportResult.Failed("Chỉ hỗ trợ PDF, DOCX, TXT (nhận được .$ext).")
            }
            val id = newId("law")
            val file = attachmentFile(id, name)
            context.contentResolver.openInputStream(uri)?.use { input ->
                file.outputStream().use { input.copyTo(it) }
            } ?: return@withContext ImportResult.Failed("Không đọc được file đã chọn.")
            // Chống trùng bằng SHA-256 (học từ PB434/Tủ văn bản).
            // TODO v1.1: thêm cột hash vào bảng laws rồi so trùng thật ở đây;
            // khung v1.0 tính hash để sẵn, chưa chặn trùng.
            @Suppress("UNUSED_VARIABLE")
            val hash = sha256(file.readBytes())
            val doc = LawDoc(
                id = id,
                fileName = name,
                fileType = guessMime(name),
                hasFile = true,
                updatedAt = nowIso(),
            )
            when (ext) {
                "pdf" -> importPdf(doc, file)
                "docx" -> importDocx(doc, file)
                else -> importTxt(doc, file)
            }
        } catch (e: Exception) {
            ImportResult.Failed(e.message ?: "Import thất bại.")
        }
    }

    private suspend fun importPdf(doc: LawDoc, file: File): ImportResult {
        return when (val res = pdfExtractor.extract(file)) {
            is PdfExtractResult.Error -> ImportResult.Failed(res.message)
            is PdfExtractResult.Text -> {
                if (res.letterCount < MIN_LETTERS_FOR_TEXT) {
                    // File scan — KHÔNG bịa đề mục từ text rỗng.
                    val scanDoc = doc.copy(pageCount = res.pageCount, needsOcr = true)
                    dao.upsertLaw(scanDoc.toEntity())
                    ImportResult.ScanDetected(scanDoc, res.pageCount)
                } else if (isGarbageTextLayer(res.fullText)) {
                    // Text layer rác (máy scan tự OCR sai) — đủ chữ nhưng
                    // toàn ký tự lạ, tin layer này thì đề mục + nội dung sai
                    // hết. Hỏi user OCR lại bằng Tesseract thay vì lưu text rác.
                    val scanDoc = doc.copy(pageCount = res.pageCount, needsOcr = true)
                    dao.upsertLaw(scanDoc.toEntity())
                    ImportResult.ScanDetected(scanDoc, res.pageCount, badLayer = true)
                } else {
                    val fullText = res.fullText
                    extractedTextFile(doc.id).writeText(fullText)
                    // Đề mục lấy từ regex trên toàn văn (có lineNo đúng để cắt thân
                    // Điều). Bookmark PDF chỉ dùng để xác nhận thứ tự/tồn tại:
                    // nút bookmark nào không map được về 1 dòng trong text thì bỏ,
                    // vì lineNo = 0 của nó sẽ làm viewer cắt thân Điều sai.
                    val regexNodes = OutlineParser.parseOutline(fullText)
                    val bookmarked = pdfExtractor.bookmarkOutline(file)
                    var nodes = if (bookmarked.isNotEmpty()) {
                        bookmarked.mapNotNull { b ->
                            regexNodes.firstOrNull {
                                it.level == b.level && it.number == b.number &&
                                    foldVi(it.title) == foldVi(b.title)
                            } ?: regexNodes.firstOrNull { it.level == b.level && it.number == b.number }
                        }.ifEmpty { regexNodes }
                    } else {
                        regexNodes
                    }
                    // Bookmark không có nút "Mở đầu" — giữ lại nút mở đầu
                    // từ regex để viewer vẫn hiện quốc hiệu, tiêu ngữ.
                    val preamble = regexNodes.firstOrNull { it.level == 0 }
                    if (preamble != null && nodes.none { it.level == 0 }) {
                        nodes = listOf(preamble) + nodes
                    }
                    val saved = doc.copy(pageCount = res.pageCount, needsOcr = false)
                    dao.upsertLaw(saved.toEntity())
                    dao.replaceNodes(doc.id, nodes.mapIndexed { idx, n -> n.toEntity(doc.id, idx) })
                    ImportResult.Done(saved, nodes.size)
                }
            }
        }
    }

    private suspend fun importDocx(doc: LawDoc, file: File): ImportResult {
        val paras = DocxText.paragraphs(file)
        val fullText = paras.joinToString("\n") { it.text }
        if (fullText.count { it.isLetterOrDigit() } < MIN_LETTERS_FOR_TEXT) {
            return ImportResult.Failed("Không đọc được nội dung từ file DOCX (file trống).")
        }
        extractedTextFile(doc.id).writeText(fullText)
        val fromHeadings = DocxText.outlineFromHeadings(paras)
        val nodes = if (fromHeadings.isNotEmpty()) fromHeadings else OutlineParser.parseOutline(fullText)
        dao.upsertLaw(doc.toEntity())
        dao.replaceNodes(doc.id, nodes.mapIndexed { idx, n -> n.toEntity(doc.id, idx) })
        return ImportResult.Done(doc, nodes.size)
    }

    private suspend fun importTxt(doc: LawDoc, file: File): ImportResult {
        val fullText = file.readText()
        if (fullText.count { it.isLetterOrDigit() } < MIN_LETTERS_FOR_TEXT) {
            return ImportResult.Failed("File TXT trống.")
        }
        extractedTextFile(doc.id).writeText(fullText)
        val nodes = OutlineParser.parseOutline(fullText)
        dao.upsertLaw(doc.toEntity())
        dao.replaceNodes(doc.id, nodes.mapIndexed { idx, n -> n.toEntity(doc.id, idx) })
        return ImportResult.Done(doc, nodes.size)
    }

    /**
     * OCR file scan đã import trước đó (ScanDetected): OCR từng trang bằng engine
     * đã có (PlayServicesOcrEngine), gộp text, parse đề mục rồi cập nhật lại doc/nodes.
     * Chỉ gọi khi OcrEngines.load().isAvailable == true; nếu chưa thì throw
     * OcrNotAvailableException để UI hỏi user bật module OCR.
     * TODO: với luật scan dài, OCR theo trang đang xem (lazy) thay vì OCR hết
     * ở đây — khung v1.0 OCR hết các trang lúc user bấm "Bật OCR và đọc".
     */
    suspend fun importScannedPdf(docId: String, engine: OcrEngine): ImportResult =
        withContext(Dispatchers.IO) {
            if (!engine.isAvailable) throw OcrNotAvailableException()
            val doc = dao.getLaw(docId)?.toDoc()
                ?: return@withContext ImportResult.Failed("Không tìm thấy luật.")
            val file = attachmentFile(docId, doc.fileName ?: "luat.pdf")
            if (!file.exists()) return@withContext ImportResult.Failed("Không tìm thấy file gốc.")
            val pageCount = pdfExtractor.pageCount(file)
            val sb = StringBuilder()
            for (i in 0 until pageCount) {
                sb.append(engine.ocrPage(file, i)).append('\n')
            }
            val fullText = sb.toString()
            if (fullText.count { it.isLetterOrDigit() } < MIN_LETTERS_FOR_TEXT) {
                return@withContext ImportResult.Failed("OCR xong vẫn không đọc được chữ (ảnh quá mờ).")
            }
            extractedTextFile(docId).writeText(fullText)
            val nodes = OutlineParser.parseOutline(fullText)
            val updated = doc.copy(pageCount = pageCount, needsOcr = false, updatedAt = nowIso())
            dao.upsertLaw(updated.toEntity())
            dao.replaceNodes(docId, nodes.mapIndexed { idx, n -> n.toEntity(docId, idx) })
            ImportResult.Done(updated, nodes.size)
        }

    /** File gốc của luật (để render trang / OCR). null nếu file đã mất. */
    fun attachmentFileFor(doc: LawDoc): File? {
        val f = attachmentFile(doc.id, doc.fileName ?: return null)
        return if (f.exists()) f else null
    }

    /**
     * Tìm trang PDF chứa Điều đang chọn (để "Hỏi Gemini" render đúng trang).
     * Tìm theo tiêu đề Điều trong text từng trang (PdfBox). Trả 0 nếu không tìm
     * thấy (file scan chưa có text / DOCX không có khái niệm trang).
     */
    suspend fun findPageForSection(doc: LawDoc, sectionIndex: Int): Int =
        withContext(Dispatchers.IO) {
            if (doc.fileType != "application/pdf") return@withContext 0
            val file = attachmentFileFor(doc) ?: return@withContext 0
            val nodes = dao.getNodes(doc.id).map { it.toNode() }
            val node = nodes.getOrNull(sectionIndex) ?: return@withContext 0
            // Phần mở đầu nằm ở trang đầu tiên.
            if (node.level == 0) return@withContext 0
            val needle = foldVi(node.displayTitle)
            if (needle.isEmpty()) return@withContext 0
            val res = pdfExtractor.extract(file)
            if (res !is PdfExtractResult.Text) return@withContext 0
            for (page in res.pages) {
                if (foldVi(page.text).contains(needle)) return@withContext page.pageIndex
            }
            // Tiêu đề có thể bị ngắt dòng trong text trang — thử tìm theo "Điều <số>".
            val numNeedle = foldVi("dieu ${node.number}")
            for (page in res.pages) {
                if (foldVi(page.text).contains(numNeedle)) return@withContext page.pageIndex
            }
            0
        }

    /**
     * Áp text Gemini trả về vào luật: thay đoạn text của Điều đang chọn
     * (hoặc toàn bộ text nếu luật chưa có đề mục nào, vd file scan), parse lại
     * đề mục, trả cây mới. CHỈ thay text trong bộ nhớ/file text đã trích —
     * KHÔNG sửa file PDF/DOCX gốc. Caller (ViewModel) quyết định có gọi hàm này
     * không — tức là chỉ ghi khi user đã xem preview và bấm Lưu.
     */
    suspend fun applyPastedPageText(docId: String, sectionIndex: Int, pastedText: String): List<LawNode> =
        withContext(Dispatchers.IO) {
            val clean = pastedText.trim()
            require(clean.isNotEmpty()) { "Text paste vào đang trống." }
            val doc = dao.getLaw(docId)?.toDoc()
                ?: error("Không tìm thấy luật.")
            val nodes = dao.getNodes(docId).map { it.toNode() }
            val lines = readExtractedText(docId).lines().toMutableList()
            if (nodes.isEmpty()) {
                // Luật scan chưa có đề mục: text paste được thêm vào cuối text đã có
                // (thường là rỗng), rồi parse toàn bộ.
                val merged = if (lines.joinToString("\n").isBlank()) clean
                else lines.joinToString("\n").trimEnd() + "\n" + clean
                extractedTextFile(docId).writeText(merged)
            } else {
                val idx = sectionIndex.coerceIn(0, nodes.size - 1)
                val start = nodes[idx].lineNo.coerceIn(0, lines.size)
                val end = nodes.getOrNull(idx + 1)?.lineNo?.coerceIn(start, lines.size) ?: lines.size
                val newLines = lines.subList(0, start) + clean.lines() + lines.subList(end, lines.size)
                extractedTextFile(docId).writeText(newLines.joinToString("\n"))
            }
            val fullText = readExtractedText(docId)
            val newNodes = OutlineParser.parseOutline(fullText)
            dao.replaceNodes(docId, newNodes.mapIndexed { i, n -> n.toEntity(docId, i) })
            dao.upsertLaw(doc.copy(updatedAt = nowIso()).toEntity())
            newNodes
        }

    suspend fun deleteLaw(id: String) {
        val doc = dao.getLaw(id)
        dao.deleteNodes(id)
        dao.deleteLaw(id)
        doc?.fileName?.let { attachmentFile(id, it).delete() }
        extractedTextFile(id).delete()
    }
}
