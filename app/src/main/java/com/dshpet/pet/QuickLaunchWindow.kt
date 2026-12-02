package com.dshpet.pet

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.PixelFormat
import android.os.Build
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.dshpet.tools.AppLauncher

/**
 * Floating "quick launch" list (desktop `quick_launch` menu): every installed
 * app with a launcher icon, one line each; tapping launches it.
 */
class QuickLaunchWindow(private val ctx: Context) {

    private val wm = ctx.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val density = ctx.resources.displayMetrics.density

    private var attached = false
    private var params: WindowManager.LayoutParams? = null
    private var rootView: View? = null

    @SuppressLint("ClickableViewAccessibility")
    fun show(anchorX: Int, anchorY: Int) {
        if (attached) { dismiss(); return }

        val list = AppLauncher.launchableApps(ctx).take(60)

        val column = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(8), dp(8), dp(8), dp(8))
            background = android.graphics.drawable.GradientDrawable().apply {
                cornerRadius = dp(14).toFloat()
                setColor(0xF2FFFFFF.toInt())
                setStroke(dp(1), 0x33203040)
            }
        }
        column.addView(TextView(ctx).apply {
            text = "快捷启动（共 ${list.size} 个应用）"
            textSize = 13f
            setTextColor(0xFF5A6A7A.toInt())
            setPadding(dp(6), 0, dp(6), dp(6))
        })
        for ((pkg, label) in list) {
            column.addView(TextView(ctx).apply {
                text = label
                textSize = 14.5f
                setTextColor(0xFF1B2430.toInt())
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(10), dp(9), dp(10), dp(9))
                isClickable = true
                setOnClickListener {
                    dismiss()
                    AppLauncher.launch(ctx, pkg)
                }
            })
        }
        val root = ScrollView(ctx).apply {
            isVerticalScrollBarEnabled = false
            addView(column)
        }
        root.setOnClickListener { dismiss() }

        val lp = WindowManager.LayoutParams(
            (300 * density).toInt(),
            WindowManager.LayoutParams.WRAP_CONTENT,
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            else
                @Suppress("DEPRECATION") WindowManager.LayoutParams.TYPE_PHONE,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            val screenW = ctx.resources.displayMetrics.widthPixels
            x = anchorX.coerceIn(0, maxOf(0, screenW - (300 * density).toInt()))
            y = anchorY
        }
        params = lp
        rootView = root
        try {
            wm.addView(root, lp)
            attached = true
        } catch (_: Throwable) {
            attached = false
        }
    }

    fun dismiss() {
        val rv = rootView
        if (rv != null && attached) {
            try { wm.removeView(rv) } catch (_: Throwable) { }
        }
        rootView = null
        attached = false
    }

    fun isShowing() = attached

    private fun dp(v: Int) = (v * density).toInt()
}