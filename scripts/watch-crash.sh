#!/usr/bin/env bash
# 持续监听崩溃堆栈（前台运行，按 Ctrl-C 退出）。
# 先运行本脚本，再去车机上点开应用——崩溃堆栈会实时打印出来。
# 用法：bash scripts/watch-crash.sh
set -euo pipefail
export ANDROID_HOME="${ANDROID_HOME:-$HOME/Library/Android/sdk}"
export PATH="$ANDROID_HOME/platform-tools:$PATH"

echo "== 监听崩溃（现在去车机上点开应用；Ctrl-C 退出）=="
echo "过滤：AndroidRuntime / 本应用 / ActivityManager / ANR"
echo "------------------------------------------------------------"
adb logcat -v threadtime AndroidRuntime:E io.github.openhcdiplay:* ActivityManager:I '*:S'
