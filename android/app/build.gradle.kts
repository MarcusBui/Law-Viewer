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
    }

    // TẠM TẮT để chẩn đoán crash lúc mở (xem settings.gradle.kts):
    // module OCR là dynamic feature on-demand — đây là điểm khác biệt duy nhất
    // về "cốt" so với Tủ văn bản (không có dynamic feature). Nếu tắt nó mà app
    // mở được thì đúng nó là nguyên nhân, sẽ tính lại cách đóng gói OCR
    // (vd: gộp thẳng vào APK hoặc fusing=true) thay vì dynamic feature.
    // dynamicFeatures += ":feature_ocr"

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
    // Tải dynamic feature :feature_ocr qua Play (SplitInstall). Thư viện nhỏ, chỉ
    // để gọi API tải module — KHÔNG chứa model OCR, không nặng như ML Kit.
    implementation("com.google.android.play:core:1.10.3")
    // Cần cho manifest gộp của dynamic-feature :feature_ocr: ML Kit khai báo
    // meta-data com.google.android.gms.version = @integer/google_play_services_version,
    // nhưng dependency implementation của module feature KHÔNG hiện ra ở bước link
    // resource của module base (lỗi AAPT trên CI dù feature_ocr đã có basement).
    // Basement chỉ là code Java/Kotlin, không có .so nên APK base vẫn nhẹ.
    implementation("com.google.android.gms:play-services-basement:18.5.0")
    // KHÔNG có ML Kit ở module app — OCR nằm ở :feature_ocr, chỉ tải khi cần.
    // KHÔNG có Apache POI, KHÔNG có thư viện license/khóa kích hoạt.
    testImplementation("junit:junit:4.13.2")
    testImplementation("androidx.room:room-testing:2.6.1")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.8.1")
}
