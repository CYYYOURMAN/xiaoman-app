package com.xiaoman.app

import android.content.Context
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * 双引擎同步 App 端（服务器 xiaoman-sync 8319）：
 * 备份/恢复 会话（sessions 目录下的 jsonl.zstd）、记忆（memory/MEMORY.md）、日记（memory/diary 目录下的 md）。
 * 冲突策略：last-writer-wins（上传/覆盖直接盖）。
 */
object SyncManager {

    data class SyncFile(val kind: String, val name: String, val file: File?)

    fun dshHome(context: Context): File = File(File(context.filesDir, "home"), ".dsh")
    fun sessionsDir(context: Context): File = File(dshHome(context), "sessions")
    fun memoryFile(context: Context): File = File(dshHome(context), "xiaoman/memory/MEMORY.md")
    fun diaryDir(context: Context): File = File(dshHome(context), "xiaoman/memory/diary")

    fun localFiles(context: Context): List<SyncFile> {
        val list = mutableListOf<SyncFile>()
        // 会话实际在 sessions/<workdir-hash>/<session-uuid>/session.v4.jsonl.zstd（子目录），
        // 必须递归扫；服务器文件名把路径分隔符扁平化成 "_"（8319 拒绝带 / 的 name）。
        sessionsDir(context).walkTopDown()
            .filter { it.isFile && it.name.endsWith(".jsonl.zstd") }
            .forEach { f ->
                val rel = f.relativeTo(sessionsDir(context)).path.replace(File.separatorChar, '_')
                list.add(SyncFile("session", rel, f))
            }
        val memory = memoryFile(context)
        if (memory.isFile) list.add(SyncFile("memory", "MEMORY.md", memory))
        diaryDir(context).listFiles()?.filter { it.isFile && it.name.endsWith(".md") }?.forEach {
            list.add(SyncFile("diary", it.name, it))
        }
        return list
    }

    /** 恢复目标：服务器上一份文件写到手机哪里。 */
    fun targetFile(context: Context, kind: String, name: String): File = when (kind) {
        "memory" -> memoryFile(context)
        "diary" -> File(diaryDir(context), name)
        else -> File(sessionsDir(context), name.replace('_', File.separatorChar))
    }

    // ---------- HTTP ----------
    private fun open(method: String, url: String, token: String, connectMs: Int = 8_000, readMs: Int = 60_000): HttpURLConnection {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.requestMethod = method
        conn.connectTimeout = connectMs
        conn.readTimeout = readMs
        conn.setRequestProperty("Authorization", "Bearer " + token)
        conn.setRequestProperty("User-Agent", "xiaoman-app/1.0")
        return conn
    }

    fun health(baseUrl: String): String {
        val conn = (URL(baseUrl.trimEnd('/') + "/api/health").openConnection() as HttpURLConnection)
        conn.connectTimeout = 8_000
        conn.readTimeout = 10_000
        conn.setRequestProperty("User-Agent", "xiaoman-app/1.0")
        return try {
            val code = conn.responseCode
            val body = (if (code == 200) conn.inputStream else conn.errorStream)?.bufferedReader()?.use { it.readText() }.orEmpty()
            if (code != 200) throw IllegalStateException("HTTP " + code + "：" + body.take(120))
            body
        } finally {
            conn.disconnect()
        }
    }

    fun upload(baseUrl: String, token: String, kind: String, name: String, bytes: ByteArray): String {
        val encodedName = URLEncoder.encode(name, "UTF-8")
        val url = baseUrl.trimEnd('/') + "/api/sync/upload?kind=" + kind + "&name=" + encodedName
        val conn = open("POST", url, token)
        return try {
            conn.doOutput = true
            conn.setRequestProperty("Content-Type", "application/octet-stream")
            conn.outputStream.use { it.write(bytes) }
            val code = conn.responseCode
            val body = (if (code == 200) conn.inputStream else conn.errorStream)?.bufferedReader()?.use { it.readText() }.orEmpty()
            if (code != 200) throw IllegalStateException("HTTP " + code + "：" + body.take(120))
            body
        } finally {
            conn.disconnect()
        }
    }

    /** 返回服务器上的文件列表：name + kind（响应形状做兼容解析）。 */
    fun list(baseUrl: String, token: String, kind: String): List<Pair<String, Long>> {
        val url = baseUrl.trimEnd('/') + "/api/sync/list?kind=" + kind
        val conn = open("GET", url, token)
        return try {
            val code = conn.responseCode
            val body = (if (code == 200) conn.inputStream else conn.errorStream)?.bufferedReader()?.use { it.readText() }.orEmpty()
            if (code != 200) throw IllegalStateException("HTTP " + code + "：" + body.take(120))
            parseList(body)
        } finally {
            conn.disconnect()
        }
    }

    private fun parseList(body: String): List<Pair<String, Long>> {
        val text = body.trim()
        if (text.isEmpty()) return emptyList()
        val result = mutableListOf<Pair<String, Long>>()
        runCatching {
            if (text.startsWith("[")) {
                val array = org.json.JSONArray(text)
                for (i in 0 until array.length()) {
                    val item = array.opt(i)
                    when (item) {
                        is String -> result.add(item to 0L)
                        is org.json.JSONObject -> result.add(item.optString("name", item.optString("key", "")) to item.optLong("size", 0L))
                    }
                }
            } else {
                val obj = org.json.JSONObject(text)
                val array = obj.optJSONArray("items") ?: obj.optJSONArray("files") ?: obj.optJSONArray("list")
                if (array != null) {
                    for (i in 0 until array.length()) {
                        val item = array.opt(i)
                        when (item) {
                            is String -> result.add(item to 0L)
                            is org.json.JSONObject -> result.add(item.optString("name", item.optString("key", "")) to item.optLong("size", 0L))
                        }
                    }
                }
            }
        }
        return result.filter { it.first.isNotBlank() }
    }

    fun download(baseUrl: String, token: String, kind: String, name: String): ByteArray {
        val encodedName = URLEncoder.encode(name, "UTF-8")
        val url = baseUrl.trimEnd('/') + "/api/sync/download?kind=" + kind + "&name=" + encodedName
        val conn = open("GET", url, token)
        return try {
            val code = conn.responseCode
            if (code != 200) {
                val body = conn.errorStream?.bufferedReader()?.use { it.readText() }.orEmpty()
                throw IllegalStateException("HTTP " + code + "：" + body.take(120))
            }
            conn.inputStream.use { it.readBytes() }
        } finally {
            conn.disconnect()
        }
    }
}
