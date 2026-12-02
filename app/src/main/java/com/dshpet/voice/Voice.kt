package com.dshpet.voice

import android.content.Context
import android.os.Build
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Log
import java.util.Locale

/**
 * Speech output, ported from `pet.tts` + `pet.tts.edge`.
 *
 * The desktop app supports Edge-TTS, Doubao, Mimo and SAPI. On Android the
 * platform TTS engine covers the same role without bundling a model, and it works
 * offline; network voices can be added later behind the same interface.
 */
class Voice(private val ctx: Context) {

    private var tts: TextToSpeech? = null
    private var ready = false
    private var pending: String? = null
    private var pendingRate = 1.0f
    private var pendingPitch = 1.0f

    var onSpeakingChanged: ((Boolean) -> Unit)? = null

    fun init() {
        if (tts != null) return
        tts = TextToSpeech(ctx) { status ->
            ready = status == TextToSpeech.SUCCESS
            if (ready) {
                tts?.language = Locale.CHINA
                tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) {
                        onSpeakingChanged?.invoke(true)
                    }

                    override fun onDone(utteranceId: String?) {
                        onSpeakingChanged?.invoke(false)
                    }

                    @Deprecated("Deprecated in Java")
                    override fun onError(utteranceId: String?) {
                        onSpeakingChanged?.invoke(false)
                    }

                    override fun onError(utteranceId: String?, errorCode: Int) {
                        onSpeakingChanged?.invoke(false)
                    }
                })
                pending?.let { speakNow(it, pendingRate, pendingPitch); pending = null }
            } else {
                Log.w(TAG, "TTS unavailable: $status")
            }
        }
    }

    fun speak(text: String, rate: Float = 1.0f, pitch: Float = 1.0f) {
        if (text.isBlank()) return
        if (!ready) {
            pending = text; pendingRate = rate; pendingPitch = pitch
            init()
            return
        }
        speakNow(text, rate, pitch)
    }

    private fun speakNow(text: String, rate: Float, pitch: Float) {
        val engine = tts ?: return
        engine.setSpeechRate(rate.coerceIn(0.3f, 3f))
        engine.setPitch(pitch.coerceIn(0.3f, 2f))
        val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP)
            android.os.Bundle()
        else null
        engine.speak(text, TextToSpeech.QUEUE_FLUSH, mode, "dshpet-${System.nanoTime()}")
    }

    fun stop() {
        tts?.stop()
    }

    fun shutdown() {
        tts?.stop()
        tts?.shutdown()
        tts = null
        ready = false
    }

    fun isReady() = ready

    companion object {
        private const val TAG = "Voice"
    }
}
