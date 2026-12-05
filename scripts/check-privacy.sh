#!/bin/bash
# 小满仓库 · 提交前/发版前隐私检查
# 用法：bash scripts/check-privacy.sh [--staged|--all]
#   --staged  只查暂存区（默认；pre-commit 钩子用）
#   --all     扫描整个工作树（发版前用）
# 规则：内网 IP / 拆分拼接躲检查 / API key·密码·私钥 / 聊天截图警告；127.0.0.1 永远放行
set -u
FAIL=0
MODE="staged"
for arg in "$@"; do
  case "$arg" in
    --staged) MODE="staged" ;;
    --all) MODE="all" ;;
    *) echo "用法：bash scripts/check-privacy.sh [--staged|--all]"; exit 2 ;;
  esac
done

ROOT=$(git rev-parse --show-toplevel 2>/dev/null) || { echo "不在 git 仓库"; exit 2; }
cd "$ROOT" || exit 2

if [ "$MODE" = "all" ]; then
  FILES=$(git ls-files -co --exclude-standard 2>/dev/null)
else
  FILES=$(git diff --cached --name-only --diff-filter=ACMR 2>/dev/null)
fi
if [ -z "$FILES" ]; then
  echo "✅ 隐私检查通过（无待检查文件，模式：$MODE）"
  exit 0
fi

check_rule() {
  # $1 = 规则名, $2 = 提示, $3 = grep -E 正则
  local rule="$1" tip="$2" pattern="$3" hits="" f line
  while IFS= read -r f; do
    [ -z "$f" ] && continue
    case "$f" in
      .git/*|build/*|*/build/*|.gradle/*) continue ;;
      scripts/check-privacy.sh) continue ;;
      docs/reports/*|docs/screenshots/*) [ "$MODE" = "all" ] && continue ;;
    esac
    [ -f "$f" ] || continue
    hits=$(grep -nIE "$pattern" "$f" 2>/dev/null | grep -v '127\.0\.0\.1' || true)
    if [ -n "$hits" ]; then
      while IFS= read -r line; do
        echo "[规则:$rule] $f:$(printf '%s' "$line" | cut -c1-160)"
      done <<< "$hits"
      echo "  → $tip"
      FAIL=1
    fi
  done <<< "$FILES"
}

check_rule "内网IP" "换成 <服务器IP>/<Tailscale-IP>，或从 local.properties 读本地默认值" '192[.]168[.][0-9]+[.][0-9]+|10[.][0-9]+[.][0-9]+[.][0-9]+|100[.](6[4-9]|[7-9][0-9]|1[0-2][0-9])[.][0-9]+[.][0-9]+|240e:'
check_rule "拆分拼接" "IP/地址不要拆字符串躲检查" '"[0-9]{1,3}[.][0-9]{1,3}[.]?" *[+]|" *[+] *"[0-9]{1,3}[.]'
check_rule "密钥密码" "不要提交 API key/密码/私钥（用 local.properties）" 'sk-[a-zA-Z0-9]{20,}|Aicode2026|BEGIN (RSA |EC )?PRIVATE KEY|(storePassword|keyPassword|[A-Za-z_]*[._]pass)[[:space:]]*=[[:space:]]*"[^"]+"'

# 聊天截图：仅暂存模式警告（不拦截）
if [ "$MODE" = "staged" ]; then
  while IFS= read -r f; do
    case "$f" in
      *.png|*.jpg|*.jpeg)
        case "$f" in
          *evidence*|*screenshot*|*聊天*) echo "[规则:截图警告] $f（确认不含真实聊天内容）" ;;
        esac
        ;;
    esac
  done <<< "$FILES"
fi

if [ "$FAIL" = "1" ]; then
  echo ""
  echo "❌ 隐私检查未通过（模式：$MODE）。修掉上面这些文件/行，或确需提交用 git commit --no-verify（并说明理由）"
  exit 1
fi
echo "✅ 隐私检查通过（模式：$MODE）"
exit 0
