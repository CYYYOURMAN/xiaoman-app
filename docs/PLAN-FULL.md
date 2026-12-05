# 小满 · 全功能计划（DSH 对齐 + 小满独有）

> 2026-12-04 定。用户拍板：DSH 官方功能全部做（用计划模式分批推进）。
> 2026-12-04 再定：**不能只有入口/占位，功能要真实现**；双引擎同步留最后；主动说话在 Batch3 之后。

## 执行顺序（用户安排）
1. Batch 3 真功能（目标/计划/子代理/工作流/定时任务/技能 → 接引擎 API，不占位）
2. 主动说话（真实现：前台服务 + 通知 + 触发规则）
3. 双引擎同步（最后做）

## Batch 1 · P0 对话体验（已交付）
工具调用展示（过程组折叠）、中断/取消、会话重命名/归档、图片输入（待端到端）、语音输入（待端到端）

## Batch 2 · P1 体验（大部分已交付）
思考过程（完成后折叠，实时流待接 WS）、@引用、斜杠命令、消息反馈、会话分叉、工作区文件、系统通知

## Batch 3 · P2 高级（**要真功能，不是入口**）
| # | 功能 | 实现要点 |
|---|---|---|
| 3.1 | 目标（goal） | 接 DSH 的 goal 工具/session API：创建/查看/更新长期目标 |
| 3.2 | 计划（plan） | 接 plan 模式：拆步骤/查看/推进 |
| 3.3 | 子代理（subagent） | 接 subagent：派任务/看进度/收结果 |
| 3.4 | 工作流（workflow） | 接 workflow：定义/运行/查看 |
| 3.5 | 定时任务（schedule） | 接 schedule：到点执行（本地定时/通知） |
| 3.6 | 技能（skill） | 接 skill：列出可用技能/加载 |




## 世界 / 接入（先纯本地，后续）
- 用户拍板：**先纯本地**（世界服务/账号/公网接入都排后面）
- 世界 MVP = 本地「她的小日子」（HER-LIFE.md，不需要服务器）
- 真世界（多用户/接入）以后再说：需要公网入口（内网穿透 or 云服务器）+ 域名 HTTPS + 账号
- 服务器评估：新机 16核/13G/788G（跑满 Java，剩 6.6G）；旧机 4核/7.6G/420G（无公网通道，装 Tailscale 可用）

## 同步服务器（已上线 2026-12-04）
- xiaoman-sync：http://<服务器IP>:8319（局域网/Tailscale <Tailscale-IP>:8319）
- API：GET /api/health；POST /api/sync/upload?kind=session|memory|diary&name=；GET /api/sync/download；GET /api/sync/list；POST /api/sync/delete
- 鉴权：Authorization: Bearer <token>（token 在服务器 /srv/xiaoman-sync/token.txt，勿外泄）
- 代码 /srv/xiaoman-sync/（git 6062386），报告 docs/REPORT-2026-12-04-xiaoman-sync.md
- App 端接入：最后做（配 8319 + token）

## 插件功能（排后面）
- 设置→更多→插件：已装列表 / 安装 / 卸载 / 插件市场（预置推荐）
- 底层：App 从 npm registry 下载插件 tgz → 解压到 node_modules → 改 profile patch → 重启引擎生效（手机引擎无 npm，App 自己实现）
- 排期：Batch3 → 主动说话 → 插件 → 手机操控 → 双引擎同步（最后）

## Batch 4 · 小满独有
| # | 功能 | 顺序 |
|---|---|---|
| 4.1 | 主动说话（出事才说 + 想说话时，微信式推送） | 第 2 |
| 4.2 | 双引擎同步（手机↔服务器会话/记忆，C 架构） | **最后** |
| 4.3 | 登录页（已完成） | - |
| 4.4 | 用量/统计真实数据（session/projections） | 随 Batch 3 |
| 4.5 | 记忆热刷新 | 随同步 |

## 顺序与依赖
Batch 3 → 主动说话 → 双引擎同步。每批提交 + 真机截图 + detail-check PASS。
同一时间只一个 agent 改 app/src（串行）。

## 风险
- Batch 3 的 API 要查清（goal/plan/subagent/workflow/schedule/skill 的调用方式）
- 主动说话需要前台服务 + 通知权限 + 触发规则（何时/何事）
- 双引擎同步最大工程（会话 jsonl.zstd + 附件 + 记忆 md）