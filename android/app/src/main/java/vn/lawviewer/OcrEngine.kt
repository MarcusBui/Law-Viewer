package vn.lawviewer

import android.content.Context
import java.io.File

/**
 * OCR — module TÁCH RIÊNG, optional, KHÔNG có trong APK mặc định.
 *
 * Quyết định (sửa theo yêu cầu user 01/12): OCR KHÔNG được bỏ hẳn — file scan thì
 * lấy gì OCR. Nhưng cũng KHÔNG được kèm ML Kit vào APK chính (ML Kit chiếm
 * 38,37 MB .so trong APK 40 MB của TuVanBan-Android). Cách tách:
 * - APK base (module :app): chỉ trích text PDF/DOCX có chữ, KHÔNG có ML Kit.
 * - Module :feature-ocr (dynamic feature, on-demand): chứa ML Kit
 *   text-recognition + class MlKitOcrEngine. Chỉ tải/bật khi user mở file scan.
 * - App chỉ biết interface [OcrEngine]; implementation được load bằng reflection
 *   khi module đã cài (xem [OcrEngines.load]). Chưa cài thì trả [NoOcrEngine]
 *   và UI báo rõ "file scan, cần bật OCR" thay vì lặng lẽ trả text rỗng.
 *
 * Luồng khi mở file PDF (xem LawRepository.importLaw):
 * 1. PdfBox trích text trước. Nếu đủ chữ (>= 20 ký tự chữ/số) → dùng text đó, không OCR.
 * 2. Nếu trích được quá ít chữ → file scan → báo ScanDetected, hỏi user có bật OCR không.
 * 3. User đồng ý → OcrInstaller.install() tải :feature-ocr (Play App Bundle) rồi
 *    OCR từng trang khi cần (lazy theo trang đang xem, không OCR cả bộ luật một lúc).
 */
class OcrNotAvailableException :
    Exception("File scan, cần bật OCR mới đọc được. OCR là module tải thêm, không có sẵn trong bản nhẹ.")

interface OcrEngine {
    /** true khi engine này OCR được thật (module đã cài + model có sẵn). */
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

/** Engine rỗng dùng khi module OCR chưa cài — mọi lần gọi đều báo rõ lý do. */
class NoOcrEngine : OcrEngine {
    override val isAvailable: Boolean = false
    override val name: String = "OCR chưa bật"
    override suspend fun ocrPage(file: File, pageIndex: Int): String {
        throw OcrNotAvailableException()
    }
}

object OcrEngines {
    /** Tên class implementation trong :feature-ocr (giữ tên này, xem proguard-rules.pro). */
    private const val MLKIT_CLASS = "vn.lawviewer.ocr.MlKitOcrEngine"

    /** true khi module OCR đã có trên máy (đã tải dynamic feature). */
    fun isInstalled(): Boolean {
        return try {
            Class.forName(MLKIT_CLASS) != null
        } catch (e: Exception) {
            false
        }
    }

    /** Load engine thật nếu module đã cài, ngược lại trả NoOcrEngine. Không throw. */
    fun load(): OcrEngine {
        return try {
            val cls = Class.forName(MLKIT_CLASS)
            val inst = cls.getDeclaredConstructor().newInstance()
            inst as OcrEngine
        } catch (e: Exception) {
            NoOcrEngine()
        }
    }
}

/**
 * Tải module :feature-ocr qua Play App Bundle (SplitInstall).
 * Khi chạy bản debug cài bằng APK thường (không qua bundletool/Play), dynamic
 * feature không tải được kiểu này: xem README.md mục "Chạy thử module OCR ở
 * local" (dùng bundletool build-apks).
 * onResult(true) = đã cài xong, gọi lại OcrEngines.load() để lấy engine thật.
 */
object OcrInstaller {
    fun install(context: Context, onResult: (Boolean, String?) -> Unit) {
        try {
            val manager = com.google.android.play.core.splitinstall.SplitInstallManagerFactory
                .create(context.applicationContext)
            if ("feature-ocr" in manager.installedModules) {
                onResult(true, null)
                return
            }
            val request = com.google.android.play.core.splitinstall.SplitInstallRequest
                .newBuilder().addModule("feature-ocr").build()
            manager.startInstall(request)
                .addOnSuccessListener { onResult(true, null) }
                .addOnFailureListener { e ->
                    onResult(false, e.message ?: "Không tải được module OCR.")
                }
        } catch (e: Exception) {
            onResult(false, "Không tải được module OCR: ${e.message}")
        }
    }
}
