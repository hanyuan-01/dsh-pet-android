package com.dshpet.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Point
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.util.Log
import android.view.WindowManager
import com.dshpet.PetApp
import com.dshpet.R
import com.dshpet.BuildConfig
import com.dshpet.capture.ScreenCaptureService
import com.dshpet.chat.ChatEngine
import com.dshpet.core.Catalog
import com.dshpet.core.CollisionBody
import com.dshpet.core.CollisionEvent
import com.dshpet.core.PetConfig
import com.dshpet.core.SpriteCollisionWorld
import com.dshpet.music.MusicControl
import com.dshpet.music.MusicListenerService
import com.dshpet.pet.BubbleWindow
import com.dshpet.pet.MenuWindow
import com.dshpet.pet.PetCollisionBody
import com.dshpet.pet.PetController
import com.dshpet.pet.PetWindow
import com.dshpet.pet.QuickLaunchWindow
import com.dshpet.tools.AppLauncher
import com.dshpet.tools.Divination
import com.dshpet.tools.AgentCost
import com.dshpet.tools.ChineseCalendar
import com.dshpet.tools.Festival
import com.dshpet.tools.ProactiveLimiter
import com.dshpet.tools.TodoItemStore
import com.dshpet.tools.TodoLogic
import com.dshpet.tools.Weather
import com.dshpet.ui.ChatActivity
import com.dshpet.ui.MainActivity
import com.dshpet.ui.SettingsActivity
import com.dshpet.ui.TodoActivity
import com.dshpet.ui.AnimationGroups
import com.dshpet.ui.MenuModel
import com.dshpet.voice.Voice
import com.dshpet.voice.VoiceChime
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.random.Random
import kotlin.math.roundToInt

/**
 * The foreground service that owns the pet overlay and every feature wired to it.
 *
 * Handling map (desktop menu id -> action):
 *  - chat / look_screen / screen_capture / todo_panel -> activities / reader
 *  - music_* -> now-playing bubble or launching the music app
 *  - pet_controls -> toggles + hide/spawn/collect
 *  - quick_launch -> the floating app list
 *  - weather / divination_draw / memory_trim -> network/store helpers
 *  - modern_settings / quit -> settings / stop
 */
class PetService : Service() {

    private lateinit var window: PetWindow
    private lateinit var controller: PetController
    private lateinit var bubble: BubbleWindow
    private lateinit var menu: MenuWindow
    private lateinit var quickLaunch: QuickLaunchWindow
    private lateinit var voice: Voice
    private var started = false

    /** Last chime slot already announced (`YYYY-MM-DDTHH:MM#schedule`). */
    private var lastChimeSlot = ""

    /** Last festival reminder slot already announced. */
    private var lastFestivalSlot = ""

    /**
     * When the bubble currently on screen will disappear.
     *
     * The desktop's bubble and its idle chatter share one window, so a self-talk
     * line that fired mid-card simply replaced it. Android gives each bubble its
     * own timed dismissal, which means a card could be overwritten by "咕噜咕噜…"
     * two seconds after it appeared — the same visual bug, but now with the user
     * having explicitly asked for the card. Self-talk checks this before talking.
     */
    private var bubbleBusyUntil = 0L

    private val handler = Handler(Looper.getMainLooper())
    private val io = Executors.newSingleThreadExecutor { r ->
        Thread(r, "pet-io").apply { isDaemon = true }
    }

    private val app: PetApp get() = application as PetApp

    /** Extra spawned pets ("再出现一只"). */
    private data class Spawned(val controller: PetController, val window: PetWindow)
    private val spawned = ArrayList<Spawned>()

    /**
     * The one collision world for this screen.
     *
     * Desktop built one world per overlay (per screen) and ticked it inside that
     * overlay's paint loop. Android has a single overlay service per display, so
     * one world here covers every pet, including the spawned extras.
     */
    private val collision = SpriteCollisionWorld()

    /** Adapter per controller, so the world sees stable ids across ticks. */
    private val collisionBodies = HashMap<PetController, PetCollisionBody>()

    /** Sound throttle: two pets can trade impulses several ticks in a row. */
    private var lastCollisionSoundAt = 0L

    /** True while [petTick] is queued, so the loop is never posted twice. */
    private var tickRunning = false

    // --------------------------------------------------------------- setup

    override fun onCreate() {
        super.onCreate()
        val app = application as PetApp
        app.library.load()
        val err = app.library.loadError
        if (err != null) Log.e(TAG, "clip library failed: $err")

        controller = PetController(app.library, app.config)
        controller.setScreen(screenW(), screenH())
        controller.setThrowStrength(app.config.throwStrength)
        controller.restorePosition()
        window = PetWindow(this, app.library, app.config)
        window.onLongPress = { openMenu() }
        window.onSingleTap = { onPetTapped() }

        bubble = BubbleWindow(this)
        menu = MenuWindow(this)
        menu.onAction = { id -> onMenuAction(id) }
        menu.childProvider = { id -> if (id == "animations_hub") animationMenu() else emptyList() }
        quickLaunch = QuickLaunchWindow(this)
        voice = Voice(this)
        voice.init()

        Divination.load(this)
        VoiceChime.loadQuotes(this)
        Festival.load(this)

        // now-playing -> bubble
        MusicListenerService.listener = { state ->
            if (state != null && app.config.musicLyricBubble && app.config.bubbleEnabled) {
                val text = "🎵 ${state.title}${if (state.artist.isNotBlank()) " - ${state.artist}" else ""}"
                showBubble(text, 5200)
            }
        }

        // 本轮消费 -> bubble. The chat turn ends on the chat-io thread, so the
        // bubble has to be hopped back onto the main looper here.
        ChatEngine.costListener = { text -> handler.post { showBubble(text, COST_BUBBLE_MS) } }

        scheduleSelfTalk()
        handler.postDelayed(chimeTick, CHIME_TICK_MS)
        handler.postDelayed(festivalTick, FESTIVAL_TICK_MS)
        handler.postDelayed(todoTick, TODO_TICK_MS)
        handler.post { festivalCatchUp() }

        collision.addListener { event -> onCollisionEvent(event) }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val action = intent?.action
        if (action == ACTION_STOP) {
            stopEverything()
            return START_NOT_STICKY
        }
        // Distinguish three kinds of start, because they must behave differently
        // after a deliberate 退出桌宠
        //   intent == null        -> the system recreated us after a kill.
        //   intent != null, no action -> an explicit start (MainActivity button,
        //                            notification, BootReceiver) — the user wants
        //                            the pet back, so the quit flag is cleared.
        //   intent with an action -> a command aimed at an already-running pet;
        //                            it must not resurrect a quit one.
        val cfg = (application as PetApp).config
        if (intent != null && (action == null || action == ACTION_START) && cfg.userQuit) {
            cfg.userQuit = false
            Log.i(TAG, "explicit start clears the user-quit flag")
        }
        if (cfg.userQuit) {
            Log.i(TAG, "not starting: user quit earlier (intent=${intent?.action})")
            // startForegroundService() obliges us to post a notification even if
            // we are about to give up; posting and immediately retracting it is
            // the only path that cannot trip ForegroundServiceDidNotStartInTime.
            startForegroundSafe()
            stopForeground(true)
            stopSelf()
            return START_NOT_STICKY
        }
        startForegroundSafe()
        if (!started) {
            started = true
            controller.start(System.currentTimeMillis())
            window.attach(controller)
            startTick()
            Log.i(TAG, "pet overlay attached")
        }
        when (action) {
            ACTION_RELOAD -> reloadFromConfig()
            ACTION_HIDE -> window.detach()
            ACTION_SHOW -> if (!window.isAttached()) { window.attach(controller); startTick() }
            ACTION_PLAY_CLICK -> controller.playOnce("click_joy")
            ACTION_MENU -> intent.getStringExtra(EXTRA_ID)?.let { onMenuAction(it) }
            // 自检入口只在 Debug 构建里存在：它们能注入动画、改写待办存储、伪造
            // 时间轴去驱动限额器。留在正式包里就是给任何拿到 adb 的人一个绕过
            // 用户设置的后门，而这些能力对真实用户没有任何用处。
            // 注意：只关掉「入口」，功能本身和它的正式路径一行都没删。
            ACTION_PLAY_CLIP, ACTION_SAMPLE_ACTS, ACTION_TEST_LIMITER,
            ACTION_TEST_TODO, ACTION_SEED_TODO, ACTION_HASH_SCREEN -> {
                if (BuildConfig.DEBUG) runTestAction(action, intent) else
                    Log.w(TAG, "ignoring debug-only action $action in a release build")
            }
        }
        return START_STICKY
    }

    /**
     * Debug-only dispatch for the self-check actions.
     *
     * Kept in one place so the release build has a single, obvious gate
     * (`if (BuildConfig.DEBUG)`) instead of six scattered ones that a later
     * edit could half-remove.
     */
    private fun runTestAction(action: String, intent: Intent) {
        when (action) {
            ACTION_PLAY_CLIP -> intent.getStringExtra(EXTRA_CLIP)?.let { playClipForTest(it) }
            ACTION_SAMPLE_ACTS -> sampleActsForTest(intent.getIntExtra(EXTRA_COUNT, 200))
            ACTION_TEST_LIMITER -> testLimiterForTest()
            ACTION_TEST_TODO -> testTodoForTest()
            ACTION_SEED_TODO -> seedTodoForTest()
            ACTION_HASH_SCREEN -> hashScreenForTest(intent.getBooleanExtra(EXTRA_CHANGE, false))
        }
    }

    /**
     * Play one clip by id and log what actually reached the screen.
     *
     * The point is to make "this animation works" falsifiable without a human
     * watching: a skip (unknown id, wrong interaction state, ignored switch)
     * leaves a different log line than a successful play, and the reported crop
     * rect proves the window was re-laid-out for that clip instead of drawing a
     * stale shape.
     */
    private fun playClipForTest(clipId: String) {
        val app = application as PetApp
        val clip = app.library.clip(clipId)
        if (clip == null) {
            Log.w(TAG, "PLAYCLIP skip id=$clipId reason=unknown-id")
            return
        }
        if (controller.sprite.interactionState != com.dshpet.core.Interaction.NORMAL) {
            Log.w(TAG, "PLAYCLIP skip id=$clipId reason=busy state=${controller.sprite.interactionState}")
            return
        }
        controller.playOnce(clipId)
        window.reapplyCurrentRect()
        val r = controller.windowRect()
        Log.i(
            TAG,
            "PLAYCLIP ok id=$clipId name=${clip.name} cat=${clip.category} " +
                "frames=${clip.frameCount} crop=${clip.w}x${clip.h}@${clip.x},${clip.y} " +
                "win=${r[2]}x${r[3]} at ${r[0]},${r[1]}",
        )
    }

    private fun reloadFromConfig() {
        val app = application as PetApp
        controller.setScale(app.config.scale)
        controller.setThrowStrength(app.config.throwStrength)
        controller.setPlaybackSpeed(app.config.playbackSpeed)
        controller.setScreen(screenW(), screenH())
        window.edgeProbe.setEnabled(app.config.edgeProbeEnabled)
        window.applyScale(controller)
        // Spawned pets are separate controllers holding the config values they were
        // born with, so a settings change has to be pushed into them as well —
        // otherwise 禁止走动 and 尺寸 silently apply to the main pet only.
        for (s in spawned) {
            s.controller.setScale(app.config.scale)
            s.controller.setThrowStrength(app.config.throwStrength)
            s.controller.restorePlaybackSpeed()
            s.controller.setScreen(screenW(), screenH())
            s.window.edgeProbe.setEnabled(app.config.edgeProbeEnabled)
            s.window.applyScale(s.controller)
        }
        if (!window.isAttached()) { window.attach(controller); startTick() }
    }

    /**
     * Samples the random-action scheduler [count] times and reports the distinct
     * clips it chose against the pool size.
     *
     * The point is to falsify "the pet only ever plays a handful of animations".
     * A single observation cannot: with 95 entries in the pool, seeing 30
     * different clips in 30 draws proves nothing. Drawing hundreds of times and
     * reporting coverage does — and the misses are printed so a genuinely
     * unreachable clip shows up by name instead of hiding in an average.
     */
    private fun sampleActsForTest(count: Int) {
        val app = application as PetApp
        val pool = app.library.acts()
        val seen = LinkedHashMap<String, Int>()
        repeat(count) {
            val id = controller.pickRandomActionForTest() ?: return@repeat
            seen[id] = (seen[id] ?: 0) + 1
        }
        val missed = pool.filter { it !in seen.keys }
        Log.i(
            TAG,
            "SCHED pool=${pool.size} draws=$count distinct=${seen.size}",
        )
        if (missed.isNotEmpty()) {
            Log.i(TAG, "SCHED missed(${missed.size}): ${missed.joinToString(",")}")
        }
        // A uniform draw over N entries in N*4 tries should touch nearly all of
        // them; report the least-seen so a starved clip is visible.
        val low = seen.entries.sortedBy { it.value }.take(3)
            .joinToString(",") { "${it.key}=${it.value}" }
        Log.i(TAG, "SCHED rarest: $low")
    }

    /**
     * Drives every gate of [ProactiveLimiter] with a synthetic clock.
     *
     * Waiting for the real gates would take 45 s of dwell plus a 5 minute
     * cooldown per case, which invites "just try it once and call it verified".
     * Injecting time instead makes each refusal a specific, reproducible log line,
     * and the state is restored afterwards so a test never silently changes the
     * user's real quota.
     */
    private fun testLimiterForTest() {
        val cfg = (application as PetApp).config
        val saved = longArrayOf(
            if (cfg.proactiveEnabled) 1L else 0L,
            cfg.proactiveCount.toLong(),
            cfg.proactiveLastRequest,
            cfg.proactiveLastTrigger,
            cfg.proactiveConsecutiveFailures.toLong(),
        )
        val savedDate = cfg.proactiveCountDate
        val savedPaused = cfg.proactivePausedUntilDate
        try {
            val day = LocalDate.of(2026, 6, 1)
            val t0 = 1_800_000_000_000L // arbitrary fixed instant
            fun log(tag: String, v: ProactiveLimiter.Verdict) =
                Log.i(TAG, "LIMITER $tag -> $v")

            cfg.proactiveEnabled = false
            cfg.proactiveCountDate = day.toString()
            cfg.proactiveCount = 0
            cfg.proactiveLastRequest = 0
            cfg.proactiveLastTrigger = 0
            log("disabled", ProactiveLimiter.check(cfg, t0, day))

            cfg.proactiveEnabled = true
            log("fresh", ProactiveLimiter.check(cfg, t0, day))

            cfg.proactiveCount = cfg.proactiveDailyCap
            log("cap", ProactiveLimiter.check(cfg, t0, day))

            cfg.proactiveCount = 0
            cfg.proactiveLastRequest = t0
            log("min_interval", ProactiveLimiter.check(cfg, t0 + 1_000, day))

            cfg.proactiveLastRequest = t0 - 10_000_000
            cfg.proactiveLastTrigger = t0
            log("cooldown", ProactiveLimiter.check(cfg, t0 + 1_000, day))

            cfg.proactiveLastTrigger = t0 - 10_000_000
            cfg.proactivePausedUntilDate = day.toString()
            log("paused", ProactiveLimiter.check(cfg, t0, day))

            // Circuit breaker: three consecutive failures pause the rest of the day.
            cfg.proactivePausedUntilDate = ""
            cfg.proactiveConsecutiveFailures = 0
            repeat(2) { ProactiveLimiter.recordFailure(cfg, t0, day) }
            log("after_2_failures", ProactiveLimiter.check(cfg, t0 + 10_000_000, day))
            ProactiveLimiter.recordFailure(cfg, t0, day)
            log("after_3_failures", ProactiveLimiter.check(cfg, t0 + 10_000_000, day))

            // Day rollover must reset the counter, not carry yesterday's spend.
            cfg.proactivePausedUntilDate = ""
            cfg.proactiveConsecutiveFailures = 0
            cfg.proactiveCount = cfg.proactiveDailyCap
            cfg.proactiveCountDate = day.toString()
            ProactiveLimiter.rollDay(cfg, day.plusDays(1))
            Log.i(TAG, "LIMITER rollover -> count=${cfg.proactiveCount} date=${cfg.proactiveCountDate}")

            // dHash is a GRADIENT hash: it compares each pixel with its right
            // neighbour, so two uniformly coloured screens (all black vs all
            // white) both hash to 0 and look identical. That is correct
            // behaviour, so the fixture must use real spatial structure.
            fun banded(invert: Boolean): android.graphics.Bitmap {
                val bm = android.graphics.Bitmap.createBitmap(64, 64, android.graphics.Bitmap.Config.ARGB_8888)
                val p = IntArray(64)
                for (y in 0 until 64) {
                    for (x in 0 until 64) {
                        val light = (x / 8) % 2 == 0
                        p[x] = if (light != invert) 0xFFFFFFFF.toInt() else 0xFF000000.toInt()
                    }
                    for (x in 0 until 64) bm.setPixel(x, y, p[x])
                }
                return bm
            }
            val a1 = banded(false)
            val a2 = banded(false)
            val a3 = banded(true)
            val same = ProactiveLimiter.hamming(ProactiveLimiter.dhash(a1), ProactiveLimiter.dhash(a2))
            val diff = ProactiveLimiter.hamming(ProactiveLimiter.dhash(a1), ProactiveLimiter.dhash(a3))
            a1.recycle(); a2.recycle(); a3.recycle()
            val th = cfg.proactiveChangeThreshold
            Log.i(TAG, "LIMITER dhash same=$same (want 0) changed=$diff (want >=$th) threshold=$th")
        } finally {
            cfg.proactiveEnabled = saved[0] == 1L
            cfg.proactiveCount = saved[1].toInt()
            cfg.proactiveLastRequest = saved[2]
            cfg.proactiveLastTrigger = saved[3]
            cfg.proactiveConsecutiveFailures = saved[4].toInt()
            cfg.proactiveCountDate = savedDate
            cfg.proactivePausedUntilDate = savedPaused
            Log.i(TAG, "LIMITER state restored")
        }
    }

    /**
     * Hashes the LIVE screen twice and reports the distance, so the change test
     * is proven against real content instead of a synthetic pattern. With
     * `--es change 1` the screen is scrolled/scaled between the two hashes to
     * produce a genuine change.
     */
    private fun hashScreenForTest(change: Boolean = false) {
        if (!ScreenCaptureService.isReady()) {
            Log.w(TAG, "HASHSCREEN skip reason=no-projection")
            return
        }
        io.execute {
            val a = ScreenCaptureService.captureOnce(this)
            if (a == null) {
                Log.w(TAG, "HASHSCREEN skip reason=no-frame")
                return@execute
            }
            val h1 = ProactiveLimiter.dhash(a)
            val w = a.width; val h = a.height
            a.recycle()
            if (change) {
                // A real, visible change: open the settings screen.
                val i = Intent(this, SettingsActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                startActivity(i)
                Thread.sleep(1500)
            } else {
                Thread.sleep(600)
            }
            val b = ScreenCaptureService.captureOnce(this)
            if (b == null) {
                Log.w(TAG, "HASHSCREEN skip reason=no-second-frame")
                return@execute
            }
            val h2 = ProactiveLimiter.dhash(b)
            b.recycle()
            val d = ProactiveLimiter.hamming(h1, h2)
            Log.i(
                TAG,
                "HASHSCREEN ${w}x$h change=$change dist=$d threshold=" +
                    "${(application as PetApp).config.proactiveChangeThreshold}",
            )
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        controller.setScreen(screenW(), screenH())
        window.applyScale(controller)
    }

    // ------------------------------------------------------ shared pet loop

    /**
     * One frame for EVERY pet, then one collision solve for all of them.
     *
     * Why this is not per-window any more: each [PetWindow] used to own a
     * `Runnable` that advanced its own controller. That is fine while pets are
     * independent, but the collision world has to see all pets in the same frame
     * — advancing them at different instants means the solver works from geometry
     * that is up to one frame stale, and a fast throw can visibly pass through a
     * pet that has already moved out of the way on its own clock.
     *
     * Order within a frame is deliberate:
     *  1. advance every controller (movement, drag, flight, animation),
     *  2. solve collisions once against the resulting snapshot,
     *  3. push frames.
     *
     * Solving before drawing means the frame the user sees already contains the
     * separation the solver applied; doing it after would show one frame of
     * overlap, which on a 60 Hz overlay reads as a visible twitch.
     */
    private val petTick = object : Runnable {
        override fun run() {
            // This tick is no longer pending: clear the flag before any work so a
            // re-entrant [startTick] (attach during a touch callback, say) can
            // queue the next frame instead of being swallowed.
            tickRunning = false
            val now = System.currentTimeMillis()
            val all = ArrayList<Spawned>(spawned.size + 1)
            if (window.isAttached()) all.add(Spawned(controller, window))
            all.addAll(spawned)

            // 1) advance every pet by the same frame
            val changed = ArrayList<Boolean>(all.size)
            var anyAttached = false
            for (pet in all) {
                if (!pet.window.isAttached()) {
                    changed.add(false)
                    continue
                }
                anyAttached = true
                changed.add(pet.window.advance(now))
            }

            // 2) one solve over the whole set
            stepCollision()

            // 3) draw what moved, now that positions are final for this frame.
            // A shove must repaint even when the pet's own frame step reported no
            // change: a settled pet reports false forever, so without the moved
            // set it would slide across the screen without ever being redrawn.
            // A paused pet has no body in the world, so it falls back to its own
            // change flag — it must still be drawn, just never shoved.
            val moved = collision.lastMovedIds
            for (i in all.indices) {
                val pet = all[i]
                if (!pet.window.isAttached()) continue
                val body = collisionBodies[pet.controller]
                val shoved = body != null && moved.contains(collision.memberId(body))
                pet.window.draw(changed[i] || shoved)
            }

            // Nothing is on screen, so there is nothing to animate. The old loop
            // lived inside each window and died with it; this one belongs to the
            // service, so it must stop itself or a hidden pet keeps burning a
            // frame's worth of work 60 times a second. Any attach path calls
            // [startTick] again, so hiding and showing resumes cleanly.
            if (anyAttached) startTick()
        }
    }

    /** Starts the shared frame loop unless it is already queued. */
    private fun startTick() {
        if (tickRunning) return
        tickRunning = true
        handler.post(petTick)
    }

    /**
     * Runs the collision world over every attached pet.
     *
     * The world is deliberately fed only pets whose window is attached: a
     * controller keeps ticking after its window is detached (the 5-minute spawned
     * pet despawn), and an invisible body in the snapshot would shove the visible
     * ones around with nothing on screen to explain it.
     */
    private fun stepCollision() {
        val bodies = ArrayList<CollisionBody>(spawned.size + 1)
        val live = HashSet<PetController>(spawned.size + 1)

        val all = ArrayList<PetController>(spawned.size + 1)
        all.add(controller)
        for (s in spawned) all.add(s.controller)

        for (c in all) {
            if (!c.collisionVisible()) continue
            live.add(c)
            val body = collisionBodies.getOrPut(c) { PetCollisionBody(c, app.config) }
            bodies.add(body)
        }
        // forget adapters of pets that are gone, or their ids leak for the
        // lifetime of the service
        collisionBodies.keys.retainAll(live)

        // Always tick, even with a single body and no island. The world's moved set
        // is read every frame by the draw pass, so a stale set would keep repainting
        // pets from a shove that happened before the other pet despawned. A tick with
        // one body does no solver work anyway.
        collision.tick(bodies, PET_TICK_MS / 1000.0)
    }

    /**
     * Sound for a real hit.
     *
     * The desktop gated this on the pair's own floor (`_hit_floor`: 300 px/s
     * between pets, 60 against the island, scaled by the smallest member mass) and
     * played through the same click pack — there is no dedicated collision wav in
     * either build. The world only emits an event for a real hit, so the floor is
     * already applied; the only thing left is a rate limit, because two pets
     * trading impulses for several ticks would otherwise machine-gun the sample.
     */
    private fun onCollisionEvent(event: CollisionEvent) {
        val cfg = app.config
        // Log the hit regardless of the sound setting: the sound is one consumer of
        // this event, and silencing it must not also silence the diagnostic trail.
        Log.i(
            "PetService",
            "collision ${event.a} x ${event.b} j=${"%.1f".format(event.j)} " +
                "n=(${"%.2f".format(event.nx)},${"%.2f".format(event.ny)}) " +
                "contact=(${"%.0f".format(event.contactX)},${"%.0f".format(event.contactY)})",
        )
        if (!cfg.collisionSoundEnabled) return
        val now = System.currentTimeMillis()
        if (now - lastCollisionSoundAt < COLLISION_SOUND_GAP_MS) return
        lastCollisionSoundAt = now
        app.sounds.play("click", cfg.collisionSoundVolume)
    }

    override fun onDestroy() {
        handler.removeCallbacks(petTick)
        tickRunning = false
        collisionBodies.clear()
        window.detach()
        bubble.hide()
        menu.dismiss()
        quickLaunch.dismiss()
        MusicListenerService.listener = null
        handler.removeCallbacksAndMessages(null)
        voice.shutdown()
        io.shutdownNow()
        spawned.forEach { it.window.detach() }
        spawned.clear()
        started = false
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    // ------------------------------------------------------------- menu id

    private fun openMenu() {
        menu.show(window.windowX() + window.windowW() / 2, window.windowY() + window.windowH() / 2)
    }

    /**
     * Children of 播放动画, mirroring `pet/context_menus/shared.py:build_animation_categories`
     * (line 619). Five categories, in the desktop's order, and only the ones
     * that actually have clips are listed (the desktop skips empty ones too).
     * 随机动作 additionally splits into name families via [AnimationGroups].
     *
     * Item ids are `anim:<clip name>`; the category headers are 待机 / 转向 /
     * 移动 / 点击回应 / 随机动作 exactly as in the desktop labels.
     */
    private fun animationMenu(): List<MenuModel.Item> {
        val lib = (application as PetApp).library
        val out = ArrayList<MenuModel.Item>()
        fun addCategory(id: String, label: String, names: List<String>, grouped: Boolean) {
            if (names.isEmpty()) return
            val children = ArrayList<MenuModel.Item>()
            val groups = if (grouped) AnimationGroups.group(names) else emptyList()
            if (groups.isEmpty()) {
                for (n in names) children.add(MenuModel.Item("anim:$n", n))
            } else {
                for ((family, members) in groups) {
                    children.add(
                        MenuModel.Item(
                            "animfam:$family",
                            family,
                            MenuModel.Item.Kind.SUBMENU,
                            members.map { MenuModel.Item("anim:$it", it) },
                        ),
                    )
                }
            }
            out.add(MenuModel.Item(id, label, MenuModel.Item.Kind.SUBMENU, children))
        }
        // ClipLibrary pools hand back clip IDs; the menu shows and plays NAMES,
        // which is what the desktop's switch_clip(name) takes.
        fun namesOf(ids: List<String>) = ids.mapNotNull { lib.clip(it)?.name }
        addCategory("anim_cat_idle", "待机", namesOf(lib.idles()), false)
        addCategory("anim_cat_turn", "转向", namesOf(lib.turns()), false)
        addCategory("anim_cat_move", "移动", namesOf(lib.moves()), false)
        addCategory("anim_cat_click", "点击回应", namesOf(lib.clicks()), false)
        // 随机动作 is the big one (89 random + 6 events), so it gets families.
        addCategory("anim_cat_random", "随机动作", namesOf(lib.acts()), true)
        Log.i(TAG, "animation menu: ${out.size} categories, ${out.sumOf { it.children.size }} entries")
        return out
    }

    private fun onMenuAction(id: String) {
        Log.i(TAG, "menu action: $id")
        val app = application as PetApp
        // Leaf of 播放动画: play that exact clip once, like the desktop's
        // `pet.switch_clip(name)` / `pet.trigger_move(name)` callbacks.
        if (id.startsWith("anim:")) {
            val name = id.removePrefix("anim:")
            controller.playOnce(name)
            Log.i(TAG, "play clip from menu: $name")
            return
        }
        when (id) {
            "chat" -> openActivity(ChatActivity::class.java)
            "look_screen", "screen_capture" -> ScreenReaderService.start(this)
            "ojingjing" -> showBubble(
                "🐋 ${app.config.characterDisplayName}：肥鱼图鉴 · 深海小宠物\n陪伴、卖萌、会跑会跳，还会帮你截图认字～", 6000,
            )
            // 播放动画 is a SUBMENU built by animationMenu(); clicking the header
            // only expands it, so it never reaches here.
            "character" -> showBubble("目前只有一只「${app.config.characterDisplayName}」～", 3000)
            "playback_speed" -> {
                val speeds = listOf(0.25f, 0.5f, 0.75f, 1f, 1.5f, 2f)
                val next = speeds[(speeds.indexOf(app.config.playbackSpeed).coerceAtLeast(0) + 1) % speeds.size]
                app.config.playbackSpeed = next
                reloadFromConfig()
                showBubble("播放速度 ${com.dshpet.core.PlaybackSpeedLabel.format(next)}×", 2500)
            }
            "size" -> {
                val steps = Catalog.SCALE_STEPS
                val cur = app.config.scale
                val next = steps[(steps.indexOfFirst { kotlin.math.abs(it - cur) < 0.01 }.let { if (it < 0) 0 else (it + 1) % steps.size })]
                app.config.scale = next.toFloat()
                reloadFromConfig()
                showBubble("大小 ${(next * 100).roundToInt()}%", 2500)
            }

            // ---- music ---------------------------------------------------
            "music_pause" -> {
                val nowPlaying = MusicControl.togglePlay(this)
                when (nowPlaying) {
                    null -> showBubble("没有正在播放的音乐，或者还没给通知权限～", 3500)
                    true -> showBubble("继续播放 ▶ ${trackLabel()}", 3000)
                    false -> showBubble("已暂停 ⏸ ${trackLabel()}", 3000)
                }
            }
            "music_next" ->
                showBubble(if (MusicControl.next(this)) "下一首 ⏭" else NO_MEDIA_SESSION, 3000)
            "music_prev" ->
                showBubble(if (MusicControl.previous(this)) "上一首 ⏮" else NO_MEDIA_SESSION, 3000)
            "music_quit" ->
                showBubble(if (MusicControl.quit(this)) "已退出音乐模式" else NO_MEDIA_SESSION, 3000)
            "music_lyric_align" -> {
                app.config.musicLyricBubble = !app.config.musicLyricBubble
                showBubble(if (app.config.musicLyricBubble) "歌词气泡已开启" else "歌词气泡已关闭", 2500)
            }
            in AppLauncher.MUSIC_APPS.keys -> {
                val pkg = AppLauncher.MUSIC_APPS[id] ?: return
                if (AppLauncher.launch(this, pkg)) showBubble("打开音乐 App…", 2500)
                else showBubble("没有安装对应的音乐 App，已打开商店。", 3500)
            }

            // ---- pet controls --------------------------------------------
            "drag_physics" -> {
                app.config.dragPhysics = !app.config.dragPhysics
                showBubble(if (app.config.dragPhysics) "拖拽物理：开" else "拖拽物理：关", 2500)
            }
            "no_move" -> {
                app.config.noMove = !app.config.noMove
                reloadFromConfig()
                showBubble(if (app.config.noMove) "禁止走动：开" else "禁止走动：关", 2500)
            }
            "on_top" -> showBubble("悬浮窗本来就是最上层的哦～", 2500)
            "autostart" -> {
                app.config.autostart = !app.config.autostart
                showBubble(if (app.config.autostart) "开机自启：开" else "开机自启：关", 2500)
            }
            "return_corner" -> {
                controller.sprite.posX =
                    (controller.stageMaxX() - Catalog.CORNER_MARGIN * controller.sprite.k)
                        .coerceAtLeast(controller.stageMinX())
                controller.sprite.posY = controller.stageMaxY()
                controller.savePosition()
                window.applyScale(controller)
                showBubble("回到角落啦", 2500)
            }
            "hide_pet" -> {
                window.detach()
                showBubble("${app.config.characterDisplayName}先躲起来啦，点通知可恢复", 3500)
            }
            "spawn_pet" -> spawnPet()
            "clear_spawned_pets" -> {
                spawned.forEach { it.window.detach() }
                spawned.clear()
                showBubble("把到处跑的${app.config.characterDisplayName}都收回来啦", 3000)
            }
            "agent_cost" -> {
                // Desktop `add_agent_cost` is a checkable toggle, not a one-shot
                // report: the number appears by itself when a turn finishes.
                app.config.agentCostEnabled = !app.config.agentCostEnabled
                showBubble(
                    if (app.config.agentCostEnabled) "显示本轮消费：开" else "显示本轮消费：关",
                    2500,
                )
            }
            "golden_spin" -> {
                window.goldenSpin.spin()
                showBubble("黄金回旋！", 1800)
            }
            "edge_probe" -> {
                val on = !app.config.edgeProbeEnabled
                app.config.edgeProbeEnabled = on
                window.edgeProbe.setEnabled(on)
                if (!on) window.edgeProbe.cancel("disabled", restore = true)
                showBubble(if (on) "边缘探头：开" else "边缘探头：关", 2500)
            }

            // ---- quick launch -------------------------------------------
            "quick_launch" ->
                quickLaunch.show(window.windowX() + window.windowW() / 2, window.windowY() + window.windowH() / 2)

            // ---- tools & help -------------------------------------------
            "balance" -> AppLauncher.openUrl(this, "https://platform.deepseek.com/billing")
            "harness" -> AppLauncher.openUrl(this, "https://github.com/deepseek-ai")
            "deepseek_web" -> AppLauncher.openUrl(this, "https://chat.deepseek.com")
            // There is no update server for this port, so the honest answer is
            // the installed version plus where updates come from — not a fake
            // "已是最新" for a fixed literal that would go stale on the next build.
            "check_update" -> showBubble(
                "当前版本 ${BuildConfig.VERSION_NAME}（${BuildConfig.VERSION_CODE}）\n" +
                    "更新请到项目的 GitHub Releases 页面",
                4500,
            )
            "github_project" -> AppLauncher.openUrl(this, "https://github.com/")
            "network_info" -> {
                val cm = getSystemService(Context.CONNECTIVITY_SERVICE)
                    as android.net.ConnectivityManager
                val active = cm.activeNetworkInfo
                val info = active?.typeName ?: "无网络"
                showBubble("网络：$info", 3000)
            }

            // ---- agent / tools -------------------------------------------
            "agent_link" -> {
                showBubble("智能体联动：正在跳转 DeepSeek 网页，和${app.config.characterDisplayName}说说话吧～", 3500)
                AppLauncher.openUrl(this, "https://chat.deepseek.com")
            }
            "proactive_screen" -> {
                val on = !app.config.proactiveEnabled
                app.config.proactiveEnabled = on
                app.config.visionAutoDescribe = on
                if (on) {
                    if (ScreenCaptureService.isReady()) {
                        ProactiveWatcherService.start(this)
                        showBubble("主动看屏幕：开（只在画面变了才说话）", 3000)
                    } else {
                        // Honest: without the capture token the watcher cannot
                        // see anything, so say what is missing instead of
                        // pretending the feature is running.
                        showBubble("主动看屏幕：开，但还需要允许「屏幕录制」权限～", 4000)
                    }
                } else {
                    ProactiveWatcherService.stop(this)
                    showBubble("主动看屏幕：关", 2500)
                }
            }
            "todo_panel" -> openActivity(TodoActivity::class.java)
            "quiet_mode" -> {
                app.config.quietEnabled = !app.config.quietEnabled
                showBubble(if (app.config.quietEnabled) "安静模式：开（少打扰）" else "安静模式：关", 2500)
            }
            "memory_trim" -> {
                val engine = ChatEngine(this)
                engine.forgetAll()
                showBubble("记忆整理完成，${app.config.characterDisplayName}又清爽了～", 3000)
            }
            "weather" -> {
                showBubble("查天气中…", 2500)
                Weather.query(app.config.weatherCity) { result ->
                    handler.post { showBubble(result, 8000) }
                }
            }
            "weather_cities" -> showBubble("在「设置 → 天气」里改城市（当前：${app.config.weatherCity}）", 3500)
            "voice_chime_now" -> speakChime(manual = true)
            "voice_chime_toggle" -> {
                app.config.voiceChimeEnabled = !app.config.voiceChimeEnabled
                showBubble(
                    if (app.config.voiceChimeEnabled) "语音报时：启用" else "语音报时：关闭",
                    2500,
                )
            }
            "festival_now" -> {
                val now = LocalDateTime.now()
                // 手动查看忽略总开关，与桌面 remind_now() 一致
                val cfg = Festival.config(app.config)
                val text = Festival.remindNowText(now, cfg)
                showBubble(text, 12000)
                if (app.config.ttsEnabled && cfg.speak) {
                    voice.speak(text, app.config.ttsRate, app.config.ttsPitch)
                }
            }
            "festival_toggle" -> {
                app.config.festivalReminderEnabled = !app.config.festivalReminderEnabled
                showBubble(
                    if (app.config.festivalReminderEnabled) "节日提醒：启用" else "节日提醒：关闭",
                    2500,
                )
            }
            "divination_draw" -> drawDivination()
            "quark_download" -> {
                AppLauncher.openUrl(this, QUARK_PAN_URL)
                showBubble("打开夸克网盘下载页～", 3000)
            }

            "modern_settings" -> openActivity(SettingsActivity::class.java)
            "quit" -> stopEverything()
            else -> Log.w(TAG, "unhandled menu id $id")
        }
    }

    // ------------------------------------------------------- 语音报时 / 节日

    /**
     * 报时。手动触发不占用调度槽位（桌面 `say_now` 的注释：与自动报时允许同分钟
     * 并存，因为是用户主动发起）。
     *
     * 气泡用阿拉伯数字、语音用中文数字，二者解耦 —— 桌面刻意分开两套文本：
     * 因为「现在下午 03:00」读起来别扭而「现在是下午三点整」写成气泡又太长。
     */
    private fun speakChime(manual: Boolean) {
        val app = application as PetApp
        val cfg = app.config
        val now = LocalDateTime.now()
        val schedule = cfg.voiceChimeSchedule
        val custom = VoiceChime.cleanCustomTimes(cfg.voiceChimeCustomTimes)
        val pool = VoiceChime.quotePool()
        val speech = VoiceChime.chimeSentence(now, schedule, custom, pool, cfg.voiceChimeShowQuote)
        val bubbleText = VoiceChime.bubbleSentence(now, schedule, custom, pool, cfg.voiceChimeShowQuote)
        if (cfg.voiceChimeShowBubble) showBubble(bubbleText, CHIME_BUBBLE_MS)
        if (cfg.ttsEnabled) voice.speak(speech, cfg.ttsRate, cfg.ttsPitch)
        if (!manual) lastChimeSlot = VoiceChime.chimeSlot(now, schedule, custom)
    }

    /**
     * 报时让位给节日提醒：同一分钟两者都想说话时，节日优先（桌面 `should_speak_at`）。
     * 配置现读，不看缓存的 `_cfg` —— 用户刚在设置里改了开关要立刻生效。
     */
    private fun festivalShouldSpeakAt(chimeSlot: String): Boolean {
        val app = application as PetApp
        val cfg = Festival.config(app.config)
        if (!cfg.enabled || !cfg.speak) return false
        val now = LocalDateTime.now()
        val slot = Festival.reminderSlot(now, cfg)
        if (slot.isEmpty()) return false
        return slot.take(16) == chimeSlot.take(16)
    }

    /** 20 s 一跳（桌面 TICK_INTERVAL_MS = 20000，取质数避免整点漂移）。 */
    private val chimeTick = object : Runnable {
        override fun run() {
            val cfg = (application as PetApp).config
            if (cfg.voiceChimeEnabled) {
                val now = LocalDateTime.now()
                val schedule = cfg.voiceChimeSchedule
                val custom = VoiceChime.cleanCustomTimes(cfg.voiceChimeCustomTimes)
                if (VoiceChime.isChimeMinute(now, schedule, custom)) {
                    val slot = VoiceChime.chimeSlot(now, schedule, custom)
                    if (slot.isNotEmpty() && slot != lastChimeSlot) {
                        lastChimeSlot = slot
                        if (festivalShouldSpeakAt(slot)) {
                            Log.i(TAG, "报时让位给节日提醒：$slot")
                        } else {
                            speakChime(manual = false)
                        }
                    }
                }
            }
            handler.postDelayed(this, CHIME_TICK_MS)
        }
    }

    /**
     * 待办提醒 tick —— 移植自桌面 `TodoReminderService._on_tick`。
     *
     * 桌面是 30 s 的 QTimer：待办的触发窗口是 [触发时刻, +grace]，grace 默认 10
     * 分钟，所以 30 s 的采样精度绰绰有余；同时盖戳（slot）是持久化的，重启或
     * 休眠唤醒都不会重复提醒。这里保持同样的语义和同样的 30 s 周期。
     *
     * 语音播报（`todoSpeak`，默认关）在免打扰静音里被 `showBubble` 一并拦下 ——
     * 桌面也是这么做的：免打扰拦下的那一档不出声、也不补播。
     */
    private val todoTick = object : Runnable {
        override fun run() {
            try {
                runTodoTick()
            } catch (t: Throwable) {
                Log.w(TAG, "todo tick failed: $t")
            }
            handler.postDelayed(this, TODO_TICK_MS)
        }
    }

    private fun runTodoTick() {
        val app = application as PetApp
        val cfg = app.config
        if (!cfg.todoReminderEnabled) return
        val now = LocalDateTime.now()
        val prefs = TodoLogic.Prefs(
            enabled = true,
            leadMinutes = cfg.todoLeadMinutes,
            graceMinutes = TodoLogic.DEFAULT_GRACE_MINUTES,
        )
        val items = TodoItemStore.load(this)
        val (fires, updated) = TodoLogic.advanceState(items, prefs, now)
        if (fires.isEmpty() && updated == items) return
        TodoItemStore.save(this, updated)
        for (fire in fires) {
            val text = TodoLogic.fireText(fire)
            Log.i(TAG, "todo fire: ${fire.title} phase=${fire.phase} slot=${fire.time}")
            showBubble(text, TODO_BUBBLE_MS)
            if (cfg.todoSpeak && cfg.ttsEnabled) {
                voice.speak(text.replace("⏰", ""), cfg.ttsRate, cfg.ttsPitch)
            }
            // 桌面 `_notify_fire`：气泡上不去时才退回系统通知；Android 上气泡是
            // overlay 窗口，窗口不可用时 showBubble 自己会失败，所以这里始终发通知
            // （受 system_notifications_enabled 控制），不算重复。
            if (cfg.systemNotificationsEnabled) postTodoNotification(fire)
        }
    }

    /** One-shot notification for a due todo (desktop `system_notify`). */
    private fun postTodoNotification(fire: TodoLogic.Fire) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(NotificationManager::class.java)
            if (nm.getNotificationChannel(TODO_CHANNEL) == null) {
                nm.createNotificationChannel(
                    NotificationChannel(
                        TODO_CHANNEL,
                        "待办提醒",
                        NotificationManager.IMPORTANCE_DEFAULT,
                    ).apply { description = "待办到点与提前提醒" }
                )
            }
        }
        val open = PendingIntent.getActivity(
            this, 3, Intent(this, TodoActivity::class.java), pendingFlags(),
        )
        val n = Notification.Builder(this, TODO_CHANNEL)
            .setContentTitle("待办提醒")
            .setContentText(TodoLogic.fireText(fire).replace("⏰ 待办提醒：", ""))
            .setSmallIcon(R.mipmap.ic_launcher)
            .setAutoCancel(true)
            .setContentIntent(open)
            .build()
        try {
            getSystemService(NotificationManager::class.java).notify(TODO_NOTIF_ID, n)
        } catch (t: Throwable) {
            Log.w(TAG, "todo notification failed: $t")
        }
    }

    /**
     * 待办提醒自检 —— 用注入的时钟把引擎推到各个边界，而不依赖真实时间流逝。
     *
     * 为什么必须这样测：提醒的正确性全在「窗口」上（提前档 / 到点档 / grace 内 /
     * grace 外 / 跨午夜 / 一次性归档），真实等一分钟只能证明一个点，而且证明不了
     * "grace 外静默盖戳" 这类负向行为。
     */
    fun testTodoForTest() {
        val log = ArrayList<String>()
        fun run(
            name: String,
            items: List<TodoLogic.TodoItem>,
            prefs: TodoLogic.Prefs,
            now: LocalDateTime,
        ): Pair<List<TodoLogic.Fire>, List<TodoLogic.TodoItem>> {
            val r = TodoLogic.advanceState(items, prefs, now)
            val fires = r.first
            val desc = if (fires.isEmpty()) "none" else fires.joinToString(",") { "${it.title}:${it.phase}" }
            log.add("$name -> fires=$desc")
            return r
        }
        val on = TodoLogic.Prefs(enabled = true, leadMinutes = 0, graceMinutes = 10)
        val lead5 = TodoLogic.Prefs(enabled = true, leadMinutes = 5, graceMinutes = 10)
        val off = TodoLogic.Prefs(enabled = false, leadMinutes = 0, graceMinutes = 10)

        val once = TodoLogic.TodoItem(
            id = "a", title = "开会", kind = "once", time = "15:00",
            date = "2026-06-01", enabled = true, firedLeadSlot = "", firedDueSlot = "",
        )
        val daily = TodoLogic.TodoItem(
            id = "b", title = "喝水", kind = "daily", time = "09:00",
            date = "", enabled = true, firedLeadSlot = "", firedDueSlot = "",
        )

        // 到点前 1 分钟：不该响
        run("before_due", listOf(once), on, LocalDateTime.of(2026, 6, 1, 14, 59))
        // 正好到点：响 due
        run("at_due", listOf(once), on, LocalDateTime.of(2026, 6, 1, 15, 0))
        // 已经盖过戳：不重复
        val stamped = once.copy(firedDueSlot = "2026-06-01T15:00#due")
        run("already_fired", listOf(stamped), on, LocalDateTime.of(2026, 6, 1, 15, 1))
        // grace 内（+9 分钟）：仍要补响
        run("within_grace", listOf(once), on, LocalDateTime.of(2026, 6, 1, 15, 9))
        // grace 外（+11 分钟）：静默盖戳，不响
        val afterGrace = run("after_grace", listOf(once), on, LocalDateTime.of(2026, 6, 1, 15, 11))
        log.add("after_grace stamped=${afterGrace.second.firstOrNull()?.firedDueSlot}")
        // 一次性过期：自动归档
        log.add("archived_enabled=${afterGrace.second.firstOrNull()?.enabled}")
        // 提前档
        run("lead_5min", listOf(once), lead5, LocalDateTime.of(2026, 6, 1, 14, 55))
        // 每日：今天已过点则明天
        run("daily_at", listOf(daily), on, LocalDateTime.of(2026, 6, 1, 9, 0))
        run("daily_next_day", listOf(daily), on, LocalDateTime.of(2026, 6, 2, 9, 0))
        // 跨午夜 grace：23:59 的每日待办在 00:05 仍要补响
        val late = daily.copy(time = "23:59")
        run("midnight_grace", listOf(late), on, LocalDateTime.of(2026, 6, 2, 0, 5))
        run("midnight_past_grace", listOf(late), on, LocalDateTime.of(2026, 6, 2, 0, 20))
        // 总开关关闭：什么都不响
        run("disabled", listOf(once), off, LocalDateTime.of(2026, 6, 1, 15, 0))

        log.add("summary=" + TodoLogic.summarizeNext(listOf(daily, once), LocalDateTime.of(2026, 6, 1, 8, 0)))
        log.add("normalize: " + TodoLogic.normalizeHhmm("9:05") + " / " + TodoLogic.normalizeHhmm("25:00") + " / " + TodoLogic.normalizeIsoDate("2026-6-1"))
        for (line in log) Log.i(TAG, "TODOCHECK $line")
    }

    /**
     * 端到端自检的准备步骤：把一条真待办写进存储，到点时间设成一分钟后，并打开提醒
     * 总开关。之后不再注入任何东西 —— 真实的 30 s tick 自己会发现它、弹气泡、发通知。
     * 这样才能证明「提醒链路是通的」，而不是证明 `advanceState` 的返回值好看。
     */
    fun seedTodoForTest() {
        val cfg = (application as PetApp).config
        cfg.todoReminderEnabled = true
        val due = LocalDateTime.now().plusMinutes(1).withSecond(0).withNano(0)
        val item = TodoLogic.newTodoItem(
            title = "自检待办",
            kind = "once",
            timeText = String.format(java.util.Locale.US, "%02d:%02d", due.hour, due.minute),
            dateText = due.toLocalDate().toString(),
            today = LocalDate.now(),
        )
        TodoItemStore.save(this, listOf(item))
        Log.i(TAG, "TODOSEED item due=${item.date} ${item.time} (now=${LocalDateTime.now()})")
    }

    /** 30 s 一跳：桌面 TICK_INTERVAL_MS = 30000，保证每一分钟都被采样两次。 */
    private val festivalTick = object : Runnable {
        override fun run() {
            val app = application as PetApp
            val cfg = Festival.config(app.config)
            if (cfg.enabled) {
                val now = LocalDateTime.now()
                val slot = Festival.reminderSlot(now, cfg)
                if (slot.isNotEmpty() && slot != lastFestivalSlot) {
                    lastFestivalSlot = slot
                    val text = Festival.buildFestivalText(now.toLocalDate(), cfg, 0)
                    if (text.isNotEmpty()) {
                        showBubble(text, FESTIVAL_BUBBLE_MS)
                        if (cfg.speak && app.config.ttsEnabled) {
                            voice.speak(text, app.config.ttsRate, app.config.ttsPitch)
                        }
                    }
                }
            }
            handler.postDelayed(this, FESTIVAL_TICK_MS)
        }
    }

    /**
     * 启动补报（桌面 `_catch_up`）：服务在提醒时间之后才起来时，当天那次提醒不能
     * 就这么丢掉；同时把当前分钟的正常槽位标记成已发，避免下一跳重复。
     */
    private fun festivalCatchUp() {
        val app = application as PetApp
        val cfg = Festival.config(app.config)
        if (!cfg.enabled) return
        val now = LocalDateTime.now()
        val startup = Festival.startupSlot(now, cfg)
        if (startup.isNotEmpty() && startup != lastFestivalSlot) {
            lastFestivalSlot = startup
            val text = Festival.buildFestivalText(now.toLocalDate(), cfg, 0)
            if (text.isNotEmpty()) {
                showBubble(text, FESTIVAL_BUBBLE_MS)
                if (cfg.speak && app.config.ttsEnabled) {
                    voice.speak(text, app.config.ttsRate, app.config.ttsPitch)
                }
            }
        }
        val normal = Festival.reminderSlot(now, cfg)
        if (normal.isNotEmpty()) lastFestivalSlot = normal
    }

    // ------------------------------------------------------------- 今日一签
    /**
     * 单次点击的附带效果：当天还没看签时冒一行提示。
     *
     * 一天只提示一次（桌面 `hint_on_interaction`）：用户一天会点桌宠很多次，每次都
     * 冒一次就不叫提醒、叫唠叨了。点击音效和黄金回旋由 PetWindow 自己处理。
     */
    private fun onPetTapped() {
        val app = application as PetApp
        val cfg = app.config
        if (!cfg.divinationEnabled || !cfg.divinationHint) return
        val today = LocalDate.now().toString()
        if (cfg.divinationDay == today) return // 今天已经抽过签
        if (cfg.divinationHintDate == today) return // 今天已经提示过了
        cfg.divinationHintDate = today
        showBubble(DIVINATION_HINT, 4200)
    }

    /**
     * 抽签：先「抽签中...」，约 1 秒后揭签。
     *
     * 桌面等的是「语音念完再等 2800 ms」，因为固定延时会被音色/语速吃掉；Android
     * 的 TTS 没有可靠的「念完」回调（`UtteranceProgressListener` 在部分国产 ROM
     * 上不回调 onDone），所以退化成固定 1 s —— 宁可间隔短，也不能把抽签卡死。
     * 当天锁定：有记录就复用记录里的签号，重复点只再显示一次，不改签。
     */
    private fun drawDivination() {
        val app = application as PetApp
        if (!app.config.divinationEnabled) {
            showBubble("今日一签没开，去「设置 → 今日一签」打开～", 4000)
            return
        }
        Divination.load(this)
        if (Divination.quoteCount() == 0) {
            showBubble("签筒空空的…", 3000)
            return
        }
        val today = LocalDate.now()
        val key = today.toString()
        val quote = resolveTodayQuote(today, key) ?: run {
            showBubble("签筒空空的…", 3000)
            return
        }
        showBubble(Divination.WAITING_TEXT, 1200)
        if (app.config.ttsEnabled && app.config.divinationSpeak) {
            voice.speak(Divination.WAITING_TEXT, app.config.ttsRate, app.config.ttsPitch)
        }
        handler.postDelayed({
            showBubble(Divination.cardText(quote), divinationBubbleMs(Divination.cardText(quote)))
            if (app.config.ttsEnabled && app.config.divinationSpeak) {
                voice.speak(Divination.speechText(quote), app.config.ttsRate, app.config.ttsPitch)
            }
        }, DIVINATION_REVEAL_MS)
    }

    /** `_resolve_today`: 当天锁定，抽过就复用；未抽过就抽一支并记进本轮已抽集合。 */
    private fun resolveTodayQuote(today: LocalDate, key: String): Divination.Quote? {
        val cfg = (application as PetApp).config
        if (cfg.divinationDay == key) {
            val id = cfg.divinationQuoteId
            if (id > 0) Divination.quoteById(id)?.let { return it }
        }
        val drawn = cfg.divinationDrawn.split(",")
            .mapNotNull { it.trim().toIntOrNull() }
            .toMutableList()
        if (drawn.size >= Divination.quoteCount()) drawn.clear() // 一轮抽完，开新一轮
        val quote = Divination.drawForDay(today, drawn) ?: return null
        drawn.add(quote.id)
        cfg.divinationDay = key
        cfg.divinationQuoteId = quote.id
        cfg.divinationDrawn = drawn.joinToString(",")
        return quote
    }

    /** 桌面 `_bubble_ms`：4 s 起，每字 90 ms，封顶 30 s。 */
    private fun divinationBubbleMs(text: String): Long =
        (4000L + 90L * text.length).coerceAtMost(30_000L)

    /**
     * 「· 歌名」这样的尾巴，接在播放控制的回执后面。
     *
     * 桌面把当前曲目直接写进气泡；Android 的媒体会话有时能读到曲目、有时只能
     * 从通知里拿到，两条路都可能空，所以这里允许返回空串而不是占位文字。
     */
    private fun trackLabel(): String {
        val seen = MusicListenerService.nowPlaying()
        val title = seen?.title ?: MusicControl.currentTrack(this)?.first ?: return ""
        return if (title.isBlank()) "" else "· $title"
    }

    private fun spawnPet() {
        val app = application as PetApp
        val c = PetController(app.library, app.config)
        c.setScreen(screenW(), screenH())
        c.setThrowStrength(app.config.throwStrength)
        c.setPlaybackSpeed(app.config.playbackSpeed)
        val minX = c.stageMinX()
        val maxX = c.stageMaxX()
        val minY = c.stageMinY()
        val maxY = c.stageMaxY()
        c.sprite.posX = if (maxX <= minX) minX else Random.nextDouble(minX, maxX)
        c.sprite.posY = if (maxY <= minY) minY else Random.nextDouble(minY + (maxY - minY) * 0.5, maxY)
        c.start(System.currentTimeMillis())
        val w = PetWindow(this, app.library, app.config)
        w.attach(c)
        spawned += Spawned(c, w)
        // A spawned pet can be the first thing on screen (the main window may be
        // hidden), and the loop stops itself when nothing is attached.
        startTick()
        showBubble("又来了一只！一共 " + (spawned.size + 1) + " 只", 3000)
        handler.postDelayed({
            if (w.isAttached()) {
                w.detach()
                spawned.removeAll { it.window === w }
            }
        }, TimeUnit.MINUTES.toMillis(5))
    }

    // ------------------------------------------------------------ self talk

    private val selfTalk = object : Runnable {
        override fun run() {
            val app = application as PetApp
            val cfg = app.config
            if (cfg.quietEnabled || !cfg.bubbleEnabled || !cfg.selfTalkEnabled) {
                rescheduleSelfTalk(cfg)
                return
            }
            // A long bubble (a divination card runs up to 30 s) must not be cut
            // off by idle chatter: the user asked for the card, not for a
            // greeting on top of it. Skip this round and try again later.
            if (System.currentTimeMillis() < bubbleBusyUntil) {
                rescheduleSelfTalk(cfg)
                return
            }
            showBubble(SELF_TALK_TEMPLATES.random().replace("{name}", cfg.characterDisplayName), 4200)
            rescheduleSelfTalk(cfg)
        }
    }

    private fun scheduleSelfTalk() {
        rescheduleSelfTalk((application as PetApp).config)
    }

    private fun rescheduleSelfTalk(cfg: PetConfig) {
        handler.removeCallbacks(selfTalk)
        val min = cfg.selfTalkMinSeconds.coerceAtLeast(5f)
        val max = cfg.selfTalkMaxSeconds.coerceAtLeast(min)
        val delay = (min + Math.random() * (max - min)).toLong() * 1000
        handler.postDelayed(selfTalk, delay)
    }

    /** Bubble anchored above the pet's head. */
    private fun showBubble(text: String, durationMs: Long) {
        val app = application as PetApp
        if (!app.config.bubbleEnabled) return
        if (!app.config.quietEnabled) {
            bubbleBusyUntil = System.currentTimeMillis() + durationMs
            bubble.show(
                text,
                controller.headAnchorX(),
                controller.headAnchorY(),
                0,
                durationMs,
            )
        }
    }

    private fun openActivity(cls: Class<*>) {
        startActivity(Intent(this, cls).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    // ---------------------------------------------------------------- stop

    private fun stopEverything() {
        // Record intent BEFORE tearing anything down: a restart triggered by the
        // system while we are still inside this method must already see the flag.
        (application as PetApp).config.userQuit = true
        Log.i(TAG, "user quit: overlay hidden, service stopping")
        window.detach()
        bubble.hide()
        started = false
        stopForeground(true)
        stopSelf()
    }

    // ------------------------------------------------------------ geometry

    @Suppress("DEPRECATION")
    private fun screenSize(): Point {
        val wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val p = Point()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val b = wm.currentWindowMetrics.bounds
            p.x = b.width(); p.y = b.height()
        } else {
            wm.defaultDisplay.getRealSize(p)
        }
        return p
    }

    private fun screenW(): Int = screenSize().x
    private fun screenH(): Int = screenSize().y

    // -------------------------------------------------------- notification

    private fun startForegroundSafe() {
        createChannel()
        val openIntent = PendingIntent.getActivity(
            this, 1, Intent(this, MainActivity::class.java),
            pendingFlags(),
        )
        val stopIntent = PendingIntent.getService(
            this, 2, Intent(this, PetService::class.java).setAction(ACTION_STOP),
            pendingFlags(),
        )
        val n: Notification = Notification.Builder(this, CHANNEL_ID)
            .setContentTitle(getString(R.string.notif_title))
            .setContentText(getString(R.string.notif_text))
            .setSmallIcon(R.mipmap.ic_launcher)
            .setOngoing(true)
            .setContentIntent(openIntent)
            .addAction(
                Notification.Action.Builder(null, getString(R.string.action_stop), stopIntent).build(),
            )
            .build()
        startForeground(NOTIF_ID, n)
    }

    private fun pendingFlags(): Int =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M)
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        else PendingIntent.FLAG_UPDATE_CURRENT

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(NotificationManager::class.java)
            if (nm.getNotificationChannel(CHANNEL_ID) == null) {
                val ch = NotificationChannel(
                    CHANNEL_ID,
                    getString(R.string.notif_channel_name),
                    NotificationManager.IMPORTANCE_MIN,
                ).apply {
                    setShowBadge(false)
                    description = getString(R.string.notif_text)
                }
                nm.createNotificationChannel(ch)
            }
        }
    }

    companion object {
        private const val TAG = "PetService"
        private const val CHANNEL_ID = "dshpet_overlay"
        private const val NOTIF_ID = 1001

        /**
         * Shared frame interval, ~60 fps.
         *
         * The pet itself advances at 24 fps inside the controller; the extra
         * ticks exist for drag/flight smoothness and for the collision solve,
         * which needs sub-frame positions to keep fast throws from tunnelling.
         */
        private const val PET_TICK_MS = 16L

        /**
         * Minimum gap between two collision sounds.
         *
         * Matches the desktop `_THROTTLE_S = 0.08` in `pet/sprite_sound.py`: two
         * pets trading impulses for several consecutive ticks would otherwise
         * machine-gun the sample into a buzz.
         */
        private const val COLLISION_SOUND_GAP_MS = 80L

        /** Desktop `VoiceChimeService.TICK_INTERVAL_MS`. */
        private const val CHIME_TICK_MS = 20_000L
        /** Desktop `VoiceChimeService.BUBBLE_DURATION_MS`. */
        private const val CHIME_BUBBLE_MS = 8_000L
        /** Desktop `FestivalService.TICK_INTERVAL_MS`. */
        private const val FESTIVAL_TICK_MS = 30_000L
        /** Desktop `FestivalService.BUBBLE_DURATION_MS`. */
        private const val FESTIVAL_BUBBLE_MS = 12_000L
        /** 「抽签中...」到揭签的间隔（桌面等语音念完再走 READING_GAP_MS）。 */
        private const val DIVINATION_REVEAL_MS = 1_000L
        /** Desktop `DivinationService.HINT_TEXT`. */
        private const val DIVINATION_HINT = "今日的签还没看 · 长按桌宠点「抽支签」"

        /** Shown when a transport command found no media session to talk to. */
        private const val NO_MEDIA_SESSION = "没有正在播放的音乐，或者还没给通知权限～"

        /** Desktop `_settle_cost` shows the bubble for 3600 ms. */
        private const val COST_BUBBLE_MS = 3_600L

        /** Desktop `TodoReminderService.TICK_INTERVAL_MS` (30 s, same as festival). */
        private const val TODO_TICK_MS = 30_000L
        /** Comfortable reading time for "⏰ 待办提醒：<title>（HH:MM）". */
        private const val TODO_BUBBLE_MS = 8_000L
        private const val TODO_CHANNEL = "dshpet_todo"
        private const val TODO_NOTIF_ID = 1004

        /** Desktop `pet.updater.REPO_URL` / `QUARK_PAN_URL`. */
        const val QUARK_PAN_URL = "https://pan.quark.cn/s/68fc681ae486"

    const val ACTION_STOP = "com.dshpet.action.STOP"
    const val ACTION_START = "com.dshpet.action.START"
        const val ACTION_RELOAD = "com.dshpet.action.RELOAD"
        const val ACTION_HIDE = "com.dshpet.action.HIDE"
        const val ACTION_SHOW = "com.dshpet.action.SHOW"
        const val ACTION_PLAY_CLICK = "com.dshpet.action.PLAY_CLICK"
    const val ACTION_PLAY_CLIP = "com.dshpet.action.PLAY_CLIP"
    const val ACTION_SAMPLE_ACTS = "com.dshpet.action.SAMPLE_ACTS"
    const val ACTION_TEST_LIMITER = "com.dshpet.action.TEST_LIMITER"
    const val ACTION_TEST_TODO = "com.dshpet.action.TEST_TODO"

    const val ACTION_SEED_TODO = "com.dshpet.action.SEED_TODO"
    const val ACTION_HASH_SCREEN = "com.dshpet.action.HASH_SCREEN"
    const val EXTRA_CLIP = "clip_id"
    const val EXTRA_COUNT = "count"
    const val EXTRA_CHANGE = "change"

        /**
         * Invoke one menu action by id.
         *
         * The menu is the only way to reach most features, and driving it from
         * outside means long-pressing a pet that keeps walking and then scrolling
         * a panel taller than the screen — fragile in automation and unavailable
         * to other apps (a Tasker task, a notification shortcut). The ids are the
         * same strings `MenuModel` already uses, so this adds no second vocabulary.
         */
        const val ACTION_MENU = "com.dshpet.action.MENU"
        const val EXTRA_ID = "menu_id"

        fun runAction(ctx: Context, id: String) {
            val i = Intent(ctx, PetService::class.java)
                .setAction(ACTION_MENU)
                .putExtra(EXTRA_ID, id)
            // A broadcast arrives while the app may be in the background, where
            // startService is refused outright; startForegroundService is the
            // entry point that is allowed to promote the app for this work.
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) ctx.startForegroundService(i)
            else ctx.startService(i)
        }

        private val SELF_TALK_TEMPLATES = listOf(
            "深海今天也很平静呢～",
            "主人辛苦啦，歇一会儿吧！",
            "咕噜咕噜…",
            "要不要换首音乐听听？",
            "我在看着你哦，别摸鱼太久～",
            "今天也要开心呀！",
            "呼噜呼噜，{name}最喜欢主人了。",
            "屏幕盯久了对眼睛不好哦。",
        )

        fun start(ctx: Context) {
            val i = Intent(ctx, PetService::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) ctx.startForegroundService(i)
            else ctx.startService(i)
        }

        fun stop(ctx: Context) {
            ctx.startService(Intent(ctx, PetService::class.java).setAction(ACTION_STOP))
        }

        fun reload(ctx: Context) {
            ctx.startService(Intent(ctx, PetService::class.java).setAction(ACTION_RELOAD))
        }
    }
}
