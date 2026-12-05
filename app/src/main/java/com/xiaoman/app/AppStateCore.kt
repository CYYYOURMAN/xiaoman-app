package com.xiaoman.app

import com.xiaoman.app.engine.EngineClient
import com.xiaoman.app.engine.EngineException
import com.xiaoman.app.engine.EnginePhase
import com.xiaoman.app.engine.EngineProfile
import java.io.File
import com.xiaoman.app.AppState.Companion.KEY_SESSION_PERSONA
import com.xiaoman.app.AppState.Companion.KEY_ARCHIVED
import com.xiaoman.app.AppState.Companion.POLL_INTERVAL_MS
import com.xiaoman.app.AppState.Companion.TURN_TIMEOUT_MS
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val ENGINE_STATUS_ERROR = Regex("(?i)\\b(?:error|http|status|code)\\s*[:：]?\\s*40[13]\\b")


    internal fun AppState.navigate(screen: Screen) {
        if (stack.lastOrNull() != screen) stack.add(screen)
    }

    internal fun AppState.pop(): Boolean {
        if (stack.size <= 1) return false
        stack.removeAt(stack.size - 1)
        return true
    }

    internal fun AppState.persist() {
        store.saveMessages(messages)
    }

    internal fun AppState.seedFirstLine() {
        if (messages.isNotEmpty()) return
        messages.add(Msg(nextId++, false, firstLine.ifBlank { Mock.FIRST_LINE }, Mock.nowTime(), epoch = System.currentTimeMillis()))
        persist()
    }

    internal fun AppState.sendText() {
        runCatching { KeepAlive.markUsed(appContext) }
        runCatching {
            SelfWake.markUserMessage(appContext)
            SelfWake.markThinking(appContext, true)
            if (SelfWake.isRunning(appContext)) {
                SelfWake.requestCancel(appContext)
                val c = clientOrNull()
                if (c != null) scope.launch { runCatching { withContext(Dispatchers.IO) { c.cancelTurn(sessionId) } } }
            }
        }
        val text = draft.trim()
        if (text.isEmpty()) {
            hint = "还没写内容。下一步：打一句再点发送"
            return
        }
        if (thinking) {
            hint = "她还在回上一句，等她说……"
            return
        }
        if (text.startsWith("/")) {
            draft = ""
            runSlashCommand(text)
            return
        }
        val client = clientOrNull() ?: return
        messages.add(Msg(nextId++, true, text, Mock.nowTime(), epoch = System.currentTimeMillis()))
        noteUserMessage(text)
        draft = ""
        persist()
        thinking = true
        ChatLog.append(
            appContext,
            "prompt[" + source + "|session=" + sessionId + "|model=" + currentModelLabel + "]: " + text,
        )
        chatJob = scope.launch { runTurn(client, text) }
    }

    internal fun AppState.sendImage(base64: String, caption: String = "") {
        sendImages(listOf(base64), caption)
    }

    internal fun AppState.sendImages(base64List: List<String>, caption: String = "") {
        if (thinking) {
            hint = "她还在回上一句，等她说……"
            return
        }
        if (base64List.isEmpty()) return
        val client = clientOrNull() ?: return
        val n = base64List.size
        val text = caption.trim().ifBlank { if (n == 1) "（发了一张图）" else "（发了 " + n + " 张图）" }
        messages.add(
            Msg(
                nextId++,
                true,
                text,
                Mock.nowTime(),
                image = base64List.firstOrNull(),
                images = base64List,
                epoch = System.currentTimeMillis(),
            ),
        )
        persist()
        thinking = true
        ChatLog.append(appContext, "prompt[" + source + "|session=" + sessionId + "]: [images " + n + "] " + text)
        chatJob = scope.launch { runTurn(client, caption.trim(), base64List.map { "image/jpeg" to it }) }
    }

    internal fun AppState.cancelTurn() {
        if (!thinking) {
            hint = "她现在没在说"
            return
        }
        val client = clientOrNull()
        chatJob?.cancel()
        thinking = false
        hint = "已停下"
        if (client != null) {
            scope.launch {
                runCatching { withContext(Dispatchers.IO) { client.cancelTurn(sessionId) } }
                ChatLog.append(appContext, "cancel: session=" + sessionId)
            }
        }
    }

    internal fun AppState.renameCurrent(title: String) {
        val name = title.trim().take(40)
        if (name.isEmpty()) return
        val client = clientOrNull() ?: return
        scope.launch {
            runCatching {
                withContext(Dispatchers.IO) {
                    client.syncAuth()
                    ensureSession(client)
                    client.renameSession(sessionId, name)
                }
                ChatLog.append(appContext, "rename: session=" + sessionId + " -> " + name)
                hint = "会话名改成「" + name + "」了"
            }.onFailure { hint = "改名失败：" + (it.message ?: "?") }
        }
    }

    internal fun AppState.updateAsr(url: String, token: String) {
        asrUrl = url.trim()
        asrToken = token.trim()
        prefs.edit().putString("asr.url", asrUrl).putString("asr.token", asrToken).apply()
        hint = if (asrToken.isBlank()) "语音地址已存，但令牌还空着" else "语音转写设置已保存"
    }

    internal fun AppState.transcribeWav(wav: ByteArray) {
        if (asrUrl.isBlank() || asrToken.isBlank()) {
            hint = "语音转写还没配：先填 AI Hub 地址（设置 → 引擎 → 语音转写）"
            return
        }
        scope.launch {
            try {
                val text = withContext(Dispatchers.IO) { postAsr(wav) }
                if (text.isBlank()) {
                    hint = "没听清，再说一遍？"
                } else {
                    draft = if (draft.isBlank()) text else draft + " " + text
                    hint = "转好了：" + text.take(30)
                }
            } catch (t: Throwable) {
                hint = "语音转文字失败：" + (t.message ?: t.javaClass.simpleName)
            }
        }
    }

    internal fun AppState.postAsr(wav: ByteArray): String {
        val conn = (java.net.URL(asrUrl).openConnection() as java.net.HttpURLConnection)
        conn.requestMethod = "POST"
        conn.connectTimeout = 8000
        conn.readTimeout = 60000
        conn.doOutput = true
        conn.setRequestProperty("Content-Type", "audio/wav")
        conn.setRequestProperty("Authorization", "Bearer " + asrToken)
        conn.outputStream.use { it.write(wav) }
        val code = conn.responseCode
        val body = (if (code in 200..299) conn.inputStream else conn.errorStream)
            ?.bufferedReader()?.use { it.readText() }.orEmpty()
        if (code !in 200..299) {
            val msg = runCatching { org.json.JSONObject(body).optString("error") }.getOrNull()
            throw IllegalStateException(msg?.ifBlank { null } ?: ("HTTP " + code))
        }
        val json = org.json.JSONObject(body)
        if (!json.optBoolean("ok", true)) throw IllegalStateException(json.optString("error", "转写失败"))
        return json.optString("text", "").trim()
    }

    internal fun AppState.clientOrNull(): EngineClient? {
        if (source == EngineSource.Server) {
            val client = serverClient
            if (client == null) {
                addSystemError("还没连上服务器：登录页填地址和令牌，或者设置里切回本地引擎")
                return null
            }
            return client
        }
        val state = engine.state.value
        if (state.phase != EnginePhase.Ready || state.token.isNullOrBlank()) {
            addSystemError("内置引擎还没就绪（" + state.phaseLabel + "），等一会儿再发")
            return null
        }
        val client = localClient ?: EngineClient("http://127.0.0.1:" + state.port).also { localClient = it }
        client.updateToken(state.token)
        return client
    }

    internal suspend fun AppState.ensureSession(client: EngineClient) {
        val want = if (source == EngineSource.Server) "server" else engine.sessionPersonaKey()
        if (want == sessionPersona) {
            client.createSession(sessionId)
            return
        }
        sessionId = store.resetSession()
        lastSeq = 0L
        store.storeLastSeq(0L)
        val preset = if (source == EngineSource.Local) engine.personaPreset else null
        val actual = client.createSession(sessionId, preset)
        if (actual.isNotBlank() && actual != sessionId) {
            sessionId = actual
            store.setSession(actual)
        }
        sessionPersona = want
        prefs.edit().putString(KEY_SESSION_PERSONA, want).apply()
        ChatLog.append(appContext, "persona-session: " + sessionId + "（" + want + "）")
    }

    internal suspend fun AppState.runTurn(client: EngineClient, text: String, images: List<Pair<String, String>> = emptyList()) {
        var sentBase = 0L
        var finalText = ""
        var turnSucceeded = false
        try {
            withContext(Dispatchers.IO) {
                client.syncAuth()
                ensureSession(client)
                // 发送前排空上一回合残留事件：lastSeq 追到最新，sentBase = 本轮基线
                fun drainTail(): Long {
                    var guard = 0
                    while (guard++ < 5) {
                        val tail = client.fetchEvents(sessionId, lastSeq)
                        if (tail.maxSeq <= lastSeq) break
                        lastSeq = tail.maxSeq
                        store.storeLastSeq(lastSeq)
                    }
                    return lastSeq
                }
                var base = drainTail()
                try {
                    client.sendPrompt(sessionId, memoryHotPrefix() + text, images)
                } catch (error: EngineException) {
                    val message = error.message.orEmpty()
                    // 引擎侧会话丢了（重装/清数据）：用同一个本地 id 重建，本地历史保留
                    if (message.contains("not found", true) || message.contains("不存在")) {
                        client.createSession(sessionId)
                        lastSeq = 0L
                        store.storeLastSeq(0L)
                        base = drainTail()
                        client.sendPrompt(sessionId, memoryHotPrefix() + text, images)
                    } else {
                        throw error
                    }
                }
                sentBase = base
            }
            val seenToolIds = mutableSetOf<String>()
            var lastActivity = System.currentTimeMillis()
            var done = false
            var sawTurn = false
            while (!done) {
                delay(POLL_INTERVAL_MS)
                val page = withContext(Dispatchers.IO) { client.fetchEvents(sessionId, lastSeq) }
                if (page.maxSeq > lastSeq) {
                    lastSeq = page.maxSeq
                    store.storeLastSeq(lastSeq)
                }
                // 回合归属：只处理本轮基线之后的事件，旧回合残留丢弃
                val fresh = page.messages.filter { it.seq > sentBase }
                if (fresh.isNotEmpty()) {
                    sawTurn = true
                    lastActivity = System.currentTimeMillis()
                }
                fresh.forEach { event ->
                    val safeText = Sanitize.text(event.text)
                    val looksLikeError = !event.error && (
                        safeText.contains("request failed", true) || safeText.contains("Authentication Fails", true) ||
                            safeText.contains("invalid api key", true) || safeText.contains("rate limit", true) ||
                            ENGINE_STATUS_ERROR.containsMatchIn(safeText)
                        )
                    if (!event.error && event.kind == "text" && safeText.isNotBlank()) finalText = safeText
                    when (event.kind) {
                        "user" -> {
                            val last = messages.lastOrNull()
                            if (!(last != null && last.fromMe && last.text == safeText)) {
                                messages.add(Msg(nextId++, true, safeText, Mock.nowTime(), epoch = System.currentTimeMillis()))
                            }
                        }
                        "tool" -> {
                            val cid = event.callId
                            if (cid.isNotBlank() && !seenToolIds.add(cid)) {
                                // 同一次工具调用（assistant content tool-call + 独立 tool/call）只显示一张卡
                                return@forEach
                            }
                            messages.add(
                                Msg(
                                    nextId++,
                                    false,
                                    safeText,
                                    Mock.nowTime(),
                                    kind = "tool",
                                    detail = event.detail,
                                    epoch = System.currentTimeMillis(),
                                    callId = cid,
                                ),
                            )
                        }
                        "tool_result" -> {
                            // 优先按 callId 定位对应工具卡；找不到再退回「最后一个 detail 为空的 tool」；都不新增卡片
                            var index = if (event.callId.isNotBlank()) {
                                messages.indexOfLast { it.kind == "tool" && it.callId == event.callId }
                            } else {
                                -1
                            }
                            if (index < 0) index = messages.indexOfLast { it.kind == "tool" && it.detail.isBlank() }
                            if (index >= 0) messages[index] = messages[index].copy(detail = event.text)
                        }
                        "reasoning" -> messages.add(Msg(nextId++, false, safeText, Mock.nowTime(), kind = "reasoning", epoch = System.currentTimeMillis()))
                        else -> if (looksLikeError) {
                            addSystemError(safeText)
                        } else {
                            val prev = messages.lastOrNull()
                            val isAssistant = prev != null && !prev.fromMe && !prev.error && prev.kind == null
                            when {
                                isAssistant && prev!!.text == safeText -> Unit
                                isAssistant && safeText.startsWith(prev!!.text) -> {
                                    // 流式 delta：同一条消息原位更新，不重建 item、不触发进场动画
                                    val index = messages.size - 1
                                    messages[index] = prev.copy(text = safeText)
                                }
                                else -> messages.add(Msg(nextId++, false, safeText, Mock.nowTime(), event.error, epoch = System.currentTimeMillis()))
                            }
                        }
                    }
                    persist()
                    ChatLog.append(
                        appContext,
                        (if (event.error || looksLikeError) "engine-error: " else "assistant: ") + safeText,
                    )
                }
                if (page.turnEnded && sawTurn) done = true
                else if (System.currentTimeMillis() - lastActivity >= TURN_TIMEOUT_MS) break
            }
            turnSucceeded = done
            if (!done) {
                // 超时：先取消引擎里的回合，避免留下僵尸排队，把下一条回复顶掉
                withContext(Dispatchers.IO) { runCatching { client.cancelTurn(sessionId) } }
                addSystemError("等回复超时了（" + (TURN_TIMEOUT_MS / 1000) + " 秒没有新动静），再发一次试试")
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (throwable: Throwable) {
            withContext(Dispatchers.IO) { runCatching { client.cancelTurn(sessionId) } }
            val message = engineErrorText(throwable)
            addSystemError(message)
            ChatLog.append(appContext, "chat-error: " + message + "（" + throwable.javaClass.simpleName + "）")
        } finally {
            thinking = false
            runCatching { SelfWake.markThinking(appContext, false) }
            // 后台回复完成立即通知（不再等 proactivePoll 30s 轮询）；记录去重游标
            if (turnSucceeded && !AppVisibility.isForeground(appContext) &&
                Prefs.of(appContext).getBoolean("notify.chatReply", false) && finalText.isNotBlank()) {
                bgLastSeq = lastSeq
                lastNotifiedText = finalText.trim()
                val notifyText = finalText.trim().take(120)
                scope.launch(Dispatchers.IO) {
                    // post 前最终确认：前台看着回复时绝不弹
                    if (!AppVisibility.isForeground(appContext) &&
                        Prefs.of(appContext).getBoolean("notify.chatReply", false)) {
                        runCatching { ProactiveAlerts.notify(appContext, displayName, notifyText, 1001) }
                    }
                }
            }
            if (!appInBackground) {
                runCatching { XmHaptics.done(appContext) }
                onUserTurnFinished()
            }
        }
    }


    /** 只拿本地引擎的 client（不落服务器）。给小日子这类「必须本地」的后台生成用。 */
    internal fun AppState.localEngineClientOrNull(): EngineClient? {
        val state = engine.state.value
        if (state.phase != EnginePhase.Ready || state.token.isNullOrBlank()) return null
        val client = localClient ?: EngineClient("http://127.0.0.1:" + state.port).also { localClient = it }
        client.updateToken(state.token)
        return client
    }

    /** 自己醒在后台直接写 ChatStore；设置页「现在试一次」后把消息刷回界面。 */
    internal fun AppState.reloadChatFromStore() {
        runCatching {
            messages.clear()
            messages.addAll(store.loadMessages())
        }
    }

    internal fun AppState.deleteMessage(id: Long) {
        val idx = messages.indexOfFirst { it.id == id }
        if (idx < 0) return
        messages.removeAt(idx)
        persist()
        hint = "已删除"
    }

    internal fun AppState.resendMessage(id: Long) {
        val msg = messages.firstOrNull { it.id == id } ?: return
        if (!msg.fromMe) return
        messages.removeAll { it.id == id }
        draft = msg.text
        persist()
        hint = "已放回输入框，点发送重发"
    }

    internal fun AppState.addSystemError(text: String) {
        runCatching { XmHaptics.error(appContext) }
        val clean = Sanitize.text(text.take(400))
        val prev = messages.lastOrNull()
        if (prev != null && prev.error && prev.text == clean) return
        messages.add(Msg(nextId++, false, clean, Mock.nowTime(), error = true, epoch = System.currentTimeMillis()))
        trimErrorMessages(keep = 1)
        persist()
    }

    internal fun AppState.trimErrorMessages(keep: Int) {
        val errorIds = messages.filter { it.error }.map { it.id }
        if (errorIds.size <= keep) return
        val removeIds = errorIds.dropLast(keep).toSet()
        messages.removeAll { it.error && it.id in removeIds }
    }

    internal fun AppState.engineErrorText(throwable: Throwable): String {
        val raw = throwable.message.orEmpty().trim()
        return when {
            raw.contains("MISSING_CREDENTIAL", true) || raw.contains("no API key", true) ||
                raw.contains("api key", true) -> "引擎还没配模型密钥：设置 → 连接 → 模型密钥"
            ENGINE_STATUS_ERROR.containsMatchIn(raw) -> "引擎认证失败：可能引擎刚重启（token 变了），再发一次试试"
            raw.isBlank() -> "引擎调用失败：" + throwable.javaClass.simpleName
            else -> raw
        }
    }

    internal fun AppState.updateSidebarQuery(text: String) {
        sidebarQuery = text
    }

    internal fun AppState.conversationTitle(list: List<Msg>): String {
        val firstMine = list.firstOrNull { it.fromMe && !it.error }?.text
        val first = firstMine ?: list.firstOrNull { !it.error }?.text ?: "新的对话"
        return first.replace("\n", " ").take(18)
    }

    internal fun AppState.archiveCurrent() {
        if (messages.isEmpty()) return
        val last = messages.lastOrNull { it.text.isNotBlank() } ?: return
        archivedConversations.add(
            0,
            XmConversation(
                id = java.util.UUID.randomUUID().toString(),
                title = conversationTitle(messages),
                timeLabel = last.time,
                preview = last.text.replace("\n", " ").take(28),
                timestamp = System.currentTimeMillis(),
                messages = messages.toList(),
            ),
        )
        prefs.edit().putString(KEY_ARCHIVED, archivedToJson()).apply()
    }

    internal fun AppState.newChat() {
        archiveCurrent()
        clearChat()
        hint = "新的对话"
    }

    internal fun AppState.openArchived(id: String) {
        val conv = archivedConversations.firstOrNull { it.id == id } ?: return
        archiveCurrent()
        archivedConversations.remove(conv)
        prefs.edit().putString(KEY_ARCHIVED, archivedToJson()).apply()
        messages.clear()
        messages.addAll(conv.messages)
        persist()
        sessionId = store.resetSession()
        lastSeq = 0L
        sessionPersona = ""
        hint = "回到「" + conv.title + "」"
    }

    internal fun AppState.currentConversation(): XmConversation? {
        if (messages.isEmpty()) return null
        val last = messages.lastOrNull { it.text.isNotBlank() } ?: return null
        return XmConversation(
            id = "current",
            title = conversationTitle(messages),
            timeLabel = last.time,
            preview = last.text.replace("\n", " ").take(28),
            timestamp = System.currentTimeMillis(),
            messages = emptyList(),
        )
    }

    internal fun AppState.renameConversation(id: String, title: String) {
        val name = title.trim().take(40)
        if (name.isEmpty()) return
        if (id == "current") {
            renameCurrent(name)
            return
        }
        val index = archivedConversations.indexOfFirst { it.id == id }
        if (index < 0) return
        archivedConversations[index] = archivedConversations[index].copy(title = name)
        prefs.edit().putString(KEY_ARCHIVED, archivedToJson()).apply()
        hint = "会话名改成「" + name + "」了"
    }

    internal fun AppState.deleteConversation(id: String) {
        if (id == "current") {
            clearChat()
            hint = "当前会话已删除，新的会话开好了"
            return
        }
        val removed = archivedConversations.removeAll { it.id == id }
        if (removed) {
            prefs.edit().putString(KEY_ARCHIVED, archivedToJson()).apply()
            hint = "会话已删除"
        }
    }

    internal fun AppState.restoreConversation(conv: XmConversation) {
        if (archivedConversations.any { it.id == conv.id }) return
        archivedConversations.add(0, conv)
        prefs.edit().putString(KEY_ARCHIVED, archivedToJson()).apply()
        hint = "已恢复会话"
    }

    internal fun AppState.archivedToJson(): String {
        val array = org.json.JSONArray()
        archivedConversations.forEach { conv ->
            val list = org.json.JSONArray()
            conv.messages.forEach { msg ->
                list.put(
                    org.json.JSONObject()
                        .put("id", msg.id)
                        .put("fromMe", msg.fromMe)
                        .put("text", msg.text)
                        .put("time", msg.time)
                        .put("error", msg.error),
                )
            }
            array.put(
                org.json.JSONObject()
                    .put("id", conv.id)
                    .put("title", conv.title)
                    .put("timeLabel", conv.timeLabel)
                    .put("preview", conv.preview)
                    .put("timestamp", conv.timestamp)
                    .put("messages", list),
            )
        }
        return array.toString()
    }

    internal fun AppState.loadArchived(): List<XmConversation> = runCatching {
        val raw = prefs.getString(KEY_ARCHIVED, null) ?: return emptyList()
        val array = org.json.JSONArray(raw)
        (0 until array.length()).mapNotNull { index ->
            val item = array.optJSONObject(index) ?: return@mapNotNull null
            val list = item.optJSONArray("messages") ?: org.json.JSONArray()
            val msgs = (0 until list.length()).mapNotNull { i ->
                val m = list.optJSONObject(i) ?: return@mapNotNull null
                Msg(
                    id = m.optLong("id", i.toLong()),
                    fromMe = m.optBoolean("fromMe", false),
                    text = m.optString("text", ""),
                    time = m.optString("time", ""),
                    error = m.optBoolean("error", false),
                )
            }
            XmConversation(
                id = item.optString("id"),
                title = item.optString("title"),
                timeLabel = item.optString("timeLabel"),
                preview = item.optString("preview"),
                timestamp = item.optLong("timestamp", 0L),
                messages = msgs,
            )
        }
    }.getOrDefault(emptyList())

    internal fun AppState.clearChat() {
        messages.clear()
        store.clearMessages()
        sessionId = store.resetSession()
        lastSeq = 0L
        sessionPersona = ""
        currentModelLabel = "默认"
        currentModelKey = ""
        prefs.edit().putString("chat.modelLabel", "默认").putString("chat.modelKey", "").apply()
        seedFirstLine()
        hint = "对话已清空"
    }

    internal fun AppState.clearMemoryAndDiary() {
        val cleared = runCatching {
            val memory = File(EngineProfile.soulDir(appContext), "memory")
            memory.listFiles()
                ?.filter { it.isFile && it.name.endsWith(".md") && it.name != "MEMORY.md" }
                ?.forEach { it.delete() }
            File(memory, "diary").listFiles()?.forEach { it.delete() }
            File(memory, "MEMORY.md").writeText("# 小满记得的事\n\n（还没有。以后她再慢慢记。）\n")
            true
        }.getOrDefault(false)
        memories.clear()
        diaryEntries.clear()
        hint = if (cleared) "记忆和日记已清空，引擎重启中…" else "本地记忆已清空（没找到她的记忆文件）"
        if (cleared) engine.restart()
    }

