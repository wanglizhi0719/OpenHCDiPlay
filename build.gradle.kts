// OpenHCDiPlay 聚合根配置。
// 上游源码在 vendor/ 下零修改（构建脚本的少量适配见 patches/，由 scripts/update-upstream.sh 自动重放）。
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.dsl.KotlinAndroidProjectExtension
import org.jetbrains.kotlin.gradle.dsl.KotlinJvmProjectExtension
import ru.vyarus.gradle.plugin.animalsniffer.AnimalSnifferExtension

plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.android.library) apply false
    alias(libs.plugins.kotlin.jvm) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.animalsniffer) apply false
}

val catalog = libs

subprojects {
    // —— OpenHC 协议核心的通用配置（移植自 vendor/openhc/build.gradle.kts）——
    // 纯 JVM 模块：Java 11 字节码 + JUnit 4。
    plugins.withId("org.jetbrains.kotlin.jvm") {
        extensions.configure<JavaPluginExtension> {
            sourceCompatibility = JavaVersion.VERSION_11
            targetCompatibility = JavaVersion.VERSION_11
        }
        extensions.configure<KotlinJvmProjectExtension> {
            compilerOptions.jvmTarget.set(JvmTarget.JVM_11)
        }
        tasks.withType<Test>().configureEach { useJUnit() }
        dependencies { "testImplementation"(catalog.kotlin.test) }
    }

    // API 23 签名检查（OpenHC core 模块）：防止误用老安卓没有的 JDK 接口。
    plugins.withId("ru.vyarus.animalsniffer") {
        extensions.configure<AnimalSnifferExtension> {
            sourceSets = listOf(the<SourceSetContainer>()["main"])
        }
        dependencies {
            "signature"(variantOf(catalog.android.api23.signature) { artifactType("signature") })
        }
    }

    // AGP 9 内置 Kotlin：安卓模块统一 JVM 11 字节码（原 kotlin-android 插件路径）。
    plugins.withId("com.android.library") {
        extensions.configure<KotlinAndroidProjectExtension> {
            compilerOptions.jvmTarget.set(JvmTarget.JVM_11)
        }
    }
}
