package vn.lawviewer

import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.ViewModelProvider
import androidx.compose.material3.MaterialTheme

/**
 * Law Viewer — mở tự do, KHÔNG có màn hình kích hoạt / license như Tủ văn bản.
 * User đã chốt: Law Viewer không cần khóa (giống PB434 mở tự do).
 */
class MainActivity : ComponentActivity() {
    private lateinit var repo: LawRepository
    private lateinit var vm: LawViewModel

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Bắt mọi lỗi crash chưa xử lý (kể cả lỗi lúc vẽ Compose / mở Room /
        // init PdfBox): ghi log ra files/crash-last.txt rồi mở CrashActivity
        // ở process riêng để user thấy + sao chép đúng lỗi. Không có cái này
        // thì chỉ thấy thông báo chung "Ứng dụng có lỗi" và phải đoán mò.
        // CrashActivity chạy process :crash nên không cài lại handler ở đó.
        installCrashHandler(applicationContext)
        repo = LawRepository(applicationContext, LawDatabase.get(applicationContext))
        vm = ViewModelProvider(this, LawViewModelFactory(repo))[LawViewModel::class.java]
        setContent {
            LawViewerTheme {
                Surface(color = MaterialTheme.colorScheme.background) { AppRoot(vm) }
            }
        }
        handleOpenIntent(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleOpenIntent(intent)
    }

    /**
     * Mở file từ bên ngoài (ACTION_VIEW — user bấm file trong trình quản lý
     * file rồi chọn Law Viewer, 02/12/2026): import (hoặc mở thẳng nếu đã
     * có) rồi vào trình xem luôn. App đang mở thì intent tới đây qua
     * onNewIntent (launchMode singleTop) thay vì tạo activity mới.
     */
    private fun handleOpenIntent(intent: Intent?) {
        if (intent?.action != Intent.ACTION_VIEW) return
        val uri = intent.data ?: return
        vm.openExternalFile(uri)
    }
}

@Composable
fun AppRoot(vm: LawViewModel) {
    val context = LocalContext.current
    val screen by vm.screen.collectAsState()
    val toast by vm.toast.collectAsState()
    val scan by vm.scanDetected.collectAsState()
    val ocrInstalling by vm.ocrInstalling.collectAsState()

    LaunchedEffect(toast) {
        toast?.let {
            Toast.makeText(context, it, Toast.LENGTH_SHORT).show()
            vm.clearToast()
        }
    }

    when (screen) {
        LawScreen.Home -> HomeScreen(vm)
        LawScreen.Viewer -> ViewerScreen(vm)
    }

    // File scan vừa import: hỏi user có bật module OCR không (xem OcrEngine.kt).
    // Text layer rác (badLayer) cũng hỏi OCR lại — nội dung khác nhau.
    scan?.let { s ->
        AlertDialog(
            onDismissRequest = { vm.dismissScanDialog() },
            title = {
                Text(
                    if (s.badLayer) "Text trong file có vẻ bị lỗi"
                    else "File này là bản scan",
                )
            },
            text = {
                Text(
                    if (s.badLayer) {
                        "Text trích được có nhiều ký tự lạ (${s.pageCount} trang) — có thể do " +
                            "máy scan tự nhận dạng sai rồi nhúng vào file. Bật OCR tiếng Việt " +
                            "(Tesseract, lần đầu tải dữ liệu 531 KB, cần mạng) để đọc lại file này?"
                    } else {
                        "Trích text được quá ít chữ (${s.pageCount} trang), có thể là file scan. " +
                            "Bật OCR tiếng Việt (Tesseract, lần đầu tải dữ liệu 531 KB, cần mạng) để đọc file này?"
                    },
                )
            },
            confirmButton = {
                TextButton(
                    onClick = { vm.enableOcrForScan(context) },
                    enabled = !ocrInstalling,
                ) { Text(if (ocrInstalling) "Đang OCR..." else if (s.badLayer) "OCR lại" else "Bật OCR") }
            },
            dismissButton = {
                TextButton(onClick = { vm.dismissScanDialog() }) { Text("Để sau") }
            },
        )
    }
}
