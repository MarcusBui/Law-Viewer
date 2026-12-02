package vn.lawviewer

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.paging.PagingData
import androidx.paging.cachedIn
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

enum class LawScreen { Home, Viewer }

/** Chế độ đọc trong Viewer (Phase 3 UX/UI) — chỉ đổi vùng nội dung, không đổi theme app. */
enum class ReadingTheme { Light, Sepia, Dark }

data class LawSection(val node: LawNode, val body: String)

/**
 * ViewModel Law Viewer — tối giản: danh sách luật (paging) + viewer 1 luật.
 * Không có license/khóa kích hoạt, không có ActivationScreen.
 */
@OptIn(FlowPreview::class)
class LawViewModel(private val repo: LawRepository) : ViewModel() {
    private val _screen = MutableStateFlow(LawScreen.Home)
    val screen: StateFlow<LawScreen> = _screen.asStateFlow()

    private val _query = MutableStateFlow("")
    val query: StateFlow<String> = _query.asStateFlow()

    private val _sortByTitle = MutableStateFlow(false)
    val sortByTitle: StateFlow<Boolean> = _sortByTitle.asStateFlow()

    /** Tìm kiếm danh sách: debounce 200ms như TuVanBan-Android, chạy SQL LIKE. */
    val laws: Flow<PagingData<LawDoc>> = _query.debounce(200)
        .flatMapLatest { q -> repo.pagedLaws(q, _sortByTitle.value) }
        .cachedIn(viewModelScope)

    /** Tổng số luật đã import — hiện ở TopAppBar màn hình chính (Phase 2). */
    val lawCount: StateFlow<Int> = repo.lawCountFlow()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0)

    /** Đang import file (FAB hiện vòng xoay, không bấm thêm được). */
    private val _importing = MutableStateFlow(false)
    val importing: StateFlow<Boolean> = _importing.asStateFlow()

    // ---- Chế độ đọc (Phase 3 UX/UI): cỡ chữ + theme vùng nội dung ----
    private val _readingFontSize = MutableStateFlow(16)
    val readingFontSize: StateFlow<Int> = _readingFontSize.asStateFlow()

    private val _readingTheme = MutableStateFlow(ReadingTheme.Light)
    val readingTheme: StateFlow<ReadingTheme> = _readingTheme.asStateFlow()

    private var prefsContext: Context? = null

    /** Đọc cỡ chữ + chế độ đọc đã lưu (gọi 1 lần khi mở Viewer). */
    fun loadReadingPrefs(context: Context) {
        prefsContext = context.applicationContext
        val prefs = prefsContext!!.getSharedPreferences("lawviewer_prefs", Context.MODE_PRIVATE)
        _readingFontSize.value = prefs.getInt("reading_font_size", 16).coerceIn(15, 18)
        _readingTheme.value = try {
            ReadingTheme.valueOf(prefs.getString("reading_theme", "Light") ?: "Light")
        } catch (e: Exception) {
            ReadingTheme.Light
        }
    }

    fun setReadingFontSize(size: Int) {
        val v = size.coerceIn(15, 18)
        _readingFontSize.value = v
        prefsContext?.getSharedPreferences("lawviewer_prefs", Context.MODE_PRIVATE)
            ?.edit()?.putInt("reading_font_size", v)?.apply()
    }

    fun setReadingTheme(theme: ReadingTheme) {
        _readingTheme.value = theme
        prefsContext?.getSharedPreferences("lawviewer_prefs", Context.MODE_PRIVATE)
            ?.edit()?.putString("reading_theme", theme.name)?.apply()
    }

    private val _currentDoc = MutableStateFlow<LawDoc?>(null)
    val currentDoc: StateFlow<LawDoc?> = _currentDoc.asStateFlow()

    private val _nodes = MutableStateFlow<List<LawNode>>(emptyList())
    val nodes: StateFlow<List<LawNode>> = _nodes.asStateFlow()

    private val _sections = MutableStateFlow<List<LawSection>>(emptyList())
    val sections: StateFlow<List<LawSection>> = _sections.asStateFlow()

    /** Nút đề mục đang chọn — ViewerScreen cuộn tới section này. */
    private val _selectedNodeIndex = MutableStateFlow<Int?>(null)
    val selectedNodeIndex: StateFlow<Int?> = _selectedNodeIndex.asStateFlow()

    private val _viewerQuery = MutableStateFlow("")
    val viewerQuery: StateFlow<String> = _viewerQuery.asStateFlow()

    private val _toast = MutableStateFlow<String?>(null)
    val toast: StateFlow<String?> = _toast.asStateFlow()

    /** File scan vừa import — UI hỏi user có bật OCR không. */
    private val _scanDetected = MutableStateFlow<ImportResult.ScanDetected?>(null)
    val scanDetected: StateFlow<ImportResult.ScanDetected?> = _scanDetected.asStateFlow()

    private val _ocrInstalling = MutableStateFlow(false)
    val ocrInstalling: StateFlow<Boolean> = _ocrInstalling.asStateFlow()

    // ---- "Nhờ Muse đọc hộ" (share thủ công, xem MuseHelp.kt) ----
    private val _showPrivacyDialog = MutableStateFlow(false)
    val showPrivacyDialog: StateFlow<Boolean> = _showPrivacyDialog.asStateFlow()

    private val _museHelpBusy = MutableStateFlow(false)
    val museHelpBusy: StateFlow<Boolean> = _museHelpBusy.asStateFlow()

    /** Trang PDF sẽ gửi (1-based, để hiển thị) + file PNG đã render, chờ xác nhận. */
    private val _pendingMusePage = MutableStateFlow<Int?>(null)
    val pendingMusePage: StateFlow<Int?> = _pendingMusePage.asStateFlow()
    private var pendingMusePng: java.io.File? = null

    private val _showPasteDialog = MutableStateFlow(false)
    val showPasteDialog: StateFlow<Boolean> = _showPasteDialog.asStateFlow()

    private val _pastedText = MutableStateFlow("")
    val pastedText: StateFlow<String> = _pastedText.asStateFlow()

    /** Cây đề mục preview từ text vừa paste — chỉ preview, chưa ghi Room. */
    private val _pastedPreview = MutableStateFlow<List<LawNode>>(emptyList())
    val pastedPreview: StateFlow<List<LawNode>> = _pastedPreview.asStateFlow()

    /** Điều đang chọn lúc mở hộp paste — text paste sẽ thay vào đúng Điều này. */
    private var pasteSectionIndex: Int = 0

    /**
     * Nút "Nhờ Muse đọc hộ" chỉ hiện khi Điều đang xem trích text được ít ký tự
     * (file scan khó / OCR local kém) — Điều đọc ngon thì không cần nhờ.
     * Điều kiện: file là PDF và (luật đang cần OCR, hoặc thân Điều < 50 ký tự chữ).
     */
    fun sectionNeedsMuseHelp(sectionIndex: Int): Boolean {
        val doc = _currentDoc.value ?: return false
        if (doc.fileType != "application/pdf") return false
        if (doc.needsOcr) return true
        val body = _sections.value.getOrNull(sectionIndex)?.body ?: return false
        return body.count { it.isLetterOrDigit() } < 50
    }

    /** Bấm "Nhờ Muse đọc hộ": render trang chứa Điều đang chọn ra PNG, rồi hỏi
     * riêng tư (chỉ 1 lần) trước khi mở share sheet. */
    fun onMuseHelpClicked(context: Context, sectionIndex: Int) {
        val doc = _currentDoc.value ?: return
        viewModelScope.launch {
            _museHelpBusy.value = true
            try {
                val file = repo.attachmentFileFor(doc)
                if (file == null) {
                    _toast.value = "Không tìm thấy file gốc để chụp trang."
                    return@launch
                }
                val pageIndex = repo.findPageForSection(doc, sectionIndex)
                val png = PdfPageImage.renderPageToPng(context, file, pageIndex)
                pendingMusePng = png
                _pendingMusePage.value = pageIndex + 1
                if (MuseHelp.isPrivacyAcknowledged(context)) {
                    sharePendingPage(context)
                } else {
                    _showPrivacyDialog.value = true
                }
            } catch (e: Exception) {
                _toast.value = e.message ?: "Không chụp được trang này."
            } finally {
                _museHelpBusy.value = false
            }
        }
    }

    fun dismissPrivacyDialog() { _showPrivacyDialog.value = false }

    /** User xác nhận cảnh báo riêng tư: ghi nhớ 1 lần rồi mở share sheet. */
    fun confirmPrivacyAndShare(context: Context) {
        MuseHelp.setPrivacyAcknowledged(context)
        _showPrivacyDialog.value = false
        sharePendingPage(context)
    }

    private fun sharePendingPage(context: Context) {
        val doc = _currentDoc.value ?: return
        val png = pendingMusePng ?: return
        val page = _pendingMusePage.value ?: 1
        val intent = MuseHelp.buildShareIntent(context, png, doc.title.ifEmpty { "Luật" }, page)
        context.startActivity(Intent.createChooser(intent, "Chia sẻ trang này sang Muse / chat"))
    }

    fun openPasteImport(sectionIndex: Int) {
        pasteSectionIndex = sectionIndex
        _pastedText.value = ""
        _pastedPreview.value = emptyList()
        _showPasteDialog.value = true
    }

    fun dismissPasteDialog() { _showPasteDialog.value = false }

    /** User paste text Muse trả về → parse ngay để preview, chưa ghi gì cả. */
    fun updatePastedText(text: String) {
        _pastedText.value = text
        _pastedPreview.value = if (text.isBlank()) emptyList() else OutlineParser.parseOutline(text)
    }

    /** User đã xem preview và bấm Lưu: lúc này mới ghi text + cây mới vào Room. */
    fun savePasted() {
        val doc = _currentDoc.value ?: return
        val text = _pastedText.value
        if (text.isBlank()) {
            _toast.value = "Chưa paste text nào."
            return
        }
        viewModelScope.launch {
            try {
                repo.applyPastedPageText(doc.id, pasteSectionIndex, text)
                _showPasteDialog.value = false
                _toast.value = "Đã lưu kết quả từ Muse."
                openLaw(doc)
            } catch (e: Exception) {
                _toast.value = e.message ?: "Không lưu được kết quả paste."
            }
        }
    }

    fun setQuery(q: String) { _query.value = q }
    fun setViewerQuery(q: String) { _viewerQuery.value = q }
    fun toggleSort() { _sortByTitle.value = !_sortByTitle.value }
    fun setSort(sortByTitle: Boolean) { _sortByTitle.value = sortByTitle }
    fun clearToast() { _toast.value = null }
    fun dismissScanDialog() { _scanDetected.value = null }

    fun openLaw(doc: LawDoc) {
        viewModelScope.launch {
            _currentDoc.value = doc
            val nodes = repo.getNodes(doc.id)
            _nodes.value = nodes
            val text = repo.readExtractedText(doc.id)
            _sections.value = if (nodes.isEmpty()) {
                listOf(LawSection(LawNode(4, "", doc.title, 0), text))
            } else {
                val bodies = OutlineParser.sectionBodies(text, nodes)
                nodes.mapIndexed { i, n -> LawSection(n, bodies.getOrElse(i) { "" }) }
            }
            _selectedNodeIndex.value = null
            _screen.value = LawScreen.Viewer
        }
    }

    fun selectNode(index: Int) { _selectedNodeIndex.value = index }

    fun backHome() { _screen.value = LawScreen.Home }

    fun importLaw(uri: Uri) {
        viewModelScope.launch {
            _importing.value = true
            try {
                when (val res = repo.importLaw(uri)) {
                    is ImportResult.Done -> {
                        _toast.value = "Đã thêm luật (${res.nodeCount} đề mục)."
                    }
                    is ImportResult.ScanDetected -> {
                        // Báo rõ file scan, hỏi bật OCR — không lặng lẽ lưu luật rỗng.
                        _scanDetected.value = res
                    }
                    is ImportResult.Failed -> _toast.value = res.message
                }
            } finally {
                _importing.value = false
            }
        }
    }

    /** User đồng ý bật OCR cho file scan: chuẩn bị engine rồi OCR từng trang. */
    fun enableOcrForScan(context: Context) {
        val scan = _scanDetected.value ?: return
        val engine = OcrEngines.load(context)
        if (!engine.isAvailable) {
            _toast.value = "Máy này không dùng được OCR."
            return
        }
        runOcr(context, scan, engine)
    }

    /**
     * OCR lại luật đang mở (đã import trước đó nhưng cần OCR: user bấm "Để
     * sau" ở hộp thoại import, hoặc luật có text layer rác). Dùng chung luồng
     * runOcr với import — OCR xong mở lại luật.
     */
    fun ocrCurrentDoc(context: Context) {
        val doc = _currentDoc.value ?: return
        if (!doc.needsOcr) return
        val engine = OcrEngines.load(context)
        if (!engine.isAvailable) {
            _toast.value = "Máy này không dùng được OCR."
            return
        }
        runOcr(context, ImportResult.ScanDetected(doc, doc.pageCount), engine)
    }

    private fun runOcr(context: Context, scan: ImportResult.ScanDetected, engine: OcrEngine) {
        viewModelScope.launch {
            _ocrInstalling.value = true
            try {
                _scanDetected.value = null
                // Chuẩn bị engine (Tesseract: tải vie.traineddata lần đầu, 531 KB,
                // cần mạng lần đó). Không chuẩn bị được thì thử ML Kit (kém hơn).
                val readyEngine = try {
                    _toast.value = "Đang chuẩn bị OCR tiếng Việt (lần đầu tải dữ liệu 531 KB, cần mạng)..."
                    engine.prepare(context)
                    engine
                } catch (e: Exception) {
                    val fallback = OcrEngines.mlKit(context)
                    if (fallback.isAvailable) {
                        _toast.value = "Không tải được dữ liệu OCR tiếng Việt, thử bằng ML Kit (kém hơn)..."
                        fallback
                    } else {
                        _toast.value = e.message ?: "Không chuẩn bị được OCR."
                        return@launch
                    }
                }
                _toast.value = "Đang OCR ${scan.pageCount} trang bằng ${readyEngine.name}, chờ chút..."
                when (val res = runCatching { repo.importScannedPdf(scan.doc.id, readyEngine) }.getOrElse {
                    ImportResult.Failed(it.message ?: "OCR thất bại.")
                }) {
                    is ImportResult.Done -> {
                        _toast.value = "OCR xong (${res.nodeCount} đề mục)."
                        openLaw(res.doc)
                    }
                    is ImportResult.Failed -> _toast.value = res.message
                    is ImportResult.ScanDetected -> _toast.value = "OCR xong vẫn không đọc được chữ."
                }
            } finally {
                _ocrInstalling.value = false
            }
        }
    }

    fun deleteLaw(doc: LawDoc) {
        viewModelScope.launch {
            repo.deleteLaw(doc.id)
            if (_currentDoc.value?.id == doc.id) backHome()
        }
    }

    /** Tìm trong đề mục của luật đang mở (không dấu, qua Room). */
    fun searchInLaw(query: String, onResult: (List<LawNode>) -> Unit) {
        val doc = _currentDoc.value ?: return
        viewModelScope.launch {
            onResult(repo.searchNodes(doc.id, query))
        }
    }
}

class LawViewModelFactory(private val repo: LawRepository) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        return LawViewModel(repo) as T
    }
}
