package com.xiaoman.app

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

/**
 * 对话本地持久化（SharedPreferences + JSON，无第三方依赖）。
 *
 * 存三样东西：消息列表、DSH 会话 id、已经消费到的 session/events seq。
 * 重启 App 后消息直接回放本地历史；seq 保证再次进入同一个会话不会重复/漏消息。
 */
class ChatStore(private val prefs: SharedPreferences) {

    fun loadMessages(): List<Msg> {
        val raw = prefs.getString(KEY_MESSAGES, null) ?: return emptyList()
        return runCatching {
            val array = JSONArray(raw)
            (0 until array.length()).mapNotNull { index ->
                val item = array.optJSONObject(index) ?: return@mapNotNull null
                val text = item.optString("text", "")
                if (text.isEmpty()) return@mapNotNull null
                val imgs = item.optJSONArray("images")?.let { arr ->
                    (0 until arr.length()).mapNotNull { i -> arr.optString(i).takeIf { it.isNotBlank() } }
                }.orEmpty()
                Msg(
                    id = item.optLong("id", index.toLong()),
                    fromMe = item.optBoolean("fromMe", false),
                    text = text,
                    time = item.optString("time", ""),
                    error = item.optBoolean("error", false),
                    image = item.optString("image", "").ifBlank { imgs.firstOrNull() },
                    kind = item.optString("kind", "text").ifBlank { "text" },
                    detail = item.optString("detail", ""),
                    images = imgs,
                    callId = item.optString("callId", ""),
                )
            }
        }.getOrDefault(emptyList())
    }

    fun saveMessages(messages: List<Msg>) {
        val array = JSONArray()
        messages.forEach { message ->
            array.put(
                JSONObject()
                    .put("id", message.id)
                    .put("fromMe", message.fromMe)
                    .put("text", Sanitize.text(message.text))
                    .put("time", message.time)
                    .put("error", message.error)
                    .put("image", message.image ?: "")
                    .put("kind", message.kind)
                    .put("detail", message.detail)
                    .put("images", org.json.JSONArray(message.images))
                    .put("callId", message.callId),
            )
        }
        prefs.edit().putString(KEY_MESSAGES, array.toString()).apply()
    }

    /** 清空本地消息（设置 → 数据 → 清空对话）。 */
    fun clearMessages() {
        prefs.edit().remove(KEY_MESSAGES).apply()
    }

    /** 本地对话会话 id；第一次生成并落盘，引擎侧会话删了也不会换（发消息时会自动重建）。 */
    fun sessionId(): String {
        val existing = prefs.getString(KEY_SESSION, null)
        if (!existing.isNullOrBlank()) return existing
        return UUID.randomUUID().toString().also { prefs.edit().putString(KEY_SESSION, it).apply() }
    }

    /** 引擎侧给了新的会话 id（旧 id 不可复用）时切换本地记录。 */
    fun setSession(id: String) {
        prefs.edit().putString(KEY_SESSION, id).putLong(KEY_SEQ, 0L).apply()
    }

    fun resetSession(): String {
        val next = UUID.randomUUID().toString()
        prefs.edit().putString(KEY_SESSION, next).putLong(KEY_SEQ, 0L).apply()
        return next
    }

    fun lastSeq(): Long = prefs.getLong(KEY_SEQ, 0L)

    fun storeLastSeq(seq: Long) {
        prefs.edit().putLong(KEY_SEQ, seq).apply()
    }

    companion object {
        private const val KEY_MESSAGES = "chat.messages.v1"
        private const val KEY_SESSION = "chat.sessionId.v1"
        private const val KEY_SEQ = "chat.seq.v1"
    }
}

/**
 * 对话链路日志（files/logs/chat.log）：发出去的 prompt、引擎回来的原文、错误原因。
 * 本 ROM logcat 没有输出，验真引擎回复时用 adb run-as 读这个文件。
 */
object ChatLog {
    private val format = SimpleDateFormat("MM-dd HH:mm:ss", Locale.US)

    fun append(context: Context, line: String) {
        runCatching {
            val dir = File(context.filesDir, "logs")
            dir.mkdirs()
            File(dir, "chat.log").appendText(format.format(Date()) + " " + line + "\n")
        }
    }
}
