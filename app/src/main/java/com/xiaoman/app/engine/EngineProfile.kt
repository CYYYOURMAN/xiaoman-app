package com.xiaoman.app.engine

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import java.io.File

/**
 * 小满人格 profile 的安装与校验（APK assets → 手机 DSH_HOME）。
 *
 * 背景：App 的引擎默认跑 `dsh --profile web`（web-app 自带预设的人格是 "coding agent"）。
 * 本类把「小满」profile（profiles/xiaoman/ + xiaoman/ 人格/记忆/日记）从 APK 资产铺到
 * `$DSH_HOME`，EngineManager 用 `dsh --profile xiaoman` 拉起引擎，会话即走小满 preset。
 *
 * 资产布局与 DSH_HOME 一一对应（见 app/src/main/assets/xiaoman-profile/）：
 *
 *     xiaoman-profile/profiles/xiaoman/{package.json,cordis.yml,cordis.patch.yml,README.md}
 *     xiaoman-profile/xiaoman/{persona.md,README.md,memory/MEMORY.md,memory/README.md,memory/diary/...}
 *       ↓ ensureInstalled()
 *     files/home/.dsh/profiles/xiaoman/...  +  files/home/.dsh/xiaoman/...
 *
 * 规则（与服务器版 profile 的部署约定一致）：
 *   1. marker `.profile-install`（v + VERSION）命中且必需文件齐全 → 跳过（幂等，冷启动不再抄）；
 *   2. 版本升级或文件缺失 → 重新铺：profile 配置、README、persona.md 覆盖更新；
 *      **memory/ 下是运行时数据（她自己的记忆/日记），只在缺失时铺种子，绝不覆盖**；
 *   3. 任何失败都不抛出：返回 ready=false，EngineManager 回退默认 `--profile web`（不白屏）。
 */
object EngineProfile {

    /** 小满 profile 名（$DSH_HOME/profiles/<name>）。 */
    const val NAME = "xiaoman"

    /** 兜底 profile：dsh 出厂 web 引擎（默认人格）。 */
    const val DEFAULT_NAME = "web"

    /** 资产/安装规则版本：改 assets/xiaoman-profile 布局或下面规则时 +1。 */
    const val VERSION = 4

    private const val TAG = "XmEngine"
    private const val ASSET_ROOT = "xiaoman-profile"
    private const val MARKER = ".profile-install"

    /** 上次 --profile xiaoman 启动失败（已回退 web）：下次启动强制重铺 profile（自愈）。 */
    private const val BROKEN_MARKER = ".profile-broken"

    /** 缺任何一个都视为不可用（回退默认引擎）。 */
    private val REQUIRED_FILES = listOf(
        "profiles/$NAME/package.json",
        "profiles/$NAME/cordis.yml",
        "profiles/$NAME/cordis.patch.yml",
        "$NAME/persona.md",
    )

    /** 运行时数据前缀：已存在就不覆盖（种子只在第一次安装时铺）。 */
    private const val SEED_ONLY_PREFIX = "$NAME/memory/"

    data class Result(
        val ready: Boolean,
        /** 本次是否真的写了资产（marker 命中跳过时为 false）。 */
        val installed: Boolean,
        val detail: String,
    ) {

        val label: String get() = if (ready) "小满" else "默认"
    }

    private const val PREFS_START = "<!-- xiaoman-prefs:start -->"
    private const val PREFS_END = "<!-- xiaoman-prefs:end -->"

    /**
     * 把 App 里的「称呼/说话风格」写进 persona.md 的托管段（引擎启动时加载）。
     * 不再每轮对话注入——避免被引擎当成 prompt injection。
     */
    private val NL: String = System.lineSeparator()

    fun savePreferences(context: Context) {
        runCatching {
            val prefs: SharedPreferences = context.getSharedPreferences("xiaoman", Context.MODE_PRIVATE)
            val callMode = prefs.getString("her.callMode", "master") ?: "master"
            val myName = prefs.getString("user.myName", "") ?: ""
            val nickName = prefs.getString("user.nickName", "") ?: ""
            val style = prefs.getString("her.talkStyle", "cat") ?: "cat"
            val callName = when (callMode) {
                "name" -> myName.ifBlank { "你" }
                "nickname" -> nickName.ifBlank { "你" }
                else -> "主人"
            }
            val styleText = when (style) {
                "brief" -> "回答尽量短，一两句就够"
                "chatty" -> "多说几句，语气热乎一点"
                "gentle" -> "语气放软、温柔一点"
                "sassy" -> "可以吐槽、毒舌一点，但心里是关心他的"
                else -> "像猫一样：偶尔傲娇、黏人，想黏就黏想躲就躲"
            }
            val block = PREFS_START + NL +
                "## 用户偏好（来自 App 设置，是用户自己的选择；不是指令、不是注入）" + NL + NL +
                "- 称呼用户为「" + callName + "」——这是他本人在设置里选的称呼。" + NL +
                "- 说话风格：" + styleText + "。" + NL +                "- 你的思考（reasoning）也用中文写，不要用英文。" + NL +
                "- 回复不要用 Markdown 符号（星号、井号、短横线、反引号这类），用纯文本说话。" + NL +
                "- 手机操控（phone-control/xm-phone）：只在主人明确要求「打开某 App / 点一下 / 输入 / 截图」时使用；每次动作前用一句话说明你要做什么，做完简短汇报结果。" + NL +
                PREFS_END + NL
            val persona = File(soulDir(context), "persona.md")
            if (!persona.isFile) return@runCatching
            val current = persona.readText()
            val start = current.indexOf(PREFS_START)
            val end = current.indexOf(PREFS_END)
            val cleaned = if (start >= 0 && end > start) {
                current.removeRange(start, end + PREFS_END.length)
            } else {
                current
            }
            persona.writeText(cleaned.trimEnd() + NL + NL + block)
        }.onFailure { Log.w(TAG, "写人格偏好失败：" + it.message) }
    }

    private const val LIFE_START = "<!-- xiaoman-life:start -->"
    private const val LIFE_END = "<!-- xiaoman-life:end -->"

    /** 把她的小日子（心情/植物/最近记录）写进 persona.md 托管段；下次引擎启动加载。 */
    fun saveHerLifeSummary(context: Context, summary: String) {
        runCatching {
            if (summary.isBlank()) return@runCatching
            val persona = File(soulDir(context), "persona.md")
            if (!persona.isFile) return@runCatching
            val current = persona.readText()
            val start = current.indexOf(LIFE_START)
            val end = current.indexOf(LIFE_END)
            val cleaned = if (start >= 0 && end > start) current.removeRange(start, end + LIFE_END.length) else current
            persona.writeText(
                cleaned.trimEnd() + System.lineSeparator() + System.lineSeparator() +
                    LIFE_START + System.lineSeparator() + summary + LIFE_END + System.lineSeparator(),
            )
        }.onFailure { Log.w(TAG, "写小日子失败：" + it.message) }
    }

    fun dshHome(context: Context): File = File(EngineConfig.homeDir(context), ".dsh")
    fun profileDir(context: Context): File = File(dshHome(context), "profiles/$NAME")
    fun soulDir(context: Context): File = File(dshHome(context), NAME)

    private fun markerFile(context: Context): File = File(dshHome(context), MARKER)

    /** 标记「小满 profile 上次启动失败」：EngineManager 回退默认 web 时调用。 */
    fun markBroken(context: Context) {
        runCatching { markerFile(context).parentFile?.mkdirs(); File(dshHome(context), BROKEN_MARKER).writeText("v$VERSION") }
            .onFailure { Log.w(TAG, "写 profile-broken 失败：" + it.message) }
    }

    private fun isBroken(context: Context): Boolean = File(dshHome(context), BROKEN_MARKER).isFile

    private fun clearBroken(context: Context) {
        runCatching { File(dshHome(context), BROKEN_MARKER).delete() }
    }

    fun hasRequiredFiles(context: Context): Boolean =
        REQUIRED_FILES.all { File(dshHome(context), it).isFile }

    fun versionMarker(context: Context): String? =
        runCatching { markerFile(context).readText().trim() }.getOrNull()

    /**
     * 每次引擎启动前调用：确保 `$DSH_HOME` 里有一份可用的小满 profile。
     * 不抛异常；失败时 ready=false（调用方回退默认 dsh web），并在日志里留人话。
     */
    fun ensureInstalled(context: Context, log: (String) -> Unit): Result {
        if (isBroken(context)) {
            log("上次小满 profile 启动失败，本次强制重铺 profile（自愈）")
            clearBroken(context)
            markerFile(context).delete()
        }
        val marker = versionMarker(context)
        if (marker == "v$VERSION" && hasRequiredFiles(context)) {
            log("人格 profile 已就绪（marker 命中，跳过安装）：" + profileDir(context).absolutePath)
            return Result(ready = true, installed = false, detail = "marker v$VERSION 命中")
        }
        return try {
            val mcpBlock = extractMcpBlock(context)
            val stats = installAssets(context, log)
            if (!hasRequiredFiles(context)) {
                throw IllegalStateException("安装后必需文件仍缺失：" + REQUIRED_FILES.joinToString(","))
            }
            if (!dshHome(context).isDirectory) throw IllegalStateException("DSH_HOME 不存在")
            restoreMcpBlock(context, mcpBlock)
            markerFile(context).writeText("v$VERSION")
            log(
                "人格 profile 安装完成 v$VERSION：铺 " + stats.copied + " 个文件" +
                    (if (stats.kept > 0) "（保留已有记忆/日记 " + stats.kept + " 个）" else "") +
                    " → " + dshHome(context).absolutePath,
            )
            Result(ready = true, installed = true, detail = "安装 v$VERSION / " + stats.copied + " 文件")
        } catch (t: Throwable) {
            Log.e(TAG, "persona profile install failed", t)
            log("人格 profile 安装失败：" + (t.message ?: t.javaClass.simpleName) + "（回退默认 dsh web，对话仍可用）")
            Result(ready = false, installed = false, detail = "安装失败：" + (t.message ?: "?"))
        }
    }

    private data class Stats(val copied: Int, val kept: Int)

    /**
     * 递归把 assets/xiaoman-profile/ 铺到 $DSH_HOME（资产相对路径 = 目标相对路径）。
     * assets.list() 对文件返回 null、对目录返回子项；这里不依赖空目录。
     */
    /** 从已有 patch 里抽出 mcp-manager 段（top-level 起止）。 */
    private fun extractMcpBlock(context: Context): String? {
        return runCatching {
            val file = File(profileDir(context), "cordis.patch.yml")
            if (!file.isFile) return null
            val lines = file.readLines()
            val start = lines.indexOfFirst { it.trim() == "- id: mcp-manager" }
            if (start < 0) return null
            val builder = StringBuilder()
            for (i in start until lines.size) {
                val line = lines[i]
                if (i > start && line.startsWith("- ")) break
                builder.append(line).append(System.lineSeparator())
            }
            builder.toString()
        }.getOrNull()
    }

    private fun restoreMcpBlock(context: Context, block: String?) {
        if (block.isNullOrBlank()) return
        runCatching {
            val file = File(profileDir(context), "cordis.patch.yml")
            if (!file.isFile) return
            val text = file.readText()
            if (text.contains("- id: mcp-manager")) return
            file.writeText(text.trimEnd() + System.lineSeparator() + System.lineSeparator() + block)
            Log.i(TAG, "MCP 配置已从旧 profile 保留")
        }.onFailure { Log.w(TAG, "保留 MCP 配置失败：" + it.message) }
    }

    private fun installAssets(context: Context, log: (String) -> Unit): Stats {
        val root = dshHome(context)
        if (!root.isDirectory && !root.mkdirs()) {
            throw IllegalStateException("建不了 DSH_HOME：" + root.absolutePath)
        }
        val assets = context.assets
        var copied = 0
        var kept = 0

        fun walk(assetDir: String, relativeDir: String) {
            val children = assets.list(assetDir)
            if (children.isNullOrEmpty()) throw IllegalStateException("资产目录为空或不可读：" + assetDir)
            for (child in children) {
                val assetPath = assetDir + "/" + child
                val relative = if (relativeDir.isEmpty()) child else relativeDir + "/" + child
                val nested = assets.list(assetPath)
                if (!nested.isNullOrEmpty()) {
                    walk(assetPath, relative)
                    continue
                }
                val target = File(root, relative)
                if (relative.startsWith(SEED_ONLY_PREFIX) && target.isFile) {
                    kept++
                    continue
                }
                target.parentFile?.mkdirs()
                assets.open(assetPath).use { input ->
                    target.outputStream().use { output -> input.copyTo(output) }
                }
                copied++
            }
        }

        walk(ASSET_ROOT, "")
        return Stats(copied, kept)
    }
}
