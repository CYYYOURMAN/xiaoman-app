package com.xiaoman.app

import com.xiaoman.app.engine.EngineClient
import com.xiaoman.app.engine.EnginePhase
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import com.xiaoman.app.AppState.Companion.DEFAULT_ADDRESS
import com.xiaoman.app.AppState.Companion.KEY_SOURCE
import com.xiaoman.app.AppState.Companion.KEY_SERVER_ADDRESS
import com.xiaoman.app.AppState.Companion.KEY_SERVER_TOKEN
import com.xiaoman.app.AppState.Companion.KEY_API_KEY
import com.xiaoman.app.AppState.Companion.KEY_ENGINE_CHOICE
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext


    internal fun AppState.updateSyncBaseUrl(value: String) {
        syncBaseUrl = value.trim()
        prefs.edit().putString("sync.url", syncBaseUrl).apply()
    }

    internal fun AppState.updateSyncToken(value: String) {
        syncToken = value.trim()
        prefs.edit().putString("sync.token", syncToken).apply()
    }

    internal fun AppState.syncReady(): Boolean {
        if (syncBaseUrl.isBlank()) { syncStatus = "先填服务器地址"; return false }
        if (syncToken.isBlank()) { syncStatus = "先填 Token"; return false }
        return true
    }

    internal fun AppState.syncHealthTest() {
        if (!syncReady()) return
        syncBusy = true
        syncStatus = "连接测试中…"
        scope.launch {
            val result = runCatching {
                withContext(Dispatchers.IO) { SyncManager.health(syncBaseUrl) }
            }
            syncBusy = false
            syncStatus = if (result.isSuccess) "连接成功：" + result.getOrDefault("").take(120) else "连接失败：" + (result.exceptionOrNull()?.message ?: "?")
        }
    }

    internal fun AppState.syncBackup() {
        if (!syncReady()) return
        syncBusy = true
        scope.launch {
            var ok = 0
            var fail = 0
            try {
                val files = withContext(Dispatchers.IO) { SyncManager.localFiles(appContext) }
                syncStatus = "备份中（" + files.size + " 个文件）…"
                for (file in files) {
                    val bytes = withContext(Dispatchers.IO) { file.file?.readBytes() } ?: continue
                    runCatching {
                        withContext(Dispatchers.IO) {
                            SyncManager.upload(syncBaseUrl, syncToken, file.kind, file.name, bytes)
                        }
                    }.onSuccess { ok++ }.onFailure { fail++ }
                    syncStatus = "备份中 " + (ok + fail) + "/" + files.size + "（成功 " + ok + " 失败 " + fail + "）"
                }
                syncStatus = "备份完成：成功 " + ok + "，失败 " + fail
            } catch (t: Throwable) {
                syncStatus = "备份失败：" + (t.message ?: "?")
            } finally {
                syncBusy = false
            }
        }
    }

    internal fun AppState.syncList() {
        if (syncBaseUrl.isBlank() || syncToken.isBlank()) return
        scope.launch {
            val all = mutableListOf<Pair<String, String>>()
            for (kind in listOf("session", "memory", "diary")) {
                runCatching {
                    withContext(Dispatchers.IO) { SyncManager.list(syncBaseUrl, syncToken, kind) }
                }.onSuccess { items -> items.forEach { all.add(kind to it.first) } }
            }
            syncServerFiles = all
        }
    }

    internal fun AppState.syncRestore() {
        if (!syncReady()) return
        syncBusy = true
        scope.launch {
            var ok = 0
            var fail = 0
            try {
                val all = mutableListOf<Pair<String, String>>()
                for (kind in listOf("session", "memory", "diary")) {
                    runCatching {
                        withContext(Dispatchers.IO) { SyncManager.list(syncBaseUrl, syncToken, kind) }
                    }.onSuccess { items -> items.forEach { all.add(kind to it.first) } }
                }
                syncServerFiles = all
                syncStatus = "恢复中（" + all.size + " 个文件）…"
                for ((kind, name) in all) {
                    runCatching {
                        withContext(Dispatchers.IO) {
                            val bytes = SyncManager.download(syncBaseUrl, syncToken, kind, name)
                            val target = SyncManager.targetFile(appContext, kind, name)
                            target.parentFile?.mkdirs()
                            target.writeBytes(bytes)
                        }
                    }.onSuccess { ok++ }.onFailure { fail++ }
                    syncStatus = "恢复中 " + (ok + fail) + "/" + all.size + "（成功 " + ok + " 失败 " + fail + "）"
                }
                syncStatus = "恢复完成：成功 " + ok + "，失败 " + fail + "（记忆/日记已写回，会话需重启引擎）"
                herLifeRefresh()
            } catch (t: Throwable) {
                syncStatus = "恢复失败：" + (t.message ?: "?")
            } finally {
                syncBusy = false
            }
        }
    }

    internal fun AppState.localEngineReady(): Boolean {
        val state = engine.state.value
        return state.phase == EnginePhase.Ready && !state.token.isNullOrBlank()
    }

    internal fun AppState.retryEngine() {
        loginManual = false
        engine.ensureStarted()
    }

    internal fun AppState.enterLocalEngine() {
        if (!localEngineReady()) {
            hint = "内置引擎还没就绪（" + localEngine.phaseLabel + "），等一会儿"
            return
        }
        source = EngineSource.Local
        prefs.edit().putString(KEY_SOURCE, "local").putBoolean("connected", true).apply()
        connected = true
        loginManual = false
        seedFirstLine()
        stack.clear()
        stack.add(Screen.Chat)
    }

    internal fun AppState.toggleSource() {
        if (source == EngineSource.Local) {
            source = EngineSource.Server
            connected = false
            loginManual = true
            prefs.edit().putString(KEY_SOURCE, "server").putBoolean("connected", false).apply()
            stack.clear()
            stack.add(Screen.Login)
        } else {
            source = EngineSource.Local
            prefs.edit().putString(KEY_SOURCE, "local").apply()
            connectError = null
            stack.clear()
            stack.add(Screen.Login)
            loginManual = !localEngineReady()
            if (localEngineReady()) enterLocalEngine()
        }
    }

    internal fun AppState.requestKeepAlivePage() {
        pendingKeepAlivePage = true
        killNoticeVisible = false
    }

    internal fun AppState.clearPendingKeepAlivePage() {
        pendingKeepAlivePage = false
    }

    internal fun AppState.onAddressChange(value: String) {
        address = value
        if (connectError != null) connectError = null
    }

    internal fun AppState.onTokenChange(value: String) {
        token = value
        if (connectError != null) connectError = null
    }

    internal fun AppState.connect() {
        if (connecting) return
        val address = address.trim()
        val token = token.trim()
        if (address.isEmpty()) {
            connectError = "地址还空着。下一步：填服务器的地址（例如 http://你的电脑:3080）"
            return
        }
        if (token.isEmpty()) {
            connectError = "令牌还空着。下一步：把服务器给的令牌填进来"
            return
        }
        connectError = null
        connecting = true
        scope.launch {
            try {
                val base = normalizeBase(address)
                ChatLog.append(appContext, "connect: base=" + base + " tokenLen=" + token.length)
                val client = EngineClient(base).also { it.updateToken(token) }
                withContext(Dispatchers.IO) {
                    try {
                        client.syncAuth()
                        ChatLog.append(appContext, "connect: syncAuth ok")
                    } catch (e: Exception) {
                        ChatLog.append(appContext, "connect: syncAuth FAIL " + (e.message ?: "?"))
                        throw e
                    }
                    try {
                        client.createSession(store.sessionId())
                        ChatLog.append(appContext, "connect: createSession ok")
                    } catch (e: Exception) {
                        ChatLog.append(appContext, "connect: createSession FAIL " + (e.message ?: "?"))
                        throw e
                    }
                }
                serverClient = client
                source = EngineSource.Server
                prefs.edit()
                    .putString(KEY_SOURCE, "server")
                    .putString(KEY_SERVER_ADDRESS, address)
                    .putString(KEY_SERVER_TOKEN, token)
                    .putString("lastConnect", LocalDateTime.now().format(DateTimeFormatter.ofPattern("MM-dd HH:mm")))
                    .putBoolean("connected", true)
                    .apply()
                connected = true
                loginManual = false
                seedFirstLine()
                stack.clear()
                stack.add(Screen.Chat)
            } catch (error: Exception) {
                connectError = error.message ?: "连接失败"
                ChatLog.append(appContext, "connect: FAILED " + (error.message ?: error.javaClass.simpleName))
                android.util.Log.e("XmConnect", "connect failed", error)
            } finally {
                connecting = false
            }
        }
    }

    internal fun AppState.normalizeBase(address: String): String {
        val trimmed = address.trim().trimEnd('/')
        return if (trimmed.startsWith("http://") || trimmed.startsWith("https://")) trimmed else "http://" + trimmed
    }

    internal fun AppState.reopenLogin() {
        loginManual = true
        navigate(Screen.Login)
    }

    internal fun AppState.saveApiKey(raw: String) {
        val key = raw.trim()
        prefs.edit().putString(KEY_API_KEY, key).apply()
        apiKeyConfigured = key.isNotBlank()
        showKeyDialog = false
        engine.applyApiKey(key)
        hint = if (key.isBlank()) "模型密钥已清除，引擎重启中…" else "模型密钥已保存，引擎重启中…"
    }

    internal fun AppState.loadModelChoices() {
        if (modelLoading) return
        modelLoading = true
        modelError = null
        val engineClient = clientOrNull()
        if (engineClient == null) {
            modelLoading = false
            modelError = "引擎还没就绪，等它起来再试"
            return
        }
        scope.launch {
            try {
                val value = withContext(Dispatchers.IO) { engineClient.rpc("session/modelCatalog", "{}", 20_000) }
                val list = mutableListOf<XmModelChoice>()
                val groups = value.optJSONArray("groups") ?: org.json.JSONArray()
                for (i in 0 until groups.length()) {
                    val group = groups.optJSONObject(i) ?: continue
                    val providerId = group.optString("id")
                    val providerName = group.optString("name").ifBlank { providerId }
                    val models = group.optJSONArray("models") ?: continue
                    for (j in 0 until models.length()) {
                        val model = models.optJSONObject(j) ?: continue
                        val modelId = model.optString("id")
                        if (modelId.isBlank()) continue
                        list.add(
                            XmModelChoice(
                                provider = providerId,
                                providerName = providerName,
                                id = modelId,
                                name = model.optString("name").ifBlank { modelId },
                                desc = model.optString("description", ""),
                                badge = model.optString("badge", ""),
                                reasoningEffort = model.optJSONObject("reasoning")?.optString("defaultEffort"),
                            ),
                        )
                    }
                }
                modelChoices.clear()
                modelChoices.addAll(list)
                if (list.isEmpty()) modelError = "引擎没返回可选模型（检查模型密钥）"
            } catch (t: Throwable) {
                modelError = t.message ?: ("拉模型列表失败：" + t.javaClass.simpleName)
            } finally {
                modelLoading = false
            }
        }
    }

    internal fun AppState.setEffort(value: String) {
        reasoningEffort = value
        prefs.edit().putString("chat.reasoningEffort", value).apply()
        val provider = currentProvider
        val modelId = currentModelId
        if (provider.isNotBlank() && modelId.isNotBlank()) {
            scope.launch {
                val client = clientOrNull() ?: return@launch
                runCatching {
                    withContext(Dispatchers.IO) {
                        client.syncAuth()
                        ensureSession(client)
                        val request = org.json.JSONObject()
                            .put("sessionId", sessionId)
                            .put("provider", provider)
                            .put("model", modelId)
                            .put("reasoningEffort", value)
                        client.rpc("session/selectModel", org.json.JSONObject().put("request", request).toString(), 60_000)
                    }
                    hint = "思考强度改成「" + effortLabel(value) + "」"
                }.onFailure { hint = "改思考强度失败：" + (it.message ?: "?") }
            }
        } else {
            hint = "思考强度记下了：" + effortLabel(value) + "（下次选模型时生效）"
        }
    }

    internal fun AppState.effortLabel(value: String): String = when (value) {
        "off" -> "关"
        "low" -> "低"
        "high" -> "高"
        "max" -> "最高"
        else -> value
    }

    internal fun AppState.selectModel(choice: XmModelChoice) {
        val engineClient = clientOrNull() ?: return
        hint = "正在切到「" + choice.name + "」…"
        scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    engineClient.syncAuth()
                    ensureSession(engineClient)
                    val request = org.json.JSONObject()
                        .put("sessionId", sessionId)
                        .put("provider", choice.provider)
                        .put("model", choice.id)
                    request.put("reasoningEffort", reasoningEffort)
                    engineClient.rpc(
                        "session/selectModel",
                        org.json.JSONObject().put("request", request).toString(),
                        60_000,
                    )
                }
                currentModelLabel = choice.name
                currentModelKey = choice.key
                currentProvider = choice.provider
                currentModelId = choice.id
                prefs.edit()
                    .putString("chat.modelLabel", choice.name)
                    .putString("chat.modelKey", choice.key)
                    .putString("chat.modelProvider", choice.provider)
                    .putString("chat.modelId", choice.id)
                    .apply()
                hint = "已切到「" + choice.name + "」：这个会话开始用它"
            } catch (t: Throwable) {
                hint = "切模型失败：" + (t.message ?: t.javaClass.simpleName)
            }
        }
    }

    internal fun AppState.chooseEngine(next: XmEngineChoice) {
        engineChoice = next
        prefs.edit().putString(KEY_ENGINE_CHOICE, next.key).apply()
        when (next) {
            XmEngineChoice.Local, XmEngineChoice.Auto -> {
                source = EngineSource.Local
                prefs.edit().putString(KEY_SOURCE, "local").apply()
                hint = if (next == XmEngineChoice.Auto) "已切到自动（本地优先）" else "已切到本地引擎"
            }
            XmEngineChoice.Server -> {
                if (source == EngineSource.Server) {
                    hint = "已经是服务器模式"
                    return
                }
                source = EngineSource.Server
                connected = false
                loginManual = true
                prefs.edit().putString(KEY_SOURCE, "server").putBoolean("connected", false).apply()
                navigate(Screen.Login)
                hint = "切到服务器：去登录页填地址和令牌"
            }
        }
    }

