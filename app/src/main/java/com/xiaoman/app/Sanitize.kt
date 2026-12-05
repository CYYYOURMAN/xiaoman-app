package com.xiaoman.app

/** 敏感信息脱敏：API key / Bearer token 不能进聊天记录、日志、错误气泡。 */
object Sanitize {
    private val patterns = listOf(
        Regex("sk-[A-Za-z0-9_\\-]{6,}"),
        Regex("(?i)bearer\\s+[A-Za-z0-9._\\-]{8,}"),
        Regex("(?i)(api[_-]?key\\s*[:=]\\s*)\\S+"),
    )

    fun text(input: String): String {
        var out = input
        patterns.forEach { regex -> out = regex.replace(out) { match -> if (match.value.lowercase().startsWith("api")) match.groupValues[1] + "***" else "***" } }
        return out
    }
}
