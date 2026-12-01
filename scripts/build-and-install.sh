#!/usr/bin/env bash
# 构建 APK 并通过 adb 安装到已连接的车机/模拟器。
# 用法：bash scripts/build-and-install.sh [debug|release]  （默认 debug）
set -euo pipefail
cd "$(dirname "$0")/.."

VARIANT="${1:-debug}"
echo "== 构建并安装 OpenHCDiPlay ($VARIANT) =="

# JDK / SDK
export JAVA_HOME="$(/usr/libexec/java_home -v 21 2>/dev/null || /usr/libexec/java_home -v 17)"
export ANDROID_HOME="${ANDROID_HOME:-$HOME/Library/Android/sdk}"
export PATH="$ANDROID_HOME/cmdline-tools/latest/bin:$ANDROID_HOME/platform-tools:$PATH"

# 构建（wrapper 会自动下载 Gradle 9.5）
./gradlew ":duo:assemble${VARIANT^}" --no-daemon

APK="duo/build/outputs/apk/$VARIANT/duo-$VARIANT.apk"
[ -f "$APK" ] || { echo "找不到 APK: $APK"; exit 1; }

echo ""
echo "== 连接设备 =="
DEVICES="$(adb devices | grep -v '^List' | grep -v '^$' | grep -v offline || true)"
if [ -z "$DEVICES" ]; then
  echo "未检测到设备。车机请用 USB 连接并开启 USB 调试；或用无线："
  echo "  adb connect 车机IP:5555"
  echo "APK 已构建好：$APK（可手动安装）"
  exit 0
fi
echo "$DEVICES"

echo ""
echo "== 安装 =="
adb install -r "$APK"

echo ""
echo "✅ 安装完成。抓日志排查启动问题：bash scripts/capture-logcat.sh"
