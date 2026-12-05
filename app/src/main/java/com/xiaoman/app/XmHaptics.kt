package com.xiaoman.app

import android.content.Context
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager

/** 统一触感入口：极轻、短促，禁止长震。 */
object XmHaptics {
    @Volatile private var lastAt = 0L

    private fun vib(context: Context): Vibrator? {
        return runCatching {
            if (Build.VERSION.SDK_INT >= 31) {
                val manager = context.getSystemService(VibratorManager::class.java)
                manager?.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            }
        }.getOrNull()
    }

    private fun one(context: Context, ms: Long, amp: Int) {
        if (Build.VERSION.SDK_INT < 26) return
        val now = System.currentTimeMillis()
        if (now - lastAt < 40) return
        lastAt = now
        runCatching {
            val v = vib(context) ?: return
            if (!v.hasVibrator()) return
            v.vibrate(VibrationEffect.createOneShot(ms, amp.coerceIn(1, 255)))
        }
    }

    /** 按钮/图标按下：极轻。 */
    fun press(context: Context) = one(context, 6, 30)

    /** 开关/长按：轻。 */
    fun toggle(context: Context) = one(context, 8, 38)

    /** 发送成功。 */
    fun send(context: Context) = one(context, 10, 45)

    /** 她回复完成（只一下）。 */
    fun done(context: Context) = one(context, 8, 35)

    /** 错误：两下轻震。 */
    fun error(context: Context) {
        one(context, 7, 40)
        runCatching {
            val v = vib(context) ?: return
            android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
                runCatching { v.vibrate(VibrationEffect.createOneShot(7, 40)) }
            }, 90)
        }
    }
}
