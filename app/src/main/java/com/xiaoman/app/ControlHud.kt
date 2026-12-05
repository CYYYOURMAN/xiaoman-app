package com.xiaoman.app

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.roundToInt

/**
 * 操控时悬浮小窗：小满暖色卡片（图标 + 当前动作 + 步骤进度 + 停止按钮）。
 * - 可拖动；松手后自动贴左/右边缘（200ms 动画）
 * - 显示时出现、结束/停止/出错消失（SYSTEM_ALERT_WINDOW）
 */
class ControlHud(private val context: Context) {

    private val main = Handler(Looper.getMainLooper())
    private var windowManager: WindowManager? = null
    private var root: LinearLayout? = null
    private var actionView: TextView? = null
    private var progressView: TextView? = null
    private var params: WindowManager.LayoutParams? = null
    var onStop: (() -> Unit)? = null

    fun canDraw(): Boolean =
        android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.M || Settings.canDrawOverlays(context)

    @SuppressLint("ClickableViewAccessibility")
    fun show(action: String, step: Int, total: Int) {
        if (!canDraw()) return
        main.post {
            if (root == null) build()
            actionView?.text = action
            progressView?.text = "第 $step / $total 步"
            root?.visibility = View.VISIBLE
        }
    }

    fun update(action: String, step: Int, total: Int) {
        main.post {
            actionView?.text = action
            progressView?.text = "第 $step / $total 步"
        }
    }

    fun hide() {
        main.post {
            root?.visibility = View.GONE
            runCatching { windowManager?.removeView(root) }
            root = null
            windowManager = null
        }
    }

    private fun build() {
        val wm = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val density = context.resources.displayMetrics.density
        fun dp(value: Int) = (value * density).roundToInt()

        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                cornerRadius = dp(18).toFloat()
                setColor(Color.parseColor("#FBF7F1"))
                setStroke(dp(1), Color.parseColor("#E8D9C4"))
            }
            setPadding(dp(14), dp(10), dp(14), dp(10))
            elevation = dp(8).toFloat()
        }
        val title = TextView(context).apply {
            text = "小满正在操控手机"
            setTextColor(Color.parseColor("#6B5B45"))
            textSize = 12f
        }
        actionView = TextView(context).apply {
            text = "准备中"
            setTextColor(Color.parseColor("#2B2824"))
            textSize = 13f
        }
        progressView = TextView(context).apply {
            text = "第 0 / 0 步"
            setTextColor(Color.parseColor("#9B8B77"))
            textSize = 11f
        }
        val stop = TextView(context).apply {
            text = "停止"
            setTextColor(Color.parseColor("#A34A3A"))
            textSize = 12f
            setPadding(dp(8), dp(2), dp(8), dp(2))
            setOnClickListener {
                onStop?.invoke()
                hide()
            }
        }
        val header = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(title, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            addView(stop)
        }
        card.addView(header)
        card.addView(actionView)
        card.addView(progressView)

        val wmParams = WindowManager.LayoutParams(
            dp(220),
            WindowManager.LayoutParams.WRAP_CONTENT,
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            } else {
                @Suppress("DEPRECATION")
                WindowManager.LayoutParams.TYPE_PHONE
            },
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            android.graphics.PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = dp(16)
            y = dp(160)
        }
        var startX = 0
        var startY = 0
        var startTouchX = 0f
        var startTouchY = 0f
        card.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    startX = wmParams.x
                    startY = wmParams.y
                    startTouchX = event.rawX
                    startTouchY = event.rawY
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    wmParams.x = (startX + (event.rawX - startTouchX)).roundToInt()
                    wmParams.y = (startY + (event.rawY - startTouchY)).roundToInt()
                    runCatching { wm.updateViewLayout(card, wmParams) }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    snapToEdge(wm, card, wmParams)
                    true
                }
                else -> false
            }
        }
        runCatching { wm.addView(card, wmParams) }
        windowManager = wm
        root = card
        params = wmParams
    }

    /** 松手吸附到最近的一条竖边（200ms 动画）。 */
    private fun snapToEdge(wm: WindowManager, card: View, lp: WindowManager.LayoutParams) {
        val screenWidth = context.resources.displayMetrics.widthPixels
        val target = if (lp.x + card.width / 2 < screenWidth / 2) 16 else screenWidth - card.width - 16
        val from = lp.x
        val animator = android.animation.ValueAnimator.ofInt(from, target)
        animator.duration = 200
        animator.addUpdateListener {
            lp.x = it.animatedValue as Int
            runCatching { wm.updateViewLayout(card, lp) }
        }
        animator.start()
    }
}
