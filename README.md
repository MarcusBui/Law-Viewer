# Law Viewer

Xem văn bản luật PDF / DOCX có cây đề mục Phần / Chương / Mục / Điều,
giao diện 2 cột: trái là cây đề mục, phải là nội dung từng Điều.
Nhẹ, nhanh, chính xác — trích text có sẵn trước, OCR chỉ làm fallback cho file scan.

Khung 0.1.0, làm ngày 01/12/2026.

## 2 bản

| Bản | Thư mục | Stack | Ghi chú |
|---|---|---|---|
| APK (Android) | `android/` | Kotlin + Jetpack Compose, Room + Paging | `vn.lawviewer`, minSdk 26. OCR chính là Tesseract 5 + `vie` (ML Kit chỉ làm fallback). |
| EXE (Windows) | `windows/` | Rust + egui/eframe 0.29.1 | Không Tesseract/pdfium.dll trong bản nhẹ. |

Xem chi tiết từng bản trong `android/README.md` và `windows/README.md`.

## Nguyên tắc chung

- **Trích text trước, OCR sau:** PDF/DOCX có chữ sẵn thì trích thẳng text,
  chính xác 100%, không OCR. File scan (trích được rất ít chữ) mới cần OCR.
- **OCR là optional, không bỏ hẳn:** Windows dùng feature `ocr`
  (Tesseract + pdfium), Android dùng Tesseract 5 + `vie` (ML Kit chỉ làm
  fallback — ML Kit Latin không có model tiếng Việt nên đọc scan rất kém).
  Dữ liệu `vie` (531 KB) tải lần đầu khi OCR, không dynamic feature — bản
  dynamic feature cũ gây crash lúc mở khi cài APK lẻ nên đã bỏ.
  Bản mặc định nhẹ: EXE ~7 MB, APK ~3 MB code (không tính tài nguyên).
- **Parser đề mục viết mới cả 2 bản:** regex Phần thứ nhất / Chương I / Mục /
  Điều 1. (cả `ĐIỀU 1.`, `Điều 1a.`), DOCX ưu tiên heading `w:pStyle`.
  Parse 1 lần lúc import/mở file rồi cache, không parse lại mỗi lần mở.
- **Nhờ Muse đọc hộ:** nút chỉ hiện khi trang khó, OCR local đọc không ra.
  Xuất đúng 1 trang ra PNG, user xác nhận (cảnh báo riêng tư + cần mạng) mới
  share qua chat cho Muse; nhập kết quả về thì duyệt preview rồi mới lưu.
  Đây là luồng share thủ công qua chat, không phải API tự động, không có SDK nhúng.

## Kiến trúc

Chi tiết trong `ARCHITECTURE.md` — tái dùng code từ TuVanBan-PC (egui, pdf-extract,
docx zip, fold_vi) và TuVanBan-Android (Room, Paging, docx nhẹ, metadata parser),
học pipeline trích-text-trước của PB434 v8.5.0 (không bê nguyên stack Python 145 MB).

## Kiểm tra

- Windows: `cd windows && cargo test` — 17/17 đậu trên Linux (01/12/2026),
  gồm test vàng BLHS: đúng 1 Phần, 1 Chương, 3 Điều.
- Android: parser đã kiểm chứng bằng mô phỏng trên text BLHS mẫu (đúng 1 Phần,
  1 Chương, 3 Điều). `./gradlew testDebugUnitTest` chưa chạy được trên máy
  Linux này (không có Java) — chạy trên máy có JDK 17 / CI.
