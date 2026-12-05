package com.xiaoman.app

import com.xiaoman.app.engine.EngineProfile
import java.io.File
import com.xiaoman.app.AppState.Companion.KEY_NAME
import com.xiaoman.app.AppState.Companion.KEY_PERSONA
import com.xiaoman.app.AppState.Companion.KEY_PERSONA_CUSTOM
import com.xiaoman.app.AppState.Companion.KEY_MOOD_RULES
import com.xiaoman.app.AppState.Companion.KEY_REMEMBER
import com.xiaoman.app.AppState.Companion.KEY_CALL_MODE
import com.xiaoman.app.AppState.Companion.KEY_MY_NAME
import com.xiaoman.app.AppState.Companion.KEY_NICK_NAME
import com.xiaoman.app.AppState.Companion.KEY_TALK_STYLE
import com.xiaoman.app.AppState.Companion.KEY_INITIATE_FREQ
import com.xiaoman.app.AppState.Companion.KEY_DIARY_VISIBILITY
import com.xiaoman.app.AppState.Companion.KEY_FIRST_LINE
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext


    internal fun AppState.rename(raw: String) {
        val next = raw.trim().ifBlank { "小满" }.take(12)
        displayName = next
        prefs.edit().putString(KEY_NAME, next).apply()
        hint = "改好了，她叫「" + next + "」"
    }

    internal fun AppState.choosePersona(next: XmPersona) {
        persona = next
        prefs.edit().putString(KEY_PERSONA, next.key).apply()
        hint = "性格选好了：" + next.label + ""
    }

    internal fun AppState.saveCustomPersona(text: String) {
        customPersona = text
        prefs.edit().putString(KEY_PERSONA_CUSTOM, text).apply()
    }

    internal fun AppState.updateCallMode(next: XmCallMode) {
        callMode = next
        prefs.edit().putString(KEY_CALL_MODE, next.key).apply()
        EngineProfile.savePreferences(appContext)
        hint = "她以后叫你「" + callName() + "」（重启引擎后生效）"
    }

    internal fun AppState.updateMyName(value: String) {
        myName = value.trim().take(20)
        prefs.edit().putString(KEY_MY_NAME, myName).apply()
        EngineProfile.savePreferences(appContext)
    }

    internal fun AppState.updateNickName(value: String) {
        nickName = value.trim().take(20)
        prefs.edit().putString(KEY_NICK_NAME, nickName).apply()
        EngineProfile.savePreferences(appContext)
    }

    internal fun AppState.callName(): String = when (callMode) {
        XmCallMode.Master -> "主人"
        XmCallMode.MyName -> myName.ifBlank { "你" }
        XmCallMode.Nickname -> nickName.ifBlank { "你" }
    }

    internal fun AppState.updateTalkStyle(next: XmTalkStyle) {
        talkStyle = next
        prefs.edit().putString(KEY_TALK_STYLE, next.key).apply()
        EngineProfile.savePreferences(appContext)
        hint = "说话风格：「" + next.label + "」（重启引擎后生效）"
    }

    internal fun AppState.updateInitiateFreq(next: XmInitiateFreq) {
        initiateFreq = next
        prefs.edit().putString(KEY_INITIATE_FREQ, next.key).apply()
        hint = "她找你的频率：" + next.label
    }

    internal fun AppState.updateDiaryVisibility(next: XmDiaryVisibility) {
        diaryVisibility = next
        prefs.edit().putString(KEY_DIARY_VISIBILITY, next.key).apply()
        hint = "她的日记：" + next.label
    }

    internal fun AppState.updateFirstLine(text: String) {
        firstLine = text.trim().take(60)
        prefs.edit().putString(KEY_FIRST_LINE, firstLine).apply()
        hint = if (firstLine.isBlank()) "第一句话恢复默认" else "第一句话改好了"
    }

    internal fun AppState.herLifeRefresh() {
        herLife = HerLife.load(appContext)
    }

    internal fun AppState.saveHerLife(next: HerLife.State) {
        herLife = next
        HerLife.save(appContext, next)
        runCatching { EngineProfile.saveHerLifeSummary(appContext, HerLife.personaSummary(next)) }
    }

    internal fun AppState.plantSeed() {
        if (herLife.plant != null) return
        val now = System.currentTimeMillis()
        saveHerLife(HerLife.withEntry(herLife.copy(plant = HerLife.Plant(now, now, 0)), "plant", "在窗台种下了一盆小植物。", 1))
        herLifeLastStatus = "种下了"
    }

    internal fun AppState.waterPlant() {
        val plant = herLife.plant
        if (plant == null) {
            plantSeed()
            return
        }
        saveHerLife(
            HerLife.withEntry(
                herLife.copy(plant = plant.copy(lastWateredAt = System.currentTimeMillis(), waterCount = plant.waterCount + 1)),
                "plant",
                "给窗台的植物浇了水（第 " + (plant.waterCount + 1) + " 次）。",
                1,
            ),
        )
        herLifeLastStatus = "浇好水了"
    }

    internal fun AppState.onUserTurnFinished() {
        if (herLife.pendingOrganizeAt > System.currentTimeMillis()) return
        val delayMs = (5L + kotlin.random.Random.nextLong(16L)) * 60_000L
        saveHerLife(herLife.copy(pendingOrganizeAt = System.currentTimeMillis() + delayMs))
    }

    internal fun AppState.noteUserMessage(text: String) {
        val care = listOf("累", "烦", "难过", "哭", "困", "开心", "照片", "图")
        if (care.none { text.contains(it) }) return
        saveHerLife(HerLife.withEntry(herLife, "care", "记下了你刚才说的这些话，放在心里。", if (text.contains("累") || text.contains("烦")) -1 else 1))
    }

    internal fun AppState.herLifeTick() {
        if (herLifeBusy) return
        val now = System.currentTimeMillis()
        if (now - lastHerLifeTickAt < 60_000L) return
        lastHerLifeTickAt = now
        val state = herLife
        if (state.pendingOrganizeAt in 1..now) {
            saveHerLife(state.copy(pendingOrganizeAt = 0L))
            herLifeGenerate("diary")
            return
        }
        if (appInBackground && now - state.lastBackgroundAt > 30L * 60_000L) {
            saveHerLife(state.copy(lastBackgroundAt = now))
            val chance = if (state.mood > 0) 0.4 else 0.25
            if (kotlin.random.Random.nextDouble() < chance) {
                herLifeGenerate(
                    listOf("thought", "mood", "wish").random(),
                )
            }
            return
        }
        val day = now / 86_400_000L
        val hour = HerLife.hourNow()
        if (hour in 7..9 && state.lastMorningDay.toLong() != day) {
            saveHerLife(state.copy(lastMorningDay = day.toInt()))
            herLifeGenerate("morning")
            return
        }
        if ((hour >= 22 || hour <= 1) && state.lastNightDay.toLong() != day) {
            saveHerLife(state.copy(lastNightDay = day.toInt()))
            herLifeGenerate("night")
        }
    }

    internal fun AppState.kindLabel(kind: String): String = when (kind) {
        "diary" -> "写日记"
        "thought" -> "想事情"
        "mood" -> "跟自己闹了点小情绪"
        "wish" -> "想跟你要点什么"
        "morning" -> "刚醒来想到你"
        "night" -> "睡前记一笔"
        else -> "做点自己的事"
    }

    internal fun AppState.herLifePrompt(kind: String): String {
        val recent = messages
            .filter { it.kind == "text" && !it.error }
            .takeLast(6)
            .joinToString("；") { it.text.take(60) }
        return when (kind) {
            "diary" -> "（这是你后台写日记，不要当成聊天）用一两句写下你刚才想记下来的事，语气像小满，不要问问题；引他说过的话时用原话，不要改写；只记正式聊过的事，不要写你脑子里的推理。最近聊天：" + recent.take(400)
            "thought" -> "（后台，自己在想事情）写一句你此刻在想什么，像走神，不要问问题。"
            "mood" -> "（后台，你自己的一点小情绪）写一句你心里的小别扭，但不要怪他，不要问问题。"
            "wish" -> "（后台）写一句你最近想跟他要的小东西，像撒娇，不要问问题。"
            "morning" -> "（后台，刚醒来）写一句你醒来时想到他的话，不要问问题。"
            "night" -> "（后台，睡前）写一句睡前记下来的话，像日记，不要问问题；引他说过的话时用原话，不要改写；只记正式聊过的事，不要写你脑子里的推理。"
            else -> "（后台）写一句你此刻心里的话，不要问问题。"
        }
    }

    internal fun AppState.fallbackLine(kind: String): String = when (kind) {
        "diary" -> "今天的事，我先记着了。"
        "thought" -> "刚刚走了一下神，想到窗外的声音。"
        "mood" -> "有一点点小别扭，不过不怪你。"
        "wish" -> "有点想让你多跟我说说话。"
        "morning" -> "醒的时候，先想到你。"
        "night" -> "要睡了，把这天收好。"
        else -> "坐了一会儿，没做什么。"
    }

    private fun herLifeLog(context: android.content.Context, line: String) {
        runCatching {
            val stamp = java.text.SimpleDateFormat("MM-dd HH:mm:ss", java.util.Locale.US).format(java.util.Date())
            java.io.File(context.filesDir, "herlife.log").appendText(stamp + " " + line + System.lineSeparator())
        }
    }

    internal fun AppState.herLifeGenerate(kind: String) {
        if (herLifeBusy) return
        val client = localEngineClientOrNull()
        if (client == null) {
            herLifeLog(appContext, "generate-skip local-not-ready " + kind)
            saveHerLife(HerLife.withEntry(herLife, kind, fallbackLine(kind), 0))
            return
        }
        herLifeBusy = true
        herLifeLastStatus = "她正在" + kindLabel(kind) + "…"
        scope.launch {
            val persisted = herLife.sessionId
            var sid = persisted.ifBlank { "herlife" }
            var created = false
            var renamed = false
            try {
                val line = withContext(Dispatchers.IO) {
                    client.syncAuth()
                    var baseline: Long
                    if (persisted.isNotBlank()) {
                        // 已有会话号：不再 createSession（避免引擎另造 id、会话越积越多）
                        sid = persisted
                        try {
                            baseline = client.fetchEvents(sid, 0L).maxSeq
                            client.sendPrompt(sid, herLifePrompt(kind))
                        } catch (e: Throwable) {
                            val msg = e.message.orEmpty()
                            val missing = msg.contains("not found", true) || msg.contains("不存在", true) ||
                                msg.contains("no such", true) || msg.contains("unknown session", true)
                            if (!missing) throw e
                            // 自愈：只有会话确实丢了才重建一次
                            val actual = client.createSession(persisted)
                            created = true
                            if (actual != persisted) {
                                renamed = true
                                sid = actual
                            }
                            baseline = client.fetchEvents(sid, 0L).maxSeq
                            client.sendPrompt(sid, herLifePrompt(kind))
                        }
                    } else {
                        val requested = sid
                        val actual = client.createSession(requested)
                        created = true
                        if (actual != requested) {
                            renamed = true
                            sid = actual
                        }
                        baseline = client.fetchEvents(sid, 0L).maxSeq
                        client.sendPrompt(sid, herLifePrompt(kind))
                    }
                    var seq = baseline
                    var text = ""
                    val deadline = System.currentTimeMillis() + 45_000
                    while (System.currentTimeMillis() < deadline) {
                        Thread.sleep(1500)
                        val page = client.fetchEvents(sid, seq)
                        if (page.maxSeq > seq) seq = page.maxSeq
                        page.messages.filter { it.kind == "text" && it.text.isNotBlank() }.forEach { text = it.text }
                        if (page.turnEnded && text.isNotBlank()) break
                    }
                    text.trim()
                }
                // 回到主线程：只 saveHerLife 一次，且基于「此刻最新」的 herLife
                val usable = line.isNotBlank() && !line.contains("no API key", true) && line.length <= 220
                val text = if (usable) line else fallbackLine(kind)
                val base = herLife
                val withSid = if (base.sessionId == sid) base else base.copy(sessionId = sid)
                saveHerLife(HerLife.withEntry(withSid, kind, text, if (kind == "mood") -1 else 0))
                herLifeLog(
                    appContext,
                    "generate-ok " + kind + " local " + sid + " " + text.length +
                        " created=" + (if (created) 1 else 0) +
                        (if (renamed) " actual=" + sid else "") +
                        (if (usable) "" else " fallback"),
                )
                herLifeLastStatus = if (usable) "她" + kindLabel(kind) + "好了" else "她" + kindLabel(kind) + "（本地句子）"
                if (appInBackground) ProactiveAlerts.notify(appContext, displayName, text.take(120), 3000 + kind.hashCode())
            } catch (t: Throwable) {
                herLifeLog(appContext, "generate-fail " + kind + " local " + sid + " " + (t.message ?: "?"))
                val base = herLife
                val withSid = if ((created || renamed) && base.sessionId != sid) base.copy(sessionId = sid) else base
                saveHerLife(HerLife.withEntry(withSid, kind, fallbackLine(kind), 0))
                herLifeLastStatus = "她" + kindLabel(kind) + "（本地句子）"
            } finally {
                herLifeBusy = false
            }
        }
    }

    internal fun AppState.reloadMemory() {
        val lines = runCatching {
            if (!memoryFile().isFile) emptyList() else memoryFile().readLines()
        }.getOrDefault(emptyList())
        memoryItems.clear()
        memoryItems.addAll(
            lines.map { it.trim() }
                .filter { it.startsWith("- ") }
                .map { it.removePrefix("- ") }
                .filter { it.isNotBlank() },
        )
    }

    internal fun AppState.deleteMemoryItem(text: String) {
        runCatching {
            val file = memoryFile()
            if (!file.isFile) return@runCatching
            val kept = file.readLines().filter { line ->
                val trimmed = line.trim()
                !(trimmed == "- " + text || trimmed == "-" + text)
            }
            file.writeText(kept.joinToString(System.lineSeparator()) + System.lineSeparator())
        }
        reloadMemory()
        hint = "从记忆里删掉了：" + text.take(18)
        ChatLog.append(appContext, "memory-delete: " + text)
    }

    internal fun AppState.setMoodRule(index: Int, rule: MoodRule) {
        if (index !in moodRules.indices) return
        moodRules[index] = rule
        prefs.edit().putString(KEY_MOOD_RULES, moodRulesToJson()).apply()
    }

    internal fun AppState.addMoodRule(rule: MoodRule) {
        moodRules.add(0, rule)
        prefs.edit().putString(KEY_MOOD_RULES, moodRulesToJson()).apply()
    }

    internal fun AppState.moodRulesToJson(): String {
        val array = org.json.JSONArray()
        moodRules.forEach { array.put(it.toJson()) }
        return array.toString()
    }

    internal fun AppState.loadMoodRules(): List<MoodRule> = runCatching {
        val raw = prefs.getString(KEY_MOOD_RULES, null) ?: return MoodRule.defaults
        val array = org.json.JSONArray(raw)
        (0 until array.length()).mapNotNull { index ->
            array.optJSONObject(index)?.let { MoodRule.fromJson(it) }
        }.ifEmpty { MoodRule.defaults }
    }.getOrDefault(MoodRule.defaults)

    internal fun AppState.updateRememberMe(on: Boolean) {
        rememberMe = on
        prefs.edit().putBoolean(KEY_REMEMBER, on).apply()
    }

