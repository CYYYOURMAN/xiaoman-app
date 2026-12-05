package com.xiaoman.app

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

private data class TicketItem(
    val id: String,
    val kind: String,
    val title: String,
    val detail: String,
    val status: String,
    val createdAt: String,
    val appVersion: String,
)

private fun ticketKindLabel(kind: String): String = when (kind) {
    "bug" -> "App 问题"
    "request" -> "功能需求"
    "idea" -> "想法"
    "feature" -> "功能建议"
    "improvement" -> "改进"
    "question" -> "疑问"
    else -> kind.ifBlank { "问题" }
}

private fun ticketStatusLabel(status: String): String = when (status) {
    "pending" -> "待处理"
    "resolved", "done" -> "已解决"
    "wontfix", "rejected" -> "不修"
    else -> status.ifBlank { "待处理" }
}

/**
 * 设置 → 更多 → 她提的问题：小满自己上报的 App 问题卡。
 *
 * 注意：设置页外层是 Column(verticalScroll)+AnimatedContent（无限高度约束），
 * 这里禁止用 LazyColumn/fillMaxSize 滚动容器，否则会崩
 * （IllegalStateException: Vertically scrollable component was measured with an infinity maximum height）。
 * 列表最多 50 条，普通 Column 足够。
 */
@Composable
fun TicketsPage(state: AppState) {
    val c = LocalXmColors.current
    val scope = rememberCoroutineScope()
    var items by remember { mutableStateOf<List<TicketItem>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var refreshing by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var expanded by remember { mutableStateOf<String?>(null) }

    suspend fun load() {
        error = null
        val base = state.syncBaseUrl.trim().trimEnd('/')
        val token = state.syncToken.trim()
        if (base.isBlank() || token.isBlank()) {
            error = "先填服务器地址和 Token（设置 → 更多 → 双引擎同步）"
            return
        }
        val result = withContext(Dispatchers.IO) { runCatching { fetchTickets(base, token) } }
        result.onSuccess { items = it }
        result.onFailure { error = "没拿到她的问题清单：" + (it.message ?: "网络错误") }
    }

    LaunchedEffect(Unit) {
        loading = true
        load()
        loading = false
    }

    Column(Modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Spacer(Modifier.weight(1f))
            XmPillButton(if (loading || refreshing) "刷新中…" else "刷新", onClick = {
                if (loading || refreshing) return@XmPillButton
                scope.launch {
                    refreshing = true
                    load()
                    refreshing = false
                }
            })
        }
        XmNote("她发现 App 的毛病会自己提上来；我们修完会回她。")
        when {
            loading -> Box(Modifier.fillMaxWidth().padding(vertical = 24.dp), contentAlignment = Alignment.Center) {
                Text("加载中…", fontSize = 13.sp, color = c.inkSoft)
            }
            error != null -> Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 16.dp)) {
                Text(error ?: "", fontSize = 13.sp, lineHeight = 20.sp, color = c.inkSoft)
                Spacer(Modifier.height(10.dp))
                XmPillButton("重试", onClick = {
                    scope.launch {
                        loading = true
                        load()
                        loading = false
                    }
                })
            }
            items.isEmpty() -> Box(Modifier.fillMaxWidth().padding(vertical = 24.dp), contentAlignment = Alignment.Center) {
                Text("她还没提过问题", fontSize = 13.sp, color = c.inkSoft)
            }
            else -> Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)) {
                items.forEachIndexed { index, item ->
                    TicketRow(item, expanded == item.id) {
                        expanded = if (expanded == item.id) null else item.id
                    }
                }
            }
        }
    }
}

private fun fetchTickets(base: String, token: String): List<TicketItem> {
    val conn = (URL(base + "/ticket/list?status=all&limit=50").openConnection() as HttpURLConnection).apply {
        requestMethod = "GET"
        connectTimeout = 6_000
        readTimeout = 12_000
        setRequestProperty("Authorization", "Bearer " + token)
        setRequestProperty("User-Agent", "xiaoman-app/1.0")
    }
    try {
        val code = conn.responseCode
        val body = (if (code in 200..299) conn.inputStream else conn.errorStream)
            ?.bufferedReader()?.use { it.readText() }.orEmpty()
        if (code !in 200..299) throw IllegalStateException("HTTP " + code + "：" + body.take(100))
        val arr = parseArray(body)
        val list = mutableListOf<TicketItem>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            list.add(
                TicketItem(
                    id = o.optString("ticketId").ifBlank { o.optString("id") },
                    kind = o.optString("kind"),
                    title = o.optString("title"),
                    detail = o.optString("detail"),
                    status = o.optString("status").ifBlank { "pending" },
                    createdAt = o.optString("createdAt"),
                    appVersion = o.optString("appVersion"),
                ),
            )
        }
        return list
    } finally {
        runCatching { conn.disconnect() }
    }
}

private fun parseArray(body: String): JSONArray {
    runCatching { return JSONArray(body) }
    val obj = runCatching { JSONObject(body) }.getOrNull() ?: return JSONArray()
    return obj.optJSONArray("items") ?: obj.optJSONArray("tickets") ?: obj.optJSONArray("list") ?: obj.optJSONArray("data") ?: JSONArray()
}

@Composable
private fun TicketRow(item: TicketItem, expanded: Boolean, onToggle: () -> Unit) {
    val c = LocalXmColors.current
    Column(
        Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp)
            .background(c.card, RoundedCornerShape(12.dp))
            .clickable(onClick = onToggle)
            .padding(horizontal = 14.dp, vertical = 12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                item.title.ifBlank { "（没写标题）" },
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                color = c.ink,
                maxLines = if (expanded) 3 else 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Text(ticketStatusLabel(item.status), fontSize = 10.sp, color = c.accent, modifier = Modifier.padding(start = 8.dp))
        }
        Text(
            ticketKindLabel(item.kind) + " · " + item.createdAt.replace("T", " ").take(16) +
                (if (item.appVersion.isBlank()) "" else " · v" + item.appVersion),
            fontSize = 10.sp,
            color = c.inkSoft,
            modifier = Modifier.padding(top = 4.dp),
        )
        if (expanded && item.detail.isNotBlank()) {
            Text(
                item.detail,
                fontSize = 12.sp,
                lineHeight = 18.sp,
                color = c.inkSoft,
                modifier = Modifier.padding(top = 8.dp),
            )
        }
    }
}
