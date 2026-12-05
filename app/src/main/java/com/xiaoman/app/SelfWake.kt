package com.xiaoman.app

import android.content.Context
import com.xiaoman.app.engine.EngineClient
import com.xiaoman.app.engine.EngineManager
import com.xiaoman.app.engine.EnginePhase
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONArray
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/**
 * 「自己醒」自唤醒节律：WorkManager 15 分钟粒度检查 + 条件满足时用主会话自己发一条状态行。
 *
 * 不新增依赖（WorkManager 已有）；不动 AlarmManager。
 * 设置与今日计数都在 SharedPreferences，记录追加到 files/wake.log（ts result kind chars）。
 */
object SelfWake {
    private const val PREF_FILE = "xiaoman"
    private const val KEY_ENABLED = "wake.enabled"
    private const val KEY_INTERVAL = "wake.intervalMin"
    private const val KEY_QUIET_START = "wake.quietStart"
    private const val KEY_QUIET_END = "wake.quietEnd"
    private const val KEY_LIMIT = "wake.dailyLimit"
    private const val KEY_DAY = "wake.day"
    private const val KEY_COUNT = "wake.count"
    private const val KEY_CHARS = "wake.chars"
    private const val KEY_RUNNING = "wake.running"
    private const val KEY_LAST_AT = "wake.lastAt"
    private const val KEY_CANCEL = "wake.cancel"
    private const val KEY_LAST_USER = "chat.lastUserAt"
    private const val KEY_FOREGROUND = "app.foreground"
    private const val KEY_THINKING = "chat.thinking"
    private const val LOG = "wake.log"

    private fun prefs(c: Context) = Prefs.of(c)

    fun enabled(c: Context): Boolean = prefs(c).getBoolean(KEY_ENABLED, false)
    fun setEnabled(c: Context, on: Boolean) = prefs(c).edit().putBoolean(KEY_ENABLED, on).apply()

    fun intervalMin(c: Context): Int = prefs(c).getInt(KEY_INTERVAL, 45)
    fun setIntervalMin(c: Context, min: Int) = prefs(c).edit().putInt(KEY_INTERVAL, min).apply()

    fun quietStart(c: Context): Int = prefs(c).getInt(KEY_QUIET_START, 23)
    fun quietEnd(c: Context): Int = prefs(c).getInt(KEY_QUIET_END, 8)
    fun setQuiet(c: Context, start: Int, end: Int) = prefs(c).edit().putInt(KEY_QUIET_START, start).putInt(KEY_QUIET_END, end).apply()

    fun dailyLimit(c: Context): Int = prefs(c).getInt(KEY_LIMIT, 24)
    fun setDailyLimit(c: Context, n: Int) = prefs(c).edit().putInt(KEY_LIMIT, n).apply()

    fun markUserMessage(c: Context) {
        prefs(c).edit().putLong(KEY_LAST_USER, System.currentTimeMillis()).apply()
    }

    fun markThinking(c: Context, thinking: Boolean) {
        prefs(c).edit().putBoolean(KEY_THINKING, thinking).apply()
    }

    fun markRunning(c: Context, running: Boolean) {
        prefs(c).edit().putBoolean(KEY_RUNNING, running).apply()
    }

    fun isRunning(c: Context): Boolean = prefs(c).getBoolean(KEY_RUNNING, false)

    fun requestCancel(c: Context) {
        prefs(c).edit().putBoolean(KEY_CANCEL, true).apply()
    }

    private fun clearCancel(c: Context) {
        prefs(c).edit().putBoolean(KEY_CANCEL, false).apply()
    }

    private fun cancelRequested(c: Context): Boolean = prefs(c).getBoolean(KEY_CANCEL, false)

    private fun today(): Long = System.currentTimeMillis() / 86_400_000L

    fun todayCount(c: Context): Int {
        if (prefs(c).getLong(KEY_DAY, -1L) != today()) return 0
        return prefs(c).getInt(KEY_COUNT, 0)
    }

    fun todayChars(c: Context): Int {
        if (prefs(c).getLong(KEY_DAY, -1L) != today()) return 0
        return prefs(c).getInt(KEY_CHARS, 0)
    }

    private fun bumpToday(c: Context, chars: Int) {
        val p = prefs(c)
        val day = today()
        val count = if (p.getLong(KEY_DAY, -1L) == day) p.getInt(KEY_COUNT, 0) + 1 else 1
        val total = if (p.getLong(KEY_DAY, -1L) == day) p.getInt(KEY_CHARS, 0) + chars else chars
        p.edit().putLong(KEY_DAY, day).putInt(KEY_COUNT, count).putInt(KEY_CHARS, total).apply()
    }

    fun recentLog(c: Context, limit: Int = 20): List<String> {
        return runCatching {
            File(c.filesDir, LOG).readLines().filter { it.isNotBlank() }.takeLast(limit)
        }.getOrDefault(emptyList())
    }

    private fun appendLog(c: Context, result: String, kind: String, chars: Int) {
        runCatching {
            File(c.filesDir, LOG).appendText(System.currentTimeMillis().toString() + " " + result + " " + kind + " " + chars + System.lineSeparator())
        }
    }

    fun describeLogLine(line: String): String {
        val parts = line.trim().split(" ")
        if (parts.size < 4) return line
        val ts = parts[0].toLongOrNull() ?: 0L
        val result = parts[1]
        val chars = parts.last().toIntOrNull() ?: 0
        val time = SimpleDateFormat("HH:mm", Locale.US).format(Date(ts))
        return if (result == "ok") time + " 醒了 · " + chars + " 字" else time + " 跳过：" + skipText(result.removePrefix("skip:"))
    }

    private fun quietNow(c: Context): Boolean {
        val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        val start = quietStart(c)
        val end = quietEnd(c)
        return if (start <= end) hour in start until end else hour >= start || hour < end
    }

    private fun pendingTickets(c: Context): Int {
        return runCatching {
            val p = prefs(c)
            val base = p.getString("sync.url", "")?.trim()?.trimEnd('/').orEmpty()
            val token = p.getString("sync.token", "")?.trim().orEmpty()
            if (base.isBlank() || token.isBlank()) return 0
            val conn = (URL(base + "/ticket/list?status=pending&limit=50").openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 4_000
                readTimeout = 6_000
                setRequestProperty("Authorization", "Bearer " + token)
            }
            try {
                val code = conn.responseCode
                val body = (if (code in 200..299) conn.inputStream else conn.errorStream)?.bufferedReader()?.use { it.readText() }.orEmpty()
                if (code !in 200..299) return 0
                val arr = runCatching { JSONArray(body) }.getOrNull()
                    ?: runCatching { org.json.JSONObject(body).optJSONArray("items") }.getOrNull()
                    ?: return 0
                arr.length()
            } finally {
                runCatching { conn.disconnect() }
            }
        }.getOrDefault(0)
    }

    private fun statusLine(c: Context): String {
        val now = System.currentTimeMillis()
        val lastUser = prefs(c).getLong(KEY_LAST_USER, 0L)
        val sinceMin = if (lastUser > 0) ((now - lastUser) / 60_000L).toInt() else -1
        val dayStart = today() * 86_400_000L
        val herLifeToday = HerLife.load(c).entries.count { it.ts >= dayStart }
        val tickets = pendingTickets(c)
        val hm = SimpleDateFormat("HH:mm", Locale.US).format(Date())
        return "（系统唤醒 " + hm + "｜距上次互动 " + (if (sinceMin < 0) "未知" else sinceMin.toString() + " 分钟") +
            "｜今天她写了 " + herLifeToday + " 条小日子｜未处理问题 " + tickets + " 张｜你现在可以自己决定做点什么，不想动就回一句「先不」）"
    }

    private fun skipReason(c: Context, force: Boolean): String? {
        if (!force && !enabled(c)) return "disabled"
        if (!force && quietNow(c)) return "quiet"
        if (!force && todayCount(c) >= dailyLimit(c)) return "limit"
        val st = EngineManager.get(c).state.value
        if (st.phase != EnginePhase.Ready || st.token.isNullOrBlank()) return "engine-not-ready"
        if (!force && prefs(c).getBoolean(KEY_THINKING, false)) return "thinking"
        if (!force && prefs(c).getBoolean(KEY_FOREGROUND, false)) return "foreground"
        if (!force) {
            val lastUser = prefs(c).getLong(KEY_LAST_USER, 0L)
            if (lastUser > 0 && System.currentTimeMillis() - lastUser < 5 * 60_000L) return "recent-user"
            // 按设置间隔醒：Worker 每 15 分钟跑不等于每次都醒
            val lastAt = prefs(c).getLong(KEY_LAST_AT, 0L)
            val intervalMs = intervalMin(c) * 60_000L
            if (lastAt > 0 && System.currentTimeMillis() - lastAt < intervalMs) return "interval"
        }
        return null
    }

    /** 跑一次唤醒；返回人话结果并写 wake.log。force=true 用于设置页「现在试一次」。 */
    suspend fun runOnce(c: Context, force: Boolean = false): String {
        val reason = skipReason(c, force)
        if (reason != null) {
            appendLog(c, "skip:" + reason, "wake", 0)
            return "没醒：" + skipText(reason)
        }
        markRunning(c, true)
        clearCancel(c)
        try {
            return withContext(Dispatchers.IO) { doWake(c) }
        } finally {
            markRunning(c, false)
            clearCancel(c)
        }
    }

    fun skipText(reason: String): String = when (reason) {
        "disabled" -> "自己醒开关没开"
        "quiet" -> "现在是深夜不扰时段"
        "limit" -> "今天醒的次数到上限了"
        "engine-not-ready" -> "本地引擎还没就绪"
        "thinking" -> "她正在回你消息"
        "foreground" -> "你正在用它，不打扰"
        "recent-user" -> "你刚说过话，等 5 分钟再说"
        "interval" -> "还没到下次醒的时间"
        else -> reason
    }

    private suspend fun doWake(c: Context): String {
        val st = EngineManager.get(c).state.value
        val client = EngineClient("http://127.0.0.1:" + st.port)
        client.updateToken(st.token)
        client.syncAuth()
        val store = ChatStore(Prefs.of(c))
        var sid = store.sessionId()
        val actual = client.createSession(sid)
        if (actual.isNotBlank() && actual != sid) {
            sid = actual
            store.setSession(actual)
        }
        var seq = store.lastSeq()
        var guard = 0
        while (guard++ < 5) {
            val tail = client.fetchEvents(sid, seq)
            if (tail.maxSeq <= seq) break
            seq = tail.maxSeq
            store.storeLastSeq(seq)
        }
        val sentBase = seq
        val text = statusLine(c)
        // 先落一条 system 气泡（不是用户消息），再发 prompt
        runCatching {
            val msgs = store.loadMessages().toMutableList()
            val id = (msgs.maxOfOrNull { it.id } ?: 0L) + 1
            msgs.add(Msg(id, false, text, Mock.nowTime(), kind = "system", epoch = System.currentTimeMillis()))
            store.saveMessages(msgs)
        }
        client.sendPrompt(sid, text)
        var reply = ""
        var lastActivity = System.currentTimeMillis()
        var sawTurn = false
        val deadline = System.currentTimeMillis() + 120_000
        while (System.currentTimeMillis() < deadline) {
            delay(800)
            if (cancelRequested(c)) {
                appendLog(c, "skip:cancelled", "wake", 0)
                return "被打断了：你先说话了"
            }
            val page = client.fetchEvents(sid, seq)
            if (page.maxSeq > seq) {
                seq = page.maxSeq
                store.storeLastSeq(seq)
            }
            val fresh = page.messages.filter { it.seq > sentBase }
            if (fresh.isNotEmpty()) {
                sawTurn = true
                lastActivity = System.currentTimeMillis()
            }
            fresh.forEach { ev ->
                if (ev.kind == "text" && ev.text.isNotBlank()) reply = Sanitize.text(ev.text)
            }
            if (page.turnEnded && sawTurn) break
            if (System.currentTimeMillis() - lastActivity > 60_000) break
        }
        val out = if (reply.isBlank()) "（她这次没说话）" else reply
        runCatching {
            val msgs = store.loadMessages().toMutableList()
            val id = (msgs.maxOfOrNull { it.id } ?: 0L) + 1
            msgs.add(
                Msg(
                    id,
                    false,
                    out,
                    Mock.nowTime(),
                    kind = "text",
                    epoch = System.currentTimeMillis(),
                ),
            )
            store.saveMessages(msgs)
        }
        prefs(c).edit().putLong(KEY_LAST_AT, System.currentTimeMillis()).apply()
        bumpToday(c, reply.length)
        appendLog(c, "ok", "wake", reply.length)
        ChatLog.append(c, "wake: " + reply.take(80))
        return if (reply.isBlank()) "醒了，但她没说话" else "醒了：" + reply.take(40)
    }
}

/** 自唤醒 Worker：15 分钟粒度（Doze 下可能延迟，不保证实时）。 */
class SelfWakeWorker(
    appContext: Context,
    params: androidx.work.WorkerParameters,
) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result {
        runCatching { SelfWake.runOnce(applicationContext) }
        return Result.success()
    }
}
