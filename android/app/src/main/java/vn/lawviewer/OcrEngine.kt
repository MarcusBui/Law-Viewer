package vn.lawviewer

import android.content.Context
import com.google.android.gms.common.ConnectionResult
import com.google.android.gms.common.GoogleApiAvailability
import java.io.File

/**
 * OCR — nằm ngay trong module :app, KHÔNG còn tách module riêng.
 *
 * Lịch sử: bản đầu dùng ML Kit "bundled" trong dynamic feature :feature_ocr
 * (SplitInstall + Play Core) — gây crash lúc mở app trên Tab A11 khi cài APK lẻ
 * (không qua Play), đã tắt ở commit bad48f35. Sau đó dùng ML Kit "unbundled"
 * qua Play Services — nhưng ML Kit Latin KHÔNG có model tiếng Việt nên đọc
 * luật scan rất kém (mất/sai dấu). Từ bản này, engine chính là Tesseract 5
 * + `vie` ([TesseractOcrEngine], giống bản Windows): đọc tiếng Việt chuẩn,
 * offline hoàn toàn sau lần tải `vie.traineddata` đầu tiên (531 KB).
 * ML Kit ([PlayServicesOcrEngine]) chỉ còn làm fallback khi Tesseract chưa
 * sẵn sàng (vd không tải được dữ liệu).
 *
 * App chỉ biết interface [OcrEngine]. Máy không dùng được OCR nào thì trả
 * [NoOcrEngine] và UI báo rõ thay vì lặng lẽ trả text rỗng.
 *
 * Luồng khi mở file PDF (xem LawRepository.importLaw):
 * 1. PdfBox trích text trước. Nếu đủ chữ (>= 20 ký tự chữ/số) → dùng text đó, không OCR.
 * 2. Nếu trích được quá ít chữ → file scan → báo ScanDetected, hỏi user có bật OCR không.
 * 3. User đồng ý → [OcrEngine.prepare] (Tesseract: tải `vie.traineddata` lần
 *    đầu, cần mạng lần đó) rồi OCR từng trang. Các lần sau offline hoàn toàn.
 */
class OcrNotAvailableException :
    Exception("File scan, cần bật OCR mới đọc được. Máy này không dùng được OCR.")

interface OcrEngine {
    /** true khi engine này OCR được thật. */
    val isAvailable: Boolean
    val name: String
    /**
     * Chuẩn bị engine trước khi OCR: Tesseract tải `vie.traineddata` nếu chưa
     * có (lần đầu cần mạng); ML Kit không cần làm gì (model do Play Services
     * tự tải). Throw lỗi rõ ràng nếu không chuẩn bị được.
     */
    suspend fun prepare(context: Context) {}
    /** OCR 1 trang PDF (pageIndex 0-based). Trả text trích được, có thể rỗng. */
    suspend fun ocrPage(file: File, pageIndex: Int): String
    /** OCR nhiều trang, nối bằng \n theo đúng thứ tự trang. */
    suspend fun ocrPages(file: File, indices: List<Int>): String {
        val sb = StringBuilder()
        for (i in indices) {
            sb.append(ocrPage(file, i)).append('\n')
        }
        return sb.toString()
    }
}

/** Engine rỗng dùng khi máy không có Google Play Services — mọi lần gọi đều báo rõ lý do. */
class NoOcrEngine : OcrEngine {
    override val isAvailable: Boolean = false
    override val name: String = "OCR chưa bật"
    override suspend fun ocrPage(file: File, pageIndex: Int): String {
        throw OcrNotAvailableException()
    }
}

object OcrEngines {
    /**
     * Engine chính: Tesseract + `vie` (đọc tiếng Việt chuẩn). Chỉ khi không
     * khởi tạo được Tesseract (vd thiếu .so native cho ABI của máy) mới dùng
     * ML Kit qua Play Services; không có cả hai thì trả [NoOcrEngine].
     * Không throw.
     */
    fun load(context: Context): OcrEngine {
        return try {
            TesseractOcrEngine(context)
        } catch (e: Throwable) {
            mlKit(context)
        }
    }

    /** Engine dự phòng: ML Kit qua Play Services (đọc tiếng Việt kém hơn hẳn). */
    fun mlKit(context: Context): OcrEngine {
        return try {
            val code = GoogleApiAvailability.getInstance()
                .isGooglePlayServicesAvailable(context.applicationContext)
            if (code == ConnectionResult.SUCCESS) PlayServicesOcrEngine() else NoOcrEngine()
        } catch (e: Exception) {
            NoOcrEngine()
        }
    }
}
