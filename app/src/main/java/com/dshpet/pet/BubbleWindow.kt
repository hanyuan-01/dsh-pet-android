package com.dshpet.pet

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.max

/**
 * The speech bubble that pops above the pet's head.
 *
 * It lives in its own overlay window so the pet window can stay exactly the size
 * of the sprite (small touch surface, cheap compositing). The bubble is
 * click-through and auto-dismisses.
 */
class BubbleWindow(private val ctx: Context) {

    private val wm = ctx.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val handler = Handler(Looper.getMainLooper())

    private val text = TextView(ctx).apply {
        textSize = 13.5f
        setTextColor(0xFF1B2430.toInt())
        maxWidth = (260 * ctx.resources.displayMetrics.density).toInt()
        setLineSpacing(2f, 1f)
    }

    private val bubble = LinearLayout(ctx).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(14), dp(10), dp(14), dp(12))
        background = GradientDrawable().apply {
            cornerRadius = dp(14).toFloat()
            setColor(0xF2FFFFFF.toInt())
            setStroke(dp(1), 0x33203040)
        }
        addView(text)
    }

    private var params: WindowManager.LayoutParams? = null
    private var attached = false

    private val dismiss = Runnable { hide() }

    @SuppressLint("ClickableViewAccessibility")
    fun show(message: String, anchorX: Int, anchorY: Int, anchorW: Int, durationMs: Long = 4200) {
        if (message.isBlank()) return
        text.text = message
        val lp = params ?: WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            else
                @Suppress("DEPRECATION") WindowManager.LayoutParams.TYPE_PHONE,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                // Bubble anchors are measured in PetController's full-display
                // coordinates. Match PetWindow so status-bar insets are not
                // added again when WindowManager places the bubble.
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
        }

        // measure so the bubble can be centred over the pet head
        bubble.measure(
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
        )
        val w = bubble.measuredWidth
        val h = bubble.measuredHeight
        lp.x = max(0, anchorX + anchorW / 2 - w / 2)
        lp.y = max(0, anchorY - h - dp(8))
        params = lp

        if (!attached) {
            try {
                wm.addView(bubble, lp)
                attached = true
            } catch (t: Throwable) {
                android.util.Log.w("BubbleWindow", "show failed: $t")
                return
            }
        } else {
            try { wm.updateViewLayout(bubble, lp) } catch (_: Throwable) { }
        }
        android.util.Log.i("BubbleWindow", "show: \"${message.take(24)}\" at x=${lp.x} y=${lp.y} w=$w h=$h dur=$durationMs")
        bubble.alpha = 1f
        handler.removeCallbacks(dismiss)
        handler.postDelayed(dismiss, durationMs)
    }

    fun hide() {
        handler.removeCallbacks(dismiss)
        if (attached) {
            try { wm.removeView(bubble) } catch (_: Throwable) { }
            attached = false
        }
    }

    fun isShowing() = attached

    private fun dp(v: Int): Int = (v * ctx.resources.displayMetrics.density).toInt()
}
