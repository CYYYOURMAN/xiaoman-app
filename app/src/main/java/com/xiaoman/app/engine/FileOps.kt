package com.xiaoman.app.engine

import java.io.InputStream
import java.io.OutputStream

/** 引擎/插件解包共用的流操作（原 EngineInstaller / PluginManager 各有一份，合并）。 */
internal object FileOps {
    /** 从 input 精确读满 length 字节；允许 offset/length 读写部分缓冲区。 */
    fun readFully(input: InputStream, buffer: ByteArray, offset: Int, length: Int): Boolean {
        var read = 0
        while (read < length) {
            val n = input.read(buffer, offset + read, length - read)
            if (n < 0) break
            read += n
        }
        return read == length
    }

    /** 读满 length 或到 EOF 为止；只要读到 >0 字节就算 true（PluginManager 原语义）。 */
    fun readFullyAllowPartial(input: InputStream, buffer: ByteArray, offset: Int, length: Int): Boolean {
        var read = 0
        while (read < length) {
            val n = input.read(buffer, offset + read, length - read)
            if (n < 0) return read > 0
            read += n
        }
        return true
    }

    /** 从 input 精确拷 count 字节到 output；count=Long.MAX_VALUE 表示拷到 EOF。 */
    fun copyExactly(input: InputStream, output: OutputStream, count: Long) {
        val buffer = ByteArray(64 * 1024)
        var remaining = count
        while (remaining > 0) {
            val want = minOf(remaining, buffer.size.toLong()).toInt()
            val n = input.read(buffer, 0, want)
            if (n < 0) break
            output.write(buffer, 0, n)
            remaining -= n
        }
    }
}
