package com.dshpet.capture

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.Image
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.util.Log
import com.dshpet.R
import com.dshpet.ui.ChatActivity

/**
 * Screen capture via MediaProjection, replacing the desktop `pet.screen_capture.*`
 * Windows GDI path.
 *
 * The desktop grabs the screen and either OCRs it locally (RapidOCR) or sends it
 * to a vision model. Android forbids silent capture, so the user grants a token
 * once per session; we keep a single ImageReader alive while the token lasts and
 * hand out frames on demand.
 */
class ScreenCaptureService : Service() {

    private var projection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var reader: ImageReader? = null
    private var thread: HandlerThread? = null
    private var handler: Handler? = null

    override fun onCreate() {
        super.onCreate()
        live = this
        createChannel()
        startForeground(NOTIF_ID, notification())
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(NotificationManager::class.java)
            if (nm.getNotificationChannel(CHANNEL) == null) {
                nm.createNotificationChannel(
                    NotificationChannel(CHANNEL, "屏幕识别", NotificationManager.IMPORTANCE_MIN),
                )
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val token = pendingToken
        val data = pendingData
        if (token != null && data != null) {
            startProjection(token, data)
            pendingToken = null
            pendingData = null
        }
        return START_NOT_STICKY
    }

    private fun startProjection(resultCode: Int, data: Intent) {
        if (projection != null) return
        val mpm = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        val p = mpm.getMediaProjection(resultCode, data) ?: run {
            Log.w(TAG, "media projection denied"); stopSelf(); return
        }
        projection = p
        p.registerCallback(object : MediaProjection.Callback() {
            override fun onStop() {
                release()
                stopSelf()
            }
        }, Handler(mainLooper))

        val metrics = resources.displayMetrics
        val w = metrics.widthPixels
        val h = metrics.heightPixels
        val dpi = metrics.densityDpi

        thread = HandlerThread("capture").also { it.start() }
        handler = Handler(thread!!.looper)
        reader = ImageReader.newInstance(w, h, PixelFormat.RGBA_8888, 2)
        virtualDisplay = p.createVirtualDisplay(
            "dshpet-capture", w, h, dpi,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
            reader!!.surface, null, handler,
        )
        Log.i(TAG, "projection started ${w}x$h")
    }

    /** Grabs the newest frame as a bitmap (null if no projection or no frame yet). */
    private fun grab(): Bitmap? {
        val r = reader ?: return null
        var image: Image? = null
        return try {
            image = r.acquireLatestImage()
            if (image == null) null else imageToBitmap(image)
        } catch (t: Throwable) {
            Log.w(TAG, "grab failed: ${t.message}")
            null
        } finally {
            try { image?.close() } catch (_: Throwable) { }
        }
    }

    private fun imageToBitmap(image: Image): Bitmap? {
        val plane = image.planes.firstOrNull() ?: return null
        val buffer = plane.buffer
        val pixelStride = plane.pixelStride
        val rowStride = plane.rowStride
        val rowPadding = rowStride - pixelStride * image.width
        val bmp = Bitmap.createBitmap(
            image.width + rowPadding / pixelStride, image.height, Bitmap.Config.ARGB_8888,
        )
        bmp.copyPixelsFromBuffer(buffer)
        val cropped = Bitmap.createBitmap(bmp, 0, 0, image.width, image.height)
        if (cropped !== bmp) bmp.recycle()
        return cropped
    }

    private fun release() {
        try { virtualDisplay?.release() } catch (_: Throwable) { }
        try { reader?.close() } catch (_: Throwable) { }
        try { projection?.stop() } catch (_: Throwable) { }
        virtualDisplay = null; reader = null; projection = null
        thread?.quitSafely(); thread = null; handler = null
    }

    override fun onDestroy() {
        release()
        if (live === this) live = null
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun notification(): Notification {
        val pi = PendingIntent.getActivity(
            this, 3, Intent(this, ChatActivity::class.java),
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M)
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            else PendingIntent.FLAG_UPDATE_CURRENT,
        )
        return Notification.Builder(this, CHANNEL)
            .setContentTitle("DSH-Pet 屏幕识别")
            .setContentText("正在读取屏幕内容")
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentIntent(pi)
            .build()
    }

    companion object {
        private const val TAG = "ScreenCaptureService"
        private const val CHANNEL = "dshpet_capture"
        private const val NOTIF_ID = 1002

        @Volatile private var pendingToken: Int? = null
        @Volatile private var pendingData: Intent? = null

        @Volatile private var live: ScreenCaptureService? = null

        fun setProjectionData(resultCode: Int, data: Intent) {
            pendingToken = resultCode
            pendingData = data
        }

        fun hasProjection(): Boolean = pendingData != null

        fun start(ctx: Context) {
            val i = Intent(ctx, ScreenCaptureService::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) ctx.startForegroundService(i)
            else ctx.startService(i)
        }

        /** True once a projection token was granted and the reader is alive. */
        fun isReady(): Boolean = live?.reader != null

        /** One-shot capture. Returns null when the user has not granted the token. */
        fun captureOnce(ctx: Context): Bitmap? {
            val svc = live ?: return null
            // give the virtual display a moment to produce the first frame
            repeat(12) {
                svc.grab()?.let { return it }
                try { Thread.sleep(60) } catch (_: InterruptedException) { }
            }
            return null
        }
    }
}
