plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.kapt")
}

android {
    namespace = "vn.lawviewer"
    compileSdk = 34

    defaultConfig {
        applicationId = "vn.lawviewer"
        minSdk = 26
        targetSdk = 34
        versionCode = 1
        versionName = "1.0.0"
        // Tesseract4Android kèm .so native cho 4 ABI; chỉ giữ ARM (máy thật)
        // để APK nhẹ — bỏ x86/x86_64 (chỉ có trên giả lập).
        ndk {
            abiFilters += listOf("arm64-v8a", "armeabi-v7a")
        }
    }

    // KHÔNG còn dynamic feature: :feature_ocr + Play Core từng gây crash lúc mở
    // khi cài APK lẻ (đã xác nhận ở commit bad48f35). OCR giờ là Tesseract 5 +
    // `vie` (TesseractOcrEngine.kt), nằm ngay trong module này; ML Kit chỉ làm
    // fallback (PlayServicesOcrEngine.kt).

    signingConfigs {
        create("release") {
            val ksPath = System.getenv("KEYSTORE_FILE")
            if (!ksPath.isNullOrBlank()) {
                storeFile = file(ksPath)
                storePassword = System.getenv("KEYSTORE_PASSWORD")
                keyAlias = System.getenv("KEY_ALIAS")
                keyPassword = System.getenv("KEY_PASSWORD")
            }
        }
    }
    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
            if (!System.getenv("KEYSTORE_FILE").isNullOrBlank()) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
    buildFeatures {
        compose = true
    }
    composeOptions {
        kotlinCompilerExtensionVersion = "1.5.14"
    }
    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.06.00")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")
    // KHÔNG dùng material-icons-extended (jar ~36 MB trước khi shrink) — chỉ dùng
    // icon mặc định của compose ui / text, để APK nhẹ.
    implementation("androidx.activity:activity-compose:1.9.0")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.2")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.2")
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")
    implementation("androidx.room:room-runtime:2.6.1")
    implementation("androidx.room:room-ktx:2.6.1")
    implementation("androidx.room:room-paging:2.6.1")
    kapt("androidx.room:room-compiler:2.6.1")
    implementation("androidx.paging:paging-runtime-ktx:3.3.2")
    implementation("androidx.paging:paging-compose:3.3.2")
    // Trích text PDF theo trang (Java thuần, Apache-2.0, không kèm .so OCR).
    // KHÔNG dùng PdfRenderer để trích text — PdfRenderer chỉ render bitmap, không
    // trích được text layer. Xem PdfText.kt.
    implementation("com.tom-roush:pdfbox-android:2.0.27.0")
    // OCR chính: Tesseract 5 + model tiếng Việt `vie` (TesseractOcrEngine.kt).
    // ML Kit Latin KHÔNG có model tiếng Việt nên đọc luật scan rất kém (mất/sai
    // dấu) — đã đo thực tế trên Tab A11. Tesseract `vie` là engine offline tốt
    // nhất cho văn bản in tiếng Việt, giống bản Windows.
    // Tesseract4Android 4.9.0 = Tesseract 5.5.1, hỗ trợ 16 KB page size của
    // Android 15, minSdk 21; phát hành qua JitPack (xem settings.gradle.kts).
    implementation("cz.adaptech.tesseract4android:tesseract4android:4.9.0")
    // OCR dự phòng: ML Kit bản "unbundled" qua Google Play Services
    // (xem PlayServicesOcrEngine.kt) — chỉ dùng khi Tesseract chưa sẵn sàng
    // (vd không tải được vie.traineddata). Artifact chỉ ~52 KB thin client.
    // Bản cũ dùng ML Kit bundled trong dynamic feature :feature_ocr + Play Core
    // (SplitInstall) đã gây crash lúc mở app khi cài APK lẻ — bỏ hẳn, xem
    // OcrEngine.kt. Không còn Play Core, không còn dynamic feature.
    implementation("com.google.android.gms:play-services-mlkit-text-recognition:19.0.2")
    // play-services-basement đi kèm transitively qua ML Kit unbundled (18.9.0),
    // không cần khai riêng nữa.
    // KHÔNG có Apache POI, KHÔNG có thư viện license/khóa kích hoạt.
    testImplementation("junit:junit:4.13.2")
    testImplementation("androidx.room:room-testing:2.6.1")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.8.1")
    // org.json thật cho unit test: org.json trong android.jar chỉ là stub
    // (mọi hàm ném "Stub!") nên test parse JSON Gemini rớt dù code đúng.
    testImplementation("org.json:json:20240303")
}
