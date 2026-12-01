package vn.lawviewer

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

/**
 * Màn hình hiện lỗi crash — KHÔNG dùng Compose/Room/PdfBox, chỉ dùng View
 * hệ thống, chạy ở process riêng (:crash) nên app chính có chết thì màn hình
 * này vẫn hiện được. Mục đích duy nhất: cho user thấy + sao chép đúng
 * stack trace để gửi lại cho dev, thay vì đoán mò từ thông báo chung
 * "Ứng dụng có lỗi, hãy thử xóa bộ nhớ đệm" của hệ thống.
 *
 * Cách dùng: MainActivity cài UncaughtExceptionHandler, khi crash thì ghi
 * log ra files/crash-last.txt rồi mở Activity này (xem MainActivity.kt).
 * Process :crash không chạy MainActivity nên handler không cài lại ở đây,
 * không có vòng lặp crash.
 */
/**
 * Cài handler bắt crash cho process chính. Gọi 1 lần ở đầu MainActivity.onCreate,
 * trước mọi code khác của app. Ghi log xong mới mở CrashActivity; nếu mở
 * Activity lỗi thì vẫn gọi handler mặc định của hệ thống để không nuốt crash.
 */
fun installCrashHandler(context: Context) {
    val appContext = context.applicationContext
    val previous = Thread.getDefaultUncaughtExceptionHandler()
    Thread.setDefaultUncaughtExceptionHandler { thread, error ->
        try {
            val trace = buildString {
                append("Law Viewer crash\n")
                append("Thread: ${thread.name}\n")
                append("Android: ${android.os.Build.VERSION.RELEASE} (SDK ${android.os.Build.VERSION.SDK_INT}), ")
                append("model: ${android.os.Build.MODEL}\n\n")
                append(android.util.Log.getStackTraceString(error))
            }
            // Ghi ra file để lần mở sau vẫn đọc được (kể cả khi màn hình lỗi không kịp hiện).
            try {
                java.io.File(appContext.filesDir, "crash-last.txt").writeText(trace)
            } catch (_: Exception) {
            }
            appContext.startActivity(CrashActivity.intent(appContext, trace))
        } catch (_: Exception) {
            // Mở màn hình lỗi mà lỗi nữa thì thôi, để hệ thống xử lý như cũ.
        }
        // Để hệ thống kết thúc process chính như bình thường; CrashActivity
        // chạy process :crash riêng nên không bị giết theo.
        previous?.uncaughtException(thread, error)
    }
}

class CrashActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val trace = intent.getStringExtra(EXTRA_TRACE).orEmpty()
        val title = TextView(this).apply {
            text = "Law Viewer bị lỗi khi mở"
            textSize = 20f
            setPadding(24, 32, 24, 8)
        }
        val hint = TextView(this).apply {
            text = "Chụp màn hình hoặc bấm \"Sao chép lỗi\" rồi gửi cho dev. " +
                "Đây là lỗi thật của app (không phải lỗi chung của máy)."
            textSize = 14f
            setPadding(24, 0, 24, 16)
        }
        val body = TextView(this).apply {
            text = trace.ifEmpty { "(không đọc được nội dung lỗi)" }
            textSize = 12f
            setPadding(24, 16, 24, 16)
            setTextIsSelectable(true)
        }
        val scroll = ScrollView(this).apply {
            addView(body)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f,
            )
        }
        val copyBtn = Button(this).apply {
            text = "Sao chép lỗi"
            setOnClickListener {
                val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                cm.setPrimaryClip(ClipData.newPlainText("Law Viewer crash", trace))
                Toast.makeText(this@CrashActivity, "Đã sao chép.", Toast.LENGTH_SHORT).show()
            }
        }
        val closeBtn = Button(this).apply {
            text = "Đóng"
            setOnClickListener { finish() }
        }
        val buttons = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(24, 16, 24, 24)
            addView(copyBtn, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(closeBtn, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        }
        setContentView(
            LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                addView(title)
                addView(hint)
                addView(scroll)
                addView(buttons)
            },
        )
    }

    companion object {
        const val EXTRA_TRACE = "crash_trace"

        fun intent(context: Context, trace: String): Intent =
            Intent(context, CrashActivity::class.java).apply {
                putExtra(EXTRA_TRACE, trace)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
            }
    }
}
