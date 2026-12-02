package vn.lawviewer

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.paging.PagingData
import androidx.paging.cachedIn
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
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
import kotlinx.coroutines.withContext

enum class LawScreen { Home, Viewer }

/** Chế độ đọc trong Viewer (Phase 3 UX/UI) — chỉ đổi vùng nội dung, không đổi theme app. */
enum class ReadingTheme { Light, Sepia, Dark }

data class LawSection(val node: LawNode, val body: String)

/**
 * ViewModel Law Viewer — tối giản: danh sách luật (paging) + viewer 1 luật.
 * Không có license/khóa kích hoạt, không có ActivationScreen.
 */
@OptIn(FlowPreview::class, ExperimentalCoroutinesApi::class)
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

    // ---- Hỏi Gemini (gửi ảnh 1 trang tới API Gemini, tự lấy kết quả về) ----
    private val _geminiBusy = MutableStateFlow(false)
    val geminiBusy: StateFlow<Boolean> = _geminiBusy.asStateFlow()

    /** Hộp nhập key API Gemini (hiện khi chưa có key, hoặc user bấm "Đổi key"). */
    private val _showGeminiKeyDialog = MutableStateFlow(false)
    val showGeminiKeyDialog: StateFlow<Boolean> = _showGeminiKeyDialog.asStateFlow()

    /** Text key user đang nhập trong hộp key (chưa lưu). */
    private val _geminiKeyDraft = MutableStateFlow("")
    val geminiKeyDraft: StateFlow<String> = _geminiKeyDraft.asStateFlow()

    /** Trang PDF sẽ gửi Gemini (1-based, để hiển thị) + Điều đang chọn lúc bấm nút. */
    private val _geminiPage = MutableStateFlow<Int?>(null)
    val geminiPage: StateFlow<Int?> = _geminiPage.asStateFlow()
    private var geminiSectionIndex: Int = 0

    /** Kết quả Gemini trả về — chỉ preview, chưa ghi Room. */
    private val _showGeminiResultDialog = MutableStateFlow(false)
    val showGeminiResultDialog: StateFlow<Boolean> = _showGeminiResultDialog.asStateFlow()

    private val _geminiResultText = MutableStateFlow("")
    val geminiResultText: StateFlow<String> = _geminiResultText.asStateFlow()

    /** Cây đề mục preview từ kết quả Gemini — chỉ preview, chưa ghi Room. */
    private val _geminiPreview = MutableStateFlow<List<LawNode>>(emptyList())
    val geminiPreview: StateFlow<List<LawNode>> = _geminiPreview.asStateFlow()

    /** Key API Gemini đã lưu trên máy ("" nếu chưa nhập). */
    private fun geminiApiKey(context: Context): String =
        context.getSharedPreferences("lawviewer_prefs", Context.MODE_PRIVATE)
            .getString("gemini_api_key", "") ?: ""

    /** Bấm "✦ Hỏi Gemini": gửi ảnh trang chứa Điều đang xem tới Gemini.
     *  Nút luôn hiện (user yêu cầu 02/12/2026) — thấy chỗ nào chưa chính xác
     *  thì bấm, app tự gửi và tự lấy kết quả về, không cần share qua chat. */
    fun onGeminiClicked(context: Context, sectionIndex: Int) {
        val doc = _currentDoc.value ?: return
        if (doc.fileType != "application/pdf") {
            _toast.value = "Chỉ gửi được trang PDF (ảnh) cho Gemini."
            return
        }
        if (geminiApiKey(context).isBlank()) {
            geminiSectionIndex = sectionIndex
            _geminiKeyDraft.value = ""
            _showGeminiKeyDialog.value = true
            return
        }
        askGemini(context, sectionIndex)
    }

    fun dismissGeminiKeyDialog() { _showGeminiKeyDialog.value = false }

    fun updateGeminiKeyDraft(text: String) { _geminiKeyDraft.value = text }

    /** User nhập key xong bấm Lưu: lưu key trên máy rồi gửi luôn trang đang chờ. */
    fun saveGeminiKeyAndAsk(context: Context) {
        val key = _geminiKeyDraft.value.trim()
        if (key.isEmpty()) {
            _toast.value = "Chưa nhập key Gemini."
            return
        }
        context.getSharedPreferences("lawviewer_prefs", Context.MODE_PRIVATE)
            .edit().putString("gemini_api_key", key).apply()
        _showGeminiKeyDialog.value = false
        askGemini(context, geminiSectionIndex)
    }

    /** Mở hộp nhập key để đổi key đã lưu (nút "Đổi key"). */
    fun openGeminiKeyDialog(context: Context) {
        _geminiKeyDraft.value = geminiApiKey(context)
        _showGeminiKeyDialog.value = true
    }

    /** Render trang chứa Điều đang chọn ra PNG rồi gửi Gemini, chờ kết quả. */
    private fun askGemini(context: Context, sectionIndex: Int) {
        val doc = _currentDoc.value ?: return
        geminiSectionIndex = sectionIndex
        viewModelScope.launch {
            _geminiBusy.value = true
            try {
                val file = repo.attachmentFileFor(doc)
                if (file == null) {
                    _toast.value = "Không tìm thấy file gốc để chụp trang."
                    return@launch
                }
                val pageIndex = repo.findPageForSection(doc, sectionIndex)
                val png = withContext(Dispatchers.IO) {
                    PdfPageImage.renderPageToPng(context, file, pageIndex)
                }
                _geminiPage.value = pageIndex + 1
                _toast.value = "Đã gửi trang ${pageIndex + 1} cho Gemini, đang chờ kết quả..."
                val result = withContext(Dispatchers.IO) {
                    GeminiClient.askGemini(
                        geminiApiKey(context),
                        png,
                        doc.title.ifEmpty { "Luật" },
                        pageIndex + 1,
                    )
                }
                result.onSuccess { text ->
                    _geminiResultText.value = text
                    _geminiPreview.value = OutlineParser.parseOutline(text)
                    _showGeminiResultDialog.value = true
                }.onFailure { e ->
                    _toast.value = e.message ?: "Không hỏi được Gemini."
                }
            } catch (e: Exception) {
                _toast.value = e.message ?: "Không chụp được trang này."
            } finally {
                _geminiBusy.value = false
            }
        }
    }

    fun dismissGeminiResultDialog() { _showGeminiResultDialog.value = false }

    /** User đã xem preview và bấm Lưu: lúc này mới ghi text + cây mới vào Room. */
    fun saveGeminiResult() {
        val doc = _currentDoc.value ?: return
        val text = _geminiResultText.value
        if (text.isBlank()) {
            _toast.value = "Kết quả Gemini đang trống."
            return
        }
        viewModelScope.launch {
            try {
                repo.applyPastedPageText(doc.id, geminiSectionIndex, text)
                _showGeminiResultDialog.value = false
                _toast.value = "Đã lưu kết quả từ Gemini."
                openLaw(doc)
            } catch (e: Exception) {
                _toast.value = e.message ?: "Không lưu được kết quả Gemini."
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

    /**
     * Mở file từ bên ngoài (bấm file trong trình quản lý file → chọn Law
     * Viewer): file đã import rồi thì mở thẳng luật đó, chưa có thì import
     * rồi mở luôn vào trình xem — không dừng ở màn hình chính.
     */
    fun openExternalFile(uri: Uri) {
        viewModelScope.launch {
            _importing.value = true
            try {
                val name = repo.displayNameOf(uri)
                val existing = name?.let { repo.findByFileName(it) }
                if (existing != null) {
                    _toast.value = "Đã mở luật có sẵn."
                    openLaw(existing)
                    return@launch
                }
                when (val res = repo.importLaw(uri)) {
                    is ImportResult.Done -> openLaw(res.doc)
                    is ImportResult.ScanDetected -> _scanDetected.value = res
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
