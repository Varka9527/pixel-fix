#!/usr/bin/env bash
# 一键：编译 release APK（不再打包 Magisk 刷入包）
set -e
cd "$(dirname "$0")/../"

SDK="${ANDROID_HOME:-$HOME/android-sdk}"
GRADLE="${GRADLE_BIN:-gradle}"

echo "==> 编译 release APK"
"$GRADLE" :app:assembleRelease -q --console=plain

APK="app/build/outputs/apk/release/app-release.apk"
if [ ! -f "$APK" ]; then
  echo "找不到 $APK"; exit 1
fi

echo "完成："
echo "  APK : $APK"
