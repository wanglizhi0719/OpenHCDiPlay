# OpenHCDiPlay 迁移到 Mac 笔记本（本地调试指南）

> 目的：在笔记本上用 USB 连车机，构建 APK 并安装，实时抓崩溃日志定位「点开卡在启动画面」的问题。
> 适用：macOS（Intel / Apple Silicon），目标车机安卓 6.0+。

---

## 0. 前置说明

- 项目已在 GitHub：`git@github.com:wanglizhi0719/OpenHCDiPlay.git`
- 笔记本需要能访问 GitHub（HTTPS 可直连；SSH 端口若不通，用 HTTPS 克隆）
- 车机调试三件套：**USB 数据线** + 车机开启「USB 调试」+ 车机允许安装未知来源应用

---

## 1. 把项目弄到笔记本

### 方式 A：Git 克隆（推荐，方便后续跟进更新）

```bash
cd ~
git clone git@github.com:wanglizhi0719/OpenHCDiPlay.git
cd OpenHCDiPlay
```

> 若 SSH 克隆失败，改用 HTTPS：`git clone https://github.com/wanglizhi0719/OpenHCDiPlay.git`

### 方式 B：离线拷贝

把沙箱里的 `OpenHCDiPlay-source.zip` 传到笔记本，解压后进入目录即可。

---

## 2. 一键搭建构建环境

```bash
cd ~/OpenHCDiPlay
bash scripts/setup-mac.sh
```

这个脚本会自动完成：
1. 安装 Homebrew（若无）
2. 安装 JDK 17（若无）
3. 下载 Android cmdline-tools
4. 安装 SDK 组件：`platform-tools` / `platforms;android-37.0` / `build-tools;37.0.0` / `ndk;28.2.13676358`
5. 写入 `local.properties`

> 已装 Android Studio 的话，脚本会复用已有的 SDK；也可手动把 `ANDROID_HOME` 指向 Android Studio 的 SDK 路径再运行。

验证：

```bash
adb version          # 显示 Android Debug Bridge 版本
java -version        # 17 或更高
```

---

## 3. 连接车机

### 有线（推荐，最稳）

1. USB 数据线连接笔记本与车机
2. 车机弹出「是否允许 USB 调试」→ 勾选「一律允许」→ 确定
3. 验证：

```bash
adb devices
# 应看到一串序列号 + device
```

### 无线（车机与笔记本在同一 WiFi）

```bash
# 第一次用 USB 连接后开启无线调试端口
adb tcpip 5555
adb connect 车机IP:5555
adb devices
```

> 车机 IP：设置 → 关于/WLAN 里查看。

---

## 4. 构建并安装

```bash
bash scripts/build-and-install.sh
```

脚本会自动构建 `duo-debug.apk` 并安装到已连接的车机。首次构建会下载 Gradle 9.5 和依赖，约 5–10 分钟。

---

## 5. 抓崩溃日志（关键！）

点开应用卡住时，用下面任一方式抓日志——**这是定位问题的决定性证据**。

### 方式 A：持续监听（推荐）

```bash
bash scripts/watch-crash.sh
```

保持运行，然后去车机上点开应用。崩溃堆栈会实时打印在终端。按 `Ctrl-C` 退出。

### 方式 B：一键抓 20 秒并存文件

```bash
bash scripts/capture-logcat.sh 20
```

会自动：清旧日志 → 启动应用 → 抓 20 秒 → 筛选崩溃关键字 → 存成 `logcat-时间戳.txt`。

**把生成的 logcat 文件发我**，我就能看到崩溃在哪一行、什么原因，直接给出修复代码。

### 方式 C：手动抓（脚本都不好用时）

```bash
adb logcat -c                       # 清日志
# 去车机上点开应用
adb logcat -v threadtime | grep -A 40 "FATAL EXCEPTION"
```

---

## 6. 常见问题

| 现象 | 原因 | 处理 |
|---|---|---|
| `adb devices` 空 | 车机没开 USB 调试 / 数据线只能充电 | 开 USB 调试；换数据线 |
| `adb` 显示 `unauthorized` | 车机没点「允许调试」 | 车机上确认授权弹窗 |
| 构建报 SDK 缺失 | 环境变量没生效 | `export ANDROID_HOME=~/Library/Android/sdk` 后重试 |
| 构建报 JDK 版本错 | JDK 低于 17 | `brew install --cask temurin@17` |
| 安装报 `INSTALL_FAILED_*` | 车机版本过低 / 签名冲突 | 先卸载旧版：`adb uninstall io.github.openhcdiplay` |
| Gradle 下载慢 | 走的是国外源 | `settings.gradle.kts` 已配阿里云镜像，等即可；或挂代理 |

---

## 7. 后续更新

项目在 GitHub 上有自动流水线：上游 OpenHC / DiPlay 发新版时，每天 11:00 自动构建合并版。笔记本上同步最新代码：

```bash
cd ~/OpenHCDiPlay
git pull origin main
bash scripts/build-and-install.sh
```

---

## 附：目录结构

```
OpenHCDiPlay/
├── vendor/openhc/        # OpenHC 上游源码（HiCar 协议栈）
├── vendor/diplay/        # DiPlay 上游源码（CarPlay 协议栈）
├── bridge/               # 桥接层（USB 分流 / 会话互斥 / 无线执行器）
├── duo/                  # 统一壳 APK（首页 / 崩溃诊断 / 图标）
├── scripts/
│   ├── setup-mac.sh          # ① 搭环境
│   ├── build-and-install.sh  # ④ 构建安装
│   ├── capture-logcat.sh     # ⑤ 抓日志存文件
│   ├── watch-crash.sh        # ⑤ 实时监听崩溃
│   └── update-upstream.sh    # 更新上游（流水线用）
├── patches/              # vendor 适配 patch
└── .github/workflows/    # 自动构建流水线
```
