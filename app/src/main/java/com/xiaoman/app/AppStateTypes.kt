package com.xiaoman.app

data class UpdateInfo(val tag: String, val htmlUrl: String, val apkUrl: String)

data class XmPlanQuestion(
    val clientId: String,
    val eventId: String,
    val title: String,
    val text: String,
    val options: List<String>,
    val isPlanReview: Boolean,
)

/** 全局用量（历史累计，含已归档会话；跟会话级分开）。 */
data class GlobalStats(
    val conversations: Int,
    val messages: Int,
    val chars: Int,
    val estimatedTokens: Int,
)

