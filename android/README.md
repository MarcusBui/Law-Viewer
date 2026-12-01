# Law Viewer — Android (APK)

Xem luật PDF / DOCX với cây đề mục Phần / Chương / Mục / Điều, giống ảnh mẫu
(VBHN 01/VBHN-VPQH, Bộ luật Hình sự 100/2015/QH13). Repo: MarcusBui/Law-Viewer.

## Mục tiêu: nhẹ, nhanh, chính xác

- **Nhẹ:** APK mặc định KHÔNG kèm ML Kit OCR (38 MB `.so` trong APK 40 MB của
  Tủ văn bản Android) và KHÔNG dùng Apache POI hay material-icons-extended.
  PDF trích text bằng PdfBox-Android (Java thuần, Apache-2.0), DOCX đọc thẳng
  `word/document.xml` bằng `ZipFile` (0 dependency).
- **Nhanh:** parse đề mục 1 lần lúc import, cache vào Room bảng `law_nodes` +
  text trích vào `files/txt_<id>.txt`; mở lại không parse lại. Danh sách luật
  paging 50/trang, tìm kiếm chạy SQL LIKE trên cột `searchText` đã foldVi
  (không dấu), debounce 200ms.
- **Chính xác:** trích text layer trước (PdfBox theo từng trang, DOCX giữ
  `w:pStyle` Heading1/2/3), regex đề mục chỉ là bước sau; bookmark PDF được
  dùng trước khi fallback sang regex. Header/footer chạy trang bị loại trước
  khi parse. OCR chỉ là fallback cho file scan, không dùng để đọc luật có chữ.

## 2 chế độ: mặc định nhẹ, bản có OCR nặng hơn

| Chế độ | Có gì | Khi nào dùng |
|---|---|---|
| Mặc định (APK base, module `:app`) | Trích text PDF/DOCX có chữ, parser đề mục, viewer 2 cột, tìm không dấu. KHÔNG có ML Kit. | Luật PDF/DOCX có chữ sẵn — đa số luật tải từ Cổng thông tin điện tử. |
| Có OCR (module `:feature_ocr`, dynamic feature on-demand) | Thêm ML Kit text-recognition 16.0.0 + `MlKitOcrEngine` (render trang → bitmap 2000px → xám/tăng tương phản → ML Kit Latin, chạy offline). | Chỉ khi mở file scan (PDF ảnh, trích text được < 20 ký tự chữ). |

Cách bật OCR: mở file scan → app báo rõ "File này là bản scan" → bấm "Bật OCR" →
app tải module `:feature_ocr` qua Play App Bundle (SplitInstall, xem
`OcrEngine.kt` / `OcrInstaller`) rồi OCR từng trang. Chưa cài module thì mọi lần
gọi OCR đều báo `OcrNotAvailableException` rõ ràng, không lặng lẽ trả text rỗng.

**Chạy thử module OCR ở local:** dynamic feature không tải được khi cài bằng file
APK thường. Dùng Android App Bundle + bundletool:
`bundletool build-apks --bundle=app-release.aab --output=app.apks --local-testing`
rồi `bundletool install-apks --apks=app.apks`. Hoặc cài qua Play Internal Sharing.

## "Nhờ Muse đọc hộ" — share thủ công qua chat, KHÔNG phải API tự động

Không có SDK nhúng chính thức của Muse để gọi từ app Android, nên app KHÔNG tự
gửi ảnh đi đâu và KHÔNG gọi API nào. Luồng thật, triển khai được:

1. **Nút chỉ hiện khi cần:** trong viewer, khi Điều đang xem trích text được ít
   ký tự (thân Điều < 50 ký tự chữ, hoặc luật đang ở trạng thái cần OCR) và file
   là PDF. Điều đọc ngon thì nút không hiện — không làm phiền user.
2. **Chụp đúng 1 trang:** bấm nút → app render trang PDF chứa Điều đang chọn
   (tìm theo tiêu đề Điều trong text từng trang, fallback trang 1) ra PNG 2000px
   bằng `PdfRenderer` (`PdfPageImage.kt`), lưu ở `cache/muse-help/trang-N.png`.
   Không bao giờ gửi cả file luật.
3. **Cảnh báo riêng tư 1 lần:** hộp thoại nói rõ chỉ gửi đúng trang này, cần
   mạng, ảnh sẽ đi qua app chat mà user chọn. User bấm "Tôi hiểu, chia sẻ trang
   này" mới tiếp tục; bấm Hủy thì dừng. Đã xác nhận 1 lần thì lần sau không hỏi lại
   (lưu ở SharedPreferences `muse_help_privacy_acknowledged`).
4. **Share sheet Android:** `ACTION_SEND` (ảnh PNG + prompt text) qua
   `Intent.createChooser` — user tự chọn Muse hoặc app chat khác để gửi.
   Prompt kèm theo (`MuseHelp.kt`) hướng dẫn Muse trả lại đúng từng chữ, giữ
   nguyên cấu trúc Phần/Chương/Điều ở dạng text thường để app parse lại được,
   chữ mờ thì ghi `[?]` chứ không đoán.
5. **Nhập kết quả từ Muse:** nút "Nhập kết quả từ Muse" (hiện cùng lúc với nút
   trên) mở hộp paste → user paste text Muse trả về → app chạy `parseOutline`
   ngay và hiện preview cây Điều (số mục, từng Điều) → chỉ khi user bấm **Lưu**
   thì mới ghi text + cây mới vào Room (`LawRepository.applyPastedPageText`,
   thay đúng đoạn text của Điều đang chọn, không sửa file PDF/DOCX gốc).
   Bấm Hủy thì không ghi gì cả.

## Cấu trúc

```
android/
  settings.gradle.kts / build.gradle.kts / gradle.properties
  app/                          # APK base (nhẹ, không ML Kit)
    build.gradle.kts            # Kotlin 1.9.24, AGP 8.5.2, Compose BOM 2024.06.00,
                                # compileSdk/target 34, minSdk 26, vn.lawviewer 1.0.0,
                                # Room 2.6.1 + Paging 3.3.2, PdfBox-Android 2.0.27.0
    src/main/java/vn/lawviewer/
      MainActivity.kt           # Không có ActivationScreen / license
      HomeScreen.kt             # Danh sách luật (paging + tìm không dấu)
      ViewerScreen.kt           # Viewer 2 cột (>=840dp) / đề mục trên + nội dung dưới
                                # + nút "Nhờ Muse đọc hộ" / "Nhập kết quả từ Muse"
      LawViewModel.kt           # Paging, import, viewer, OCR install, Muse help
      LawRepository.kt          # Import PDF/DOCX/TXT, cache outline, applyPastedPageText
      LawDatabase.kt            # Room: laws + law_nodes
      LawNode.kt / OutlineParser.kt   # Lõi: cây đề mục, giống hệt logic bản Windows
      DocxText.kt               # DOCX: ZipFile + document.xml, giữ w:pStyle Heading
      PdfText.kt                # PDF: PdfBox trích text theo trang + bookmark outline
      PdfPageImage.kt           # Render 1 trang PDF ra PNG (cho Muse đọc hộ)
      MuseHelp.kt               # Prompt + share intent + cảnh báo riêng tư 1 lần
      OcrEngine.kt              # Interface OCR + NoOcrEngine + OcrInstaller (SplitInstall)
      Model.kt                  # foldVi, LawDoc, ngày tháng (tái dùng từ TuVanBan)
      Theme.kt
    src/test/java/vn/lawviewer/
      OutlineParserTest.kt      # Test vàng BLHS: 1 Phần, 1 Chương, 3 Điều
  feature_ocr/                  # Dynamic feature on-demand (chỉ tải khi cần OCR)
    build.gradle.kts            # ML Kit text-recognition 16.0.0 — CHỈ ở đây
    src/main/java/vn/lawviewer/ocr/MlKitOcrEngine.kt
```

## Build / test

```bash
cd android
./gradlew testDebugUnitTest   # chạy OutlineParserTest (không cần máy/emulator)
./gradlew assembleDebug       # APK base (không OCR)
./gradlew bundleRelease       # AAB gồm base + feature_ocr on-demand
```

Ký release: dùng chung keystore với Tủ văn bản / QLHS qua biến môi trường
`KEYSTORE_FILE`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD`
(xem `app/build.gradle.kts` — giống TuVanBan-Android).

## Chưa làm / TODO

- Thêm cột hash SHA-256 vào bảng `laws` để chặn trùng file lúc import
  (hiện chỉ tính hash, chưa so trùng — xem `LawRepository.importLaw`).
- OCR lazy theo trang đang xem cho luật scan dài (hiện OCR hết các trang lúc
  user bấm "Bật OCR và đọc").
- Parser đề mục: test thêm trên các bộ luật khác (BLDS, BLTTHS, Luật Đất đai…)
  vì regex viết theo mẫu BLHS, biến thể `Điều 1a.` / ngắt dòng đã xử lý nhưng
  chưa kiểm chứng trên nhiều luật thật.
- "Nhờ Muse đọc hộ": v1.0 tìm trang chứa Điều theo tiêu đề; file scan chưa có
  đề mục thì gửi trang 1.
