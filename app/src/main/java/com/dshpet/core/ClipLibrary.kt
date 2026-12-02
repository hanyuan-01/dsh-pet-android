package com.dshpet.core

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Log
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

/**
 * Loads the bundled frame-sequence clips (WebP) produced from the desktop
 * `characters/shenshen/2.0.0-base-640x360/anim` pack.
 *
 * Desktop geometry, and why this is not a single global crop:
 * the desktop renders a 640x360 canvas and each clip is a full-canvas frame.
 * Shipping 25423 full-canvas lossless frames is 1484 MB, so each clip is
 * cropped to ITS OWN alpha union bbox and scaled by [SCALE]. 75 of the 106
 * clips reach outside the pet's standing silhouette (fireworks, props, the
 * whale), so a shared crop would have silently amputated them.
 *
 * `clips.json` therefore records the crop origin `(x, y)` and size `(w, h)` in
 * DESKTOP CANVAS coordinates; the view re-projects each frame onto the canvas
 * with those numbers, so a clip change never makes the pet jump.
 */
class ClipLibrary(private val ctx: Context) {

    data class Clip(
        val id: String,
        val name: String,
        val category: String,
        val frameCount: Int,
        /** crop origin in desktop canvas px */
        val x: Int,
        val y: Int,
        /** crop size in desktop canvas px */
        val w: Int,
        val h: Int,
        val noMirror: Boolean,
    ) {
        fun path(i: Int): String = "anim/$id/f_%04d.webp".format(i + 1)
    }

    var scale = 0.8; private set
    var srcW = 640; private set
    var srcH = 360; private set
    var fps = 24; private set

    /** Desktop body box, scaled by [scale] at draw time. */
    var bodyBox = intArrayOf(212, 60, 428, 330); private set
    var headBox = intArrayOf(185, 60, 436, 195); private set

    private val clips = LinkedHashMap<String, Clip>()
    private val byCategory = HashMap<String, MutableList<String>>()
    private val byName = HashMap<String, String>()

    /** Bounded bitmap cache, key = "clipId#frame". */
    private val cache = object : LinkedHashMap<String, Bitmap>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Bitmap>?): Boolean {
            if (cachedBytes <= MAX_BYTES) return false
            // the entry is being evicted right now; refund its bytes here
            eldest?.value?.let { if (!it.isRecycled) cachedBytes -= it.byteCount }
            return true
        }
    }
    private val lock = Any()
    private val pool = Executors.newFixedThreadPool(3) { r ->
        Thread(r, "clip-decode").apply { isDaemon = true; priority = Thread.NORM_PRIORITY - 1 }
    }
    private val inFlight = ConcurrentHashMap.newKeySet<String>()

    @Volatile var loaded = false; private set
    @Volatile var loadError: String? = null; private set

    /** Live byte total of cached bitmaps; the LRU is bounded by memory, not frame count. */
    @Volatile private var cachedBytes = 0L

    fun load() {
        if (loaded) return
        try {
            val txt = ctx.assets.open("clips.json").bufferedReader().use { it.readText() }
            val root = JSONObject(txt)
            val c = root.getJSONObject("canvas")
            srcW = c.optInt("srcW", 640)
            srcH = c.optInt("srcH", 360)
            scale = c.optDouble("scale", 0.8)
            fps = root.optInt("fps", 24)
            root.optJSONArray("bodyBox")?.let { a ->
                bodyBox = intArrayOf(a.getInt(0), a.getInt(1), a.getInt(2), a.getInt(3))
            }
            root.optJSONArray("headBox")?.let { a ->
                headBox = intArrayOf(a.getInt(0), a.getInt(1), a.getInt(2), a.getInt(3))
            }
            val arr = root.getJSONArray("clips")
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val clip = Clip(
                    id = o.getString("id"),
                    name = o.optString("name", o.getString("id")),
                    category = o.optString("category", "random"),
                    frameCount = o.optInt("frames", 241),
                    x = o.optInt("x", 0),
                    y = o.optInt("y", 0),
                    w = o.optInt("w", 284),
                    h = o.optInt("h", 262),
                    noMirror = o.optBoolean("noMirror", false),
                )
                clips[clip.id] = clip
                byName[clip.name] = clip.id
                byCategory.getOrPut(clip.category) { ArrayList() }.add(clip.id)
            }
            root.optJSONObject("moveCurves")?.let { mov ->
                for (name in mov.keys()) {
                    val d = mov.optJSONObject(name) ?: continue
                    // gait stride travels with the curve: desktop move_strides.json
                    val st = d.optInt("stride", 0)
                    if (st > 0) strides[name] = st
                    val arrc = d.optJSONArray("curve") ?: continue
                    val curve = DoubleArray(arrc.length()) { arrc.getDouble(it) }
                    byName[name]?.let { curves[it] = curve }
                }
            }
            loaded = clips.isNotEmpty()
            Log.i(TAG, "loaded ${clips.size} clips, canvas ${srcW}x$srcH @ $fps fps, scale $scale")
        } catch (t: Throwable) {
            loadError = t.message
            Log.e(TAG, "clips.json load failed", t)
        }
    }

    fun allClips(): List<Clip> = clips.values.toList()
    fun clip(id: String?): Clip? = if (id == null) null else clips[id]
    fun clipByName(name: String): Clip? = clip(byName[name])

    fun pool(category: String): List<String> = byCategory[category] ?: emptyList()
    fun idles(): List<String> = pool("idle")
    fun turns(): List<String> = pool("turn")
    fun moves(): List<String> = pool("move")
    fun clicks(): List<String> = pool("click")
    fun drags(): List<String> = pool("drag")

    /**
     * Desktop `acts` pool: every clip in the `random` folder plus the `events`
     * folder, minus the core clips. Mirrors `pet.catalog.build_categories`,
     * where `folder == DIR_RANDOM or folder in known` feeds `acts`.
     */
    fun acts(): List<String> = pool("random") + pool("events")

    /** Balance-tier event clips, ordered by the desktop `余额-` family. */
    fun eventClips(): List<Clip> = pool("events").mapNotNull { clips[it] }

    fun durationOf(id: String): Double {
        val c = clip(id) ?: return 0.0
        return c.frameCount.toDouble() / fps.toDouble()
    }

    /** Gait curve from `move_strides.json` (desktop `move_curves`). */
    fun curveOf(id: String): DoubleArray? = curves[id]

    private val curves = HashMap<String, DoubleArray>()

    fun strideOf(id: String): Int? = clip(id)?.let { strides[it.name] }

    val strides = HashMap<String, Int>()

    fun loadStrides(raw: JSONObject) {
        for (name in raw.keys()) {
            val d = raw.optJSONObject(name) ?: continue
            strides[name] = d.optInt("stride", 0)
        }
    }

    private fun norm(id: String, frame: Int): Int {
        val c = clips[id] ?: return 0
        val n = c.frameCount.coerceAtLeast(1)
        return ((frame % n) + n) % n
    }

    /** Synchronously decode a frame (may block). */
    fun decode(clipId: String, frame: Int): Bitmap? {
        val c = clip(clipId) ?: return null
        val n = norm(clipId, frame)
        val key = "$clipId#$n"
        synchronized(lock) { cache[key]?.let { return it } }
        return try {
            ctx.assets.open(c.path(n)).use { ins ->
                val opts = BitmapFactory.Options()
                opts.inPreferredConfig = Bitmap.Config.ARGB_8888
                val bmp = BitmapFactory.decodeStream(ins, null, opts)
                if (bmp != null) {
                    synchronized(lock) {
                        val prev = cache.put(key, bmp)
                        if (prev != null) cachedBytes -= prev.byteCount
                        cachedBytes += bmp.byteCount
                    }
                }
                bmp
            }
        } catch (t: Throwable) {
            Log.w(TAG, "decode failed $clipId#$n: ${t.message}")
            null
        }
    }

    /** Cache-only lookup — never blocks. */
    fun peek(clipId: String, frame: Int): Bitmap? {
        val n = norm(clipId, frame)
        return synchronized(lock) { cache["$clipId#$n"] }
    }

    /** Frame for rendering: cached if possible, else decode inline (first pass). */
    fun frame(clipId: String, frame: Int): Bitmap? = peek(clipId, frame) ?: decode(clipId, frame)

    fun prefetch(clipId: String, frame: Int) {
        if (!clips.containsKey(clipId)) return
        val n = norm(clipId, frame)
        val key = "$clipId#$n"
        synchronized(lock) { if (cache.containsKey(key)) return }
        if (!inFlight.add(key)) return
        pool.execute {
            try { decode(clipId, n) } finally { inFlight.remove(key) }
        }
    }

    /** Warm the first N frames so playback never stutters at the start. */
    fun warm(clipId: String, frames: Int = 6) {
        for (i in 0 until frames) prefetch(clipId, i)
    }

    fun clearCache() {
        synchronized(lock) {
            for (b in cache.values) if (!b.isRecycled) b.recycle()
            cache.clear()
            cachedBytes = 0
        }
    }

    companion object {
        private const val TAG = "ClipLibrary"
        /**
         * Cropped frames are ~181x241 at the largest, so this funds roughly
         * 90 frames (~24 MB) — the same working set as before, but now the
         * budget is in bytes so the big prop clips cannot blow it up.
         */
        private const val MAX_BYTES = 26L * 1024 * 1024
    }
}
