#!/bin/bash
# 安装 pre-commit 隐私检查钩子（幂等，可重复执行；worktree 会自动装到共享 hooks 目录）
set -u
ROOT=$(git rev-parse --show-toplevel 2>/dev/null) || { echo "不在 git 仓库"; exit 1; }
HOOKS_DIR=$(git rev-parse --git-path hooks 2>/dev/null) || { echo "拿不到 hooks 目录"; exit 1; }
case "$HOOKS_DIR" in
  /*) ;;
  *) HOOKS_DIR="$ROOT/$HOOKS_DIR" ;;
esac
mkdir -p "$HOOKS_DIR"
HOOK="$HOOKS_DIR/pre-commit"
cat > "$HOOK" <<'HOOKEOF'
#!/bin/bash
cd "$(git rev-parse --show-toplevel)" || exit 1
exec bash scripts/check-privacy.sh --staged
HOOKEOF
chmod +x "$HOOK"
echo "已安装 pre-commit 钩子：$HOOK"
echo "钩子内容：bash scripts/check-privacy.sh --staged"
echo "卸载：rm \"$HOOK\"（或再次执行本脚本覆盖）"
