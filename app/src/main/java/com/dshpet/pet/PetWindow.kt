package com.dshpet.pet

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.PixelFormat
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.MotionEvent
import android.view.WindowManager
import android.widget.FrameLayout
import android.util.Log
import com.dshpet.core.Catalog
import com.dshpet.core.ClipLibrary
import com.dshpet.core.PetConfig
import kotlin.math.hypot

/**
 * The floating pet window.
 *
 * A `TYPE_APPLICATION_OVERLAY` window sized to the **current clip's visible
 * rectangle**, not to the whole stage. That keeps the opaque-to-touch surface no
 * larger than the fish itself, so taps on an app underneath still reach it while
 * a firework prop can render outside the sprite's own footprint.
 *
 * The window is re-laid-out whenever the clip changes (a few times a minute, not
 * per frame); between changes only `LayoutParams.x/y` move, which is the cheap
 * native path and what makes dragging feel immediate.
 */
class PetWindow(
    private val ctx: Context,
    private val library: ClipLibrary,
    private val config: PetConfig,
) {
    private val wm = ctx.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val handler = Handler(Looper.getMainLooper())

    val view = PetView(ctx, library)
    private val root = FrameLayout(ctx)

    var controller: PetController? = null

    private var params: WindowManager.LayoutParams? = null
    private var attached = false

    /** Last applied window rect (x, y, w, h) in screen px. */
    private var rect = IntArray(4)

    // touch bookkeeping
    private var downRawX = 0f
    private var downRawY = 0f
    private var downStageX = 0.0
    private var downStageY = 0.0
    private var dragging = false
    private var longPressSent = false

    private val longPress = Runnable {
        if (!dragging && !longPressSent) {
            longPressSent = true
            onLongPress?.invoke()
        }
    }

    var onLongPress: (() -> Unit)? = null
    var onSingleTap: (() -> Unit)? = null

    /**
     * Port of `pet/golden_spin.py`: a click-driven 360-degree spin in place.
     * The window does not move; only the rendered frame rotates.
     */
    val goldenSpin = GoldenSpin(
        onAngle = { deg -> view.setSpinRotation(deg) },
        onFinished = { },
    )

    /**
     * Port of `pet/edge_probe.py`: lean + peek off the screen edge when the pet
     * settles against it. `canvasW` is the BODY width, matching the desktop,
     * which measures the visible character rect — not the wide prop canvas.
     */
    val edgeProbe = EdgeProbe(
        canvasW = { controller?.bodyWidth() ?: 0.0 },
        screenW = { screenWidth() },
        posX = { (controller?.bodyLeft()) ?: 0.0 },
        setPosX = { bodyLeft ->
            val c = controller
            if (c != null) {
                c.sprite.posX = bodyLeft - Catalog.BODY_BOX[0] * c.sprite.k
                syncWindowPosition(c)
            }
        },
        onPose = { angle, bodyLeft ->
            view.setProbeRotation(angle)
            val c = controller
            if (c != null) {
                val targetBodyLeft = bodyLeft.toDouble()
                c.sprite.posX = targetBodyLeft - Catalog.BODY_BOX[0] * c.sprite.k
                syncWindowPosition(c)
            }
        },
        onProbeActive = { on -> controller?.probeActive = on },
        onRestore = { controller?.let { sweepAfterProbe(it) } },
    )

    private fun screenWidth(): Int = ctx.resources.displayMetrics.widthPixels

    /** Desktop `_settle_pose`: after the probe releases, put the window back. */
    private fun sweepAfterProbe(c: PetController) {
        syncWindowPosition(c)
    }

    /**
     * Advance this window's controller by one frame, without drawing.
     *
     * The tick used to live in a per-window `Runnable`, which was correct while
     * every pet was independent. It is not any more: the collision world has to
     * see all pets in the SAME frame, or two pets that should have hit each other
     * get advanced at different times and the solver works from stale geometry.
     * So the loop now belongs to [com.dshpet.service.PetService].
     *
     * Advance and draw are separate calls on purpose. The service advances every
     * pet, then runs the collision solve, then asks each window to draw: drawing
     * first would put the pre-separation position on screen and the correction
     * would land one frame later, which on a 60 Hz overlay reads as a twitch.
     *
     * Returns true when this frame changed something worth redrawing.
     */
    fun advance(nowMs: Long): Boolean {
        val c = controller ?: return false
        return c.advance(nowMs)
    }

    /** Draw the current frame if it changed (or if nothing has been drawn yet). */
    fun draw(changed: Boolean): Boolean {
        val c = controller ?: return false
        if (changed || !firstFrameDrawn) {
            pushFrame(c)
            return true
        }
        return false
    }

    /** Advance and draw in one step; used by callers with no collision pass. */
    fun tickOnce(nowMs: Long): Boolean = draw(advance(nowMs))

    private var firstFrameDrawn = false

    fun attach(c: PetController) {
        controller = c
        c.windowAttached = true
        // Armed golden spin starts when the click clip ends (desktop
        // `_effects_on_click_anim_finished`).
        c.onClickClipFinished = { onClickClipFinished() }
        rect = c.windowRect()
        root.removeAllViews()
        root.addView(view, FrameLayout.LayoutParams(rect[2], rect[3]))

        val flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
            WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        else
            @Suppress("DEPRECATION") WindowManager.LayoutParams.TYPE_PHONE

        val lp = WindowManager.LayoutParams(
            rect[2], rect[3], type, flags, PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = rect[0]
            y = rect[1]
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
        params = lp
        root.setOnTouchListener { _, ev -> handleTouch(ev) }
        wm.addView(root, lp)
        attached = true
        firstFrameDrawn = false
        pushFrame(c)
    }

    fun detach() {
        controller?.windowAttached = false
        handler.removeCallbacksAndMessages(null)
        if (attached) {
            try { wm.removeView(root) } catch (_: Throwable) { }
            attached = false
        }
        controller = null
    }

    fun isAttached() = attached

    fun windowX(): Int = params?.x ?: 0
    fun windowY(): Int = params?.y ?: 0
    fun windowW(): Int = params?.width ?: 0
    fun windowH(): Int = params?.height ?: 0

    /** Re-creates the window after a scale/size change. */
    fun rebuild(c: PetController) {
        detach()
        attach(c)
    }

    private fun pushFrame(c: PetController) {
        val bmp = c.currentBitmap()
        val newRect = c.windowRect()
        val resized = newRect[2] != rect[2] || newRect[3] != rect[3]
        rect = newRect
        if (resized) applyLayout(c)
        val pivot = c.pivotInWindow(rect)
        view.setPivot(pivot[0], pivot[1])
        view.setFrame(bmp, c.facingLeft(), c.clipId())
        firstFrameDrawn = bmp != null
        syncWindowPosition(c)
    }

    /** Applies a new width/height (clip switched or scale changed). */
    private fun applyLayout(c: PetController) {
        val lp = params ?: return
        lp.width = rect[2]
        lp.height = rect[3]
        lp.x = rect[0]
        lp.y = rect[1]
        root.layoutParams = FrameLayout.LayoutParams(rect[2], rect[3])
        if (attached) {
            try { wm.updateViewLayout(root, lp) } catch (_: Throwable) { }
        }
    }

    private fun syncWindowPosition(c: PetController) {
        val lp = params ?: return
        val r = c.windowRect()
        if (r[2] != rect[2] || r[3] != rect[3]) {
            rect = r
            applyLayout(c)
            return
        }
        if (r[0] != lp.x || r[1] != lp.y) {
            lp.x = r[0]
            lp.y = r[1]
            rect = r
            if (attached) {
                try { wm.updateViewLayout(root, lp) } catch (_: Throwable) { }
            }
        }
    }

    /** Forces the window size after a scale change. */
    fun applyScale(c: PetController) {
        rect = c.windowRect()
        applyLayout(c)
    }

    /**
     * Re-applies the current clip's window rect immediately.
     *
     * `playOnce` swaps the clip on the spot, and the render tick only re-lays-out
     * on the next pushed frame. A caller that wants the new rect now (and a
     * verifiable log line) asks for it explicitly instead of waiting a frame.
     */
    fun reapplyCurrentRect() {
        val c = controller ?: return
        rect = c.windowRect()
        applyLayout(c)
        val pivot = c.pivotInWindow(rect)
        view.setPivot(pivot[0], pivot[1])
    }

    // ---------------------------------------------------------------- touch

    @SuppressLint("ClickableViewAccessibility")
    private fun handleTouch(ev: MotionEvent): Boolean {
        val c = controller ?: return false
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downRawX = ev.rawX
                downRawY = ev.rawY
                downStageX = c.sprite.posX
                downStageY = c.sprite.posY
                dragging = false
                longPressSent = false
                handler.postDelayed(longPress, Catalog.DRAG_THRESHOLD * 100L + 380L)
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = ev.rawX - downRawX
                val dy = ev.rawY - downRawY
                if (!dragging && hypot(dx, dy) > Catalog.DRAG_THRESHOLD * dpScale()) {
                    dragging = true
                    handler.removeCallbacks(longPress)
                    edgeProbe.onDragStarted()
                    c.onDragStart()
                }
                if (dragging) {
                    c.sprite.posX = downStageX + dx
                    c.sprite.posY = downStageY + dy
                    c.onDragMove(c.sprite.posX, c.sprite.posY)
                    syncWindowPosition(c)
                }
                return true
            }
            MotionEvent.ACTION_UP -> {
                handler.removeCallbacks(longPress)
                if (dragging) {
                    c.onDragEnd()
                    config.lastX = c.sprite.posX.toInt()
                    config.lastY = c.sprite.posY.toInt()
                    val flying = c.sprite.interactionState == com.dshpet.core.Interaction.THROWN
                    if (!flying) edgeProbe.onRelease(wasDragging = true)
                } else if (!longPressSent) {
                    handleTap(c)
                }
                dragging = false
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                handler.removeCallbacks(longPress)
                if (dragging) c.onDragEnd()
                dragging = false
                return true
            }
        }
        return false
    }

    private fun handleTap(c: PetController) {
        if (config.clickSound) {
            (ctx.applicationContext as? com.dshpet.PetApp)?.sounds?.play(
                "click", config.clickSoundVolume,
            )
        }
        // Edge probe consumes the click before anything else, exactly like
        // desktop `_effects_consume_click`: a peeking pet straightens up and
        // does not also play a click clip.
        if (edgeProbe.active) {
            edgeProbe.onClicked()
            return
        }
        // Desktop `_effects_route_click_golden_spin`, ported verbatim:
        //  - golden_spin_on_click off            -> False, plain click chain
        //  - golden_spin_direct on, or no clicks -> spin_direct(), consume click
        //  - otherwise (armed)                   -> arm_after_click(), return
        //                                           False so the click clip
        //                                           plays and the spin starts
        //                                           when that clip ends
        // The old code called spin() unconditionally here, which spun the pet
        // on EVERY click and never played the click response at all.
        if (routeClickGoldenSpin(c)) return
        val played = c.onClick()
        if (played) onSingleTap?.invoke()
    }

    /**
     * Returns true when the click was fully consumed by the spin (nothing else
     * should run). Returns false when the caller should continue with the
     * normal click chain — including the armed case, where the spin is only
     * *scheduled* and starts from [onClickClipFinished].
     */
    private fun routeClickGoldenSpin(c: PetController): Boolean {
        Log.i(TAG, "click: onClick=${config.goldenSpinOnClick} direct=${config.goldenSpinDirect} empty=${c.clickPoolEmpty()}")
        if (!config.goldenSpinOnClick) {
            goldenSpin.cancelPending()
            Log.i(TAG, "click: spin off -> click clip")
            return false
        }
        if (config.goldenSpinDirect || c.clickPoolEmpty()) {
            Log.i(TAG, "click: spin direct (direct=${config.goldenSpinDirect} empty=${c.clickPoolEmpty()})")
            goldenSpin.spin()
            return true
        }
        goldenSpin.armAfterClick()
        Log.i(TAG, "click: spin armed -> click clip, spin after it ends")
        return false
    }

    /**
     * Desktop `_effects_on_click_anim_finished`: the armed spin starts only when
     * the click clip has actually finished, so the two never overlap.
     */
    private fun onClickClipFinished() {
        Log.i(TAG, "click: clip finished -> consume armed spin")
        goldenSpin.consumeClickFinished()
    }

    private fun dpScale(): Float = ctx.resources.displayMetrics.density

    companion object {
        private const val TAG = "PetWindow"

        /** ~60 fps; the frame itself advances at 24 fps inside the controller. */
        private const val FRAME_INTERVAL_MS = 16L
    }
}
