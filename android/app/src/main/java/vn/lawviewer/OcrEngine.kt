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
 * (không qua Play), đã tắt ở commit bad48f35. Bản này dùng ML Kit "unbundled"
 * qua Google Play Services ([PlayServicesOcrEngine]): artifact chỉ ~52 KB thin
 * client, APK vẫn nhẹ; model OCR do Play Services tải về lần đầu khi OCR
 * (cần mạng lần đó), các lần sau chạy offline trên máy.
 *
 * App chỉ biết interface [OcrEngine]; implementation là [PlayServicesOcrEngine].
 * Máy không có Google Play Services thì trả [NoOcrEngine] và UI báo rõ
 * "file scan, cần bật OCR" thay vì lặng lẽ trả text rỗng.
 *
 * Luồng khi mở file PDF (xem LawRepository.importLaw):
 * 1. PdfBox trích text trước. Nếu đủ chữ (>= 20 ký tự chữ/số) → dùng text đó, không OCR.
 * 2. Nếu trích được quá ít chữ → file scan → báo ScanDetected, hỏi user có bật OCR không.
 * 3. User đồng ý → OCR từng trang khi cần (lazy theo trang đang xem, không OCR
 *    cả bộ luật một lúc). Lần đầu cần mạng để tải model, các lần sau offline.
 */
class OcrNotAvailableException :
    Exception("File scan, cần bật OCR mới đọc được. Máy này không có Google Play Services nên không dùng được OCR.")

interface OcrEngine {
    /** true khi engine này OCR được thật (Play Services có sẵn). */
    val isAvailable: Boolean
    val name: String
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
     * Trả engine OCR thật nếu máy có Google Play Services, ngược lại trả
     * [NoOcrEngine]. Không throw. (Play Services có sẵn trên hầu hết máy Android,
     * kể cả Tab A11 của user.)
     */
    fun load(context: Context): OcrEngine {
        return try {
            val code = GoogleApiAvailability.getInstance()
                .isGooglePlayServicesAvailable(context.applicationContext)
            if (code == ConnectionResult.SUCCESS) PlayServicesOcrEngine() else NoOcrEngine()
        } catch (e: Exception) {
            NoOcrEngine()
        }
    }
}
