package com.xiaoman.app

import android.content.Context
import com.xiaoman.app.engine.FileOps
import com.xiaoman.app.engine.EngineProfile
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.zip.GZIPInputStream

/**
 * 插件管理（最小可用）：
 * - 列出 profile patch 已启用插件 + 引擎 node_modules 里已安装的 @deepseek-ai/dsh-* 包；
 * - 安装：已内置的包 = 直接改 patch 启用；未内置 = 从 npmmirror 下载 tgz 解压到 node_modules 再启用；
 * - 卸载：仅允许卸载 App 自己装/启用的插件（改 patch 删行；自装包还会删目录），然后重启引擎。
 *
 * 手机引擎没有 npm，所以这里自己下载 tgz + 解 tar。
 */
object PluginManager {

    data class Plugin(
        val id: String,
        val packageName: String,
        val enabled: Boolean,
        val bundled: Boolean,
    )

    data class MarketItem(val packageName: String, val label: String, val note: String)

    val market: List<MarketItem> = listOf(
        MarketItem("@deepseek-ai/dsh-tool-ask-user", "问她问题", "让模型能反问你（ask_user_question）"),
        MarketItem("@deepseek-ai/dsh-tool-schedule", "定时任务工具", "她可以自己记「到点提醒」（Batch3 已启用）"),
        MarketItem("@deepseek-ai/dsh-tool-goal", "目标工具", "她自己推进长期目标（Batch3 已启用）"),
        MarketItem("@deepseek-ai/dsh-tool-todo", "步骤清单", "把一件事拆成几步（Batch3 已启用）"),
        MarketItem("@deepseek-ai/dsh-tool-subagent", "子代理", "派小助手并行干活（Batch3 已启用）"),
        MarketItem("@deepseek-ai/dsh-tool-workflow", "工作流", "把步骤串成流程（Batch3 已启用）"),
        MarketItem("@deepseek-ai/dsh-tool-skill", "技能加载", "她能用技能（Batch3 已启用）"),
        MarketItem("@deepseek-ai/dsh-tool-web", "联网", "抓网页 / 搜索（核心已启用）"),
        MarketItem("@deepseek-ai/dsh-tool-office", "Office 文件", "读/写 docx/xlsx/pptx"),
        MarketItem("@deepseek-ai/dsh-tool-present", "展示文件", "生成可点开看的文件"),
        MarketItem("@deepseek-ai/dsh-tool-pwsh", "PowerShell", "Windows 风格 shell 工具（手机用不上，仅演示）"),
        MarketItem("@deepseek-ai/dsh-tool-session-query", "会话查询", "让她能查自己的历史会话"),
    )

    fun nodeModulesDir(context: Context): File = File(File(context.filesDir, "engine"), "node_modules")

    /** npm 包名 → node_modules 目录（支持任意 scope）。 */
    fun packageDir(context: Context, packageName: String): File {
        val root = nodeModulesDir(context)
        return if (packageName.startsWith("@") && packageName.contains("/")) {
            File(File(root, packageName.substringBefore("/")), packageName.substringAfter("/"))
        } else {
            File(root, packageName)
        }
    }

    fun patchFile(context: Context): File = File(EngineProfile.profileDir(context), "cordis.patch.yml")

    private fun customSet(context: Context): MutableSet<String> =
        (Prefs.of(context).getString("plugins.custom", "") ?: "")
            .split(",").filter { it.isNotBlank() }.toMutableSet()

    private fun downloadedSet(context: Context): MutableSet<String> =
        (Prefs.of(context).getString("plugins.downloaded", "") ?: "")
            .split(",").filter { it.isNotBlank() }.toMutableSet()

    private fun saveDownloaded(context: Context, set: Set<String>) {
        Prefs.of(context).edit().putString("plugins.downloaded", set.joinToString(",")).apply()
    }

    private fun saveCustom(context: Context, set: Set<String>) {
        Prefs.of(context).edit().putString("plugins.custom", set.joinToString(",")).apply()
    }

    fun installedPackageNames(context: Context): List<String> {
        val scoped = File(nodeModulesDir(context), "@deepseek-ai")
        if (!scoped.isDirectory) return emptyList()
        return scoped.listFiles()
            ?.filter { it.isDirectory && it.name.startsWith("dsh") }
            ?.map { "@deepseek-ai/" + it.name }
            ?.sorted()
            ?: emptyList()
    }

    fun enabledPackageNames(context: Context): Set<String> {
        val file = patchFile(context)
        if (!file.isFile) return emptySet()
        val regex = Regex("name:\\s*'([^']+)'")
        return regex.findAll(file.readText()).map { it.groupValues[1] }.toSet()
    }

    fun list(context: Context): List<Plugin> {
        val enabled = enabledPackageNames(context)
        val installed = installedPackageNames(context)
        val custom = customSet(context)
        val map = LinkedHashMap<String, Plugin>()
        enabled.forEach { pkg ->
            map[pkg] = Plugin(pkg.removePrefix("@deepseek-ai/").removePrefix("dsh-"), pkg, true, pkg !in custom)
        }
        installed.forEach { pkg ->
            if (!map.containsKey(pkg)) map[pkg] = Plugin(pkg.removePrefix("@deepseek-ai/").removePrefix("dsh-"), pkg, false, pkg !in custom)
        }
        custom.forEach { pkg ->
            if (!map.containsKey(pkg)) map[pkg] = Plugin(pkg.removePrefix("@deepseek-ai/").removePrefix("dsh-"), pkg, false, false)
        }
        return map.values.sortedBy { it.packageName }
    }

    /** 启用一个已安装（内置或已下载）的插件：往 preset-xiaoman 的 plugins 列表末尾插两行。 */
    fun enable(context: Context, packageName: String): Result<String> {
        val dir = packageDir(context, packageName)
        if (!dir.isDirectory) return Result.failure(IllegalStateException("这个包还没安装：" + packageName))
        val file = patchFile(context)
        if (!file.isFile) return Result.failure(IllegalStateException("找不到 profile patch"))
        val text = file.readText()
        if (text.contains("name: '" + packageName + "'")) return Result.success("已启用过了")
        val marker = "- id: preset-xiaoman"
        val sectionStart = text.indexOf(marker)
        if (sectionStart < 0) return Result.failure(IllegalStateException("profile patch 里没有 preset-xiaoman"))
        val nextTop = text.indexOf("\n- id:", sectionStart + marker.length)
        val insertAt = if (nextTop < 0) text.length else nextTop + 1
        val shortId = packageName.removePrefix("@deepseek-ai/").replace(Regex("[^a-zA-Z0-9]+"), "-").trim('-')
        val row = "          - id: " + shortId + "\n            name: '" + packageName + "'\n"
        val updated = text.substring(0, insertAt) + row + text.substring(insertAt)
        file.writeText(updated)
        val custom = customSet(context)
        custom.add(packageName)
        saveCustom(context, custom)
        return Result.success("已启用 " + packageName)
    }

    /** 卸载：只允许 App 自己加/下载的插件；改 patch 删行，自装包删目录。 */
    fun uninstall(context: Context, packageName: String): Result<String> {
        val custom = customSet(context)
        if (packageName !in custom) return Result.failure(IllegalStateException("内置插件不在这里卸载（只能启停）"))
        val file = patchFile(context)
        val text = file.readText()
        val lines = text.split("\n").toMutableList()
        val index = lines.indexOfFirst { it.contains("name: '" + packageName + "'") }
        if (index >= 0) {
            lines.removeAt(index)
            if (index > 0 && lines[index - 1].trimStart().startsWith("- id:")) lines.removeAt(index - 1)
            file.writeText(lines.joinToString("\n"))
        }
        val downloaded = downloadedSet(context)
        if (packageName in downloaded) {
            val dir = packageDir(context, packageName)
            if (dir.isDirectory) dir.deleteRecursively()
            downloaded.remove(packageName)
            saveDownloaded(context, downloaded)
        }
        custom.remove(packageName)
        saveCustom(context, custom)
        return Result.success("已卸载 " + packageName)
    }

    /** 安装：内置包直接启用；外部包从 npmmirror 下载 tgz 解压后再启用。 */
    data class MarketPlugin(val id: String, val name: String, val desc: String, val cat: String, val rec: Boolean)

    /** 拉取服务器插件清单（离线用本地缓存；缓存也没有就用内置兜底）。 */
    fun fetchMarket(context: Context, baseUrl: String = ""): List<MarketPlugin> {
        val cache = File(context.filesDir, "plugin-market.json")
        val builtin = market.map { MarketPlugin(it.packageName, it.label, it.note, "内置", false) }
        if (baseUrl.isBlank()) return builtin
        return try {
            val url = if (baseUrl.endsWith(".json")) baseUrl else baseUrl.trimEnd('/') + "/plugins.json"
            val conn = (java.net.URL(url).openConnection() as java.net.HttpURLConnection)
            conn.connectTimeout = 6000
            conn.readTimeout = 8000
            conn.setRequestProperty("User-Agent", "xiaoman-app/1.0")
            val code = conn.responseCode
            val body = if (code == 200) conn.inputStream.bufferedReader().use { it.readText() } else ""
            conn.disconnect()
            if (body.isBlank()) throw IllegalStateException("HTTP " + code)
            val root = org.json.JSONObject(body)
            val arr = root.optJSONArray("plugins") ?: org.json.JSONArray(body)
            val list = mutableListOf<MarketPlugin>()
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                list.add(
                    MarketPlugin(
                        o.optString("id"),
                        o.optString("name").ifBlank { o.optString("id").substringAfterLast("/").removePrefix("dsh-") },
                        o.optString("desc").ifBlank { "（暂无说明）" },
                        o.optString("cat").ifBlank { "其他" },
                        o.optBoolean("rec", false),
                    ),
                )
            }
            if (list.isEmpty()) throw IllegalStateException("空清单")
            runCatching { cache.writeText(body) }
            list
        } catch (t: Throwable) {
            android.util.Log.w("XmPlugin", "插件清单拉取失败：" + t.message)
            runCatching {
                if (cache.isFile) {
                    val root = org.json.JSONObject(cache.readText())
                    val arr = root.optJSONArray("plugins")
                    if (arr != null) {
                        val list = mutableListOf<MarketPlugin>()
                        for (i in 0 until arr.length()) {
                            val o = arr.optJSONObject(i) ?: continue
                            list.add(MarketPlugin(
                        o.optString("id"), o.optString("name"), o.optString("desc"), o.optString("cat").ifBlank { "其他" }, o.optBoolean("rec", false)))
                        }
                        return@runCatching list
                    }
                }
                null
            }.getOrNull() ?: builtin
        }
    }

    /** 停用：从 profile patch 里删掉该插件行（不删 node_modules）。 */
    fun disable(context: Context, packageName: String): Result<String> {
        val file = patchFile(context)
        if (!file.isFile) return Result.failure(IllegalStateException("找不到 profile patch"))
        val text = file.readText()
        val regex = Regex("(?m)^[ \\t]*- id: [^\\n]*\\n[ \\t]*name: '" + Regex.escape(packageName) + "'[ \\t]*\\n")
        if (!regex.containsMatchIn(text)) return Result.failure(IllegalStateException("patch 里没有这个插件"))
        file.writeText(regex.replace(text, ""))
        return Result.success("已停用 " + packageName)
    }

    fun install(context: Context, packageName: String): Result<String> {
        val target = packageDir(context, packageName)
        if (target.isDirectory) return enable(context, packageName)
        val fileCount = try {
            downloadPackage(context, packageName, target)
        } catch (t2: Throwable) {
            return Result.failure(IllegalStateException("下载失败：" + (t2.message ?: t2.javaClass.simpleName)))
        }
        val downloaded = downloadedSet(context)
        downloaded.add(packageName)
        saveDownloaded(context, downloaded)
        val custom = customSet(context)
        custom.add(packageName)
        saveCustom(context, custom)
        return Result.success("已下载（未启用）：" + packageName + "（" + fileCount + " 个文件），可在列表点「启用」")
    }

    private fun downloadPackage(context: Context, packageName: String, target: File): Int {
        val log = java.io.File(context.filesDir, "plugin-install.log")
        fun logLine(line: String) { runCatching { log.appendText(line + System.lineSeparator()) } }
        try {
            val encoded = URLEncoder.encode(packageName, "UTF-8")
            val metaUrl = "https://registry.npmmirror.com/" + encoded
            val meta = httpGet(metaUrl).toString(Charsets.UTF_8)
            logLine("meta " + metaUrl + " len=" + meta.length)
            val metaObj = org.json.JSONObject(meta)
            val version = metaObj.optJSONObject("dist-tags")?.optString("latest").orEmpty()
            if (version.isBlank()) throw IllegalStateException("registry 没有 latest 版本")
            val tarball = metaObj.optJSONObject("versions")?.optJSONObject(version)
                ?.optJSONObject("dist")?.optString("tarball").orEmpty()
            if (tarball.isBlank()) throw IllegalStateException("registry 没有 tarball")
            val safeUrl = if (tarball.startsWith("https://")) tarball else "https://registry.npmmirror.com" + tarball.substringAfter("registry.npmjs.org")
            logLine("version=" + version + " tarball=" + safeUrl)
            val tgz = httpGet(safeUrl)
            logLine("tgz bytes=" + tgz.size)
            extractTgz(tgz, target)
            val count = target.listFiles()?.size ?: 0
            logLine("extracted files(top)=" + count)
            return count
        } catch (t2: Throwable) {
            logLine("FAIL " + t2.javaClass.simpleName + ": " + t2.message)
            throw t2
        }
    }

    private fun httpGet(url: String): ByteArray {
        var current = url
        repeat(4) {
            val conn = (URL(current).openConnection() as HttpURLConnection)
            conn.connectTimeout = 10_000
            conn.readTimeout = 60_000
            conn.setRequestProperty("User-Agent", "xiaoman-app/1.0")
            val code = conn.responseCode
            if (code in 300..399) {
                current = conn.getHeaderField("Location") ?: return ByteArray(0)
                return@repeat
            }
            val stream = if (code == 200) conn.inputStream else throw IllegalStateException("HTTP " + code + " " + current)
            return stream.use { it.readBytes() }
        }
        throw IllegalStateException("重定向过多")
    }

    /** 解 tar.gz（npm 包）：去掉顶层 package/，按 512 字节块解析；不支持符号链接。 */
    private fun extractTgz(bytes: ByteArray, target: File) {
        target.mkdirs()
        GZIPInputStream(ByteArrayInputStream(bytes)).use { gz ->
            val header = ByteArray(512)
            while (true) {
                if (!FileOps.readFullyAllowPartial(gz, header, 0, header.size)) break
                if (header.all { it.toInt() == 0 }) break
                var name = String(header, 0, 100, Charsets.UTF_8).trimEnd('\u0000')
                val prefix = String(header, 345, 155, Charsets.UTF_8).trimEnd('\u0000')
                if (prefix.isNotBlank()) name = prefix + "/" + name
                val sizeField = String(header, 124, 12, Charsets.UTF_8).trim(' ', '\u0000')
                val size = sizeField.toLongOrNull(8) ?: 0L
                val type = header[156].toInt().toChar()
                if (type == 'x' || type == 'g' || type == 'L' || type == 'K') {
                    skip(gz, padded(size))
                    continue
                }
                val relative = name.removePrefix("./").removePrefix("package/").removePrefix("/")
                if (relative.isNotBlank() && !relative.contains("..")) {
                    val out = File(target, relative)
                    if (type == '5' || relative.endsWith("/")) {
                        out.mkdirs()
                    } else if (type == '0' || type == '\u0000') {
                        out.parentFile?.mkdirs()
                        FileOutputStream(out).use { fos ->
                            FileOps.copyExactly(gz, fos, size)
                        }
                        // chmod 可执行
                        if (relative.startsWith("bin/") || relative.endsWith(".sh")) out.setExecutable(true, false)
                    } else {
                        skip(gz, padded(size))
                        continue
                    }
                }
                skip(gz, padded(size) - size)
            }
        }
    }

    private fun padded(size: Long): Long = if (size == 0L) 0 else ((size + 511) / 512) * 512





    private fun skip(input: java.io.InputStream, count: Long) {
        var remaining = count
        while (remaining > 0) {
            val skipped = input.skip(remaining)
            if (skipped <= 0) {
                if (input.read() < 0) return
                remaining -= 1
            } else {
                remaining -= skipped
            }
        }
    }
}
