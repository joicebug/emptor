#!/usr/bin/env bash
# 启动任务 A 的 Pixel 7，显式指定 Mac 主机 GPU。
# 不清除 AVD 数据；如已运行，只显示当前设备状态，不再启动第二实例。
set -euo pipefail
repo_root="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")/../.." && pwd)"
source "$repo_root/app/scripts/android-env.sh" >/dev/null

device="emulator-5554"
avd="TaskA_Pixel_7_API35"
if [ "$(adb -s "$device" get-state 2>/dev/null || true)" = "device" ]; then
  echo "Pixel 7 已启动：$device"
  adb -s "$device" shell dumpsys SurfaceFlinger | grep -m1 '^GLES:' || true
  exit 0
fi

echo "使用 Mac 主机 GPU 启动 ${avd}（窗口会保持打开）"
exec "$ANDROID_SDK_ROOT/emulator/emulator" -avd "$avd" -gpu host -no-boot-anim
