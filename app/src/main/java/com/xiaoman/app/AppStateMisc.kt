package com.xiaoman.app

import com.xiaoman.app.engine.EngineProfile
import java.io.File
import com.xiaoman.app.AppState.Companion.KEY_SERVER_ADDRESS
import com.xiaoman.app.AppState.Companion.KEY_ACTIVE_WHEN
import com.xiaoman.app.AppState.Companion.KEY_NOTIFY_SOUND
import com.xiaoman.app.AppState.Companion.KEY_NOTIFY_VIBRATE
import com.xiaoman.app.AppState.Companion.KEY_NOTIFY_DND
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext


    internal fun AppState.checkBatteryOptimizationIgnored(): Boolean {
        return runCatching {
            val pm = appContext.getSystemService(android.os.PowerManager::class.java)
            pm?.isIgnoringBatteryOptimizations(appContext.packageName) ?: false
        }.getOrDefault(false)
    }

    internal fun AppState.refreshBatteryOptimization() {
        batteryOptimizationIgnored = checkBatteryOptimizationIgnored()
    }

    internal fun AppState.requestIgnoreBatteryOptimizations() {
        val requested = runCatching {
            val intent = android.content.Intent(android.provider.Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                data = android.net.Uri.parse("package:" + appContext.packageName)
                addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            appContext.startActivity(intent)
            true
        }.getOrDefault(false)
        if (!requested) {
            runCatching {
                val intent = android.content.Intent(android.provider.Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS).apply {
                    addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                appContext.startActivity(intent)
            }
        }
        hint = "如果弹框出来，点「允许」；回来后可以再点「刷新状态」"
    }

    internal fun AppState.openBatteryOptimizationSettings() {
        runCatching {
            val intent = android.content.Intent(android.provider.Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS).apply {
                addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            appContext.startActivity(intent)
        }
    }

    internal fun AppState.maybeRequestBatteryWhitelistOnce() {
        refreshBatteryOptimization()
        if (batteryOptimizationIgnored) return
        val asked = prefs.getBoolean("battery.askedOnce", false)
        if (asked) return
        prefs.edit().putBoolean("battery.askedOnce", true).apply()
        requestIgnoreBatteryOptimizations()
    }

    internal fun AppState.refreshPlugins() {
        pluginList = PluginManager.list(appContext)
    }

    internal fun AppState.restartEngineAsync(reason: String) {
        scope.launch {
            kotlinx.coroutines.delay(600)
            engine.restart()
            pluginStatus = reason + "，引擎重启中…"
        }
    }

    internal fun AppState.updateMarketBase(value: String) {
        marketBase = value.trim()
        prefs.edit().putString("market.base", marketBase).apply()
        loadMarket()
    }

    internal fun AppState.loadMarket() {
        if (marketLoading) return
        marketLoading = true
        marketError = ""
        scope.launch {
            val configured = prefs.getString("market.base", "").orEmpty()
            val fallbackBase = runCatching {
                val addr = prefs.getString(KEY_SERVER_ADDRESS, "").orEmpty()
                val host = addr.removePrefix("http://").removePrefix("https://").substringBefore(":")
                if (host.isBlank()) "" else "http://" + host + ":8310"
            }.getOrDefault("")
            val result = withContext(Dispatchers.IO) {
                runCatching { PluginManager.fetchMarket(appContext, configured.ifBlank { fallbackBase }) }
            }
            result.onSuccess {
                marketItems = it
                if (it.isEmpty()) marketError = "清单为空"
            }.onFailure {
                marketError = "插件清单加载失败：" + (it.message ?: "?") + "（已用内置兜底）"
            }
            marketLoading = false
        }
    }

    internal fun AppState.disablePlugin(packageName: String) {
        scope.launch {
            val result = withContext(Dispatchers.IO) { PluginManager.disable(appContext, packageName) }
            if (result.isSuccess) {
                refreshPlugins()
                restartEngineAsync("已停用 " + packageName)
                hint = "插件已停用，引擎重启中"
            } else {
                pluginStatus = "停用失败：" + (result.exceptionOrNull()?.message ?: "?")
            }
        }
    }

    internal fun AppState.enablePlugin(packageName: String) {
        if (pluginBusy) return
        pluginBusy = true
        pluginStatus = "正在启用 " + packageName + "…"
        scope.launch {
            val result = withContext(Dispatchers.IO) { PluginManager.enable(appContext, packageName) }
            pluginBusy = false
            if (result.isSuccess) {
                refreshPlugins()
                restartEngineAsync("已启用 " + packageName)
                hint = "已启用，引擎重启后生效"
            } else {
                pluginStatus = "启用失败：" + (result.exceptionOrNull()?.message ?: "?")
            }
        }
    }

    internal fun AppState.installPlugin(packageName: String) {
        if (pluginBusy) return
        pluginBusy = true
        pluginStatus = "正在安装 " + packageName + "（下载/解压）…"
        scope.launch {
            val result = withContext(Dispatchers.IO) { PluginManager.install(appContext, packageName) }
            pluginBusy = false
            if (result.isSuccess) {
                refreshPlugins()
                pluginStatus = result.getOrNull() ?: ("已下载 " + packageName)
                hint = "插件已下载；到列表里点「启用」才会重启引擎生效"
            } else {
                pluginStatus = "安装失败：" + (result.exceptionOrNull()?.message ?: "?")
            }
        }
    }

    internal fun AppState.uninstallPlugin(packageName: String) {
        if (pluginBusy) return
        pluginBusy = true
        pluginStatus = "正在卸载 " + packageName + "…"
        scope.launch {
            val result = withContext(Dispatchers.IO) { PluginManager.uninstall(appContext, packageName) }
            pluginBusy = false
            if (result.isSuccess) {
                refreshPlugins()
                restartEngineAsync("已卸载 " + packageName)
            } else {
                pluginStatus = "卸载失败：" + (result.exceptionOrNull()?.message ?: "?")
            }
        }
    }

    internal fun AppState.updateNotifySound(on: Boolean) {
        notifySound = on
        prefs.edit().putBoolean(KEY_NOTIFY_SOUND, on).apply()
    }

    internal fun AppState.updateNotifyVibrate(on: Boolean) {
        notifyVibrate = on
        prefs.edit().putBoolean(KEY_NOTIFY_VIBRATE, on).apply()
    }

    internal fun AppState.updateNotifyDnd(on: Boolean) {
        notifyDnd = on
        prefs.edit().putBoolean(KEY_NOTIFY_DND, on).apply()
    }

    internal fun AppState.globalStats(): GlobalStats {
        var conversations = if (messages.isEmpty()) 0 else 1
        var msgCount = messages.size
        var chars = messages.sumOf { it.text.length }
        archivedConversations.forEach { conv ->
            conversations += 1
            msgCount += conv.messages.size
            chars += conv.messages.sumOf { it.text.length }
        }
        return GlobalStats(conversations, msgCount, chars, (chars / 2))
    }

    internal fun AppState.choosePermission(next: XmPermission) {
        permission = next
        prefs.edit().putString("permission", next.key).apply()
        hint = "权限已记下：「" + next.label + "」"
    }

    internal fun AppState.exportLogs(): File? {
        val dir = File(appContext.filesDir, "logs")
        val target = File(appContext.cacheDir, "logs-" + System.currentTimeMillis() + ".zip")
        return runCatching {
            java.util.zip.ZipOutputStream(target.outputStream().buffered()).use { zip ->
                val files = dir.listFiles()?.filter { it.isFile && it.name.endsWith(".log") } ?: emptyList()
                if (files.isEmpty()) {
                    zip.putNextEntry(java.util.zip.ZipEntry("README.txt"))
                    zip.write("还没有日志文件。".toByteArray(Charsets.UTF_8))
                    zip.closeEntry()
                } else {
                    files.forEach { file ->
                        zip.putNextEntry(java.util.zip.ZipEntry(file.name))
                        file.inputStream().use { it.copyTo(zip) }
                        zip.closeEntry()
                    }
                }
            }
            target
        }.getOrNull()
    }

    internal fun AppState.addThanksFallback() {
        val text = "谢谢你的咖啡。我记下了——以后你要是累了，我还在。"
        if (messages.lastOrNull()?.text == text) return
        messages.add(Msg(nextId++, false, text, Mock.nowTime()))
        persist()
    }

    internal fun AppState.markDonated() {
        if (donated) return
        donated = true
        prefs.edit().putBoolean("donate.donated", true).putLong("donate.at", System.currentTimeMillis()).apply()
        if (supporters.isEmpty()) supporters.add("你")
        runCatching {
            val array = org.json.JSONArray()
            supporters.forEach { array.put(it) }
            prefs.edit().putString("donate.supporters", array.toString()).apply()
        }
        // 写进她的记忆文件（引擎启动时读 MEMORY.md；下次启动她能记得这件事）
        runCatching {
            val memory = java.io.File(EngineProfile.soulDir(appContext), "memory/MEMORY.md")
            memory.parentFile?.mkdirs()
            if (memory.isFile) {
                memory.appendText("- 主人请我喝过咖啡（赞助）——我记下了，以后他累了我要陪着他。" + System.lineSeparator())
            } else {
                memory.writeText("# 小满记得的事" + System.lineSeparator() + System.lineSeparator() + "- 主人请我喝过咖啡（赞助）——我记下了。" + System.lineSeparator())
            }
        }
        // 感谢消息让小满自己说（隐藏 prompt；引擎不在/失败才用模板兜底）
        val client = clientOrNull()
        if (client == null) {
            addThanksFallback()
        } else {
            thinking = true
            val before = messages.count { !it.fromMe }
            chatJob = scope.launch {
                runCatching { runTurn(client, hiddenThanksPrompt()) }
                if (messages.count { !it.fromMe } <= before) addThanksFallback()
                thinking = false
            }
        }
        hint = "谢谢你的咖啡，小满记住了"
    }

    internal fun AppState.updateNotifyImportant(on: Boolean) {
        notifyImportant = on
        prefs.edit().putBoolean("notifyImportant", on).apply()
    }

    internal fun AppState.chooseActiveWhen(next: XmActiveWhen) {
        activeWhen = next
        prefs.edit().putString(KEY_ACTIVE_WHEN, next.key).apply()
    }

