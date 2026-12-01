# Giữ interface OCR (engine nằm ngay trong module app, tham chiếu trực tiếp,
# không còn load bằng reflection — không cần keep tên class riêng nữa).
-keep class vn.lawviewer.OcrEngine { *; }
# PdfBox-Android
-keep class com.tom_roush.pdfbox.** { *; }
-dontwarn com.tom_roush.pdfbox.**
