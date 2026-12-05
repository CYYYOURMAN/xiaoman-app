package com.xiaoman.app.engine

import android.util.Log
import org.json.JSONObject
import java.io.InputStream
import java.net.Socket
import java.security.SecureRandom
import java.util.Base64
import kotlin.concurrent.thread

/**
 * 极简 WebSocket 客户端（无第三方依赖）：连 `ws://127.0.0.1:<port>/api/remote.mux`，
 * 开一个 `$events` 逻辑流，把 downlink 帧回调给 App。
 *
 * 为什么手写：App 没有 okhttp 依赖，而 Batch3 的 goal/schedule/plan 审批依赖 WS 推送。
 * 帧只处理 text/ping/pong/close，够 `$events` 用。
 */
class EngineWsClient(
    private val host: String,
    private val port: Int,
    private val cookieProvider: () -> String?,
    private val onFrame: (JSONObject) -> Unit,
    private val onStatus: (Boolean) -> Unit,
    private val onError: (String) -> Unit = {},
) {
    @Volatile private var socket: Socket? = null
    @Volatile private var running = false
    private var worker: Thread? = null

    fun start() {
        if (running) return
        running = true
        worker = thread(name = "xm-ws", isDaemon = true) { reconnectLoop() }
    }

    fun stop() {
        running = false
        val s = socket
        socket = null
        runCatching { s?.close() }
        onStatus(false)
    }

    private fun reconnectLoop() {
        var backoff = 1000L
        while (running) {
            try {
                connectAndRead()
                backoff = 1000L
            } catch (t: Throwable) {
                val message = t.message ?: t.javaClass.simpleName
                Log.w(TAG, "ws 连接断开：" + message)
                onError(message)
            }
            onStatus(false)
            if (!running) break
            try {
                Thread.sleep(backoff)
            } catch (interrupted: InterruptedException) {
                break
            }
            if (running) backoff = (backoff * 2).coerceAtMost(15000L)
        }
    }

    private fun connectAndRead() {
        val ck = cookieProvider() ?: throw IllegalStateException("还没登录引擎（无 cookie）")
        val s = Socket(host, port)
        s.soTimeout = 0
        val key = Base64.getEncoder().encodeToString(ByteArray(16).also { SecureRandom().nextBytes(it) })
        val request = "GET /api/remote.mux HTTP/1.1\r\n" +
            "Host: " + host + ":" + port + "\r\n" +
            "Upgrade: websocket\r\nConnection: Upgrade\r\n" +
            "Sec-WebSocket-Key: " + key + "\r\nSec-WebSocket-Version: 13\r\n" +
            "Cookie: " + ck + "\r\n\r\n"
        s.getOutputStream().write(request.toByteArray(Charsets.UTF_8))
        s.getOutputStream().flush()
        val input = s.getInputStream()
        val head = readHttpHead(input)
        if (!head.contains(" 101 ")) throw IllegalStateException("WS 升级失败：" + head.lineSequence().firstOrNull())
        socket = s
        onStatus(true)
        sendText(s, "{\"type\":\"open\",\"streamId\":\"events\",\"endpoint\":\"\$events\",\"payload\":{\"args\":{}}}")
        sendText(s, "{\"type\":\"open\",\"streamId\":\"mcp\",\"endpoint\":\"mcpManager/watch\",\"payload\":{\"args\":{}}}")
        val pinger = thread(name = "xm-ws-ping", isDaemon = true) {
            while (running && socket === s) {
                runCatching { sendFrame(s, 0x9, ByteArray(0)) }
                try {
                    Thread.sleep(8000)
                } catch (interrupted: InterruptedException) {
                    break
                }
            }
        }
        try {
            readFrames(s, input)
        } finally {
            runCatching { s.close() }
            if (socket === s) socket = null
            pinger.interrupt()
        }
    }

    private fun readFrames(socket: Socket, input: InputStream) {
        while (running) {
            val b0 = input.read()
            if (b0 < 0) return
            val b1 = input.read()
            if (b1 < 0) return
            val opcode = b0 and 0x0f
            val masked = (b1 and 0x80) != 0
            var length = (b1 and 0x7f).toLong()
            if (length == 126L) {
                length = ((input.read() shl 8) or input.read()).toLong()
            } else if (length == 127L) {
                var value = 0L
                for (i in 0 until 8) value = (value shl 8) or input.read().toLong()
                length = value
            }
            if (length > 4L * 1024 * 1024) throw IllegalStateException("WS 帧过大：" + length)
            val mask = if (masked) ByteArray(4).also { input.read(it) } else null
            val payload = ByteArray(length.toInt())
            var read = 0
            while (read < payload.size) {
                val n = input.read(payload, read, payload.size - read)
                if (n < 0) return
                read += n
            }
            if (mask != null) {
                for (i in payload.indices) payload[i] = (payload[i].toInt() xor mask[i % 4].toInt()).toByte()
            }
            when (opcode) {
                0x1 -> {
                    val text = String(payload, Charsets.UTF_8)
                    runCatching { onFrame(JSONObject(text)) }
                        .onFailure { Log.w(TAG, "WS 帧不是 JSON：" + text.take(120)) }
                }
                0x9 -> runCatching { sendFrame(socket, 0xA, payload) }
                0xA -> Unit
                0x8 -> return
                else -> Unit
            }
        }
    }

    private fun readHttpHead(input: InputStream): String {
        val buffer = StringBuilder()
        while (buffer.length < 16 * 1024) {
            val b = input.read()
            if (b < 0) break
            buffer.append(b.toChar())
            if (buffer.endsWith("\r\n\r\n")) break
        }
        return buffer.toString()
    }

    private fun sendText(socket: Socket, text: String) = sendFrame(socket, 0x1, text.toByteArray(Charsets.UTF_8))

    private fun sendFrame(socket: Socket, opcode: Int, payload: ByteArray) {
        val random = ByteArray(4).also { SecureRandom().nextBytes(it) }
        val out = socket.getOutputStream()
        val header = ArrayList<Byte>(10)
        header.add((0x80 or (opcode and 0x0f)).toByte())
        when {
            payload.size < 126 -> header.add((0x80 or payload.size).toByte())
            payload.size < 65536 -> {
                header.add((0x80 or 126).toByte())
                header.add((payload.size shr 8).toByte())
                header.add((payload.size and 0xff).toByte())
            }
            else -> {
                header.add((0x80 or 127).toByte())
                for (i in 7 downTo 0) header.add(((payload.size.toLong() shr (8 * i)) and 0xff).toByte())
            }
        }
        random.forEach { header.add(it) }
        val frame = ByteArray(header.size + payload.size)
        header.forEachIndexed { index, value -> frame[index] = value }
        for (i in payload.indices) {
            frame[header.size + i] = (payload[i].toInt() xor random[i % 4].toInt()).toByte()
        }
        out.write(frame)
        out.flush()
    }

    private companion object {
        private const val TAG = "XmWs"
    }
}
