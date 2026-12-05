#!/usr/bin/env bash
# 打印当前 diff 的增删比；>5:1 时提示说明理由（不阻塞）
set -u
cd "$(dirname "$0")/.." || exit 1
A=$(git diff --numstat | awk '{a+=$1} END{print a+0}')
D=$(git diff --numstat | awk '{d+=$2} END{print d+0}')
STAGED=0
if git diff --cached --numstat | grep -q .; then
  A=$(git diff --cached --numstat | awk '{a+=$1} END{print a+0}')
  D=$(git diff --cached --numstat | awk '{d+=$2} END{print d+0}')
  STAGED=1
fi
if [ "$D" -eq 0 ] && [ "$A" -eq 0 ]; then echo 'diff 为空'; exit 0; fi
R=$(( A / (D>0?D:1) ))
echo "新增 $A 行 / 删除 $D 行（$( [ $STAGED = 1 ] && echo 暂存区 || echo 工作区 )，比例 ${R}:1）"
if [ "$R" -gt 5 ]; then echo '⚠️  增删比 >5:1：请确认这不是「只加不减」，并在 commit message 说明理由'; fi