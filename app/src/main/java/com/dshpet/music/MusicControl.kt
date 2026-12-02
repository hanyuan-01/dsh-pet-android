package com.dshpet.music

import android.content.ComponentName
import android.content.Context
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Build
import android.util.Log

/**
 * Transport control for whatever media app is currently playing.
 *
 * The desktop talks to the Windows system media session (SMTC) to pause, skip
 * and quit; Android's counterpart is [MediaSessionManager], which exposes every
 * active [MediaController] once the user has granted notification access.
 *
 * That grant is the same one [MusicListenerService] already needs, so the two
 * share a single permission — see [isAvailable].
 *
 * Everything here is best-effort: a media app that never publishes a session
 * simply yields no controller, and each call reports whether it actually sent
 * a command so the caller can fall back to a bubble instead of lying.
 */
object MusicControl {

    private const val TAG = "MusicControl"

    /**
     * Notification access is the only permission that unlocks active sessions,
     * and it is the same grant the now-playing listener uses.
     */
    fun isAvailable(ctx: Context): Boolean = MusicListenerService.isEnabled(ctx)

    /** The controller for the app the listener last saw, else any playing one. */
    private fun activeController(ctx: Context): MediaController? {
        val mgr = ctx.getSystemService(Context.MEDIA_SESSION_SERVICE) as? MediaSessionManager
            ?: return null
        // getActiveSessions throws SecurityException without notification access.
        val sessions = try {
            mgr.getActiveSessions(ComponentName(ctx, MusicListenerService::class.java))
        } catch (e: SecurityException) {
            Log.w(TAG, "no notification access: ${e.message}")
            return null
        } catch (e: Throwable) {
            Log.w(TAG, "getActiveSessions failed: ${e.message}")
            return null
        }
        if (sessions.isEmpty()) return null

        // Prefer the app the listener reported, so the bubble and the button
        // never disagree about which track is being controlled.
        val seen = MusicListenerService.nowPlaying()?.packageName
        if (seen != null) {
            sessions.firstOrNull { it.packageName == seen }?.let { return it }
        }
        return sessions.firstOrNull {
            it.playbackState?.state == PlaybackState.STATE_PLAYING
        } ?: sessions.first()
    }

    /**
     * Pause or resume, following the session's real state rather than a local
     * guess (the desktop asks the same question of SMTC).
     *
     * @return the state it switched to, or null when no session was available.
     */
    fun togglePlay(ctx: Context): Boolean? {
        val c = activeController(ctx) ?: return null
        val playing = c.playbackState?.state == PlaybackState.STATE_PLAYING
        return try {
            if (playing) c.transportControls.pause() else c.transportControls.play()
            !playing
        } catch (e: Throwable) {
            Log.w(TAG, "togglePlay failed: ${e.message}")
            null
        }
    }

    fun next(ctx: Context): Boolean = send(ctx) { it.transportControls.skipToNext() }

    fun previous(ctx: Context): Boolean = send(ctx) { it.transportControls.skipToPrevious() }

    /**
     * "Quit music mode" on the desktop stops playback and drops the pet back to
     * its idle animation. Android has no portable "close the app" command, so
     * this pauses — which is what quitting means from the user's side.
     */
    fun quit(ctx: Context): Boolean = send(ctx) { it.transportControls.stop() }

    private inline fun send(ctx: Context, block: (MediaController) -> Unit): Boolean {
        val c = activeController(ctx) ?: return false
        return try {
            block(c)
            true
        } catch (e: Throwable) {
            Log.w(TAG, "transport command failed: ${e.message}")
            false
        }
    }

    /** Track title/artist straight from the session, for the lyric bubble. */
    fun currentTrack(ctx: Context): Pair<String, String>? {
        val c = activeController(ctx) ?: return null
        val md: MediaMetadata = c.metadata ?: return null
        val title = md.getString(MediaMetadata.METADATA_KEY_TITLE).orEmpty()
        val artist = md.getString(MediaMetadata.METADATA_KEY_ARTIST).orEmpty()
        if (title.isBlank()) return null
        return title to artist
    }

    /** Human-readable playback state for the menu bubbles. */
    fun stateLabel(ctx: Context): String? {
        val c = activeController(ctx) ?: return null
        return when (c.playbackState?.state) {
            PlaybackState.STATE_PLAYING -> "正在播放"
            PlaybackState.STATE_PAUSED -> "已暂停"
            PlaybackState.STATE_STOPPED -> "已停止"
            PlaybackState.STATE_BUFFERING -> "缓冲中"
            else -> null
        }
    }
}
