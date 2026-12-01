# Law Viewer — Kiến trúc chốt (chuẩn bị, chưa đẩy lên GitHub)

Repo: MarcusBui/Law-Viewer (public, tạo 01/12/2026, lúc đọc chỉ có .gitattributes).
Yêu cầu user 01/12/2026: 02 bản APK + EXE, xem file văn bản luật PDF và DOCX,
cây đề mục như ảnh mẫu (trái: Phần/Chương/Điều, phải: nội dung), nhẹ, nhanh, chính xác.
Ảnh mẫu: VBHN 01/VBHN-VPQH, Bộ luật Hình sự 100/2015/QH13 (sửa 12/2017/QH14).

## Quyết định kiến trúc

- EXE Windows: Rust egui/eframe 0.29.1, tái dùng TuVanBan-PC (bản tvb-pc-ocr-merge/work).
  Giữ: Cargo.toml (bỏ ed25519/machine-uid/license nếu Law Viewer không cần khóa),
  extract.rs pdf_text()/bind_pdfium()/ocr 4 trang đầu-cuối, model.rs fold_vi,
  store.rs load/save + .bak/corrupt-rename, start_analysis thread+mpsc.
  Bỏ nếu chỉ đọc luật có chữ: Tesseract portable + pdfium.dll
  (exe ~7 MB thay vì bộ cài 40 MB). Chỉ giữ pdfium khi cần render trang / OCR scan.
- APK Android: Kotlin + Jetpack Compose, tái dùng TuVanBan-Android (tvb-room, Room).
  Giữ: RoomDb + DocRepository (Room 2.6.1 + Paging 3.3.2, pageSize 50),
  Store.kt lưu file, Model.kt foldVi/haystack, Extractor.docxText() (zip + document.xml,
  0 dependency, không dùng Apache POI), DocParser metadata đầu văn bản.
  Bỏ: ML Kit OCR (38,37 MB trong APK 40 MB; bỏ xong còn ~3 MB dex) + split ABI.
  PDF text: PdfRenderer hiện tại KHÔNG trích được text, chỉ render bitmap để OCR
  trang đầu/cuối — phải thêm trích text theo trang (PdfBox-Android / MuPDF / pdfium),
  OCR chỉ fallback cho PDF scan.
- Không dùng stack Python PB434 nguyên bản (145 MB, PyInstaller bung %TEMP% mỗi lần
  mở, thiếu model ONNX + tesseract.exe). Chỉ học pipeline PB434:
  trích text trước (PyMuPDF bên PB434) → thiếu mới OCR 35% đầu trang 1 → heuristic
  số hiệu/ngày/cơ quan → phân loại. Đã áp kiểu này vào TuVanBan-PC PR #3.

## Parser đề mục — phần lõi, viết mới cả 2 bản

Cấp (theo thứ tự): Phần > Chương > Mục > Điều > Khoản > Điểm.
Regex (chạy trên text đã trích, sau khi loại header/footer chạy trang
"VĂN PHÒNG QUỐC HỘI", "CỘNG HÒA XÃ HỘI CHỦ NGHĨA VIỆT NAM", số trang):
- Phần: `^Phần thứ (nhất|hai|ba|tư|năm|[IVX]+|\d+)` + dòng tên IN HOA ngay sau
  vd: "Phần thứ nhất" / "NHỮNG QUY ĐỊNH CHUNG"
- Chương: `^Chương ([IVX]+|\d+)\b` + tên IN HOA sau, vd "Chương I" / "ĐIỀU KHOẢN CƠ BẢN"
- Mục: `^Mục (\d+)\.?\s+`
- Điều: `^Điều (\d+[a-z]?)\.\s+(.+)$` — biến thể: "ĐIỀU 1.", "Điều 1a.", ngắt dòng
  giữa số và tên; test vàng trên BLHS 100/2015 (Điều 1. Nhiệm vụ của Bộ luật Hình sự,
  Điều 2. Cơ sở của trách nhiệm hình sự, Điều 3. Nguyên tắc xử lý, … Điều 22. Phòng vệ chính đáng)
- Khoản: `^(\d+)\.\s+` trong thân Điều; Điểm: `^[a-z]\)\s+`
- DOCX: không dùng text phẳng — đọc `w:pStyle` Heading1/2/3 + `w:numPr` trong
  word/document.xml trước, regex trên chỉ là fallback khi file không có style.
- PDF: trích text theo từng trang (pdfium) để map Điều → số trang; pdf-extract
  hiện tại trả text toàn văn không có ranh giới trang nên không map được.

## Luồng xử lý (chung 2 bản)

1. Import file → SHA-256 chống trùng → copy vào thư mục lưu trữ.
2. Trích text 1 lần: PDF text layer trước, DOCX xml trước; chỉ OCR khi text < ngưỡng
   (scan) và chỉ OCR trang cần thiết, không OCR cả bộ luật.
3. Parse đề mục → lưu cache (outline JSON / bảng Room `law_nodes` + text theo Điều),
   parse lại chỉ khi file đổi hash.
4. Viewer 2 cột: trái LazyColumn cây đề mục (expand/collapse, bấm → nhảy tới Điều),
   phải nội dung theo trang/Điều, render lazy trang đang xem, cache 2–3 trang.
   Tìm trong luật: index theo Điều + highlight + nhảy tới kết quả.
5. Không parse lại mỗi lần mở, không đọc hết file vào RAM lúc khởi động,
   không clone danh sách mỗi frame (bài học từ TuVanBan-PC: filtered_indices +
   haystack clone mỗi frame sẽ lag với luật dài ~300 Điều).

## Cấu trúc repo đề xuất (chưa tạo trên GitHub)

```
Law-Viewer/
  android/   # Kotlin/Compose, appId đề xuất vn.lawviewer, minSdk 26
  windows/   # Rust egui/eframe, Inno Setup, không kèm Tesseract/pdfium mặc định
  shared/
    parser-spec.md   # regex + test vàng BLHS (file này là bản nháp)
    samples/         # KHÔNG commit file luật có bản quyền ngoài phạm vi dùng riêng
  README.md
```

## OCR — chốt lại sau khi user hỏi (01/12 14:49)

OCR KHÔNG bỏ hẳn. Bỏ khỏi bộ cài mặc định thôi: luật có chữ sẵn trích text trực
tiếp, file scan mới cần OCR. Windows: feature `ocr` optional (Tesseract/pdfium),
Android: module OCR tách riêng (ML Kit). Khi mở file scan, app báo rõ cần bật OCR.
Thêm nút "Nhờ Muse đọc hộ" (user chốt 01/12 14:52): chỉ hiện khi trang khó/OCR
local yếu; xuất đúng trang đó ra PNG, cảnh báo riêng tư + cần mạng, user xác nhận
mới share qua chat cho Muse; có "Nhập kết quả từ Muse" (paste text → parse_outline
lại → preview → user bấm Lưu mới ghi). Không có SDK/API nhúng Muse chính thức,
đây là luồng share thủ công qua chat, không tự động.

## Chưa chốt — cần user trả lời (đã hỏi bằng options 01/12)

- Làm khung luôn hay chốt thêm 1 ý?
- Law Viewer có cần khóa kích hoạt như Tủ văn bản (TVB1) / QLHS (QLHS1) không,
  hay mở tự do như PB434 (không có license)?
- Nguồn luật: user tự đưa file PDF/DOCX vào app, hay app kèm sẵn bộ luật nào?
- PDF scan có cần OCR không, hay chỉ luật có chữ sẵn là đủ?
