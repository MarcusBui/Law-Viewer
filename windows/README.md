# Law Viewer — Windows

Xem văn bản luật PDF / DOCX có cây đề mục Phần / Chương / Mục / Điều,
giao diện 2 cột như ảnh mẫu (trái: cây đề mục, phải: nội dung từng Điều).
Rust + egui/eframe 0.29.1, offline, không license/khóa kích hoạt.

Giao diện làm lại 02/12/2026: 3 chế độ đọc Sáng / Sepia / Tối, cỡ chữ
14–20 lưu theo máy, thân serif (Georgia), nội dung tối đa 680px căn giữa,
kéo-thả file vào cửa sổ để mở, Ctrl+O mở hộp chọn file. Bản release
không hiện cửa sổ cmd kèm theo.

## 2 bản build

### 1. Bản OCR (bản phát hành — CI build sẵn, khuyên dùng)

```sh
cargo build --release --features ocr
```

- Thêm feature `ocr`: giữ code OCR từ TuVanBan-PC — pdfium render tối đa
  4 trang (đầu, 2, 3, cuối) thành ảnh rồi chạy Tesseract PSM 3, fallback PSM 6.
- CI đóng gói sẵn ZIP gồm `law-viewer.exe` + `pdfium.dll` + `HUONG-DAN.txt`.
- Cần thêm: Tesseract đã cài 1 lần trên máy (UB Mannheim,
  github.com/UB-Mannheim/tesseract/wiki, lúc cài tick ngôn ngữ
  Vietnamese). Chưa cài thì app báo rõ + có nút mở thẳng trang tải.
- Code OCR tách qua trait `OcrEngine` (`src/extract.rs`) để sau này thay
  bằng WinRT OCR có sẵn của Windows mà không sửa app.

### 2. Bản nhẹ (mặc định) — chỉ dùng khi dev / không cần OCR

```sh
cargo build --release
```

- Chỉ trích text có sẵn trong PDF (pdf-extract) / DOCX (đọc `word/document.xml`).
- Không kèm Tesseract, không kèm pdfium.dll. Exe nhẹ (~7 MB).
- File scan (trích text được < 50 ký tự) sẽ được báo rõ là bản scan,
  cần mở bằng bản OCR — app không lặng lẽ trả text rỗng.

## Dùng

1. Bấm **Mở file PDF / DOCX**, chọn file luật — hoặc kéo-thả file vào
   cửa sổ, hoặc bấm Ctrl+O.
2. Cây đề mục bên trái: bấm Phần/Chương để gập/mở, bấm Điều để xem nội dung.
3. Ô **Tìm** trên thanh top: gõ không dấu cũng được (vd `dieu 1`, `nhiem vu`).
4. Tick **Xem toàn văn** để xem hết thay vì chỉ Điều đang chọn.
5. Chế độ đọc **Sáng / Sepia / Tối** + cỡ chữ **A- / A+** (14–20) ở góc
   phải thanh top — lưu theo máy (`%APPDATA%\LawViewer\settings.txt`).
6. Thanh trạng thái dưới cho biết đang ở Điều mấy / tổng số Điều + OCR bật/tắt.

## Hỏi Gemini (như bản Android)

Nút **“✦ Hỏi Gemini”** luôn hiện khi đã mở file PDF: bấm là app tự gửi
ảnh 1 trang PDF đang xem tới API Gemini và tự lấy kết quả về — không cần
share qua chat rồi paste lại như luồng “Nhờ Muse đọc hộ”.

- Nhập số trang theo file PDF gốc (ô “Trang:” cạnh nút) — app chưa map
  Điều→số trang.
- Key API Gemini nhập 1 lần trong app, lưu trên máy
  (`%APPDATA%\LawViewer\settings.txt`, dòng `gemini_api_key=`), chỉ gửi
  tới API của Google. Lấy key miễn phí tại Google AI Studio
  (aistudio.google.com → Get API key). Bấm “Đổi key” để nhập key khác.
- Model chính `gemini-3.8-flash`, dự phòng `gemini-3.5-flash-lite` khi
  quá tải/chậm (tự thử lại tối đa 2 lần/model, như bản Android).
- Xem kết quả + preview cây Điều trong dialog, bấm **“Lưu vào luật”**
  mới ghi (chỉ thay mục đang xem), “Hủy” thì không ghi gì.
- Cần mạng. Chỉ gửi được file PDF (DOCX/TXT thì copy text rồi gửi cho
  Muse). Xuất ảnh trang cần bản OCR (pdfium render) — bản nhẹ thì nút
  sẽ báo rõ.

## Nhờ Muse đọc hộ (luồng thủ công qua chat — KHÔNG phải API tự động)

Không có SDK nhúng chính thức của Muse, nên app **không tự gửi gì đi
đâu cả**. Đây là luồng share thủ công:

1. Nút **“Nhờ Muse đọc hộ”** chỉ hiện khi trang đang xem trích text được
   rất ít chữ (file scan khó / OCR local độ tin cậy thấp).
2. Bấm nút → app hiện cảnh báo riêng tư 1 lần trong phiên: chỉ gửi đúng
   1 trang này, cần mạng để bồ tự gửi trong chat. Bồ xác nhận mới tiếp tục.
3. App xuất trang đó ra PNG + tạo file `prompt-gui-muse.txt` kèm theo
   (hướng dẫn Muse trả lại đúng text + cây Điều ở định dạng text thường
   để parser dùng lại được), rồi mở thư mục chứa 2 file để bồ gửi cho
   Muse trong chat. PNG chỉ lưu ở thư mục tạm trên máy bồ.
   - Xuất PNG cần bật feature `ocr` (pdfium render trang). Bản nhẹ không
     có ocr thì bấm nút sẽ báo rõ “cần bật ocr để xuất ảnh”.
   - Nhập số trang theo file PDF gốc — app chưa map Điều→số trang.
4. **Nhập kết quả từ Muse:** paste text Muse trả về → bấm “Xem trước
   cây Điều” để kiểm tra → bấm **“Lưu vào cache”** mới ghi (chỉ thay mục
   đang xem). Xem trước không ghi gì.

## Kiểm tra

```sh
cargo test    # test parser đề mục (mẫu BLHS), DOCX heading, fold_vi, Muse assist
cargo check   # kiểm tra biên dịch (bản nhẹ)
cargo check --features ocr   # kiểm tra cả bản OCR
```

## Cách parser đề mục hoạt động

- DOCX: ưu tiên heading style `w:pStyle` (Heading1/2/3) trong
  `word/document.xml`; không có style thì fallback regex.
- PDF: regex trên text đã trích: `Phần thứ nhất`, `Chương I`, `Mục 1.`,
  `Điều 1.` (cả biến thể `ĐIỀU 1.`, `Điều 1a.`), Khoản `1. ...`, Điểm `a) ...`.
- Header/footer chạy trang ("VĂN PHÒNG QUỐC HỘI", "CỘNG HÒA XÃ HỘI...",
  số trang, "Hà Nội, ngày ...") bị loại trước khi parse.
- Outline + text được parse **1 lần lúc mở file** và cache; giao diện chỉ
  vẽ từ cache, không parse lại mỗi frame (luật dài ~300 Điều vẫn nhanh).

## Giới hạn hiện tại (khung 0.1.0)

- Viewer chỉ hiện text đã trích, chưa render trang PDF thành ảnh để xem;
  chưa map Điều → số trang (pdf-extract trả text toàn văn, không có ranh
  giới trang). Chỉ tính năng "Nhờ Muse đọc hộ" mới render 1 trang ra PNG
  (cần feature `ocr`).
- OCR chỉ 4 trang đầu/cuối để lấy metadata — chưa OCR cả bộ luật scan
  (chậm, không hợp cho luật dài).
- Chưa lưu thư viện nhiều file / tìm toàn văn qua nhiều luật (sẽ làm sau,
  theo cùng mẫu Room + Paging của bản Android).
