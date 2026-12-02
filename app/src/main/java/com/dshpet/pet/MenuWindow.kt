package com.dshpet.pet

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.PixelFormat
import android.os.Build
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import com.dshpet.ui.MenuBuilder
import com.dshpet.ui.MenuModel
import kotlin.math.max

/**
 * The pet's context menu, shown in its own overlay window so it can appear over
 * any app (the desktop equivalent of a right-click menu).
 */
class MenuWindow(private val ctx: Context) {

    private val wm = ctx.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val builder = MenuBuilder(ctx)
    private val root = MenuRoot(ctx)
    private var params: WindowManager.LayoutParams? = null
    private var attached = false

    var onAction: ((String) -> Unit)? = null
    var onDismiss: (() -> Unit)? = null

    /**
     * Supplies the children of a submenu that is filled on first expand.
     * 播放动画 needs this: it lists the real animation catalogue (and re-reads it
     * every time), so the tree cannot be a static constant.
     */
    var childProvider: ((String) -> List<MenuModel.Item>)? = null

    @SuppressLint("ClickableViewAccessibility")
    fun show(anchorX: Int, anchorY: Int) {
        if (attached) { dismiss(); return }
        val d = ctx.resources.displayMetrics
        // cap the panel so a tall menu never fills (or overflows) the screen
        val cap = (d.heightPixels * 3 / 5).coerceAtLeast(360)
        val maxW = (d.widthPixels * 8 / 10).coerceAtLeast(320)
        val menu = builder.build(
            items = MenuModel.defaultLayout(),
            onAction = { id ->
                dismiss()
                onAction?.invoke(id)
            },
            maxHeightPx = cap,
            childProvider = { id -> childProvider?.invoke(id) ?: emptyList() },
        )
        root.removeAllViews()
        root.addView(menu)

        // measure the panel content so we can give the window an explicit size
        // (WRAP_CONTENT overlay windows can end up with a wrong touch region)
        val vw = View.MeasureSpec.makeMeasureSpec(maxW, View.MeasureSpec.AT_MOST)
        val vh = View.MeasureSpec.makeMeasureSpec(cap, View.MeasureSpec.AT_MOST)
        root.measure(vw, vh)
        val mw = root.measuredWidth.coerceAtLeast(1)
        val mh = root.measuredHeight.coerceAtLeast(1)

        val lp = WindowManager.LayoutParams(
            mw,
            mh,
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            else
                @Suppress("DEPRECATION") WindowManager.LayoutParams.TYPE_PHONE,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            val maxX = (d.widthPixels - mw).coerceAtLeast(0)
            val maxY = (d.heightPixels - mh).coerceAtLeast(0)
            x = anchorX.coerceIn(0, maxX)
            y = anchorY.coerceIn(0, maxY)
        }
        params = lp
        try {
            wm.addView(root, lp)
            attached = true
            android.util.Log.i("MenuWindow", "shown at x=${lp.x} y=${lp.y} w=$mw h=$mh anchor=$anchorX,$anchorY cap=$cap")
        } catch (_: Throwable) {
            attached = false
        }
    }

    /** Dismiss when the user taps anywhere outside the panel (ACTION_OUTSIDE). */
    private inner class MenuRoot(context: Context) : FrameLayout(context) {
        override fun onInterceptTouchEvent(ev: MotionEvent): Boolean = false
        override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
            if (ev.action == MotionEvent.ACTION_OUTSIDE) {
                android.util.Log.i("MenuWindow", "outside tap - dismiss")
                dismiss()
                return true
            }
            if (ev.action == MotionEvent.ACTION_DOWN) {
                android.util.Log.i("MenuWindow", "panel touch down at ${ev.x.toInt()},${ev.y.toInt()} window ${width}x${height}")
            }
            return super.dispatchTouchEvent(ev)
        }
    }

    fun dismiss() {
        if (attached) {
            try { wm.removeView(root) } catch (_: Throwable) { }
            attached = false
        }
        onDismiss?.invoke()
    }

    fun isShowing() = attached
}
