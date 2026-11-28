import java.util.Properties
import org.gradle.api.tasks.testing.Test

plugins {
    id("com.android.library")
    id("org.jetbrains.kotlin.android")
}

// 模型接入参数只在 local.properties 里配（已 gitignore），不写进仓库：
//   emptor.model.baseUrl=https://api.deepseek.com/v1
//   emptor.model.apiKey=sk-...
//   emptor.model.name=deepseek-chat
// local.properties 只供显式开启的 JVM 真模型测试使用，不进入 APK。
val localProps = Properties().apply {
    val file = rootProject.file("local.properties")
    if (file.isFile) file.inputStream().use { load(it) }
}

fun prop(key: String): String = localProps.getProperty(key).orEmpty()

val allowlistAssets = layout.buildDirectory.dir("generated/allowlistAssets")
val copyAllowlistAsset by tasks.registering(Sync::class) {
    from(rootProject.file("tools/allowlist.txt"))
    into(allowlistAssets)
}

android {
    namespace = "com.emptor.engine"
    compileSdk = 35
    defaultConfig {
        minSdk = 29
        // AGP 8 默认关闭 BuildConfig（见下面 buildFeatures）
        buildConfigField("String", "PROMPT_DIR", "\"prompts\"")
        // P31 修订（2026-11-28，演示构建）：allowDemoCredentials=true 时把 local.properties 的
        // 模型参数编进 BuildConfig，装一次就能直接跑，不用在手机上重填密钥。
        // local.properties 已 gitignore，仓库里始终是空串；CI / 分发给他人时不要带这个开关。
        if (prop("emptor.demoCredentials").equals("true", ignoreCase = true)) {
            buildConfigField("String", "MODEL_BASE_URL", "\"${prop("emptor.model.baseUrl")}\"")
            buildConfigField("String", "MODEL_API_KEY", "\"${prop("emptor.model.apiKey")}\"")
            buildConfigField("String", "MODEL_NAME", "\"${prop("emptor.model.name")}\"")
        } else {
            buildConfigField("String", "MODEL_BASE_URL", "\"\"")
            buildConfigField("String", "MODEL_API_KEY", "\"\"")
            buildConfigField("String", "MODEL_NAME", "\"\"")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    // AGP 8 默认关闭 BuildConfig，不写这行 buildConfigField 不会生成
    buildFeatures { buildConfig = true }

    // 必须是 rootProject.file(...)：相对模块目录解析会指到仓库上一层，文件进不了 APK
    sourceSets.getByName("main").assets.srcDir(rootProject.file("prompts"))
    // 运行期也要校验模型输出，schema 必须随包走（与 contracts/schemas 同一份，不另抄一遍）
    sourceSets.getByName("main").assets.srcDir(rootProject.file("contracts/schemas"))
    // ⑥ 抓网页用的白名单要跟包走：装到手机上不该再依赖仓库里的 tools/allowlist.txt
    sourceSets.getByName("main").assets.srcDir(allowlistAssets)
}

tasks.named("preBuild") { dependsOn(copyAllowlistAsset) }

// 真模型的冒烟用例（LiveModelSmokeTest）默认跳过：只有 `-Pemptor.live=true` 才跑，
// 且要 local.properties 里有 key，否则用例自己 assumeTrue 跳过，CI 不会红。
// 用 project property 而不是 -D：PowerShell 会把 `-Demtpor.live=true` 拆坏。
tasks.withType<Test>().configureEach {
    val live = (project.findProperty("emptor.live") ?: System.getenv("EMPTOR_LIVE") ?: "false").toString()
    systemProperty("emptor.live", live)
    if (live == "true") listOf("baseUrl", "apiKey", "name").forEach { key ->
        systemProperty("emptor.model.$key", prop("emptor.model.$key"))
    }
}

dependencies {
    // api 而不是 implementation：A 要能看到 contracts-kotlin 的数据类
    api(project(":contracts-kotlin"))
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    // 接口② 的 IMAGE 路径：中文 OCR（捆绑模型，不依赖 GMS；APK 会因此增大约 20 MB）
    implementation("com.google.mlkit:text-recognition-chinese:16.0.1")
    // 接口③ 的模型调用：OpenAI 兼容 /chat/completions
    // api 而不是 implementation：`HttpModelClient(config)` 的默认参数里有 `OkHttpClient`，
    // :app 在 `createProductionEngine` 里调它时必须看得见这个类型，否则编译期报
    // “Cannot access class 'okhttp3.OkHttpClient'”。
    api("com.squareup.okhttp3:okhttp:4.12.0")
    // ⑥ 出站：把白名单网页的 HTML 去标签成可回原文的正文
    implementation("org.jsoup:jsoup:1.18.1")

    testImplementation("junit:junit:4.13.2")
    // JVM 单测里 android.jar 的 org.json 是桩（调用即抛 "not mocked"），这里用真实实现顶上
    testImplementation("org.json:json:20240303")
    // 不打真网络：模型客户端的请求形状、错误映射都在本地 mock 上验
    testImplementation("com.squareup.okhttp3:mockwebserver:4.12.0")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.9.0")
}
