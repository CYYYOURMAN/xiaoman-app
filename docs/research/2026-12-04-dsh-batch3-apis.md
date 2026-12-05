# 小满 App · DSH 引擎 Batch 3 高级能力接口研究报告（goal / plan / subagent / workflow / schedule / skill）

> 研究日期：2026-12-04（北京时间）｜研究 agent：xiaoman-batch3-research（只读研究，未改 `app/src/`，未重启 dsh-web，未改引擎/profile/服务器配置）
> 委托：为 `docs/PLAN-FULL.md` 的 Batch 3（3.1 目标 / 3.2 计划 / 3.3 子代理 / 3.4 工作流 / 3.5 定时任务 / 3.6 技能）摸清 **DSH 0.2.2-rc.5 的真实接口**：接口名 / 参数 / 返回值 / 示例 JSON / App 怎么调 / 坑。
> 结论全部带出处（`文件:行号` 原文）或「实测」标签；源码路径相对 `/opt/dsh-server/node_modules/@deepseek-ai/`；未验证项集中在 §11。

---

## 0. 研究对象与方法（先对齐版本，别对错源码）

| 项 | 值 | 证据 |
|---|---|---|
| 服务器引擎 | `@deepseek-ai/dsh` **0.2.2-rc.5**，345 个 `@deepseek-ai/*` 包 | `/opt/dsh-server/node_modules/@deepseek-ai/dsh/package.json`；`ls …/@deepseek-ai \| wc -l` = 345 |
| 生产实例（只读探测） | `dsh web --host 127.0.0.1 --port 3090`（systemd `dsh-web`，7h 未重启） | `systemctl status dsh-web`、`ss -ltnp` |
| App 内置引擎 | 同版本 0.2.2-rc.5，`assets/engine.bin` 内 **336** 个包（Batch3 相关包**全部在**） | `tar tzf assets/engine.bin \| grep -E '(goal\|plan-mode\|subagent\|agent-team\|workflow\|schedule\|skill\|jobs)'` |
| App 引擎命令 | `node …/dsh/lib/bin.js --profile xiaoman --host 127.0.0.1 --port 3082 --no-open`（**没有 `web` 子命令**） | `EngineManager.kt:300-322` |
| App 引擎 DSH_HOME | `files/home/.dsh`；`HOME=files/home`；`DSH_HOME` 由 `EngineConfig.environment()` 注入 | `EngineConfig.kt:75-90` |
| App 身份 profile | `assets/xiaoman-profile/profiles/xiaoman/`（bundles = `dsh-base` + `dsh-web-app` + 小满 patch），由 `EngineProfile.ensureInstalled()` 铺到 `$DSH_HOME` | `EngineProfile.kt:36,68,96`；`profiles/xiaoman/package.json` |
| 实测手段 A（只读） | 生产 3090 RPC：`session/list`、`session/projections`、`goals/get`、`commands/list`；**没有**在产线做任何变更调用 | §A.2 |
| 实测手段 B（临时 lab） | 用同版本安装 + App 资产 profile 起了一个**临时引擎**（`DSH_HOME=/tmp/xm-lab/home`，`127.0.0.1:3095`），实测完即删；只影响 /tmp，不碰生产 | §A.2、§12 |
| 未做 | 未改 `app/src/`、未改 App 资产、未改 `~/.dsh` 生产 profile、未重启任何服务；lab 的 model 调用一律因缺 API key 失败（**未消耗模型 token**） | — |

> 版本提醒：本报告以 **0.2.2-rc.5** 为准。`/srv/dsh-engine`（重魔改源码树）与 `/opt/dsh-server` 可能不同；手机引擎升级后按 §A.1 重新核对接口是否还在。

---

## 0.5 结论速览（给 lead 的 15 条）

1. **Batch3 六项分两类**：`goal` / `schedule` / `skill` / `subagent`（数据面）的**宿主服务在 App profile 里已经开着**，App 今天就能调 RPC；`plan` 与 `subagent/workflow 的模型工具`、`skill 的加载工具`则**完全没挂**，必须改 profile patch。
2. **App profile 现状（lab 实测，非猜测）**：模型可见工具只有 **12 个**——`bash,edit,glob,grep,job_kill,job_list,job_output,read,read_image,web_fetch,working_directory,write`；`commands/list` 只有 `compact/export/feedback/permission`；`skills/list` 能返回 4 个 office 内置技能（但没 `tool-skill`，列了也加载不了）。
3. **已开但缺工具的插件（lab `pluginManager/listPlugins` 实测）**：`goal`、`goal-round-driver`、`subagent`、`agent-team`、`tool-agent-team`、`subagent-spawn-in-process`、`subagent-fork-in-process`、`skill`（注册表）、`schedule`、`ptc-runtime` 均 `enabled/active`；`command-goal`、`tool-goal`、`plan-mode`、`tool-subagent*`、`workflow-ptc`、`tool-workflow`、`tool-todo`、`skill-filesystem`、`tool-skill` 均 `disabled`。
4. **目标（goal）可用纯 RPC 做**：`goals/get|create|edit|pause|resume|complete|clear`（参数见 §2.2）。**但 `goals/create` 会立即把 goal 置为 `armed`**（源码 `dsh-goal/src/index.ts:299,320`），`goal-round-driver` 随即在会话空闲时自动起一轮模型请求（lab 实测：create 后 1 秒内 `roundsStarted:1` + `activation:"armed"` + `<goal_round>` 进 inbox）。App 的 goal UI 必须能接住「她开始自己干活」这件事。
5. **不挂 `tool-goal` 时模型无法自己完成/阻塞 goal**（工具不存在），只能 App 代按 `goals/complete|pause`；**建议给 preset 加 `tool-goal`**（模型可 `update_goal` 自证完成），或者做纯 App 托管 goal（`goal-round-driver` 同时 disabled 掉，避免自动跑）。
6. **计划（plan）不是 RPC，是插件能力**：必须给 preset 加 `plan-mode`（+ 可选 `tool-todo`）。开关是命令：`commands/execute` 行 `/plan`、`/plan off`（lab 实测：返回 `{"commandId":…,"result":{"kind":"success","text":"Plan mode on. Use /plan off to leave."}}`，`plan` 投影 `{active,pending}` 随之翻转）。
7. **计划正文与审批**：模型在 plan 模式调用 `exit_plan_mode({plan})`；计划 markdown 在 **`tool/call` 事件的 `arguments.plan`**，同时作为 `user-questions/request` waterfall 的 `question.detail` 下发。审批只有两条路：WS `$events` 收 waterfall → **HTTP `$events/result` 回 `{clientId,eventId,outcome:{kind:'result',value:{answers:[{id:'plan-review',selected:['Approve']}]}}}`**；或拒绝（`ASK_CANCELLED`）让回合结束、用户自己说修改意见。**没有 WS 应答者时审批直接 `NO_PROVIDER` 失败、不会挂死，但 plan 模式只能手工 `/plan off`**。
8. **子代理没有「派活 RPC」**：spawn 只能由模型调 `subagent`/`subagent_fork` 工具（要给 preset 加 `tool-subagent` + `tool-subagent-control`；两个 provider 已经开着）。App 能做的是**数据面**：`subagentCatalog`/`subagentTiming`/`subagent` 投影 + `session/list` 里的子会话行；续聊 `subagents/prompt`、中断 `subagents/interruptByUser`（§4.3）。
9. **工作流也只有工具**：要给 preset 加 `workflow-ptc` + `tool-workflow`（`ptc-runtime` 已开）。运行状态只能从**会话事件** `tool-workflow/run-start|agent-start|agent-end|run-end` + `tool/call`/`tool/result` 重建；后台运行是 `kind:"workflow"` 的 job，可用 `job/list`、`job/follow` 流看进度，`job/kill` 停。**没有任何 workflow RPC**。
10. **定时任务可以完全不改 profile 先用起来**（`schedule` 服务已挂）：`schedule/create|list|view|edit|run|history|deleteInactive|deliveryLimits`（§6.2）。三种 target：`session`（投到现有对话）/`new_once`（首次新建、之后复用）/`new`（每次新建）。到点投递是**一条 `source.kind='schedule'` 的 user 消息**，会触发模型回合；`schedule/changed` 推送用于刷新列表。
11. **技能**：`skills/list` RPC 现有可用且**冷会话可读**（`sessionId` → 用户可调用技能目录，含 `path/description/whenToUse/modelInvocable`）。要真正加载：preset 加 `skill-filesystem`（自定义/内置目录）+ `tool-skill`；技能文件是 `<root>/<name>/SKILL.md`（YAML frontmatter：`name`/`description`/`whenToUse`/`disable-model-invocation`/`user-invocable`）。lab 实测把 `$DSH_HOME/skills/hello/SKILL.md` 放进去后 `skills/list` 立刻能列出。
12. **推送事件已就绪**：`$events` 转发清单含 `goal/activation-changed`、`schedule/changed`、`user-questions/request`（waterfall）、`approval/request`（waterfall）、`api-session/status` 等（§1.3）。lab 实测收到 `emit: goal/activation-changed [{"sessionId":…,"goal":{"id":…,"revision":1,"activation":"armed"}}]`、`emit: schedule/changed []`。**但 App 现在没有 WebSocket 客户端**（无 okhttp 依赖，`EngineClient` 只有 HTTP），这是 Batch3 的硬前置之一。
13. **改 profile 的方式已验证**：往 `preset-xiaoman.plugins` 里加 `cordis:group`（planning/delegation）与工具行即可，`engine.bin` 不用动；lab 把 §附录 B 的 patch 打进去后引擎正常启动，模型工具 12 → **28 个**（`create_goal/get_goal/update_goal/todo_write/skill/schedule_*/subagent/subagent_fork/send_message/list_agents/wait_agent/workflow/…`），`/goal`、`/plan` 命令同时出现。代价：schema 固定 token 开销（standard preset 31 个工具，见 §A.2）。
14. **消息来源要分型渲染**：goal round = `user/message.source.kind='goal'`；subagent 结束通知 = `'subagent-settled'`（`dsh-subagent/src/continuation-messages.ts:29-30`）；定时提醒 = `'schedule'`（`dsh-schedule/src/runtime.ts:353`）。App 聊天页别把这些当用户手打消息。
15. **错误模型不统一**：`schedule/*` 有结构化 `error.code='schedule/input-invalid'` + `details.code`（`invalid_prompt/invalid_selector/invalid_rule/invalid_time_zone/not_future/time_out_of_range/frequency_too_high/subagent_session/internal_error`）；**goal 的领域错误被包成 `gateway/internal`，只有 message 人话**（lab 实测 stale revision / rounds exhausted 都是这样）。App 的 `EngineClient.rpc()` 只回 `result.value`、丢掉 `error.code/details`（`EngineClient.kt:121-134`），Batch3 要扩。

---

## 1. 地基：RPC、WebSocket、事件与挂载模型

> 这一节是六项能力共用的通道，先读它再看各节。协议细节与 Batch1-4 报告 §1 一致的部分只列要点，新增的是 **waterfall 应答**、**stream 流**、**profile 挂载平面**。

### 1.1 HTTP 一元 RPC（App 已在用）

请求/响应信封（`EngineClient.kt:86-135`、`dsh-client-connection/src/rpc-schema.ts`）：

```json
{"type":"client-request","rpcId":"xm-1-…","method":"goals/get","payload":{"args":{"agentId":"session-…"}}}
→ {"type":"server-response","rpcId":"xm-1-…","result":{"ok":true,"value":{…}}}
→ {"type":"server-response","rpcId":"xm-1-…","result":{"ok":false,"error":{"code":"gateway/arguments-invalid","message":"…","details":{…}}}}
```

- URL：`POST http://127.0.0.1:3082/api/<method>`，带 Cookie（`GET /?token=…` 303 换，`EngineClient.syncAuth()` 已做）。
- `args` 键名 = 方法参数名；Batch3 的常见坑是**把 `request` 包丢**（例如 `session/projections` 要 `{"request":{"sessionId":…}}`，而 `goals/get` 要平铺 `{"agentId":…}`）。
- `EngineClient.rpc()` 返回值丢失：失败只抛 `EngineException(message)`，`code/details` 没带回来；`value` 为空对象时 `optJSONObject("value")` 返回 `null` → 现在返回 `JSONObject()`。**Batch3 建议改成 `RpcResult(value, errorCode, details)`**。

### 1.2 WebSocket `/api/remote.mux`（Batch3 必须新增）

源码：`dsh-api-gateway/src/stream-protocol.ts:7-100`、`README.zh.md:49-94`。

- 路由：`ws://127.0.0.1:3082/api/remote.mux`，带同一个 Cookie。
- 打开逻辑流：`{"type":"open","streamId":"e1","endpoint":"$events","payload":{"args":{}}}`；取消：`{"type":"cancel","streamId":"e1"}`。
- Host → Client 帧：`{"type":"item","streamId":"e1","value": …}` / `{"type":"error","streamId":…,"error":{…}}` / `{"type":"end","streamId":…}`。
- 心跳：每 2s Ping 控制帧，连续两个周期无活动断开；**OkHttp 自动回 Pong**。
- 逻辑流 endpoint 有两类：
  - **事件流** `$events`：`payload.args = {}`；首帧 `{"type":"ready","clientId":"…","host":{"home":"…"}}`。
  - **流方法**：`session/follow`、`session/control`、`session/observeProjections`、`job/list`、`job/follow` 等；`payload.args` 与 HTTP 的 args 相同。

`$events` 的 downlink 帧（`stream-protocol.ts:34-100`）：

```json
{"type":"ready","clientId":"6b52…","host":{"home":"/home/server"}}
{"type":"emit","event":"goal/activation-changed","args":[{"sessionId":"…","goal":{"id":"goal-…","revision":1,"activation":"armed"}}]}
{"type":"waterfall","event":"user-questions/request","eventId":"…","agentId":"…","request":{"questions":[…]}}
{"type":"cancel","eventId":"…"}
```

**waterfall 应答**（plan 审批的唯一正确路径）：浏览器把结果作为 HTTP 一元调用回给 `$events/result`：

```text
POST /api/$events/result
{"type":"client-request","rpcId":"…","method":"$events/result",
 "payload":{"args":{"clientId":"6b52…","eventId":"…",
   "outcome":{"kind":"result","value":{"answers":[{"id":"plan-review","selected":["Approve"]}]}}}}}
```

- 规则原文（`dsh-api-gateway/README.zh.md:51`）：「无论 principal 是否为 owner，`$events` 与 `$events/result` 都要求 `peer.interactions === 'answer'`……只有 owner Peer 接收并回答转发的 waterfall，回复必须来自持有该事件流的同一 Peer。」
- `outcome` 三选一：`{kind:'next'}`（不接、交给下一个 listener）、`{kind:'result', value}`（回答）、`{kind:'rejected', error:{name,message,code?,details?}}`（拒绝，用于计划「要求修改」→ `ASK_CANCELLED`）。
- 实测（lab，`GET /?token=…` 拿到的 Cookie）：`$events` 开流成功并收到 `ready` → 说明浏览器 token 流程的 Peer 已是 `interactions=answer`；如果以后被拒（`gateway/interactions-forbidden`），用 `GET /connect?token=…&interactions=answer` 换 API Cookie 兜底。

### 1.3 可用事件 / 流 / 一元方法清单

**`$events` 转发事件（本报告关心的）**，原文清单 `dsh-api-remotes/src/remote-events.ts:24-58`：

| 事件 | 模式 | 用途 | 实测帧 |
|---|---|---|---|
| `goal/activation-changed` | emit | goal 续行 armed/disarmed 实时变化 | ✅ `args=[{sessionId, goal?:{id,revision,activation}}]` |
| `schedule/changed` | emit | 定时任务新增/改/删，重读目录 | ✅ `args=[]` |
| `user-questions/request` | **waterfall** | 计划审批 / ask_user_question 提问 | 待 App 端实测（协议见 §1.2） |
| `approval/request` | **waterfall** | 工具权限审批（当前 App 是 `danger-full-access`+`approval:never`，基本不会出现） | — |
| `api-session/status` | emit | `[sessionId, running]`，回合开始/结束 | ✅ |
| `api-session/error` | emit | `[sessionId, message]`（lab：无 API key 时收到） | ✅ |
| `api-session/added/removed/activity` | emit | 会话列表增删/活动（`schedule new` 目标会新建会话，靠它刷新） | 源码 |

**流方法**：`job/list`（`{sessionId}` → 首帧 `{"type":"rows","jobs":[JobView…]}`，全量替换）、`job/follow`（`{sessionId?,jobId,from?}` → `opened/output/status` 帧，可看后台 job 输出）、`session/follow`（快照+事件+assistantStream，Batch2.1 已研究）、`session/control`（宿主级投影 baseline/change）、`session/observeProjections`（`ready` 后逐事件推 `{type:'projection',seq,changes:[{key,val}]}`，`types.ts:670-675`）。

**一元方法（Batch3 相关，全部实测路由存在）**：`goals/*`、`subagents/*`、`agentTeams/setEnabled`、`schedule/*`、`skills/list`、`job/kill`、`commands/list|execute`、`session/projections|list|events|state|create|prompt`。找不到的：**workflow 无任何 RPC**、**subagent 无 spawn RPC**、**skill 无 load RPC**（模型工具专属）。

### 1.4 profile 挂载模型：host-plane 已开，preset-plane 才给模型工具

DSH 0.2.2 的 web 表面把“agent 的东西”（工具/提示/委派后端）放进 **agent preset**，宿主服务留在 host-plane。原文：`dsh-web-app/cordis.patch.yml:497-506`「Every row below composes what ONE agent contributes to the host registries…The Web surface disables them here and lets each session mount a preset instead.」各能力行归属：

| 能力 | host-plane（App 现状） | preset-plane（要在 `preset-xiaoman.plugins` 里加） |
|---|---|---|
| goal | `goal` ✅、`goal-round-driver` ✅ | `command-goal`、`tool-goal` |
| plan | 无 | `plan-mode`（组内） |
| todos | 无 | `tool-todo` |
| subagent | `subagent` ✅、`subagent-spawn/fork-in-process` ✅、`agent-team` ✅、`tool-agent-team` ✅ | `tool-subagent-control`、`tool-subagent`(spawn)、`tool-subagent-fork` |
| workflow | `ptc-runtime` ✅ | `workflow-ptc`、`tool-workflow` |
| schedule | `schedule` ✅ | `tool-schedule` |
| skill | `skill`（注册表）✅ | `skill-filesystem`、`tool-skill` |
| jobs | `jobs-local` ✅ | `tool-jobs`（App 已加） |

证据：`dsh-base/cordis.patch.yml:312-455`（基础 insert 行）、`dsh-web-app/cordis.patch.yml:543-608`（host 行 disabled 清单）、`dsh-web-app/presets/cordis.patch.yml:41-132`（官方 full preset 的写法，可照抄）。

**App xiaoman profile 的实测现状**（临时 lab，`pluginManager/listPlugins` + 模型 `request/header.tools`）：

- 工具 12 个（见 §0.5 #2）；`commands/list`：`compact | export | feedback | permission`；`skills/list`：`office` 系 4 项。
- 投影 keys（空白会话 `session/projections`）：`agentPreset, agentTeam, contextBreakdown, contextPressure, conversationContinuation, goal, imageLimits, inbox, modelSelection, permissions, plan, sessionListMetadata, sessionStats, subagent, subagentCatalog, subagentTiming, title, todos, tokenUsage, turnOutline, userQuestions, workingDirectory`（22 个）。
  - ⚠️ **坑**：`plan`/`todos` 键存在但恒为默认值（`{"active":false,"pending":false}` / `null`）——因为 web-app bundle 还声明了 `standard/ptc` 等 preset，`agent-presets` 会 **eagerly load** 所有 preset 让它们的 `plan-mode/tool-todo` 投影单元在进程级注册（原文 `dsh-agent-preset-registry/src/index.ts:91-96`「Register and eagerly load a definition」）。**不要用「键存在」判断能力已挂**，要用工具/命令/有效数据判断。

### 1.5 改 profile 的正确方式（lab 已验证）

- 位置：`app/src/main/assets/xiaoman-profile/profiles/xiaoman/cordis.patch.yml` 的 `- insert: / preset-xiaoman / config.plugins:` 列表（`…/cordis.patch.yml:23-74`）。
- 新插件行必须写成 `- id: … / name: …` 放进 plugins（或 `cordis:group` 组）；**顶层 `- id:` 是覆盖语义，不是新增**（引擎技能里的已记录坑）。
- 改完把 `EngineProfile.VERSION` +1（`EngineProfile.kt:36`），老手机会重新铺 profile；`memory/` 仍在 `SEED_ONLY_PREFIX` 保护下不覆盖（`:54,154`）。
- `engine.bin` **不用动**：Batch3 六项依赖包全在 336 个包里（§0）。
- lab 验证：把 §附录 B 的片段插进去 → 引擎启动无报错，工具 12→28、命令 +`goal`+`plan`、`skills/list` 能列出 `$DSH_HOME/skills/hello`（§A.2 有完整输出）。**注意**：这是 lab 验证，未跑真机；Android 上的 `workflow-ptc` 子进程与 `skill-filesystem` watcher 仍需真机验证（§11）。

### 1.6 错误模型（App 要按类型处理）

| 层 | 形状 | 例子（实测） |
|---|---|---|
| 网关参数错 | `error.code='gateway/arguments-invalid' / 'gateway/input-invalid'`，`details.endpoint` | `goals/get` 少 `agentId` → `missing "agentId"` |
| session 忙/不属本树 | `error.code='session/agent-busy'`，`details.reason` | 对 subagent 会话调 `goals/get` → `owned by subagent routing` |
| 领域错误 | **多数被包成 `gateway/internal`，只有 `message`**（goal 9 个 `GOAL_*` code 不落到 wire） | `stale goal ref …; current is … revision 2`、`exhausted 1 goal rounds` |
| schedule 输入 | `error.code='schedule/input-invalid'` + `details.code` | `invalid_selector`、`not_future`… |
| 流方法走 HTTP | `error.code='gateway/signature-invalid'`「stream Remote methods must be opened through the stream carrier」 | `job/list` 用 HTTP 调 → 该错 |

App 建议：`EngineClient.rpc` 保留 `code/details`；goal 用 `message` 直接显示（已经是人话），schedule 把 `details.code` 映射成中文「原因+怎么办」。

---

## 2. 目标（goal）

### 2.1 一句话结论

goal 是**宿主服务（host-plane）+ 会话持久事件 + 可选模型工具**三件套：App 用 RPC `goals/*` 就能创建/查看/暂停/完成（**不用改 profile**）；模型侧工具（`get_goal/create_goal/update_goal`）与 `/goal` 命令要加进 preset 才有。**`goals/create` 会 arm 自动续行，立即触发 `goal-round-driver` 在空闲时起新回合**，这是接入设计里最容易踩的一条。

### 2.2 RPC（Typert Remote，App 直接可用）

源码：`dsh-goal/lib/typert.remote-client.d.ts:44-50`（方法签名）、`dsh-goal/src/index.ts`（服务实现）。

| 方法 | args（HTTP `payload.args`） | 返回 value | 说明 |
|---|---|---|---|
| `goals/get` | `{"agentId":"session-…"}` | `GoalView` 或**无 value**（`{"ok":true}`） | 无当前 goal 时 value 省略（lab 实测） |
| `goals/create` | `{"agentId":…,"request":{"objective":"…","maxGoalRounds"?:256}}` | `{"ref":{"id":"goal-…","revision":1}}` | **create 即 armed**（源码 :299「Create and arm a goal」、:320 `'armed'`） |
| `goals/edit` | `{"agentId":…,"ref":{"id","revision"},"request":{"objective"?,"maxGoalRounds"?}}` | `GoalView` | 不动 phase/activation；CAS，旧 revision 报错 |
| `goals/pause` | `{"agentId":…,"ref":…}` | `GoalView` | phase→paused，disarmed；运行中的 round 会被中止 |
| `goals/resume` | `{"agentId":…,"ref":…}` | `GoalView` | 重新 armed；paused 状态 / 会话恢复后的 active 都能 resume；**round 用尽会被拒** |
| `goals/complete` | `{"agentId":…,"ref":…}` | `GoalView` | phase→complete，disarmed |
| `goals/clear` | `{"agentId":…,"ref":…}` | `{"id","revision"}`（GoalRef） | 删当前 goal，历史留在会话日志 |

`GoalView`（`dsh-goal/src/types.ts:90-105`）字段：`id, revision, objective, phase('active'|'paused'|'blocked'|'complete'), blockedReason?{code,message}, maxGoalRounds, roundsStarted, createdAt, updatedAt, activation('armed'|'disarmed')`。

**实测 JSON**（生产 3090，对顶层空闲会话 `goals/get`，objective 截断）：

```json
{"type":"server-response","rpcId":"probe-2","result":{"ok":true,"value":{
  "id":"goal-bb8793ef-40e2-4466-99b8-fa2957e9b4fe","revision":2,
  "objective":"小满 App 全功能完成（PLAN-FULL 的 Batch 1-4 全部实现并真机验收）…",
  "phase":"active","maxGoalRounds":256,"roundsStarted":0,
  "createdAt":1796324582842,"updatedAt":1796324656169,"activation":"armed"}}}
```

**实测 JSON**（lab，完整生命周期，objective 原样）：

```json
// goals/create
{"ok":true,"value":{"ref":{"id":"goal-18721cd4-…","revision":1}}}
// 1 秒后 goals/get（注意 roundsStarted 已变 1、activation 先 armed 后被 error disarmed）
{"ok":true,"value":{"id":"goal-18721cd4-…","revision":1,"objective":"Batch3 目标 E2E 测试",
 "phase":"active","maxGoalRounds":1,"roundsStarted":1,
 "createdAt":1796328931955,"updatedAt":1796328931955,"activation":"disarmed"}}
// goals/pause
{"ok":true,"value":{…,"revision":2,"phase":"paused","activation":"disarmed"}}
// goals/resume（round 用尽）
{"ok":false,"error":{"code":"gateway/internal",
 "message":"goal \"goal-18721cd4-…\" exhausted 1 goal rounds; increase maxGoalRounds before resuming","details":{}}}
// goals/clear（拿旧 revision 1 去 clear，被 CAS 拒）
{"ok":false,"error":{"code":"gateway/internal",
 "message":"stale goal ref \"goal-18721cd4-…\" revision 1; current is \"goal-18721cd4-…\" revision 2","details":{}}}
```

> 读法：**永远用上一次返回的 `{id,revision}` 做下一次变更**（快照即 CAS）；错误信息本身可直接给 UI 看，但**没有结构化 code**。

### 2.3 事件 / 投影 / 持久事件

| 通道 | 名字 | 形状 | 用途 |
|---|---|---|---|
| 会话持久事件 | `goal/change` | `{kind:'goal/change',version:1,operation,goal:{id,revision,objective,phase,maxGoalRounds,blockedReason?},roundsStarted,createdAt,updatedAt}`；clear 为 `{operation:'clear',cleared:GoalRef,clearedAt}` | 真相源；从 `session/events` 拉历史/恢复 UI（`dsh-goal/src/domain.ts:24-44`） |
| 会话投影 | `goal` | `{goal:GoalSnapshot,roundsStarted,createdAt,updatedAt} \| null` | **App 读状态首选**：`session/projections` 或 `session/list` 行内 projections（`dsh-goal/src/types.ts:107,136`） |
| 宿主事件（scoped，不转发） | `goal/changed` | `{agent,change:GoalChanged}{operation,ref,goal?:GoalView}` | 插件内部用；App 收不到 |
| **转发事件（$events）** | `goal/activation-changed` | `{sessionId, goal?:{id,revision,activation}}` | 唯一推送的 goal 事件，用于刷新 armed/disarmed 徽标（lab 实测帧见 §1.3） |

真实会话事件样例（生产会话日志 `session.v4.jsonl.zstd` 原文）：

```json
{"type":"goal/change","seq":19638,"time":1796224263979,"data":{"kind":"goal/change","version":1,
 "operation":"create","goal":{"id":"goal-9a676016-…","revision":1,"objective":"把 AI Hub 做成自用的「全能平台」…",
 "phase":"active","maxGoalRounds":60},"roundsStarted":0,"createdAt":1796224263979,"updatedAt":1796224263979}}
```

lab WS 实测帧：`emit: goal/activation-changed [{"sessionId":"session-ff3e…","goal":{"id":"goal-1872…","revision":1,"activation":"armed"}}]`；出错后同一帧 `activation:"disarmed"` + `emit: api-session/error [sessionId,"llm-deepseek: no API key…"]` + `emit: api-session/status [sessionId,true/false]`。

### 2.4 模型工具与命令（要挂 preset）

工具（`dsh-tool-goal/src/index.ts`；schema 原文 `dsh/docs/tool-catalog.zh.md:1576-1670`）：

| 工具 | 参数 | 返回 |
|---|---|---|
| `get_goal` | 无 | 紧凑 JSON：`{"goal":null}` 或 `{"goal":{id,revision,objective,phase,roundsStarted,maxGoalRounds,blockedReason?},"activation":"armed"\|"disarmed"}` |
| `create_goal` | `objective`（必填）、`max_goal_rounds` | 同上（创建后） |
| `update_goal` | `goal_id`、`revision`、`action`（edit/pause/resume/complete/blocked）、`objective?`、`max_goal_rounds?`、`blocked_reason?` | 同上 |

权限原文（`dsh-tool-goal/README.zh.md:33-35`）：「`create`、`edit`、`pause` 和 `resume` 还要求运行时根 agent 的当前轮次中存在人类直接消息——subagent 或非人类生产方不能创建或编辑 goal」；`blocked` 在连续 Round 达到 `blockedAfterConsecutiveRounds`（默认 3）前会被机械拒绝。只挂服务 + driver、不挂工具时，**模型永远不会自己 complete/block**。

命令（`dsh-command-goal`，需 `commands` 服务 + 命令适配器；web preset 已内置）：`/goal`（查看）、`/goal <objective>`（创建并启用续行）、`/goal edit <objective>`、`/goal pause`、`/goal resume`、`/goal clear`（`dsh-command-goal/README.zh.md:36-41`）。App 可直接 `commands/execute` 发这些行（机制同 §3.2 的 `/plan`）。

### 2.5 App 怎么调（建议实现）

**A. 状态展示（必做，成本最低）**
- 首次/刷新：`session/projections` → `values.goal`（或 `session/list` 行内 projections 的 `goal`，但那是 cached hints、可能滞后）。`goal=null` 表示无目标。
- 实时：WS `$events` 收 `goal/activation-changed` 刷新 armed 徽标；回合开始/结束用 `api-session/status`。
- UI 建议：会话输入框上方一条 goal bar（对齐 Web 的 GoalBar）：显示 objective、phase、`roundsStarted/maxGoalRounds`、activation；按钮「暂停/继续/完成/编辑/清除」。

**B. 变更（App 直接 RPC，无需模型）**
- 创建：`goals/create`；成功后**立刻把会话标成 running 预期**（driver 会启动一轮），并用 `session/projections` 刷新；若希望先不自动跑：创建后立即 `goals/pause`（create 与 pause 之间可能已起 1 轮——lab 实测 create 后约 0.3s 就起；要绝对不跑只能先把 `goal-round-driver` disabled，见 §2.6）。
- 完成/暂停/编辑：按当前 `{id,revision}` 调对应方法；失败（stale/exhausted）直接把 `message` 给用户看。
- 目标内容编辑：用 `goals/edit`（不改变 phase/activation）。

**C. 是否给模型 goal 工具**
- **推荐加 `tool-goal`**：否则 goal 永远只能由 App 代按完成——「她自己在推进」的产品感会打折；加了以后模型能用 `update_goal` 自证完成/上报 blocked。
- 若产品决定「goal 只是 App 的提醒条、不要她自动跑」：把 `goal-round-driver` 也 disabled，且不加 `tool-goal`，只保留 `goal` 服务 + App UI。

### 2.6 坑（goal）

1. **create 即 armed + 自动起轮**：lab 实测 `roundsStarted` 从 0→1、`goal/activation-changed` armed 帧、`api-session/status [sid,true]`。App 要有「她开始干活」的 UI（输入框禁用/停止按钮），否则用户以为卡死。
2. **旧 revision 必被拒**：CAS 快照。App 每次变更前用最近一次返回的 revision；并发操作（例如用户连点暂停两次）第二个会报 stale——建议 single-flight + 收到失败后重读。
3. **round 用尽无法 resume**：`exhausted N goal rounds; increase maxGoalRounds before resuming`。UI 要么提供「提高上限」（`goals/edit` 改 `maxGoalRounds`）再 resume，要么把按钮置灰。
4. **activation 不持久**：进程重启/会话 resume/fork 后 active goal 会变 disarmed（README「激活状态是进程本地的」）；App 恢复会话时要显式 `goals/resume` 才会继续。
5. **一个会话只有一个 goal**：未完成 goal 必须先 edit/pause/resume/complete/block/clear 才能被替换（已完成可直接替换）。
6. **cold session 调 goals/get 会触发 agent resume**：生产实测对一个 `agentAvailable:false` 的旧会话调 `goals/get` 报 `resume failed … already exists`（网关内部 bug 迹象）。App 只对**当前打开的会话**调；列表页用 `session/list` 的 projections 即可。
7. **subagent 会话不能调 goals/* **：报 `session/agent-busy / owned by subagent routing`（生产实测）。子会话的 goal UI 不可用（本来也不该用）。
8. **错误无结构化 code**：`GOAL_STALE_REVISION` 等 9 个领域 code（`dsh-goal/src/domain.ts:94-102`）只存在于内部，wire 上是 `gateway/internal` + message；App 不要按 code 分支，只能按 message 或本地状态判断。
9. **goal 投影在 session/list 里是 cached hints**：只有 `session/projections`（活会话）才是精确 cut；列表刷新后以 RPC 结果为准。
10. **自动 round 的 token 成本**：每个 round 都是完整模型请求；`maxGoalRounds` 默认 256，App 创建时应显式给一个小上限（如 10/20），并在 UI 显示剩余轮数。

---

## 3. 计划（plan）与步骤列表（todos）

### 3.1 一句话结论

plan 模式 = **`plan-mode` 插件（preset 内）+ `/plan` 命令 + `plan` 投影 + `exit_plan_mode` 工具 + user-questions 审批**；**没有任何 plan RPC**。计划正文在模型工具调用参数里；「步骤列表」是另一个模型工具 `todo_write` 产生的 `todos` 投影，两者不是一回事（plan 是待评审的整体方案，todos 是执行清单）。

### 3.2 开/关 plan 模式（命令 RPC）

- 前置：preset 加 `plan-mode`（含 `section` 引导文本）；`commands` 服务与 `userQuestions` 服务是 host-plane 已有（不用加）。
- 命令描述（生产 3090 `commands/list` 实测）：`{"name":"plan","input":{"hint":"[off|message]"}}`——实际 form：`/plan` 进入、`/plan <message>` 带一句话进入、`/plan off` 退出。只有 `off` 是控制词（其余后缀是消息，会 `agent.steer()` 成用户消息）。
- 调用：`commands/execute`，args = `{"agentId":"session-…","line":"/plan","submittedAttachments":[]}`。
- lab 实测返回：

```json
// 进入
{"ok":true,"value":{"commandId":"cmd-5ba8f3c8-1","result":{"kind":"success","text":"Plan mode on. Use /plan off to leave."}}}
// 退出
{"ok":true,"value":{"commandId":"cmd-5ba8f3c8-2","result":{"kind":"success","text":"Plan mode off."}}}
```

- 状态投影 `plan`：`{active:boolean,pending:boolean}`（`dsh-plan-mode/src/types.ts:21-24`）。lab 实测 `/plan` 后 `{"active":true,"pending":false}`，`/plan off` 后 `{"active":false,"pending":false}`。
- `pending` 语义：一轮进行中发出的模式切换要等下一个被接受的 in-turn pre-step 才落日志；落盘前 `active` 还是旧值、`pending=true`。App 显示「正在切换」用 `pending`。
- 退出方式还有：模型审批通过后静默退出；以及 `/plan off` 兜底（审批通道不可用时用）。

### 3.3 计划内容与审批（exit_plan_mode + user-questions waterfall）

工具（`dsh-plan-mode/src/index.ts:278-300`；schema `dsh/docs/tool-catalog.zh.md:676-701`）：

```json
// 模型调用（tool/call 事件里 arguments 为 JSON 字符串，parse 后）
{"plan":"# 计划标题\n\n…markdown…"}
// 工具结果
{"approved":true}   // 或 {approved:false}（用户收起面板自己说）
```

- `exit_plan_mode` 的可见性：**进入 plan 模式后才出现在工具目录**（progressive disclosure：首次进入时追加，之后切换只改引导）。App 在历史里看到未知工具名 `exit_plan_mode` 时按「计划审批卡」渲染。
- 审批 question 形状（`src/index.ts:73-79,316-333`）：

```json
{
  "id":"plan-review","header":"Plan review",
  "question":"Approve this plan and leave plan mode?",
  "detail":"# 计划标题\n\n…完整 markdown…",
  "options":[
    {"label":"Approve","description":"Leave plan mode; the plan is carried out from the next step."},
    {"label":"Keep planning","description":"Stay in plan mode; feedback goes back to the model."}
  ],
  "intent":{"kind":"plan-review","approve":"Approve","callId":"call_…"}
}
```

  常量：`REVIEW_ID='plan-review'`、`APPROVE_LABEL='Approve'`、`KEEP_PLANNING_LABEL='Keep planning'`（`src/index.ts:73-79`）。
- 下发通道：`user-questions/request` waterfall（`dsh-api-remotes/src/remote-events.ts:57`），gateway 会去掉 `agent`/`signal`，request = `{questions:[…], wait?}`（`dsh-user-questions/src/types.ts:146-160`）。
- **批准**：`$events/result` 的 outcome=`{kind:'result',value:{answers:[{id:'plan-review',selected:['Approve']}]}}` → 工具返回 `{approved:true}`，plan mode 在下一步静默退出，模型开始执行。
- **要求修改（带反馈继续规划）**：outcome=`{kind:'result',value:{answers:[{id:'plan-review',selected:['Keep planning'],custom:'反馈文本'}]}}` → plan-mode 抛出错误（含反馈），模型收到工具错误后修订计划并再次 `exit_plan_mode`。
- **要求修改（收起、自己说）**：outcome=`{kind:'rejected',error:{name:'UserQuestionError',code:'ASK_CANCELLED',message:'…'}}` → 工具返回 `{approved:false}`，当前回合结束（不花模型请求），用户下一条消息继续（plan 模式仍开）。Web UI 的「要求修改」走的就是这条（`dsh-client-ui-user-questions/README.zh.md`「以 `ASK_CANCELLED` 拒绝等待」）。
- **没有 WS 应答者时**：userQuestions.ask() 的 fallback 以 `NO_PROVIDER` 拒绝（`dsh-user-questions/src/index.ts:341,346`），plan-mode 把错误抛给模型 → 工具失败。**不会挂死**，但 App 不实现 WS 就永远批不了计划。

### 3.4 步骤列表 todos（可选，但「拆步骤」产品感需要它）

- 前置：preset 加 `tool-todo`（config `allowParallelInProgress` 必填，Web 全量 preset 用 `true`）。
- 工具：`todo_write`，参数只有 `todos:[{content,status}]`，**整表替换**；返回 `"Updated todo list: <pending> pending, <inProgress> in progress, <completed> completed."`（schema `dsh/docs/tool-catalog.zh.md:2607-2657`）。
- 投影：`todos` = `TodoItem[] | null`——最新 `todo/write` 列表；下一轮开始时清空、`turn/end` 保留（`dsh-tool-todo/src/index.ts:120-133`）。App 用 `session/projections` 读，或用 `session/observeProjections` 推。
- App 只读展示清单（勾选状态来自模型，App 不提供改）；想「推进某一步」只能发消息让模型自己更新。

### 3.5 App 怎么调（建议）

1. **入口**：输入框旁「计划」按钮 → `commands/execute("/plan")` → 按钮变激活态（读 `plan.active`）→ 用户说需求（正常 prompt）。
2. **审批卡**：WS `user-questions/request` 收到 `intent.kind=='plan-review'` → 渲染计划卡（`question.detail` 全文，可折叠）；按钮「同意执行」= Approve 答案；「要求修改」= rejected ASK_CANCELLED（或带反馈的 Keep planning）。**同一时间只允许一个待处理请求**，后到的排队。
3. **进度**：`exit_plan_mode` 的工具调用/结果 + `plan` 投影 + 后续 `todos` 清单。
4. **兜底**：审批通道不可用（App 被杀/WS 断）时给用户「退出计划模式」按钮（`/plan off`）；重连后 pending waterfall 会用同一 eventId 重放（gateway README :92），App 的 WS 重连要能处理。
5. **不要**把 `plan.active=false` 当作「没有计划」；计划正文在历史 `exit_plan_mode` 的 tool/call 参数里，App 回放历史时可重建计划卡。

### 3.6 坑（plan）

1. **WS 是硬前置**：没有 `interactions=answer` 的 `$events` 连接，审批必然 `NO_PROVIDER`；App 现有 HTTP-only 客户端必须先补 WS（OkHttp WebSocket）。
2. **投影键误判**：`plan`/`todos` 键在能力未挂时也可能存在（默认值），见 §1.4；判断「plan 可用」应看 `commands/list` 里有没有 `plan` 命令（或直接用 App 控制的 profile 版本判断）。
3. **`exit_plan_mode` 只在 plan 模式可执行**；plan 模式外的调用失败（`only available in plan mode`）。
4. **答案必须精确**：Approve 必须 selected 恰好是 `['Approve']` 且无 custom，否则走「继续规划」分支。
5. **审批是 owner Peer 专属**：App 的 WS 与 HTTP 必须用同一个 Cookie/Peer；换 token/重连后旧 waterfall 要用同一 eventId 重放。
6. **`/plan off` 带附件会被拒**（模式变更前失败）——App 退出按钮不要带附件草稿。
7. **plan 模式不强制只读**：它只是提示词软约束（README「引导而非强制」），真正限制执行要靠 sandbox/approval；小满 profile 是 `danger-full-access` + `never`，plan 期间模型理论上仍可写（靠它自己遵守引导）。
8. **todos 与 plan 别混**：`todo_write` 在 plan 模式里被明令禁止用来记计划（`plan-mode` section 原文「Do not use todo_write to track this planning phase」）。

---

## 4. 子代理（subagent）与 Agent Team

### 4.1 一句话结论

**没有「spawn 子代理」RPC**：派活只能由**模型**调用 `subagent` / `subagent_fork` 工具（需 preset 加 `tool-subagent` + `tool-subagent-control`；`subagent` 服务与两个 provider 已开）。App 能做完整数据面：**目录/进度/子会话浏览/续聊/中断**（RPC 已实测存在），以及可选的 Team 任务板（`agentTeams/setEnabled` + `team_task_*` 工具）。

### 4.2 模型工具（preset 缺、要加）

配置（官方 preset 写法 `dsh-web-app/presets/cordis.patch.yml:91-113`）：

```yaml
- id: tool-subagent-control
  name: '@deepseek-ai/dsh-tool-subagent-control'
  config: { interrupt: false }        # App 想给用户「停止」按钮就设 true 才有 interrupt_agent 工具
- id: tool-subagent
  name: '@deepseek-ai/dsh-tool-subagent'
  config: { provider: spawn, toolName: subagent, modelSelection: true, modelDiscovery: true }
- id: tool-subagent-fork
  name: '@deepseek-ai/dsh-tool-subagent'
  config: { provider: fork, toolName: subagent_fork }
```

工具 schema（原文 `dsh/docs/tool-catalog.zh.md:2211-2357`）：

| 工具 | 参数 | 结果 |
|---|---|---|
| `subagent` | `description`（3-5 词）、`prompt`（完整自包含任务）、可选 `name`、`cwd`；`modelSelection` 开时还有 `provider/model/reasoning_effort`；`allowedAgentPresets` 开时还有 `agent_preset` | 规范结果 `{kind:'activation', name:'reviewer'}`；工具立即返回、不等待结果；子代理结束时父会话收到完成通知（user/message，`source.kind='subagent-settled'`） |
| `subagent_fork` | 同上（继承已完成轮次；不支持模型选择/preset 默认） | 同上 |
| `send_message` | `agent`（`list_agents` 的名字：`lead` 或 `reviewer/checker`）、`message` | `message delivered to agent <name>` + `{messageId}` |
| `list_agents` | 无 | `[{name,status,description?}]`；`status` 只有 `running`/`inactive`（**不代表成功/完成**） |
| `interrupt_agent` | `agent`（后代名） | 只停当前轮次；本地目标可继续，外部执行永久停 |
| `wait_agent` | `timeout_ms`（10000-3600000，默认 30000） | `{timedOut:boolean}` |

命名/容量（`dsh-subagent/README.zh.md`）：名字 1-32 小写字母数字连字符、不能 `lead`；默认 `agent-1`、`agent-2`…；根名 `lead`，全路径 `reviewer/checker`；每棵树在线子代理默认上限 **8**（`maxActiveSubagents`）；深度默认 **1**（`maxDepth`）；子会话结果自动进父会话，最多带结构化结果/诊断。

### 4.3 App 侧 RPC（实测路由存在）

| 方法 | args | 返回 | 用途 |
|---|---|---|---|
| `subagents/prompt` | `{"request":{"requestId":"…","childSessionId":"…","delivery":"queue"\|"steer","content":[{"type":"text","text":"…"}],"clientTimeZone"?:"Asia/Shanghai"}}` | `{"messageId":"…"}` | 给**已存在**的可继续子代理续聊（App 直接和子代理说话） |
| `subagents/interruptByUser` | `{"childSessionId":"…"}` | `{"accepted":true}` | 用户点「停止」子代理当前轮 |
| `agentTeams/setEnabled` | `{"agentId":"session-…","enabled":true}` | `void` | 开关 Team 模式（任务板 + team_task_* 工具） |

错误码（`dsh-subagent/src/control-types.ts`）：`subagent/not-resumable`、`subagent/unauthorized`、`subagent/delivery-unavailable`、`subagent/attachment-invalid`、`subagent/invalid-time-zone`。权限原文（`dsh-client-ui-subagent/README.zh.md:46`）：「提示词经由 `subagents/prompt` 路由，由运行时校验创建地址和在线 Team 根」。

### 4.4 数据源（App 的「子代理面板」）

| 数据 | 位置 | 形状 |
|---|---|---|
| 直接子代理目录 | 会话投影 `subagentCatalog` | `[{id,createdAt,mode:'one-shot'\|'continuable'\|'external'\|'unknown',label?,name?}]`（`dsh-subagent/src/projection-types.ts:31-95`） |
| 子代理状态 | 会话投影 `subagentTiming` | `{settledMs,active?:{since,through},lastTurnCompleted?}` |
| 本会话自己的身份 | 会话投影 `subagent` | `{mode,label,seq}\|null` |
| 子会话行 | `session/list` 的 items | 子会话有 `parentSessionId`、`origin:'subagent'`；列表行含 projections（同上） |
| Team 任务板 | 会话投影 `agentTeam` | `{enabled,tasks:[{id,revision,subject,description,status,ownerId?,ownerName?,blockedBy,writeScopes,ready,writeScopeWarnings}],failure?}`（`dsh-agent-team/src/types.ts:78-107`） |
| 子代理对话 | `session/events`（childSessionId） | 普通会话事件流；App 打开子会话页即可 |

**实测样例**（生产会话 projections 原文，已裁剪）：
```json
"subagentCatalog":[{"id":"d230e4da-…","createdAt":1796049085844,"mode":"continuable","label":"agent-generic 风险配置 fail-closed","name":"impl-risk"}]
"subagentTiming":{"settledMs":626414,"lastTurnCompleted":true}
"subagent":{"mode":"continuable","label":"清理会话搜索索引残留","seq":0}
"agentTeam":{"enabled":false,"tasks":[]}
```

### 4.5 App 怎么调（建议）

- **「她派了谁」列表**：`session/projections` → `subagentCatalog` + 每个子会话的 `subagentTiming`（轮询/observeProjections）；状态用统一 UI status（running/inactive），**不要显示「成功」**（inactive 可能是失败/取消）。
- **子代理详情**：点一行 → 打开子会话（`session/events` 以 childSessionId 拉历史，App 现有 fetchEvents 可直接复用；工具卡显示同主会话）。
- **续聊**：输入框 → `subagents/prompt`（`delivery:'queue'` 或 `'steer'`）；错误按 §4.3 映射人话（如「这个子任务已经不能继续了」）。
- **停止**：`subagents/interruptByUser`；想让模型也能停，把 `tool-subagent-control` 的 `interrupt` 设 `true` 获得 `interrupt_agent`。
- **「派活」入口**：没有 RPC，产品上有两种做法：
  1. 用户说需求 → 模型自己判断用 `subagent`（系统提示已有委派指引）；
  2. App 的「派给子代理」按钮 = 发送一条明确 prompt（如「把这件事拆给一个 subagent 独立做：<内容>」），由模型调用工具。**不要**伪造工具调用事件。
- **Team 任务板（可选）**：`agentTeams/setEnabled` 打开 → 根会话模型获得 `team_task_*` 工具与 Team 策略；App 可用 `agentTeam` 投影只读展示任务板。注意 `tool-agent-team` 是 host-plane 已开，**打开后影响该根会话所有成员**，小满产品里慎用。

### 4.6 坑（subagent）

1. **别把子代理当用户在聊天**：子会话是独立会话，父会话只会多一条 `subagent-settled` 用户消息；App 列表要按 `origin/parentSessionId` 过滤，避免小满主聊天被一堆子会话刷屏。
2. **`subagents/prompt` 只对可继续子代理有效**；one-shot/external 目标报 `subagent/not-resumable`。
3. **授权按树**：只能对同一 subagent 树内、且根在线时续聊/中断；App 只对当前根会话 `subagentCatalog` 里的 child 发。
4. **catalog 只记成员关系，不带执行状态**（源码「目录仅在创建时记录一次成员关系，不携带执行状态」）；状态要另读 `subagentTiming` + 子会话 activity。
5. **容量 8 / 深度 1**：超了 `ACTIVATION_LIMIT_REACHED`；App 不用处理（模型会收到错误），但 UI 要能显示「她派不动了」。
6. **完成通知是模型可见文本**，会进父会话历史；App 若做「子代理结果卡」，可从 `source.summary`/`stopReason` 读结构化字段（`SubagentSettledMessageSource`）。
7. **子会话 id 形态**：子代理会话在生产里是**不带 `session-` 前缀的裸 UUID**（实测 `d230e4da-…`），顶层是 `session-<uuid>`；App 一律用接口返回值，不要拼前缀。
8. **冷恢复只在同进程内可靠**（README「驻留仅限进程内」）；引擎重启后「继续对话」可能失败，按 `subagent/not-resumable` 处理。
9. **modelSelection/modelDiscovery 会增加 schema 与 token**；不需要模型选子模型就设 false。

---

## 5. 工作流（workflow）

### 5.1 一句话结论

workflow = **模型写 JavaScript 编排脚本、扇出 subagent、返回 JSON** 的工具能力；**没有任何 RPC 能定义/运行/查询工作流**。App 只能读会话事件重建 UI + 对后台运行读 job 流/停 job。前置：preset 加 `workflow-ptc` + `tool-workflow`（`ptc-runtime` 已开，Node 子进程运行时同 PTC）。

### 5.2 工具（模型侧）

schema 原文 `dsh/docs/tool-catalog.zh.md:2711-2805`；参数：

| 参数 | 说明 |
|---|---|
| `meta`（必填） | `{name(必填,kebab), description(必填), whenToUse?, phases?:[{title,detail?,provider?,model?}]}` |
| `script`（必填） | 纯 JS 脚本体（不是 TS、无 `export const meta`），顶层 `await` + `return <json>`；钩子 `agent(prompt,opts?)/parallel(thunks)/pipeline(items,...stages)/phase(title)/log(msg)`；`args` 全局；**无 fs/net/timer/Node API** |
| `args` | 可选 JSON 对象（裸数组要包字段），脚本里 `args` |
| `run_in_background` | 可选 boolean；true 立即返回 jobId |

结果 envelope（`dsh-tool-workflow/src/index.ts:378-400`）：

```json
// 前台（父回合阻塞到全部结束）
{"kind":"foreground","runId":"…","agentsStarted":3,"result":{…任意 JSON…}}
// 后台
{"kind":"background","jobId":"workflow-…","runId":"…"}
```

失败语义：启动前（脚本/meta 不合法）立即报错让模型改；运行中取消/异常返回 `Error: workflow run was cancelled / failed: …`，**部分成功永不报成功**；子 agent 失败对脚本体现为 `agent()` 返回 `null`（`dsh-workflow/README.zh.md:36-57`）。

### 5.3 状态与 UI 重建（App 唯一可行路径）

会话持久事件（`dsh-tool-workflow/src/types.ts:47-62`）：`tool-workflow/run-start{runId,name}`、`tool-workflow/agent-start{runId,seq,label,phase?,childId}`、`tool-workflow/agent-end{runId,seq,outcome}`、`tool-workflow/run-end{runId,stopReason}`——**只有顶层工具调用记录**（嵌套 PTC dispatch 不记录），且只在 run 结果可用且 dispose 后写 run-end。UI 重建规则（`dsh-client-ui-workflow-run/README.zh.md`）：按 runId 建上下文，成员按 start→end 配对；缺 run-end 的运行在所属回合正常结束后仍显示 running（后台运行活过回合）；失败/取消默认展开、完成折叠；成员可点开子会话（需 child 属于当前会话且在线）。

后台运行：`kind="workflow"` 的 job（`src/index.ts:276-277`），进度行从 job 输出环来（`phase/log/成员生命周期`）；App 用 WS `job/list` 首帧 `rows` + `job/follow` 帧更新，`job/kill`（RPC）停止。实测 `job/list` 首帧（生产 3090）：

```json
{"type":"item","streamId":"j1","value":{"type":"rows","jobs":[
 {"id":"bash-fdf2967e2fa6407c","kind":"bash","label":"cat > /tmp/…","owner":"bb1b01d4-…",
  "status":"running","startedAt":1796328628857,"output":{"total":0,"earliest":0}}]}}
```

`JobView` 字段（`dsh-jobs/src/view.ts:60-120`）：`id,kind,label,owner?,outputLimitBytes?,status('running'|'stopping'|'completed'|'killed'|'failed'),progress?,detail?,startedAt,finishedAt?,output{total,earliest,spillPaths?}`。

### 5.4 App 怎么调（建议）

1. **开关级**：小满产品里 workflow 只在「用户明确要求大规模编排」时才会用（工具描述有硬性引导）。App 不需要工作流定义页；把运行显示成**一张可展开的「工作流」卡片**即可。
2. **前台运行**：父回合等到结束；卡片数据 = tool/call（`meta.name`、script 作为 rawInput）+ 4 类事件 + tool/result。
3. **后台运行**：tool/result = `{kind:'background',jobId,runId}`；后续用 job 流更新进度、job_kill 停；完成结果通过 job 完成通知/后续 job_output 到达模型，App 也可从 `job/follow` 的 `status` 帧读到终态。
4. **成员下钻**：`agent-start.childId` 可打开子会话（同 §4.5）。

### 5.5 坑（workflow）

1. **没有 RPC**：想在 App 里定义/保存工作流模板只能 App 自己存（本地 JSON），运行时仍要模型调工具。
2. **历史回放不完整**：只有顶层调用，且 `run-end` 写失败会退化成「运行中」；App 卡片别做硬断言（README「只有所属轮次在崩溃后或于分叉边界被关闭时，界面才把它们显示为已中断」）。
3. **事件要加进 `session/events` 解析**：App 现有 `fetchEvents` 只解析 assistant/tool/turn，要加 4 类事件并处理 seq 分页（records 是消息预算不是条数）。
4. **后台运行会活过回合**：回合结束后 job 仍在跑；「停止」要覆盖 `job/kill` 与回合中断，切页面不能丢 jobId。
5. **Android 风险（未验证）**：`workflow-ptc` 起 Node 子进程跑脚本，依赖 `dsh-ptc-runtime-node` 在 Android arm64 的行为（Batch1 有过 PTC worker-exit 事故）；真机必须验 foreground + background 各一条。
6. **脚本约束**：不能 fs/net/timer；工作由 `agent()` 完成；子 agent 失败返回 null，脚本自己过滤——App 别把 null 当异常。
7. **`maxResultChars` 默认 50000` 只截断模型侧渲染；事件里的 tool/result 是完整值，App 按自己长度策略裁剪。

---

## 6. 定时任务（schedule）

### 6.1 一句话结论

schedule **服务是 host-plane 已开**（App profile 实测 `include:schedule enabled/active`），因此 **App 不改 profile 就能完整管理定时任务**：`schedule/create|list|view|edit|run|history|deleteInactive|deliveryLimits`（§6.2 全部有类型/实测）。模型侧 4 个工具（`schedule_create/list/view/edit`）要加 `tool-schedule` 才有，且工具只接受 RRULE 字符串（RPC 支持 7 种 timing）。

### 6.2 RPC（Typert Remote）

方法签名原文 `dsh-schedule/lib/typert.remote-client.d.ts:38-46`；参数/返回类型 `dsh-schedule/src/types.ts:335-610`。

| 方法 | args | 返回 |
|---|---|---|
| `schedule/catalog` | `{}` | `ScheduleCatalogEntry[]`（全部任务，无分页） |
| `schedule/list` | `{"request":{"active"?:bool,"limit"?:1..500,"offset"?:n}}` | `{items,shown,total,limit,offset}`（活动任务按下一发生时间在前） |
| `schedule/view` | `{"request":{"id":"schedule-…"}}` | `ScheduleCatalogEntry` 或 `{id,code:'schedule_not_found'}` |
| `schedule/create` | `{"request":{"title","prompt","timing":…,"target"?:…}}` | `ScheduleCatalogEntry` |
| `schedule/edit` | `{"request":{"id":"schedule-…","action":"update","patch":{title?/prompt?/timing?/target?/active?},"expectedUpdatedAt"?}}` 或 `{"request":{"id":"schedule-…","action":"delete"}}` | 更新后的 entry / `{id,deleted:true}` / `code:'schedule_not_found'` / `code:'schedule_conflict'` |
| `schedule/run` | `{"request":{"id"}}` | 立即投递一次（不移动下一发生时点）；entry / not_found / `code:'schedule_execution_pending'` |
| `schedule/history` | `{"request":{"id","limit":1..100,"before"?}}` | `{id,records:[{scheduledAt,deliveredAt,messageId,targetSessionId,prompt?}],earlierRecordsUnavailable,earlierRecordsPruned,retention,nextBefore?}` |
| `schedule/deleteInactive` | `{}` | `{deleted:n}`（批量删已结束任务） |
| `schedule/deliveryLimits` | `{}` | `{newSessionIntervalSeconds}`（new 目标最小间隔，默认 60s） |

**timing（7 种）**（`types.ts:335-345`）：

```json
{"kind":"after","after_seconds":3600}
{"kind":"at","at":"2026-12-05T09:00:00+08:00"}       // 或 {"date":"2026-12-05","time":"09:00","time_zone":"Asia/Shanghai"}
{"kind":"every","every_seconds":3600}               // ≥60
{"kind":"daily","daily":{"time":"09:00","time_zone":"Asia/Shanghai"}}
{"kind":"weekly","weekly":{"time":"09:00","time_zone":"Asia/Shanghai","weekdays":[1,3,5]}}
{"kind":"cron","cron":{"expression":"0 9 * * 1-5","time_zone":"Asia/Shanghai"}}
{"kind":"rrule","rrule":"DTSTART;TZID=Asia/Shanghai:20261205T090000\nRRULE:FREQ=WEEKLY;BYDAY=MO,TU,WE,TH,FR"}
```

**target（3 种）**（`types.ts:376-395`）：

```json
{"kind":"session","sessionId":"session-…"}                    // 投到已有会话（不能是子代理会话）
{"kind":"new_once","create"?:{"cwd"?,"agentPreset"?}}          // 首次投递建会话，之后复用
{"kind":"new","create"?:{"cwd"?,"agentPreset"?}}               // 每次投递都新建会话
// create 省略时：宿主默认 cwd + 默认 preset（App 里就是 xiaoman）
```

**实测 JSON**（lab，App profile，完整增删改查）：

```json
// schedule/create（after 60 分钟，投到当前会话）
{"ok":true,"value":{"id":"schedule-e508d4f5-…","kind":"after","title":"喝水提醒","prompt":"该喝水了",
 "afterSeconds":3600,"scheduledAt":"2026-12-03T21:15:32.278Z",
 "target":{"kind":"session","sessionId":"session-ff3ec84f-…"},
 "involvedSessionIds":["session-ff3ec84f-…"],"status":"active",
 "createdAt":"2026-12-03T20:15:32.278Z","updatedAt":"2026-12-03T20:15:32.278Z"}}
// schedule/list → {"items":[<同上>],"shown":1,"total":1,"limit":10,"offset":0}
// schedule/view → 同上 entry
// schedule/edit（改 title）→ 返回新 entry，title 变「喝水提醒(改)」，updatedAt 变
// schedule/edit（delete）→ {"ok":true,"value":{"id":"schedule-e508d4f5-…","deleted":true}}
```

`ScheduleCatalogEntry` = `ScheduleRecord & {target,involvedSessionIds,status:'active'|'paused'|'ended',createdAt?,updatedAt?,executionActive?,deliveryFloorEndsAt?,lastDelivery?:{scheduledAt,deliveredAt,messageId,targetSessionId}}`（`types.ts:452-476`）。

### 6.3 投递语义（App 要设计 UI 的关键）

原文 `dsh-schedule/README.zh.md:63-77,177-181`：

- 到点投递是**一条 user 消息**：`source:{kind:'schedule'}`（`runtime.ts:353`），固定文本 `[SCHEDULE REMINDER] This is a scheduled message from the user` + `schedule_id_json/occurrence_at/reminder_prompt_json` —— 也就是**会触发目标会话的模型回合**，不是本地通知。
- 三种目标行为：`session`（绑定已有会话；同一会话的任务按批次投递）、`new_once`（首次投递建会话并复用，执行槽直到 Agent 空闲）、`new`（每次新建、可并发，最小间隔 `newSessionIntervalSeconds`）。
- 重启后重复任务**只补最近一次错过的发生时点**；崩溃后可能重复投递；投递回执只证明「进了收件箱」，不证明执行成功（README 已知限制）。
- 投递前恢复检查：已归档目标拒绝；`read-only` 环境仍可读/删。
- 管理变更会发 `schedule/changed`（无 payload），App 收到后重读目录；对关联会话还会注入 `[SCHEDULE CHANGE]` 通知（`source.kind='schedule'`）。

### 6.4 模型工具（preset 加 `tool-schedule` 才有）

`schedule_create(title,prompt,rrule,target)`、`schedule_list(active?,limit?,offset?)`、`schedule_view(id)`、`schedule_edit(id,action,title?,prompt?,rrule?,target?,active?,expectedUpdatedAt?)`；target 是字符串枚举 `this_session|new_once|new`，rrule 只接受 RFC5545 子集的一行 DTSTART + 一行 RRULE（schema 原文 `dsh/docs/tool-catalog.zh.md:1670-1823`）。工具会拒绝**委派子代理**调用（`{code:'subagent_session',message:'A delegated subagent cannot use scheduled tasks.'}`）。

### 6.5 App 怎么调（建议）

1. **推荐先做「App 直接 RPC」版**（不改 profile、Batch3 最快落地）：
   - 列表页：`schedule/list`（分页 limit 100）；任务卡显示 title/prompt/下一发生时间 `scheduledAt`（UTC→本地时区渲染）/status。
   - 新建/编辑表单：App 自己拼 `timing`（可只做 `daily/weekly/at` 三种，或全 7 种）；target 默认 `{"kind":"session","sessionId":当前会话}`（陪伴产品的「提醒」语义）；可选 `new_once`（独立提醒会话）。
   - 暂停/恢复：`schedule/edit` `patch.active=false/true`（恢复必须有未来发生时点）；删除：`action:'delete'`；CAS 用 `expectedUpdatedAt`。
   - 刷新：`schedule/changed` 推送或页面 resume 时重读。
2. **「到点提醒」的产品 UI**：目标会话里会出现一条 user 消息 + 模型回复。App 本地通知可从 WS `api-session/status`（running=true）或新 assistant 消息触发；**真正可靠的手机通知需要 App 前台服务 + 通知渠道**（引擎进程被杀就没有投递）。
3. **如果要做「她到点主动说话」**：建 `session` 目标的 schedule，prompt 写成「提醒他：该喝水了，用一句话，别展开」；她把回复发到当前聊天，App 监听消息出通知即可。
4. **模型工具可选**：想让小满自己「记住每周一提醒」，加 `tool-schedule` 到 preset，并靠工具描述里的授权语约束（`Only create or modify scheduled tasks at the user's explicit request`）。

### 6.6 坑（schedule）

1. **不是本地定时器**：投递依赖引擎进程活着；手机关屏/Doze 杀进程后不会准时（重启后只补最近一次）。产品文案别承诺「精确到秒」。
2. **RPC timing 与工具 rrule 不一致**：RPC 有 7 种（after/at/every/daily/weekly/cron/rrule），模型工具只有 rrule 字符串；App 用 RPC 时不要照抄工具 schema。
3. **session 目标不能是子代理会话**（`subagent_session`），已归档会话被拒（`schedule/target-archived`）；`new` 目标每次新建会话会刷 `session/list` + 触发 `api-session/added`。
4. **CAS**：`expectedUpdatedAt` 必传才能防并发覆盖；冲突返回 `code:'schedule_conflict'`，App 重新拉最新再让用户确认。
5. **投递至少一次**：崩溃可能重复；App 看到重复提醒不要惊讶。
6. **错误码映射**：`schedule/input-invalid` + `details.code`（`invalid_prompt/invalid_selector/invalid_rule/invalid_time_zone/not_future/time_out_of_range/frequency_too_high/subagent_session/internal_error`）；另有 `schedule/target-archived`。
7. **`schedule/run` 是给「立即执行」按钮**：不移动下一发生时点；同一任务已有执行在跑返回 `schedule_execution_pending`。
8. **管理范围是整个宿主**：`schedule/list` 会返回别的会话建的 task；小满 App 单会话场景没问题，但多会话共享引擎时要按 `involvedSessionIds/target` 过滤显示。

---

## 7. 技能（skill）

### 7.1 一句话结论

技能 = **注册表（host-plane 已开）+ 发现提供方（`skill-filesystem`，未挂）+ 模型加载工具（`tool-skill`，未挂）**。App 现在就能调 `skills/list`（冷会话可读）看「用户可调用技能」目录；但要真正让模型加载/用户调用，必须给 preset 加 `skill-filesystem` + `tool-skill`，并把技能文件铺到 `$DSH_HOME/skills`（或自定义目录/内置目录）。

### 7.2 RPC：skills/list

- 方法：`skills/list`，args = `{"request":{"sessionId":"session-…"}}`（不是 agentId！）；返回 `{"skills":[{name,path?,description,whenToUse?,modelInvocable}]}`（`dsh-api-session-controller/src/types.ts:223-245`；实现 `src/skill-catalog.ts:36-90`）。
- 语义：**用户可调用**（`userInvocable`）目录，按会话的 cwd + preset scope 解析；冷会话可读（不需要 live agent）；没挂提供方时返回空数组；没挂 `dsh-skill` 注册表才报错。
- 实测：
  - App profile（未加 skill 相关行）：`skills` = 4 个 office 内置技能（来自 `skill-office` 的插件内注册），但模型没工具加载。
  - lab 加 `skill-filesystem` 后：`$DSH_HOME/skills/hello/SKILL.md` 也能列出（`{"name":"hello","path":"/tmp/xm-lab/home/skills/hello/SKILL.md","description":"小满的测试技能，用来验证技能列表。","modelInvocable":true}`）。

### 7.3 技能文件格式与目录

- 目录形式（`dsh-skill-filesystem/README.zh.md:45-56`）：`<root>/<name>/SKILL.md` 或 `<root>/<name>.md`；**不支持嵌套** `**/SKILL.md`。
- frontmatter（同上）：必填 `name`（kebab-case）、`description`；可选 `whenToUse`、`metadata`、`disable-model-invocation`、`user-invocable`。两个调用键默认允许；`disable-model-invocation:true` 只允许用户调用，`user-invocable:false` 只允许模型调用。
- 扫描根与优先级（`README.zh.md:50-53`）：`project .dsh/skills`(100) → `project .agents/skills`(200) → `customSkillDirs`(300) → `$DSH_HOME/skills`(400) → `~/.agents/skills`(500) → `bundledSkillDir`(600)。项目根=最近有 `.git` 的祖先，否则 cwd。
- 热更新：watcher 监听根目录；改动 frontmatter/新增/删除会在下一个模型步骤刷新目录；只改正文不刷 catalog，但下次加载读新内容（README「目录与正文具有独立生命周期」）。

### 7.4 模型工具与用户调用

| 路径 | 机制 | 说明 |
|---|---|---|
| 模型加载 | `skill({name})` 工具 | 返回 `<skill_content name="…">…<skill_instructions>正文</skill_instructions></skill_content>`；目录（`<available_skills>`）在首个请求前作为持久 user 消息注入（`dsh-tool-skill/README.zh.md`） |
| 用户显式调用 | 用户消息里的 `/name` token | `tool-skill` 的 pre-step 监听器扫描直接用户输入，命中 user-invocable 技能就注入同名 `<skill_content>`（不需要模型再调工具）；**这是 `disable-model-invocation` 技能唯一入口** |
| 目录刷新 | 成员/描述/可见性变化 | 追加替换目录消息（全量列表）；删除全部技能追加空目录停用旧名 |

### 7.5 App 怎么调（建议）

1. **技能列表页**：`skills/list`（会话维度）；显示 name/description/whenToUse/path；`modelInvocable` 可做「她也能用」标记。
2. **用户调用**：用户点某技能 → App 在输入框前置 `/skillname` 后随消息发送；由 `tool-skill` 注入，**不要自己伪造 skill_content**。
3. **内置技能**：把小满自有技能（如「哄睡」「记日记」）作为 APK 资产铺到 `$DSH_HOME/skills/`（或放 `customSkillDirs`）——lab 已验证 `$DSH_HOME/skills` 会被默认扫描。**注意**：`skill-office` 的 office 技能是 host 内置注册，App 无需处理；不想让模型看到就靠 tool-skill 目录过滤（未挂 tool-skill 时模型本来也看不到）。
4. **profile 改动**（若要真用）：preset 加

```yaml
- id: skill-filesystem
  name: '@deepseek-ai/dsh-skill-filesystem'
  config:
    # customSkillDirs 可选；默认已包含 $DSH_HOME/skills
- id: tool-skill
  name: '@deepseek-ai/dsh-tool-skill'
```

   并把技能文件通过 `EngineProfile` 的资产铺到 `$DSH_HOME/skills/`（新增资产要同步 `EngineProfile.VERSION`+1 与安装规则）。

### 7.6 坑（skill）

1. **`skills/list` 是用户可调用视图**：模型可调用的技能即使 `user-invocable:false` 这里也列不出来；反之 `disable-model-invocation` 技能这里会列出。App 展示要区分（返回里有 `modelInvocable`）。
2. **没有「加载技能」RPC**：加载只有模型工具或 `/name` 手势；`skills/list` 不读正文。
3. **目录消息是持久 user 消息**：`tool-skill` 注入的 `<available_skills>` 会出现在会话历史里，App 聊天要把这类消息折叠/隐藏（source 为 `skill-catalog`），别当用户发言。
4. **正文无大小上限**：`skill-filesystem` 只截断目录描述；加载正文可能很大，模型上下文会被占，App 在技能编写规范里限制长度。
5. **watcher 在 Android（未验证）**：Chokidar 在 Termux/Android 的 inotify 行为要真机验证；失败时 skill 列表可能不热更新（重启引擎可解）。
6. **`name` 必须 kebab-case**：非法名字整条 skill 被丢弃（warning 在引擎日志，不进模型目录）；App 做技能编辑时可前端校验。
7. **不要把技能当工具**：技能是提示词 + 资源文件，不是可执行函数；要执行能力还是走 bash/fs/web 工具。

---

## 8. 后台任务与进度流（跨能力共用）

Batch3 里「进度」不只 subagent：workflow 后台运行、bash 后台命令、以及 App 自己的长任务都是 job。App 侧现成的有两套数据：

| 通道 | 方法/事件 | 形状 | 用途 |
|---|---|---|---|
| 列表（流） | WS `job/list`，args `{"request":{"sessionId":"…"}}` | 首帧 `{"type":"rows","jobs":JobView[]}` 全量替换；之后生命周期变化再推 rows | 会话头部「后台任务」列表（对齐 Web ui-jobs） |
| 单个进度（流） | WS `job/follow`，args `{"request":{"sessionId"?,"jobId","from"?}}` | `{type:'opened',job,from}` → `{type:'output',chunks:[{at,text,channel?}],next,lossy?}` → `{type:'status',job}`（终态后关流） | 展开看实时输出 |
| 停止 | RPC `job/kill`，args `{"request":{"sessionId","jobId"}}` | `{outcome:'requested'\|'already-finished'}` | 停止按钮 |
| 会话事件 | `job/registered`、`job/settled` | `{jobId,owner,kind,label,startedAt,toolCall?}` / `{…,finishedAt,status,cause,producerReported,detail}`（真实会话日志原文） | 历史回放/审计 |

`JobView` 字段见 §5.3。**实测**（生产 3090 WS `job/list`）：首帧立即返回 `{"type":"rows","jobs":[…] }`；HTTP 调会报 `gateway/signature-invalid`。

App 建议：给 workflow/subagent 后台任务做统一「运行中」区（输入框上方），数据源 job/list + job/follow；不要用轮询 `session/events` 拼输出。

---

## 9. Batch 3 施工单（给实现 agent）

> 原则：①能纯 RPC 的先做（schedule/goal 数据面/skill 列表）；②要模型工具的能力（plan、subagent 派活、workflow）必须先改 profile 并加 WS；③所有写操作要 single-flight + CAS。

| # | 功能 | App 调什么（RPC/流/事件） | 模型工具（profile 改动） | 验收标准（可截图） |
|---|---|---|---|---|
| 3.1a | 目标条 | `session/projections.goal` + `$events goal/activation-changed` + `goals/create/pause/resume/complete/edit/clear` | 可选 `tool-goal`（推荐） | 新建目标→条出现且显示 rounds；暂停/继续/完成按钮生效；push 帧到达 |
| 3.1b | 目标自动推进 | `api-session/status` + `session/events` | `goal-round-driver`（已开）+ `tool-goal` | 创建后她自动跑一轮；round 用尽 UI 提示；模型 complete 后条消失 |
| 3.2a | 计划开关 | `commands/execute '/plan' / '/plan off'` + `plan` 投影 | `plan-mode` | 点按钮→投影翻转；pending 态可见 |
| 3.2b | 计划评审 | WS `$events user-questions/request` → `/api/$events/result`；计划正文来自 `tool/call arguments.plan` | `plan-mode` | 模型出计划→卡片全文；同意后她开始执行；要求修改后她重写 |
| 3.2c | 步骤清单 | `session/projections.todos` | `tool-todo`（可选） | todo 列表随回合变化、完成打勾 |
| 3.3a | 子代理目录/进度 | `session/projections subagentCatalog/subagentTiming` + `session/list` 子会话 | `tool-subagent(-fork)`+`tool-subagent-control` | 派活后列表出现子代理、状态 running→inactive；点开可看子会话 |
| 3.3b | 子代理续聊/停止 | `subagents/prompt` / `subagents/interruptByUser` | 同上 | 续聊消息进入子会话、停止结束当前轮 |
| 3.4 | 工作流卡片 | `session/events tool-workflow/* + tool/call/result` + `job/list/job/follow/job/kill` | `workflow-ptc`+`tool-workflow` | 前台运行显示阶段/成员；后台运行 job 区实时流；stop 生效 |
| 3.5 | 定时任务 | `schedule/create/list/view/edit/run/history/deleteInactive` + `$events schedule/changed` | 可选 `tool-schedule` | 建任务→列表；暂停/恢复/删除；到点会话里出现提醒消息 |
| 3.6 | 技能 | `skills/list`（+ 用户消息 `/name`） | `skill-filesystem`+`tool-skill` | 技能页列出内置技能；点用后模型收到 skill_content；加载成功 |
| 3.0 | 基础设施 | **新增 WS 客户端**（OkHttp/Java-WebSocket）+ `$events` 应答 + 流管理；`EngineClient` 保留 error.code/details | — | WS 断线重连、waterfall 应答成功、token 失效重换 |

**建议实现顺序**（依赖最少→多）：
1. WS 客户端 + `$events` 通道（Batch2.7 通知也依赖它）；
2. goal 数据面（纯 RPC，最快出效果）；
3. schedule（纯 RPC，产品价值高）；
4. skill（RPC + profile 打包）；
5. plan（profile + WS waterfall）；
6. subagent 数据面（profile + 投影）；
7. workflow（profile + 事件重建 + job 流）；
8. 模型工具统一验收（她真能自己用这些工具）。

---

## 10. 坑清单（按严重度）

### P0（不做会直接失败/踩雷）

1. **没有 WS 就没有计划审批**：`user-questions/request` 是 waterfall，只能经 `$events` + `$events/result` 应答；App 现在没有 WS 客户端（无 okhttp 依赖）。plan/subagent 续聊（部分）/通知都受影响。
2. **`goals/create` 立即自动起一轮**：不解这个行为，UI 会把自动回合当异常；且没有 `tool-goal` 时模型无法 complete → 只能 App 代按。
3. **RPC 参数名各不同**：`goals/get` 是平铺 `agentId`，`skills/list`/`session/projections`/`schedule/*` 是 `request` 包；`commands/execute` 是 `agentId+line+submittedAttachments`。拼错报 `gateway/arguments-invalid`。
4. **流方法不能走 HTTP**：`job/list`、`job/follow`、`session/follow` 用 HTTP 调直接 `gateway/signature-invalid`「must be opened through the stream carrier」。
5. **Profile 的顶层 `- id:` 是覆盖语义**：新增插件必须放进 `- insert:` 或 preset 的 `plugins:`；写错会静默不加载。
6. **改 profile 必须 `EngineProfile.VERSION`+1**：否则老手机 marker 命中不重铺，工具永远不出现。
7. **Android 上 workflow/skill 未验证**：workflow-ptc 需要 Node 子进程；skill-filesystem 需要 Chokidar；Batch1 有 PTC worker-exit 事故先例。真机必须各验一条再宣布可用。

### P1（体验/一致性）

8. **goal 错误无 code**：只能显示 message；别写「按 GOAL_STALE_REVISION 分支」的代码。
9. **goal 投影/plan 投影可能是默认值**：键存在≠能力挂载（§1.4）。
10. **消息来源分型**：`goal` / `subagent-settled` / `schedule` / `skill-catalog` 别渲染成用户手打。
11. **子代理完成通知会进父会话历史**：App 若只显示自己解析的消息，可能重复/漏；按 source 过滤。
12. **子会话会出现在 `session/list`**：主聊天列表要过滤 `origin='subagent'` 或按 `parentSessionId`。
13. **CAS 并发**：goal revision / schedule expectedUpdatedAt / todo 整表替换；连点会 stale。
14. **plan review 只有一个待处理**：后到请求排队；App 只弹当前 waterfall，别同时渲染多个。
15. **`/plan off` 是唯一无 WS 兜底**：退出计划模式的按钮必须常驻。
16. **`new` 目标的 schedule 会不停新建会话**：App 列表/通知要处理 `api-session/added`，并设最小间隔（默认 60s）。
17. **手机后台**：Doze/进程回收会让 schedule 不准时、subagent 续聊失败；需要前台服务/通知权限（Batch4.1 同源）。

### P2（细节）

18. `goals/get` 无 goal 时 `value` 省略 → App 的 JSON 解析要容忍空对象。
19. 子代理会话 id 是裸 UUID、顶层是 `session-` 前缀（§4.6 #7）。
20. `subagents/prompt` 的 `requestId` 要 App 自己生成并持久化（重试幂等语义在子代理侧）。
21. `workflow` 事件只在顶层调用写；嵌套 `run_code` dispatch 不写。
22. `skills/list` 里 `modelInvocable` 只是标记，不能替代模型工具。
23. `schedule/history` 是「投递回执」不是「执行结果」；执行结果看对话。
24. `agentTeams/setEnabled` 会影响整棵树；小满产品默认别开。

---

## 11. 未验证项（诚实清单）

| 项 | 状态 | 说明/怎么验 |
|---|---|---|
| App 真机引擎加载新 profile 后六项工具可用 | **未验证** | lab 用同版本 npm 安装 + 同 profile 验证；Android 上需真机跑一轮看工具卡/引擎日志确认 |
| plan 审批全链路（waterfall→result→approved） | **未实测** | lab 无 API key，模型不会真的调 exit_plan_mode；需真机 + 真模型跑「让她做计划→审批」 |
| 计划正文在 `tool/call` 的 arguments 形态 | 源码/类型确认，未实测 | 真机一轮 plan 会话中抓 `session/events` 确认 |
| subagent 派活/续聊/中断端到端 | **未实测** | 需真实模型 + 真机；lab 只验证 RPC 路由与投影存在 |
| workflow foreground/background 在 Android | **未验证** | 最大风险项；先跑一个 `agent()` 单成员脚本 |
| skill-filesystem watcher 在 Android | **未验证** | 改一个 SKILL.md 看目录是否热更新 |
| schedule 到点投递（真实等待） | **未验证** | lab 建了 1h 后的任务后删除；真机可建 60s 任务验消息 source |
| `deliveryLimits` 的 `new` 目标新建会话 preset | 源码表明用宿主默认（xiaoman） | 真机建 new 目标任务验会话列表 |
| WS 在 OkHttp 的 cookie/心跳/重连 | 未验证（App 无实现） | 实现后先连 `$events` 收 ready 帧 |
| `goal-round-driver` 在真机长时间自动跑的稳定性/token 成本 | 未验证 | 真机建小上限 goal 观察 |
| 服务器 3090 的 `schedule/*` | **不可用**（生产 profile 明确 `disabled`：`/home/server/.dsh/profiles/web/cordis.patch.yml` 有 `- id: schedule disabled: true`） | 别拿生产引擎测 schedule RPC；用手机引擎 |
| 真机 `skills/list` 的内置技能与 office 技能 | lab 已见 4 个 office | 真机确认 `$DSH_HOME/skills` 路径与权限 |

---

## 12. 交付报告（四段）

### 12.1 改了什么（产出物）

- 新增本文件：`docs/research/2026-12-04-dsh-batch3-apis.md`（本报告）。
- **未改任何代码**：未碰 `app/src/`、未改 App 资产、未改引擎/profile、未重启任何服务、未改服务器配置。
- 研究用临时 lab 实例：`DSH_HOME=/tmp/xm-lab/home`、`127.0.0.1:3095`，用完 kill 并 `rm -rf /tmp/xm-lab`（§A.2）。
- 唯一研究过程副作用（如实交代）：一次误跑 `dsh web --help`（未带 `--profile` / `DSH_HOME`）触发了默认 web profile 的加载尝试，进程在 dsh-im 初始化处失败退出，**没有启动服务、没有改配置**；但 `session-pool` 的 `pool-status.json` 时间戳被刷新（运行时状态文件，非配置/代码）。生产 `dsh-web` 全程 `active`、3090 正常。

### 12.2 怎么验证（证据）

- **源码原文**：§0-§7 每节带 `包/文件:行号`；关键锚点见 §A.1。
- **生产 3090 只读实测**：`session/list`（446 条，含 projections）、`session/projections`、`goals/get`（真实 goal view + armed）、`commands/list`（含 `/goal`、`/plan`）、`skills/list`、WS `$events` ready 帧、WS `job/list` rows 帧；`schedule/*` 返回 404（生产 profile 禁用了 schedule）。
- **临时 lab（App 资产 profile）实测**：插件清单/工具清单（12 个）/命令清单/投影 keys；`/plan` 开→关（投影翻转）；`goals/create→get→pause→resume→clear`（含 armed 自动 round、stale/exhausted 错误）；`schedule/create→list→view→edit→delete`；`skills/list`（office + 自建 hello）；WS `$events` 收到 `goal/activation-changed`、`api-session/status`、`api-session/error`、`schedule/changed`。
- **补丁预演**：把 §附录 B 的 patch 写进 lab profile 后重启，引擎正常启动、工具 12→28、命令 +`goal`+`plan`、skill 目录生效——**证明实现方案可行**。
- 可复现命令见 §A.2。

### 12.3 遗留

- 真机端到端（plan 审批 / subagent 派活 / workflow / skill watcher / schedule 到点）需要在实现批次用真机+真模型验（§11）。
- 本报告不含 UI 设计稿；goal bar / plan card / schedule list 的视觉与交互归实现 agent（按 App 现有 Compose 风格）。
- profile 修改的具体 patch 已给（附录 B），但「要不要给模型开 workflow/team」是产品取舍，需 lead/用户拍板（建议分批：goal/schedule/skill 先上，plan 次之，workflow 最后）。
- 服务器 /srv/dsh-engine（重魔改）与本机 npm 0.2.2-rc.5 的差异未逐包比对；手机引擎升级时要重跑 §A.1 的接口核对。

### 12.4 风险

- **WS 是 Batch3 的关键路径**：OkHttp WebSocket + cookie 重换 + 断线重连 + waterfall 重放，估 1-2 天；不先做它，plan/subagent-workflow 的「真功能」无法验收。
- **goal 自动 round 可能让用户困惑**：她会在用户没发消息时自己跑回合；产品文案/开关必须明确（「开始目标后她会在后台推进」）。
- **profile 加满工具会改变小满的人设体验**：工具 schema 从 12→28，提示词里多了「工作流/子代理」指导，可能让陪伴型对话更工程化；建议只加产品真正要用的（goal/todo/skill/schedule 优先，subagent/workflow 慎开）。
- **Android 子进程/watcher 风险**：workflow-ptc 与 skill-filesystem 都依赖平台能力，真机不通过就要降级（workflow 只留前台 / skill 用内置注册）。
- **schedule 依赖引擎常驻**：Doze/省电会让提醒延迟；若产品承诺「准时提醒」，需要 App 本地 AlarmManager 兜底（Batch4.1 主动说话同源工作）。
- **生产引擎与手机引擎 profile 不同**：服务器 3090 禁用了 schedule/workflow 等，**不要拿生产引擎当验收环境**；验收以手机 App 引擎为准。

---

## 13. 细节清单（8 维度 detail-check）

> 本文件是研究报告不是 UI 交付；按项目规矩给 8 维度结论（针对「按本报告接入的 Batch3 功能」）。实现批次仍需跑 `detail-check.sh` 再验一遍。

| 维度 | 本报告给出的结论/约束 | 状态 | 证据 |
|---|---|---|---|
| **状态**：空·加载·成功·失败·离线·重试·超时 | 每项都有明确状态源：goal=投影+activation 事件；plan=plan 投影 active/pending + waterfall 等待；subagent=running/inactive + timing；workflow=4 类事件 + job status；schedule=status/lastDelivery/executionActive；skill=目录+加载结果。失败：RPC error/工具 error/NO_PROVIDER/ASK_CANCELLED。WS 断线需重连+重放。 | ✅ | §2.3、§3.2、§4.4、§5.3、§6.2、§7.2 |
| **人话**：错误=原因+怎么办 | schedule 有 details.code 可映射；goal message 已是人话；subagent 有稳定 error code；plan 审批失败有「没有可用交互通道」原文；报告为每个 P0/P1 坑写了「事实→应对」。 | ✅ | §1.6、§2.6、§3.6、§6.6 |
| **动效**：进入/退出/减少动画 | 本报告不设计动效；给数据源（push 帧/流/投影）与状态机（pending/armed/running）。goal bar、plan 卡、workflow 折叠的动效由实现 agent 定。 | ⚠️ 设计阶段 | §2.5、§3.5、§5.4 |
| **边缘**：断网/空数据/权限/重复点击/长文本 | 覆盖：WS 断线重放、cold session 报错、stale CAS、round 用尽、子代理容量 8、workflow 中断、schedule 重复投递/归档目标、skills 非法名、长文本（tool result 截断/skill 正文无上限）；空态：goal null/plan false/todos null/jobs 空/无技能。 | ✅ | §2.6、§3.6、§4.6、§5.5、§6.6、§7.6 |
| **可逆**：确认+回滚 | goal pause/clear 可逆（clear 后历史仍在日志）；schedule 编辑 CAS、删除不可逆（任务+历史删）；plan 拒绝不执行、可重开；subagent interrupt 只停当前轮可续聊；workflow 取消即丢弃部分结果（产品上要提示）。App 破坏性操作需二次确认。 | ✅ | §2.2、§3.3、§4.3、§5.5、§6.2 |
| **留痕**：审计 | goal/change、plan/mode、todo/write、tool-workflow/*、subagent/catalog、team/task、schedule 回执都在会话日志/宿主存储；App 的 UI 操作（RPC 变更）本身不落「用户消息」，但领域事件可回放。 | ✅ | §2.3、§5.3、§6.2、§A.1 |
| **无障碍**：44px/aria/对比度 | 本报告不涉及 UI 规范；只给可访问性数据（状态文字、计划全文可读、错误 message 可读）。 | ⚠️ 设计阶段 | §9 |
| **降级**：离线不白屏 | 引擎回环不依赖外网；模型 API 失败时各能力都有错误态（goal RPC 仍可用、schedule 仍可管理、技能目录仍可列）；WS 失败降级为轮询 `session/projections` + `session/list`；plan 用 `/plan off` 兜底；workflow/subagent 无模型时不可用要置灰+人话。 | ✅ | §1.3、§3.5、§10 |

---

## 附录 A：证据索引与可复现命令

### A.1 原文引用（包路径相对 `/opt/dsh-server/node_modules/@deepseek-ai/`）

| 主题 | 文件:行号 | 要点 |
|---|---|---|
| goal RPC 签名 | `dsh-goal/lib/typert.remote-client.d.ts:44-50` | goals/clear,complete,create,edit,get,pause,resume |
| goal view/投影 | `dsh-goal/src/types.ts:45,90,107,136` | GoalPhase/GoalView/GoalProjection/投影键 |
| goal 创建即 armed | `dsh-goal/src/index.ts:299,320` | 「Create and arm a goal」/ commitSnapshot(...,'armed') |
| goal 持久事件 | `dsh-goal/src/domain.ts:24-44,66` | GoalChangeMeta、goal/change |
| goal 错误码 | `dsh-goal/src/domain.ts:94-104` | 9 个 GOAL_* |
| goal 工具/命令 | `dsh-tool-goal/README.zh.md:33-38`；`dsh-command-goal/README.zh.md:36-41` | 权限、/goal 子命令 |
| goal driver | `dsh-goal-round-driver/README.zh.md`（使用本包/何时停止续行） | 空闲才跑、resume 后不自动复活、round 上限 blocker |
| plan 投影 | `dsh-plan-mode/src/types.ts:21-24,43` | PlanProjection/plan 键 |
| plan 审批常量 | `dsh-plan-mode/src/index.ts:73-79` | plan-review/Approve/Keep planning |
| exit_plan_mode | `dsh-plan-mode/src/index.ts:278-300,316-333`；`dsh/docs/tool-catalog.zh.md:676-701` | 参数/结果/waterfall ask/intent |
| todo | `dsh-tool-todo/src/index.ts:102-133`；`dsh/docs/tool-catalog.zh.md:2607-2657` | todos 投影、todo_write schema |
| subagent RPC | `dsh-subagent/lib/typert.remote-client.d.ts:25-26` | subagents/prompt、interruptByUser |
| subagent 投影 | `dsh-subagent/src/projection-types.ts:31-95,107` | subagentCatalog/SubagentTiming/identity |
| subagent 结算通知 | `dsh-subagent/src/continuation-messages.ts:29-44,169` | source.kind='subagent-settled' |
| subagent 工具 | `dsh/docs/tool-catalog.zh.md:2211-2357` | subagent/fork/send_message/list_agents/interrupt/wait |
| team | `dsh-agent-team/lib/typert.remote-client.d.ts:25`；`dsh-agent-team/src/types.ts:78-107` | agentTeams/setEnabled、agentTeam 投影 |
| workflow 工具 | `dsh/docs/tool-catalog.zh.md:2711-2805`；`dsh-tool-workflow/src/index.ts:334-400` | 参数、结果 envelope、job kind |
| workflow 记录事件 | `dsh-tool-workflow/src/types.ts:47-62` | 4 类 tool-workflow/* 事件 |
| workflow 引擎 | `dsh-workflow/README.zh.md:12,36,51,57`；`dsh-workflow-ptc/README.zh.md` | 钩子/取消/依赖 Node PTC |
| schedule RPC | `dsh-schedule/lib/typert.remote-client.d.ts:38-46`；`dsh-schedule/src/types.ts:335-610` | 9 个方法/7 timing/3 target/错误码 |
| schedule 投递 | `dsh-schedule/README.zh.md:63-77,177-181`；`dsh-schedule/src/runtime.ts:353` | timing/target/批次/至少一次 |
| schedule 工具 | `dsh/docs/tool-catalog.zh.md:1670-1823` | 4 个工具 schema |
| skill RPC | `dsh-api-session-controller/src/skill-catalog.ts:36-90`；`dsh-api-session-controller/src/types.ts:223-245` | skills/list 实现与类型 |
| skill 文件/根 | `dsh-skill-filesystem/README.zh.md:45-56,50-53,70-73` | frontmatter/根优先级/customSkillDirs |
| skill 注册表 | `dsh-skill/README.zh.md:53-62` | 提供方注册、modelInvocable/userInvocable |
| skill 工具 | `dsh/docs/tool-catalog.zh.md:1902-1927`；`dsh-tool-skill/README.zh.md` | skill({name})、目录注入、/name 手势 |
| 转发事件清单 | `dsh-api-remotes/src/remote-events.ts:24-58` | goal/activation-changed、schedule/changed、user-questions/request、approval/request… |
| WS 帧/result | `dsh-api-gateway/src/stream-protocol.ts:7-100`；`README.zh.md:49-51,68-70,92-94` | mux/$events/$events/result/waterfall/interactions |
| user questions | `dsh-user-questions/src/index.ts:299-350`；`src/types.ts:73-160` | ask 校验/waterfall/answer 类型 |
| 挂载平面 | `dsh-web-app/cordis.patch.yml:497-608`；`dsh-base/cordis.patch.yml:312-455`；`dsh-web-app/presets/cordis.patch.yml:41-132` | host vs preset / 官方 full preset |
| App 客户端 | `EngineClient.kt:62,86,137,151,183`；`EngineProfile.kt:36,54,68,96`；`EngineConfig.kt:75-90` | auth/rpc/create/prompt/fetchEvents；profile 安装/VERSION/DSH_HOME |
| App profile | `assets/xiaoman-profile/profiles/xiaoman/cordis.patch.yml:23-74` | preset-xiaoman plugins 列表（加工具的位置） |
| Batch3 需求 | `docs/PLAN-FULL.md:17-25` | 3.1-3.6 原文 |

### A.2 实测命令与输出（可复现）

**生产 3090（只读）**：
- 认证：`GET /?token=<启动 token>` → 303 + `set-cookie: dsh-auth-…`（cookie 只用于只读 RPC）。
- `POST /api/session/list {"args":{"_request":{}}}` → 446 条；items 含 `sessionId/updatedAt/agentAvailable/running/projections`（含 goal/plan/subagentCatalog/agentTeam）。
- `POST /api/goals/get {"args":{"agentId":"session-3dcf1fdd-…"}}` → `{"ok":true,"value":{…,"activation":"armed"}}`（顶层空闲会话）。
- `POST /api/commands/list {"args":{"agentId":"…"}}` → 含 `goal([<objective>|clear|edit <objective>|pause|resume])`、`plan([off|message])`、`compact/export/feedback/permission`。
- `POST /api/schedule/catalog {"args":{}}` → HTTP 404（生产 profile 禁用了 schedule）。
- WS `/api/remote.mux`：`open $events → {"type":"item","value":{"type":"ready","clientId":"…","host":{"home":"/home/server"}}}`；`open job/list {"request":{"sessionId":"…"}} → {"type":"rows","jobs":[…]}`。

**临时 lab（同版本 + App 资产 profile；已删除 /tmp/xm-lab）**：
1. 准备：`cp -a assets/xiaoman-profile/profiles/xiaoman /tmp/xm-lab/home/profiles/`；`cp -a assets/xiaoman-profile/xiaoman /tmp/xm-lab/home/xiaoman`。
2. 启动：`env DSH_HOME=/tmp/xm-lab/home node /opt/dsh-server/node_modules/@deepseek-ai/dsh/lib/bin.js --profile xiaoman --host 127.0.0.1 --port 3095 --no-open`（**没有 web 子命令**，带 `web` 会报 too many arguments）。
3. App 原 profile 实测：`pluginManager/listPlugins` → goal/goal-round-driver/subagent/agent-team/tool-agent-team/subagent-spawn/fork/skill/schedule/ptc-runtime = enabled；command-goal/tool-goal/plan-mode/tool-subagent*/workflow*/tool-todo/skill-filesystem/tool-skill = disabled。`session/create` → preset xiaoman；`prompt` → `request/header.tools` 12 个（列表见 §0.5）；`commands/list` 4 个；`skills/list` 4 个 office。
4. 打补丁后（附录 B）：重启 → 工具 28 个（多 `create_goal/get_goal/update_goal/todo_write/skill/schedule_*/subagent/subagent_fork/list_agents/send_message/wait_agent/list_subagent_models/workflow`）；`commands/list` 增 `goal/plan`；`skills/list` 增 `hello`（`$DSH_HOME/skills/hello/SKILL.md`）。
5. plan 命令：`commands/execute` `/plan` → `{"commandId":"cmd-…","result":{"kind":"success","text":"Plan mode on. Use /plan off to leave."}}`；`session/projections.plan` `{active:true,pending:false}`；`/plan off` → `"Plan mode off."`、`{active:false,pending:false}`。
6. goal 生命周期：`goals/create → {"ref":{"id":"goal-1872…","revision":1}}`；1s 后 `goals/get` roundsStarted=1、activation=disarmed（因为模型无 key 失败）；`goals/pause → revision2/paused`；`goals/resume → exhausted 1 goal rounds`；`goals/clear（旧 revision）→ stale goal ref`。
7. schedule 生命周期：`create/list/view/edit/delete` 输出见 §6.2。
8. WS `$events` 帧：`ready`、`emit goal/activation-changed`、`emit api-session/status`、`emit api-session/error`、`emit schedule/changed`。
9. 清理：`kill` 该临时进程（只 kill 自己 job）+ `rm -rf /tmp/xm-lab`；确认 `3095` 关闭、生产 `dsh-web` 仍 `active`。

### A.3 生产/手机差异提醒

- 生产 3090 的 web profile **禁用了 schedule/workflow/ui-schedule/ui-workflow-run**（`/home/server/.dsh/profiles/web/cordis.patch.yml` 的 `- id: schedule disabled: true` 等）；手机 xiaoman profile **没有这些 disable**（§1.4 实测）。「服务器上测不到」不代表手机不行，反之亦然——**验收一律以手机引擎为准**。

---

## 附录 B：建议的 profile patch（lab 已验证可启动）

> 位置：`app/src/main/assets/xiaoman-profile/profiles/xiaoman/cordis.patch.yml`，插在 `preset-xiaoman / config.plugins:` 里（现有 `tool-web` 之后、`compaction` 之前）。同时把 `EngineProfile.VERSION` 从 1 改成 2（`EngineProfile.kt:36`）。

```yaml
          # ── Batch3：目标 ─────────────────────────────────────────────
          - id: command-goal
            name: '@deepseek-ai/dsh-command-goal'
          - id: tool-goal
            name: '@deepseek-ai/dsh-tool-goal'
          # ── Batch3：计划 + 步骤清单 ─────────────────────────────────
          - id: planning
            name: cordis:group
            group: true
            isolate:
              planMode: true
            config:
              - id: plan-mode
                name: '@deepseek-ai/dsh-plan-mode'
                config:
                  section: |
                    You are in plan mode. Explore and design before presenting the complete
                    plan through exit_plan_mode. Do not carry out the plan until approved.
                    If review rejects it, incorporate the feedback and present again.
          - id: tool-todo
            name: '@deepseek-ai/dsh-tool-todo'
            config:
              allowParallelInProgress: true
          # ── Batch3：子代理 + 工作流（可分批，见 §9）──────────────────
          - id: delegation
            name: cordis:group
            group: true
            isolate:
              workflowEngine: true
            config:
              - id: tool-subagent-control
                name: '@deepseek-ai/dsh-tool-subagent-control'
                config:
                  interrupt: false
              - id: tool-subagent
                name: '@deepseek-ai/dsh-tool-subagent'
                config:
                  provider: spawn
                  toolName: subagent
                  modelSelection: true
                  modelDiscovery: true
              - id: tool-subagent-fork
                name: '@deepseek-ai/dsh-tool-subagent'
                config:
                  provider: fork
                  toolName: subagent_fork
              - id: workflow-ptc
                name: '@deepseek-ai/dsh-workflow-ptc'
                config:
                  provider: spawn
              - id: tool-workflow
                name: '@deepseek-ai/dsh-tool-workflow'
          # ── Batch3：定时任务工具（App 侧 RPC 不需要这三行）──────────
          - id: tool-schedule
            name: '@deepseek-ai/dsh-tool-schedule'
          # ── Batch3：技能 ───────────────────────────────────────────
          - id: skill-filesystem
            name: '@deepseek-ai/dsh-skill-filesystem'
            # customSkillDirs / bundledSkillDir 可选
          - id: tool-skill
            name: '@deepseek-ai/dsh-tool-skill'
```

**分批裁剪建议**：先只上 `command-goal/tool-goal + tool-schedule`（低成本、产品价值高）；确认模型行为与 token 可接受，再加 `planning/tool-todo`；最后加 `delegation（subagent/workflow）` 与 `skill`。**只加插件行、不改 `dsh-base/dsh-web-app`**。

---

## 附录 C：Batch3 接口速查表（复制给实现）

```text
# 一轮里 App 可用（不改 profile）
session/projections        {request:{sessionId}}                 → {values:{goal,plan,todos,subagentCatalog,agentTeam,…}}
session/list               {_request:{}}                          → items[].projections（cached hints）
goals/get|create|edit|pause|resume|complete|clear  {agentId,…}   → GoalView / {ref}
skills/list                {request:{sessionId}}                  → {skills:[{name,path?,description,whenToUse?,modelInvocable}]}
schedule/catalog|list|view|create|edit|run|history|deleteInactive|deliveryLimits
commands/list|execute      {agentId} / {agentId,line,submittedAttachments}
job/kill                   {request:{sessionId,jobId}}
subagents/prompt|interruptByUser  {request:{requestId,childSessionId,delivery,content}} / {childSessionId}
agentTeams/setEnabled      {agentId,enabled}

# WS（需要 interactions=answer 的 Cookie）
open $events               {args:{}}  → ready/emit/waterfall/cancel
open job/list              {request:{sessionId}} → rows
open job/follow            {request:{sessionId,jobId,from?}} → opened/output/status
open session/follow        {request:{…}}（Batch2 已有）
open session/observeProjections {request:{sessionId}} → ready + {type:'projection',seq,changes}

# 事件（$events emit args）
goal/activation-changed    [ {sessionId, goal?:{id,revision,activation}} ]
schedule/changed           []
api-session/status         [sessionId, running]
api-session/error          [sessionId, message]
user-questions/request     waterfall（plan 审批/ask_user_question）→ 回 POST /api/$events/result
approval/request           waterfall（工具审批）

# 需要 profile 才有（模型工具，见附录 B）
get_goal/create_goal/update_goal  (/goal)
exit_plan_mode + /plan            (plan-mode；exit 工具 plan 模式内才出现)
todo_write                        (tool-todo)
subagent/subagent_fork/send_message/list_agents/wait_agent/interrupt_agent
workflow                          (workflow-ptc + tool-workflow)
schedule_create/list/view/edit    (tool-schedule)
skill({name}) + /name 手势         (skill-filesystem + tool-skill)
```

---

> 本报告只做研究，不包含任何代码改动；实现批次请按 §9 施工单逐项验收，并在真机 + 真模型下复验 §11 的未验证项。

