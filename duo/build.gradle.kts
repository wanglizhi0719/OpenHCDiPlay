// OpenHCDiPlay 统一壳 APK：一个应用同时接住华为手机（HiCar）与 iPhone（CarPlay）。
import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

// 连接参数（openhc-identity.json，格式见 vendor/openhc/docs/identity.example.json）：不进仓库。
// 环境变量 OPENHC_IDENTITY_DIR 优先，其次 local.properties 的 openhc.identity.dir；都没有就不打包，
// 装上后 HiCar 无线连接会明确提示缺少（与上游 OpenHC 行为一致）。
val identityFileName = "openhc-identity.json"
val localProps = Properties().apply {
    val f = rootProject.file("local.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}
val identityDir: File? = (
    providers.environmentVariable("OPENHC_IDENTITY_DIR").orNull
        ?: localProps.getProperty("openhc.identity.dir")
    )
    ?.takeIf { it.isNotBlank() }
    ?.let { file(it) }
    ?.also { dir ->
        val names = dir.listFiles()?.map { it.name }?.sorted()
        require(names == listOf(identityFileName)) {
            "连接参数目录 $dir 里必须只有 $identityFileName（实际：$names）"
        }
    }

android {
    namespace = "io.github.openhcdiplay"
    compileSdk = libs.versions.compileSdk.get().toInt()

    defaultConfig {
        applicationId = "io.github.openhcdiplay"
        minSdk = libs.versions.minSdk.get().toInt()
        targetSdk = libs.versions.targetSdk.get().toInt()
        versionCode = 8
        versionName = "0.2.6-fix-so"
    }

    buildTypes {
        release {
            isMinifyEnabled = false
        }
    }

    // 进程启动卡死修复：上游 DiPlay 的 native 库（speex/i2c/热点射频）在 APK 内未做 4KB 页对齐，
    // 但 AGP 默认 extractNativeLibs=false 要求页对齐——Android 12+ 车机加载 so 时直接崩，
    // 表现为点开卡在启动画面。强制解压 so 到应用私有目录，绕开对齐要求。
    packaging {
        jniLibs {
            useLegacyPackaging = true
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }

    buildFeatures {
        compose = true
    }

    sourceSets {
        getByName("main") {
            if (identityDir != null) {
                assets.srcDir(identityDir)
            }
        }
    }
}

dependencies {
    implementation(project(":bridge"))

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.core.ktx)
    implementation(libs.kotlinx.coroutines.core)
}
