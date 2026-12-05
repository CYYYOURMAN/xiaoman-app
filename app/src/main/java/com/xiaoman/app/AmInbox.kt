package com.xiaoman.app

import android.content.Context
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters

/**
 * 阿墨回信轮询（15 分钟）：外部 cmd notification 被 ROM 吞，改由 App 自家人通知渠道发。
 * 服务器接口会标记已读，天然不重复；前台（app.foreground=true）跳过，失败静默。
 */
object AmInbox {
    private const val LOG = "am-poll.log"

    private fun prefs(c: Context) = Prefs.of(c)

    private fun log(c: Context, line: String) {
        runCatching {
            File(c.filesDir, LOG).appendText(System.currentTimeMillis().toString() + " " + line + System.lineSeparator())
        }
    }

    suspend fun poll(c: Context): Boolean {
        val p = prefs(c)
        if (AppVisibility.isForeground(c)) {
            log(c, "skip:foreground")
            return false
        }
        if (!p.getBoolean("notify.amInbox", true)) {
            log(c, "skip:disabled")
            return false
        }
        val base = p.getString("sync.url", "")?.trim()?.trimEnd('/').orEmpty()
        val token = p.getString("sync.token", "")?.trim().orEmpty()
        if (base.isBlank() || token.isBlank()) {
            log(c, "skip:no-config")
            return false
        }
        return runCatching {
            val conn = (URL(base + "/agent/inbox?for=xiaoman&limit=5").openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 6_000
                readTimeout = 10_000
                setRequestProperty("Authorization", "Bearer " + token)
                setRequestProperty("User-Agent", "xiaoman-app/1.0")
            }
            try {
                val code = conn.responseCode
                val body = (if (code in 200..299) conn.inputStream else conn.errorStream)
                    ?.bufferedReader()?.use { it.readText() }.orEmpty()
                if (code !in 200..299) {
                    log(c, "fail:http-" + code)
                    return@runCatching false
                }
                val arr = runCatching { org.json.JSONArray(body) }.getOrNull()
                    ?: runCatching {
                        val obj = org.json.JSONObject(body)
                        obj.optJSONArray("items") ?: obj.optJSONArray("messages") ?: obj.optJSONArray("data")
                    }.getOrNull()
                    ?: return@runCatching false
                if (arr.length() == 0) {
                    log(c, "ok:empty")
                    return@runCatching false
                }
                val first = arr.optJSONObject(0)
                val text = first?.optString("text").orEmpty().ifBlank { first?.optString("content").orEmpty() }
                if (text.isBlank()) {
                    log(c, "ok:empty-text")
                    return@runCatching false
                }
                ProactiveAlerts.notify(c, "阿墨的回信", text.take(120), 2001)
                log(c, "ok:notified n=" + arr.length())
                true
            } finally {
                runCatching { conn.disconnect() }
            }
        }.getOrDefault(false).also { if (!it) Unit }
    }
}

class AmInboxWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result {
        runCatching { AmInbox.poll(applicationContext) }
        return Result.success()
    }
}
