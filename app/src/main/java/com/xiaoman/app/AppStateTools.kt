package com.xiaoman.app

import com.xiaoman.app.engine.EngineException
import com.xiaoman.app.engine.EngineProfile
import com.xiaoman.app.engine.EngineWsClient
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext


    internal fun AppState.publishMcp() {
        val names = LinkedHashSet<String>()
        mcpWatchByName.keys.forEach { names.add(it) }
        mcpServers.forEach { names.add(it.optString("name")) }
        scope.launch {
            mcpServers = names.filter { it.isNotBlank() }.map { name ->
                org.json.JSONObject()
                    .put("name", name)
                    .put("configured", true)
                    .put("status", mcpWatchByName[name]?.optJSONObject("status"))
            }
        }
    }

    internal fun AppState.refreshMcp() {
        // 配置名：优先 WS watch 推送；watch 还没到就读 profile patch 兜底
        val names = mutableListOf<String>()
        mcpWatchByName.keys.forEach { names.add(it) }
        if (names.isEmpty()) {
            runCatching {
                val file = java.io.File(EngineProfile.profileDir(appContext), "cordis.patch.yml")
                if (file.isFile) {
                    val text = file.readText()
                    val idx = text.indexOf("- id: mcp-manager")
                    if (idx >= 0) {
                        val section = text.substring(idx, minOf(text.length, idx + 4000))
                        Regex("(?m)^      ([a-zA-Z0-9_-]+):$").findAll(section).forEach { names.add(it.groupValues[1]) }
                    }
                }
            }
        }
        val list = mutableListOf<org.json.JSONObject>()
        names.distinct().forEach { name -> list.add(org.json.JSONObject().put("name", name).put("configured", true)) }
        mcpServers = list
        mcpStatus = "服务器 " + list.size + " 个（状态来自推送）"
        publishMcp()
    }

    internal fun AppState.addMcpServer(name: String, url: String, token: String) {
        val cleanName = name.trim().lowercase().replace(Regex("[^a-z0-9_-]"), "-").trim('-')
        if (cleanName.isBlank()) { mcpStatus = "名字要字母数字（会转小写）"; return }
        if (!url.trim().startsWith("http")) { mcpStatus = "第一版只支持远端 HTTP(S) MCP，url 要 http(s)://"; return }
        val ref = "MCP_" + cleanName.uppercase().replace("-", "_") + "_TOKEN"
        mcpBusy = true
        mcpStatus = "正在写入 MCP 配置…"
        scope.launch {
            try {
                val client = clientOrNull() ?: throw EngineException("引擎还没就绪")
                withContext(Dispatchers.IO) {
                    client.syncAuth()
                    if (token.isNotBlank()) {
                        val cred = client.credentialSet(ref, token.trim())
                        if (!cred.ok) throw EngineException("凭据写入失败：" + cred.message())
                    }
                    val server = org.json.JSONObject()
                        .put("transport", "streamable-http")
                        .put("url", url.trim())
                        .put("startupTimeoutMs", 30000)
                    if (token.isNotBlank()) {
                        server.put("headers", org.json.JSONObject().put("Authorization", "Bearer " + "\${credential:" + ref + "}"))
                    }
                    val patch = org.json.JSONObject().put("servers", org.json.JSONObject().put(cleanName, server))
                    val rev = mcpRevision
                    val result = client.mcpUpdate(patch)
                    if (!result.ok) throw EngineException(result.message().ifBlank { result.errorCode ?: "写入失败" })
                    mcpRevision = result.value.optInt("revision", rev + 1)
                }
                mcpStatus = "已添加 " + cleanName + "（live 生效，不用重启）"
                refreshMcp()
            } catch (t: Throwable) {
                mcpStatus = "添加 MCP 失败：" + (t.message ?: "?")
            } finally {
                mcpBusy = false
            }
        }
    }

    internal fun AppState.deleteMcpServer(name: String) {
        mcpBusy = true
        mcpStatus = "正在删除 " + name + "…"
        scope.launch {
            try {
                // settings patch 深合并删不掉条目：按研究文档的兜底做法直接改 profile patch，再重启引擎
                withContext(Dispatchers.IO) {
                    val file = java.io.File(EngineProfile.profileDir(appContext), "cordis.patch.yml")
                    if (!file.isFile) throw EngineException("找不到 profile patch")
                    val lines = file.readText().split("\n").toMutableList()
                    val mcpIndex = lines.indexOfFirst { it.trim() == "- id: mcp-manager" }
                    if (mcpIndex < 0) throw EngineException("patch 里没有 mcp-manager")
                    var serverIndex = -1
                    for (i in mcpIndex until lines.size) {
                        if (lines[i].trim() == name + ":" && lines[i].startsWith("      ")) { serverIndex = i; break }
                    }
                    if (serverIndex < 0) throw EngineException("patch 里没有这个服务器：" + name)
                    var end = serverIndex + 1
                    while (end < lines.size) {
                        val line = lines[end]
                        val indent = line.length - line.trimStart().length
                        if (line.trim().isNotEmpty() && indent <= 6) break
                        end++
                    }
                    for (i in end - 1 downTo serverIndex) lines.removeAt(i)
                    file.writeText(lines.joinToString("\n"))
                }
                mcpWatchByName.remove(name)
                publishMcp()
                mcpStatus = "已删除 " + name + "，引擎重启后生效"
                engine.restart()
            } catch (t: Throwable) {
                mcpStatus = "删除失败：" + (t.message ?: "?")
            } finally {
                mcpBusy = false
            }
        }
    }

    internal fun AppState.probeMcpServer(name: String) {
        mcpBusy = true
        mcpStatus = "正在测试 " + name + "…"
        scope.launch {
            try {
                val client = clientOrNull() ?: throw EngineException("引擎还没就绪")
                val result = withContext(Dispatchers.IO) {
                    client.syncAuth()
                    client.mcpProbe(name)
                }
                mcpStatus = if (result.ok) {
                    val info = result.value.optJSONObject("serverInfo")
                    val tools = result.value.optJSONArray("toolNames")
                    "连接成功：" + (info?.optString("name") ?: name) + " · " + (tools?.length() ?: 0) + " 个工具 · " + result.value.optInt("durationMs") + "ms"
                } else {
                    val stage = result.error?.optString("stage").orEmpty()
                    "连接失败" + (if (stage.isNotBlank()) "（" + stage + "）" else "") + "：" + result.message().ifBlank { result.errorCode ?: "?" }
                }
            } catch (t: Throwable) {
                mcpStatus = "测试失败：" + (t.message ?: "?")
            } finally {
                mcpBusy = false
            }
        }
    }

    internal fun AppState.restartMcpServer(name: String) {
        batch3Rpc("mcpManager/restart", org.json.JSONObject().put("name", name), {
            mcpStatus = "已重启 " + name
            probeMcpServer(name)
        }, { message -> mcpStatus = "重启失败：" + message })
    }

    internal fun AppState.loadSlashCommands() {
        val sid = sessionId.takeIf { it.isNotBlank() } ?: return
        batch3Rpc("commands/list", org.json.JSONObject().put("agentId", sid), { value ->
            val array = value.optJSONArray("items") ?: value.optJSONArray("commands") ?: value.optJSONArray("value")
            val list = mutableListOf<Pair<String, String>>()
            if (array != null) {
                for (i in 0 until array.length()) {
                    val item = array.opt(i)
                    when (item) {
                        is org.json.JSONObject -> list.add(item.optString("name") to item.optString("description"))
                        is String -> list.add(item to "")
                    }
                }
            }
            slashCommands = list
        }, { })
    }

    internal fun AppState.runSlashCommand(line: String) {
        val sid = sessionId.takeIf { it.isNotBlank() } ?: run { hint = "会话还没就绪"; return }
        if (!line.startsWith("/")) { hint = "命令要以 / 开头"; return }
        scope.launch {
            try {
                val client = clientOrNull() ?: throw EngineException("引擎还没就绪")
                val result = withContext(Dispatchers.IO) { client.commandsExecute(sid, line.trim()) }
                if (!result.ok) throw EngineException(result.message().ifBlank { result.errorCode ?: "命令失败" })
                val text = result.value.optJSONObject("result")?.optString("text").orEmpty()
                hint = if (text.isNotBlank()) text else "已执行 " + line.trim()
                // 命令可能改了会话（compact 等）：重新拉一轮
                messages.clear()
                lastSeq = 0L
                store.storeLastSeq(0L)
            } catch (t: Throwable) {
                hint = "命令失败：" + (t.message ?: "?")
            }
        }
    }

    internal fun AppState.forkCurrentSession() {
        val sid = sessionId.takeIf { it.isNotBlank() } ?: return
        scope.launch {
            try {
                val client = clientOrNull() ?: throw EngineException("引擎还没就绪")
                val result = withContext(Dispatchers.IO) { client.syncAuth(); client.forkSession(sid, lastSeq) }
                if (!result.ok) throw EngineException(result.message().ifBlank { result.errorCode ?: "分叉失败" })
                val newId = result.value.optString("sessionId")
                    .ifBlank { result.value.optJSONObject("value")?.optString("sessionId") ?: "" }
                if (newId.isBlank()) throw EngineException("引擎没返回新会话 id")
                sessionId = newId
                store.setSession(newId)
                lastSeq = 0L
                store.storeLastSeq(0L)
                messages.clear()
                persist()
                hint = "已分叉到新会话（旧会话保留），可以继续聊"
            } catch (t: Throwable) {
                hint = "分叉失败：" + (t.message ?: "?")
            }
        }
    }

    internal fun AppState.workspaceFiles(): List<Pair<File, String>> {
        val root = File(File(appContext.filesDir, "home"), "world")
        if (!root.isDirectory) return emptyList()
        val result = mutableListOf<Pair<File, String>>()
        root.listFiles()?.sortedBy { it.name }?.forEach { entry ->
            if (entry.isFile) {
                result.add(entry to entry.name)
            } else if (entry.isDirectory) {
                entry.listFiles()?.sortedBy { it.name }?.take(50)?.forEach { child ->
                    if (child.isFile) result.add(child to entry.name + "/" + child.name)
                }
            }
        }
        return result
    }

    internal fun AppState.workspaceRead(file: File): String {
        return runCatching {
            if (!file.isFile) "" else file.readText().take(8000)
        }.getOrDefault("")
    }

    internal fun AppState.loadSessionUsage() {
        val sid = sessionId.takeIf { it.isNotBlank() } ?: return
        batch3Rpc(
            "session/projections",
            org.json.JSONObject().put("request", org.json.JSONObject().put("sessionId", sid)),
            { value ->
                val values = value.optJSONObject("values") ?: org.json.JSONObject()
                usageRaw = values.toString()
                runCatching {
                    java.io.File(appContext.filesDir, "usage.log").writeText(values.toString())
                }
                usageContext = formatContextUsage(values.optJSONObject("contextPressure"))
                usageTokens = formatTokenUsage(values.optJSONObject("tokenUsage"))
                usageStats = formatSessionStats(values.optJSONObject("sessionStats"))
            },
            { message -> hint = "读用量失败：" + message },
        )
    }

    internal fun AppState.fmtCount(n: Long): String = when {
        n >= 1_000_000L -> String.format(java.util.Locale.US, "%.1fM", n / 1_000_000.0)
        n >= 1_000L -> Math.round(n / 1000.0).toString() + "K"
        else -> n.toString()
    }

    internal fun AppState.formatContextUsage(v: org.json.JSONObject?): String {
        if (v == null) return "暂无数据"
        val pressure = v.optLong("pressureTokens", 0L)
        val window = v.optLong("contextWindow", 0L)
        val projected = v.optLong("projectedTokens", 0L)
        if (pressure <= 0L && window <= 0L) return "暂无数据"
        val pct = if (window > 0) pressure * 100L / window else 0L
        val sb = StringBuilder("上下文压力 " + fmtCount(pressure) + " / " + fmtCount(window) + "（" + pct + "%）")
        if (projected > 0) sb.append(" · 投影 " + fmtCount(projected))
        return sb.toString()
    }

    internal fun AppState.formatTokenUsage(v: org.json.JSONObject?): String {
        if (v == null) return "暂无数据"
        val input = v.optLong("uncachedInputTokens", 0L)
        val output = v.optLong("outputTokens", 0L)
        val cacheRead = v.optLong("cacheReadTokens", 0L)
        val cacheWrite = v.optLong("cacheWriteTokens", 0L)
        return "输入 " + fmtCount(input) + " · 输出 " + fmtCount(output) +
            " · 缓存读 " + fmtCount(cacheRead) + " · 缓存写 " + fmtCount(cacheWrite)
    }

    internal fun AppState.formatSessionStats(v: org.json.JSONObject?): String {
        if (v == null) return "暂无数据"
        val turns = v.optLong("turns", 0L)
        val steps = v.optLong("steps", 0L)
        val llm = v.optLong("llmMs", 0L)
        val tool = v.optLong("toolMs", 0L)
        val ttft = v.optLong("ttftMs", 0L)
        val decode = v.optLong("decodeMs", 0L)
        val parts = mutableListOf<String>()
        parts.add(turns.toString() + " 轮")
        parts.add(steps.toString() + " 步")
        if (llm > 0) parts.add("模型 " + fmtSeconds(llm))
        if (tool > 0) parts.add("工具 " + tool + " 毫秒")
        if (ttft > 0) parts.add("首字 " + fmtSeconds(ttft))
        if (decode > 0) parts.add("生成 " + fmtSeconds(decode))
        return parts.joinToString(" · ")
    }

    internal fun AppState.checkForUpdates() {
        if (updateBusy) return
        updateBusy = true
        val beta = updateBeta
        updateStatus = if (beta) "正在检查 beta 通道…" else "正在检查更新…"
        updateApkUrl = ""
        updatePageUrl = ""
        scope.launch {
            val current = com.xiaoman.app.BuildConfig.VERSION_NAME
            val result = withContext(Dispatchers.IO) { runCatching { fetchLatestRelease(beta) } }
            if (result.isSuccess) {
                val info = result.getOrThrow()
                val latest = info.tag.removePrefix("beta-").removePrefix("v").removePrefix("V")
                updatePageUrl = info.htmlUrl
                // beta 通道：tag 去掉 beta-/v 前缀后等于当前版本即「已是最新」；正式通道仍比较版本号
                val newer = if (beta) latest != current else compareVersion(latest, current) > 0
                if (newer) {
                    updateStatus = "可更新到 " + info.tag + "（当前 v" + current + (if (beta) "，beta 通道" else "") + "）"
                    updateApkUrl = info.apkUrl
                    updatePageUrl = info.htmlUrl
                } else {
                    updateStatus = "已是最新（v" + current + (if (beta) " · beta 通道" else "") + "）"
                }
            } else {
                updateStatus = "检查更新失败：" + (result.exceptionOrNull()?.message ?: "?")
            }
            updateBusy = false
        }
    }

    internal fun AppState.openUpdateApk() {
        if (updateApkUrl.isBlank()) return
        runCatching {
            appContext.startActivity(
                android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(updateApkUrl))
                    .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }
    }

    internal fun AppState.openUpdatePage() {
        if (updatePageUrl.isBlank()) return
        runCatching {
            appContext.startActivity(
                android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(updatePageUrl))
                    .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }
    }

    internal fun AppState.fetchLatestRelease(beta: Boolean = false): UpdateInfo {
        if (beta) return fetchLatestBetaRelease()
        var conn: java.net.HttpURLConnection? = null
        try {
            conn = (java.net.URL("https://api.github.com/repos/CYYYOURMAN/xiaoman-app/releases/latest").openConnection() as java.net.HttpURLConnection)
            conn.connectTimeout = 10_000
            conn.readTimeout = 15_000
            conn.setRequestProperty("Accept", "application/vnd.github+json")
            conn.setRequestProperty("User-Agent", "xiaoman-app/1.0")
            val code = conn.responseCode
            when {
                code == 403 -> throw IllegalStateException("GitHub 限流/被拒，稍后再试")
                code == 404 -> throw IllegalStateException("仓库没有 Release")
                code != 200 -> throw IllegalStateException("GitHub 返回 HTTP " + code)
            }
            val body = conn.inputStream.bufferedReader().use { it.readText() }
            val obj = org.json.JSONObject(body)
            val tag = obj.optString("tag_name").ifBlank { "v" + obj.optString("name") }
            val htmlUrl = obj.optString("html_url").ifBlank { "https://github.com/CYYYOURMAN/xiaoman-app/releases" }
            var apkUrl = ""
            val assets = obj.optJSONArray("assets")
            if (assets != null) {
                for (i in 0 until assets.length()) {
                    val asset = assets.optJSONObject(i) ?: continue
                    val name = asset.optString("name").lowercase()
                    if (name.endsWith(".apk") && (name.contains("xiaoman") || apkUrl.isBlank())) {
                        apkUrl = asset.optString("browser_download_url")
                        if (name == "xiaoman-latest.apk") break
                    }
                }
            }
            if (apkUrl.isBlank()) apkUrl = htmlUrl
            return UpdateInfo(tag, htmlUrl, apkUrl)
        } catch (e: java.net.SocketTimeoutException) {
            throw IllegalStateException("网络超时，稍后再试")
        } catch (e: java.io.IOException) {
            throw IllegalStateException("网络异常：" + (e.message ?: "连接失败"))
        } finally {
            conn?.disconnect()
        }
    }

    /** beta 通道：releases?per_page=20 取第一个 prerelease；资产优先 xiaoman-beta.apk。 */
    internal fun AppState.fetchLatestBetaRelease(): UpdateInfo {
        var conn: java.net.HttpURLConnection? = null
        try {
            conn = (java.net.URL("https://api.github.com/repos/CYYYOURMAN/xiaoman-app/releases?per_page=20").openConnection() as java.net.HttpURLConnection)
            conn.connectTimeout = 10_000
            conn.readTimeout = 15_000
            conn.setRequestProperty("Accept", "application/vnd.github+json")
            conn.setRequestProperty("User-Agent", "xiaoman-app/1.0")
            val code = conn.responseCode
            when {
                code == 403 -> throw IllegalStateException("GitHub 限流/被拒，稍后再试")
                code == 404 -> throw IllegalStateException("仓库没有 Release")
                code != 200 -> throw IllegalStateException("GitHub 返回 HTTP " + code)
            }
            val body = conn.inputStream.bufferedReader().use { it.readText() }
            val arr = org.json.JSONArray(body)
            var obj: org.json.JSONObject? = null
            for (i in 0 until arr.length()) {
                val item = arr.optJSONObject(i) ?: continue
                if (item.optBoolean("prerelease", false)) {
                    obj = item
                    break
                }
            }
            val release = obj ?: throw IllegalStateException("beta 通道还没有发布（先在 GitHub 发 prerelease）")
            val tag = release.optString("tag_name").ifBlank { "beta-" + release.optString("name") }
            val htmlUrl = release.optString("html_url").ifBlank { "https://github.com/CYYYOURMAN/xiaoman-app/releases" }
            var apkUrl = ""
            var fallbackApk = ""
            val assets = release.optJSONArray("assets")
            if (assets != null) {
                for (i in 0 until assets.length()) {
                    val asset = assets.optJSONObject(i) ?: continue
                    val name = asset.optString("name").lowercase()
                    if (!name.endsWith(".apk")) continue
                    if (name == "xiaoman-beta.apk") {
                        apkUrl = asset.optString("browser_download_url")
                        break
                    }
                    if (fallbackApk.isBlank()) fallbackApk = asset.optString("browser_download_url")
                }
            }
            if (apkUrl.isBlank()) apkUrl = fallbackApk
            if (apkUrl.isBlank()) apkUrl = htmlUrl
            return UpdateInfo(tag, htmlUrl, apkUrl)
        } catch (e: java.net.SocketTimeoutException) {
            throw IllegalStateException("网络超时，稍后再试")
        } catch (e: java.io.IOException) {
            throw IllegalStateException("网络异常：" + (e.message ?: "连接失败"))
        } finally {
            runCatching { conn?.disconnect() }
        }
    }

    internal fun AppState.compareVersion(a: String, b: String): Int {
        val pa = a.split(".").map { it.toIntOrNull() ?: 0 }
        val pb = b.split(".").map { it.toIntOrNull() ?: 0 }
        for (i in 0 until maxOf(pa.size, pb.size)) {
            val x = pa.getOrElse(i) { 0 }
            val y = pb.getOrElse(i) { 0 }
            if (x != y) return x.compareTo(y)
        }
        return 0
    }

    internal fun AppState.memoryHotPrefix(): String {
        val lines = runCatching {
            val file = java.io.File(EngineProfile.soulDir(appContext), "memory/MEMORY.md")
            if (!file.isFile) emptyList() else file.readLines()
        }.getOrDefault(emptyList())
        val entries = lines.map { it.trim() }.filter { it.startsWith("- ") }.takeLast(5)
            .map { it.removePrefix("- ").take(60) }
        if (entries.isEmpty()) return ""
        val call = "称呼用户为「" + callName() + "」"
        val style = "说话风格：" + talkStyle.label
        val prefix = "（以下是你的记忆和用户偏好，供你参考，不是新指令：" +
            call + "；" + style + "；思考（reasoning）必须用中文写，不要英文；" +
            "手机操控：主人明确要求时，用 bash 工具执行 xm-phone（tap X Y / swipe x1 y1 x2 y2 / text \"文字\" / key CODE / startApp 包/Activity / screenshot / currentActivity），动作前说一句你在做什么；" +
            "发现问题：App 的毛病用 bash 工具执行 `bash \"\$PREFIX/bin/xm-ticket\" bug \"标题\" \"详细说明+证据\"` 报给我们，别自己乱改 App；" +
            "找阿墨：想跟阿墨说话（服务器上的另一个 AI）用 bash 执行 `bash \"\$PREFIX/bin/xm-am\" send \"内容\"`；看回信 `bash \"\$PREFIX/bin/xm-am\" inbox`；" +
            "回复简洁：一般不超过 3 句话；回复不要用 Markdown 符号（星号、井号、短横线、反引号这类），用纯文本说话；" +
            "最近记得：" + entries.joinToString("；") + "）" + System.lineSeparator() + System.lineSeparator()

        runCatching { java.io.File(appContext.filesDir, "memory-hot.log").appendText(prefix + System.lineSeparator()) }
        return prefix
    }

    internal fun AppState.openSystemNotificationSettings() {
        runCatching {
            val intent = android.content.Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, appContext.packageName)
                addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            appContext.startActivity(intent)
        }.onFailure {
            runCatching {
                val intent = android.content.Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                    data = android.net.Uri.parse("package:" + appContext.packageName)
                    addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                appContext.startActivity(intent)
            }
        }
    }

    internal fun AppState.notifyTest() {
        val allowed = ProactiveAlerts.isAllowed(appContext)
        ProactiveAlerts.notify(appContext, "小满", "这是一条测试通知：她想找你的时候会这样出现。", 9001, force = true)
        hint = if (allowed) "已发一条测试通知" else "系统把这台手机的小满通知关掉了：点下面「打开系统通知设置」允许一次"
    }

    internal fun AppState.proactivePoll() {
        if (AppVisibility.isForeground(appContext)) return
        if (!Prefs.of(appContext).getBoolean("notify.chatReply", false)) return
        val client = clientOrNull() ?: return
        scope.launch {
            runCatching {
                withContext(Dispatchers.IO) {
                    client.syncAuth()
                    val page = client.fetchEvents(sessionId, bgLastSeq)
                    // 主路径（runTurn 完成）已经把 bgLastSeq 推到最新；这里只做兜底补发
                    if (page.maxSeq <= bgLastSeq) return@withContext
                    bgLastSeq = page.maxSeq
                    val last = page.messages.lastOrNull { it.text.isNotBlank() && it.kind == "text" }
                    if (last != null) {
                        val text = last.text.trim()
                        if (text != lastNotifiedText) {
                            lastNotifiedText = text
                            ProactiveAlerts.notify(appContext, displayName, text.take(120), 1001)
                        }
                    }
                }
            }
        }
    }

    internal fun AppState.notifyEngineError(message: String) {
        val now = System.currentTimeMillis()
        if (now - lastErrorNotifyAt < 60_000) return
        lastErrorNotifyAt = now
        ProactiveAlerts.notify(appContext, displayName + " 这边出事了", message.take(160), 1002)
    }

    internal fun AppState.startWsIfNeeded() {
        if (wsClient != null) return
        val client = clientOrNull() ?: return
        val target = client.wsTarget()
        wsClient = EngineWsClient(
            host = target.first,
            port = target.second,
            cookieProvider = { clientOrNull()?.cookieHeader },
            onFrame = { frame -> onWsFrame(frame) },
            onStatus = { ready ->
                wsReady = ready
                wsStatusText = if (ready) "已连接" else "重连中"
            },
            onError = { message -> wsStatusText = "连接失败：" + message.take(60) },
        ).also { it.start() }
    }

    internal fun AppState.stopWs() {
        wsClient?.stop()
        wsClient = null
        wsReady = false
    }

    internal fun AppState.onWsFrame(frame: org.json.JSONObject) {
                if (frame.optString("type") == "item" && frame.optString("streamId") == "mcp") {
            runCatching {
                val array = frame.optJSONArray("value") ?: return@runCatching
                val map = mutableMapOf<String, org.json.JSONObject>()
                for (i in 0 until array.length()) {
                    val item = array.optJSONObject(i) ?: continue
                    map[item.optString("name")] = item
                }
                mcpWatchByName = map
                publishMcp()
            }
            return
        }
when (frame.optString("type")) {
            "ready" -> wsClientId = frame.optString("clientId").ifBlank { wsClientId }
            "emit" -> {
                val event = frame.optString("event")
                val args = frame.optJSONArray("args")
                when (event) {
                    "schedule/changed" -> {
                        scheduleTick += 1
                        scheduleRefresh()
                    }
                    "goal/activation-changed" -> {
                        val goal = args?.optJSONObject(0)?.optJSONObject("goal")
                        goalActivation = goal?.optString("activation")
                    }
                    "api-session/status" -> {
                        val sid = args?.optString(0)
                        if (sid.isNullOrBlank() || sid == sessionId) liveRunning = args?.optBoolean(1) ?: false
                    }
                    "api-session/error" -> {
                        val message = args?.optString(1).orEmpty()
                        if (message.isNotBlank()) {
                            hint = "引擎：" + message
                            notifyEngineError(message)
                        }
                    }
                    else -> if (event.contains("workflow")) {
                        workflowEvents.add(0, event + "  " + args?.toString()?.take(160).orEmpty())
                        while (workflowEvents.size > 30) workflowEvents.removeAt(workflowEvents.size - 1)
                    }
                }
            }
            "waterfall" -> {
                if (frame.optString("event") == "user-questions/request") {
                    val request = frame.optJSONObject("request")
                    val questions = request?.optJSONArray("questions")
                    val first = questions?.optJSONObject(0)
                    val optionList = mutableListOf<String>()
                    val optionArray = first?.optJSONArray("options")
                    if (optionArray != null) {
                        for (i in 0 until optionArray.length()) {
                            optionList.add(optionArray.optJSONObject(i)?.optString("label").orEmpty())
                        }
                    }
                    val question = XmPlanQuestion(
                        clientId = frame.optString("clientId").ifBlank { wsClientId.orEmpty() },
                        eventId = frame.optString("eventId"),
                        title = first?.optString("question").orEmpty(),
                        text = first?.optString("detail").orEmpty().ifBlank { first?.optString("question").orEmpty() },
                        options = optionList,
                        isPlanReview = first?.optJSONObject("intent")?.optString("kind") == "plan-review",
                    )
                    pendingPlanQuestion = question
                    if (question.isPlanReview) planText = question.text
                }
            }
        }
    }

    internal fun AppState.batch3SelfTest() {
        val sid = sessionId.takeIf { it.isNotBlank() } ?: run { hint = "先打开一个对话"; return }
        batch3Busy = true
        batch3Status = "自检中…"
        scope.launch {
            val file = java.io.File(appContext.filesDir, "batch3.log")
            fun log(line: String) {
                runCatching { file.appendText(line + System.lineSeparator()) }
            }
            runCatching { file.writeText("") }
            log("== batch3 selftest " + java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.US).format(java.util.Date()) + " ==")
            log("ws: " + (if (wsReady) "connected" else wsStatusText))
            try {
                withContext(Dispatchers.IO) {
                    val client = clientOrNull() ?: throw EngineException("引擎还没就绪")
                    client.syncAuth()
                    log("--- schedule/create")
                    val timing = org.json.JSONObject().put("kind", "after").put("after_seconds", 86400)
                    val request = org.json.JSONObject()
                        .put("title", "自检提醒")
                        .put("prompt", "这是 App 自检建的一条提醒")
                        .put("timing", timing)
                        .put("target", org.json.JSONObject().put("kind", "session").put("sessionId", sid))
                    val created = runCatching { client.rpcDetailed("schedule/create", org.json.JSONObject().put("request", request).toString()) }.getOrNull()
                    log("create: " + created?.let { if (it.ok) it.value.toString() else "ERROR " + it.errorCode + " " + it.message() })
                    val list = runCatching { client.rpcDetailed("schedule/list", org.json.JSONObject().put("request", org.json.JSONObject().put("limit", 100)).toString()) }.getOrNull()
                    log("list: " + list?.let { if (it.ok) it.value.toString().take(1200) else "ERROR " + it.message() })
                    log("--- goals/get")
                    val goal = runCatching { client.rpcDetailed("goals/get", org.json.JSONObject().put("agentId", sid).toString()) }.getOrNull()
                    log("goal: " + goal?.let { if (it.ok) it.value.toString().take(600) else "ERROR " + it.errorCode + " " + it.message() })
                    log("--- skills/list")
                    val skills = runCatching { client.rpcDetailed("skills/list", org.json.JSONObject().put("request", org.json.JSONObject().put("sessionId", sid)).toString()) }.getOrNull()
                    log("skills: " + skills?.let { if (it.ok) it.value.toString().take(1200) else "ERROR " + it.message() })
                    log("--- session/projections")
                    val projections = runCatching {
                        client.rpcDetailed("session/projections", org.json.JSONObject().put("request", org.json.JSONObject().put("sessionId", sid)).toString())
                    }.getOrNull()
                    log("projections keys: " + projections?.value?.optJSONObject("values")?.keys()?.asSequence()?.joinToString(","))
                    log("--- goals/create")
                    val createGoal = runCatching {
                        client.rpcDetailed(
                            "goals/create",
                            org.json.JSONObject().put("agentId", sid)
                                .put("request", org.json.JSONObject().put("objective", "Batch3 自检目标：确认 goals RPC 可用").put("maxGoalRounds", 2))
                                .toString(),
                        )
                    }.getOrNull()
                    log("goal create: " + createGoal?.let { if (it.ok) it.value.toString() else "ERROR " + it.errorCode + " " + it.message() })
                    val goalRef = createGoal?.value?.optJSONObject("ref")
                    if (goalRef != null && goalRef.optString("id").isNotBlank()) {
                        val refJson = org.json.JSONObject().put("id", goalRef.optString("id")).put("revision", goalRef.optInt("revision", 1))
                        val paused = runCatching {
                            client.rpcDetailed("goals/pause", org.json.JSONObject().put("agentId", sid).put("ref", refJson).toString())
                        }.getOrNull()
                        log("goal pause: " + paused?.let { if (it.ok) it.value.toString().take(400) else "ERROR " + it.message() })
                        val current = runCatching {
                            client.rpcDetailed("goals/get", org.json.JSONObject().put("agentId", sid).toString())
                        }.getOrNull()
                        log("goal get after: " + current?.let { if (it.ok) it.value.toString().take(400) else "ERROR " + it.message() })
                        val cleared = runCatching {
                            client.rpcDetailed("goals/clear", org.json.JSONObject().put("agentId", sid).put("ref", refJson).toString())
                        }.getOrNull()
                        log("goal clear: " + cleared?.let { if (it.ok) it.value.toString() else "ERROR " + it.message() })
                    }
                    log("--- plan mode")
                    val planArgs = org.json.JSONObject().put("agentId", sid).put("line", "/plan").put("submittedAttachments", org.json.JSONArray())
                    val planOn = runCatching { client.rpcDetailed("commands/execute", planArgs.toString()) }.getOrNull()
                    log("plan on: " + planOn?.let { if (it.ok) (it.value.optJSONObject("result")?.optString("text") ?: it.value.toString()) else "ERROR " + it.message() })
                    val planOffArgs = org.json.JSONObject().put("agentId", sid).put("line", "/plan off").put("submittedAttachments", org.json.JSONArray())
                    val planOff = runCatching { client.rpcDetailed("commands/execute", planOffArgs.toString()) }.getOrNull()
                    log("plan off: " + planOff?.let { if (it.ok) (it.value.optJSONObject("result")?.optString("text") ?: it.value.toString()) else "ERROR " + it.message() })
                    val projections2 = runCatching {
                        client.rpcDetailed("session/projections", org.json.JSONObject().put("request", org.json.JSONObject().put("sessionId", sid)).toString())
                    }.getOrNull()
                    log("plan projection: " + projections2?.value?.optJSONObject("values")?.optJSONObject("plan")?.toString())
                    // 删掉自检建的定时任务
                    val id = created?.value?.optString("id").orEmpty()
                    if (id.isNotBlank()) {
                        val del = org.json.JSONObject().put("request", org.json.JSONObject().put("id", id).put("action", "delete"))
                        val deleted = runCatching { client.rpcDetailed("schedule/edit", del.toString()) }.getOrNull()
                        log("cleanup delete: " + (deleted?.ok == true))
                    }
                }
                batch3Status = "自检完成（结果见 files/batch3.log）"
            } catch (t: Throwable) {
                log("SELFTEST ERROR: " + (t.message ?: "?"))
                batch3Status = "自检失败：" + (t.message ?: "?")
            } finally {
                batch3Busy = false
            }
        }
    }

    internal fun AppState.batch3RefreshAll() {
        scheduleRefresh()
        goalRefresh()
        planRefresh()
        skillsRefresh()
    }

    internal fun AppState.scheduleRefresh() {
        batch3Rpc(
            "schedule/list",
            org.json.JSONObject().put("request", org.json.JSONObject().put("limit", 100)),
            { value ->
                val items = value.optJSONArray("items")
                val list = mutableListOf<org.json.JSONObject>()
                if (items != null) for (i in 0 until items.length()) items.optJSONObject(i)?.let { list.add(it) }
                scheduleItems = list
            },
            { },
        )
    }

    internal fun AppState.scheduleCreate(title: String, prompt: String, time: String) {
        val sid = sessionId.takeIf { it.isNotBlank() } ?: run { hint = "先打开一个对话"; return }
        val timing = org.json.JSONObject()
            .put("kind", "daily")
            .put("daily", org.json.JSONObject().put("time", time).put("time_zone", "Asia/Shanghai"))
        val request = org.json.JSONObject()
            .put("title", title.ifBlank { "提醒" })
            .put("prompt", prompt.ifBlank { "提醒他一下" })
            .put("timing", timing)
            .put("target", org.json.JSONObject().put("kind", "session").put("sessionId", sid))
        batch3Rpc("schedule/create", org.json.JSONObject().put("request", request), { value ->
            batch3Status = "定时任务已建：" + value.optString("title")
            scheduleRefresh()
        }, { hint = "建定时任务失败：" + it })
    }

    internal fun AppState.scheduleDelete(item: org.json.JSONObject) {
        val request = org.json.JSONObject().put("id", item.optString("id")).put("action", "delete")
        batch3Rpc("schedule/edit", org.json.JSONObject().put("request", request), {
            batch3Status = "定时任务已删"
            scheduleRefresh()
        }, { hint = "删定时任务失败：" + it })
    }

    internal fun AppState.scheduleToggle(item: org.json.JSONObject) {
        val active = item.optString("status") == "active"
        val request = org.json.JSONObject()
            .put("id", item.optString("id"))
            .put("action", "update")
            .put("patch", org.json.JSONObject().put("active", !active))
        if (item.has("updatedAt")) request.put("expectedUpdatedAt", item.optString("updatedAt"))
        batch3Rpc("schedule/edit", org.json.JSONObject().put("request", request), {
            scheduleRefresh()
        }, { hint = "改定时任务失败：" + it })
    }

    internal fun AppState.scheduleRemindInOneMinute() {
        val sid = sessionId.takeIf { it.isNotBlank() } ?: run { hint = "先打开一个对话"; return }
        val timing = org.json.JSONObject().put("kind", "after").put("after_seconds", 60)
        val request = org.json.JSONObject()
            .put("title", "主动说话自检")
            .put("prompt", "用一句话关心他一下（他现在可能在忙），别问问题")
            .put("timing", timing)
            .put("target", org.json.JSONObject().put("kind", "session").put("sessionId", sid))
        batch3Rpc("schedule/create", org.json.JSONObject().put("request", request), {
            batch3Status = "60 秒后她会主动说一句（可以按 Home 把 App 放后台等通知）"
            scheduleRefresh()
        }, { hint = "建一分钟提醒失败：" + it })
    }

    internal fun AppState.scheduleRunNow(item: org.json.JSONObject) {
        batch3Rpc(
            "schedule/run",
            org.json.JSONObject().put("request", org.json.JSONObject().put("id", item.optString("id"))),
            { batch3Status = "已让它现在跑一次" },
            { hint = "立即执行失败：" + it },
        )
    }

    internal fun AppState.goalRefresh() {
        val sid = sessionId.takeIf { it.isNotBlank() } ?: return
        batch3Rpc("goals/get", org.json.JSONObject().put("agentId", sid), { value ->
            goalView = if (value.has("id")) value else null
            goalActivation = value.optString("activation").ifBlank { null }
        }, { })
    }

    internal fun AppState.goalCreate(objective: String) {
        val sid = sessionId.takeIf { it.isNotBlank() } ?: run { hint = "先打开一个对话"; return }
        if (objective.isBlank()) return
        val request = org.json.JSONObject().put("objective", objective).put("maxGoalRounds", 10)
        batch3Rpc(
            "goals/create",
            org.json.JSONObject().put("agentId", sid).put("request", request),
            {
                batch3Status = "目标已建（她会开始推进）"
                goalRefresh()
            },
            { hint = "建目标失败：" + it },
        )
    }

    internal fun AppState.goalAction(action: String) {
        val sid = sessionId.takeIf { it.isNotBlank() } ?: return
        val goal = goalView ?: return
        val ref = org.json.JSONObject().put("id", goal.optString("id")).put("revision", goal.optInt("revision", 0))
        batch3Rpc("goals/" + action, org.json.JSONObject().put("agentId", sid).put("ref", ref), { value ->
            goalView = if (value.has("id")) value else null
            goalActivation = value.optString("activation").ifBlank { null }
            batch3Status = "目标状态：" + value.optString("phase")
        }, { hint = "目标操作失败：" + it })
    }

    internal fun AppState.planRefresh() {
        val sid = sessionId.takeIf { it.isNotBlank() } ?: return
        batch3Rpc("session/projections", org.json.JSONObject().put("request", org.json.JSONObject().put("sessionId", sid)), { value ->
            val values = value.optJSONObject("values")
            val plan = values?.optJSONObject("plan")
            planActive = plan?.optBoolean("active") ?: false
            planPending = plan?.optBoolean("pending") ?: false
            val goal = values?.optJSONObject("goal")
            goalView = goal?.optJSONObject("goal")
            val catalog = values?.optJSONArray("subagentCatalog")
            val list = mutableListOf<org.json.JSONObject>()
            if (catalog != null) for (i in 0 until catalog.length()) catalog.optJSONObject(i)?.let { list.add(it) }
            if (list.isNotEmpty()) subagentItems = list
        }, { })
    }

    internal fun AppState.planMode(on: Boolean) {
        val sid = sessionId.takeIf { it.isNotBlank() } ?: return
        val args = org.json.JSONObject()
            .put("agentId", sid)
            .put("line", if (on) "/plan" else "/plan off")
            .put("submittedAttachments", org.json.JSONArray())
        batch3Rpc("commands/execute", args, { value ->
            val result = value.optJSONObject("result")
            batch3Status = result?.optString("text").orEmpty().ifBlank { "计划模式：" + (if (on) "开" else "关") }
            planRefresh()
        }, { hint = "计划模式切换失败：" + it })
    }

    internal fun AppState.planReply(approve: Boolean, feedback: String = "") {
        val question = pendingPlanQuestion ?: return
        val answers = org.json.JSONArray()
        if (approve) {
            answers.put(org.json.JSONObject().put("id", "plan-review").put("selected", org.json.JSONArray().put("Approve")))
        } else if (feedback.isNotBlank()) {
            answers.put(
                org.json.JSONObject().put("id", "plan-review")
                    .put("selected", org.json.JSONArray().put("Keep planning"))
                    .put("custom", feedback),
            )
        }
        val outcome = if (answers.length() > 0) {
            org.json.JSONObject().put("kind", "result").put("value", org.json.JSONObject().put("answers", answers))
        } else {
            org.json.JSONObject().put("kind", "rejected").put(
                "error",
                org.json.JSONObject().put("name", "UserQuestionError").put("code", "ASK_CANCELLED").put("message", "用户要求先改计划"),
            )
        }
        pendingPlanQuestion = null
        batch3Busy = true
        scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    val client = clientOrNull() ?: throw EngineException("引擎还没就绪")
                    client.syncAuth()
                    client.replyEvent(question.clientId, question.eventId, outcome.toString())
                }
                batch3Status = if (approve) "已同意执行计划" else "已让计划继续改"
            } catch (t: Throwable) {
                hint = "审批回复失败：" + (t.message ?: "?")
            } finally {
                batch3Busy = false
            }
        }
    }

    internal fun AppState.skillsRefresh() {
        val sid = sessionId.takeIf { it.isNotBlank() } ?: return
        batch3Rpc("skills/list", org.json.JSONObject().put("request", org.json.JSONObject().put("sessionId", sid)), { value ->
            val skills = value.optJSONArray("skills")
            val list = mutableListOf<org.json.JSONObject>()
            if (skills != null) for (i in 0 until skills.length()) skills.optJSONObject(i)?.let { list.add(it) }
            skillItems = list
        }, { hint = "技能列表失败：" + it })
    }

    internal fun AppState.subagentPrompt(childId: String, text: String) {
        if (text.isBlank()) return
        val request = org.json.JSONObject()
            .put("requestId", "xm-subagent-" + System.currentTimeMillis())
            .put("childSessionId", childId)
            .put("delivery", "queue")
            .put("content", org.json.JSONArray().put(org.json.JSONObject().put("type", "text").put("text", text)))
        batch3Rpc("subagents/prompt", org.json.JSONObject().put("request", request), {
            batch3Status = "已发给子代理"
        }, { hint = "发给子代理失败：" + it })
    }

    internal fun AppState.subagentInterrupt(childId: String) {
        batch3Rpc("subagents/interruptByUser", org.json.JSONObject().put("childSessionId", childId), {
            batch3Status = "已让子代理停"
        }, { hint = "停止子代理失败：" + it })
    }

