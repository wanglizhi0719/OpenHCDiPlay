// OpenHCDiPlay 桥接层：所有把两个上游协议栈接成「一个应用」的胶水代码都在这里。
plugins {
    alias(libs.plugins.android.library)
}

android {
    namespace = "duo.bridge"
    compileSdk = libs.versions.compileSdk.get().toInt()

    defaultConfig {
        minSdk = libs.versions.minSdk.get().toInt()
        consumerProguardFiles("consumer-rules.pro")
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
}

dependencies {
    // 上游协议模块：编译级集成（vendor 零修改，靠这里的适配层对接）。
    api(project(":platform"))            // OpenHC 安卓适配层
    api(project(":core:session"))        // OpenHC 会话编排（ReceiverSession / WirelessReceiverSession）
    api(project(":shared"))              // DiPlay 协议栈（iap2/airplay/mfi/orchestration）

    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.androidx.core.ktx)

    testImplementation(libs.junit)
}
