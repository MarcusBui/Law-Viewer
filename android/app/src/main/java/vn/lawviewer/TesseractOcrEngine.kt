package vn.lawviewer

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import com.googlecode.tesseract.android.TessBaseAPI
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * OCR bằng Tesseract 5 (Tesseract4Android 4.9.0) + model tiếng Việt `vie`.
 *
 * Vì sao bỏ ML Kit làm engine chính: ML Kit Text Recognition (Latin) KHÔNG có
 * model tiếng Việt — nó không xuất được dấu tiếng Việt (ơ, ư, đ, ệ...) nên đọc
 * luật scan rất kém, sai dấu lung tung. PaddleOCR/RapidOCR cũng vậy (model
 * latin của nó lược hết dấu thanh tiếng Việt). Tesseract `vie` là engine
 * offline tốt nhất hiện có cho văn bản in tiếng Việt: trên bộ scan thật của
 * chinhphu.vn/hanoi.gov.vn, Tesseract `vie+eng` đạt CER trung bình ~12,6%
 * (thấp hơn hẳn PaddleOCR mặc định ~20,7%); văn bản in sạch gần như 0% lỗi.
 * Bản Windows của Law Viewer cũng dùng Tesseract + `vie` — giờ 2 bản chung
 * một engine, kết quả giống nhau.
 *
 * - Thư viện: `cz.adaptech.tesseract4android:tesseract4android:4.9.0`
 *   (Tesseract 5.5.1, hỗ trợ 16 KB page size của Android 15, minSdk 21).
 *   Kèm .so native (~10 MB cho arm64-v8a sau khi lọc ABI) nên APK nặng hơn
 *   bản ML Kit một chút, đổi lại đọc tiếng Việt đúng.
 * - Dữ liệu `vie.traineddata` (bản tessdata_fast, chỉ 531 KB): tải 1 lần lúc
 *   OCR đầu tiên (cần mạng lần đó), lưu ở files/tessdata/, kiểm tra SHA-256
 *   rồi mới dùng; các lần sau chạy offline hoàn toàn.
 * - Render trang ở 300 DPI (rộng 2480px cho A4 dọc) + xám/tăng tương phản
 *   trước khi đưa cho Tesseract; PSM 3 (tự động — luật có đầu trang 2 cột
 *   nên PSM 6 đọc sai vài chỗ, vd "Hướng dân" thay vì "Hướng dẫn"), LSTM
 *   only, giữ khoảng trắng giữa các từ.
 */
class TesseractOcrEngine(context: Context) : OcrEngine {
    override val isAvailable: Boolean = true
    override val name: String = "Tesseract OCR (tiếng Việt)"

    private val appContext = context.applicationContext

    companion object {
        private const val TRAINED_DATA_URL =
            "https://raw.githubusercontent.com/tesseract-ocr/tessdata_fast/main/vie.traineddata"
        private const val TRAINED_DATA_SIZE = 531275L
        private const val TRAINED_DATA_SHA256 =
            "79df64caf7bcfb2a27df5042ecb6121e196eada34da774956995747636d5bfa1"
        /** Rộng 2480px ≈ 300 DPI cho trang A4 dọc (210mm). */
        private const val RENDER_WIDTH = 2480
    }

    private fun tessDir(): File = File(appContext.filesDir, "tessdata").apply { mkdirs() }
    private fun trainedDataFile(): File = File(tessDir(), "vie.traineddata")

    /**
     * Chuẩn bị engine: đảm bảo `vie.traineddata` đã có và đúng (tải về nếu
     * chưa có), rồi init thử Tesseract 1 lần để chắc chắn máy chạy được
     * (nạp .so native). Lỗi ở đây (thiếu dữ liệu / thiếu .so) được ném ra
     * dạng Exception để ViewModel kịp fallback sang ML Kit.
     */
    override suspend fun prepare(context: Context) {
        withContext(Dispatchers.IO) {
            ensureTrainedData()
            val api = try {
                TessBaseAPI()
            } catch (e: Throwable) {
                error("Máy này không chạy được Tesseract (${e.message ?: "thiếu thư viện native"}).")
            }
            try {
                // datapath = filesDir (chứa thư mục con tessdata/vie.traineddata).
                // Tesseract4Android không có end() như tess-two cũ — dọn dẹp
                // bằng recycle(), init có sẵn tham số OEM (LSTM only).
                if (!api.init(appContext.filesDir.absolutePath, "vie", TessBaseAPI.OEM_LSTM_ONLY)) {
                    error("Không khởi động được Tesseract.")
                }
            } finally {
                try {
                    api.recycle()
                } catch (e: Exception) {
                }
            }
        }
    }

    private fun sha256(f: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        f.inputStream().use { input ->
            val buf = ByteArray(8192)
            var n: Int
            while (input.read(buf).also { n = it } > 0) md.update(buf, 0, n)
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    private fun isValid(f: File): Boolean {
        if (!f.exists() || f.length() != TRAINED_DATA_SIZE) return false
        return try {
            sha256(f) == TRAINED_DATA_SHA256
        } catch (e: Exception) {
            false
        }
    }

    private fun ensureTrainedData() {
        val f = trainedDataFile()
        if (isValid(f)) return
        if (f.exists()) f.delete()
        val url = URL(TRAINED_DATA_URL)
        val conn = (url.openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 60_000
            setRequestProperty("User-Agent", "LawViewer-Android")
        }
        try {
            if (conn.responseCode != HttpURLConnection.HTTP_OK) {
                error(
                    "Không tải được dữ liệu OCR tiếng Việt (mạng lỗi ${conn.responseCode}). " +
                        "Kiểm tra mạng rồi thử lại.",
                )
            }
            conn.inputStream.use { input ->
                f.outputStream().use { out -> input.copyTo(out) }
            }
        } finally {
            conn.disconnect()
        }
        if (!isValid(f)) {
            f.delete()
            error("Tải dữ liệu OCR tiếng Việt về nhưng file lỗi, kiểm tra mạng rồi thử lại.")
        }
    }

    override suspend fun ocrPages(file: File, indices: List<Int>): String =
        withContext(Dispatchers.Default) {
            val pfd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
            val renderer = try {
                PdfRenderer(pfd)
            } catch (e: Exception) {
                pfd.close()
                error("Không mở được file PDF.")
            }
            // Init 1 lần cho cả bộ luật, recycle() sau cùng để không rò bộ nhớ native.
            val api = TessBaseAPI()
            try {
                if (renderer.pageCount == 0) error("PDF không có trang nào.")
                // datapath = filesDir (chứa thư mục con tessdata/vie.traineddata).
                if (!api.init(appContext.filesDir.absolutePath, "vie", TessBaseAPI.OEM_LSTM_ONLY)) {
                    error("Không khởi động được Tesseract.")
                }
                // PSM 3 (tự động): luật có đầu trang 2 cột nên PSM 6 đọc sai
                // vài chỗ ("Hướng dân", "chât lượng", "Pó6" thay vì
                // "4313/C09-P6") — đã đo trên file thật 4313/C09-P6
                // (02/12/2026), PSM 3 sạch hơn PSM 6 một chút. Giữ giống
                // bản Windows (PSM 3 trước).
                api.pageSegMode = TessBaseAPI.PageSegMode.PSM_AUTO
                api.setVariable("preserve_interword_spaces", "1")
                val sb = StringBuilder()
                for (idx in indices) {
                    val pageIndex = idx.coerceIn(0, renderer.pageCount - 1)
                    val bmp = renderPage(renderer, pageIndex)
                    val pre = preprocessForOcr(bmp)
                    try {
                        val text = synchronized(api) {
                            api.setImage(pre)
                            api.utF8Text ?: ""
                        }
                        // Sửa lỗi trích PDF (dấu chấm dưới thành "•") nếu có
                        // — OCR ít gặp nhưng cứ sửa cho chắc, giống text layer.
                        sb.append(repairDotBelow(text)).append('\n')
                    } finally {
                        if (pre !== bmp) bmp.recycle()
                        pre.recycle()
                    }
                }
                sb.toString()
            } finally {
                try {
                    api.recycle()
                } catch (e: Exception) {
                }
                renderer.close()
                pfd.close()
            }
        }

    override suspend fun ocrPage(file: File, pageIndex: Int): String =
        ocrPages(file, listOf(pageIndex))

    private fun renderPage(r: PdfRenderer, index: Int): Bitmap {
        val page = r.openPage(index)
        try {
            val w = RENDER_WIDTH
            val h = (page.height * (w.toFloat() / page.width)).toInt().coerceAtLeast(1)
            val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            bmp.eraseColor(Color.WHITE)
            page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
            return bmp
        } finally {
            page.close()
        }
    }

    /** Xám + tăng nhẹ tương phản — giống bản ML Kit cũ, Tesseract cũng đọc tốt hơn. */
    private fun preprocessForOcr(src: Bitmap): Bitmap {
        val out = Bitmap.createBitmap(src.width, src.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val cm = ColorMatrix().apply { setSaturation(0f) }
        val contrast = 1.25f
        val translate = (-0.5f * contrast + 0.5f) * 255f
        cm.postConcat(
            ColorMatrix(
                floatArrayOf(
                    contrast, 0f, 0f, 0f, translate,
                    0f, contrast, 0f, 0f, translate,
                    0f, 0f, contrast, 0f, translate,
                    0f, 0f, 0f, 1f, 0f,
                ),
            ),
        )
        val paint = Paint().apply { colorFilter = ColorMatrixColorFilter(cm) }
        canvas.drawBitmap(src, 0f, 0f, paint)
        return out
    }
}
