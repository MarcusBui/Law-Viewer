plugins {
    id("com.android.dynamic-feature")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "vn.lawviewer.ocr"
    compileSdk = 34

    defaultConfig {
        minSdk = 26
        // KHÔNG đặt targetSdk ở module dynamic-feature: AGP không cho
        // (Unresolved reference: targetSdk) — targetSdk lấy từ module app.
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
}

dependencies {
    implementation(project(":app"))
    // ML Kit CHỈ nằm ở module này — APK base không chứa nó.
    // ML Kit text-recognition 16.0.0 kéo theo ~38 MB .so (x86/x86_64/arm64/armeabi),
    // đó là lý do module này phải tách riêng và chỉ tải khi user mở file scan.
    implementation("com.google.mlkit:text-recognition:16.0.0")
    // ML Kit cần số phiên bản Play Services (@integer/google_play_services_version)
    // trong manifest gộp — thêm tường minh vì dependency bắc cầu không kéo nó về
    // trong module dynamic-feature (lỗi AAPT trên CI).
    implementation("com.google.android.gms:play-services-basement:18.5.0")
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")
}
