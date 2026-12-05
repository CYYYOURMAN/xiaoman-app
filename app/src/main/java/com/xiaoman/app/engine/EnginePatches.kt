package com.xiaoman.app.engine

import android.content.Context
import java.io.File

/**
 * Android 运行时补丁（只改设备私有目录里的引擎副本，不动仓库 assets/engine.bin）：
 *
 *  DSH 0.2.2-rc.5 是给 Linux/macOS 写的，Android 上有两处原生差异会让「发消息」直接失败：
 *   1. 会话写租约用 @deepseek-ai/node-addon-system/flock（posix flock 原生绑定），
 *      Android 没有该平台的预编译包 → "flock is not supported on android-arm64"，回合第一步就挂。
 *      手机里每个 App 只跑一个 dsh 进程，官方 Browser Worker 也是把 flock 桩成立即成功
 *      （见 dsh-session-persistence-jsonl/src/lease.ts 注释）；这里等价处理。
 *   2. 新建会话日志用 hard link 发布（link(2)），Android 16 SELinux 对 App 私有目录禁硬链接
 *      → "EACCES: permission denied, link ...session.v4.jsonl.zstd.tmp"。
 *      单进程下改用「独占复制」（COPYFILE_EXCL，目标已存在仍报 EEXIST，语义与 link 一致）。
 *
 * 另外把 files/engine.env 里允许的变量合并进 DSH_HOME/.env（模型密钥走这条，见 EngineManager）。
 * 全部幂等：每次启动检查标记，已打过就跳过；引擎资产重新解包后会自动重打。
 */
object EnginePatches {

    private const val FLOCK_MARKER = "xiaoman-android-flock-stub"
    private const val LINK_MARKER = "__xmLinkCompat"

    /** Android 上 POSIX flock 不可用；单进程引擎等价于「永远拿到锁」。 */
    private val FLOCK_STUB = "" +
        "/** xiaoman-android-flock-stub: single-process dsh on Android, same stance as the official browser worker. */\n" +
        "export async function tryLockExclusive(fd) { return }\n"

    private const val LINK_CALL_1 = "\t\tawait link(tmp, finalPath);"
    private const val LINK_CALL_2 = "\t\tawait internals.fs.link(staged, currentPath);"

    private val LINK_HELPER = "\n" +
        "/**\n" +
        " * __xmLinkCompat: Android SELinux denies hard links under app data, so publish with an\n" +
        " * exclusive copy. One dsh process per App keeps the same exclusion guarantee as link().\n" +
        " */\n" +
        "async function __xmLinkCompat(existingPath, newPath) {\n" +
        "\tconst fsp = await import(\"node:fs/promises\");\n" +
        "\tconst fs = await import(\"node:fs\");\n" +
        "\tawait fsp.copyFile(existingPath, newPath, fs.constants.COPYFILE_EXCL);\n" +
        "}\n"

    data class PatchResult(val applied: List<String>, val skipped: List<String>)

    fun apply(context: Context, log: (String) -> Unit): PatchResult {
        val engineDir = EngineConfig.engineDir(context)
        val applied = mutableListOf<String>()
        val skipped = mutableListOf<String>()

        // 1) flock 桩
        val flock = File(engineDir, "node_modules/@deepseek-ai/node-addon-system/lib/flock.js")
        when {
            !flock.isFile -> skipped.add("flock(缺文件)")
            else -> {
                val text = runCatching { flock.readText() }.getOrDefault("")
                if (text.contains(FLOCK_MARKER)) {
                    skipped.add("flock(已打)")
                } else {
                    runCatching { flock.writeText(FLOCK_STUB) }
                        .onSuccess { applied.add("flock") }
                        .onFailure { log("flock 补丁失败：" + it.message) }
                }
            }
        }

        // 2) hard link → 独占复制
        val persistence = File(
            engineDir,
            "node_modules/@deepseek-ai/dsh-session-persistence-jsonl/lib/index.js",
        )
        when {
            !persistence.isFile -> skipped.add("hardlink(缺文件)")
            else -> {
                val text = runCatching { persistence.readText() }.getOrDefault("")
                when {
                    text.contains(LINK_MARKER) -> skipped.add("hardlink(已打)")
                    !text.contains(LINK_CALL_1) || !text.contains(LINK_CALL_2) -> {
                        skipped.add("hardlink(入口未命中)")
                        log("hardlink 补丁跳过：persistence 入口未命中（引擎版本可能变了）")
                    }
                    else -> {
                        val patched = text
                            .replace(LINK_CALL_1, "\t\tawait __xmLinkCompat(tmp, finalPath);")
                            .replace(LINK_CALL_2, "\t\tawait __xmLinkCompat(staged, currentPath);")
                            .trimEnd() + "\n" + LINK_HELPER
                        runCatching { persistence.writeText(patched) }
                            .onSuccess { applied.add("hardlink") }
                            .onFailure { log("hardlink 补丁失败：" + it.message) }
                    }
                }
            }
        }
        return PatchResult(applied, skipped)
    }

    // ------------------------------------------------------------------ DSH .env

    /** engine.env 里允许写进 DSH .env 的变量（bootstrap-only 的名字会被 dsh 拒绝启动）。 */
    private val ALLOWED_ENV = setOf("DEEPSEEK_API_KEY")

    /**
     * 把一对 KEY=VALUE 合并进 DSH_HOME/.env（设置页保存模型密钥走这里）。value 为 null 时删除该行。
     * @returns 是否真的改了文件
     */
    fun writeDshEnv(context: Context, name: String, value: String?, log: (String) -> Unit): Boolean {
        if (name !in ALLOWED_ENV) {
            log("拒绝写入 .env：" + name + " 不在白名单（bootstrap-only 变量会阻止 dsh 启动）")
            return false
        }
        val dshHome = File(EngineConfig.homeDir(context), ".dsh")
        if (!dshHome.isDirectory) dshHome.mkdirs()
        val target = File(dshHome, ".env")
        val lines = if (target.isFile) target.readLines().toMutableList() else mutableListOf()
        val index = lines.indexOfFirst { it.trimStart().startsWith(name + "=") }
        val changed = if (value.isNullOrBlank()) {
            if (index >= 0) {
                lines.removeAt(index)
                true
            } else {
                false
            }
        } else {
            val next = name + "=" + value.trim()
            if (index >= 0) {
                if (lines[index] == next) false else {
                    lines[index] = next
                    true
                }
            } else {
                lines.add(next)
                true
            }
        }
        if (changed) {
            runCatching { target.writeText(lines.joinToString("\n").takeIf { lines.isNotEmpty() }?.plus("\n") ?: "") }
                .onFailure { log("写 DSH_HOME/.env 失败：" + it.message) }
        }
        return changed
    }

    /**
     * 把 files/engine.env（KEY=VALUE 行）里允许的变量合并进 files/home/.dsh/.env。
     * DSH 启动时按「继承环境 > 工作目录 .env > DSH_HOME/.env」加载，模型密钥走最后一层。
     * @returns 实际写入的变量名（不含值，避免密钥进日志）
     */
    fun syncDshEnv(context: Context, log: (String) -> Unit): List<String> {
        val source = File(context.filesDir, "engine.env")
        if (!source.isFile) return emptyList()
        val values = linkedMapOf<String, String>()
        runCatching {
            source.readLines().forEach { raw ->
                val line = raw.trim()
                if (line.isEmpty() || line.startsWith("#") || !line.contains('=')) return@forEach
                val name = line.substringBefore('=').trim()
                val value = line.substringAfter('=').trim()
                if (name in ALLOWED_ENV && value.isNotEmpty()) values[name] = value
            }
        }.onFailure { log("读取 engine.env 失败：" + it.message) }
        if (values.isEmpty()) return emptyList()

        val dshHome = File(EngineConfig.homeDir(context), ".dsh")
        if (!dshHome.isDirectory) dshHome.mkdirs()
        val target = File(dshHome, ".env")
        val lines = if (target.isFile) target.readLines().toMutableList() else mutableListOf()
        var changed = false
        values.forEach { (name, value) ->
            val next = name + "=" + value
            val index = lines.indexOfFirst { it.trimStart().startsWith(name + "=") }
            if (index >= 0) {
                if (lines[index] != next) {
                    lines[index] = next
                    changed = true
                }
            } else {
                lines.add(next)
                changed = true
            }
        }
        if (changed) {
            runCatching { target.writeText(lines.joinToString("\n") + "\n") }
                .onSuccess { log("已同步 DSH_HOME/.env：" + values.keys.joinToString(",")) }
                .onFailure { log("写 DSH_HOME/.env 失败：" + it.message) }
        }
        return values.keys.toList()
    }
}
