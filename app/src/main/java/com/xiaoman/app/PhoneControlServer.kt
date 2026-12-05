package com.xiaoman.app

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import java.io.BufferedInputStream
import java.io.File
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.Base64
import kotlin.concurrent.thread

/**
 * 手机操控本地桥：只绑 127.0.0.1 的随机端口 + Bearer token（token 写 $DSH_HOME/phone-control.json 600）。
 * 小满通过 bash 工具调用 $PREFIX/bin/xm-phone → HTTP → 这里执行 PhoneControl，动作前后显示 ControlHud。
 */
object PhoneControlServer {
    private const val TAG = "XmPhone"

    private var serverSocket: ServerSocket? = null
    private var token: String = ""
    private var port: Int = 0
    private var hud: ControlHud? = null
    private var appContext: Context? = null
    @Volatile private var running = false
    @Volatile private var stopRequested = false
    private val main = Handler(Looper.getMainLooper())

    fun start(context: Context) {
        if (running) return
        appContext = context.applicationContext
        hud = ControlHud(appContext!!)
        try {
            val socket = ServerSocket(0, 16, InetAddress.getByName("127.0.0.1"))
            port = socket.localPort
            token = Base64.getUrlEncoder().withoutPadding().encodeToString(ByteArray(24).also { java.security.SecureRandom().nextBytes(it) })
            serverSocket = socket
            running = true
            writeConfig(context)
            thread(name = "xm-phone-bridge", isDaemon = true) { acceptLoop(socket) }
            Log.i(TAG, "phone bridge on 127.0.0.1:" + port)
        } catch (t: Throwable) {
            Log.w(TAG, "phone bridge 启动失败：" + t.message)
        }
    }

    fun stop() {
        running = false
        runCatching { serverSocket?.close() }
        serverSocket = null
    }

    private fun writeConfig(context: Context) {
        runCatching {
            val dir = File(context.filesDir, "home/.dsh")
            dir.mkdirs()
            val file = File(dir, "phone-control.json")
            file.writeText("{\"port\":" + port + ",\"token\":\"" + token + "\"}")
            file.setReadable(true, true)
            file.setWritable(true, true)
            runCatching { android.system.Os.chmod(file.absolutePath, 0x180 /* 0600 */) }
        }
    }

    private fun acceptLoop(socket: ServerSocket) {
        while (running) {
            try {
                val client = socket.accept()
                thread(isDaemon = true) { handle(client) }
            } catch (t: Throwable) {
                if (!running) break
                Log.w(TAG, "accept: " + t.message)
            }
        }
    }

    private fun handle(client: Socket) {
        client.use { c ->
            try {
                c.soTimeout = 10_000
                val input = BufferedInputStream(c.getInputStream())
                val head = readHead(input)
                if (head.isEmpty()) return
                val lines = head.split("\r\n")
                val requestLine = lines.firstOrNull().orEmpty()
                val parts = requestLine.split(" ")
                if (parts.size < 2) return
                val path = parts[1].substringBefore("?").trim('/')
                var auth = ""
                var contentLength = 0
                lines.drop(1).forEach { line ->
                    val idx = line.indexOf(":")
                    if (idx > 0) {
                        val key = line.substring(0, idx).trim().lowercase()
                        val value = line.substring(idx + 1).trim()
                        if (key == "authorization") auth = value
                        if (key == "content-length") contentLength = value.toIntOrNull() ?: 0
                    }
                }
                if (auth != "Bearer " + token) {
                    respond(c, 403, "{\"ok\":false,\"error\":\"bad token\"}")
                    return
                }
                val body = if (contentLength > 0) {
                    val bytes = ByteArray(contentLength.coerceAtMost(1_000_000))
                    var read = 0
                    while (read < bytes.size) {
                        val n = input.read(bytes, read, bytes.size - read)
                        if (n < 0) break
                        read += n
                    }
                    String(bytes, 0, read, Charsets.UTF_8)
                } else ""
                val result = if (path == "batch") executeBatch(body) else execute(path, body)
                respond(c, 200, result)
            } catch (t: Throwable) {
                runCatching { respond(c, 500, "{\"ok\":false,\"error\":\"" + (t.message ?: "?").replace("\"", "'") + "\"}") }
            }
        }
    }

    /** 批量执行：一次 HTTP 调用跑多步（tap/swipe/text/key/startApp/screenshot/sleep），返回每步结果。 */
    private fun executeBatch(body: String): String {
        val root = runCatching { org.json.JSONObject(body) }.getOrNull()
            ?: return """{"ok":false,"error":"bad batch json"}"""
        val steps = root.optJSONArray("steps")
            ?: return """{"ok":false,"error":"missing steps"}"""
        val results = org.json.JSONArray()
        var okAll = true
        for (i in 0 until steps.length()) {
            if (stopRequested) {
                results.put(org.json.JSONObject().put("ok", false).put("error", "stopped"))
                okAll = false
                break
            }
            val step = steps.optJSONObject(i) ?: continue
            val sleep = step.optLong("sleep", 0L)
            if (sleep > 0L) {
                Thread.sleep(sleep.coerceAtMost(5_000L))
                results.put(org.json.JSONObject().put("ok", true).put("sleep", sleep))
                continue
            }
            val action = step.optString("action")
            val args = org.json.JSONObject(step.toString())
            args.remove("action")
            val out = execute(action, args.toString())
            val obj = runCatching { org.json.JSONObject(out) }.getOrNull()
            val ok = obj?.optBoolean("ok", false) ?: false
            if (!ok) okAll = false
            results.put(obj ?: org.json.JSONObject().put("ok", false).put("error", "bad result"))
        }
        return """{"ok":$okAll,"results":$results}"""
    }

    private fun execute(path: String, body: String): String {
        val ctx = appContext ?: return "{\"ok\":false,\"error\":\"no context\"}"
        if (path == "stop") {
            stopRequested = true
            return "{\"ok\":true}"
        }
        stopRequested = false
        val args = runCatching { org.json.JSONObject(body.ifBlank { "{}" }) }.getOrDefault(org.json.JSONObject())
        val label = when (path) {
            "tap" -> "正在点屏幕（" + args.optInt("x") + ", " + args.optInt("y") + "）"
            "swipe" -> "正在滑动屏幕"
            "text" -> "正在输入文字"
            "key" -> "正在按 " + args.optString("code", "键")
            "startApp" -> "正在打开 " + args.optString("component", "应用")
            "screenshot" -> "正在截图"
            "currentActivity" -> "正在看当前界面"
            else -> "正在操作手机"
        }
        val shown = System.currentTimeMillis()
        hud?.show(label, 0, 1)
        try {
            val output = when (path) {
                "tap" -> PhoneControl.tap(args.optInt("x"), args.optInt("y"))
                "swipe" -> PhoneControl.swipe(args.optInt("x1"), args.optInt("y1"), args.optInt("x2"), args.optInt("y2"), args.optInt("durationMs", 300))
                "text" -> pasteText(ctx, args.optString("text"))
                "key" -> PhoneControl.key(validate(args.optString("code"), "[A-Z0-9_]+", "KEYCODE"))
                "startApp" -> PhoneControl.startApp(validate(args.optString("component"), "[A-Za-z0-9_.]+/[A-Za-z0-9_.$]+", "component"))
                "currentActivity" -> PhoneControl.currentActivity()
                "screenshot" -> {
                    val dir = File(ctx.filesDir, "phone-control").apply { mkdirs() }
                    val file = File(dir, "shot-" + System.currentTimeMillis() + ".png")
                    PhoneControl.exec("screencap -p " + file.absolutePath)
                    file.absolutePath
                }
                else -> return "{\"ok\":false,\"error\":\"unknown action: " + path + "\"}"
            }
            if (path == "screenshot") {
                return "{\"ok\":true,\"path\":\"" + output.replace("\\", "\\\\") + "\"}"
            }
            val escaped = output.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n")
            return "{\"ok\":true,\"output\":\"" + escaped.take(4000) + "\"}"
        } catch (t: Throwable) {
            return "{\"ok\":false,\"error\":\"" + (t.message ?: "?").replace("\"", "'") + "\"}"
        } finally {
            val elapsed = System.currentTimeMillis() - shown
            if (elapsed < 1400) Thread.sleep(1400 - elapsed)
            main.post { hud?.hide() }
        }
    }

    /** 中文输入：写剪贴板 + 发送粘贴键（KEYCODE_PASTE=279）。 */
    private fun pasteText(ctx: Context, text: String): String {
        if (text.isEmpty()) return "empty"
        val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        main.post { cm.setPrimaryClip(ClipData.newPlainText("xiaoman", text)) }
        Thread.sleep(350)
        PhoneControl.key("279")
        return "pasted:" + text
    }

    private fun validate(value: String, regex: String, what: String): String {
        if (!Regex(regex).matches(value)) throw IllegalArgumentException("非法 " + what + "：" + value)
        return value
    }

    private fun readHead(input: BufferedInputStream): String {
        val builder = StringBuilder()
        while (builder.length < 32 * 1024) {
            val b = input.read()
            if (b < 0) break
            builder.append(b.toChar())
            if (builder.endsWith("\r\n\r\n")) break
        }
        return builder.toString()
    }

    private fun respond(socket: Socket, code: Int, body: String) {
        val bytes = body.toByteArray(Charsets.UTF_8)
        val head = "HTTP/1.1 " + code + " OK\r\nContent-Type: application/json; charset=utf-8\r\nContent-Length: " + bytes.size + "\r\nConnection: close\r\n\r\n"
        socket.getOutputStream().write(head.toByteArray(Charsets.UTF_8))
        socket.getOutputStream().write(bytes)
        socket.getOutputStream().flush()
    }
}
