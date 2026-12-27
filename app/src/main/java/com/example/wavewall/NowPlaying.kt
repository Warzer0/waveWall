package com.example.wavewall

import android.graphics.Bitmap
import android.os.SystemClock

object NowPlaying {
    var title: String? = null
    var artist: String? = null
    var art: Bitmap? = null
    var isPlaying: Boolean = false
    var artStatus: String = ""

    // Real-time track progress metadata for cassette magnetic tape spools
    var durationMs: Long = 0L
    var positionMs: Long = 0L
    var positionTimeMs: Long = 0L
    var playbackSpeed: Float = 1f

    var onChange: (() -> Unit)? = null
    var onLiveChange: (() -> Unit)? = null

    /** Estimated playback progress in 0..1 (falls back to 0.38 so both spools look balanced). */
    fun progressFraction(): Float {
        if (durationMs <= 0L) return 0.38f
        val elapsed = if (isPlaying && positionTimeMs > 0L) {
            ((SystemClock.elapsedRealtime() - positionTimeMs) * playbackSpeed.coerceAtLeast(0f)).toLong()
        } else 0L
        val pos = (positionMs + elapsed).coerceIn(0L, durationMs)
        return pos.toFloat() / durationMs.toFloat()
    }

    fun notifyChanged() {
        onChange?.invoke()
        onLiveChange?.invoke()
    }
}