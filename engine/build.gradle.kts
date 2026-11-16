plugins {
    id("com.android.library")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.emptor.engine"
    compileSdk = 35
    defaultConfig {
        minSdk = 29
        // AGP 8 默认关闭 BuildConfig（见下面 buildFeatures）
        buildConfigField("String", "PROMPT_DIR", "\"prompts\"")
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    // AGP 8 默认关闭 BuildConfig，不写这行 buildConfigField 不会生成
    buildFeatures { buildConfig = true }

    // 必须是 rootProject.file("prompts")：相对模块目录解析会指到仓库上一层，prompts 进不了 APK
    sourceSets.getByName("main").assets.srcDir(rootProject.file("prompts"))
}

dependencies {
    // api 而不是 implementation：A 要能看到 contracts-kotlin 的数据类
    api(project(":contracts-kotlin"))
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    // 接口② 的 IMAGE 路径：中文 OCR（捆绑模型，不依赖 GMS；APK 会因此增大约 20 MB）
    implementation("com.google.mlkit:text-recognition-chinese:16.0.1")

    testImplementation("junit:junit:4.13.2")
    // JVM 单测里 android.jar 的 org.json 是桩（调用即抛 "not mocked"），这里用真实实现顶上
    testImplementation("org.json:json:20240303")
}