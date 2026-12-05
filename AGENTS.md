# AGENTS.md（小满 App 仓库内 · 所有 agent 必读）

> 本文件约束**所有在本仓库写代码的 agent**（lead 与子 agent 一样）。

## 代码纪律（Ponytail，用户 2026-12-04 拍板）

**每次写/改代码前先过三问**：
1. 这需求真需要吗？（YAGNI）
2. 能复用现有代码 / 标准库 / 平台原生能力吗？
3. 能少写就少写吗？（一行能解决就别写五十行；写第二遍前先找第一遍）

**交付必须报「新增 N 行 / 删除 M 行」**，只加不减算未完成。
- 提交前跑 `scripts/check-diff-balance.sh`（打印增删比，>5:1 要说明理由）
- 连续 5 个提交都没有净删/合并提交 → 强制做一轮减法
- 删代码：grep 引用（含字符串/反射/配置 key/资源）→ build → 真机冒烟 → 报净删行数

**不许为少写砍掉**：输入校验、错误处理、安全、可访问性、兼容兜底、真机验证。

## 本地开发默认值（不进仓库）

local.properties（已 gitignore）可配本机开发默认地址，App 启动时自动填入；不配就是空串，界面显示未配置：
  xiaoman.dev.syncUrl=http://你的电脑:8319
  xiaoman.dev.asrUrl=http://你的电脑:8310/api/asr
  xiaoman.dev.address=你的电脑:3080
示例见 local.properties.example。不要把真实 IP/密钥写进源码或提交；scripts/check-privacy.sh 会拦内网 IP 和拆字符串躲检查。

## 硬约束（别踩）
- `targetSdk` 必须 28（≥29 禁止私有目录 execve，本地引擎起不来；已实测 error=13）——B2 分支除外
- `applicationId` 必须恰好 15 字符（Termux ELF 原地重写）
- 只支持 arm64-v8a
- 禁止 `git add -A`；只 add 自己改的文件
- 隐私 hook：内网 IP / API key / 聊天截图不许提交

## 验证纪律
- 实现派 agent；验证由没参与实现的 agent 做；「没验证=没做」
- 真机操作先拿 `scripts/tests/xm-device-lock.sh` 锁；启动 App 用 `xmctl launch`（本机 `am start` 会假成功）

## 参考
- `docs/CODE-DISCIPLINE.md`：三问 + 阈值 + 已知可删清单
- `docs/GATES.md`：能交付三关（A 保活 / B targetSdk B2 路线 / C 崩溃上报）