package vn.lawviewer

import android.app.Application

/**
 * Application của Law Viewer — chỉ để cài handler bắt crash CÀNG SỚM càng tốt.
 * Handler đặt ở MainActivity.onCreate thì vẫn muộn: mọi thứ chạy trước đó
 * (Application.onCreate, các ContentProvider như FileProvider, khởi tạo
 * thư viện) mà crash thì handler chưa kịp cài nên màn hình lỗi không hiện.
 * Đặt ở đây vẫn không bắt được lỗi của ContentProvider (nó chạy trước cả
 * Application.onCreate), nhưng bắt được mọi thứ sau đó, kể cả lỗi lúc hệ
 * thống tạo MainActivity.
 */
class LawViewerApp : Application() {
    override fun onCreate() {
        super.onCreate()
        installCrashHandler(this)
    }
}
