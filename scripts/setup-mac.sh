#!/usr/bin/env bash
# OpenHCDiPlay 在 macOS（Intel / Apple Silicon）上的一键环境搭建。
# 用法：在项目根目录执行  bash scripts/setup-mac.sh
# 前置：已装 Homebrew（https://brew.sh）；JDK、Android SDK 已装时会跳过。
set -euo pipefail

cd "$(dirname "$0")/.."
ROOT="$PWD"
SDK="${ANDROID_HOME:-$HOME/Library/Android/sdk}"
echo "== OpenHCDiPlay Mac 环境搭建 =="
echo "项目目录: $ROOT"
echo "SDK 目录: $SDK"

# ---------- 1. Homebrew ----------
if ! command -v brew >/dev/null 2>&1; then
  echo "[1/5] 未找到 Homebrew，先安装（会要求输入开机密码）…"
  /bin/bash -c "$(curl -fsSL https://raw.githubusercontent.com/Homebrew/install/HEAD/install.sh)"
  if [ -x /opt/homebrew/bin/brew ]; then
    eval "$(/opt/homebrew/bin/brew shellenv)"
  fi
else
  echo "[1/5] Homebrew 已有: $(brew --version | head -1)"
fi

# ---------- 2. JDK 17 ----------
# AGP 9.x / Gradle 9.5 需要 JDK 17；沙箱用 JDK 20 构建，本机 17+ 即可。
if /usr/libexec/java_home -v 17 >/dev/null 2>&1 || /usr/libexec/java_home -v 21 >/dev/null 2>&1; then
  echo "[2/5] JDK 17/21 已安装"
else
  echo "[2/5] 安装 JDK 17…"
  brew install --cask temurin@17
fi
export JAVA_HOME="$(/usr/libexec/java_home -v 21 2>/dev/null || /usr/libexec/java_home -v 17)"
echo "      JAVA_HOME=$JAVA_HOME"

# ---------- 3. Android command-line tools ----------
CMDLINE="$SDK/cmdline-tools/latest"
if [ -x "$CMDLINE/bin/sdkmanager" ]; then
  echo "[3/5] Android cmdline-tools 已有"
else
  echo "[3/5] 下载 Android cmdline-tools…"
  TMP="$(mktemp -d)"
  curl -fL --retry 2 -o "$TMP/cmdtools.zip" \
    "https://dl.google.com/android/repository/commandlinetools-mac-11076708_latest.zip"
  mkdir -p "$SDK/cmdline-tools"
  unzip -q "$TMP/cmdtools.zip" -d "$SDK/cmdline-tools"
  mv "$SDK/cmdline-tools/cmdline-tools" "$CMDLINE"
  rm -rf "$TMP"
fi
export PATH="$CMDLINE/bin:$PATH"

# ---------- 4. SDK 组件 ----------
echo "[4/5] 安装 SDK 组件（platform 37.0 / build-tools 37 / NDK 28.2 / platform-tools）…"
yes | sdkmanager --sdk_root="$SDK" --licenses >/dev/null 2>&1 || true
sdkmanager --sdk_root="$SDK" \
  "platform-tools" "platforms;android-37.0" "build-tools;37.0.0" "ndk;28.2.13676358"
# local.properties 需要 sdk.dir= 格式
printf 'sdk.dir=%s\n' "$SDK" > "$ROOT/local.properties"

# ---------- 5. 验证 ----------
echo "[5/5] 验证环境…"
"$SDK/platform-tools/adb" version | head -1
echo "JDK: $("$JAVA_HOME/bin/java" -version 2>&1 | head -1)"
echo ""
echo "✅ 环境就绪。下一步：bash scripts/build-and-install.sh"
