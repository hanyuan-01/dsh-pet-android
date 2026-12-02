package com.dshpet.service

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.util.Log
import androidx.core.app.NotificationCompat
import com.dshpet.PetApp
import com.dshpet.R
import com.dshpet.capture.ScreenCaptureService
import com.dshpet.chat.ChatEngine
import com.dshpet.pet.BubbleWindow
import com.dshpet.tools.ScreenReader
import com.dshpet.ui.ChatActivity
import java.util.concurrent.Executors

/**
 * "看看屏幕" / "截图识别" — the Android equivalent of the desktop
 * `pet.screen_capture` + `pet.vision` pipeline.
 *
 * Desktop: GDI screen grab -> RapidOCR (local) or a vision model.
 * Android: MediaProjection frame -> ML Kit OCR (on-device, ships with the app's
 * model via Play Services) or a vision-capable chat model.
 *
 * Runs as a short-lived foreground service because a screen grab needs the
 * projection token, and the result is spoken through the bubble.
 */
class ScreenReaderService : Service() {

    private val pool = Executors.newSingleThreadExecutor { r ->
        Thread(r, "screen-reader").apply { isDaemon = true }
    }

    override fun onCreate() {
        super.onCreate()
        startForeground(NOTIF_ID, buildNotification())
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val app = application as PetApp
        pool.execute {
            Log.i(TAG, "screen-reader task begins; projectionReady=${ScreenCaptureService.isReady()}")
            val bubble = BubbleWindow(this)
            val ctx = applicationContext
            if (!ScreenCaptureService.isReady()) {
                // ask for the consent token; the user comes back through the menu
                Log.i(TAG, "no projection yet; requesting consent")
                ScreenReader.requestProjection(ctx)
                bubble.show(
                    "需要先允许「屏幕录制」我才能看见屏幕哦～授权后再说一次「看看屏幕」吧。",
                    0, 0, 0, 6000,
                )
                stopSelf()
                return@execute
            }
            Log.i(TAG, "capturing frame…")
            val bmp = ScreenCaptureService.captureOnce(ctx)
            if (bmp == null) {
                Log.w(TAG, "capture returned null")
                bubble.show("这次没抓到画面，再试一次？", 0, 0, 0, 4000)
                stopSelf()
                return@execute
            }
            Log.i(TAG, "frame captured ${bmp.width}x${bmp.height}; running OCR…")
            val text = ScreenReader.recognize(bmp)
            bmp.recycle()
            Log.i(TAG, "OCR result: ${if (text.isBlank()) "<blank>" else text.take(80)} (${text.length} chars)")
            if (text.isBlank()) {
                bubble.show("屏幕上好像没有能读的文字…", 0, 0, 0, 4000)
                stopSelf()
                return@execute
            }
            bubble.show(text.take(220), 0, 0, 0, 9000)
            if (app.config.visionAutoDescribe) {
                describe(app, text)
            }
            stopSelf()
        }
        return START_NOT_STICKY
    }

    /** Optional second stage: let the chat model summarise the OCR text. */
    private fun describe(app: PetApp, text: String) {
        val engine = ChatEngine(this)
        engine.ask(
            "我刚截了一张屏幕，识别到的文字是：\n$text\n请用一句话（40 字内）说说我在干什么。",
            onDelta = { },
            onDone = { answer ->
                BubbleWindow(applicationContext).show(answer, 0, 0, 0, 8000)
            },
            onError = { },
        )
    }

    override fun onDestroy() {
        pool.shutdown()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun buildNotification() = NotificationCompat.Builder(this, CHANNEL)
        .setSmallIcon(R.mipmap.ic_launcher)
        .setContentTitle("正在读取屏幕")
        .setPriority(NotificationCompat.PRIORITY_MIN)
        .setOngoing(true)
        .setContentIntent(
            PendingIntent.getActivity(
                this, 11, Intent(this, ChatActivity::class.java),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            ),
        )
        .build()

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(NotificationManager::class.java)
            if (nm.getNotificationChannel(CHANNEL) == null) {
                nm.createNotificationChannel(
                    NotificationChannel(CHANNEL, "屏幕读取", NotificationManager.IMPORTANCE_MIN),
                )
            }
        }
    }

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(newBase)
    }

    companion object {
        private const val TAG = "ScreenReaderService"
        private const val CHANNEL = "dshpet_screenreader"
        private const val NOTIF_ID = 1003

        fun start(ctx: Context) {
            ensureChannelStatic(ctx)
            val i = Intent(ctx, ScreenReaderService::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) ctx.startForegroundService(i)
            else ctx.startService(i)
        }

        private fun ensureChannelStatic(ctx: Context) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val nm = ctx.getSystemService(NotificationManager::class.java)
                if (nm.getNotificationChannel(CHANNEL) == null) {
                    nm.createNotificationChannel(
                        NotificationChannel(CHANNEL, "屏幕读取", NotificationManager.IMPORTANCE_MIN),
                    )
                }
            }
        }
    }
}
