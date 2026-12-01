# OpenHCDiPlay

一个 APK 同时接住 **华为 / 荣耀手机（HiCar，来自 [OpenHC](https://github.com/GGBondLab/OpenHC)）**
与 **iPhone（CarPlay，来自 [DiPlay](https://github.com/shihabal3amri/DiPlay)）**。

上游源码零修改地放在 `vendor/`，所有胶水代码集中在 `bridge/`（协议适配）与 `duo/`（统一壳）。
两个上游发新版后，CI 会自动更新 vendor、重放构建适配 patch、构建并发布合并版 APK。

## 目录

```
vendor/openhc    OpenHC 原始源码（勿手改；构建适配见 patches/）
vendor/diplay    DiPlay 原始源码（勿手改；构建适配见 patches/）
bridge/          桥接层：Backend SPI、USB 分流（UsbRouter）、会话互斥（SessionMutex）
duo/             统一壳 APK（applicationId: io.github.openhcdiplay）
scripts/         update-upstream.sh —— 上游更新一键替换 + patch 重放
patches/         对 vendor 构建脚本的最小适配（AGP9 / SDK36）
.github/         check-upstream.yml —— 每日巡检上游 release，自动构建发布
```

## 本地构建

```bash
./gradlew :duo:assembleDebug     # 产物：duo/build/outputs/apk/debug/
./gradlew :core:session:test     # OpenHC 协议核心回归测试（纯 JVM）
```

依赖 Android SDK（platform 37 (android-37.0) + build-tools 37 + NDK 28.2，DiPlay 含 native 模块）。
`local.properties` 指向 SDK 路径。Gradle 9.5 + AGP 9.3 + Kotlin 2.2.10，
版本目录统一在 `gradle/merged.versions.toml`（两边上游 alias 的并集，冲突取高）。

## 上游更新流水线

- **自动**：`.github/workflows/check-upstream.yml` 每日 11:00（北京时间）巡检两个上游，
  有新版 → 更新 vendor → 构建 → 发预发布 Release（tag 形如 `v0.3.0-d0.2.22-duo`）。
- **手动**：`GH_MIRROR=https://ghfast.top/ scripts/update-upstream.sh all`（网络不畅时走镜像）。

patch 不再适用时（上游改动了适配行），脚本会明确报错并停下，人工更新 `patches/` 即可。

## 当前状态与路线图

| 阶段 | 内容 | 状态 |
|---|---|---|
| P0 | 仓库骨架、双上游编译集成、统一壳、USB 分流、流水线 | ✅ 本版 |
| P1 | 有线 HiCar（OpenHC `platform/usb/WiredSession`）与有线 CarPlay（DiPlay `CarPlayController`）真实会话 | 🚧 接入点见 bridge 内注释 |
| P2 | 无线两条链路 + 音频路由 + 上游设置页合并 | 未开始 |
| P3 | 自动连接策略、诊断合并、方向盘按键 | 未开始 |

P1-P2 需要车机 + 华为手机 + iPhone 实机联调；`bridge/HicarBackend.kt` 与
`bridge/CarplayBackend.kt` 的注释标明了对接的上游类与调用方式。

## 许可证

OpenHC 与 DiPlay 均为 GPL-3.0；本合并产物同样以 GPL-3.0 发布，保留双方版权声明
（见 `vendor/openhc/LICENSE` 与 `vendor/diplay/LICENSE`）。
HiCar、CarPlay 等名称归各自权利人所有。
