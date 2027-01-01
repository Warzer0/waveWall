package com.example.wavewall

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.service.wallpaper.WallpaperService
import android.view.SurfaceHolder
import java.io.File

/**
 * Live wallpaper engine that smoothly spins the CD disc and Cassette tape reels
 * (with real song-progress-synced spool sizes) while music is playing.
 * Stops animating completely when paused or hidden to save battery.
 */
class WaveWallLiveService : WallpaperService() {

    override fun onCreateEngine(): Engine = WaveWallEngine()

    private inner class WaveWallEngine : Engine() {

        private val handler = Handler(Looper.getMainLooper())
        private var visible = false
        private var surfaceW = 0
        private var surfaceH = 0

        private var spinDeg = 0f
        private var lastFrameMs = 0L

        private var cachedPrepared: WallpaperMaker.Prepared? = null
        private var cachedPrepKey: String? = null
        private var cachedStatic: Bitmap? = null
        private var cachedStaticKey: String? = null
        private var cachedFallback: Bitmap? = null
        private var cachedFallbackMtime: Long = -1L

        private val blitPaint = Paint(Paint.FILTER_BITMAP_FLAG)

        private val drawTick = object : Runnable {
            override fun run() {
                if (!visible) return
                val animating = drawFrame()
                if (animating && visible) {
                    handler.postDelayed(this, FRAME_DELAY_MS)
                }
            }
        }

        private val liveListener: () -> Unit = {
            handler.post { scheduleNext(immediate = true) }
        }

        override fun onCreate(surfaceHolder: SurfaceHolder) {
            super.onCreate(surfaceHolder)
            NowPlaying.onLiveChange = liveListener
        }

        override fun onSurfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
            super.onSurfaceChanged(holder, format, width, height)
            surfaceW = width
            surfaceH = height
            cachedStatic?.recycle()
            cachedStatic = null
            cachedStaticKey = null
            scheduleNext(immediate = true)
        }

        override fun onVisibilityChanged(visible: Boolean) {
            this.visible = visible
            if (visible) {
                lastFrameMs = SystemClock.elapsedRealtime()
                scheduleNext(immediate = true)
            } else {
                handler.removeCallbacks(drawTick)
                lastFrameMs = 0L
            }
        }

        override fun onSurfaceDestroyed(holder: SurfaceHolder) {
            visible = false
            handler.removeCallbacks(drawTick)
            super.onSurfaceDestroyed(holder)
        }

        override fun onDestroy() {
            visible = false
            handler.removeCallbacks(drawTick)
            if (NowPlaying.onLiveChange === liveListener) NowPlaying.onLiveChange = null
            cachedPrepared?.recycle()
            cachedPrepared = null
            cachedPrepKey = null
            cachedStatic?.recycle()
            cachedStatic = null
            cachedStaticKey = null
            cachedFallback?.recycle()
            cachedFallback = null
            super.onDestroy()
        }

        private fun scheduleNext(immediate: Boolean) {
            handler.removeCallbacks(drawTick)
            if (!visible) return
            if (immediate) handler.post(drawTick) else handler.postDelayed(drawTick, FRAME_DELAY_MS)
        }

        /** Returns true if we should continue animating frames. */
        private fun drawFrame(): Boolean {
            val holder = surfaceHolder ?: return false
            val ctx = applicationContext
            val enabled = Prefs.screenEnabled(ctx, isLock = false)
            val playing = NowPlaying.isPlaying
            val art = NowPlaying.art
            val title = NowPlaying.title
            val artist = NowPlaying.artist ?: ""
            val effect = Prefs.effect(ctx)
            val isAnimatedEffect =
                effect == WallpaperMaker.EFFECT_CD || effect == WallpaperMaker.EFFECT_CASSETTE
            val showMusic = enabled && playing && art != null && !art.isRecycled && title != null

            val now = SystemClock.elapsedRealtime()
            val shouldSpin = showMusic && isAnimatedEffect
            if (shouldSpin) {
                if (lastFrameMs > 0L) {
                    val dtSec = ((now - lastFrameMs).coerceIn(0L, 120L)) / 1000f
                    spinDeg = (spinDeg + dtSec * SPIN_DEG_PER_SEC) % 360f
                }
                lastFrameMs = now
            } else {
                lastFrameMs = 0L
            }

            var canvas: Canvas? = null
            try {
                canvas = holder.lockCanvas() ?: return shouldSpin
                val w = canvas.width
                val h = canvas.height
                if (w <= 0 || h <= 0) return shouldSpin

                if (!showMusic) {
                    drawFallback(canvas, ctx, w, h)
                    return false
                }

                val layout = WallpaperMaker.readLayout(ctx, isLock = false)
                val showText = Prefs.showText(ctx, isLock = false)

                if (isAnimatedEffect) {
                    val prep = obtainPrepared(ctx, art!!, layout, needBlur = true)
                    WallpaperMaker.renderAnimatedFrame(
                        canvas, prep, title!!, artist, w, h, effect, layout, showText,
                        spinDeg = spinDeg, tapeProgress = NowPlaying.progressFraction()
                    )
                } else {
                    val staticKey =
                        "${System.identityHashCode(art)}:${art!!.width}x${art.height}|$title|$artist|" +
                            "$effect|${Prefs.style(ctx, false)}|$showText|${Prefs.autoColors(ctx, false)}|" +
                            "${layout.artSize}|${layout.rotation}|${layout.artX},${layout.artY}|" +
                            "${layout.bgX},${layout.bgY}|${layout.textX},${layout.textY}|" +
                            "${layout.textAlign}|${layout.textColorMode}|${layout.textShadow}|" +
                            "${layout.textSize}|${layout.blurStrength}|${w}x$h"
                    val frame = if (staticKey == cachedStaticKey && cachedStatic != null && !cachedStatic!!.isRecycled) {
                        cachedStatic!!
                    } else {
                        val needBlur = WallpaperMaker.needsSharedBlur(effect)
                        val prep = obtainPrepared(ctx, art, layout, needBlur = needBlur)
                        cachedStatic?.recycle()
                        WallpaperMaker.buildHome(
                            ctx, prep, title!!, artist, effect, layout, isLock = false
                        ).also {
                            cachedStatic = it
                            cachedStaticKey = staticKey
                        }
                    }
                    canvas.drawBitmap(frame, null, Rect(0, 0, w, h), blitPaint)
                }
            } catch (_: Throwable) {
                return false
            } finally {
                if (canvas != null) {
                    try {
                        holder.unlockCanvasAndPost(canvas)
                    } catch (_: Throwable) {
                    }
                }
            }
            return shouldSpin
        }

        private fun obtainPrepared(
            ctx: android.content.Context,
            art: Bitmap,
            layout: WallpaperMaker.Layout,
            needBlur: Boolean
        ): WallpaperMaker.Prepared {
            val key = if (needBlur) {
                "${System.identityHashCode(art)}:${art.width}x${art.height}:1:${layout.bgX}:${layout.bgY}:${layout.blurStrength}"
            } else {
                "${System.identityHashCode(art)}:${art.width}x${art.height}:0"
            }
            val existing = cachedPrepared
            if (key == cachedPrepKey && existing != null && !existing.art.isRecycled) {
                return existing
            }
            existing?.recycle()
            return WallpaperMaker.prepare(ctx, art, layout, needBlur = needBlur).also {
                cachedPrepared = it
                cachedPrepKey = key
            }
        }

        private fun drawFallback(canvas: Canvas, ctx: android.content.Context, w: Int, h: Int) {
            val file = File(ctx.filesDir, CropWallpaperActivity.croppedFileName(isLock = false))
            if (file.exists()) {
                val mtime = file.lastModified()
                if (mtime != cachedFallbackMtime || cachedFallback == null || cachedFallback!!.isRecycled) {
                    cachedFallback?.recycle()
                    val raw = BitmapFactory.decodeFile(file.path)
                    cachedFallback = if (raw != null) {
                        val fitted = WallpaperMaker.fitToScreen(ctx, raw)
                        if (fitted !== raw) raw.recycle()
                        fitted
                    } else null
                    cachedFallbackMtime = mtime
                }
                val fb = cachedFallback
                if (fb != null && !fb.isRecycled) {
                    canvas.drawBitmap(fb, null, Rect(0, 0, w, h), blitPaint)
                    return
                }
            } else {
                cachedFallback?.recycle()
                cachedFallback = null
                cachedFallbackMtime = -1L
            }
            canvas.drawColor(Color.parseColor("#0F0F14"))
        }
    }

    companion object {
        private const val FRAME_DELAY_MS = 33L // ~30 fps smooth animation
        private const val SPIN_DEG_PER_SEC = 36f // 1 full turn every 10 seconds
    }
}
