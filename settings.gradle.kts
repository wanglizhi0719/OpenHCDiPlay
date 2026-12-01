// OpenHCDiPlay 聚合 settings。
// 上游模块以「目录映射」方式并入本 build：路径名保持与各自上游一致，
// 这样上游模块内部的 project(":xxx") 交叉引用无需任何修改即可解析。
pluginManagement {
    repositories {
        // 国内镜像优先（沙箱/国内网络环境），google() 与 mavenCentral 兜底。
        maven { url = uri("https://maven.aliyun.com/repository/google") }
        maven { url = uri("https://maven.aliyun.com/repository/gradle-plugin") }
        maven { url = uri("https://maven.aliyun.com/repository/public") }
        google {
            content {
                includeGroupByRegex("com\\.android.*")
                includeGroupByRegex("com\\.google.*")
                includeGroupByRegex("androidx.*")
            }
        }
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.PREFER_SETTINGS)
    repositories {
        maven { url = uri("https://maven.aliyun.com/repository/google") }
        maven { url = uri("https://maven.aliyun.com/repository/public") }
        google {
            content {
                includeGroupByRegex("com\\.android.*")
                includeGroupByRegex("com\\.google.*")
                includeGroupByRegex("androidx.*")
            }
        }
        mavenCentral()
    }
    // ===== 合并版本目录（两边上游 alias 的并集，冲突取高）=====
    versionCatalogs {
        create("libs") {
            from(files("gradle/merged.versions.toml"))
        }
    }
}

rootProject.name = "OpenHCDiPlay"

// ===== 本项目自有模块 =====
include(":bridge")
project(":bridge").projectDir = file("bridge")
include(":duo")
project(":duo").projectDir = file("duo")

// ===== vendor/openhc（HiCar 接收端，路径名与上游 settings 一致）=====
include(":core:common"); project(":core:common").projectDir = file("vendor/openhc/core/common")
include(":core:nearby"); project(":core:nearby").projectDir = file("vendor/openhc/core/nearby")
include(":core:auth"); project(":core:auth").projectDir = file("vendor/openhc/core/auth")
include(":core:dmsdp"); project(":core:dmsdp").projectDir = file("vendor/openhc/core/dmsdp")
include(":core:hisight"); project(":core:hisight").projectDir = file("vendor/openhc/core/hisight")
include(":core:session"); project(":core:session").projectDir = file("vendor/openhc/core/session")
include(":platform"); project(":platform").projectDir = file("vendor/openhc/platform")

// ===== vendor/diplay（CarPlay 接收端）=====
// shared：协议栈（含 NDK native）；common：设置与 UI 支撑层。
include(":shared"); project(":shared").projectDir = file("vendor/diplay/shared")
include(":common"); project(":common").projectDir = file("vendor/diplay/common")
