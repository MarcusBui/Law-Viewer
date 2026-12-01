package vn.lawviewer.ocr

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.suspendCancellableCoroutine
import vn.lawviewer.OcrEngine
import java.io.File
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * OCR bằng ML Kit — CHỈ có trong module :feature_ocr (dynamic feature).
 * Giữ nguyên cách OCR của TuVanBan-Android (Extractor.kt): PdfRenderer render
 * trang thành bitmap rộng 2000px → tiền xử lý xám + tăng tương phản (giúp ML Kit
 * đọc dấu tiếng Việt tốt hơn) → ML Kit Latin OCR, chạy offline trên máy.
 *
 * Khác bản cũ: bản cũ chỉ OCR trang đầu + trang cuối để lấy metadata; ở đây OCR
 * từng trang theo yêu cầu (ocrPage) vì luật scan cần đọc cả văn bản. LawRepository
 * gọi OCR từng trang lúc user bấm "Bật OCR", không OCR ngầm lúc import.
 * Class này được app load bằng reflection (OcrEngines.load) — giữ nguyên tên
 * class + constructor rỗng, xem proguard-rules.pro.
 */
class MlKitOcrEngine : OcrEngine {
    override val isAvailable: Boolean = true
    override val name: String = "ML Kit OCR (module tải thêm)"

    override suspend fun ocrPage(file: File, pageIndex: Int): String {
        val pfd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
        val renderer = try {
            PdfRenderer(pfd)
        } catch (e: Exception) {
            pfd.close()
            error("Không mở được file PDF.")
        }
        try {
            val count = renderer.pageCount
            if (count == 0) error("PDF không có trang nào.")
            val idx = pageIndex.coerceIn(0, count - 1)
            val bmp = renderPage(renderer, idx)
            val pre = preprocessForOcr(bmp)
            try {
                return ocr(pre)
            } finally {
                if (pre !== bmp) bmp.recycle()
                pre.recycle()
            }
        } finally {
            renderer.close()
            pfd.close()
        }
    }

    private fun renderPage(r: PdfRenderer, index: Int): Bitmap {
        val page = r.openPage(index)
        try {
            val w = 2000
            val h = (page.height * (w.toFloat() / page.width)).toInt().coerceAtLeast(1)
            val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            bmp.eraseColor(Color.WHITE)
            page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
            return bmp
        } finally {
            page.close()
        }
    }

    /** Chuyển ảnh xám và tăng nhẹ độ tương phản giúp ML Kit nhận dấu tiếng Việt tốt hơn. */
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

    private suspend fun ocr(bmp: Bitmap): String = suspendCancellableCoroutine { cont ->
        val rec = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        rec.process(InputImage.fromBitmap(bmp, 0))
            .addOnSuccessListener { t ->
                val s = t.textBlocks.joinToString("\n") { b -> b.lines.joinToString("\n") { it.text } }
                rec.close()
                cont.resume(s)
            }
            .addOnFailureListener { e ->
                rec.close()
                cont.resumeWithException(e)
            }
    }
}
