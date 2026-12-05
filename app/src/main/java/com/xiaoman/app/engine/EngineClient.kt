package com.xiaoman.app.engine

import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/** 引擎 RPC 失败（message 直接给 UI 显示人话）。 */
class EngineException(message: String) : Exception(message)

/** 一条从 session/events 解析出来的、要显示到对话页的消息。 */
data class ChatEvent(
    val seq: Long,
    val text: String,
    val error: Boolean = false,
    /** text / reasoning / tool / tool_result */
    val kind: String = "text",
    /** 工具参数/结果摘要（卡片正文） */
    val detail: String = "",
    /** 工具调用的 callId（用于同一次调用去重；旧事件可能为空） */
    val callId: String = "",
)

/** 一次 session/events 轮询的结果。 */
data class EventsPage(
    val maxSeq: Long,
    val messages: List<ChatEvent>,
    val turnEnded: Boolean,
)

/**
 * 本地 DSH 引擎的最小 REST 客户端（协议与官方 Web 前端、AIcode Native 一致）：
 *   1) GET /?token=… → 303 + Set-Cookie（启动 token 换浏览器会话 cookie）；
 *   2) POST /api/<method>，body = {"type":"client-request","rpcId":…,"method":…,"payload":{"args":…}}；
 *   3) 一轮回复 = session/prompt 发起，再轮询 session/events 拿 assistant/message（DSH 的最终消息事件）。
 *
 * 只用 HttpURLConnection + org.json（Android 自带），无第三方依赖；方法都是阻塞的，调用方放 IO 线程。
 */
class EngineClient(private val baseUrl: String) {

    @Volatile
    private var token: String? = null

    @Volatile
    private var cookie: String? = null

    @Volatile
    private var cookieToken: String? = null

    private var rpcCounter = 0

    /** UI 层每次调用前同步一遍引擎当前 token（引擎重启会换 token）。 */
    fun updateToken(next: String?) {
        token = next
    }

    fun forgetAuth() {
        cookie = null
        cookieToken = null
    }

    /** token → cookie；同一 token 只换一次，force 时强制重换。 */
    fun syncAuth(force: Boolean = false) {
        val current = token?.takeIf { it.isNotBlank() } ?: throw EngineException("引擎 token 还没拿到")
        if (!force && cookie != null && cookieToken == current) return
        val url = URL(baseUrl + "/?token=" + URLEncoder.encode(current, "UTF-8"))
        val conn = url.openConnection() as HttpURLConnection
        try {
            conn.instanceFollowRedirects = false
            conn.connectTimeout = 4_000
            conn.readTimeout = 8_000
            conn.requestMethod = "GET"
            val code = conn.responseCode
            if (code != 200 && code != 302 && code != 303) {
                throw EngineException("引擎认证失败（HTTP " + code + "），token 可能过期")
            }
            val raw = conn.getHeaderField("Set-Cookie")
                ?: throw EngineException("引擎认证失败：没有返回会话 cookie")
            cookie = raw.substringBefore(';')
            cookieToken = current
        } finally {
            conn.disconnect()
        }
    }

    /** 引擎当前 cookie（WebSocket 复用同一登录态）。 */
    val cookieHeader: String? get() = cookie

    /** WS 连哪里：从 baseUrl 解析 host:port。 */
    fun wsTarget(): Pair<String, Int> {
        val raw = baseUrl.removePrefix("http://").removePrefix("https://")
        val parts = raw.split(":")
        val host = parts.firstOrNull() ?: "127.0.0.1"
        val port = parts.getOrNull(1)?.toIntOrNull() ?: 3082
        return host to port
    }

    /**
     * 调一个 /api/<method> 并保留错误码：Batch3 的 schedule 有结构化 details，
     * goal 的错误 message 也要原样给 UI 看。ok=false 时 rpc() 仍抛异常（兼容旧代码）。
     */
    fun rpcDetailed(method: String, argsJson: String, timeoutMs: Int = 20_000): RpcResult {
        var retried = false
        while (true) {
            syncAuth()
            val ck = cookie ?: throw EngineException("还没连上引擎")
            val rpcId = "xm-" + (++rpcCounter) + "-" + System.currentTimeMillis()
            val payload = JSONObject()
                .put("type", "client-request")
                .put("rpcId", rpcId)
                .put("method", method)
                .put("payload", JSONObject().put("args", JSONObject(argsJson)))
            val body = payload.toString()
            val conn = (URL(baseUrl + "/api/" + method).openConnection() as HttpURLConnection)
            val code: Int
            val text: String
            try {
                conn.requestMethod = "POST"
                conn.connectTimeout = 4_000
                conn.readTimeout = timeoutMs
                conn.doOutput = true
                conn.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                conn.setRequestProperty("Cookie", ck)
                conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
                code = conn.responseCode
                val stream = if (code == 200) conn.inputStream else conn.errorStream
                text = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
            } finally {
                conn.disconnect()
            }
            if (code == 401 && !retried) {
                retried = true
                forgetAuth()
                continue
            }
            if (code == 401) throw EngineException("引擎认证失败（401），token 可能已过期")
            if (code != 200) throw EngineException("引擎请求失败（HTTP " + code + "）：" + text.take(160))
            val root = try {
                JSONObject(text)
            } catch (t: Throwable) {
                throw EngineException("引擎返回不是 JSON")
            }
            val result = root.optJSONObject("result") ?: throw EngineException("引擎返回格式不对（缺 result）")
            if (!result.optBoolean("ok", false)) {
                val error = result.optJSONObject("error")
                return RpcResult(JSONObject(), error?.optString("code")?.ifBlank { null }, error)
            }
            val rawValue = result.opt("value")
            val normalized = when (rawValue) {
                is org.json.JSONObject -> rawValue
                is org.json.JSONArray -> JSONObject().put("items", rawValue)
                null -> JSONObject()
                else -> JSONObject().put("value", rawValue)
            }
            return RpcResult(normalized, null, null)
        }
    }

    // ---------- 命令 / 分叉 / 工作区 ----------
    fun commandsExecute(agentId: String, line: String): RpcResult {
        val args = JSONObject()
            .put("agentId", agentId)
            .put("line", line)
            .put("submittedAttachments", JSONArray())
        return rpcDetailed("commands/execute", args.toString())
    }

    fun forkSession(sessionId: String, atSeq: Long): RpcResult {
        val args = JSONObject().put("sessionId", sessionId)
        if (atSeq > 0) args.put("atSeq", atSeq)
        val direct = rpcDetailed("session/fork", args.toString())
        if (direct.ok) return direct
        // 参数形状兼容：有些版本包一层 request
        val wrapped = JSONObject().put("request", args)
        return rpcDetailed("session/fork", wrapped.toString())
    }

    // ---------- MCP（dsh-mcp-manager，live 生效不重启） ----------
    fun mcpUpdate(patch: JSONObject, expectedRevision: Int = -1): RpcResult {
        val args = JSONObject()
            .put("ns", "mcp-manager")
            .put("patch", patch)
        if (expectedRevision >= 0) args.put("expectedRevision", expectedRevision)
        return rpcDetailed("settings/update", args.toString())
    }

    fun mcpProbe(name: String): RpcResult = rpcDetailed("mcpManager/probe", JSONObject().put("name", name).toString())

    fun credentialSet(ref: String, value: String): RpcResult =
        rpcDetailed("credentials/set", JSONObject().put("ref", ref).put("value", value).toString())

    /** 回答一个 waterfall（例如计划审批）：Approve / Reject。失败会抛异常给 UI。 */
    fun replyEvent(clientId: String, eventId: String, outcomeJson: String): JSONObject {
        val args = JSONObject()
            .put("clientId", clientId)
            .put("eventId", eventId)
            .put("outcome", JSONObject(outcomeJson))
        return rpc("\$events/result", args.toString())
    }

    /** 调一个 /api/<method>；401 时清 cookie 重换一次。返回 result.value。 */
    fun rpc(method: String, argsJson: String, timeoutMs: Int = 20_000): JSONObject {
        var retried = false
        while (true) {
            syncAuth()
            val ck = cookie ?: throw EngineException("还没连上引擎")
            val rpcId = "xm-" + (++rpcCounter) + "-" + System.currentTimeMillis()
            val body = "{\"type\":\"client-request\",\"rpcId\":\"" + rpcId + "\",\"method\":\"" + method +
                "\",\"payload\":{\"args\":" + argsJson + "}}"
            val conn = (URL(baseUrl + "/api/" + method).openConnection() as HttpURLConnection)
            val code: Int
            val text: String
            try {
                conn.requestMethod = "POST"
                conn.connectTimeout = 4_000
                conn.readTimeout = timeoutMs
                conn.doOutput = true
                conn.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                conn.setRequestProperty("Cookie", ck)
                conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
                code = conn.responseCode
                val stream = if (code == 200) conn.inputStream else conn.errorStream
                text = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
            } finally {
                conn.disconnect()
            }
            if (code == 401 && !retried) {
                retried = true
                forgetAuth()
                continue
            }
            if (code == 401) throw EngineException("引擎认证失败（401），token 可能已过期")
            if (code != 200) throw EngineException("引擎请求失败（HTTP " + code + "）：" + text.take(160))
            val root = try {
                JSONObject(text)
            } catch (t: Throwable) {
                throw EngineException("引擎返回不是 JSON")
            }
            val result = root.optJSONObject("result") ?: throw EngineException("引擎返回格式不对（缺 result）")
            if (!result.optBoolean("ok", false)) {
                val error = result.optJSONObject("error")
                val message = error?.optString("message")?.takeIf { it.isNotBlank() }
                val code = error?.optString("code")?.takeIf { it.isNotBlank() }
                val details = error?.opt("details")?.toString()?.take(400).orEmpty()
                val rich = "[" + (code ?: "?") + "] " + (message ?: "引擎调用失败") +
                    (if (details.isBlank() || details == "{}") "" else " | details=" + details)
                runCatching {
                    java.io.File("/sdcard/Download/xm-engine-error.log").appendText(rich + System.lineSeparator())
                }
                throw EngineException(rich)
            }
            return result.optJSONObject("value") ?: JSONObject()
        }
    }

    /**
     * 新建会话；会话已存在视为成功（幂等）。
     * @param agentPreset 会话用的人格 preset（小满用 "xiaoman"）；null = 引擎默认。
     * @return 引擎侧实际会话 id（新 id；请求的 id 已被旧会话占用时引擎会另给一个）。
     */
    fun createSession(sessionId: String, agentPreset: String? = null): String {
        val request = JSONObject().put("sessionId", sessionId)
        if (!agentPreset.isNullOrBlank()) request.put("agentPreset", agentPreset)
        return try {
            val value = rpc("session/create", JSONObject().put("request", request).toString())
            value.optString("sessionId").takeIf { it.isNotBlank() } ?: sessionId
        } catch (e: EngineException) {
            val message = e.message.orEmpty()
            if (message.contains("exist", true) || message.contains("已存在")) return sessionId
            throw e
        }
    }

    /** 发一条消息（mode=queue 排队，和官方 Web 一样）；images = (mediaType, base64) 列表，可带图片。 */
    fun sendPrompt(sessionId: String, text: String, images: List<Pair<String, String>> = emptyList()) {
        val content = JSONArray()
        if (text.isNotBlank()) content.put(JSONObject().put("type", "text").put("text", text))
        images.forEach { (mediaType, base64) ->
            content.put(
                JSONObject()
                    .put("type", "image")
                    .put("mediaType", mediaType)
                    .put("data", base64),
            )
        }
        val request = JSONObject()
            .put("requestId", "xm-" + System.currentTimeMillis())
            .put("sessionId", sessionId)
            .put("mode", "queue")
            .put("content", content)
        rpc("session/prompt", JSONObject().put("request", request).toString(), 30_000)
    }

    /** 中断当前回合（session/cancel）：停止后已收到的消息保留。 */
    fun cancelTurn(sessionId: String) {
        val request = JSONObject().put("sessionId", sessionId)
        rpc("session/cancel", JSONObject().put("request", request).toString(), 15_000)
    }

    /** 重命名会话（session/rename）。 */
    fun renameSession(sessionId: String, title: String) {
        val request = JSONObject().put("sessionId", sessionId).put("title", title)
        rpc("session/rename", JSONObject().put("request", request).toString(), 15_000)
    }

    /** 拉一次会话事件，只返回 sinceSeq 之后的新事件与回合是否结束。 */
    fun fetchEvents(sessionId: String, sinceSeq: Long): EventsPage {
        val request = JSONObject()
            .put("address", JSONObject().put("kind", "session").put("sessionId", sessionId))
            .put("maxMessages", 500)
        val value = rpc("session/events", JSONObject().put("request", request).toString())
        val records = value.optJSONArray("records") ?: JSONArray()
        var maxSeq = sinceSeq
        var turnEnded = false
        val events = mutableListOf<ChatEvent>()
        for (i in 0 until records.length()) {
            val event = records.optJSONObject(i)?.optJSONObject("event") ?: continue
            val seq = event.optLong("seq", -1L)
            if (seq > maxSeq) maxSeq = seq
            if (seq <= sinceSeq) continue
            when (event.optString("type")) {
                "assistant/message" -> {
                    val content = event.optJSONObject("data")?.optJSONObject("message")?.optJSONArray("content")
                    if (content != null) {
                        for (i in 0 until content.length()) {
                            val block = content.optJSONObject(i) ?: continue
                            when (block.optString("type")) {
                                "text" -> {
                                    val text = block.optString("text").trim()
                                    if (text.isNotBlank()) events.add(ChatEvent(seq, text))
                                }
                                "reasoning" -> {
                                    val text = block.optString("text").ifBlank { block.optString("reasoning") }.trim()
                                    if (text.isNotBlank()) events.add(ChatEvent(seq, text.take(600), kind = "reasoning"))
                                }
                                "tool-call" -> {
                                    val name = block.optString("name").ifBlank { "工具" }
                                    val args = block.opt("arguments")?.toString().orEmpty().take(200)
                                    val callId = block.optString("id").ifBlank { block.optString("toolCallId") }
                                    events.add(ChatEvent(seq, name, kind = "tool", detail = args, callId = callId))
                                }
                            }
                        }
                    }
                }
                "tool/call" -> {
                    val data = event.optJSONObject("data")
                    val name = data?.optString("name").orEmpty().ifBlank { "工具" }
                    val args = data?.opt("arguments")?.toString().orEmpty().take(200)
                    val callId = data?.optString("callId").orEmpty().ifBlank {
                        data?.optString("id").orEmpty()
                    }.ifBlank {
                        data?.optJSONObject("toolCall")?.optString("id").orEmpty()
                    }
                    events.add(ChatEvent(seq, name, kind = "tool", detail = args, callId = callId))
                }
                "tool/result" -> {
                    val data = event.optJSONObject("data")
                    val err = data?.optString("error").orEmpty()
                    val msg = data?.opt("message")?.toString().orEmpty()
                    val detail = (if (err.isNotBlank()) "出错：" + err else msg).replace('\n', ' ').trim().take(200)
                    val callId = data?.optString("callId").orEmpty().ifBlank {
                        data?.optString("id").orEmpty()
                    }.ifBlank {
                        data?.optJSONObject("toolCall")?.optString("id").orEmpty()
                    }
                    events.add(ChatEvent(seq, detail, kind = "tool_result", error = err.isNotBlank(), callId = callId))
                }
                "turn/end" -> {
                    turnEnded = true
                    val reason = event.optJSONObject("data")?.optJSONObject("reason")
                    if (reason != null && reason.optString("kind") == "error") {
                        val message = reason.optJSONObject("error")?.optString("message")
                            ?.takeIf { it.isNotBlank() } ?: "这一回合失败了"
                        events.add(ChatEvent(seq, message, error = true))
                    }
                }
            }
        }
        return EventsPage(maxSeq, events, turnEnded)
    }

}

/** rpcDetailed 的返回：value + 结构化错误（error.code / error 原对象）。 */
data class RpcResult(
    val value: JSONObject,
    val errorCode: String?,
    val error: JSONObject?,
) {
    val ok: Boolean get() = errorCode == null
    fun message(): String = error?.optString("message").orEmpty()
}
