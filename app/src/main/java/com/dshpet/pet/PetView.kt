package com.dshpet.pet

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RectF
import android.view.View
import com.dshpet.core.ClipLibrary

/**
 * Renders one animation frame of the pet.
 *
 * ## Coordinate model
 * The desktop draws every clip onto one shared 640x360 canvas, so the character
 * keeps its footing while fireworks, props and the whale expand around it.
 * Our clips are cropped per clip (see [ClipLibrary]) and stored at
 * [ClipLibrary.scale]; the crop origin is in `clips.json`.
 *
 * The overlay window is sized to the CURRENT clip's crop, so a transparent
 * window never swallows taps meant for the app underneath. The frame therefore
 * fills the window, and rotation pivots on the character's body centre, which
 * the controller converts into window-local pixels ([setPivot]).
 *
 * A cached `PorterDuff` paint is used with `FILTER_BITMAP_FLAG` so the scaled
 * WebP frames stay smooth without re-creating Paint objects per frame.
 */
class PetView(context: Context, private val library: ClipLibrary) : View(context) {

    private val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG)
    private val clearPaint = Paint().apply {
        xfermode = PorterDuffXfermode(PorterDuff.Mode.CLEAR)
    }
    private val destination = RectF()

    @Volatile private var frame: Bitmap? = null
    @Volatile private var flipX = false
    @Volatile private var rotation = 0f
    @Volatile private var probeRotation = 0f

    /** Body centre in window-local pixels — the rotation / mirror pivot. */
    @Volatile private var pivotX = 0f
    @Volatile private var pivotY = 0f

    /** Set by the controller each frame so [onDraw] can honour `noMirror`. */
    @Volatile var currentClipId: String? = null

    /** Sink for pointer events so the service can drive drag / click handling. */
    interface Listener {
        fun onPetDown(x: Float, y: Float)
        fun onPetMove(x: Float, y: Float)
        fun onPetUp(x: Float, y: Float)
        fun onPetLongPress(x: Float, y: Float)
    }

    var listener: Listener? = null

    fun setFrame(bitmap: Bitmap?, flip: Boolean, clipId: String?) {
        frame = bitmap
        flipX = flip
        currentClipId = clipId
        postInvalidateOnAnimation()
    }

    /** Rotation / mirror pivot, in window-local px. */
    fun setPivot(x: Float, y: Float) {
        pivotX = x
        pivotY = y
    }

    /**
     * Rotation in degrees around the body centre (golden spin).
     *
     * Named `setSpinRotation` on purpose: `View.setRotation` already exists and is a
     * property setter, so shadowing it would rotate the whole view through the
     * platform (including the window's touch rect) instead of just the sprite.
     */
    fun setSpinRotation(deg: Float) {
        if (deg == rotation) return
        rotation = deg
        postInvalidateOnAnimation()
    }

    /** Lean angle applied by the edge probe; composes with the golden spin. */
    fun setProbeRotation(deg: Float) {
        if (deg == probeRotation) return
        probeRotation = deg
        postInvalidateOnAnimation()
    }

    override fun onDraw(canvas: Canvas) {
        val bmp = frame
        if (bmp == null) {
            canvas.drawColor(0, PorterDuff.Mode.CLEAR)
            return
        }
        canvas.save()
        val total = rotation + probeRotation
        if (total != 0f) canvas.rotate(total, pivotX, pivotY)
        // a mirrored clip would show its on-screen text backwards; text_clips.json
        // records which ones must stay as authored
        val noMirror = library.clip(currentClipId)?.noMirror ?: false
        if (flipX && !noMirror) canvas.scale(-1f, 1f, pivotX, pivotY)
        // WebP frames are stored at ClipLibrary.scale, while the overlay's
        // dimensions are computed from the desktop crop and the user's scale.
        // Draw into the actual child bounds so the selected scale reaches the
        // pixels on screen instead of only changing the transparent window.
        destination.set(0f, 0f, width.toFloat(), height.toFloat())
        canvas.drawBitmap(bmp, null, destination, paint)
        canvas.restore()
    }
}
