package com.dshpet.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.SoundPool
import android.util.Log

/**
 * Small sound-effects pool ported from the desktop `pet.sprite_sound` /
 * `pet.click_sound` behaviour: a short click blip plus the agent event chimes.
 */
class SoundManager(private val ctx: Context) {

    private val pool: SoundPool = SoundPool.Builder()
        .setMaxStreams(6)
        .setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build(),
        )
        .build()

    private val ids = HashMap<String, Int>()
    private val loaded = HashSet<Int>()

    init {
        pool.setOnLoadCompleteListener { _, sampleId, status ->
            if (status == 0) loaded.add(sampleId) else Log.w(TAG, "sample $sampleId failed: $status")
        }
        load("click", "sounds/click.wav")
        load("agent_start", "sounds/agent/start.wav")
        load("agent_done", "sounds/agent/done.wav")
        load("agent_error", "sounds/agent/error.wav")
        load("duck1", "sounds/duck/Ya1.mp3")
        load("duck2", "sounds/duck/Ya2.mp3")
    }

    private fun load(key: String, asset: String) {
        try {
            ctx.assets.openFd(asset).use { fd ->
                ids[key] = pool.load(fd, 1)
            }
        } catch (t: Throwable) {
            Log.w(TAG, "cannot load $asset: ${t.message}")
        }
    }

    fun play(key: String, volume: Float = 1f) {
        val id = ids[key] ?: return
        if (id !in loaded) return
        pool.play(id, volume.coerceIn(0f, 1f), volume.coerceIn(0f, 1f), 1, 0, 1f)
    }

    fun release() {
        pool.release()
    }

    companion object {
        private const val TAG = "SoundManager"
    }
}
