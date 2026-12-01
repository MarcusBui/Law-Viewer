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
// Module OCR tách riêng, chỉ tải khi cần (xem OcrEngine.kt + README.md).
// APK mặc định (base) KHÔNG chứa ML Kit; module này là dynamic feature on-demand.
include(":feature-ocr")
