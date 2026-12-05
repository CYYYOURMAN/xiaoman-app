package com.xiaoman.app

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.webkit.ConsoleMessage
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.xiaoman.app.engine.EngineManager
import java.io.File

/**
 * 用 DSH 登录（内嵌 WebView，只做登录用，不是整体套壳）：
 * 打开本地引擎的 DSH 页面（127.0.0.1:<port>/?token=...），用户在页面里登录 DeepSeek 账号
 * （DSH 自带登录态），登录完点「完成，进入小满」回聊天——不用填 API key。
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun DshLoginScreen(state: AppState) {
    val c = LocalXmColors.current
    val context = LocalContext.current
    val manager = remember(context) { EngineManager.get(context) }
    val engine = manager.state.value
    var reload by remember { mutableIntStateOf(0) }
    var pageLoaded by remember { mutableStateOf(false) }
    LaunchedEffect(engine.token, reload) {
        pageLoaded = false
        if (engine.token != null) {
            kotlinx.coroutines.delay(8000)
            if (!pageLoaded) state.hint = "DSH 页面迟迟没加载出来"
        }
    }
    val url = engine.token?.takeIf { it.isNotBlank() }?.let {
        "http://127.0.0.1:" + engine.port + "/?token=" + java.net.URLEncoder.encode(it, "UTF-8")
    }

    Column(Modifier.fillMaxSize().background(c.bg)) {
        XmTopBar(title = "用 DSH 登录", onBack = { state.pop() })
        Text(
            "在下面页面登录 DeepSeek 账号（DSH 自带登录态）。登录完点底部按钮回聊天，不用再填 API key。",
            fontSize = XmType.caption,
            lineHeight = 18.sp,
            color = c.inkSoft,
            modifier = Modifier.padding(horizontal = 18.dp, vertical = 8.dp),
        )
        Box(
            Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(horizontal = 8.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(c.card),
        ) {
            if (url == null) {
                Text(
                    "引擎还没就绪（" + engine.phaseLabel + "），等它起来再进来。",
                    fontSize = 14.sp,
                    color = c.inkSoft,
                    modifier = Modifier.align(Alignment.Center).padding(24.dp),
                )
            } else {
                key(reload) {
                    AndroidView(
                        modifier = Modifier.fillMaxSize(),
                        factory = { ctx ->
                            val appDir = ctx.applicationContext.filesDir
                            File(appDir, "webview.log").writeText("start " + url + System.lineSeparator())
                            WebView(ctx).apply {
                                settings.javaScriptEnabled = true
                                settings.domStorageEnabled = true
                                settings.databaseEnabled = true
                                // webgui-fix 验证：targetSdk28 的 WebView 里工作区页高度链会塌成 0，用 JS 注入 CSS 兜底
                                settings.useWideViewPort = false
                                settings.loadWithOverviewMode = false
                                webViewClient = object : WebViewClient() {
                                    override fun onPageStarted(view: WebView?, startUrl: String?, favicon: Bitmap?) {
                                        runCatching {
                                            File(appDir, "webview.log").appendText(
                                                "PAGE " + startUrl + System.lineSeparator(),
                                            )
                                        }
                                    }

                                    override fun onPageFinished(view: WebView?, finishedUrl: String?) {
                                        // 修复白屏（webgui-fix 实测）：这个 WebView 里百分比高度/vh 全解析成 0px，
                                        // 只有绝对 px 有效 —— 用 window.innerHeight 给 html/body 写死像素高度。
                                        runCatching {
                                            view?.evaluateJavascript(
                                                "(function(){var fix=function(){var h=window.innerHeight||document.documentElement.clientHeight;" +
                                                    "var de=document.documentElement,b=document.body;" +
                                                    "de.style.setProperty('height',h+'px','important');" +
                                                    "b.style.setProperty('height',h+'px','important');" +
                                                    "b.style.setProperty('min-height',h+'px','important');};" +
                                                    "fix();window.addEventListener('resize',fix);})()",
                                                null,
                                            )
                                        }
                                        runCatching {
                                            view?.evaluateJavascript(
                                                "(function(){document.head.insertAdjacentHTML('beforeend','<style>html,body{height:100%!important;min-height:100%!important}</style>');})()",
                                                null,
                                            )
                                        }
                                        runCatching {
                                            pageLoaded = true
                                            File(appDir, "webview.log").appendText(
                                                "FIN " + finishedUrl + " h=" + (view?.contentHeight ?: -1) + System.lineSeparator(),
                                            )
                                        }
                                    }

                                    override fun onReceivedError(
                                        view: WebView?,
                                        request: WebResourceRequest?,
                                        error: WebResourceError?,
                                    ) {
                                        runCatching {
                                            File(appDir, "webview.log").appendText(
                                                "ERR " + error?.errorCode + " " + error?.description + " " + request?.url + System.lineSeparator(),
                                            )
                                        }
                                    }
                                }
                                webChromeClient = object : WebChromeClient() {
                                    override fun onConsoleMessage(message: ConsoleMessage?): Boolean {
                                        runCatching {
                                            File(appDir, "webview.log").appendText(
                                                "CONSOLE " + message?.message() + " @" + message?.lineNumber() + System.lineSeparator(),
                                            )
                                        }
                                        return true
                                    }
                                }
                                loadUrl(url)
                            }
                        },
                    )
                }
            }
        }
        if (!pageLoaded) {
            Text(
                "页面还没加载出来？这版引擎的 DSH Web GUI 可能没带全静态资源；可以先点「完成，进入小满」，在 设置 → 模型密钥 填自己的 key 也能对话。",
                fontSize = 11.sp,
                lineHeight = 16.sp,
                color = c.inkSoft,
                modifier = Modifier.padding(horizontal = 18.dp, vertical = 6.dp),
            )
        }
        Row(
            Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(XmDimens.fieldRadius))
                    .background(c.bubbleMe)
                    .clickable { reload += 1 }
                    .padding(vertical = 13.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text("刷新页面", fontSize = 14.sp, color = c.ink)
            }
            Box(
                Modifier
                    .weight(2f)
                    .padding(start = 10.dp)
                    .clip(RoundedCornerShape(XmDimens.fieldRadius))
                    .background(c.accent)
                    .clickable { state.enterLocalEngine() }
                    .padding(vertical = 13.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    "完成，进入小满",
                    fontSize = 15.sp,
                    color = Color.White,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}
