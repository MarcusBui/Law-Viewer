# Law Viewer — Nghiên cứu thiết kế lại UX/UI

Ngày: 02/12/2026. Nguồn: skill `ui-ux-pro-max` (đã cài ở `~/workspace/custom-skills/`)
— tra cứu `--design-system` ("document reader legal tool minimal content-first"),
guidelines UX (`long form reading typography line length`), stack `jetpack-compose`,
và `references/pro-rules.md` (pre-delivery checklist). Soi UI hiện tại:
`android/.../Theme.kt`, `HomeScreen.kt`, `ViewerScreen.kt`, `windows/src/app.rs`.

Mockup xem trước: `ux-redesign/mockup.html` (Home mới + Viewer tablet + Viewer điện thoại).

## 1. Hướng thiết kế (skill gợi ý)

- **Pattern: Trust & Authority** — app pháp luật phải cho cảm giác đáng tin, rõ ràng, không màu mè.
- **Style: Accessible & Ethical** — tương phản cao, chữ tối thiểu 16px, hỗ trợ bàn phím +
  screen reader, hỗ trợ sáng + tối. Hợp với app nhà nước/pháp luật.
- **Màu skill gợi ý:** navy `#1E3A8A` + gold `#B45309` ("Authority navy + trust gold").
  **Quyết định: GIỮ XANH LÁ thương hiệu** (`Brand #1F5136`, icon `#17803A`) thay vì navy —
  vì đồng bộ với Tủ văn bản + icon Law Viewer đã có, user đã nhận diện màu này.
  Navy + gold chỉ là phương án thay thế nếu muốn cảm giác "tòa án" hơn.
- **Font skill gợi ý:** EB Garamond / Lato (phong cách luật, trang trọng, đáng tin).
  Áp dụng: UI giữ sans hệ thống (Roboto), **thân văn bản luật dùng serif** (Noto Serif —
  hỗ trợ đầy đủ dấu tiếng Việt, có thể bundle ~vài trăm KB hoặc dùng font hệ thống).
  Serif giúp đọc văn bản dài đỡ mỏi mắt hơn sans, giống văn bản giấy thật.
- **Tránh (skill):** emoji làm icon, gradient tím/hồng kiểu AI, màu hardcode từng màn hình.

## 2. Vấn đề của UI hiện tại (audit theo skill)

| # | Vấn đề | Mức | Nguồn skill |
|---|--------|-----|-------------|
| 1 | Chưa có dark mode (Android sáng-only; Windows egui mặc định tối — 2 bản lệch nhau) | Cao | Accessible & Ethical, pro-rules dark mode |
| 2 | Chữ body 15sp < 16px tối thiểu của skill; tiêu đề/metadata hardcode sp khắp nơi thay vì `MaterialTheme.typography` | Cao | Typography 16px+, stack: no hardcoded text style |
| 3 | Dòng nội dung trên tablet tràn full chiều rộng còn lại (~500dp+) — vượt 65–75 ký tự/dòng, đọc mỏi | Cao | UX: line length 65–75 chars |
| 4 | Hàng cây đề mục cao ~29dp < 48dp tối thiểu của Android → bấm trượt, khó chạm | Cao | Touch target 48dp |
| 5 | Không có TopAppBar: tiêu đề + tìm kiếm + nút Muse xếp chồng chiếm chỗ dọc; nút "← Về danh sách" nhỏ ở cuối màn hình (back phải ở trên, dễ thấy) | Trung bình | Navigation patterns |
| 6 | Màu dùng trực tiếp (`Muted`, `Ink`, `CardBorder`...) thay vì token ngữ nghĩa theo theme | Trung bình | Token-driven theming |
| 7 | Home: danh sách không có card/divider, không có chip trạng thái (scan), không đếm số luật, nút sắp xếp là TextButton khó thấy, không có trạng thái đang import | Trung bình | Layout & spacing, Forms & Feedback |
| 8 | Viewer: không có chỉnh cỡ chữ khi đọc, không có chế độ đọc (sáng/sepia/tối), không có tiến độ đọc, không có "về đầu trang" | Trung bình | Reading UX |
| 9 | Android cuộn liên tục tất cả Điều; Windows chỉ hiện 1 Điều đang chọn — 2 bản lệch nhau | Trung bình | Consistency |
| 10 | Danh sách Lazy không có `key` ổn định (item có thể nhảy khi paging) | Thấp | Stack: use key in Lazy |

## 3. Hệ token mới (áp cả Android + Windows)

**Màu (giữ xanh lá, thêm dark):**

| Token | Light | Dark |
|---|---|---|
| Primary (brand) | `#1F5136` | `#7BC8A4` (sáng lên để đủ tương phản 4.5:1 trên nền tối) |
| On Primary | `#FFFFFF` | `#062015` |
| Primary Container | `#E3F2EA` | `#163B27` |
| Background | `#F3F6F4` | `#101613` |
| Surface / Card | `#FFFFFF` | `#1B211D` |
| On Surface (chữ chính) | `#0F172A` | `#E8EDE9` |
| Muted (chữ phụ) | `#475569` (đậm hơn `#64748B` cũ cho đủ 4.5:1) | `#9AA79E` |
| Border | `#E2E8F0` | `#2C3831` |
| Accent (cảnh báo scan) | `#D98E04` | `#F2B544` |
| Danger | `#B42318` | `#F97066` |

**Type scale (dùng `MaterialTheme.typography`, không hardcode sp):**

| Vai trò | Trước | Sau |
|---|---|---|
| Tiêu đề màn hình | 22sp bold (hardcode) | `titleLarge` 22sp |
| Tiêu đề luật (viewer) | 20sp bold | `titleLarge` 22sp |
| Tiêu đề Điều | 17sp bold | `titleMedium` 18sp |
| Thân văn bản | 15sp / line 23sp (1.53) | **16sp / line 26sp (1.625)** + serif |
| Metadata | 13sp | `bodySmall` 13sp |
| Đề mục cây | 14–15sp | `bodyMedium` 15sp, row cao 48dp |

**Spacing:** nhịp 8dp (8/16/24/32). Radius: card 14dp, nút 12dp, chip 8dp.
**Touch target:** mọi hàng bấm được tối thiểu 48dp (Android), nút icon 48×48dp.

## 4. Màn hình chính (Home) — thiết kế lại

- **TopAppBar:** tiêu đề "Law Viewer" + số luật đã import (vd "12 văn bản") + nút tìm kiếm (icon) + nút sắp xếp (menu: Mới nhất / Tên A–Z).
- **Tìm kiếm:** ô tìm trong app bar (bấm mở rộng), giữ tìm không dấu như cũ.
- **Nút thêm file:** nút chính (Filled) "Thêm file PDF / DOCX" đặt cuối danh sách dạng FAB
  (nổi góc phải dưới) để không chiếm chỗ dọc; lúc đang import thì FAB đổi thành vòng xoay + toast tiến độ.
- **Mỗi luật là 1 card:** tiêu đề (2 dòng tối đa, ellipsis) + dòng metadata (số hiệu • ngày • cơ quan)
  + chip trạng thái: "SCAN — cần OCR" (màu Amber) hoặc "Đã đọc xong" (nếu có). Card có divider
  rõ ràng, bấm có ripple, hàng cao tối thiểu 72dp.
- **Trạng thái rỗng:** icon + "Chưa có văn bản nào" + nút thêm file (thay vì 1 dòng chữ xám).
- **Trạng thái lỗi import:** toast + dòng đỏ dưới card, không lặng lẽ mất file.

## 5. Màn hình xem luật (Viewer) — thiết kế lại

- **TopAppBar:** nút back "←" (về danh sách, đúng vị trí chuẩn) + tiêu đề luật (1 dòng, ellipsis)
  + actions: tìm trong luật (icon), cỡ chữ A-/A+ (menu), chế độ đọc (sáng/sepia/tối).
- **Đề mục (outline):**
  - Tablet (≥840dp): panel trái 320dp cố định, hàng cao 48dp, thụt lề theo cấp (0/12/24/36dp),
    mục đang chọn có nền `Primary Container` + vạch màu brand 3dp bên trái (không chỉ đổi màu chữ),
    Phần/Chương in đậm + chữ hoa nhỏ (label 12sp, tracking rộng).
  - Điện thoại: outline thành NavigationDrawer (vuốt từ trái hoặc bấm icon ☰), không còn chiếm
    220dp cố định trên màn hình.
  - Thêm ô tìm trong đề mục ngay trên panel (đã có — giữ lại).
- **Nội dung:**
  - Giới hạn bề rộng **tối đa 680dp, căn giữa** (đúng 65–75 ký tự/dòng) thay vì tràn full.
  - Thân 16sp/26sp, serif (Noto Serif), căn đều 2 bên (justify) như cũ.
  - Tiêu đề Điều 18sp bold + khoảng cách trên 24dp / dưới 8dp, divider mảnh giữa các Điều.
  - Thanh tiến độ đọc mảnh (2dp, màu brand) dưới app bar + nút "về đầu trang" (FAB nhỏ) khi cuộn xa.
  - Chế độ đọc: Sáng / Sepia (nền `#FDF6E3`, chữ `#433422`) / Tối — áp cho cả vùng nội dung.
  - Cỡ chữ đọc: 3 mức (15/16/18sp) lưu theo máy, đổi ngay không cần mở lại luật.
- **Nút "Nhờ Muse đọc hộ":** giữ nguyên vị trí + logic hiện khi cần, nhưng đặt trong 1 card
  cảnh báo riêng (icon + text 13sp) thay vì trôi giữa màn hình; nút chính Filled, nút phụ Outlined.
- **Dialogs (scan / riêng tư / paste):** giữ nội dung, chuẩn hóa theo Material 3 — tiêu đề 20sp,
  nút chính Filled bên phải, nút hủy TextButton, icon cảnh báo ở tiêu đề dialog riêng tư.

## 6. Bản Windows — đồng bộ

- **Hiện 1 Điều → cuộn liên tục tất cả Điều** như Android (cùng `section_lines`), bấm cây đề mục
  thì cuộn tới Điều đó thay vì đổi trang nội dung. Đọc liền mạch hơn, không mất ngữ cảnh.
- **Cùng token màu + type scale** (egui: style `Visuals` light/dark + font size tương ứng).
- **Thêm dark/light toggle** (egui mặc định tối — cần 1 nút chuyển, lưu theo máy).
- **Giữ status bar dưới** (đã có, tốt) + thêm thanh tiến độ đọc nếu dễ.

## 7. Lộ trình làm (theo thứ tự, mỗi phase xong mới sang phase sau)

1. **Phase 1 — Token + chữ (rủi ro thấp, làm trước):** semantic color tokens light/dark,
   type scale qua `MaterialTheme.typography`, body 16sp/26sp + giới hạn 680dp, hàng đề mục 48dp,
   Muted đậm lên `#475569`. Không đổi bố cục → khó vỡ UI.
   **✅ ĐÃ LÀM 02/12/2026** (Theme.kt + HomeScreen.kt + ViewerScreen.kt; thân văn bản dùng
   `FontFamily.Serif` hệ thống, chưa bundle font riêng).
2. **Phase 2 — Home mới:** TopAppBar + card list + chip scan + empty state + FAB import.
   **✅ ĐÃ LÀM 02/12/2026** (commit ef9b11bf: HomeScreen.kt + LawViewModel `lawCount`/
   `importing`/`setSort`; Lazy dùng `itemKey` theo id). Khác mockup 1 chỗ: ô tìm giữ
   luôn hiển thị dưới app bar (không bấm mở rộng) vì là cách tìm luật chính trên tablet.
3. **Phase 3 — Viewer mới:** TopAppBar (back + actions) + drawer trên điện thoại + chế độ đọc
   (sáng/sepia/tối) + cỡ chữ + thanh tiến độ + về đầu trang.
   **✅ ĐÃ LÀM 02/12/2026** (commit ef9b11bf: ViewerScreen.kt + LawViewModel `ReadingTheme`,
   `readingFontSize`/`readingTheme` lưu SharedPreferences `lawviewer_prefs`). Khác mockup
   1 chỗ: không có icon tìm riêng trên app bar — ô "Tìm trong đề mục" nằm ngay trên
   panel/drawer đề mục (bấm ☰ trên điện thoại là tới ô tìm).
4. **Phase 4 — Dark mode đầy đủ:** kiểm tra tương phản 4.5:1 từng token ở cả 2 theme.
5. **Phase 5 — Windows:** cuộn liên tục + cùng token + toggle sáng/tối.

## 8. Checklist trước khi giao (theo skill pro-rules)

- [ ] Không emoji làm icon; icon 1 họ, 1 độ dày nét; icon có nghĩa phải có content description.
- [ ] Mọi thứ bấm được ≥48dp, có ripple/press feedback trong 80–150ms, không đổi layout khi bấm.
- [ ] Tương phản chữ ≥4.5:1 ở cả sáng và tối (kiểm tra riêng từng theme).
- [ ] Test ở 360dp (điện thoại nhỏ), 840dp (tablet), dọc + ngang; safe area không bị che.
- [ ] Nhịp spacing 8dp; nội dung dài không tràn full trên tablet (680dp max).
- [ ] Dynamic Type / cỡ chữ hệ thống lớn nhất không vỡ layout; reduced-motion được tôn trọng.
- [ ] Màu không phải chỉ báo duy nhất (scan có cả chip chữ, mục chọn có cả vạch + nền).
