package com.xiaoman.app

import android.content.Context
import android.os.Build
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 崩溃上报（服务器 xiaoman-sync 8319 POST /crash，复用双引擎同步 token）。
 *
 * - 启动静默上报：只上报「上次上报之后新增」的崩溃条目；成功记录 crash.reportedAt / reportedCount，避免重复。
 * - 手动上报：设置→关于→发送诊断，二次确认后上传并返回人话结果。
 * - 客户端脱敏双保险：含 token=/Authorization/apiKey/sk- 的行丢弃；家目录路径替换 <user>。
 * - 上传内容只有 crashText（最近崩溃，≤64KB）+ engineTail（engine.log 末 50 行，≤16KB），不含聊天内容。
 */
object CrashReporter {
    private const val PREF_BASE = "sync.url"
    private const val PREF_TOKEN = "sync.token"
    private const val PREF_REPORTED_COUNT = "crash.reportedCount"
    private const val PREF_REPORTED_AT = "crash.lastReportedAt"
    private const val MAX_CRASH = 64 * 1024
    private const val MAX_ENGINE = 16 * 1024
    private const val MAX_ATTEMPTS = 3
    private val BACKOFF_MS = longArrayOf(2_000L, 6_000L, 15_000L)

    data class Result(val ok: Boolean, val message: String)

    private data class Payload(val json: String, val entryCount: Int)

    /** 启动时调用（后台线程）：有新增崩溃才上报；失败静默重试 3 次。 */
    fun reportIfNeeded(context: Context): Boolean {
        val payload = buildPayload(context) ?: return false
        return sendWithRetries(context, payload).ok
    }

    /** 设置→关于→发送诊断：手动上报（即使已报过也允许重发最近一条，便于用户协助排查）。 */
    fun reportManual(context: Context): Result {
        val payload = buildPayload(context) ?: buildManualFallback(context)
            ?: return Result(false, "没有崩溃记录")
        return sendWithRetries(context, payload)
    }

    /** 3 次尝试（退避 2s/6s/15s），成功后记录已上报游标。 */
    private fun sendWithRetries(context: Context, payload: Payload): Result {
        var last = Result(false, "发送失败")
        repeat(MAX_ATTEMPTS) { attempt ->
            val result = sendOnce(context, payload.json)
            if (result.ok) {
                markReported(context, payload)
                return result
            }
            last = result
            if (attempt < MAX_ATTEMPTS - 1) {
                runCatching { Thread.sleep(BACKOFF_MS[attempt]) }
            }
        }
        return last
    }

    private fun markReported(context: Context, payload: Payload) {
        runCatching {
            Prefs.of(context).edit()
                .putInt(PREF_REPORTED_COUNT, payload.entryCount)
                .putLong(PREF_REPORTED_AT, System.currentTimeMillis())
                .apply()
        }
    }

    /** 组装 payload；没有新增崩溃返回 null。 */
    private fun buildPayload(context: Context): Payload? {
        return runCatching {
            val crashFile = File(context.filesDir, "logs/crash.log")
            if (!crashFile.isFile) return null
            val text = crashFile.readText()
            if (text.isBlank()) return null
            val entries = splitEntries(text)
            val reported = Prefs.of(context).getInt(PREF_REPORTED_COUNT, 0)
            if (entries.size <= reported) return null
            var crashText = entries.drop(reported).joinToString(System.lineSeparator())
            if (crashText.length > MAX_CRASH) crashText = crashText.takeLast(MAX_CRASH)
            val engineTail = engineTail(context)
            val version = runCatching {
                context.packageManager.getPackageInfo(context.packageName, 0).versionName
            }.getOrNull() ?: "?"
            val obj = JSONObject()
                .put("appVersion", version)
                .put("model", Build.MODEL ?: "?")
                .put("android", Build.VERSION.RELEASE ?: "?")
                .put("crashText", sanitize(crashText))
                .put("engineTail", sanitize(engineTail))
                .put("capturedAt", SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ssZ", Locale.US).format(Date()))
            Payload(obj.toString(), entries.size)
        }.getOrNull()
    }

    /** 手动诊断兜底：即使全部已上报，也把最近崩溃条目再发一次。 */
    private fun buildManualFallback(context: Context): Payload? {
        return runCatching {
            val crashFile = File(context.filesDir, "logs/crash.log")
            if (!crashFile.isFile) return null
            val text = crashFile.readText()
            if (text.isBlank()) return null
            val entries = splitEntries(text)
            if (entries.isEmpty()) return null
            var crashText = entries.last()
            if (crashText.length > MAX_CRASH) crashText = crashText.takeLast(MAX_CRASH)
            val obj = JSONObject()
                .put("appVersion", runCatching {
                    context.packageManager.getPackageInfo(context.packageName, 0).versionName
                }.getOrNull() ?: "?")
                .put("model", Build.MODEL ?: "?")
                .put("android", Build.VERSION.RELEASE ?: "?")
                .put("crashText", sanitize(crashText))
                .put("engineTail", sanitize(engineTail(context)))
                .put("capturedAt", SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ssZ", Locale.US).format(Date()))
            Payload(obj.toString(), entries.size)
        }.getOrNull()
    }

    private fun engineTail(context: Context): String {
        return runCatching {
            val file = File(context.filesDir, "logs/engine.log")
            if (!file.isFile) return ""
            var tail = file.readLines().takeLast(50).joinToString(System.lineSeparator())
            if (tail.length > MAX_ENGINE) tail = tail.takeLast(MAX_ENGINE)
            tail
        }.getOrDefault("")
    }

    private fun splitEntries(text: String): List<String> {
        val entries = mutableListOf<String>()
        val current = StringBuilder()
        for (line in text.lineSequence()) {
            if (line.startsWith("=== ")) {
                if (current.isNotEmpty()) entries.add(current.toString())
                current.setLength(0)
            }
            current.append(line).append(System.lineSeparator())
        }
        if (current.isNotEmpty()) entries.add(current.toString())
        return entries
    }

    /** 客户端脱敏：丢弃敏感行 + 家目录用户名替换。 */
    fun sanitize(text: String): String {
        val dropped = Regex("(?i)(token=|authorization|apikey|sk-)")
        val lines = text.lineSequence().filterNot { dropped.containsMatchIn(it) }.toMutableList()
        var out = lines.joinToString(System.lineSeparator())
        out = out.replace(Regex("/home/[^/\\s]+"), "/home/<user>")
        out = out.replace(Regex("/Users/[^/\\s]+"), "/Users/<user>")
        out = out.replace(Regex("[A-Za-z]:\\\\Users\\\\[^\\\\\\s]+"), "C:\\Users\\<user>")
        return out
    }

    private fun sendOnce(context: Context, payload: String): Result {
        var conn: HttpURLConnection? = null
        return try {
            val p = Prefs.of(context)
            val base = p.getString(PREF_BASE, "")?.trim().orEmpty()
            val token = p.getString(PREF_TOKEN, "")?.trim().orEmpty()
            if (base.isBlank() || token.isBlank()) return Result(false, "未配置同步地址/Token（设置→双引擎同步）")
            val url = URL(base.trimEnd('/') + "/crash")
            conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 8_000
                readTimeout = 15_000
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
                setRequestProperty("Authorization", "Bearer " + token)
                setRequestProperty("User-Agent", "xiaoman-app/1.0")
            }
            conn.outputStream.use { it.write(payload.toByteArray(Charsets.UTF_8)) }
            val code = conn.responseCode
            val body = (if (code in 200..299) conn.inputStream else conn.errorStream)
                ?.bufferedReader()?.use { it.readText() }.orEmpty()
            if (code in 200..299) Result(true, "ok") else Result(false, "HTTP " + code + "：" + body.take(80))
        } catch (t: Throwable) {
            Result(false, t.message?.take(80) ?: t.javaClass.simpleName)
        } finally {
            runCatching { conn?.disconnect() }
        }
    }
}
