package com.xiaoman.app

import com.xiaoman.app.AppState.Companion.KEY_PALETTE
import com.xiaoman.app.AppState.Companion.KEY_NIGHT_MODE
import com.xiaoman.app.AppState.Companion.KEY_NIGHT
import com.xiaoman.app.AppState.Companion.KEY_ANIM
import com.xiaoman.app.AppState.Companion.KEY_BUBBLE_ROUND
import com.xiaoman.app.AppState.Companion.KEY_BUBBLE_TAIL


    internal fun AppState.choosePalette(next: XmPalette) {
        palette = next
        prefs.edit().putString(KEY_PALETTE, next.key).apply()
    }

    internal fun AppState.chooseNightMode(next: XmNightMode) {
        nightMode = next
        prefs.edit().putString(KEY_NIGHT_MODE, next.key).apply()
    }

    internal fun AppState.updateNight(on: Boolean) {
        night = on
        prefs.edit().putBoolean(KEY_NIGHT, on).apply()
    }

    internal fun AppState.chooseFontSize(next: XmFontSize) {
        fontSize = next
        prefs.edit().putString("fontSize", next.name).apply()
    }

    internal fun AppState.chooseAnimLevel(next: XmAnimLevel) {
        animLevel = next
        prefs.edit().putString(KEY_ANIM, next.key).apply()
    }

    internal fun AppState.updateBubbleRounded(on: Boolean) {
        bubbleRounded = on
        prefs.edit().putBoolean(KEY_BUBBLE_ROUND, on).apply()
    }

    internal fun AppState.updateBubbleTail(on: Boolean) {
        bubbleTail = on
        prefs.edit().putBoolean(KEY_BUBBLE_TAIL, on).apply()
    }

    internal fun AppState.resolveNight(systemDark: Boolean): Boolean = when (nightMode) {
        XmNightMode.Manual -> night
        XmNightMode.FollowSystem -> systemDark
        XmNightMode.AlwaysLight -> false
    }

