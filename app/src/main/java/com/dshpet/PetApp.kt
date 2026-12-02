package com.dshpet

import android.app.Application
import android.util.Log
import androidx.appcompat.app.AppCompatDelegate
import com.dshpet.audio.SoundManager
import com.dshpet.core.ClipLibrary
import com.dshpet.core.PetConfig

/**
 * Application entry point. Owns the long-lived singletons that both the
 * foreground service and the activities share: settings, the clip library and
 * the sound pool.
 */
class PetApp : Application() {

    lateinit var config: PetConfig
        private set
    lateinit var library: ClipLibrary
        private set
    lateinit var sounds: SoundManager
        private set

    override fun onCreate() {
        super.onCreate()
        instance = this
        config = PetConfig(this)
        library = ClipLibrary(this)
        sounds = SoundManager(this)
        applyTheme()
        config.bumpSessionCount()
        Log.i(TAG, "PetApp created, session ${config.sessionCount}")
    }

    /**
     * Push the stored "light | dark | system" choice into AppCompat.
     *
     * Done here (and again after the user changes it) rather than per-Activity
     * so the choice survives process restarts and applies to every screen. The
     * per-App override matters on devices whose system night mode is locked by
     * the OEM: `system` follows the phone, but `dark` must still work even then.
     */
    fun applyTheme() {
        val mode = when (config.theme) {
            "light" -> AppCompatDelegate.MODE_NIGHT_NO
            "dark" -> AppCompatDelegate.MODE_NIGHT_YES
            else -> AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM
        }
        if (AppCompatDelegate.getDefaultNightMode() != mode) {
            AppCompatDelegate.setDefaultNightMode(mode)
            Log.i(TAG, "theme=${config.theme} -> nightMode=$mode")
        }
    }

    companion object {
        private const val TAG = "PetApp"

        lateinit var instance: PetApp
            private set
    }
}
