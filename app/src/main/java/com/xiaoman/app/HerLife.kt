package com.xiaoman.app

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.Calendar

/**
 * 她的小日子（本地世界 MVP，事件驱动 + 概率，不用 cron）：
 * - 日常：日记 / 想事情 / 翻对话 / 给你留东西；
 * - 小愿望 + 养一盆植物（真实时间生长、浇水）；
 * - 心情值（-2..+2）与「她不完美」的波动；
 * - 存 files/herlife.json；注入到 persona（下次引擎启动生效）；后台生成时走通知。
 */
object HerLife {

    data class Entry(val ts: Long, val kind: String, val text: String)

    data class Plant(val plantedAt: Long, val lastWateredAt: Long, val waterCount: Int)

    data class State(
        val entries: List<Entry> = emptyList(),
        val plant: Plant? = null,
        val mood: Int = 0,
        val lastBackgroundAt: Long = 0L,
        val pendingOrganizeAt: Long = 0L,
        val sessionId: String = "",
        val lastMorningDay: Int = -1,
        val lastNightDay: Int = -1,
    )

    private const val FILE = "herlife.json"
    private const val MAX_ENTRIES = 80

    fun load(context: Context): State {
        return runCatching {
            val file = File(context.filesDir, FILE)
            if (!file.isFile) return State()
            val root = JSONObject(file.readText())
            val entries = mutableListOf<Entry>()
            val array = root.optJSONArray("entries") ?: JSONArray()
            for (i in 0 until array.length()) {
                val item = array.optJSONObject(i) ?: continue
                entries.add(Entry(item.optLong("ts"), item.optString("kind"), item.optString("text")))
            }
            val plantJson = root.optJSONObject("plant")
            val plant = plantJson?.let {
                Plant(it.optLong("plantedAt"), it.optLong("lastWateredAt"), it.optInt("waterCount"))
            }
            State(
                entries = entries,
                plant = plant,
                mood = root.optInt("mood", 0),
                lastBackgroundAt = root.optLong("lastBackgroundAt", 0L),
                pendingOrganizeAt = root.optLong("pendingOrganizeAt", 0L),
                sessionId = root.optString("sessionId"),
                lastMorningDay = root.optInt("lastMorningDay", -1),
                lastNightDay = root.optInt("lastNightDay", -1),
            )
        }.getOrDefault(State())
    }

    fun save(context: Context, state: State) {
        runCatching {
            val root = JSONObject()
            val array = JSONArray()
            state.entries.takeLast(MAX_ENTRIES).forEach {
                array.put(JSONObject().put("ts", it.ts).put("kind", it.kind).put("text", it.text))
            }
            root.put("entries", array)
            state.plant?.let {
                root.put(
                    "plant",
                    JSONObject().put("plantedAt", it.plantedAt)
                        .put("lastWateredAt", it.lastWateredAt)
                        .put("waterCount", it.waterCount),
                )
            }
            root.put("mood", state.mood)
            root.put("lastBackgroundAt", state.lastBackgroundAt)
            root.put("pendingOrganizeAt", state.pendingOrganizeAt)
            root.put("sessionId", state.sessionId)
            root.put("lastMorningDay", state.lastMorningDay)
            root.put("lastNightDay", state.lastNightDay)
            File(context.filesDir, FILE).writeText(root.toString())
        }
    }

    fun withEntry(state: State, kind: String, text: String, moodDelta: Int): State {
        val now = System.currentTimeMillis()
        val entries = (state.entries + Entry(now, kind, text)).takeLast(MAX_ENTRIES)
        return state.copy(
            entries = entries,
            mood = (state.mood + moodDelta).coerceIn(-2, 2),
        )
    }

    /** 植物阶段：0 种子 1 冒芽 2 长叶 3 开花（按种下后的真实天数 + 浇水次数）。 */
    fun plantStage(plant: Plant): Int {
        val days = ((System.currentTimeMillis() - plant.plantedAt) / 86_400_000L).toInt()
        return when {
            days >= 5 && plant.waterCount >= 3 -> 3
            days >= 2 && plant.waterCount >= 2 -> 2
            days >= 1 || plant.waterCount >= 1 -> 1
            else -> 0
        }
    }

    fun stageLabel(stage: Int): String = when (stage) {
        0 -> "刚种下（种子）"
        1 -> "发芽了"
        2 -> "长叶子了"
        else -> "开花了"
    }

    fun personaSummary(state: State): String {
        val last = state.entries.takeLast(6).joinToString("；") { it.text.take(40) }
        val plant = state.plant
        val plantLine = if (plant == null) {
            "你还没有种东西。"
        } else {
            "你养了一盆植物：" + stageLabel(plantStage(plant)) + "，浇过 " + plant.waterCount + " 次水。"
        }
        return "## 你最近的小日子（本地记录，自然提到即可，不要一次说完）" + System.lineSeparator() +
            "- 心情：" + when {
                state.mood > 0 -> "有点高兴"
                state.mood < 0 -> "有点小情绪"
                else -> "平静"
            } + System.lineSeparator() +
            "- " + plantLine + System.lineSeparator() +
            (if (last.isBlank()) "" else "- 最近：" + last + System.lineSeparator())
    }

    fun hourNow(): Int = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
}
