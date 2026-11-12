#!/usr/bin/env bash
# 从团队正式仓库的任意目录 source 本脚本；工具链只在 emptor 下。
if [ -n "${ZSH_VERSION:-}" ]; then
  script_path="${(%):-%x}"
else
  script_path="${BASH_SOURCE[0]}"
fi
repo_root="$(cd -- "$(dirname -- "$script_path")/../.." && pwd)"
jdk="$repo_root/.tooling/jdk17/Contents/Home"
if [ ! -x "$jdk/bin/java" ]; then
  echo "缺少 JDK17：$jdk" >&2
  return 1 2>/dev/null || exit 1
fi
export JAVA_HOME="$jdk"
export ANDROID_SDK_ROOT="/opt/homebrew/share/android-commandlinetools"
export ANDROID_HOME="$ANDROID_SDK_ROOT"
export PATH="$JAVA_HOME/bin:$ANDROID_SDK_ROOT/platform-tools:$ANDROID_SDK_ROOT/emulator:$PATH"
echo "JAVA_HOME=$JAVA_HOME"
echo "ANDROID_SDK_ROOT=$ANDROID_SDK_ROOT"
