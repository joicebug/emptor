plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.emptor.app"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.emptor.app"
        minSdk = 29
        targetSdk = 35
        versionCode = 1
        versionName = "0.1.0"
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    // P20：ML Kit 中文 OCR 每个 ABI 各带一份 libmlkit_google_ocr_pipeline.so，
    // 4 个 ABI 全打进去就是 38 MB（整包 24 MB → 72.8 MB）。
    // 按 ABI 分包：arm64-v8a 给真机，x86_64 给本机模拟器（emptor35 是 x86_64 镜像）。
    // 不生成 universal 包——它会把两份 .so 一起带上，体积又回到整包。
    // 装包用 tools/dev/android.ps1 install，脚本按设备 ABI 自动选对应的包。
    splits {
        abi {
            isEnable = true
            reset()
            include("arm64-v8a", "x86_64")
            isUniversalApk = false
        }
    }

    buildFeatures { compose = true }
}

dependencies {
    implementation(project(":engine"))
    // 读屏服务（com.emptor.collect.service.CaptureService）必须打进宿主 APK 的清单，
    // 否则系统「设置 → 无障碍」里根本列不出本应用（2026-11-21 真机反馈）。
    implementation(project(":collect"))
    implementation(platform("androidx.compose:compose-bom:2024.10.01"))
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.lifecycle:lifecycle-viewmodel-ktx:2.8.7")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.ui:ui-tooling-preview")
    debugImplementation("androidx.compose.ui:ui-tooling")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.9.0")
}
