package com.xiaoman.app

import android.content.Context
import android.content.SharedPreferences

/** App 统一 SharedPreferences（"xiaoman"），避免各文件各写一份。 */
internal object Prefs {
    fun of(context: Context): SharedPreferences =
        context.getSharedPreferences("xiaoman", Context.MODE_PRIVATE)
}
