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

    /**
     * Plays a sample. Returns **true only when the stream actually started**.
     *
     * `SoundPool.play()` returns 0 both when the sample id is unknown and when
     * the sample is still loading, and the old version of this method ignored
     * that return value entirely — so "the click sound does not play" was
     * indistinguishable from "the click never happened". Callers now log the
     * verdict through [com.dshpet.core.PetDiag].
     */
    fun play(key: String, volume: Float = 1f): Boolean {
        val id = ids[key] ?: run {
            Log.w(TAG, "play($key) -> no sample id (asset missing)")
            return false
        }
        if (id !in loaded) {
            Log.w(TAG, "play($key) -> sample $id still loading")
            return false
        }
        val v = volume.coerceIn(0f, 1f)
        val stream = pool.play(id, v, v, 1, 0, 1f)
        if (stream == 0) {
            Log.w(TAG, "play($key) -> stream refused (volume=$v)")
            return false
        }
        return true
    }

    /** True once the named sample finished loading and is playable. */
    fun isReady(key: String): Boolean = ids[key]?.let { it in loaded } == true

    fun release() {
        pool.release()
    }

    companion object {
        private const val TAG = "SoundManager"
    }
}
