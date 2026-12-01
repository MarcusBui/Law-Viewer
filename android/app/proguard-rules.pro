# Giữ tên class OCR để app load bằng reflection khi module feature-ocr đã cài.
-keep class vn.lawviewer.ocr.MlKitOcrEngine { *; }
-keep class vn.lawviewer.OcrEngine { *; }
# PdfBox-Android
-keep class com.tom_roush.pdfbox.** { *; }
-dontwarn com.tom_roush.pdfbox.**
