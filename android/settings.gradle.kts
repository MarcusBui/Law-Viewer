pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
        // JitPack: Tesseract4Android (cz.adaptech.tesseract4android:4.9.0)
        // chỉ phát hành ở đây, không có trên Maven Central.
        maven("https://jitpack.io")
    }
}
rootProject.name = "LawViewer"
include(":app")
// KHÔNG còn module :feature_ocr: dynamic feature + Play Core từng gây crash lúc
// mở khi cài APK lẻ (commit bad48f35 đã tắt để chẩn đoán, user xác nhận mở được).
// OCR giờ dùng Tesseract 5 + `vie` (TesseractOcrEngine.kt), ML Kit chỉ làm
// fallback — xem OcrEngine.kt.
