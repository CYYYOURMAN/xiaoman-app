package com.xiaoman.app.engine

import android.content.Context
import android.system.Os
import android.util.Log
import java.io.BufferedInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.io.RandomAccessFile
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.util.zip.GZIPInputStream
import java.util.zip.ZipInputStream

/**
 * 首次启动解包器：把 APK assets 里的三件引擎资产铺到 filesDir（Termux $PREFIX 布局），
 * 并做两件集成期必须做的事：
 *   1. 处理 bootstrap SYMLINKS.txt / node LINKS.txt（Java zip 不保留软链，自己建）；
 *   2. 全等/文本路径重写（com.termux → com.xiaoman.app），只动 App 私有目录里的副本，
 *      资产文件本身保持上游原样。
 *
 * 幂等：全部完成后写 marker；中途被杀掉下次启动会重做（覆盖写），不会留下半套引擎。
 */
class EngineInstaller(private val context: Context) {

    data class Stats(
        val bootstrapLinks: Int,
        val nodeLinks: Int,
        val engineEntries: Int,
        val elfRewritten: Int,
        val elfScanned: Int,
        val textRewritten: Int,
        val textScanned: Int,
    )

    private val bootstrapPattern = EngineConfig.TERMUX_PREFIX.toByteArray(StandardCharsets.ISO_8859_1)
    private val elfReplacement = EngineConfig.ELF_PREFIX.toByteArray(StandardCharsets.ISO_8859_1)
    private val textReplacement = EngineConfig.TEXT_PREFIX.toByteArray(StandardCharsets.ISO_8859_1)

    @Volatile
    var lastStats: Stats? = null
        private set

    fun isInstalled(): Boolean {
        val marker = markerFile()
        return marker.isFile && marker.readText().trim() == markerValue()
    }

    /** 首次解包 + 重写 + 原生绑定安装。progress(阶段描述, 0..100)。 */
    fun install(progress: (String, Int) -> Unit) {
        val filesDir = EngineConfig.filesDir(context)
        EngineConfig.prefixDir(context).mkdirs()
        EngineConfig.engineDir(context).mkdirs()
        EngineConfig.homeDir(context).mkdirs()
        EngineConfig.tmpDir(context).mkdirs()
        EngineConfig.logDir(context).mkdirs()
        check(filesDir.canWrite()) { "filesDir 不可写: ${filesDir.absolutePath}" }

        progress("解压 Termux 基础环境", 1)
        val bootstrapLinks = extractZip(
            assetName = EngineConfig.ASSET_BOOTSTRAP,
            dest = EngineConfig.prefixDir(context),
            linksEntryName = "SYMLINKS.txt",
            skipBinEntries = true,
        )
        progress("解压 Node 运行时", 18)
        val nodeLinks = extractZip(
            assetName = EngineConfig.ASSET_NODE,
            dest = EngineConfig.prefixDir(context),
            linksEntryName = "LINKS.txt",
            skipBinEntries = true,
        )
        val createdBootstrap = applyBootstrapSymlinks(bootstrapLinks)
        val createdNode = applyNodeLinks(nodeLinks)
        EngineConfig.ensureBinLinks(context)
        Log.i(TAG, "bootstrap symlinks=$createdBootstrap node symlinks=$createdNode")

        progress("解压 DSH 引擎依赖树", 32)
        val engineEntries = extractEngine { pct ->
            progress("解压 DSH 引擎依赖树", 32 + pct * 52 / 100)
        }

        progress("重写引擎路径（ELF 等长 27 字节）", 86)
        val rewrite = rewritePrefix { pct ->
            progress("重写引擎路径（ELF 等长 27 字节）", 86 + pct * 9 / 100)
        }

        progress("安装 Android 原生绑定", 96)
        installNativeAddon()

        lastStats = Stats(
            bootstrapLinks = createdBootstrap,
            nodeLinks = createdNode,
            engineEntries = engineEntries,
            elfRewritten = rewrite.first,
            elfScanned = rewrite.second,
            textRewritten = rewrite.third,
            textScanned = rewrite.fourth,
        )
        markerFile().writeText(markerValue())
        Log.i(
            TAG,
            "install complete: bootstrapLinks=$createdBootstrap nodeLinks=$createdNode " +
                "engineEntries=$engineEntries elf=${rewrite.first}/${rewrite.second} " +
                "text=${rewrite.third}/${rewrite.fourth}",
        )
        progress("引擎资产就绪", 100)
    }

    fun statsLine(): String {
        val s = lastStats ?: return "本次未解包（marker 命中）"
        return "软链 bootstrap=${s.bootstrapLinks} node=${s.nodeLinks}；" +
            "tar 条目=${s.engineEntries}；ELF 重写=${s.elfRewritten}/${s.elfScanned}；" +
            "文本重写=${s.textRewritten}/${s.textScanned}"
    }

    // ---------------------------------------------------------------- marker

    private fun markerFile(): File = File(EngineConfig.filesDir(context), ".engine-install")

    private fun markerValue(): String {
        val sizes = listOf(
            EngineConfig.ASSET_BOOTSTRAP,
            EngineConfig.ASSET_NODE,
            EngineConfig.ASSET_ENGINE,
            EngineConfig.ASSET_NATIVE_ADDON,
        ).joinToString(":") { assetLength(it).toString() }
        return "v${EngineConfig.INSTALL_VERSION}:$sizes"
    }

    private fun assetLength(assetName: String): Long = try {
        context.assets.openFd(assetName).use { it.length }
    } catch (t: Throwable) {
        0L
    }

    // ------------------------------------------------------------- zip 解包

    /**
     * 解压 zip 到 dest。软件链清单条目（SYMLINKS.txt/LINKS.txt）不落盘，内容返回给调用方处理。
     * zip 条目名直接相对 \$PREFIX（bootstrap 是 bin/、lib/，不是 usr/）。
     */
    private fun extractZip(assetName: String, dest: File, linksEntryName: String, skipBinEntries: Boolean = false): String? {
        var links: String? = null
        context.assets.open(assetName).use { raw ->
            ZipInputStream(BufferedInputStream(raw, BUFFER)).use { zip ->
                var entry = zip.nextEntry
                while (entry != null) {
                    val name = entry.name
                    when {
                        entry.isDirectory || name.endsWith("/") -> File(dest, name).mkdirs()
                        skipBinEntries && name.startsWith("bin/") -> Unit
                        name == linksEntryName -> links = readEntryText(zip)
                        else -> {
                            val out = safeChild(dest, name)
                            out.parentFile?.mkdirs()
                            FileOutputStream(out).use { fos -> FileOps.copyExactly(zip, fos, Long.MAX_VALUE) }
                        }
                    }
                    zip.closeEntry()
                    entry = zip.nextEntry
                }
            }
        }
        Log.i(TAG, "unzip $assetName -> ${dest.absolutePath}")
        return links
    }

    private fun readEntryText(input: InputStream): String {
        val bytes = readAll(input)
        return String(bytes, StandardCharsets.UTF_8)
    }

    // ------------------------------------------------------------- 软链处理

    /** bootstrap SYMLINKS.txt：每行 `target←link`，target 可能带 Termux 绝对前缀。 */
    private fun applyBootstrapSymlinks(content: String?): Int {
        if (content == null) return 0
        val prefix = EngineConfig.prefixDir(context)
        var created = 0
        var failed = 0
        content.lineSequence().forEach { rawLine ->
            val line = rawLine.trimEnd('\r')
            val sep = line.indexOf('\u2190')
            if (sep <= 0) return@forEach
            var target = line.substring(0, sep)
            var link = line.substring(sep + 1).trim()
            if (link.isEmpty()) return@forEach
            if (link.startsWith("./bin/") || link.startsWith("bin/")) return@forEach
            target = target.replace(EngineConfig.TERMUX_PREFIX, prefix.absolutePath)
            link = when {
                link.startsWith("./") -> link.substring(2)
                link.startsWith(EngineConfig.TERMUX_PREFIX) ->
                    link.removePrefix(EngineConfig.TERMUX_PREFIX).removePrefix("/usr/")
                else -> link
            }
            val linkFile = safeChild(prefix, link)
            linkFile.parentFile?.mkdirs()
            linkFile.delete()
            try {
                Os.symlink(target, linkFile.absolutePath)
                created++
            } catch (t: Throwable) {
                failed++
                Log.w(TAG, "bootstrap symlink failed: $link -> $target: ${t.message}")
            }
        }
        if (failed > 0) Log.w(TAG, "bootstrap symlinks failed: $failed")
        return created
    }

    /** node LINKS.txt：每行 `<相对链接路径> <相对目标>`，目标是相对链接所在目录。 */
    private fun applyNodeLinks(content: String?): Int {
        if (content == null) return 0
        val prefix = EngineConfig.prefixDir(context)
        var created = 0
        var failed = 0
        content.lineSequence().forEach { rawLine ->
            val line = rawLine.trim()
            if (line.isEmpty()) return@forEach
            val parts = line.split(Regex("\\s+"))
            if (parts.size != 2) return@forEach
            val linkFile = safeChild(prefix, parts[0])
            linkFile.parentFile?.mkdirs()
            linkFile.delete()
            try {
                Os.symlink(parts[1], linkFile.absolutePath)
                created++
            } catch (t: Throwable) {
                failed++
                Log.w(TAG, "node symlink failed: ${parts[0]} -> ${parts[1]}: ${t.message}")
            }
        }
        if (failed > 0) Log.w(TAG, "node symlinks failed: $failed")
        return created
    }

    // ---------------------------------------------------------- engine.tar.gz

    /**
     * 手写 POSIX ustar 解析：只认 typeFlag '0' 文件 / '5' 目录，路径 = prefix(155)+name(100)。
     * 与 scripts/assets/lib/check-engine-ustar.py 的设备侧规则保持一致。
     */
    private fun extractEngine(onPercent: (Int) -> Unit): Int {
        val dest = EngineConfig.engineDir(context)
        val header = ByteArray(512)
        val buffer = ByteArray(BUFFER)
        var entries = 0
        var totalBytes = 0L
        context.assets.open(EngineConfig.ASSET_ENGINE).use { raw ->
            GZIPInputStream(BufferedInputStream(raw, BUFFER), BUFFER).use { gz ->
                while (true) {
                    if (!FileOps.readFully(gz, header, 0, 512)) break
                    if (header.all { it == 0.toByte() }) break
                    val name = cString(header, 0, 100)
                    val size = parseOctal(header, 124, 12)
                    val typeFlag = header[156].toInt().toChar()
                    val magic = cString(header, 257, 6)
                    val prefix = if (magic.startsWith("ustar")) cString(header, 345, 155) else ""
                    val path = if (prefix.isNotEmpty()) "$prefix/$name" else name
                    when (typeFlag) {
                        '5' -> File(dest, path).mkdirs()
                        '0' -> {
                            val out = safeChild(dest, path)
                            out.parentFile?.mkdirs()
                            FileOutputStream(out).use { fos -> FileOps.copyExactly(gz, fos, size) }
                        }
                        else -> readAll(gz, size)
                    }
                    val padding = ((512 - (size % 512)) % 512).toInt()
                    if (padding > 0) readAll(gz, padding.toLong())
                    totalBytes += 512 + size + padding
                    entries++
                    if (entries % 200 == 0) {
                        onPercent((totalBytes * 100 / (ENGINE_UNCOMPRESSED_ESTIMATE)).toInt().coerceIn(0, 100))
                    }
                }
            }
        }
        onPercent(100)
        Log.i(TAG, "engine tar: $entries entries, $totalBytes bytes")
        return entries
    }

    // ------------------------------------------------------------ 路径重写

    /**
     * 遍历 \$PREFIX：ELF 做 27→27 字节等长替换（不改文件大小，RUMPATH 失效但运行时靠
     * LD_LIBRARY_PATH）；文本文件做 27→36 字节替换（shebang / 配置里的绝对路径）。
     */
    private fun rewritePrefix(onPercent: (Int) -> Unit): RewriteStats {
        val prefix = EngineConfig.prefixDir(context)
        val files = ArrayList<File>(1200)
        prefix.walkTopDown().forEach { file ->
            if (file.isFile && !Files.isSymbolicLink(file.toPath()) && file.length() > 0) {
                files.add(file)
            }
        }
        var elfScanned = 0
        var elfRewritten = 0
        var textScanned = 0
        var textRewritten = 0
        files.forEachIndexed { index, file ->
            try {
                if (isElf(file)) {
                    elfScanned++
                    if (rewriteElfInPlace(file)) elfRewritten++
                } else if (file.length() <= MAX_TEXT_BYTES) {
                    textScanned++
                    if (rewriteTextFile(file)) textRewritten++
                }
            } catch (t: Throwable) {
                Log.w(TAG, "rewrite failed: ${file.absolutePath}: ${t.message}")
            }
            if (index % 16 == 0) onPercent(index * 100 / files.size.coerceAtLeast(1))
        }
        onPercent(100)
        Log.i(TAG, "rewrite: elf $elfRewritten/$elfScanned, text $textRewritten/$textScanned")
        return RewriteStats(elfRewritten, elfScanned, textRewritten, textScanned)
    }

    private fun isElf(file: File): Boolean {
        if (file.length() < 4) return false
        FileInputStream(file).use { input ->
            val magic = ByteArray(4)
            if (!FileOps.readFully(input, magic, 0, 4)) return false
            return magic[0] == 0x7f.toByte() && magic[1] == 'E'.code.toByte() &&
                magic[2] == 'L'.code.toByte() && magic[3] == 'F'.code.toByte()
        }
    }

    private fun rewriteElfInPlace(file: File): Boolean {
        val offsets = ArrayList<Long>(4)
        val chunk = 1 shl 20
        val overlap = bootstrapPattern.size - 1
        val buffer = ByteArray(chunk + overlap)
        FileInputStream(file).use { input ->
            var carry = 0
            var base = 0L
            while (true) {
                val read = readUpTo(input, buffer, carry, chunk)
                if (read <= 0) break
                val total = carry + read
                var i = 0
                while (i <= total - bootstrapPattern.size) {
                    var matched = true
                    var j = 0
                    while (j < bootstrapPattern.size) {
                        if (buffer[i + j] != bootstrapPattern[j]) {
                            matched = false
                            break
                        }
                        j++
                    }
                    if (matched) {
                        offsets.add(base + i)
                        i += bootstrapPattern.size
                    } else {
                        i++
                    }
                }
                val keep = minOf(overlap, total)
                System.arraycopy(buffer, total - keep, buffer, 0, keep)
                base += (total - keep).toLong()
                carry = keep
            }
        }
        if (offsets.isEmpty()) return false
        RandomAccessFile(file, "rw").use { raf ->
            for (offset in offsets) {
                raf.seek(offset)
                raf.write(elfReplacement)
            }
        }
        return true
    }

    private fun rewriteTextFile(file: File): Boolean {
        val bytes = file.readBytes()
        if (!indexOf(bytes, bootstrapPattern, 0)) return false
        val text = String(bytes, StandardCharsets.ISO_8859_1)
        val pattern = String(bootstrapPattern, StandardCharsets.ISO_8859_1)
        if (!text.contains(pattern)) return false
        val replacement = String(textReplacement, StandardCharsets.ISO_8859_1)
        val rewritten = text.replace(pattern, replacement).toByteArray(StandardCharsets.ISO_8859_1)
        FileOutputStream(file).use { it.write(rewritten) }
        return true
    }

    // ------------------------------------------------------------- 原生绑定

    private fun installNativeAddon() {
        val target = EngineConfig.nativeAddonTarget(context)
        target.parentFile?.mkdirs()
        context.assets.open(EngineConfig.ASSET_NATIVE_ADDON).use { input ->
            FileOutputStream(target).use { output -> input.copyTo(output, BUFFER) }
        }
        target.setExecutable(true, false)
        check(target.isFile && target.length() > 0) { "原生绑定安装失败: ${target.absolutePath}" }
        Log.i(TAG, "native addon installed: ${target.length()} bytes -> ${target.absolutePath}")
    }

    // ---------------------------------------------------------------- 工具

    private data class RewriteStats(val first: Int, val second: Int, val third: Int, val fourth: Int)

    private fun safeChild(root: File, relative: String): File {
        require(!relative.startsWith("/") && !relative.contains("..")) { "非法资产路径: $relative" }
        return File(root, relative)
    }

    private fun cString(bytes: ByteArray, offset: Int, length: Int): String {
        var end = offset
        val limit = offset + length
        while (end < limit && bytes[end] != 0.toByte()) end++
        return String(bytes, offset, end - offset, StandardCharsets.UTF_8)
    }

    private fun parseOctal(bytes: ByteArray, offset: Int, length: Int): Long {
        var start = offset
        val limit = offset + length
        while (start < limit && (bytes[start] == ' '.code.toByte() || bytes[start] == 0.toByte())) start++
        var end = start
        while (end < limit && bytes[end] in '0'.code.toByte()..'7'.code.toByte()) end++
        if (end == start) return 0L
        var value = 0L
        for (i in start until end) value = value * 8 + (bytes[i] - '0'.code.toByte())
        return value
    }

    private fun readUpTo(input: InputStream, buffer: ByteArray, offset: Int, length: Int): Int {
        var read = 0
        while (read < length) {
            val n = input.read(buffer, offset + read, length - read)
            if (n < 0) break
            read += n
        }
        return read
    }

    private fun readAll(input: InputStream): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(BUFFER)
        while (true) {
            val read = input.read(buffer)
            if (read < 0) break
            out.write(buffer, 0, read)
        }
        return out.toByteArray()
    }

    private fun readAll(input: InputStream, count: Long) {
        val buffer = ByteArray(BUFFER)
        var remaining = count
        while (remaining > 0) {
            val want = minOf(remaining, buffer.size.toLong()).toInt()
            val read = input.read(buffer, 0, want)
            if (read < 0) break
            remaining -= read
        }
    }

    private fun indexOf(haystack: ByteArray, needle: ByteArray, from: Int): Boolean {
        if (haystack.size < needle.size) return false
        var i = from
        while (i <= haystack.size - needle.size) {
            var matched = true
            for (j in needle.indices) {
                if (haystack[i + j] != needle[j]) {
                    matched = false
                    break
                }
            }
            if (matched) return true
            i++
        }
        return false
    }

    private companion object {
        const val TAG = "XmEngine"
        const val BUFFER = 1 shl 16
        const val MAX_TEXT_BYTES = 16L * 1024 * 1024
        /** engine.bin 解包后的近似总量（249 MiB），只用于进度百分比。 */
        const val ENGINE_UNCOMPRESSED_ESTIMATE = 262_000_000L
    }
}
