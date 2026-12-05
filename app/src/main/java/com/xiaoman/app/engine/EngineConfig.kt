package com.xiaoman.app.engine

import android.content.Context
import java.io.File

/**
 * 引擎运行环境的固定约定（Termux $PREFIX 布局）。
 *
 * 路径关系（App 私有目录内）：
 *   files/usr/                     ← $PREFIX（bootstrap + node 解包目标）
 *   files/engine/node_modules/...  ← DSH 引擎依赖树
 *   files/home/                    ← $HOME（DSH 配置/会话落在 home/.dsh）
 *   files/usr/tmp/                 ← $TMPDIR
 *
 * 资产里 ELF 的 RUNPATH 烤的是 Termux 原前缀 /data/data/com.termux/files（27 字节），
 * 而 applicationId 是 15 字符的 com.xiaoman.app，所以：
 *   - ELF：等长重写为 /data/data/com.xiaoman.app/（27 字节），运行时靠 LD_LIBRARY_PATH；
 *   - 文本：重写为 /data/data/com.xiaoman.app/files（36 字节，带 files）。
 */
object EngineConfig {

    /** Termux 资产里写死的旧前缀（27 字节）。 */
    const val TERMUX_PREFIX = "/data/data/com.termux/files"

    /** ELF 等长替换目标（27 字节）——这就是 applicationId 必须恰好 15 字符的原因。 */
    const val ELF_PREFIX = "/data/data/com.xiaoman.app/"

    /** 文本文件替换目标（36 字节）。 */
    const val TEXT_PREFIX = "/data/data/com.xiaoman.app/files"

    /** 安装器版本：资产/解包逻辑变化时 +1，触发重新解包。 */
    const val INSTALL_VERSION = 5  // B2-3：bootstrap/node 资产裁剪（bin/* 不再打包）

    /** 内置引擎端口（只监听 127.0.0.1）。 */
    const val ENGINE_PORT = 3082

    const val ASSET_BOOTSTRAP = "bootstrap-aarch64.zip"
    const val ASSET_NODE = "node-runtime.bin"
    const val ASSET_ENGINE = "engine.bin"
    const val ASSET_NATIVE_ADDON = "engine-extras/require_builtin.node"

    fun filesDir(context: Context): File = context.filesDir
    fun prefixDir(context: Context): File = File(context.filesDir, "usr")
    fun engineDir(context: Context): File = File(context.filesDir, "engine")
    fun homeDir(context: Context): File = File(context.filesDir, "home")
    fun logDir(context: Context): File = File(context.filesDir, "logs")
    fun tmpDir(context: Context): File = File(prefixDir(context), "tmp")

    /** B2：targetSdk 35 下 filesDir 的 ELF 不能 exec，可执行文件都在 nativeLibraryDir（jniLibs 里叫 lib*.so）。 */
    fun nativeLibDir(context: Context): File = File(context.applicationInfo.nativeLibraryDir)

    fun nativeExec(context: Context, name: String): File? =
        File(nativeLibDir(context), name).takeIf { it.isFile }

    fun nodeBinary(context: Context): File =
        nativeExec(context, "libnode.so") ?: File(prefixDir(context), "bin/node")

    /**
     * B2：$PREFIX/bin 只放指向 nativeLibraryDir 的 symlink（symlink exec 已真机验证），
     * 并清掉历史安装留下的私有目录 ELF/脚本（targetSdk 35 下它们只会 Permission denied）。
     */
    fun ensureBinLinks(context: Context) {
        runCatching {
            val binDir = File(prefixDir(context), "bin")
            binDir.mkdirs()
            val keep = setOf("node", "bash", "rg", "xm-phone.sh", "xm-ticket", "xm-am")
            binDir.listFiles()?.forEach { old ->
                if (old.name !in keep) runCatching { old.delete() }
            }
            fun link(name: String, nativeName: String) {
                val target = nativeExec(context, nativeName) ?: return
                val linkFile = File(binDir, name)
                runCatching { linkFile.delete() }
                runCatching {
                    java.nio.file.Files.createSymbolicLink(linkFile.toPath(), target.toPath())
                }.onFailure {
                    target.copyTo(linkFile, overwrite = true)
                    linkFile.setExecutable(true, false)
                }
            }
            link("node", "libnode.so")
            link("bash", "libbash.so")
            link("rg", "librg.so")
            runCatching { File(binDir, "node.real").delete() }
            ensureTicketShim(context)
            ensureAmShim(context)
            android.util.Log.i("XmEngine", "bin links -> " + nativeLibDir(context).absolutePath)
        }.onFailure { android.util.Log.w("XmEngine", "bin links 失败：" + it.message) }
    }

    /**
     * 修 workflow-ptc 的 worker 环境：上游 ptc-runtime-node 把子进程 env 清成 undefined，
     * 手机 node 必须靠 LD_LIBRARY_PATH 找 libz/libpcre2，否则 worker 启动即失败。
     * 对解包后的 JS 做幂等补丁，让 spawn 的 env 继承关键变量。
     */
    fun ensurePtcEnvPatch(context: Context) {
        runCatching {
            val file = File(File(context.filesDir, "engine/node_modules"), "@deepseek-ai/dsh-ptc-runtime-node/lib/index.js")
            if (!file.isFile) return@runCatching
            val text = file.readText()
            if (text.contains("env.LD_LIBRARY_PATH = process.env.LD_LIBRARY_PATH")) return@runCatching
            val anchor = "map((key) => [key, void 0]));"
            if (!text.contains(anchor)) return@runCatching
            val inject = anchor +
                "\n\t\tenv.LD_LIBRARY_PATH = process.env.LD_LIBRARY_PATH;" +
                "\n\t\tenv.PATH = process.env.PATH;" +
                "\n\t\tenv.HOME = process.env.HOME;" +
                "\n\t\tenv.TMPDIR = process.env.TMPDIR;" +
                "\n\t\tenv.PREFIX = process.env.PREFIX;"
            file.writeText(text.replace(anchor, inject))
            android.util.Log.i("XmEngine", "ptc-runtime-node env 补丁已应用")
        }.onFailure { android.util.Log.w("XmEngine", "ptc env 补丁失败：" + it.message) }
    }

    /** grep 工具用的是 @vscode/ripgrep 的打包 rg（Android 上跑不起来）；让它优先用我们铺的 $PREFIX/bin/rg。 */
    fun ensureRipgrepToolPatch(context: Context) {
        runCatching {
            val file = File(File(context.filesDir, "engine/node_modules"), "@deepseek-ai/dsh-util-ripgrep/lib/index.js")
            if (!file.isFile) return@runCatching
            val text = file.readText()
            if (text.contains("systemRg")) return@runCatching
            val anchor = "const dependency = (await import(\"@vscode/ripgrep\")).rgPath;"
            if (!text.contains(anchor)) return@runCatching
            val inject = "const systemRg = process.env.PREFIX ? join(process.env.PREFIX, \"bin\", \"rg\") : undefined;" +
                "\n\t\tif (systemRg !== undefined && existsSync(systemRg)) return systemRg;\n\t\t" + anchor
            file.writeText(text.replace(anchor, inject))
            android.util.Log.i("XmEngine", "grep 工具改用系统 rg 补丁已应用")
        }.onFailure { android.util.Log.w("XmEngine", "rg 工具补丁失败：" + it.message) }
    }

    /** 临时诊断：把 session/prompt 的 rejected reason 换成完整 error.stack，方便定位附件 EACCES。 */
    fun ensurePromptRejectDebug(context: Context) {
        runCatching {
            val file = File(File(context.filesDir, "engine/node_modules"), "@deepseek-ai/dsh-api-session-controller/lib/index.js")
            if (!file.isFile) return@runCatching
            val text = file.readText()
            val marker = "prompt rejected\", { reason: String(error) })"
            if (!text.contains(marker)) return@runCatching
            val replacement = "prompt rejected\", { reason: (error && error.stack ? String(error.stack) : String(error)).slice(0, 1600) })"
            file.writeText(text.replace(marker, replacement))
            android.util.Log.i("XmEngine", "prompt reject 诊断补丁已应用")
        }.onFailure { android.util.Log.w("XmEngine", "prompt reject 诊断补丁失败：" + it.message) }
    }

    /**
     * Android 适配：DSH 附件服务落盘后会把目录条目同步到文件系统，它会从 DSH_HOME 一路 fsync
     * 所有祖先目录直到 /，在 Android 上打开 /data/user/0 会被拒（EACCES），导致发图 prompt rejected。
     * 这里把逐级 fsync 改成「失败忽略 EACCES/EPERM/EBADF」，其余错误照旧抛出。
     */
    fun ensureAttachmentAndroidPatch(context: Context) {
        runCatching {
            val file = File(File(context.filesDir, "engine/node_modules"), "@deepseek-ai/dsh-attachment-local/lib/index.js")
            if (!file.isFile) return@runCatching
            val text = file.readText()
            if (text.contains("xmAndroidSyncGuard")) return@runCatching
            val anchorLine = "\t\tawait syncDirectory(parent);"
            if (!text.contains(anchorLine)) {
                android.util.Log.w("XmEngine", "附件 fsync 补丁：找不到锚点")
                return@runCatching
            }
            val replacement = "\t\ttry { await syncDirectory(parent); } catch (xmError) { /* xmAndroidSyncGuard */ " +
                "if (!(xmError && (xmError.code === \"EACCES\" || xmError.code === \"EPERM\" || xmError.code === \"EBADF\"))) throw xmError; }"
            file.writeText(text.replace(anchorLine, replacement))
            android.util.Log.i("XmEngine", "附件 fsync Android 补丁已应用")
        }.onFailure { android.util.Log.w("XmEngine", "附件 Android 补丁失败：" + it.message) }
    }

    /** Android 上目录 fsync/open 会 EACCES/EINVAL：把附件服务的 syncDirectory 直接跳过（durability 降级，但功能可用）。 */
    fun ensureAttachmentSyncNoop(context: Context) {
        runCatching {
            val file = File(File(context.filesDir, "engine/node_modules"), "@deepseek-ai/dsh-attachment-local/lib/index.js")
            if (!file.isFile) return@runCatching
            val text = file.readText()
            if (text.contains("xmAndroidSyncGuard2")) return@runCatching
            val anchorLine = "\tif (process.platform === \"win32\") return;"
            if (!text.contains(anchorLine)) {
                android.util.Log.w("XmEngine", "附件 syncDirectory 补丁：找不到锚点")
                return@runCatching
            }
            val replacement = anchorLine + System.lineSeparator() +
                "\t/* xmAndroidSyncGuard2 */ if (process.platform === \"android\" || process.env.XM_ANDROID === \"1\") return;"
            file.writeText(text.replace(anchorLine, replacement))
            android.util.Log.i("XmEngine", "附件 syncDirectory Android no-op 补丁已应用")
        }.onFailure { android.util.Log.w("XmEngine", "附件 syncDirectory 补丁失败：" + it.message) }
    }

    /** 临时诊断：附件错误也带上 stack。 */
    fun ensureAttachmentErrorDebug(context: Context) {
        runCatching {
            val file = File(File(context.filesDir, "engine/node_modules"), "@deepseek-ai/dsh-api-session-controller/lib/index.js")
            if (!file.isFile) return@runCatching
            val text = file.readText()
            val marker = """session/attachment-invalid", error.message, { reason: error.code })"""
            if (!text.contains(marker)) return@runCatching
            val replacement = """session/attachment-invalid", error.message + " | " + (error && error.stack ? String(error.stack).slice(0, 1200) : ""), { reason: error.code })"""
            file.writeText(text.replace(marker, replacement))
            android.util.Log.i("XmEngine", "attachment 错误诊断补丁已应用")
        }.onFailure { android.util.Log.w("XmEngine", "attachment 错误诊断补丁失败：" + it.message) }
    }

    /** 临时诊断：附件写入失败时把 cause 的 code/message 带出来。 */
    fun ensureAttachmentCauseDebug(context: Context) {
        runCatching {
            val file = File(File(context.filesDir, "engine/node_modules"), "@deepseek-ai/dsh-attachment-local/lib/index.js")
            if (!file.isFile) return@runCatching
            val text = file.readText()
            if (text.contains("xmCauseDebug")) return@runCatching
            val marker = """throw new AttachmentError("Unable to persist attachment.", "ATTACHMENT_WRITE_FAILED", { cause: error });"""
            if (!text.contains(marker)) return@runCatching
            val replacement = """throw new AttachmentError("Unable to persist attachment: " + (error && error.code ? error.code + " " + error.message : String(error)), "ATTACHMENT_WRITE_FAILED", { cause: error }); /* xmCauseDebug */"""
            file.writeText(text.replace(marker, replacement))
            android.util.Log.i("XmEngine", "附件 cause 诊断补丁已应用")
        }.onFailure { android.util.Log.w("XmEngine", "附件 cause 诊断补丁失败：" + it.message) }
    }

    /** Android 应用数据目录可能禁止硬链接（EACCES link）：发布附件时改为复制文件。 */
    fun ensureAttachmentLinkCopy(context: Context) {
        runCatching {
            val file = File(File(context.filesDir, "engine/node_modules"), "@deepseek-ai/dsh-attachment-local/lib/index.js")
            if (!file.isFile) return@runCatching
            val text = file.readText()
            if (text.contains("xmLinkFallback2")) return@runCatching
            val marker = """await link(staged.path, target);"""
            if (!text.contains(marker)) {
                android.util.Log.w("XmEngine", "附件 link 复制补丁：找不到锚点")
                return@runCatching
            }
            val replacement = """try { await link(staged.path, target); } catch (xmLinkError) { await re(target, await y(staged.path)); } /* xmLinkFallback2 */"""
            file.writeText(text.replace(marker, replacement))
            android.util.Log.i("XmEngine", "附件 link 复制补丁已应用")
        }.onFailure { android.util.Log.w("XmEngine", "附件 link 复制补丁失败：" + it.message) }
    }

    /** 修正上一条 link 回退补丁里的别名（设备端引擎文件未压缩，函数名是 writeFile/readFile）。 */
    fun ensureAttachmentLinkCopyFix(context: Context) {
        runCatching {
            val file = File(File(context.filesDir, "engine/node_modules"), "@deepseek-ai/dsh-attachment-local/lib/index.js")
            if (!file.isFile) return@runCatching
            val text = file.readText()
            val bad = "await re(target, await y(staged.path));"
            if (!text.contains(bad)) return@runCatching
            val good = "await writeFile(target, await readFile(staged.path));"
            file.writeText(text.replace(bad, good))
            android.util.Log.i("XmEngine", "附件 link 回退别名修正完成")
        }.onFailure { android.util.Log.w("XmEngine", "附件 link 回退别名修正失败：" + it.message) }
    }

    /** 硬链接回退加强：目标已存在且只读时，先 chmod/unlink 再复制（xmLinkFallbackVerify）。 */
    fun ensureAttachmentLinkCopyRobust(context: Context) {
        runCatching {
            val file = File(File(context.filesDir, "engine/node_modules"), "@deepseek-ai/dsh-attachment-local/lib/index.js")
            if (!file.isFile) return@runCatching
            val text = file.readText()
            if (text.contains("xmLinkFallbackVerify")) return@runCatching
            val marker = """catch (xmLinkError) { await writeFile(target, await readFile(staged.path)); }"""
            if (!text.contains(marker)) {
                android.util.Log.w("XmEngine", "附件 link 加强补丁：找不到锚点")
                return@runCatching
            }
            val replacement = """catch (xmLinkError) { try { await chmod(target, 384); } catch (xmChmodError) {} try { await unlink(target); } catch (xmUnlinkError) {} await writeFile(target, await readFile(staged.path)); } /* xmLinkFallbackVerify */"""
            file.writeText(text.replace(marker, replacement))
            android.util.Log.i("XmEngine", "附件 link 加强补丁已应用（xmLinkFallbackVerify）")
        }.onFailure { android.util.Log.w("XmEngine", "附件 link 加强补丁失败：" + it.message) }
    }

    /** 外层 fallback 也要先 chmod/删除只读目标（xmLinkFallback3）。 */
    fun ensureAttachmentLinkCopyRobust2(context: Context) {
        runCatching {
            val file = File(File(context.filesDir, "engine/node_modules"), "@deepseek-ai/dsh-attachment-local/lib/index.js")
            if (!file.isFile) return@runCatching
            val text = file.readText()
            if (text.contains("xmLinkFallback3")) return@runCatching
            val marker = """catch (xmLinkError) { await writeFile(target, await readFile(staged.path)); } /* xmLinkFallback2 */"""
            if (!text.contains(marker)) {
                android.util.Log.w("XmEngine", "附件 link 外层回退补丁：找不到锚点")
                return@runCatching
            }
            val replacement = """catch (xmLinkError2) { try { await chmod(target, 384); } catch (xmC2) {} try { await rm(target, { force: true }); } catch (xmR2) {} await writeFile(target, await readFile(staged.path)); } /* xmLinkFallback3 */"""
            file.writeText(text.replace(marker, replacement))
            android.util.Log.i("XmEngine", "附件 link 外层回退补丁已应用（xmLinkFallback3）")
        }.onFailure { android.util.Log.w("XmEngine", "附件 link 外层回退补丁失败：" + it.message) }
    }

    /**
     * B2：手机操控 shim。脚本在 filesDir 不能直接 exec（targetSdk 35 会 Permission denied），
     * 所以放 $PREFIX/bin/xm-phone.sh，用 BASH_ENV 给非交互 bash 注册 xm-phone 函数：
     *   xm-phone ...  ->  bash $PREFIX/bin/xm-phone.sh ...  ->  $PREFIX/bin/node(指向 native node) 跑 JS
     */
    fun ensurePhoneShim(context: Context) {
        runCatching {
            val prefix = prefixDir(context)
            val lib = File(prefix, "lib/xm-phone.js")
            lib.parentFile?.mkdirs()
            context.assets.open("tools/xm-phone.js").use { input ->
                java.io.FileOutputStream(lib).use { output -> input.copyTo(output, 64 * 1024) }
            }
            lib.setReadable(true, false)
            val sh = File(prefix, "bin/xm-phone.sh")
            sh.parentFile?.mkdirs()
            sh.writeText(
                "#!/system/bin/sh" + System.lineSeparator() +
                    "PREFIX=\"" + prefix.absolutePath + "\"" + System.lineSeparator() +
                    "exec \"\$PREFIX/bin/node\" \"\$PREFIX/lib/xm-phone.js\" \"\$@\"" + System.lineSeparator(),
                Charsets.UTF_8,
            )
            writeBashEnv(context)
            runCatching { File(prefix, "bin/xm-phone").delete() }
        }.onFailure { android.util.Log.w("XmEngine", "phone shim 部署失败：" + it.message) }
    }

    fun bashEnvFile(context: Context): File = File(prefixDir(context), "etc/xm-bash-env")

    /** 铺 xm-ticket：App 问题上报脚本（经 BASH_ENV 函数调用，脚本在私有目录不能直接 exec）。 */
    fun ensureTicketShim(context: Context) {
        runCatching {
            val prefix = prefixDir(context)
            val script = context.assets.open("tools/xm-ticket").bufferedReader().use { it.readText() }
                .replace("__PREFIX__", prefix.absolutePath)
                .replace("__APP_DIR__", context.applicationInfo.dataDir)
            val target = File(prefix, "bin/xm-ticket")
            target.parentFile?.mkdirs()
            target.writeText(script, Charsets.UTF_8)
            target.setReadable(true, false)
            val versionFile = File(prefix, "etc/xm-ticket-version")
            versionFile.parentFile?.mkdirs()
            versionFile.writeText(com.xiaoman.app.BuildConfig.VERSION_NAME, Charsets.UTF_8)
            writeBashEnv(context)
        }.onFailure { android.util.Log.w("XmEngine", "ticket shim 部署失败：" + it.message) }
    }

    /** 铺 xm-am：与服务器上的阿墨通信（经 BASH_ENV 函数调用）。 */
    fun ensureAmShim(context: Context) {
        runCatching {
            val prefix = prefixDir(context)
            val script = context.assets.open("tools/xm-am").bufferedReader().use { it.readText() }
                .replace("__PREFIX__", prefix.absolutePath)
                .replace("__APP_DIR__", context.applicationInfo.dataDir)
            val target = File(prefix, "bin/xm-am")
            target.parentFile?.mkdirs()
            target.writeText(script, Charsets.UTF_8)
            target.setReadable(true, false)
            writeBashEnv(context)
        }.onFailure { android.util.Log.w("XmEngine", "xm-am 部署失败：" + it.message) }
    }

    private fun writeBashEnv(context: Context) {
        runCatching {
            val prefix = prefixDir(context).absolutePath
            val envFile = bashEnvFile(context)
            envFile.parentFile?.mkdirs()
            val nl = System.lineSeparator()
            envFile.writeText(
                "# 小满 bash 工具环境（BASH_ENV）：非交互 bash 会 source；脚本不能直接 exec 的都在这里包一层" + nl +
                    "xm-phone() { \"" + prefix + "/bin/bash\" \"" + prefix + "/bin/xm-phone.sh\" \"\$@\"; }" + nl +
                    "xm-ticket() { \"" + prefix + "/bin/bash\" \"" + prefix + "/bin/xm-ticket\" \"\$@\"; }" + nl +
                    "xm-am() { \"" + prefix + "/bin/bash\" \"" + prefix + "/bin/xm-am\" \"\$@\"; }" + nl,
                Charsets.UTF_8,
            )
            envFile.setReadable(true, false)
        }.onFailure { android.util.Log.w("XmEngine", "bash env 写入失败：" + it.message) }
    }

    fun ensureNodeWrapper(context: Context) {
        ensureBinLinks(context)
    }

    /** DSH CLI 入口（npm 包 bin 指向 lib/bin.js）。 */
    fun dshEntry(context: Context): File =
        File(engineDir(context), "node_modules/@deepseek-ai/dsh/lib/bin.js")

    /**
     * Android arm64 的 require-builtin 原生绑定落点。
     * 加载器（node-addon-native-custom-loader）在 android 上的本地构建查找路径是
     * node-addon-require-builtin/build/<backend>/<abi>-android-arm64/require_builtin.node，
     * process.platform === "android" 时 platformPackageSuffix() === "android-arm64"。
     */
    fun nativeAddonTarget(context: Context): File = File(
        engineDir(context),
        "node_modules/node-addon-require-builtin/build/napi/napi-v9-android-arm64/require_builtin.node",
    )

    /** Termux 资产里的 CA 证书包（node 构建时指向 Termux 老前缀，Android 上默认路径不存在）。 */
    fun caBundle(context: Context): File = File(prefixDir(context), "etc/tls/cert.pem")

    /**
     * 子进程环境：与 Termux 一致的最小集合。
     *
     * NODE_EXTRA_CA_CERTS 必须在这里给：Termux 的 node 编译时把系统证书路径烤成 Termux 前缀，
     * Android 上该路径不存在 → https 全部失败（实测 "unable to get local issuer certificate"）；
     * 这个变量属于 dsh 的 bootstrap-only 名单，写 .env 会被拒绝，只能由启动方注入。
     */
    fun environment(context: Context): Map<String, String> {
        val prefix = prefixDir(context).absolutePath
        val env = linkedMapOf(
            "PREFIX" to prefix,
            "LD_LIBRARY_PATH" to "$prefix/lib",
            "TMPDIR" to "$prefix/tmp",
            "HOME" to homeDir(context).absolutePath,
            "PATH" to "$prefix/bin:/system/bin:/system/xbin:/vendor/bin",
            "LANG" to "en_US.UTF-8",
            "TERM" to "xterm-256color",
            "SHELL" to "$prefix/bin/bash",
            "ANDROID_ROOT" to "/system",
            "ANDROID_DATA" to "/data",
            "DSH_HOME" to File(homeDir(context), ".dsh").absolutePath,
            "XM_ANDROID" to "1",
        )
        val bashEnv = bashEnvFile(context)
        if (bashEnv.isFile) env["BASH_ENV"] = bashEnv.absolutePath
        val ca = caBundle(context)
        if (ca.isFile) env["NODE_EXTRA_CA_CERTS"] = ca.absolutePath
        return env
    }
}
