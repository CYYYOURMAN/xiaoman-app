#!/bin/bash
# 发版门禁：隐私检查不过就不出包
# 用法：bash scripts/release.sh [--skip-build]
set -u
ROOT=$(git rev-parse --show-toplevel 2>/dev/null) || { echo "不在 git 仓库"; exit 1; }
cd "$ROOT" || exit 1
SKIP_BUILD=0
for arg in "$@"; do
  case "$arg" in
    --skip-build) SKIP_BUILD=1 ;;
    *) echo "用法：bash scripts/release.sh [--skip-build]"; exit 2 ;;
  esac
done

if ! bash scripts/check-privacy.sh --all; then
  echo "隐私检查未通过，拒绝出包"
  exit 1
fi
if [ "$SKIP_BUILD" = "1" ]; then
  echo "隐私检查通过（--skip-build，未构建）"
  exit 0
fi

GRADLE=/srv/aicode/gradle/gradle-8.11.1/bin/gradle
if [ ! -x "$GRADLE" ]; then
  echo "找不到 gradle：$GRADLE"
  exit 1
fi
if ! "$GRADLE" :app:assembleDebug :app:assembleRelease --offline; then
  echo "构建失败，未出包"
  exit 1
fi
echo ""
echo "APK："
for apk in app/build/outputs/apk/debug/app-debug.apk app/build/outputs/apk/release/app-release.apk; do
  if [ -f "$apk" ]; then
    echo "  $apk"
    sha256sum "$apk"
  else
    echo "  ❌ 缺少 $apk"
  fi
done
