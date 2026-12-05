#!/bin/bash
# 小满仓库 · 提交前隐私检查（防止再犯 2026-12-04 的隐私泄露）
# 规则：内网 IP / API key / 密码 / 聊天截图 → 拦截提交
set -u
FAIL=0

STAGED=$(git diff --cached --name-only)
if [ -z "$STAGED" ]; then exit 0; fi

# 1) 内网 IP（文档/代码）
HITS=$(git diff --cached -- . ':(exclude)scripts/check-privacy.sh' | grep '^+' | grep -v '^+++' | grep -nE '192[.]168[.][0-9]+[.][0-9]+|10[.][0-9]+[.][0-9]+[.][0-9]+|100[.](6[4-9]|[7-9][0-9]|1[0-2][0-9])[.][0-9]+[.][0-9]+|240e:' | head -5)
if [ -n "$HITS" ]; then
  echo "❌ 提交含内网 IP（换成 <服务器IP>/<Tailscale-IP>）:"
  echo "$HITS"
  FAIL=1
fi

# 1b) 拆分字符串躲检查（如 "192.168." + "1.39"；127.0.0.1 loopback 放行）
HITS=$(git diff --cached -- . ':(exclude)scripts/check-privacy.sh' | grep '^+' | grep -v '^+++' | grep -nE '"[0-9]{1,3}\.[0-9]{1,3}\.?" *\+|" *\+ *"[0-9]{1,3}\.' | grep -v '127\.0\.0\.1' | head -5)
if [ -n "$HITS" ]; then
  echo "❌ 提交含拆分拼接的 IP/地址（不要拆字符串躲检查）:"
  echo "$HITS"
  FAIL=1
fi

# 2) API key / 密钥
HITS=$(git diff --cached -- . ':(exclude)scripts/' | grep -nE 'sk-[a-zA-Z0-9]{20,}|Aicode2026|BEGIN (RSA |EC )?PRIVATE KEY|(storePassword|keyPassword|[A-Za-z_]*[._]pass)[[:space:]]*=[[:space:]]*"[^"]+"' | head -5)
if [ -n "$HITS" ]; then
  echo "❌ 提交含 API key/密码/私钥:"
  echo "$HITS"
  FAIL=1
fi

# 3) 聊天截图（png/jpg 且路径含 evidence/截图）
HITS=$(echo "$STAGED" | grep -E '\.(png|jpg|jpeg)$' | grep -E 'evidence|screenshot|聊天|chat' | head -5)
if [ -n "$HITS" ]; then
  echo "⚠️  提交含截图（确认不含真实聊天内容，否则 git reset）:"
  echo "$HITS"
fi

if [ "$FAIL" = "1" ]; then
  echo ""
  echo "提交被拦截（隐私检查）。确需提交用 git commit --no-verify（并说明理由）"
  exit 1
fi
exit 0