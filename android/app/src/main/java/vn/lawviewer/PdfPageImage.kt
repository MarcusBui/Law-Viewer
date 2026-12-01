package vn.lawviewer

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import java.io.File
import java.io.FileOutputStream

/**
 * Render 1 trang PDF thành ảnh PNG — chỉ dùng cho tính năng "Nhờ Muse đọc hộ".
 * PdfRenderer ở đây làm đúng vai trò của nó (render bitmap), KHÔNG dùng để trích
 * text (nó không trích được text — xem PdfText.kt).
 */
object PdfPageImage {
    /**
     * Render trang [pageIndex] (0-based) ra file PNG trong cacheDir/muse-help/.
     * Ảnh chỉ chứa đúng 1 trang này — tính năng Muse đọc hộ không bao giờ gửi
     * cả file luật đi (xem MuseHelp.kt + cảnh báo riêng tư trong ViewerScreen).
     */
    fun renderPageToPng(context: Context, file: File, pageIndex: Int, widthPx: Int = 2000): File {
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
            val page = renderer.openPage(idx)
            try {
                val w = widthPx
                val h = (page.height * (w.toFloat() / page.width)).toInt().coerceAtLeast(1)
                val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                bmp.eraseColor(Color.WHITE)
                page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                val dir = File(context.cacheDir, "muse-help").apply { mkdirs() }
                val out = File(dir, "trang-${idx + 1}.png")
                FileOutputStream(out).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
                bmp.recycle()
                return out
            } finally {
                page.close()
            }
        } finally {
            renderer.close()
            pfd.close()
        }
    }
}
