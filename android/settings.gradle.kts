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
// TẠM TẮT để chẩn đoán crash lúc mở: module OCR tách riêng, chỉ tải khi cần
// (xem OcrEngine.kt + README.md). APK mặc định (base) KHÔNG chứa ML Kit;
// module này là dynamic feature on-demand.
// include(":feature_ocr")
