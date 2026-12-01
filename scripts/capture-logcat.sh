#!/usr/bin/env bash
# 一键抓启动日志：清日志 → 启动应用 → 抓 20 秒（崩溃堆栈会实时显示并存文件）。
# 用法：bash scripts/capture-logcat.sh [秒数]  （默认 20 秒）
set -euo pipefail
cd "$(dirname "$0")/.."
SECS="${1:-20}"
export ANDROID_HOME="${ANDROID_HOME:-$HOME/Library/Android/sdk}"
export PATH="$ANDROID_HOME/platform-tools:$PATH"

PKG="io.github.openhcdiplay"
OUT="logcat-$(date +%Y%m%d-%H%M%S).txt"

echo "== 抓启动日志（${SECS} 秒）=="
adb devices | grep -v '^List' | grep -v '^$' | grep -v offline >/dev/null || {
  echo "未连接设备。先 USB 连接车机，或 adb connect 车机IP:5555"; exit 1; }

adb logcat -c
adb shell am force-stop "$PKG" 2>/dev/null || true
adb shell monkey -p "$PKG" -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1

echo "日志同时写入: $OUT"
echo "--- 实时输出（Ctrl-C 可提前结束）---"
adb logcat -v threadtime AndroidRuntime:E "$PKG":* ActivityManager:I '*:S' | tee "$OUT" &
LOGCAT_PID=$!
sleep "$SECS"
kill "$LOGCAT_PID" 2>/dev/null || true
wait "$LOGCAT_PID" 2>/dev/null || true

echo ""
echo "== 崩溃关键字筛查 =="
grep -nE "FATAL EXCEPTION|AndroidRuntime|ANR |CRASH|Exception|Error" "$OUT" | tail -20 || echo "（未发现崩溃堆栈）"
echo ""
echo "✅ 完整日志: $PWD/$OUT"
echo "   把这个文件发我即可精确定位。"
