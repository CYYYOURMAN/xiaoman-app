# 小满 App · DSH 引擎能力研究报告（Batch 1-4 依据）

> 研究日期：2026-12-04（北京时间）｜研究 agent：xiaoman-research（只读研究，未改 `app/src/`，未重启任何服务）
> 委托：为 `docs/PLAN-FULL.md` 的 Batch 1-4 摸清 DSH 引擎接口，逐项给「接口名 / 事件结构 / 示例 JSON / 接入建议 / 坑」。
> 结论均带出处（`文件:行号` 原文引用）或实测输出；未验证项集中列在 §11。

## 0. 研究对象与环境（先对齐版本，别对错源码）

| 项 | 值 | 证据/来源 |
|---|---|---|
| 手机 App 内置引擎 | `@deepseek-ai/dsh` **0.2.2-rc.5** | `scripts/assets/asset-lock.json` → `upstream.engine.version = "0.2.2-rc.5"`（npmIntegrity 固定） |
| 服务器引擎安装 | 同版本 0.2.2-rc.5，345 个 `@deepseek-ai/*` 包 | `/opt/dsh-server/node_modules/@deepseek-ai/dsh/package.json:4` `"version": "0.2.2-rc.5"`；`ls …/@deepseek-ai` 计数 345 |
| 手机引擎资产 | `assets/engine.bin` 内 **336** 个 `@deepseek-ai/*` 包 | `tar tzf assets/engine.bin` 实测；与服务器差 9 个包（附录 B） |
| 引擎进程与端口 | `dsh web --profile xiaoman --host 127.0.0.1 --port 3082` | `EngineManager.kt:243-258` |
| 手机 DSH_HOME | `/data/data/com.xiaoman.app/files/home/.dsh` | `EngineConfig.kt:88`（`"DSH_HOME" to File(homeDir(context), ".dsh")`） |
| App 现有客户端 | `EngineClient.kt`（HttpURLConnection + org.json，HTTP 一元 RPC + 轮询 `session/events`） | `app/src/main/java/com/xiaoman/app/engine/EngineClient.kt` 全 200 行 |
| 本次实测对象 | 服务器生产引擎 3090（**只读**：`session/list`、`session/events`、`session/projections`、`session/state`、WS `session/follow`）；另读真实会话 `~/.dsh/sessions/**/session.v4.jsonl.zstd` | 见附录 A 命令 |

> ⚠️ 版本提醒：本报告以**手机内置的 0.2.2-rc.5**为准。服务器 `/srv/dsh-engine` 是另一套「重魔改、不跟官方」的源码树（AGENTS 口径），升级后接口可能变化；手机引擎升级时先比对本文 §2/§8 的接口是否还在。

## 0.5 结论速览（给 lead 的 12 条）

1. **所有能力都走同一套 RPC**：`POST /api/<method>`，请求信封 `{"type":"client-request","rpcId":…,"method":…,"payload":{"args":…}}`，响应 `{"type":"server-response","rpcId":…,"result":{"ok":true,"value":…}}`。`EngineClient.kt` 已实现，**接口层不用重写**，只需加方法。
2. **工具调用事件已齐**：`tool/call` `{turn,step,callId,name,arguments(JSON 字符串)}`，`tool/result` `{turn,step,message,error?,meta?}`；`assistant/message.message.content` 里也有 `tool-call` block。**Batch 1.1 只差 UI 解析，不需要引擎改动**。
3. **思考流有两条路**：完成后从 `assistant/message` 的 `content[].type=="reasoning"` 拿全文（简单）；要「边想边显示」必须走 **WebSocket `/api/remote.mux` 开 `session/follow` + `assistantStream:true`**，收 `assistant-stream` 帧里的 `reasoning-delta`（本次已实测 WS 通道可连通，见 §2.5/§1.3）。
4. **中断用 `session/cancel`**（只 `{sessionId}`），效果是回合以 `turn/end.reason={kind:"aborted",reason:{kind:"user"}}` 收口；**未挂 live Agent 时返回 `session/not-found`**（取消要求 live 状态）。
5. **图片直传 base64 可用**：`session/prompt.content` 支持 `{type:"image", mediaType, data(base64), name?}`；但**当前手机引擎发图一定会失败**——附件服务依赖 `sharp` 原生库，而 `engine.bin` 里只有 `@img/colour`，没有平台二进制/wasm（`assets/README.md:48-50` 自己写明「sharp wasm 属 P0-2 另行准备」）。**Batch 1.4 前置任务 = 补 sharp**。
6. **vision 只有 deepseek-flash 有**：官方模型目录里 `deepseek-flash.inputModalities=['text','image']`，`deepseek-v4-pro` 没声明（=text-only）。图片 prompt 会在准入时校验模型能力，不支持返回 `session/attachment-invalid` + reason `MODEL_DOES_NOT_SUPPORT_IMAGES`。
7. **会话管理**：`session/rename` 改名；`session/fork` 分叉；**没有删除会话 API**，官方语义是 `workspace/archiveSession` 归档（可 `unarchiveSession` 恢复），日志文件「不删除、累积」（`dsh-session-persistence-jsonl/README.zh.md:167`）。Batch 1.3 的「删除」建议做成「归档」（或引擎停止后删目录，属高级操作）。
8. **用量/统计现成**：`session/projections` 一次拿到 `tokenUsage` / `contextPressure` / `contextBreakdown` / `sessionStats`（含 turns/steps/llmMs/toolMs/ttftMs/decodeMs）/ `turnOutline` / `title` / `modelSelection` / `imageLimits`（本次实测完整 JSON 见 §8.2）。**没有 `llm_usage` 也没有 `session/status` RPC**（`session/status` 是服务端 Cordis 事件名 `api-session/status`）。
9. **语音**：DSH 有实验性 ASR（`speech` Remote，本地 SenseVoice），但**原生包只支持 macOS/Linux glibc/Windows，Android 不在列**（`...-sensevoice/README.zh.md:74`），且 INT8 模型约 239MB；**DSH 没有 TTS**（`.../README.zh.md:70`「服务没有流式识别或语音合成方法」）。→ Batch 1.5 用 **AI Hub `POST /api/asr`（8310，Bearer）**，内部转 8321 faster-whisper；8321 只监听回环、无鉴权，**不能直连**。
10. **双引擎同步**：会话是「每会话一个目录 + `session.v4.jsonl.zstd`（zstd 帧、追加写）+ `session.lock`」，头部含**绝对 cwd**、事件里含附件引用（`attachmentId=sha256:…`，字节在 `.dsh/attachments/v1`）。同步别直接拷运行中的日志（单写者 + Android flock 被 App 桩掉）；官方现成出口是 `GET /api/session.export`（ZIP：解压后的日志 + media/files + attachments-missing.txt）与 `/api/session.markdown`。记忆/日记是纯 markdown，适合文件级同步，但**引擎启动时才读进系统提示**，热刷新要靠重启或应用层注入。
11. **Batch 1 五项没有引擎阻塞**（工具卡/中断/改名/图片/语音），阻塞点只有两个：**图片=sharp 依赖**、**思考流/推送=需要接 WebSocket**（不接也能做，只是退化为轮询 + 完成后显示）。
12. **现有客户端要补的**：`EngineClient.fetchEvents` 只解析 `assistant/message`(text) 和 `turn/end`(error)，丢弃了 `tool/call`/`tool/result`/`reasoning`/`usage`（`EngineClient.kt:150-186`）；Batch 1.1/2.1/4.4 都要扩这里。

---

## 1. 引擎 RPC 协议（所有接口的地基）

### 1.1 HTTP 一元调用

**请求**（`EngineClient.kt:74-120` 已在用；协议源码 `dsh-client-connection/src/rpc-schema.ts:34-47`）：

```json
{
  "type": "client-request",
  "rpcId": "xm-1-1796324800000",
  "method": "session/events",
  "payload": { "args": { "request": { "address": { "kind": "session", "sessionId": "session-0ca4…" }, "maxMessages": 2 } } }
}
```

- URL：`POST http://127.0.0.1:3082/api/<method>`，`Content-Type: application/json`，必须带认证 **Cookie**。
- `args` 的键是 **Host 方法的参数名**（不是位置参数数组）。例：`session/list` 的参数名是 `_request`；`session/rename` 是 `request`；`commands/list` 是 `agentId`（见各方法签名）。
- 响应信封（实测，附录 A）：

```json
{ "type": "server-response", "rpcId": "probe-1", "result": { "ok": true, "value": { "items": [ … ] } } }
```

- 失败：`result = {"ok":false,"error":{"code":"session/not-found","message":"…","details":{…}}}`（`rpc-schema.ts:10-14,21-32`）。
- 现有 `EngineClient.rpc()` 返回 `result.value`；失败抛 `EngineException(error.message)`，**`code`/`details` 被丢掉**——Batch 1 接错误分支时建议把 `error.code` 一起带回 UI（如 `MODEL_DOES_NOT_SUPPORT_IMAGES`、`workspace/session-active`）。

### 1.2 认证（token → Cookie）

源码/实测（`dsh-client-connection/README.zh.md`「浏览器认证与请求信任」节 + 本次实测）：

```text
GET http://127.0.0.1:3082/?token=<启动 token>
→ HTTP/1.1 303 See Other
   set-cookie: dsh-auth-<hash>=v1.<payload>.<sig>; Max-Age=2592000; Path=/; HttpOnly; SameSite=Strict
```

- 启动 token 从引擎 stdout 启动行拿：App 用正则 `http://127\\.0\\.0\\.1:(\\d+)/\\?token=(\\S+)` 提取（`EngineManager.kt:400-410`）。
- Cookie 绑定 **authority（host+port）**，有效期 `cookieMaxAgeDays=30`；引擎重启 token/cookie 均失效，`EngineClient.syncAuth(force)` 已处理 401 重换（`EngineClient.kt:44-73,92-100`）。
- **API 客户端还有一条更对的入口**（可选改用）：`GET /connect?token=…&interactions=answer|none` → 302 + API Cookie；`dsh-client-connection/README.zh.md` 原文：「仅供 API 使用的 `GET /connect?token=...&interactions=answer|none` 立即创建 principal 为 owner 的 Peer，返回 302、Mux 目标地址与签名 API Cookie。」`interactions=none` 表示不参与转发事件。App 现在走 `/?token=`，能用；接 `$events` 推送时建议用 `/connect?interactions=answer`。
- 信任栅栏：Host 必须是 loopback（127.0.0.1）或 `trustedHosts` 命中；**App 的本地引擎是回环，天然通过**。
- ⚠️ token 是敏感值：`EngineManager` 已把它只留在内存、日志脱敏（`EngineManager.kt:396-401`），报告/日志别打印。

### 1.3 WebSocket 流（实时事件 + 思考流 + 推送的通道）

源码：`dsh-api-gateway/src/stream-protocol.ts:234-315`（帧格式）、`dsh-api-gateway/README.zh.md`（心跳/流语义）。

- 路由：`GET /api/remote.mux`（WebSocket upgrade，带同一个 Cookie）。
- 浏览器→Host 帧：

```json
{ "type": "open", "streamId": "s1", "endpoint": "session/follow", "payload": { "args": { "request": { … } } } }
{ "type": "item", "streamId": "s1", "value": { … } }
{ "type": "end",  "streamId": "s1" }
{ "type": "cancel", "streamId": "s1" }
```

- Host→浏览器帧：`{"type":"item","streamId":"s1","value":…}` / `{"type":"error","streamId":"s1","error":{code,message,details}}` / `{"type":"end","streamId":"s1"}`。
- `endpoint` = RPC 方法名（如 `session/follow`、`$events`）；`payload` 与 HTTP 一样是 `{args:{参数名:值}}`（`dsh-api-gateway/src/client/index.ts:490-495` 原文 `{ args: prepared.args }`）。
- 心跳：Host 每 `websocketHeartbeatIntervalMs`（默认 2000ms）发 WebSocket **Ping 控制帧**，连续两个周期无活动即断开（gateway README）。**OkHttp 会自动回 Pong**，App 侧无需自己处理；但要实现断线重连 + 重新换 Cookie。
- 流上限：每条逻辑流最多缓冲 `streamInboxBytes=262144` 字节上行；超限 `gateway/uplink-overflow`。
- **本次实测**（服务器 3090，只读 follow 一个 idle 会话）：

```text
auth status: 303 cookie-name: dsh-auth-…
ws open
frame: {"type":"snapshot","header":{"id":"session-0ca4…","version":4},"cursor":20,"records":11,
        "projections":[sessionStats,turnOutline,userQuestions,tokenUsage,contextPressure,title,…],
        "assistantStream":{"revision":0}}
```

### 1.4 事件推送（`$events`，通知/状态用）

- 逻辑流端点：`$events`，`open.payload = {"args":{}}`（`stream-protocol.ts:13-19` `REMOTE_EVENT_STREAM_PAYLOAD`）。
- 首帧 `{"type":"ready","clientId":…,"host":{"home":…}}`，之后 `{"type":"emit","event":"api-session/status","args":[sessionId,true]}`。
- 可订阅事件清单（`dsh-api-remotes/src/remote-events.ts:29-58`）：`api-session/activity|added|error|removed|status`、`commands/change`、`goal/activation-changed`、`schedule/changed`、`plugin-manager/*`、`llm/models-updated`、`approval/request`（waterfall）、`user-questions/request`（waterfall）等。
- 用途：Batch 2.7「回合完成通知/提醒」可直接监听 `api-session/status`（running=false）推本地通知，比轮询省电；Batch 4.1「主动说话」也可用它判断空闲。

### 1.5 协议层坑

| 坑 | 事实 | 应对 |
|---|---|---|
| 参数名不是位置 | 每种方法参数名不同（`request` / `_request` / `agentId`） | 按本报告各节签名拼 `args`；拼错返回 `gateway/input-invalid` 或参数错 |
| 401 只在 Cookie 失效时 | 引擎重启换 token | 沿用 `EngineClient.syncAuth(force)`；WS 重连也要重换 |
| 流不能用 HTTP 轮询替代 | `session/follow` 是 WS 流方法 | 只做 Batch 1 可先不接；2.1/2.7 要接 |
| 时间/时区 | engine 用毫秒时间戳；title/prompt 事件可带 clientTimeZone | `session/prompt` 可传 `clientTimeZone: "Asia/Shanghai"` |

---
## 2. session 事件流（Batch 1.1 工具卡 / 1.2 中断 / 2.1 思考）

### 2.1 拉取事件：`session/events`（App 已在用）

**请求/响应类型**（`dsh-api-session-controller/lib/types/types.d.ts:457-473,529-533,626-628`）：

```ts
interface SessionPageRequest {
  address: SessionAddress;          // {kind:'session', sessionId} | {kind:'subagent', parentSessionId, childSessionId, mode}
  throughSeq?: number;              // 含端点日志切点；省略=观察到的日志末尾
  beforeSeq?: number;               // 向前翻页
  maxMessages?: number;             // 消息对齐预算（含 user/assistant message 计数）
  turnWindow?: { minMessages: number; minTurns: number };
}
interface SessionEventsPage { records: SessionHistoryRecord[]; hasMore: boolean; cursor: number }  // cursor=包含末项的切点
```

- 每条 record 是 `{"type":"event","event":{type,seq,time,data,...}}`；**原样透传工具参数、结果内容、失败信息、`tool/result.data.meta`**（session-controller README 原文：「工具参数、结果内容、失败信息和 `tool/result.data.meta` 原样通过」）。
- 实用判据：`maxMessages` 是「消息对齐」预算（首屏至少 50 条消息 + 跨 2 个 turn 才开始停，上限 500 条），不是「事件条数」。App 现有 `maxMessages:500`（`EngineClient.kt:157-160`）拉尾部够用；**做「加载更早」时用 `beforeSeq` + 返回值 `cursor`**。
- 本次实测（`session/events`，`maxMessages:2`）：

```json
{"type":"server-response","rpcId":"p2","result":{"ok":true,"value":{
  "cursor":20,
  "records":[
    {"type":"event","event":{"type":"user/message","seq":10,"time":1796317913780,"data":{}}},
    {"type":"event","event":{"type":"request/header","seq":11,"time":1796317913780,"data":{}}}
  ]}}}
```

### 2.2 事件总表（0.2.2-rc.5 全部持久事件）

来源：`dsh-session/lib/types/types.d.ts:261-441`（`SessionEventMap`）。插件可扩展 `plugin:*` 事件（如 `plugin:action-cards/decision`），`ignorable` 标记决定「不认识能不能跳过」（`types.d.ts:509-519`）。

| type | data 关键字段 | 用途 |
|---|---|---|
| `turn/start` | `{turn}` | 轮次开始 |
| `turn/end` | `{turn, reason: TurnEndReason}` | 轮次结束（见 §2.6 原因表） |
| `step/start` / `step/end` | `{turn, step}` | 一步 = 一次模型调用 + 它请求的工具执行 |
| `user/message` | `UserMessage`（role/content/source/id） | 用户消息；`source.kind` 区分 human/runtime-context/time-context/… |
| `assistant/message` | `{turn, step, message, stream, usage?, interrupted?}` | 一条完整助手消息（含思考/工具调用块） |
| `assistant/attempt` | `{turn, step, stream}` | 无可见消息的失败/重试尝试 |
| `tool/call` | `{turn, step, callId, name, arguments: string}` | 模型请求工具（`arguments` 是**未解析的 JSON 字符串**） |
| `tool/result` | `{turn, step, message, error?: {name,code,reason?}, meta?: JsonValue}` | 工具结果（meta 是展示元数据） |
| `system/message` | `{turn, step, message}` | 系统提示（人格/记忆渲染结果就在这里） |
| `developer/message` | `{turn, step, message, headerSeq?}` | 新增工具声明等 |
| `request/header` | `{header: EpochHeader, reason}` | 请求头（provider/model/tools） |
| `request/context` | `{provider, model, contextWindow?, systemPromptUpdate?}` | 路由元数据 |
| `session/title` | `{title, messageSeqs, source}` | 自动标题 / 改名（rename 也写它） |
| `session/title-llm-request` | `{titleProvider, messageSeqs, route, …}` | 自动标题的 LLM 请求（仅日志） |
| `session/end-seed` | `{inherited?}` | fork 继承切点 |
| `compaction/*` | 插件扩展 | 压缩开始/摘要/结束 |
| `permission/preset`、`sandbox/mode`、`approval/policy`、`agent/inbox/spliced`、`session-log-deepseek/delivery-accepted` | 见真实日志 | 运行时/日志记录，UI 可忽略 |

> 真实日志里还有 `tool/ptc-dispatch`/`tool/ptc-dispatch-start`（PTC 预设的嵌套子调用树）。**小满 preset 用的是 native 执行器**（`dsh-base/cordis.patch.yml:519` `tool-executor-native`），不会产生 PTC 事件；将来换 PTC 预设才需要解析它。

### 2.3 `assistant/message` 的结构（思考、正文、工具调用都在这）

真实示例（服务器 `~/.dsh/sessions/--home-server-.dsh-xiaoman--/session-0ca4…/session.v4.jsonl.zstd`，seq 18，已截断）：

```json
{
  "type": "assistant/message", "seq": 18, "time": 1796317915212,
  "data": {
    "turn": 1, "step": 1,
    "message": {
      "role": "assistant",
      "content": [
        {"type":"reasoning","text":"He's asking …"},
        {"type":"text","text":"我是小满，就住在你手机里的那个。…"}
      ],
      "source": {"kind":"model","provider":"deepseek-account","model":"deepseek-flash"},
      "id": "d23c42c3-5064-4fe9-9160-cd670c618531"
    },
    "usage": {"inputTokens":3523,"outputTokens":158,"cacheReadTokens":1536,"cacheWriteTokens":0,"totalTokens":5217},
    "stream": [
      {"type":"chunk","time":1796317913952,"chunk":{"type":"block-start","index":0,"blockType":"reasoning"}},
      {"type":"reasoning-chunks","time0":1796317914272,"index":0,"dt":[76,20,0],"texts":["He","'s"," asking"]},
      {"type":"chunk","time":1796317915212,"chunk":{"type":"block-end","index":1,"block":{"type":"text","text":"…"}}},
      {"type":"chunk","time":1796317915212,"chunk":{"type":"usage","usage":{}}},
      {"type":"chunk","time":1796317915212,"chunk":{"type":"finish","reason":{"kind":"stop"}}}
    ]
  },
  "surfaceOp": "append"
}
```

- **content block 类型**：`text` / `reasoning` / `tool-call`（`{type:'tool-call', id, name, arguments}`）/ `image`（附件引用）。App 现在只取 `text`（`EngineClient.kt:188-199`），所以**思考、工具调用都丢了**。
- **`stream`** 是压缩后的原始模型流（`AssistantStreamRecord`：`text-chunks`/`reasoning-chunks`/`tool-call-chunks`/`chunk`，见 `dsh-llm/lib/types/assistant-stream.d.ts:16-40`），带 `dt` 时间差，可做「她在想…」的逐字回放（但只能在消息完成后）。
- **`usage`** 字段与 `stream` 里的 `usage` chunk 同时出现；语义见 §8。
- `interrupted: true`：回合被中断时最终化的已交付前缀（`types.d.ts:331-337` 原文：「A turn cancelled mid-stream finalizes its delivered text/reasoning prefix as this event with `interrupted: true`」）。

### 2.4 工具调用事件（Batch 1.1 核心）

真实示例（服务器 `~/.dsh/sessions/--tmp-aihub-probe-3090-ws--/session-e624…`，只读导出）：

```json
{"type":"tool/call","seq":18,"time":1796287227599,"data":{
  "turn":1,"step":1,
  "callId":"call_00_nhnWrg8mQQInVNfrGXlX2867",
  "name":"ask_user_question",
  "arguments":"{\"questions\": [{\"id\": \"name\", \"header\": \"名字\", \"question\": \"你叫什么名字？\"}]}"
}}
{"type":"tool/result","seq":19,"time":1796287246555,"data":{
  "turn":1,"step":1,
  "message":{
    "role":"tool",
    "source":{"kind":"tool","callId":"call_00_nhnWrg8mQQInVNfrGXlX2867"},
    "toolCallId":"call_00_nhnWrg8mQQInVNfrGXlX2867",
    "content":[{"type":"text","text":"Error: SDK user question was cancelled"}],
    "isError":true,
    "id":"ff2e2485-1816-4cbd-9e5a-1d4632a51967"
  },
  "error":{"name":"UserQuestionError","code":"ASK_ABORTED"}
}}
```

卡片要的字段全在：
- **标题行**：`tool/call.name` + 参数摘要（`arguments` 是 JSON 字符串，先 `JSON.parse`；解析失败按原文显示）。
- **配对**：`tool/call.callId` ↔ `tool/result.message.source.callId`（`toolCallId` 同值）。
- **成功/失败**：`tool/result.message.isError`、`tool/result.error.code/name/reason`。
- **折叠内容**：`tool/result.message.content[]`（text/image 块）+ `tool/result.meta`。
- **需要展示但不在事件里的**：运行时是否还在跑（看 `session/state.running` 或 `api-session/status` 推送）、卡片图标/颜色（App 自己按 name 映射）。

### 2.5 思考流（Batch 2.1）

两条路，按投入选：

**A. 完成后再显示（0 新协议）**
- 读 `assistant/message.content[]` 里 `type=="reasoning"` 的 text（可能有多块），或 `stream` 里 `reasoning-chunks.texts`；同时用 `stream` 的 `dt` 做逐字回放动画。
- 实测：小满服务器会话里 reasoning 是英文原文（模型内部思考），**是否给用户看全文要产品决定**（可只显示「想了几秒 / N 字」+ 折叠）。

**B. 边想边显示（要接 WS `session/follow`）**
- 开流（本次实测可连通）：

```json
{"type":"open","streamId":"s1","endpoint":"session/follow","payload":{"args":{"request":{
  "address":{"kind":"session","sessionId":"session-…"},
  "assistantStream":true,
  "maxMessages":100
}}}}
```

- 首帧 `{"type":"snapshot","header":…,"cursor":…,"records":[…],"projections":{…},"assistantStream":{"revision":0}}`；之后：
  - 持久事件：`{"type":"item","streamId":"s1","value":{"type":"event","event":{…}}}`（App 用它增量更新工具卡/正文）；
  - 实时思考/正文：`value = {"type":"assistant-stream","frame":{…}}`，frame 形状 `dsh-api-session-controller/lib/types/types.d.ts:501-528`；chunk 就是 `StreamChunk`（`dsh-llm/lib/types/types.d.ts:458 起`）：

```ts
// frame
{ type:'start', attemptId, revision, startedAfterSeq, turn, step }
{ type:'chunk', attemptId, revision, index, time, chunk }
{ type:'end', attemptId, revision, index, outcome:{kind:'committed',eventType,seq} | {kind:'abandoned'} }
// chunk.type 取值
'block-start' | 'text-delta' | 'reasoning-delta' | 'tool-call-delta' | 'block-end' | 'usage' | 'finish'
```

- 建议映射：`reasoning-delta` → 折叠气泡「她在想…」实时追加；`text-delta` → 正文流；`tool-call-delta` → 工具卡「准备中`；`block-end(block.type==='tool-call')` → 转正式卡片；`finish` → 收尾。

### 2.6 中断/取消（Batch 1.2）

**接口**（`types.d.ts:349-356`）：

```json
{"type":"client-request","rpcId":"xm-cancel-1","method":"session/cancel","payload":{"args":{"request":{"sessionId":"session-…"}}}}
→ {"result":{"ok":true,"value":{"accepted":true}}}
```

**行为**（`dsh-api-session-controller/src/commands.ts:526-541`）：
- 只对**已挂载 live Agent** 的会话有效；否则 `session/not-found`（原文：「Cancel one live ordinary Agent while retaining pending inbox work」；README：「取消要求 live 状态」）。
- 调用 `agent.cancel({kind:'user'}, {keepInbox:true})`：**保留排队中的消息**，不丢队列。
- 效果：当前回合以 `turn/end` 收口，reason 见下表。

**TurnEndReason 全表**（`dsh-session/lib/types/types.d.ts:170-214`）：

| reason.kind | 含义 | App 应显示 |
|---|---|---|
| `completed` | 正常完成 | 正常 |
| `aborted` | 被取消，reason `{kind:'user'|'parent'|'hook'|'disposed'}` | 「已停止」（**不是错误**；现有代码只把 error 当失败，aborted 会被静默忽略） |
| `blocked` | 被策略拦（如归档会话） | 「被拦下了」+ 原因（如有） |
| `error` | 失败，`error: LlmFailure` | 人话（原因+怎么办） |
| `max-tokens` | 触到输出上限 | 「太长被截断了」 |
| `interrupted` | 进程崩溃后的补写 | 「断了，重试」 |
| `forked` | fork 时闭合的未完成回合 | 仅日志，不用显示 |

- 停止按钮建议状态机：`session/state.running`（或 `api-session/status` 推送）为 true 时显示「停止」→ 调 `session/cancel`（20s 超时）→ 本地立即置「停止中…」→ 等 `turn/end.aborted` 或 `session/state.running=false` 收尾；失败分支：`session/not-found`（回合已结束）→ 直接刷新状态即可，不必报错。

### 2.7 轮询 vs `session/wait` vs `follow`（怎么等一回合结束）

| 方式 | 接口 | 能拿到什么 | 建议 |
|---|---|---|---|
| 轮询 | `session/events`（现有） | 全部持久事件（工具卡必需） | **继续用**，间隔 500ms–1s；用返回 `cursor`/最大 seq 去重 |
| 等待 | `session/wait`（`types.d.ts:602-621`，实现 `src/state/controller.ts:56+`） | 等到 stopping 状态：`reason: idle|input-required|timeout`，附带 `state` 与有界 `output.records`（assistant 消息） | 可替代「发完消息后空转轮询」；**不含工具事件**，仍要配合 events 轮询 |
| 流 | `session/follow`（WS） | 历史快照 + 增量事件 + 实时 chunk | 做 2.1/2.7 时上；首帧 `snapshot` 可直接当「加载历史` |

`session/wait` 请求示例：

```json
{"args":{"request":{"sessionId":"session-…","timeoutMs":30000,"afterSeq":18,"maxMessages":50}}}
```

### 2.8 事件流坑

| 坑 | 事实/证据 | 应对 |
|---|---|---|
| `arguments` 是字符串 | `tool/call.data.arguments: string`（types.d.ts:365） | 先 parse；失败原文展示 |
| 事件里的 `data.meta` 是工具私有结构 | types.d.ts:369-381 原文「`meta` is opaque to the core … MUST be JSON-serializable」 | 按工具 name 解析，未知就原样折叠 |
| `assistant/message` 可能**只有 reasoning 没有 text** | dsh-engine 技能记录 2026-11-30 实测（reasoning-only、finish stop） | UI 显示「她想了但没说话」+ 重试按钮，不要当空白 |
| 空 content 的 assistant 消息 | max-tokens 汇总消息可能无 surface 内容 | 用 `turn/end.reason` 判断 |
| 分页预算按消息不按事件 | `maxMessages` 语义（§2.1） | 长会话「加载更早」用 `beforeSeq` |
| 事件可能替换 | `surfaceOp:'replace'`（压缩） | 只渲染 `surfaceOp==='append'` 的 message 事件；工具事件无 surfaceOp |
| 一个回合多条 assistant 消息 | 每 step 一条；工具调用跨 step | 工具卡按 callId 配对、按 turn/step 排序 |

---
## 3. 附件/图片（Batch 1.4）

### 3.1 发图：直接 base64 塞进 prompt（推荐路径）

**协议**（`dsh-api-session-controller/lib/types/types.d.ts:69-80` `PromptContentPart`）：

```ts
type PromptContentPart =
  | { type:'text'; text:string }
  | { type:'image'; mediaType: ImageMediaType; data: string; name?: string }   // data=base64（无 data: 前缀）
  | { type:'file'; receiptId: string };                                      // 先上传拿 receipt 才能用
type ImageMediaType = 'image/png' | 'image/jpeg' | 'image/webp' | 'image/gif'
```

**请求示例**（App 只需在 `sendPrompt` 里加 image part）：

```json
{"type":"client-request","rpcId":"xm-…","method":"session/prompt","payload":{"args":{"request":{
  "requestId":"xm-1796325000000",
  "sessionId":"session-…",
  "mode":"queue",
  "clientTimeZone":"Asia/Shanghai",
  "content":[
    {"type":"text","text":"看看这个"},
    {"type":"image","mediaType":"image/jpeg","data":"/9j/4AAQSkZJRgABAQ…","name":"photo.jpg"}
  ]
}}}}
```

- 引擎侧准入：**Host 在消息创建前把图片 base64 规范化并落盘**，事件里只存附件引用（`ImageAttachmentRef`），**不会把 base64 写进会话日志**（`dsh-attachment/README.zh.md:12` 原文：「持久会话事件不包含浏览器路径、提供方 URL、本地存储路径和 base64」）。
- 多图：同一条 content 里放多个 image part；「如果任何一张图片被拒绝，整条消息都会失败且不会发布任何内容」（attachment README）。
- 重试安全：同 `requestId` 重复调用不会重复插入（session-controller README：「`requestId` 已进入 queue 或日志时，prompt 重试直接返回原来的接受结果」）。
- **超时**：现有 `sendPrompt` 用 30s（`EngineClient.kt:143`）；带图时图片要解码/normalize，建议 60–120s（且调用方在 IO 线程）。
- **大小**：单张 base64 会让 HTTP body 膨胀约 4/3；引擎 HTTP 请求体上限 `maxRequestBodyBytes` 默认 300MiB（`dsh-client-connection/README.zh.md` 限制节），但手机内存/流量不划算——**App 端先压到长边 1280–1600px、JPEG/WebP quality 80 左右（约 100–400KB）再传**。

### 3.2 上传通用文件（可选，Batch 2.6/3 才需要）

图片可以直接内联；**非图片文件必须走上传拿凭证**（prompt 里用 `{type:'file', receiptId}`）：

- 原始流式路由（浏览器用；App 可直接用）：`POST /api/session/uploadFileBinary?sessionId=<sessionId>&mediaType=<mime>&name=<urlencoded>`，body 是原始字节（`Content-Type: application/octet-stream`），返回：

```json
{"ok":true,"value":{"receiptId":"…","image":{…}}}   // 或 {"file":{attachmentId,name,bytes}}
```

（源码 `dsh-client-file-upload/lib/client.js` 里拼的路径与返回校验逻辑；图片带 `mediaType` 查询参数时会走图片暂存，凭证在 prompt 准入时解析为图片。）
- 精确字节/流另有 Remote「`fileUploads/upload`」兜底，App 用不上。
- 文件上传**不能断点续传**，重试从第 0 字节开始（file-upload README 限制）。

### 3.3 读历史图片（聊天气泡里的图）

会话事件里的图片是「引用」而不是字节；要显示必须再调接口：

**接口**（`types.d.ts:327-338`）：

```json
{"args":{"request":{"sessionId":"session-…","attachment":{
  "attachmentId":"sha256:be833201ef6d4fdb276ca8adcab46160da6149d8e6cf038b7467a8d925b9d80b",
  "mediaType":"image/png","bytes":20621,"width":1280,"height":720,"name":"xm-before.png"
}}}}
→ {"result":{"ok":true,"value":{
  "attachment":{…原样引用…},
  "data":"iVBORw0KGgoAAAANSUhEUg…"    // base64 图片字节
}}}
```

- 服务端实现见 `dsh-api-session-controller/src/commands.ts:427-440`（`readImage()` + `Buffer.from(stored.data).toString('base64')`）。
- 「授权通过后，处理函数不检查该 Session 是否存在」（README），但 App 用 owner cookie，不存在越权问题。
- 失败 → `session/attachment-invalid` + `details.reason`（如对象缺失/损坏/被替换）。**建议 App 做 LRU 缓存**（按 attachmentId 缓存解码后的 Bitmap），别每次滚动都 RPC。
- 历史里图片引用的真实例子（tool/result 里 read_image 的输出，服务器真实会话）：

```json
{"type":"image","attachment":{
  "attachmentId":"sha256:be8332…9d80b","mediaType":"image/png",
  "bytes":20621,"width":1280,"height":720,"name":"xm-before.png"}}
```

### 3.4 vision 支持（能不能看懂图）

- 模型能力声明（`dsh-llm-deepseek/src/models.ts:8-22`）：

| model | inputModalities | 备注 |
|---|---|---|
| `deepseek-flash`（DeepSeek-V4.1-Flash） | `['text','image']` | 官方目录**唯一声明支持图片的模型** |
| `deepseek-v4-pro`（DeepSeek-V4-Pro） | 未声明 → 按 `['text']` | 发图会拒 |

- 准入校验（`dsh-api-session-controller/src/commands.ts:350-372`）：带 image 的 prompt 先 `resolveModelInfo`，若 `inputModalities` 不含 `image` → `RemoteError('session/attachment-invalid', 'Model "…" does not support image input.', {reason:'MODEL_DOES_NOT_SUPPORT_IMAGES'})`。
- 手机引擎默认模型：`deepseek-official / deepseek-flash`（`dsh-base/cordis.patch.yml:90-94`），**默认就能看图**；用户切到 v4-pro 后发图会被拒（App 应先按当前模型置灰/提示）。
- 手机引擎没有 deepseek-account 登录，用 `DEEPSEEK_API_KEY`（App 设置页写入 `DSH_HOME/.env`，`EngineManager.applyApiKey`）；provider 仍叫 `deepseek-official`，模型目录用官方内置 `DEFAULT_MODELS`，所以 vision 声明同上。
- ⚠️ 模型「声明支持」≠「实际多模态效果一定好」：deepseek-flash 的图片路径走 DeepSeek 官方 API 的 image 输入，官方文档未在本机验证过这条能力的效果（本次未做真机/真实模型发图实测，见 §11）。

### 3.5 图片限额（实测值 + 源码常量）

**实测**（服务器 3090 `session/projections` 返回的 `imageLimits`，与手机引擎同一版本/默认配置）：

```json
{"imageLimits":{"maxImageBytes":52428800,"maxImagesPerMessage":20,
 "maxMessageImageBytes":209715200,"maxImagePixels":64000000,
 "maxImageDimension":65535,
 "mediaTypes":["image/png","image/jpeg","image/webp","image/gif"]}}
```

常量出处：`dsh-attachment-local/src/index.ts:34-46`（50MiB / 20 张 / 200MiB / 64MP / 65535px）。**App 不要贴着上限传**：手机内存和解码成本撑不住，压缩到 ≤2MB/张、≤4 张/条最稳。

### 3.6 手机引擎现状：图片功能当前**不可用**（Batch 1.4 的真实前置）

**证据链**：
1. 附件服务由 `dsh-base/cordis.patch.yml:146-147` 挂载 `dsh-attachment-local`；图片校验/规范化用 `sharp`（懒加载在 `dsh-attachment-local/src/sharp.ts:7` 「`createLazyRequire<typeof sharp>('sharp', …)`」，`src/image.ts:93` 与 `src/store.ts:62` 的 `detectImage`/normalize 调用它）。
2. 手机引擎资产 `assets/engine.bin` 是 `npm ci --omit=dev --omit=optional --ignore-scripts` 产出的（`scripts/assets/prepare.sh:225-227`），sharp 的平台包属于 optionalDependencies → **没装**。实测 `tar tzf assets/engine.bin | grep @img` 只有 `node_modules/@img/colour`，**没有 `@img/sharp-linux-arm64` 也没有 `@img/sharp-wasm32`**。
3. App 的资产 README 自己写明（`assets/README.md:48-50`）：「**还缺的东西（本任务不含）**：DSH 在 Android 需要的自编译原生绑定（require-builtin、node-pty、flock system addon、ripgrep android 二进制、**sharp wasm**、沙箱库等）。这些不属于 P0-1 三件资产，**P0-2 需要另行准备**。」
4. 结果：任何带图 prompt 都会在 `detectImage`/`normalize` 处因加载不了 sharp 抛 `AttachmentError`，整条消息失败（错误码大致 `INVALID_IMAGE`/`ATTACHMENT_WRITE_FAILED`，具体以真机日志为准）。

**修法（三选一，按工程量排序）**：
- **A（最省）补 `@img/sharp-wasm32`**：sharp 0.35 支持 wasm fallback；把 `@img/sharp-wasm32`（+ `@img/sharp-libvips-wasm32` 若需要）打进 engine.bin（或放 engine-extras 解包），体积约 10–20MB（未实测），Android bionic 上 WASM 可跑（纯 JS/WASM，无 glibc 依赖）。需要改 `scripts/assets/prepare.sh` + `asset-lock.json` + `EngineInstaller`；**这属于 P0-2 资产工作，不是 UI 工作**。
- **B 自编译 Android arm64 sharp**：需要 NDK + libvips 交叉编译，工作量大、体积大，不建议先做。
- **C 不动引擎，App 侧降级**：图片走「通用文件」上传并在 prompt 文本里说「图片已上传到 <路径>，请用 read_image 工具查看」——**不行**：read_image 同样依赖 sharp（`dsh-tool-fs/src/read-image.ts` 走附件服务），而且模型拿不到视觉 token，等于没看图。→ 只适合「存文件让我以后处理」的伪能力，不建议对用户承诺。

**结论**：Batch 1.4 的验收「发图她能描述」**必须先完成 sharp 资产补齐**；建议把它从 1.4 里拆成前置任务（P0-2 资产），否则 1.4 一定失败。

---

## 4. 会话管理（Batch 1.3 / 2.5 / 侧边栏）

### 4.1 列表：`session/list`（含投影摘要，实测）

**请求/响应**：`SessionListRequest {cursor?}` → `SessionListValue {items: SessionSummary[]}`（`types.d.ts:248-255,137-151`）。

- `SessionSummary` 字段：`sessionId, updatedAt, running, blank, agentAvailable, formatStatus?, parentSessionId?, origin?, cwd?, projections?{kind:'cached'|'sequenced', asOfSeq, values}`。
- **实测**（服务器 3090，只读）返回里第一行就带完整 projections（截断）：

```json
{"type":"server-response","rpcId":"probe-1","result":{"ok":true,"value":{"items":[{
  "sessionId":"session-3dcf1fdd-…","updatedAt":1796324827714,"agentAvailable":true,
  "formatStatus":"current","running":false,"blank":false,"cwd":"/root/root",
  "projections":{"kind":"sequenced","asOfSeq":30256,"values":{
    "title":"继续任务","agentPreset":"ptc",
    "tokenUsage":{"uncachedInputTokens":6292064,"outputTokens":2597380,
                  "cacheReadTokens":1422498816,"cacheWriteTokens":0},
    "turnOutline":[],"sessionStats":{},"contextPressure":{}
  }}}]}}}
```

- 用途：**侧边栏一次 RPC 就能拿到「标题 + 最后活跃 + 是否在跑 + 用量」**，不用逐会话再查。
- 注意：冷会话（没挂 Agent）的 `projections` 是 `kind:'cached'` 的缓存 hints，**键可能缺**（README 原文：「缓存读取只补充提示，不替换有序值」），UI 要对缺键兜底。
- App 现有实现只用了单一 sessionId（`ChatStore.kt:61-86`）；侧边栏要展示历史会话需改成「列表 + 当前选中」。

### 4.2 改名：`session/rename`

**接口**（`types.d.ts:291-300`）：

```json
{"args":{"request":{"sessionId":"session-…","title":"新名字"}}}
→ {"result":{"ok":true,"value":{"title":"新名字","seq":1234}}}
```

- 返回归一化后的 title 和持久化事件 seq；失败 `session/title-invalid`。
- 改名会写 `session/title` 事件（真实日志里也有自动标题事件，来源 `source.kind: 'fallback'|'provider'`）；**侧边栏刷新后**以投影 `title` 为准（实测 projection values 里有 `title`）。
- 自动标题：引擎默认用首条 prompt 生成（`session/title-llm-request` 事件 + `session/title`）；App 也可以自己用首条消息截断做本地标题，但以引擎为准更一致。

### 4.3 「删除」：官方只有「归档」，没有 delete

- **没有** `session/delete` 这类 RPC；持久化后端也明确不删文件：「**不删除会话文件**——日志在 `root` 下累积，直到外部移除；seam 无删除接口」（`dsh-session-persistence-jsonl/README.zh.md:167`）。
- 官方 UI 的「删除会话」= **归档**：`workspace/archiveSession` / `workspace/unarchiveSession`（`dsh-api-workspace-controller/lib/types/types.d.ts:111-129`）：

```json
{"args":{"request":{"sessionId":"session-…","stopActivity":true}}}
→ {"result":{"ok":true,"value":{"archivedSessionIds":["session-…", …]}}}
```

- 语义：**归档是注册表全局的会话 id 集合**；「运行中的回合」会拒绝归档（`workspace/session-active`），除非传 `stopActivity:true`（先停 turn/subagent/job/schedule，再落归档，响应不等停止完成）。
- 归档后的会话：**不在**官方侧边栏列表里；`session/list` 本身**不过滤归档**（源码 `src/list.ts:145-168` 没读 archived 集合），需要客户端用 `workspace/follow` 流的 `archivedSessionIds` 过滤。App 若不想接 WS：本地维护归档集合 + 每次启动调一次（但 `workspace/follow` 是唯一读取接口，没有 unary list…）→ 简化方案：**App 自己存归档 id 列表**，只把归档动作发给引擎；或接 WS `workspace/follow` 一次拿 baseline。
- 真正删盘（高级、危险）：引擎停止时删 `$DSH_HOME/sessions/--<cwd>--/<session-id>/` 与相关附件；运行中删会与单写者/日志追加冲突，**不建议在 Batch 1 做**，最多做「归档即隐藏」。
- 建议产品语义：长按会话 →「改名 / 归档（从列表消失）/ 删除本地副本（可选，需确认）」；归档可恢复（unarchive）。

### 4.4 分叉：`session/fork`（Batch 2.5）

**接口**（`types.d.ts:301-312`）：

```json
{"args":{"request":{"sessionId":"session-…","atSeq":123,"allowMigration":true}}}
→ {"result":{"ok":true,"value":{"sessionId":"session-新id"}}}
```

- `atSeq`：**含端点的源事件 seq**；省略 = 最近一个已完成轮次及其独立尾部（「在下一轮次或排队输入之前停止」）。「长按某条消息 → 从此分叉」就用该消息事件的 seq。
- 返回新会话 id；不会自动打开，App 之后切到新会话即可（新会话的 header `parentSession` 记父、prefix 标记 `isSeeded`）。
- 失败：源历史需要迁移且 `allowMigration:false` → `session/migration-required`；其他 → `session/fork-unavailable`。
- 注意：fork 出的会话**继承前缀事件**（含工具结果），但「fork 出的会话从父会话继承的事件不会产生卡片」（action-cards README），工具卡照常显示。

### 4.5 搜索：`session/search`（侧边栏搜索用）

- `SessionSearchRequest {query}` → `{items:[{sessionId, snippet}], hasMore}`；上限 20 条、snippet 240 码点（`types.d.ts:152-160`）。
- 只搜消息内容（`user/message`/`assistant/message`），冷会话也可以（不激活 Agent）。
- 实测未做（只读探测没调）；接口存在、类型完整。

### 4.6 状态/队列：`session/state` 与 `updateQueue`

- `session/state`（`types.d.ts:586-601`）实测返回：

```json
{"result":{"ok":true,"value":{"cursor":20,"active":false,"running":false,"queue":null,"pendingInput":[]}}}
```

  `queue` 是待处理 inbox 项（`placement: queued|steering|context`），`pendingInput` 是待批准的 approval/question。
- `session/updateQueue`：`{sessionId, itemId, action}`，action = `{kind:'edit', content:TextBlock[]}` / `{kind:'remove'}` / `{kind:'steer'}`（`types.d.ts:127-136,339-348`）。用于「队列里的消息可改/可撤」——Batch 1 不做也行。
- 停止按钮/「她正在回」状态：用 `session/state.running` 或 WS `api-session/status` 推送。

### 4.7 会话管理坑

| 坑 | 事实 | 应对 |
|---|---|---|
| `session/list` 不含归档信息 | list 源码不过滤 archived（§4.3） | 本地归档集合 / 接 `workspace/follow` |
| `session/create` 的 id 可能变 | 指定 sessionId 已被占用/非空白时会另给新 id（`SessionCreateValue` 注释：「may differ from the requested sessionId`） | 用返回值覆盖本地 id（现有代码已做：`EngineClient.createSession` 返回实际 id） |
| 删除=不可逆 | 无 delete API、日志不删（persistence README） | 产品文案写「归档」，不写「删除」，或做二次确认+本地副本删除 |
| rename 后侧边栏不刷新 | 需要重新拉 `session/list` 或监听 `api-session/activity` | rename 成功后就地更新本地列表 |
| fork 的 atSeq 含义 | 含端点 seq；不是消息序号 | 用消息事件自己的 `seq` |

---

## 5. 工具卡数据（Batch 1.1 / 2.x）

### 5.1 关键结论：卡片数据**全在原始事件里**，引擎不下发「卡片 JSON」

- `dsh-tools` 的 Host 侧有一套展示意图类型（`ToolCallView`/`ToolResultView`：generic/terminal/diff/search/read/web，`dsh-tools/lib/types/presentation.d.ts:13-367`），但那是 **Host 给 Web 前端用的渲染意图**。
- Web 客户端（`dsh-client-ui-tool/README.zh.md:58` 原文）：「结构化卡片直接从第一方原始 event 字段派生；Host `presentCall` 与 `presentResult` 值不会进入 Client。」
- **但结构化数据并不是没有**：工具声明的 `presentationMeta` 会作为 `tool/result.data.meta` 持久化并**原样透传**（`dsh-session` 的注释、session-controller README 都明说 meta 原样通过）。Web 端卡片就是「原始事件 + 这个 meta」重建的；App 同样能拿到，见 §5.2/§5.3。
- → **App 要自己实现一套「按工具名渲染卡片」的映射**，输入只有：`tool/call.data.{name,arguments}`、`tool/result.data.{message.content,isError,error,meta}`、`assistant/message.content[].tool-call`。

### 5.2 各工具的结果 meta / 卡片依据（0.2.2-rc.5 实际工具）

小满 preset 挂的工具（`xiaoman-profile/profiles/xiaoman/cordis.patch.yml`）：`tool-fs`、`tool-fs-search`、`tool-bash`、`tool-jobs`、`tool-web`（+ 压缩工具）。

| 工具 | 卡片依据（call） | 结果展示依据（result） |
|---|---|---|
| `bash` | `arguments.command`、`workdir`、`description` | `message.content[].text`（stdout/stderr）；退出码/信号：文本 + `meta`（若有）；运行中卡片需自己推断（无状态字段） |
| `read` | `arguments.file_path`、`offset/limit` | `meta = {path, offset, lines:[{number,text}], totalLines, lang?}`（`dsh-tool-fs/src/read.ts:124-136`）；无 meta 时回退 text |
| `write`/`edit` | `arguments.file_path/…` | `meta = {operation, path, diffs:[{path, oldText, newText}]}`（`write.ts:103-110`、`diff.ts:76-100`）；可渲染 diff 卡 |
| `read_image` | `arguments.file_path` | `message.content[]` 里 `{type:'image', attachment}` + `meta.{path}`（`read-image.ts:312`）；图片需再调 `session/attachment` |
| `grep`/`glob` | `arguments.pattern/path` | **结构化 meta 可用**：grep `{shape:'matches', files:[{path,matches:[{lineNumber,line}]}], truncated, total}`；glob `{shape:'paths', paths:[...], truncated, total}`（`dsh-tool-fs-search/src/presentation.ts` 的 `SearchMeta`；grep.ts:322、glob.ts:348 生成） |
| `web_search`/`web_fetch` | `arguments.query/url` | **结构化 meta 可用**：search `{sources:[{url,title?,snippet?,publishedAt?}], truncated, answer?}`；fetch `{url, statusCode, truncated}`（`dsh-tool-web/src/search.ts:186-192`、`fetch.ts:392-394` 生成） |
| `ask_user_question`（若挂） | `arguments.questions` | 结果 text（回答/取消）；`userQuestions` 投影另有结构化（`session/projections` 的 `userQuestions:{active,settled}`） |
| `job_*`（后台任务） | `arguments` | 文本 + 后续 job 输出；UI 可展示 job id |
| PTC `tool/ptc-dispatch` | 仅 PTC 预设 | 嵌套子调用树（§2.2 注） |

### 5.3 事件里的 meta 实例（真实 + 源码结构）

**工具 result 的 `meta` 形状速查**（全部来自各工具 `presentationMeta`，持久化在 `tool/result.data.meta`）：

```text
bash        : {cwd}（`dsh-tool-bash/src/index.ts:500`；仅终端卡标题目录，输出/退出码仍看文本）
read        : {path, offset, lines:[{number,text}], totalLines, lang?}
write/edit  : {operation, path, diffs:[{path, oldText, newText}]}
read_image  : {path} + content 里的 image block（attachment ref）
grep        : {shape:'matches', files:[{path, matches:[{lineNumber,line}]}], truncated, total}
glob        : {shape:'paths', paths:[...], truncated, total}
web_search  : {sources:[{url,title?,snippet?,publishedAt?}], truncated, answer?}
web_fetch   : {url, statusCode, truncated}
```

- `read_image` 的 tool/result（真实会话，服务器）：

```json
{"type":"tool/ptc-dispatch","seq":159,"data":{
  "rootCallId":"call_00_tLiDg…","parentCallId":"call_00_tLiDg…","subCallId":"call_00_tLiDg…:ptc:1",
  "name":"read_image","arguments":{"file_path":"/tmp/xm-before.png"},
  "isError":false,
  "content":[{"type":"text","text":"<path>…</path>\n<content>\nimage/png image, 1280x720 px, 20621 bytes\n</content>"},
             {"type":"image","attachment":{"attachmentId":"sha256:be8332…","mediaType":"image/png",
              "bytes":20621,"width":1280,"height":720,"name":"xm-before.png"}}],
  "meta":{"path":"/tmp/xm-before.png"}}}
```

- App 实现建议：**卡片模型只依赖「事件 + 自己按 name 的映射表」**；先做 4 张卡（bash/read/write·edit/grep·glob+通用），其余全部落到「通用卡」（名字 + 参数摘要 + 结果文本折叠），再按使用频率加专用卡。Web 端的「终端卡/搜索卡/Web 卡/Office 卡」是加分项，不是 Batch 1 必需。

### 5.4 action-cards（另一个功能，别混淆）

- `dsh-action-cards` 是「回答下方可选操作卡」：模型先加载 Skill 再调 `propose_action`，用户点按钮才执行。数据结构：会话投影 `actionCards` 的「`{ proposals, decisions }`」（`dsh-action-cards/README.zh.md:58`），操作走 `actionCards/act(sessionId, callId, verb, payload?)`。
- **小满 profile 未挂载该插件**（`cordis.patch.yml` 没有 action-cards），所以手机引擎里**没有这个能力**；Batch 3 若要「卡片式操作」需要另加插件（Host+Client 两端），不是 Batch 1 的工具卡。
- 另：Web 的 `dsh-client-ui-action-cards` 依赖一组实验包（`creation-recommendations` 等），手机上无 UI 支撑，接入成本高。

---

## 6. 语音（Batch 1.5）

### 6.1 DSH 自带语音能力：有实验 ASR，无 TTS，且 Android 不可用

- **ASR**：`dsh-experimental-speech-to-text` 定义 `ctx.speechToText` 服务；`dsh-experimental-api-speech-to-text` 暴露 `speech` Remote（`catalog()` / `transcribe()` / `prepare()` / `cancelPreparation()` / `configure()` / `follow()`）；本地 Provider 是 `dsh-experimental-speech-to-text-sensevoice`（SenseVoiceSmall ONNX + Silero VAD，CPU），语音输入 Bundle 默认**禁用**。
- 输入格式：**16 kHz 单声道 PCM16 WAV**，base64；`maxAudioBytes`/`maxDurationSeconds` 由部署配；「音频是临时数据，不成为 Session 事件或附件；只有用户之后的普通提交才记录识别文字」（api-speech README）。
- **限制（决定性）**：`...-sensevoice/README.zh.md:74` 原文「仅使用 CPU。原生包面向 macOS arm64/x64、Linux glibc arm64/x64 和 Windows x64；Windows ARM64 与 Linux musl 尚非已验证部署目标。INT8 权重约 239 MB…」→ **Android(Termux/bionic) 不在支持列表**，且模型 239MB，手机内置不现实。
- **TTS**：没有。「服务没有流式识别或语音合成方法」（`dsh-experimental-speech-to-text/README.zh.md:70`）；全库也没有 TTS 包。
- 结论：**Batch 1.5 不要接 DSH 的 speech**（模型下不动、原生 bindings 不支持 Android），走 AI Hub。

### 6.2 AI Hub ASR（推荐，已在 AIcode App 上跑通的那套）

**架构**（实测进程 + 源码）：

```text
手机 App --(16k mono 16bit WAV, Bearer)--> AI Hub POST /api/asr (0.0.0.0:8310)
   → AI Hub 校验权限(viewer+) + 4MB 上限 + WAV 魔数
   → 转发 http://127.0.0.1:8321/transcribe（只监听回环、无鉴权）
   → faster-whisper small/int8/CPU（中文）→ 文字
   → 返回 {"ok":true,"text":…,"language":"zh","duration_ms":N,"transcribe_ms":M,"model":"small"}
```

- 进程实测：`/srv/aicode/asr/venv/bin/python /srv/aihub/tools/asr/asr_server.py`；`curl 8321/health` → `{"ok": true, "model": "small", "loaded": true, "uptime_s": 21739}`。
- 源码：`/srv/aihub/tools/asr/asr_server.py`（端口/上限/格式校验）；`/srv/aihub/crates/hub/src/routes/asr.rs`（鉴权/转发/人话错误）；`/srv/aihub/tools/asr/README.md`（验收命令/取舍）。
- **上限**（`asr_server.py:29-31` + `routes/asr.rs` 常量）：`MAX_BODY = 4*1024*1024`（4MB）、`MAX_SECONDS = 60.0`、`MIN_SECONDS = 0.4`（另有 App 侧 <0.7s 拦截，见 README）；格式只收 `16kHz/单声道/16bit WAV`，其它 400 人话。
- **鉴权**：`/api/asr` 需要 Bearer（AI Hub 用户 token，角色 viewer 及以上），实测无 token/假 token 均 401：

```json
{"error":"未授权。下一步：请求带 Authorization: Bearer <令牌>，令牌在服务器的 secrets/hub.token",
 "hint":"token 无效或已停用，去控制台 USERS 页确认，或让管理员重新发一个"}
```

- **实测错误响应**（只读探测）：
  - 8321 空 body → `{"ok": false, "error": "没有收到音频数据"} [HTTP 400]`
  - 8321 非 WAV → `{"ok": false, "error": "这段音频读不出来（需要 16kHz 单声道 16bit 的 wav）"} [HTTP 400]`
  - 8310 无 token → 401（上面 JSON）
- **串行锁**：8321 一次只转一段，第二段等 40 秒拿不到锁 → 429（README「已知取舍」）。App 侧应做「正在识别…」禁重入 + 超时重试一次。
- **隐私**：音频只在内存中解码/转写，「不落盘、不进日志；日志只记时长/字数」（asr_server.py docstring + README）。

### 6.3 App 接入建议（Batch 1.5）

1. **录音**：`AudioRecord` 16kHz/mono/PCM16，手动拼 WAV 头（44 字节 RIFF/WAVE/fmt/data）；最长 60s，超时自动停并提示；最短 ~0.7s（服务端 0.4s）。
2. **上传**：`POST https://<AI Hub base>/api/asr`，`Authorization: Bearer <AI Hub token>`，`Content-Type: audio/wav`，body=WAV 字节；超时 60s（服务端转发上限也是 60s）。
3. **返回**：成功取 `text` 填输入框（可编辑，不自动发送——与 AIcode App 0.6.15 一致，见 `/srv/aihub/docs/PIPELINE.md:7`）；失败把 `error` 原样给人话提示（它已经是「原因+怎么办」）。
4. **token 从哪来**：AI Hub 用户 token（Batch 4.3 登录/配对时发放；服务端 secrets/hub.token 是管理员 token，不能写进 APK）。在配对完成前，语音入口应置灰/提示「先连服务器」。
5. **离线/断网**：直接提示「语音转写需要连服务器，先打字」；别静默失败（detail-check 降级要求）。

### 6.4 语音坑

| 坑 | 事实 | 应对 |
|---|---|---|
| 直连 8321 | 只监听 127.0.0.1，无鉴权（asr_server.py docstring：「只给本机 AI Hub 的 /api/asr 转发用（不对外、无鉴权）」） | 手机必须走 8310 |
| 格式不对 | 只收 16k/mono/16bit WAV | App 录音固定参数；转码在 App 端做 |
| 4MB/60s | 服务端和 App 两侧都拦 | 录音限 60s；WAV 头别重复 |
| 并发 429 | 第二段等 40s 拿不到锁 | UI 禁重入 + 提示稍后再试 |
| 早期想用 DSH speech | Android 不支持 + 239MB 模型 | 明确排除 |
| TTS 不存在 | DSH 无语音合成 | 产品上先不做「她说话」，或以后另接 TTS 服务 |

---
## 7. 双引擎同步（Batch 4.2）

> 目标：手机引擎（本地 3082）↔ 服务器引擎（3090/生产）之间同步「会话 / 记忆 / 日记」。本节先把存储格式和可用出口摸清，再给三套方案与取舍。

### 7.1 会话存储格式（真相源）

**磁盘布局**（`dsh-session-persistence-jsonl/README.zh.md:55-70` 原文 + 本机实测）：

```text
<root>/                                 # 服务器 ~/.dsh/sessions；手机 files/home/.dsh/sessions
  --<normalized-cwd>--/                 # 可读的「项目目录」，按 cwd 归一化（无 cwd 时 _no-cwd）
    <encoded-session-id>/               # 会话自有目录（id 单射转义成安全路径段）
      session.v4.jsonl.zstd             # 当前格式 v4：Zstd 帧，行 = 事件 JSON
      session.lock                      # 写租约（flock；Android 上被 App 桩成「永远拿到」）
```

实测真例子（服务器）：

```text
/home/server/.dsh/sessions/--home-server-.dsh-xiaoman--/session-0ca4b965-b482-43e4-895d-1854bc20adce/
  session.lock (0 字节)
  session.v4.jsonl.zstd (13080 字节)
```

**文件结构**：
- 第一行是会话 header（未压缩逻辑 JSON，但物理上在第一个 zstd 帧里）：

```json
{"type":"session","version":4,"id":"session-0ca4b965-…","createdAt":1796317913557,
 "cwd":"/home/server/.dsh/xiaoman","isSeeded":false,"delegationDepth":0}
```

- 之后每行一个事件（§2.2 的 type/data），带 `seq`（连续）与 `time`。
- 物理编码：**独立 Zstandard 帧的拼接**——一个带校验和的 header 帧，之后每个 append 批次一个带校验和帧（persistence README「物理编码」节）；**不是**单个 zstd 流，外部工具要按帧扫描（zstdcat 能直接解多帧，本报告实测都用 zstdcat）。
- **追加写 + fsync**：已提交事件绝不重写；崩溃只可能撕裂最后一帧（读取方会截掉/恢复，见 README「持久性与崩溃语义」）。
- **每会话一个活动写入方**：内核锁 `session.lock` 上的非阻塞 flock 排除其他进程（README 限制节原文）；**但 App 把 Android 的 flock 桩成立即成功**（`EnginePatches.kt` FLOCK_STUB），所以**手机引擎没有内核级互斥，只有单进程约定**——从外部按文件同步时绝不能一边写一边拷。
- **不删除**：日志在 root 下累积（README:167）；附件也「永远不会被删除」（attachment README）。

### 7.2 记忆/日记结构（可安全同步的部分）

**位置**：`$DSH_HOME/xiaoman/`（手机：`files/home/.dsh/xiaoman/`；服务器：`/home/server/.dsh/xiaoman/`）：

```text
xiaoman/
  persona.md                 # 人格提示词（只在缺失时铺种子，不覆盖她写的）
  memory/MEMORY.md           # 记忆（事实）
  memory/diary/YYYY-MM-DD.md # 日记（感受，一天最多一篇）
  memory/README.md           # 结构说明
```

**怎么进系统提示**：`profiles/xiaoman/cordis.patch.yml` 的 `system-prompt.personaSuffix` 用 `!!js` 在**引擎启动时**读 `MEMORY.md` + `diary` 目录里文件名最新的一篇，拼进系统提示「你现在记得的他」一节（profile README 原文：「persona/memory 是引擎启动时读入；长驻引擎里改记忆要重启引擎才进系统提示」；memory README 原文：「改记忆文件后，长驻引擎要重启才会在系统提示里刷新；但小满也会在会话开始/用户提到过去时用 read 工具主动读文件」）。

**结论**：
- 记忆/日记是**普通 markdown 文件**，适合「手机↔服务器」文件级同步（改动小、无并发写风险低）。
- 但**改了不会热生效**（Batch 4.5 的核心问题）；可用手段：①同步后重启本地引擎（代价：几秒不可用，token 变化，App 需重连）②App 在 prompt 里附加「记忆更新摘要」作为 user 消息（模型可见，但污染上下文）③改 profile 注入方式（把读文件做成每次渲染时求值——需要引擎插件支持，不是改配置能解决）。
- 记忆写入只能由小满自己（对话里的 write/edit 工具）完成——App 端不要直接改 MEMORY.md，否则与她的写入冲突（memory README「App 端怎么读」：只读展示即可；写入只由小满自己完成）。

### 7.3 附件存储

- 根：`$DSH_HOME/attachments/v1`（`dsh-attachment-local/src/index.ts:180` `join(dshHome,'attachments','v1')`），服务器实测 **1.1GB**（`du -sh ~/.dsh/attachments` = 1.1G）。
- 对象按 sha256 内容寻址（`attachmentId = sha256:<64hex>`，路径 `objects/<前2位>/<hash>`，`store.ts` 逻辑）；图片索引/变体缓存另有 `dshCachePath(...,'attachments')`。
- 跨设备同步会话时：**不带附件 = 历史图片打不开**（`session/attachment` 会报 invalid）；全量附件 = 1.1GB 不现实。→ 同步只保留最近/重要的附件，或只同步「文本会话」并把图片降级成占位。

### 7.4 现成出口：导出 ZIP / Markdown（不用自己解析 zstd）

**路由**（`dsh-session-log-export/src/routes.ts:8,14`）：

| 路由 | 用途 | 参数 |
|---|---|---|
| `GET /api/session.export` | 下载会话 ZIP（鉴权 cookie） | `sessionId`, `includeDescendants=true` |
| `GET /api/session.markdown` | 会话导出为 Markdown 文本 | `sessionId` |

- ZIP 内容（README 原文）：「每份逻辑日志在归档中使用当前 generation 的规范文件名（v0 为 `session.jsonl`，其他版本为 `session.vN.jsonl`）… 图片使用 `media/<attachmentId>.<ext>`，通用文件使用 `files/<digest-prefix>/<digest>/<name>`… 若某个引用无法读取…该条目会被略过并记进 `attachments-missing.txt`」（`README.zh.md:81-83`）。
- 即：**ZIP 里是解压后的 JSONL（可直接读）+ 附件字节**，这是「会话搬去另一台引擎」最完整的官方产物。
- 局限：**DSH 没有「导入会话」API**（`dsh-deepseek-chat-import` 是导 DeepSeek 网页聊天，不是 DSH 会话）；把 ZIP 放到另一台引擎的 sessions 目录并手工拼 header/文件名属于「非官方操作」，且 header 里 cwd 是旧设备的绝对路径、事件里的 cwd/路径也会对不上。
- Markdown 导出适合「看/存档/发给用户」，不适合还原。
- App 里接这个小功能很便宜（Batch 2.3 的 `/export` 斜杠命令）：带 cookie 直接 GET，把响应存到 App 私有目录并分享。

### 7.5 三套同步方案（给 lead 选）

| 方案 | 做法 | 能同步什么 | 代价/风险 | 适用 |
|---|---|---|---|---|
| **A. 记忆/日记文件同步（推荐先做）** | App 或服务器定期把 `xiaoman/memory/**` 双向同步（同文件 mtime/内容比对；冲突以「她写的为准」+ 冲突副本）。传输可用 AI Hub 的文件通道或新加一个小 API（服务器到手机方向：AI Hub 已有 push/任务通道；手机到服务器：手机主动上传）。 | 记忆、日记、persona | 小、可逆（有文件级备份）；**不解决会话同步**；需要服务器/手机都常在线；记忆生效要重启 | Batch 4.2 第一步；风险最低 |
| **B. 会话导出/归档同步（单向、冷数据）** | 手机 App 调本地引擎 `/api/session.export` 拿 ZIP → 上传服务器存档（或反向：服务器导出 → 手机下载 → 解到本地 sessions 目录，**引擎需停止**）。 | 整段会话 + 附件 | 中；反向导入是非官方操作（cwd/路径/格式版本要对）；不能实时 | 「换手机/备份/迁移」场景 |
| **C. 双引擎在线（手机 App 同时连本地 + 服务器两套 RPC）** | 手机 App 保留本地引擎为主；把服务器引擎当「远端大脑」：直接调服务器 3090/3080 的 HTTP API（token 认证）读会话/收消息，或反过来服务器调手机（不可行，手机引擎只监听回环）。 | 服务器侧会话可读/可发 | 大：两套 token/两条 WS；消息/人格/记忆会分裂；会话 id 不互通 | 不建议 Batch 4 做，除非产品明确「服务器是主脑」 |

**建议**：
- Batch 4.2 先做 **A**（记忆/日记同步 + 手动「导入/导出」按钮），把「会话同步」降级为「导出/备份」；
- 真正双向会话同步的前提是先定「谁是主脑」——如果手机是主脑，服务器只做备份/展示；如果服务器是主脑，手机就不该跑本地引擎。**别让两个引擎同时写同一份人格/记忆**（会互相覆盖）。
- 无论哪套方案，**同步前必须等会话空闲**（`session/state.running=false`），且手机侧要先停引擎/或调「冷导出」（ZIP 导出对活动会话会先 flush，见 README:81）。

### 7.6 同步坑

| 坑 | 事实 | 应对 |
|---|---|---|
| 拷运行中的 jsonl.zstd | 单写者 + 追加 fsync + Android flock 被桩掉 | 只同步空闲会话；最好用官方 ZIP 导出 |
| header.cwd 是绝对路径 | 手机 `/data/data/com.xiaoman.app/files/home/.dsh/…` vs 服务器 `/home/server/…` | 跨设备导入会改变工作区归属；需要重写 header（非官方）或接受「归档到新工作区」 |
| 附件不跟着走 | 引用 hash 不在对端 → 图片打不开 | 同步附件或降级占位；`attachments-missing.txt` 记录缺失 |
| 格式版本 | 当前 v4；升级引擎会迁移 | 两端引擎版本必须一致（本文档对象 = 0.2.2-rc.5） |
| 记忆冲突 | 两端都可能改 MEMORY.md | 冲突以内容为主、保存双方副本；或规定只有手机写 |
| 记忆生效 | 引擎启动时读取（§7.2） | 同步后重启引擎，或 App 层注入 |

---

## 8. 用量 / 统计（Batch 4.4）

### 8.1 先澄清：没有 `llm_usage`、没有 `session/status` RPC

- 全库 grep `llm_usage` 无结果；`session/status` 只是服务端 Cordis 事件名 `api-session/status(sessionId, running)`（`dsh-api-session-controller/src/index.ts:238` `ctx.emit('api-session/status', agent.id, status === 'running')`），通过 `$events` 推送（§1.4），不是可调用的 RPC。
- 统计数据分三层：
  1. **逐次模型调用**：`assistant/message.data.usage`（§2.3）；
  2. **全会话累计**：`session/projections` 的 `tokenUsage` / `sessionStats`；
  3. **上下文压力**：`contextPressure` / `contextBreakdown`。

### 8.2 `session/projections` 实测（一次拿全，Batch 4.4 主数据源）

**请求**（`types.d.ts:404-414`）：

```json
{"type":"client-request","rpcId":"p3","method":"session/projections",
 "payload":{"args":{"request":{"sessionId":"session-0ca4b965-…"}}}}
```

**实测响应**（只读，服务器 3090；已格式化）：

```json
{"result":{"ok":true,"value":{
  "kind":"sequenced","asOfSeq":20,
  "values":{
    "sessionStats":{"turns":1,"steps":1,"llmMs":1590,"toolMs":0,"ttftMs":650,"ttftSteps":1,"decodeMs":940,"decodeTokens":158},
    "turnOutline":[{"turn":1,"seq":4,"prompt":"你是谁？","response":"我是小满，就住在你手机里的那个。……"}],
    "tokenUsage":{"uncachedInputTokens":3523,"outputTokens":158,"cacheReadTokens":1536,"cacheWriteTokens":0},
    "contextPressure":{"pressureTokens":5059,"projectedTokens":5199,"contextWindow":1048576},
    "contextBreakdown":{"systemTokens":1202,"toolsTokens":2169,"messageTokens":346},
    "title":"身份询问",
    "modelSelection":{"lastUsed":{"provider":"deepseek-account","model":"deepseek-flash","reasoningEffort":"max"},
                      "next":{"provider":"deepseek-account","model":"deepseek-flash","reasoningEffort":"max"}},
    "permissions":{"currentValue":"danger-full-access"},
    "inbox":{"next-turn":[],"next-step":[]},
    "userQuestions":{"active":[],"settled":[]},
    "plan":{"active":false,"pending":false},"todos":null,"goal":null,
    "workingDirectory":"/home/server/.dsh/xiaoman",
    "conversationContinuation":null,
    "sessionListMetadata":{"blank":false,"lastPromptAt":1796317913779},
    "imageLimits":{"maxImageBytes":52428800,"maxImagesPerMessage":20,"maxMessageImageBytes":209715200,
                   "maxImagePixels":64000000,"maxImageDimension":65535,
                   "mediaTypes":["image/png","image/jpeg","image/webp","image/gif"]}
  }
}}}
```

- 投影键由插件注册：`tokenUsage`/`contextPressure`（`dsh-token-meter/src/usage-projection.ts:112,168`）、`contextBreakdown`（`breakdown-projection.ts:145`）、`sessionStats`（`dsh-session-stats/src/projection.ts:108`）、`imageLimits`/`sessionListMetadata`（session-controller）等。
- `session/projections` 对「不存在」返回 `null`；需要迁移时返回 `kind:'migration-required'`（无 `asOfSeq`）——App 要判这几种。
- 冷会话也能读（不激活 Agent）：这是 Batch 4.4「会话信息面板/用量」最省事的数据源。

### 8.3 字段语义（别用错）

| 字段 | 含义 | 用法 |
|---|---|---|
| `tokenUsage.uncachedInputTokens` | **未命中缓存的输入**（disjoint 计数；不是 prompt 总量） | 计费口径展示 |
| `tokenUsage.cacheReadTokens/cacheWriteTokens` | 缓存读/写 | 展示「缓存命中」比例 |
| `tokenUsage.outputTokens` | 输出 token 累计 | 展示 |
| `contextPressure.pressureTokens` | 提供方报告的**最新提示词规模** | **上下文占用**（分子） |
| `contextPressure.projectedTokens` | 下一个请求预计的提示词 token（启发式） | 「预计」显示 |
| `contextPressure.contextWindow` | 路由容量（deepseek-flash = **1048576**） | 分母 |
| `contextBreakdown.*` | 启发式构成（system/tools/message） | 近似构成条，**不是计费** |
| `sessionStats` | turns/steps/llmMs/toolMs/ttftMs/ttftSteps/decodeMs/decodeTokens（全日志口径，压缩/分页不影响） | 「用了多久/多少轮」 |
| `turnOutline` | 每轮 `{turn, seq, prompt, response}` | 会话大纲/跳转（对话页目录） |
| `assistant/message.usage` | 单次调用 | 每轮小字「本回合 3.5k tok」 |

- TokenUsage 语义原文（`dsh-llm/lib/types/types.d.ts:160-181`）：「Counts are DISJOINT: `inputTokens` is uncached input only; cached input is reported separately…（billed input = sum of the three）」。**不要**把 `inputTokens` 当 prompt 大小；prompt 大小用 `contextPressure.pressureTokens`。
- `tokenUsage` 投影字段名与单次 usage 不同（`uncachedInputTokens` vs `inputTokens`），别混。
- 数字口径注意：`sessionStats` 是「日志口径不是 surface 口径」——被压缩掉的历史也算；「被取消的步计数但不计时」（session-stats README 限制节）。

### 8.4 建议（Batch 4.4 实现）

1. **会话信息面板**：进入会话时调一次 `session/projections`，展示：标题、模型（`modelSelection.next`）、上下文占用条（`pressureTokens/contextWindow`）、累计 token（`tokenUsage`）、耗时（`sessionStats`）、轮数（`sessionStats.turns`）。
2. **实时刷新**：发完一回合后重新拉 projections（或从 `assistant/message.usage` 累加本地缓存 + projection 对齐）。
3. **列表页**：直接用 `session/list` 行里的 `projections.values`（已在实测里带 tokenUsage/title），避免 N+1。
4. **成本估算**：token 乘单价（模型价格另查，不在引擎内）；别在 UI 承诺精确费用。
5. 若要做「上下文快满了」提示：`pressureTokens / contextWindow > 0.8` 时提示「开新会话/压缩」，与引擎压缩策略（compaction）解耦。

---
## 9. Batch 1-4 接入建议表（给实现 agent 的施工单）

> 签名里的 `args` 全部是 HTTP/WS 的 `payload.args`；「引擎改动」列写「无」= 只改 App 侧。

### Batch 1（P0 对话体验）

| # | 功能 | 接口 | 要点 | 引擎改动 | 风险/前置 |
|---|---|---|---|---|---|
| 1.1 | 工具调用展示 | `session/events`（现有轮询）解析 `tool/call`/`tool/result`；卡片数据见 §5 | 事件按 `turn/step/seq` 排序；`arguments` 先 JSON.parse；按 `callId` 配对；未知工具走通用卡；折叠展开用 Compose `AnimatedVisibility` | 无 | 低。先做通用卡即可验收「bash 卡片可见可折叠」 |
| 1.2 | 中断/取消 | `session/cancel` | 停止按钮 = `running` 时显示；调完等 `turn/end.aborted`；`session/not-found` 视为已结束；不丢队列 | 无 | 低。注意「aborted 不是错误」 |
| 1.3 | 会话重命名/删除 | `session/rename`；「删除」= `workspace/archiveSession`（+`unarchiveSession`）；列表 `session/list` | 归档后本地隐藏 + 可恢复；无删除 API；归档运行中要 `stopActivity:true` | 无 | 中。归档集合要本地/WS 维护；产品文案别写「永久删除」 |
| 1.4 | 图片输入 | `session/prompt` 内联 image base64；历史图 `session/attachment` | **先补 sharp 资产（§3.6）**；App 先压缩到 ≤2MB/张；模型限 deepseek-flash；错误码映射人话 | **有（资产）**：P0-2 补 `@img/sharp-wasm32` 或等 Android 原生包 | 高。没 sharp 一定失败，先做前置 |
| 1.5 | 语音输入 | AI Hub `POST /api/asr`（8310，Bearer） | 录音 16k/mono/16bit WAV ≤60s；填文字不自动发送；失败人话；token 来自登录/配对 | 无（AI Hub 已有） | 中。依赖网络 + AI Hub token（4.3） |

### Batch 2（P1 体验）

| # | 功能 | 接口 | 要点 | 风险 |
|---|---|---|---|---|
| 2.1 | 思考过程 | (A) `assistant/message.content[].reasoning`；（B）WS `session/follow` + `assistantStream:true` | 先 A 后 B；A 只能完成后显示；B 要 WS 客户端 + 重连 | 中。B 是新协议层，建议单独排期 |
| 2.2 | @ 引用 | `fileReferences/list`（`{agentId: sessionId, query}`）+ prompt 文本 | 候选来自引擎工作区；App 做选择器；最终只是把路径/文本塞进 prompt | 低-中。接口类型见 §5 附注 |
| 2.3 | 斜杠命令 | `commands/list`（`{agentId}`）→ `commands/execute`（`{agentId, line, submittedAttachments:[]}`）；内置名见 `dsh-commands/lib/types/builtin.d.ts`（goal/plan/feedback/compact/permission/export + 中文别名） | 菜单动态拉取，别硬编码；`/export` 可配合 `GET /api/session.export` 直接下载 | 低。注意命令能力取决于 profile 挂载（小满 profile 至少 compact） |
| 2.4 | 消息反馈 | `messageFeedback/list`/`messageFeedback/put`（`{sessionId,messageId,rating,note?,category?,ifVersion:null|version}`） | 目标 `messageId` = `assistant/message.message.id`；反馈是日志事件、**不进模型上下文**（README）；「写记忆」要 App 另做（别混） | 低-中 |
| 2.5 | 会话分叉 | `session/fork`（`{sessionId, atSeq?}`） | 长按消息取其 `seq` 传 `atSeq`；返回新 sessionId 后切过去 | 低。fork 继承前缀，工具卡正常 |
| 2.6 | 工作区文件浏览 | 引擎工具层有 fs；App 可直接浏览 App 私有目录（DSH_HOME/engine/home） | 若要看「她眼里的工作区」用引擎侧路径；不建议第一版做编辑 | 中。范围/权限要界定（App 私有目录 vs 服务器） |
| 2.7 | 通知/提醒 | WS `$events` 监听 `api-session/status`（running=false）→ 本地通知；或轮询 `session/state` | 前台服务 + 通知渠道；权限（POST_NOTIFICATIONS）；离线不打扰 | 中。Doze 下 WS 可能断（需前台服务） |

### Batch 3（P2 高级，按需）

| 能力 | 包/接口（0.2.2-rc.5） | 备注 |
|---|---|---|
| 技能 | `skills/list`（`{sessionId}` → `{skills:[{name,description,whenToUse?,modelInvocable,path?}]}`） | 小满 profile 未挂 skill 插件的话列表为空（需确认 profile） |
| 子代理/代理团队 | `dsh-subagent`、`dsh-agent-team`（工具层，模型调用） | UI 可解析工具卡展示；独立接入成本高 |
| 目标/计划 | `session/projections` 的 `goal`/`plan`/`todos` + `update_goal` 类工具 | 投影已在实测响应里（goal:null/plan:false），做 UI 只读展示便宜 |
| 定时任务 | `dsh-schedule` + `schedule/changed` 推送 | 需要 profile 挂载；手机上后台调度受系统限制 |
| 插件市场/MCP | `dsh-plugin-market`、`dsh-mcp-manager`（Web UI 为主） | 手机 App 内置引擎一般不需要；MCP 可在 profile 配 |
| 终端 | `terminal/list/create/attach/watch/rename/close`（`dsh-api-terminal-controller`） | 真实 PTY 的 Web 侧能力；App 端如要做，走 WS 流 |
| 浏览器自动化 | `dsh-cua`/`dsh-computer-use`（工具层） | 手机端无 Chrome/Playwright 环境，**不建议在手机引擎做** |

### Batch 4（小满独有）

| # | 功能 | 依据/接口 | 建议 |
|---|---|---|---|
| 4.1 | 主动说话 | `$events` 的 `api-session/status` + 本地定时器 + 本地通知；DSH 无推送服务 | App 前台服务里做「空闲后允许她说话」；别依赖引擎主动发消息（引擎不会） |
| 4.2 | 双引擎同步 | §7（会话 jsonl.zstd/导出 ZIP/记忆 md） | 先做记忆文件同步（A 方案），会话做导出/备份；别双写 |
| 4.3 | 登录页/配对 | AI Hub 用户 token（`/api/asr` 等）；服务器引擎 token/网关配对沿用现有 AIcode 模式 | 需产品定「配对码」形态（AI Hub 侧已有 users/token 体系） |
| 4.4 | 用量/统计 | `session/projections`（§8） | 一次 RPC 拿全；列表页用行内 projections |
| 4.5 | 记忆热刷新 | §7.2：引擎启动时读文件 | 方案：同步后重启引擎重铺（快）；或 App 在 prompt 注入「刚更新的记忆」；不要直接改文件不重启就指望生效 |

---

## 10. 坑清单（按严重度排序，实现前先看）

### P0（不做会直接失败/踩雷）

1. **图片功能当前不可用**：sharp 缺平台二进制/wasm（§3.6）。修法：P0-2 资产补 `@img/sharp-wasm32`；否则 1.4 无法验收。检查点：真机发图后看 `engine.log` 是否有 sharp/AttachmentError。
2. **8321 不能直连**：只监听回环、无鉴权；手机必须走 8310 `/api/asr` + Bearer（§6.2）。检查点：手机 ping/curl 8321 必然不通。
3. **没有删除会话 API**：只有归档；日志文件不删（§4.3）。产品文案/验收标准按「归档」改。
4. **取消要求 live**：冷会话 `session/cancel` 返回 `session/not-found`（§2.6）；停止按钮只在 `running` 时显示。
5. **思考流不是 REST**：只有 WS `session/follow` 有实时 `reasoning-delta`；「拉 events 等流式」做不到（§2.5）。
6. **deepseek-v4-pro 不能看图**：只有 deepseek-flash 声明 image（§3.4）；模型切 pro 时发图会 `MODEL_DOES_NOT_SUPPORT_IMAGES`。

### P1（体验/一致性）

7. **事件分页按消息预算**：`maxMessages` 不是事件条数；「加载更早」用 `beforeSeq`+`cursor`（§2.1）。
8. **「aborted」不是错误**：现有 `fetchEvents` 只在 `turn/end.reason.kind=='error'` 时报错，用户点停止后界面可能一直转圈（§2.6）。
9. **assistant/message 可能只有 reasoning**：UI 要能显示「她想了没说话」+ 重试（§2.8）。
10. **tool/result.meta 是工具私有结构**：未知就原样折叠，别写死 schema（§5.2）。
11. **token 计数 disjoint**：别把 `inputTokens`+`cacheReadTokens` 当 prompt 大小（§8.3）。
12. **归档不在 session/list 里体现**：需要自己维护/WS（§4.3）。
13. **图片 base64 会让 body 变大**：压缩后再传 + 超时加到 60s+（§3.1）。
14. **会话文件不能与运行中的引擎并发拷**：单写者 + flock 被桩；同步前确认 idle（§7.1）。
15. **记忆改了不生效**：引擎启动时才读（§7.2）。

### P2（细节）

16. **Cookie 绑定 authority**：端口/主机变了要重换（§1.2）；引擎重启 token 变化（已有 401 处理）。
17. **WS 心跳**：OkHttp 自动回 Pong，但断线要重连 + 重新换 Cookie（§1.3）。
18. **session/create 的 id 可能不是你要的**：用返回值（§4.7）。
19. **`session/list` 的 projections 是 cached hints 可能缺键**：UI 兜底（§4.1）。
20. **action-cards 是另一个功能且未挂载**：别把「工具卡」和「操作卡」混为一谈（§5.4）。
21. **DSH speech 在 Android 不可用**：别再花时间试 SenseVoice（§6.1）。
22. **AI Hub ASR 是串行**：并发会 429，UI 禁重入（§6.2）。

---

## 11. 未验证项（诚实清单）

| 项 | 状态 | 说明 |
|---|---|---|
| 手机真机发图 | **未验证** | 因 sharp 缺口，静态分析判断必失败；真机需先补资产再验 |
| deepseek-flash 实际读图效果 | **未验证** | 模型目录声明 image，但本次没有真实发图给模型；需真机 + API key 验 |
| `session/follow` 的实时 `assistant-stream` 帧 | 部分验证 | 实测 WS 可连、能收 `snapshot`；**没有触发真实回合**（会写会话，未做），chunk 形状来自类型定义 |
| `session/cancel` 实际调用 | 未实测 | 行为来自源码/README；在产线引擎上未真点「停止」 |
| `workspace/archiveSession` 实际调用 | 未实测 | 类型/README 完整；未在产线改归档状态 |
| `session/export` ZIP 实际下载 | 未实测 | 路由/内容来自 README 与源码；未在产线调用 |
| AI Hub `/api/asr` 成功转写 | 未实测 | 本机只测了 health/错误分支（无 token、错误格式）；AIcode App 0.6.15 已端到端验证过（PIPELINE.md:7），但小满 App 未接 |
| 手机引擎逐项接口可用性 | 部分验证 | 包齐全（§0/附录 B）；但「手机上是否所有插件都成功挂载」实测只在服务器引擎做，手机侧只解包比对 |
| `session/search`/`skills/list`/`commands/list` 实际返回 | 未实测 | 类型完整，未在产线调用 |
| 同步/导出后的跨设备会话可用性 | 未验证 | 未做导入实验 |

---

## 12. 交付报告（四段）

### 12.1 改了什么（产出物）

- 新增本文件：`docs/research/2026-12-04-dsh-capabilities.md`（本报告）。
- **未改任何代码**：未碰 `app/src/`、未改引擎资产/profile、未重启任何服务、未改服务器配置。
- 只读探测过程中没有留下会话/文件：`session/*` watch 是只读；WS 只开了 follow 快照后 close；临时脚本全部放 /tmp 并删除（附录 A 命令可复核）。

### 12.2 怎么验证（证据）

- **源码/文档原文**：本报告每节带 `包路径/文件:行号`；核心引用：`dsh-session/lib/types/types.d.ts:261-441`（事件表）、`...:170-214`（turn 结束原因）、`dsh-llm/lib/types/types.d.ts:160-181`（usage 语义）、`dsh-api-session-controller/lib/types/types.d.ts`（RPC 请求/响应类型）、`dsh-attachment/lib/types/types.d.ts:7-118`（附件引用/限额）、`dsh-llm-deepseek/src/models.ts:8-22`（vision 声明）、`dsh-session-persistence-jsonl/README.zh.md:55-70,167-168`（存储/锁/不删）、`dsh-experimental-speech-to-text-sensevoice/README.zh.md:74`（平台限制）、`/srv/aihub/tools/asr/README.md` 与 `asr_server.py:29-31`（AI Hub ASR）。
- **真实会话日志**：服务器 `~/.dsh/sessions/--home-server-.dsh-xiaoman--/session-0ca4…/session.v4.jsonl.zstd`（assistant/message 含 reasoning+text+usage+stream）、`--tmp-aihub-probe-3090-ws--/session-e624…`（tool/call+tool/result+aborted）。
- **实测命令与输出**（可复现，需本机 3090 token）：
  - `GET /?token=` → 303 + `set-cookie: dsh-auth-…`（§1.2）；
  - `POST /api/session/list` → `{"type":"server-response",…,"items":[…]}`（含 projections 实测片段）；
  - `POST /api/session/events` → `{"cursor":20,"records":[…]}`；
  - `POST /api/session/projections` → 完整统计 JSON（§8.2）；
  - `POST /api/session/state` → `{"cursor":20,"active":false,"running":false,"queue":null}`；
  - `ws /api/remote.mux` + `session/follow` → `{"type":"snapshot",…,"assistantStream":{"revision":0}}`；
  - `curl 8321/health`、`8321 /transcribe 错误 body`、`8310 /api/asr 无 token → 401 人话`（§6.2）。
- **手机引擎资产核对**：`tar tzf assets/engine.bin` 统计 336 个 `@deepseek-ai` 包；`@img` 下仅 `colour`（§3.6/附录 B）。

### 12.3 遗留

- 真机验证（图片、ASR、WS 流、cancel、archive、export）需要实现 agent 在手机上做；本报告只能给接口与预期。
- 手机引擎未逐插件冒烟（只做资产完整性比对）；若某个插件在 Android 挂载失败，需看 `engine.log`。
- `/srv/dsh-engine`（服务器重魔改源码树）与 npm 0.2.2-rc.5 的差异未逐包比对，仅按版本号对齐；手机引擎升级时需重跑本文档的接口核对。
- 双引擎同步的具体协议（谁主谁从、传输通道、冲突策略）需要 lead/用户拍板，本报告只给方案与代价。

### 12.4 风险

- **图片功能存在「验收即失败」风险**：必须先补 sharp 资产；这是 Batch 1 唯一硬前置。
- **WS 流是新增协议层**：OkHttp WebSocket + cookie 重换 + 断线重连，估算 1-2 天，不要塞进 Batch 1 的关键路径（思考流可先做 A 方案）。
- **归档 vs 删除的产品语义**若不在 UI 文案/验收标准里说清，测试会判「删除后列表还在 = bug」。
- **双引擎双写**（记忆/会话）会导致数据互相覆盖；必须定主从。
- **AI Hub token 未纳入小满 App 登录前**，语音入口不可用，测试要覆盖「未登录时点麦克风」的降级。

---

## 细节清单（8 维度 detail-check，对应 §13）

> 本文件是研究报告不是 UI 交付，但按项目规矩仍给 8 维度逐项结论（针对「按本报告接入的 Batch 1-4 功能」）。证据列引用本报告对应小节。

| 维度 | 本报告给出的结论/约束 | 状态 | 证据 |
|---|---|---|---|
| **状态**：空·加载·成功·失败·离线·重试·超时 | 工具卡/思考/统计都有明确成功/失败态：`turn/end.reason` 7 种；`running/queue` 态；图片/ASR 有可映射错误码；WS 断线要重连；超时：RPC 20–120s、WS 2s 心跳、ASR 60s | ✅ | §2.6、§3.5、§6.2、§8.2 |
| **人话**：错误=原因+怎么办 | 引擎错误有 `code+message+details`（现有客户端丢了 code）；AI Hub ASR 的错误本身就是「原因+下一步」；本报告对每个 P0/P1 坑给了「事实→应对」 | ✅ | §1.1、§6.2、§10 |
| **动效**：进入/退出/减少动画 | 本报告不涉及 UI 动效；给的是数据源（实时 chunk / 流式帧 / snapshot），动效由实现 agent 设计；折叠工具卡建议 `AnimatedVisibility` | ⚠️ 设计阶段 | §2.5、§9 |
| **边缘**：断网/空数据/权限/重复点击/长文本 | 覆盖：冷会话 cancel 失败、归档限制、图片超限/格式/模型不支持、ASR 4MB/60s/429/401、会话文件并发写、投影缺键、长文本（工具结果截断/pruner）、重复 prompt（requestId 幂等） | ✅ | §2.8、§4.7、§6.4、§8.3、§10 |
| **可逆**：确认+回滚 | 归档可 unarchive；fork 不破坏原会话；改名可再改；图片消息失败不落日志；截断/压缩替换（surfaceOp replace）不删旧事件；真正删盘/删附件不可逆，本报告标为不建议 | ✅ | §4.3、§4.4、§7.1、§7.6 |
| **留痕**：审计 | 会话日志追加写、事件永久保留（除压缩 surface 替换）、feedback 事件 log-only、导出 ZIP/Markdown 可存档；手机引擎 flock 桩导致无并发审计，需 App 保证单进程 | ✅ | §2.2、§5.4、§7.1、§7.4 |
| **无障碍**：44px/aria/对比度 | 本报告不涉及 UI 规范；但给出数据适配点（工具卡可折叠、思考可折叠、错误可读）。UI 落实归实现 agent 的 detail-check | ⚠️ 设计阶段 | §9 |
| **降级**：离线不白屏 | 引擎本身回环，不依赖外网；外网依赖只有模型 API（DEEPSEEK_API_KEY）和 AI Hub ASR/同步；本报告要求：语音在未登录/断网置灰+人话、图片在 sharp 未补前隐藏入口、WS 失败退回轮询 | ✅ | §1.2、§3.6、§6.3、§7.6 |

> 结论：8 维度里「动效」「无障碍」属 UI 实现项，本报告只给数据来源与约束（⚠️）；其余 6 维度在接口/数据层已有可落地依据（✅）。实现批次的交付报告仍需按 `detail-check.sh` 再跑一遍。

---

## 附录 A：证据索引与可复现命令

### A.1 原文引用（包路径相对 `/opt/dsh-server/node_modules/@deepseek-ai/`）

| 结论 | 出处 |
|---|---|
| 事件表/字段 | `dsh-session/lib/types/types.d.ts:261-441` |
| turn 结束原因 7 种 | `dsh-session/lib/types/types.d.ts:170-214` |
| TokenUsage 语义（disjoint） | `dsh-llm/lib/types/types.d.ts:160-181` |
| 流 chunk 类型 | `dsh-llm/lib/types/types.d.ts:458 起`；`dsh-llm/lib/types/assistant-stream.d.ts:16-40` |
| session 全部 RPC 类型 | `dsh-api-session-controller/lib/types/types.d.ts`（全文 686 行） |
| follow frame / assistant stream frame | 同文件 `:501-546` |
| prompt content（text/image/file） | 同文件 `:69-80` |
| 图片读取返回 base64 | `dsh-api-session-controller/src/commands.ts:427-440` |
| prompt 图片能力校验 | `dsh-api-session-controller/src/commands.ts:350-372` |
| cancel 行为 | `dsh-api-session-controller/src/commands.ts:526-541` |
| session/list 不过滤归档 | `dsh-api-session-controller/src/list.ts:145-168` |
| 归档/取消归档类型 | `dsh-api-workspace-controller/lib/types/types.d.ts:111-129` |
| RPC 信封 schema | `dsh-client-connection/src/rpc-schema.ts:10-52` |
| WS mux 帧 | `dsh-api-gateway/src/stream-protocol.ts:234-315` |
| 转发事件清单 | `dsh-api-remotes/src/remote-events.ts:29-58` |
| 工具展示意图（Host 侧） | `dsh-tools/lib/types/presentation.d.ts:13-367` |
| 卡片不由 Host 下发 | `dsh-client-ui-tool/README.zh.md:58` |
| read/write 工具 meta | `dsh-tool-fs/src/read.ts:124-136`、`write.ts:103-110`、`diff.ts:76-100`、`read-image.ts:312` |
| 图片附件引用/限额 | `dsh-attachment/lib/types/types.d.ts:7-118`；`dsh-attachment-local/src/index.ts:34-46` |
| sharp 缺省 | `scripts/assets/prepare.sh:225-227`（omit optional）、`assets/README.md:48-50`（sharp wasm 属 P0-2） |
| 模型 vision 声明 | `dsh-llm-deepseek/src/models.ts:8-22` |
| 会话磁盘布局/锁/不删 | `dsh-session-persistence-jsonl/README.zh.md:55-70,167-168` |
| 导出 ZIP/Markdown | `dsh-session-log-export/README.zh.md:76-87`、`src/routes.ts:8-17` |
| DSH ASR 限制 | `dsh-experimental-speech-to-text-sensevoice/README.zh.md:74`；`dsh-experimental-speech-to-text/README.zh.md:70` |
| 命令 API/内置命令 | `dsh-commands/lib/typert.remote-client.d.ts`；`dsh-commands/lib/types/builtin.d.ts` |
| 消息反馈 API | `dsh-message-feedback/lib/types/types.d.ts`；`lib/types/index.d.ts` |
| action-cards 投影 | `dsh-action-cards/README.zh.md:58` |
| 统计投影键 | `dsh-token-meter/src/usage-projection.ts:112,168`、`breakdown-projection.ts:145`、`dsh-session-stats/src/projection.ts:108` |
| 手机引擎配置 | `app/src/main/java/com/xiaoman/app/engine/EngineConfig.kt:75-93`、`EngineManager.kt`、`EnginePatches.kt` |

### A.2 实测命令（本机，只读）

```bash
# 0) 引擎 token（敏感，勿外传）
TOKEN=$(cat ~/.dsh/web-launch-token)
JAR=$(mktemp); curl -s -o /dev/null -c "$JAR" "http://127.0.0.1:3090/?token=$TOKEN"

# 1) 列表（读 only）
curl -s -b "$JAR" -H 'Content-Type: application/json' -X POST http://127.0.0.1:3090/api/session/list \
  -d '{"type":"client-request","rpcId":"p1","method":"session/list","payload":{"args":{"_request":{}}}}'

# 2) 事件/投影/状态
SID=session-0ca4b965-b482-43e4-895d-1854bc20adce
curl -s -b "$JAR" -H 'Content-Type: application/json' -X POST http://127.0.0.1:3090/api/session/events \
  -d '{"type":"client-request","rpcId":"p2","method":"session/events","payload":{"args":{"request":{"address":{"kind":"session","sessionId":"'$SID'"},"maxMessages":2}}}}'
curl -s -b "$JAR" -H 'Content-Type: application/json' -X POST http://127.0.0.1:3090/api/session/projections \
  -d '{"type":"client-request","rpcId":"p3","method":"session/projections","payload":{"args":{"request":{"sessionId":"'$SID'"}}}}'
curl -s -b "$JAR" -H 'Content-Type: application/json' -X POST http://127.0.0.1:3090/api/session/state \
  -d '{"type":"client-request","rpcId":"p4","method":"session/state","payload":{"args":{"request":{"sessionId":"'$SID'"}}}}'

# 3) WS follow（Node 24 自带 WebSocket；payload 见 §2.5）
node -e '<见 §2.5 的 open 帧>'

# 4) ASR 错误分支（只读，不产生转写）
curl -s -m 5 http://127.0.0.1:8321/health
curl -s -X POST --data-binary 'hello' -H 'Content-Type: audio/wav' http://127.0.0.1:8321/transcribe
curl -s -X POST --data-binary 'hello' -H 'Content-Type: audio/wav' http://127.0.0.1:8310/api/asr

# 5) 真实会话解析（zstdcat + python json）
zstdcat ~/.dsh/sessions/--home-server-.dsh-xiaoman--/session-0ca4b965-*/session.v4.jsonl.zstd | head
```

## 附录 B：手机引擎 vs 服务器引擎包差异（0.2.2-rc.5）

手机 `assets/engine.bin` 有 336 个 `@deepseek-ai/*`，服务器安装 345 个；手机缺的 9 个：

| 缺失包 | 影响 |
|---|---|
| `dsh-api-multi-session`、`dsh-client-ui-multi-session`、`dsh-multi-session-context`、`dsh-session-pool` | 多会话/多用户池能力（Web 侧多窗口用）；小满 App 单用户单引擎不需要 |
| `dsh-experimental-claude-code-mods` | 实验插件，不需要 |
| `dsh-llm-fallback` | 模型回退链，手机默认单 provider，不需要 |
| `dsh-util-file-drag` | Web 拖拽文件，App 无此交互 |
| `libreoffice-kit-wasm` | Office 渲染（WASM），Batch 1-2 不需要 |
| `node-addon-system-linux-x64` | Linux x64 原生包，手机上本来就不该有 |

> 结论：**与本报告相关的包（session-controller / attachment / message-feedback / export / persistence / token-meter / session-stats / speech-to-text / ui-tool / action-cards / schedule / subagent / mcp / terminal / skill）在手机引擎里都齐**（逐个 grep 实测）。缺的 9 个都不阻塞 Batch 1-2。

---

*报告完。实现前建议先读 §10 坑清单与 §9 施工单；有冲突以引擎源码为准，报告结论可回溯到附录 A。*
