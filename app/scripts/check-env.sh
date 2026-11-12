#!/usr/bin/env bash
set -euo pipefail
repo_root="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")/../.." && pwd)"
sdk='/opt/homebrew/share/android-commandlinetools'
for p in "$repo_root/.tooling/jdk17/Contents/Home/bin/java" "$repo_root/.tooling/gradle-8.13/bin/gradle" "$sdk/platforms/android-36/android.jar" "$sdk/platform-tools/adb" "$sdk/emulator/emulator" "$repo_root/app/.local-debug/settings.gradle.kts"; do
  if [ -e "$p" ]; then printf '[OK] %s\n' "$p"; else printf '[MISSING] %s\n' "$p"; exit 1; fi
done
if [ -e "$repo_root/settings.gradle.kts" ]; then
  echo '[OK] D 已初始化团队根 Gradle 项目'
else
  echo '[INFO] D 的四模块 Gradle 项目尚未初始化；A 可用本机 .local-debug 编译'
fi
