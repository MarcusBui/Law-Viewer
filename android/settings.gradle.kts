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
    }
}
rootProject.name = "LawViewer"
include(":app")
// KHÔNG còn module :feature_ocr: dynamic feature + Play Core từng gây crash lúc
// mở khi cài APK lẻ (commit bad48f35 đã tắt để chẩn đoán, user xác nhận mở được).
// OCR giờ dùng ML Kit unbundled qua Play Services, nằm ngay trong :app
// (xem OcrEngine.kt + PlayServicesOcrEngine.kt).
