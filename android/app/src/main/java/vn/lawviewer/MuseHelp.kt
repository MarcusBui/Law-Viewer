package vn.lawviewer

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import java.io.File

/**
 * "Nhờ Muse đọc hộ" — luồng SHARE THỦ CÔNG qua chat, KHÔNG phải API tự động.
 *
 * Không có SDK nhúng chính thức của Muse để gọi từ app Android, nên app KHÔNG
 * tự gửi ảnh đi đâu cả. Luồng thật, triển khai được:
 * 1. App render đúng 1 trang PDF đang xem ra PNG (PdfPageImage).
 * 2. Hiện cảnh báo riêng tư 1 lần: chỉ gửi đúng trang này, cần mạng, ảnh sẽ đi
 *    qua app chat mà user chọn — user bấm xác nhận mới tiếp tục.
 * 3. Mở Android share sheet (ACTION_SEND): ảnh PNG + prompt text bên dưới.
 *    User tự chọn Muse (hoặc app chat khác) để gửi, tự nhận kết quả, rồi dùng
 *    "Nhập kết quả từ Muse" để paste text về — app parse lại bằng OutlineParser
 *    và chỉ ghi vào Room khi user bấm Lưu.
 */

/** Prompt kèm theo ảnh khi share — hướng dẫn Muse trả text mà OutlineParser dùng lại được. */
fun museHelpPrompt(docTitle: String, pageNumber: Int): String = """
Nhờ bạn đọc hộ trang $pageNumber của văn bản luật "$docTitle" trong ảnh này.

Yêu cầu:
- Ghi lại ĐÚNG từng chữ trong ảnh, không tóm tắt, không diễn giải lại.
- Giữ nguyên cấu trúc đề mục, mỗi đề mục một dòng, đúng định dạng sau:
  Phần thứ nhất
  NHỮNG QUY ĐỊNH CHUNG
  Chương I
  ĐIỀU KHOẢN CƠ BẢN
  Điều 1. Nhiệm vụ của Bộ luật Hình sự
  Điều 2. Cơ sở của trách nhiệm hình sự
- Chữ nào mờ, đọc không chắc thì ghi [?] ngay sau chữ đó, không đoán bừa.
- Chỉ trả lại text thường, không dùng bảng, không dùng markdown.
""".trimIndent()

private const val PREFS = "lawviewer_prefs"
private const val KEY_PRIVACY_ACK = "muse_help_privacy_acknowledged"

object MuseHelp {
    fun isPrivacyAcknowledged(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getBoolean(KEY_PRIVACY_ACK, false)

    fun setPrivacyAcknowledged(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putBoolean(KEY_PRIVACY_ACK, true).apply()
    }

    /** Intent share ảnh 1 trang + prompt. Caller mở bằng Intent.createChooser. */
    fun buildShareIntent(context: Context, pngFile: File, docTitle: String, pageNumber: Int): Intent {
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            pngFile,
        )
        return Intent(Intent.ACTION_SEND).apply {
            type = "image/png"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, "Nhờ đọc hộ trang $pageNumber - $docTitle")
            putExtra(Intent.EXTRA_TEXT, museHelpPrompt(docTitle, pageNumber))
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }
}
