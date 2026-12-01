package vn.lawviewer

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
import java.io.File
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * OCR bằng ML Kit bản "unbundled" qua Google Play Services
 * (`com.google.android.gms:play-services-mlkit-text-recognition`).
 *
 * Lịch sử: bản đầu dùng ML Kit "bundled" trong dynamic feature :feature_ocr
 * (SplitInstall + Play Core) — gây crash lúc mở app trên Tab A11 khi cài APK lẻ
 * (không qua Play), đã tắt ở commit bad48f35. Bản này thay thế: engine nằm ngay
 * trong module :app, KHÔNG còn dynamic feature, KHÔNG còn Play Core.
 * Artifact chỉ ~52 KB (thin client, không .so, không kèm model) nên APK vẫn nhẹ;
 * model OCR (~20 MB) do Play Services tải về lần đầu khi OCR (cần mạng lần đó),
 * các lần sau chạy offline trên máy.
 *
 * Giữ nguyên cách OCR của TuVanBan-Android (Extractor.kt): PdfRenderer render
 * trang thành bitmap rộng 2000px → tiền xử lý xám + tăng tương phản (giúp ML Kit
 * đọc dấu tiếng Việt tốt hơn) → ML Kit Latin OCR. Chỉ khác: recognizer lấy từ
 * Play Services thay vì thư viện bundled. API giống hệt nhau (TextRecognition,
 * TextRecognizerOptions, InputImage) nên code này gần như nguyên văn bản cũ.
 *
 * Yêu cầu: máy có Google Play Services (hầu hết máy Android đều có). Không có
 * thì [OcrEngines.load] trả [NoOcrEngine] và UI báo rõ.
 */
class PlayServicesOcrEngine : OcrEngine {
    override val isAvailable: Boolean = true
    override val name: String = "ML Kit OCR (Play Services)"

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
                cont.resumeWithException(friendlyError(e))
            }
    }

    /**
     * Lần OCR đầu tiên Play Services phải tải model về: nếu không có mạng (hoặc
     * model chưa tải xong) ML Kit trả lỗi kỹ thuật, dịch ra tiếng Việt cho dễ hiểu.
     */
    private fun friendlyError(e: Exception): Exception {
        val msg = (e.message ?: "").lowercase()
        return if ("download" in msg || "model" in msg || "unavailable" in msg) {
            Exception("Chưa tải được model OCR (lần đầu cần mạng để tải). Kiểm tra mạng rồi thử lại.")
        } else {
            e
        }
    }
}
