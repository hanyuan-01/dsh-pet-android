package com.dshpet.service

import android.app.Service
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.Looper
import android.util.Log
import com.dshpet.PetApp
import com.dshpet.R
import com.dshpet.capture.ScreenCaptureService
import com.dshpet.chat.ChatEngine
import com.dshpet.pet.BubbleWindow
import com.dshpet.tools.ProactiveLimiter
import com.dshpet.tools.ScreenReader
import com.dshpet.ui.ChatActivity

/**
 * Port of the desktop `pet/proactive/ProactiveScreenWatcher`.
 *
 * The desktop polls every 8 s in a windowed environment where the foreground
 * process, its title, and the "has the picture changed" test are all cheap. The
 * structure is kept, but three things had to change for Android and are called
 * out honestly rather than hidden:
 *
 *  1. There is no "foreground process name + window title". Reading it would need
 *     the UsageStats special grant, which this port does not ask for, so the
 *     desktop's whitelist/exclusion rules have no Android input and the dwell
 *     gate works on "the screen has not changed" alone. This is a documented
 *     capability gap, not a silent omission.
 *  2. Capturing needs a MediaProjection token the user granted; without it the
 *     watcher stays idle instead of failing every tick.
 *  3. Every tick costs battery, so the interval is 15 s rather than the desktop's
 *     8 s. The desktop's own TICK note says the value only needs to be shorter
 *     than dwell_seconds, and 15 s stays well under the 45 s default.
 *
 * The gates themselves — dwell, change threshold via dHash, daily cap, min
 * interval, cooldown, circuit breaker — are the desktop's, implemented in
 * [ProactiveLimiter] so they are testable without waiting real minutes.
 */
class ProactiveWatcherService : Service() {

    private lateinit var app: PetApp
    private val main = Handler(Looper.getMainLooper())
    private var worker: HandlerThread? = null
    private var workerHandler: Handler? = null

    private var lastHash: Long = 0L
    private var lastHashAt: Long = 0L
    /** When the current "stable screen" began, used by the dwell gate. */
    private var stableSince: Long = 0L
    private var busy = false

    /** Desktop `_on_tick` short-circuits while a capture or request is in flight. */
    private val tick = object : Runnable {
        override fun run() {
            if (!busy) onTick()
            main.postDelayed(this, TICK_MS)
        }
    }

    override fun onCreate() {
        super.onCreate()
        app = application as PetApp
        worker = HandlerThread("proactive").also { it.start() }
        workerHandler = Handler(worker!!.looper)
        // Started with startForegroundService, so a notification is mandatory;
        // without it Android kills the process for not starting in time.
        startForeground(NOTIF_ID, buildNotification())
        main.postDelayed(tick, TICK_MS)
        Log.i(TAG, "watcher started, tick=${TICK_MS}ms dwell=${app.config.proactiveDwellSeconds}s")
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int = START_STICKY

    /** Desktop `_on_tick`: the cheap gates first, capture only when they pass. */
    private fun onTick() {
        val cfg = app.config
        if (!cfg.proactiveEnabled) {
            Log.i(TAG, "stop: disabled")
            stopSelf()
            return
        }
        if (!ScreenCaptureService.isReady()) {
            // No projection token: nothing can be captured, so stay quiet rather
            // than requesting consent on a timer (that would be a dialog storm).
            Log.i(TAG, "idle: no projection token")
            return
        }
        val verdict = ProactiveLimiter.check(cfg)
        if (verdict != ProactiveLimiter.Verdict.ALLOWED) {
            Log.i(TAG, "blocked: $verdict")
            return
        }
        val now = System.currentTimeMillis()
        if (stableSince == 0L) stableSince = now
        if ((now - stableSince) / 1000.0 < cfg.proactiveDwellSeconds) {
            Log.i(TAG, "dwell ${(now - stableSince) / 1000}s < ${cfg.proactiveDwellSeconds}s")
            return
        }
        busy = true
        workerHandler?.post { captureAndCompare() }
    }

    private fun captureAndCompare() {
        try {
            val bmp = ScreenCaptureService.captureOnce(applicationContext)
            if (bmp == null) {
                Log.w(TAG, "capture returned null")
                return
            }
            val hash = ProactiveLimiter.dhash(bmp)
            bmp.recycle()
            val now = System.currentTimeMillis()
            val dist = if (lastHash == 0L) ProactiveLimiter.HASH_BITS
                       else ProactiveLimiter.hamming(hash, lastHash)
            val threshold = app.config.proactiveChangeThreshold
            lastHash = hash
            lastHashAt = now
            if (dist < threshold) {
                // Screen identical to last look → the user is idle on a static
                // page, which is exactly when we should NOT interrupt.
                Log.i(TAG, "skip: change $dist < $threshold")
                stableSince = now
                return
            }
            Log.i(TAG, "trigger: change=$dist >= $threshold")
            requestDescription()
        } catch (t: Throwable) {
            Log.w(TAG, "capture failed: ${t.message}")
        } finally {
            busy = false
        }
    }

    /**
     * Spends one request. Pre-cue first (desktop `pre_cue`), then the vision
     * call, then records success or failure so the limiter can cap and break the
     * circuit.
     */
    private fun requestDescription() {
        val cfg = app.config
        val bubble = BubbleWindow(applicationContext)
        ProactiveLimiter.recordAttempt(cfg)
        if (cfg.proactivePreCue) {
            main.post { bubble.show("让我看看……", 0, 0, 0, 1800) }
        }
        val bmp = ScreenCaptureService.captureOnce(applicationContext)
        if (bmp == null) {
            ProactiveLimiter.recordFailure(cfg)
            Log.w(TAG, "no frame for OCR")
            return
        }
        val text = try {
            ScreenReader.recognize(bmp)
        } finally {
            bmp.recycle()
        }
        if (text.isBlank()) {
            ProactiveLimiter.recordFailure(cfg)
            Log.i(TAG, "OCR blank; nothing to describe")
            return
        }
        val engine = ChatEngine(this)
        engine.ask(
            "我刚瞥了一眼用户的手机屏幕，识别到的文字是：\n${text.take(600)}\n" +
                "请用一句自然的话（30 字内）说说用户在做什么，像朋友随口一问那样。",
            onDelta = { },
            onDone = { answer ->
                ProactiveLimiter.recordSuccess(cfg)
                Log.i(TAG, "described ok: ${answer.take(40)}")
                main.post { bubble.show(answer, 0, 0, 0, 8000) }
                stopSelf()
            },
            onError = { err ->
                ProactiveLimiter.recordFailure(cfg)
                Log.w(TAG, "describe failed: $err")
                stopSelf()
            },
        )
    }

    override fun onDestroy() {
        main.removeCallbacksAndMessages(null)
        worker?.quitSafely()
        Log.i(TAG, "watcher stopped")
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun buildNotification(): Notification {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(NotificationManager::class.java)
            if (nm.getNotificationChannel(CHANNEL) == null) {
                nm.createNotificationChannel(
                    NotificationChannel(CHANNEL, "主动识屏", NotificationManager.IMPORTANCE_MIN),
                )
            }
        }
        val pi = PendingIntent.getActivity(
            this, 12, Intent(this, ChatActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return Notification.Builder(this, CHANNEL)
            .setContentTitle("DSH-Pet 主动识屏")
            .setContentText("陪你看着屏幕，隔一会儿看一眼")
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentIntent(pi)
            .setOngoing(true)
            .build()
    }

    companion object {
        private const val TAG = "ProactiveWatcher"
        private const val CHANNEL = "dshpet_proactive"
        private const val NOTIF_ID = 1003

        /** Desktop uses 8 s; 15 s still samples every minute well under dwell. */
        private const val TICK_MS = 15_000L

        fun start(ctx: Context) {
            val i = Intent(ctx, ProactiveWatcherService::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) ctx.startForegroundService(i)
            else ctx.startService(i)
        }

        fun stop(ctx: Context) {
            ctx.stopService(Intent(ctx, ProactiveWatcherService::class.java))
        }
    }
}
