import org.jetbrains.kotlin.gradle.dsl.JvmTarget

/**
 * 四个接口的数据类，纯 JVM 模块：不许引 androidx / android。
 * 首日为空的「能编译」模块；四接口数据类第二步从 engine/api 迁入（见 docs/plan/工程初始化.md §5）。
 */
plugins { id("org.jetbrains.kotlin.jvm") }

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}
kotlin { compilerOptions { jvmTarget.set(JvmTarget.JVM_17) } }