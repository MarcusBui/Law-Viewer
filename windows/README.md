# Law Viewer — Windows

Xem văn bản luật PDF / DOCX có cây đề mục Phần / Chương / Mục / Điều,
giao diện 2 cột như ảnh mẫu (trái: cây đề mục, phải: nội dung từng Điều).
Rust + egui/eframe 0.29.1, offline, không license/khóa kích hoạt.

## 2 bản build

### 1. Bản nhẹ (mặc định) — khuyên dùng cho luật có chữ sẵn

```sh
cargo build --release
```

- Chỉ trích text có sẵn trong PDF (pdf-extract) / DOCX (đọc `word/document.xml`).
- Không kèm Tesseract, không kèm pdfium.dll. Exe nhẹ (~7 MB).
- File scan (trích text được < 50 ký tự) sẽ được báo rõ là bản scan,
  cần mở bằng bản OCR — app không lặng lẽ trả text rỗng.

### 2. Bản OCR — cho file scan

```sh
cargo build --release --features ocr
```

- Thêm feature `ocr`: giữ code OCR từ TuVanBan-PC — pdfium render tối đa
  4 trang (đầu, 2, 3, cuối) thành ảnh rồi chạy Tesseract PSM 6, fallback PSM 3.
- Cần thêm: file `pdfium.dll` (bản win-x64, github.com/bblanchon/pdfium-binaries)
  đặt cạnh exe, và Tesseract đã cài (tick ngôn ngữ Vietnamese).
- Bộ cài nặng hơn hẳn (~40 MB khi kèm Tesseract portable + pdfium.dll,
  theo số đo cũ của TuVanBan-PC) — chỉ dùng khi thật sự cần đọc file scan.
- Code OCR tách qua trait `OcrEngine` (`src/extract.rs`) để sau này thay
  bằng WinRT OCR có sẵn của Windows mà không sửa app.

## Dùng

1. Bấm **Mở file PDF / DOCX**, chọn file luật.
2. Cây đề mục bên trái: bấm Phần/Chương để gập/mở, bấm Điều để xem nội dung.
3. Ô **Tìm**: gõ không dấu cũng được (vd `dieu 1`, `nhiem vu`).
4. Tick **Xem toàn văn** để xem hết thay vì chỉ Điều đang chọn.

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
