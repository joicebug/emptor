#!/usr/bin/env bash
# 从 emptor 内构建、安装、启动 A；D 完成根项目后改用团队正式 Gradle。
set -euo pipefail
repo_root="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")/../.." && pwd)"
source "$repo_root/app/scripts/android-env.sh"
device="emulator-5554"
if [ "$(adb -s "$device" get-state 2>/dev/null || true)" != device ]; then
  echo "请先在 Android Studio 或终端启动 TaskA_Pixel_7_API35" >&2
  exit 1
fi
"$repo_root/.tooling/gradle-8.13/bin/gradle" -p "$repo_root/app/.local-debug" :app:assembleDebug
apk="$repo_root/app/build/outputs/apk/debug/app-debug.apk"
test -s "$apk"
adb -s "$device" install -r "$apk"
adb -s "$device" shell am start -W -n com.emptor.app/.MainActivity
echo '任务 A 已在 Pixel 7 模拟器启动：com.emptor.app'
