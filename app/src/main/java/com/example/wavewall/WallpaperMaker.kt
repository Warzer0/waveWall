package com.example.wavewall

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.SweepGradient
import android.graphics.Typeface
import android.os.Build
import android.text.TextPaint
import android.text.TextUtils
import android.util.DisplayMetrics
import android.view.WindowManager
import java.util.Random
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

object WallpaperMaker {

    const val EFFECT_DEFAULT = 0
    const val EFFECT_BLUR = 1
    const val EFFECT_SQUARE = 2
    const val EFFECT_COVER_CARD = 3
    const val EFFECT_GLASS_CARD = 4
    const val EFFECT_CD = 5
    const val EFFECT_ZOOM = 6
    const val EFFECT_STRETCH = 7
    const val EFFECT_SOFT_FADE = 8

    const val STYLE_BLUR = 0
    const val STYLE_SOLID = 1
    const val STYLE_GRADIENT = 2
    const val STYLE_ART = 3

    // Your original Default look keeps its own darkness
    private const val DEFAULT_DARKEN = 110

    // Smooth blur for the new effects: bigger number = softer. Darkness: bigger = darker.
    private const val BLUR_RADIUS = 22
    private const val BLUR_DARKEN = 60

    // Soft Fade effect: keeps the blurred background rich and vibrant behind the faded cover
    private const val SOFT_FADE_DARKEN = 20

    // Zoom Blur option only: ZOOM_STEP bigger = longer streaks, ZOOM_DARKEN bigger = darker
    private const val ZOOM_STEPS = 10
    private const val ZOOM_STEP = 0.04f
    private const val ZOOM_DARKEN = 28

    /** User-adjustable layout offsets (-100..100, 0 = default center) and text/blur styling. */
    data class Layout(
        val artX: Int = 0,
        val artY: Int = 0,
        val bgX: Int = 0,
        val bgY: Int = 0,
        val textX: Int = 0,
        val textY: Int = 0,
        val textAlign: Int = Prefs.TEXT_ALIGN_CENTER,
        val textColorMode: Int = Prefs.TEXT_COLOR_AUTO,
        val textShadow: Boolean = true,
        val textSize: Int = Prefs.TEXT_SIZE_DEFAULT,
        val blurStrength: Int = Prefs.BLUR_DEFAULT
    )

    fun readLayout(context: Context, isLock: Boolean = false) = Layout(
        artX = Prefs.artOffsetX(context, isLock),
        artY = Prefs.artOffsetY(context, isLock),
        bgX = Prefs.bgOffsetX(context, isLock),
        bgY = Prefs.bgOffsetY(context, isLock),
        textX = Prefs.textOffsetX(context, isLock),
        textY = Prefs.textOffsetY(context, isLock),
        textAlign = Prefs.textAlign(context, isLock),
        textColorMode = Prefs.textColorMode(context, isLock),
        textShadow = Prefs.textShadow(context, isLock),
        textSize = Prefs.textSize(context, isLock),
        blurStrength = Prefs.blurStrength(context, isLock)
    )

    /** True for effects that render the shared pre-blurred full-screen background bitmap. */
    fun needsSharedBlur(effect: Int) =
        effect == EFFECT_BLUR || effect == EFFECT_SQUARE ||
            effect == EFFECT_COVER_CARD || effect == EFFECT_GLASS_CARD ||
            effect == EFFECT_CD

    fun needsSharedBlurForLock(lockChoice: Int) = when (lockChoice) {
        0 -> true
        6 -> false // Classic / Default
        7 -> false // Zoom Blur
        8 -> false // Edge Stretch
        9 -> false // Soft Fade
        else -> needsSharedBlur(lockChoice)
    }

    private fun artDx(w: Int, layout: Layout) = (layout.artX / 100f) * (w * 0.5f)
    private fun artDy(h: Int, layout: Layout) = (layout.artY / 100f) * (h * 0.4f)
    private fun textDx(w: Int, layout: Layout) = (layout.textX / 100f) * (w * 0.45f)
    private fun textDy(h: Int, layout: Layout) = (layout.textY / 100f) * (h * 0.4f)

    private fun paintAlign(align: Int) = when (align) {
        Prefs.TEXT_ALIGN_LEFT -> Paint.Align.LEFT
        Prefs.TEXT_ALIGN_RIGHT -> Paint.Align.RIGHT
        else -> Paint.Align.CENTER
    }

    private fun alignedTextX(left: Float, right: Float, align: Int) = when (align) {
        Prefs.TEXT_ALIGN_LEFT -> left
        Prefs.TEXT_ALIGN_RIGHT -> right
        else -> (left + right) / 2f
    }

    private fun applyTextShadow(paint: TextPaint, w: Int, isDarkText: Boolean, enabled: Boolean) {
        if (enabled) {
            val shadowColor = if (isDarkText) Color.argb(110, 255, 255, 255) else Color.argb(185, 0, 0, 0)
            paint.setShadowLayer(w * 0.012f, 0f, w * 0.004f, shadowColor)
        } else {
            paint.clearShadowLayer()
        }
    }

    private fun regionLuminance(bmp: Bitmap, rect: RectF): Double {
        val x0 = rect.left.toInt().coerceIn(0, bmp.width - 1)
        val x1 = rect.right.toInt().coerceIn(x0, bmp.width - 1)
        val y0 = rect.top.toInt().coerceIn(0, bmp.height - 1)
        val y1 = rect.bottom.toInt().coerceIn(y0, bmp.height - 1)
        val cols = 10
        val rows = 4
        var sum = 0.0
        var count = 0
        for (ry in 0 until rows) {
            val y = y0 + ((y1 - y0) * ry) / max(1, rows - 1)
            for (rx in 0 until cols) {
                val x = x0 + ((x1 - x0) * rx) / max(1, cols - 1)
                sum += luminance(bmp.getPixel(x, y))
                count++
            }
        }
        return if (count > 0) sum / count else 0.0
    }

    private fun drawOverlayText(
        canvas: Canvas, out: Bitmap, title: String, artist: String,
        w: Int, h: Int, anchorLeft: Float, anchorRight: Float, baseTitleY: Float,
        layout: Layout
    ) {
        val align = paintAlign(layout.textAlign)
        val textScale = layout.textSize / 100f
        val titleSize = w * 0.055f * textScale
        val artistSize = w * 0.04f * textScale
        val maxWidth = max(1f, anchorRight - anchorLeft)
        val tx = alignedTextX(anchorLeft, anchorRight, layout.textAlign) + textDx(w, layout)
        val titleY = baseTitleY + textDy(h, layout)
        val artistY = titleY + titleSize * 1.28f

        val sampleRect = RectF(
            anchorLeft + textDx(w, layout),
            titleY - titleSize,
            anchorRight + textDx(w, layout),
            artistY + artistSize * 0.4f
        )
        val isDarkText = when (layout.textColorMode) {
            Prefs.TEXT_COLOR_LIGHT -> false
            Prefs.TEXT_COLOR_DARK -> true
            else -> regionLuminance(out, sampleRect) > 0.58
        }
        val titleColor = if (isDarkText) 0xFF141418.toInt() else Color.WHITE
        val artistColor = if (isDarkText) 0xFF2E2E36.toInt() else Color.WHITE

        val titlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = titleColor
            textSize = titleSize
            typeface = Typeface.DEFAULT_BOLD
            textAlign = align
        }
        applyTextShadow(titlePaint, w, isDarkText, layout.textShadow)

        val artistPaint = TextPaint(titlePaint).apply {
            color = artistColor
            textSize = artistSize
            typeface = Typeface.DEFAULT
            alpha = if (isDarkText) 220 else 215
        }
        applyTextShadow(artistPaint, w, isDarkText, layout.textShadow)

        canvas.drawText(
            TextUtils.ellipsize(title, titlePaint, maxWidth, TextUtils.TruncateAt.END).toString(),
            tx, titleY, titlePaint
        )
        canvas.drawText(
            TextUtils.ellipsize(artist, artistPaint, maxWidth, TextUtils.TruncateAt.END).toString(),
            tx, artistY, artistPaint
        )
    }

    /** Enhanced art plus an optional smooth blurred full-screen background, shared by home and lock. */
    class Prepared(val art: Bitmap, val blur: Bitmap?, private val ownsArt: Boolean) {
        fun recycle() {
            if (ownsArt && !art.isRecycled) art.recycle()
            if (blur != null && !blur.isRecycled) blur.recycle()
        }
    }

    private fun smoothPaint() = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

    private fun screenSize(context: Context): Pair<Int, Int> {
        val wm = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val w: Int
        val h: Int
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val bounds = wm.maximumWindowMetrics.bounds
            w = bounds.width()
            h = bounds.height()
        } else {
            val dm = DisplayMetrics()
            @Suppress("DEPRECATION")
            wm.defaultDisplay.getRealMetrics(dm)
            w = dm.widthPixels
            h = dm.heightPixels
        }
        return if (w > 0 && h > 0) w to h else {
            val dm = context.resources.displayMetrics
            dm.widthPixels to dm.heightPixels
        }
    }

    /** Used by WallpaperController to scale your saved original wallpapers to the screen. */
    fun fitToScreen(context: Context, src: Bitmap): Bitmap {
        val (w, h) = screenSize(context)
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        drawCenterCrop(
            Canvas(out), src,
            RectF(0f, 0f, w.toFloat(), h.toFloat()),
            smoothPaint()
        )
        return out
    }

    fun prepare(
        context: Context,
        artIn: Bitmap,
        layout: Layout = readLayout(context),
        needBlur: Boolean = true
    ): Prepared {
        val (w, h) = screenSize(context)
        val base = if (artIn.config == Bitmap.Config.HARDWARE)
            (artIn.copy(Bitmap.Config.ARGB_8888, false) ?: artIn) else artIn
        val enhanced = enhance(base, min(w, 1440))
        if (base !== artIn && enhanced !== base) base.recycle()
        val blur = if (needBlur) makeBlur(enhanced, w, h, layout.bgX, layout.bgY) else null
        return Prepared(enhanced, blur, enhanced !== artIn)
    }

    /** Reuses enhanced artwork from [base] with a freshly positioned blurred background. */
    fun withBlur(context: Context, base: Prepared, bgX: Int, bgY: Int): Prepared {
        val (w, h) = screenSize(context)
        return Prepared(base.art, makeBlur(base.art, w, h, bgX, bgY), ownsArt = false)
    }

    /** Single-call version: the home screen wallpaper. */
    fun build(context: Context, artIn: Bitmap, title: String, artist: String): Bitmap {
        val layout = readLayout(context, isLock = false)
        val effect = Prefs.effect(context)
        val p = prepare(context, artIn, layout, needBlur = needsSharedBlur(effect))
        try {
            return buildHome(context, p, title, artist, effect, layout, isLock = false)
        } finally {
            p.recycle()
        }
    }

    fun buildHome(
        context: Context, p: Prepared, title: String, artist: String,
        effect: Int = Prefs.effect(context),
        layout: Layout = readLayout(context, isLock = false),
        isLock: Boolean = false
    ): Bitmap {
        val (w, h) = screenSize(context)
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val dx = artDx(w, layout)
        val dy = artDy(h, layout)
        val showText = Prefs.showText(context, isLock)

        when (effect) {
            EFFECT_BLUR -> {
                drawBackground(canvas, p, w, h)
                // album art in the middle, with soft edges that melt into the blur
                val size = w * 0.86f
                val left = (w - size) / 2f + dx
                val top = h * 0.29f + dy
                drawFeatheredArt(canvas, p.art, RectF(left, top, left + size, top + size), size * 0.07f)
                if (showText) {
                    val textPad = w * 0.08f
                    drawOverlayText(
                        canvas, out, title, artist, w, h,
                        max(textPad, left), min(w - textPad, left + size),
                        min(top + size + w * 0.08f, h * 0.86f), layout
                    )
                }
            }

            EFFECT_SQUARE -> {
                drawBackground(canvas, p, w, h)
                val size = w * 0.78f
                val left = (w - size) / 2f + dx
                val top = h * 0.29f + dy
                drawRoundedArt(canvas, p.art, RectF(left, top, left + size, top + size), w * 0.04f)
                if (showText) {
                    drawOverlayText(
                        canvas, out, title, artist, w, h,
                        left, left + size,
                        min(top + size + w * 0.10f, h * 0.86f), layout
                    )
                }
            }

            EFFECT_COVER_CARD -> {
                drawBackground(canvas, p, w, h)
                drawCard(context, canvas, out, p.art, title, artist, w, h, false, layout, isLock)
            }

            EFFECT_GLASS_CARD -> {
                drawBackground(canvas, p, w, h)
                drawCard(context, canvas, out, p.art, title, artist, w, h, true, layout, isLock)
            }

            EFFECT_CD -> {
                drawBackground(canvas, p, w, h)
                drawCd(canvas, p, w, h, layout)
                if (showText) {
                    val d = w * 0.52f
                    val cy = h * 0.29f + d / 2f + dy
                    drawOverlayText(
                        canvas, out, title, artist, w, h,
                        w * 0.11f, w * 0.89f,
                        min(cy + d / 2f + w * 0.10f, h * 0.86f), layout
                    )
                }
            }

            EFFECT_ZOOM -> {
                val size = w * 0.78f
                val left = (w - size) / 2f + dx
                val top = h * 0.29f + dy
                val zoomBg = makeZoomBg(
                    p.art, w, h, left + size / 2f, top + size / 2f, layout.bgX, layout.bgY
                )
                try {
                    canvas.drawBitmap(zoomBg, null, Rect(0, 0, w, h), smoothPaint())
                    canvas.drawColor(Color.argb(ZOOM_DARKEN, 0, 0, 0))
                } finally {
                    zoomBg.recycle()
                }
                drawRoundedArt(canvas, p.art, RectF(left, top, left + size, top + size), w * 0.04f)
                if (showText) {
                    drawOverlayText(
                        canvas, out, title, artist, w, h,
                        left, left + size,
                        min(top + size + w * 0.10f, h * 0.86f), layout
                    )
                }
            }

            EFFECT_STRETCH -> {
                val coverRect = drawStretch(canvas, p.art, w, h, layout)
                if (showText) {
                    drawOverlayText(
                        canvas, out, title, artist, w, h,
                        w * 0.08f, w * 0.92f,
                        min(coverRect.bottom + w * 0.08f, h * 0.84f), layout
                    )
                }
            }

            EFFECT_SOFT_FADE -> {
                val coverRect = drawSoftFade(canvas, p.art, w, h, layout)
                if (showText) {
                    drawOverlayText(
                        canvas, out, title, artist, w, h,
                        w * 0.08f, w * 0.92f,
                        min(coverRect.bottom + w * 0.04f, h * 0.84f), layout
                    )
                }
            }

            else -> drawDefault(context, canvas, out, p.art, title, artist, w, h, layout, isLock)
        }
        return out
    }

    /** Lock screen: your chosen lock effect. The default is the smooth blur with a big square cover. */
    fun buildLock(
        context: Context, p: Prepared, title: String, artist: String,
        layout: Layout = readLayout(context, isLock = true)
    ): Bitmap {
        val choice = Prefs.lockEffect(context)
        if (choice != 0) {
            // lock chips: 1-5 same as home, 6 = Classic (Default look), 7 = Zoom Blur, 8 = Edge Stretch, 9 = Soft Fade
            val effect = when (choice) {
                6 -> EFFECT_DEFAULT
                7 -> EFFECT_ZOOM
                8 -> EFFECT_STRETCH
                9 -> EFFECT_SOFT_FADE
                else -> choice
            }
            return buildHome(context, p, title, artist, effect, layout, isLock = true)
        }

        val (w, h) = screenSize(context)
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)

        drawBackground(canvas, p, w, h)

        val size = w * 0.85f
        val left = (w - size) / 2f + artDx(w, layout)
        val top = h * 0.25f + artDy(h, layout)
        drawRoundedArt(canvas, p.art, RectF(left, top, left + size, top + size), w * 0.025f)
        if (Prefs.showText(context, isLock = true)) {
            val textPad = w * 0.08f
            drawOverlayText(
                canvas, out, title, artist, w, h,
                max(textPad, left), min(w - textPad, left + size),
                min(top + size + w * 0.09f, h * 0.86f), layout
            )
        }
        return out
    }

    // ---------------------------------------------------------------- default (your original look)

    private fun drawDefault(
        context: Context, canvas: Canvas, out: Bitmap, art: Bitmap,
        title: String, artist: String, w: Int, h: Int, layout: Layout, isLock: Boolean
    ) {
        val style = Prefs.style(context, isLock)
        val showText = Prefs.showText(context, isLock)
        val auto = Prefs.autoColors(context, isLock)
        val paint = smoothPaint()
        val full = RectF(0f, 0f, w.toFloat(), h.toFloat())

        var drawArt = true

        when (style) {
            STYLE_SOLID, STYLE_GRADIENT -> {
                val base = if (auto) dominantColor(art) else 0xFF16161C.toInt()
                if (style == STYLE_SOLID) {
                    canvas.drawColor(base)
                } else {
                    val p = Paint()
                    p.shader = LinearGradient(
                        0f, 0f, 0f, h.toFloat(), base, darken(base, 0.35f), Shader.TileMode.CLAMP
                    )
                    canvas.drawRect(full, p)
                }
            }

            STYLE_ART -> {
                drawCenterCrop(canvas, art, full, paint, layout.bgX.toFloat(), layout.bgY.toFloat())
                drawArt = false
                if (showText) {
                    val scrim = Paint()
                    scrim.shader = LinearGradient(
                        0f, h * 0.60f, 0f, h.toFloat(), Color.TRANSPARENT,
                        Color.argb(210, 0, 0, 0), Shader.TileMode.CLAMP
                    )
                    canvas.drawRect(0f, h * 0.60f, w.toFloat(), h.toFloat(), scrim)
                }
            }

            else -> {
                val tiny = Bitmap.createScaledBitmap(art, 16, 16, true)
                drawCenterCrop(canvas, tiny, full, paint, layout.bgX.toFloat(), layout.bgY.toFloat())
                if (tiny !== art) tiny.recycle()
                canvas.drawColor(Color.argb(DEFAULT_DARKEN, 0, 0, 0))
            }
        }

        val size = (w * 0.78f).toInt()
        val left = (w - size) / 2f + artDx(w, layout)
        val top = h * 0.30f + artDy(h, layout)
        val rect = RectF(left, top, left + size, top + size)

        if (drawArt) {
            canvas.save()
            val clip = Path().apply {
                addRoundRect(rect, w * 0.04f, w * 0.04f, Path.Direction.CW)
            }
            canvas.clipPath(clip)
            canvas.drawBitmap(art, null, rect, paint)
            canvas.restore()
        }

        if (showText) {
            val align = paintAlign(layout.textAlign)
            val textScale = layout.textSize / 100f
            val titleSize = w * 0.055f * textScale
            val artistSize = w * 0.04f * textScale
            val maxWidth = if (drawArt) size.toFloat() else w * 0.84f
            val anchorLeft = if (drawArt) rect.left else w * 0.08f
            val anchorRight = if (drawArt) rect.right else w * 0.92f
            val tx = alignedTextX(anchorLeft, anchorRight, layout.textAlign) + textDx(w, layout)
            val baseTitleY = if (drawArt) rect.bottom + w * 0.1f else h * 0.86f
            val titleY = baseTitleY + textDy(h, layout)
            val artistY = titleY + titleSize * 1.28f

            val sampleRect = RectF(
                anchorLeft + textDx(w, layout),
                titleY - titleSize,
                anchorRight + textDx(w, layout),
                artistY + artistSize * 0.4f
            )
            val isDarkText = when (layout.textColorMode) {
                Prefs.TEXT_COLOR_LIGHT -> false
                Prefs.TEXT_COLOR_DARK -> true
                else -> regionLuminance(out, sampleRect) > 0.58
            }
            val titleColor = if (isDarkText) 0xFF141418.toInt() else Color.WHITE
            val artistColor = if (isDarkText) 0xFF2E2E36.toInt() else Color.WHITE

            val titlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = titleColor
                textSize = titleSize
                typeface = Typeface.DEFAULT_BOLD
                textAlign = align
            }
            applyTextShadow(titlePaint, w, isDarkText, layout.textShadow)

            val artistPaint = TextPaint(titlePaint).apply {
                color = artistColor
                textSize = artistSize
                typeface = Typeface.DEFAULT
                alpha = if (isDarkText) 220 else 215
            }
            applyTextShadow(artistPaint, w, isDarkText, layout.textShadow)

            canvas.drawText(
                TextUtils.ellipsize(title, titlePaint, maxWidth, TextUtils.TruncateAt.END).toString(),
                tx, titleY, titlePaint
            )
            canvas.drawText(
                TextUtils.ellipsize(artist, artistPaint, maxWidth, TextUtils.TruncateAt.END).toString(),
                tx, artistY, artistPaint
            )
        }
    }

    // ---------------------------------------------------------------- cards

    private fun drawCard(
        context: Context, canvas: Canvas, out: Bitmap, art: Bitmap, title: String, artist: String,
        w: Int, h: Int, glass: Boolean, layout: Layout, isLock: Boolean
    ) {
        val showText = Prefs.showText(context, isLock)
        val cw = w * 0.78f
        val left = (w - cw) / 2f + artDx(w, layout)
        val top = h * 0.29f + artDy(h, layout)
        val ch = if (showText) h * 0.43f else cw
        val card = RectF(left, top, left + cw, top + ch)
        val radius = cw * 0.07f
        val pad = cw * 0.06f
        val path = Path().apply { addRoundRect(card, radius, radius, Path.Direction.CW) }
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)

        if (glass) {
            paint.style = Paint.Style.FILL
            paint.shader = LinearGradient(
                0f, top, 0f, top + ch,
                Color.argb(90, 255, 255, 255), Color.argb(40, 255, 255, 255),
                Shader.TileMode.CLAMP
            )
            canvas.drawPath(path, paint)
            paint.shader = null

            // subtle grain
            canvas.save()
            canvas.clipPath(path)
            val gp = Paint(Paint.ANTI_ALIAS_FLAG)
            gp.strokeCap = Paint.Cap.ROUND
            gp.strokeWidth = max(1.5f, w * 0.0018f)
            val rnd = Random(11)
            val count = (cw * ch / 1400f).toInt()
            for (i in 0 until count) {
                val x = left + rnd.nextFloat() * cw
                val y = top + rnd.nextFloat() * ch
                val a = 18 + rnd.nextInt(34)
                gp.color = if (rnd.nextBoolean()) Color.argb(a, 255, 255, 255) else Color.argb(a, 0, 0, 0)
                canvas.drawPoint(x, y, gp)
            }
            canvas.restore()

            // thin light border
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = max(2f, w * 0.003f)
            paint.color = Color.argb(125, 255, 255, 255)
            canvas.drawPath(path, paint)
        } else {
            paint.style = Paint.Style.FILL
            paint.color = Color.argb(205, 224, 224, 229)
            canvas.drawPath(path, paint)
        }

        val textH = if (showText) cw * 0.24f else pad
        val artSize = min(cw - 2f * pad, ch - pad - textH)
        val artLeft = left + (cw - artSize) / 2f
        val artTop = if (showText) top + pad else top + (ch - artSize) / 2f
        val artRect = RectF(artLeft, artTop, artLeft + artSize, artTop + artSize)
        drawRoundedArt(canvas, art, artRect, cw * 0.045f)

        if (!showText) return

        val maxW = cw - 2f * pad
        val align = paintAlign(layout.textAlign)
        val textScale = layout.textSize / 100f
        val tx = alignedTextX(left + pad, left + cw - pad, layout.textAlign) + textDx(w, layout)
        val titleSize = cw * 0.062f * textScale
        val artistSize = cw * 0.045f * textScale
        val titleY = artRect.bottom + titleSize * 1.35f + textDy(h, layout)
        val artistY = titleY + artistSize * 1.45f

        val sampleRect = RectF(
            left + pad + textDx(w, layout),
            titleY - titleSize,
            left + cw - pad + textDx(w, layout),
            artistY + artistSize * 0.4f
        )
        val isDarkText = when (layout.textColorMode) {
            Prefs.TEXT_COLOR_LIGHT -> false
            Prefs.TEXT_COLOR_DARK -> true
            else -> if (glass) regionLuminance(out, sampleRect) > 0.58 else true
        }
        val titleColor = if (isDarkText) 0xFF1C1C21.toInt() else Color.WHITE
        val artistColor = if (isDarkText) 0xFF4B4B54.toInt() else Color.argb(215, 255, 255, 255)

        val titlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = titleColor
            textSize = titleSize
            typeface = Typeface.DEFAULT_BOLD
            textAlign = align
        }
        applyTextShadow(titlePaint, w, isDarkText, layout.textShadow)

        val artistPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = artistColor
            textSize = artistSize
            typeface = Typeface.DEFAULT
            textAlign = align
        }
        applyTextShadow(artistPaint, w, isDarkText, layout.textShadow)

        canvas.drawText(
            TextUtils.ellipsize(title, titlePaint, maxW, TextUtils.TruncateAt.END).toString(),
            tx, titleY, titlePaint
        )
        canvas.drawText(
            TextUtils.ellipsize(artist, artistPaint, maxW, TextUtils.TruncateAt.END).toString(),
            tx, artistY, artistPaint
        )
    }

    // ---------------------------------------------------------------- spinning CD (static, tilted)

    private fun drawCd(canvas: Canvas, p: Prepared, w: Int, h: Int, layout: Layout) {
        val d = w * 0.52f
        val r = d / 2f
        val cx = w / 2f + artDx(w, layout)
        val cy = h * 0.29f + r + artDy(h, layout)
        val artR = r * 0.55f
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)

        canvas.save()
        canvas.rotate(-14f, cx, cy)

        // black disc
        paint.style = Paint.Style.FILL
        paint.color = 0xFF0A0A0C.toInt()
        canvas.drawCircle(cx, cy, r, paint)

        // grooves
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = max(1f, w * 0.0012f)
        paint.color = Color.argb(26, 255, 255, 255)
        for (k in 0..5) canvas.drawCircle(cx, cy, r * (0.64f + 0.055f * k), paint)

        // vinyl sheen
        paint.style = Paint.Style.FILL
        paint.shader = SweepGradient(
            cx, cy,
            intArrayOf(
                Color.argb(0, 255, 255, 255), Color.argb(48, 255, 255, 255),
                Color.argb(0, 255, 255, 255), Color.argb(0, 255, 255, 255),
                Color.argb(48, 255, 255, 255), Color.argb(0, 255, 255, 255),
                Color.argb(0, 255, 255, 255)
            ),
            floatArrayOf(0f, 0.12f, 0.25f, 0.5f, 0.62f, 0.75f, 1f)
        )
        canvas.drawCircle(cx, cy, r, paint)
        paint.shader = null

        // album art in a circle
        canvas.save()
        val circle = Path().apply { addCircle(cx, cy, artR, Path.Direction.CW) }
        canvas.clipPath(circle)
        drawCenterCrop(canvas, p.art, RectF(cx - artR, cy - artR, cx + artR, cy + artR), smoothPaint())
        canvas.restore()

        // thin white ring around the art
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = max(3f, w * 0.005f)
        paint.color = Color.argb(230, 255, 255, 255)
        canvas.drawCircle(cx, cy, artR, paint)

        canvas.restore()

        // small hole in the middle (the blurred background shows through)
        val holeR = r * 0.07f
        canvas.save()
        canvas.clipPath(Path().apply { addCircle(cx, cy, holeR, Path.Direction.CW) })
        drawBackground(canvas, p, w, h)
        canvas.restore()
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 2f
        paint.color = Color.argb(200, 0, 0, 0)
        canvas.drawCircle(cx, cy, holeR, paint)
    }

    // ---------------------------------------------------------------- zoom blur (separate option)

    /**
     * Zoom blur: the cover (cropped to the screen) is drawn several times, each copy a bit
     * bigger around the center, and the copies are averaged. Detail gets smeared outward in
     * straight lines from the middle. Built at 1/3 size for speed, then enlarged.
     */
    private fun makeZoomBg(
        art: Bitmap, w: Int, h: Int, centerX: Float, centerY: Float, bgX: Int, bgY: Int
    ): Bitmap {
        val bw = max(w / 3, 90)
        val bh = max(h / 3, 180)

        val base = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888)
        drawCenterCrop(
            Canvas(base), art, RectF(0f, 0f, bw.toFloat(), bh.toFloat()),
            smoothPaint(), bgX.toFloat(), bgY.toFloat()
        )

        val out = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        val px = centerX * bw / w
        val py = centerY * bh / h
        val p = Paint(Paint.FILTER_BITMAP_FLAG)

        for (i in 0..ZOOM_STEPS) {
            p.alpha = 255 / (i + 1)
            val s = 1f + i * ZOOM_STEP
            c.save()
            c.scale(s, s, px, py)
            c.drawBitmap(base, 0f, 0f, p)
            c.restore()
        }
        base.recycle()

        // tiny blur to smooth the steps between the copies
        StackBlur.blur(out, 2)
        return out
    }

    // ---------------------------------------------------------------- edge stretch

    /**
     * Builds a lightweight quarter-res backdrop anchored directly to the moved cover rectangle
     * by stretching its edge strips outward (so moving the cover moves everything around it
     * with zero blank borders), then blurs it with [blurRadius].
     */
    private fun makeEdgeBackdrop(
        art: Bitmap, w: Int, h: Int, coverRect: RectF, stripFrac: Float, blurRadius: Int
    ): Bitmap {
        val bw = max(w / 4, 48)
        val bh = max(h / 4, 96)
        val sw = art.width
        val sh = art.height
        val cropScale = max(coverRect.width() / sw, coverRect.height() / sh)
        val cw = coverRect.width() / cropScale
        val ch = coverRect.height() / cropScale
        val sx = ((sw - cw) / 2f).toInt().coerceIn(0, max(0, sw - 1))
        val sy = ((sh - ch) / 2f).toInt().coerceIn(0, max(0, sh - 1))
        val sRight = (sx + cw).roundToInt().coerceIn(sx + 1, sw)
        val sBottom = (sy + ch).roundToInt().coerceIn(sy + 1, sh)
        val stripW = max(2, ((sRight - sx) * stripFrac).roundToInt()).coerceAtMost(sRight - sx)
        val stripH = max(2, ((sBottom - sy) * stripFrac).roundToInt()).coerceAtMost(sBottom - sy)

        val lB = (coverRect.left * bw / w).coerceIn(0f, bw.toFloat())
        val rB = (coverRect.right * bw / w).coerceIn(0f, bw.toFloat())
        val tB = (coverRect.top * bh / h).coerceIn(0f, bh.toFloat())
        val bB = (coverRect.bottom * bh / h).coerceIn(0f, bh.toFloat())

        val bg = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888)
        val bc = Canvas(bg)
        val bp = smoothPaint()
        val bwF = bw.toFloat()
        val bhF = bh.toFloat()

        // Center cover region
        if (rB > lB && bB > tB) {
            bc.drawBitmap(art, Rect(sx, sy, sRight, sBottom), RectF(lB, tB, rB, bB), bp)
        }
        // Top & bottom stretched bands
        if (rB > lB && tB > 0f) {
            bc.drawBitmap(art, Rect(sx, sy, sRight, sy + stripH), RectF(lB, 0f, rB, tB), bp)
        }
        if (rB > lB && bB < bhF) {
            bc.drawBitmap(art, Rect(sx, sBottom - stripH, sRight, sBottom), RectF(lB, bB, rB, bhF), bp)
        }
        // Left & right stretched bands (if moved horizontally)
        if (bB > tB && lB > 0f) {
            bc.drawBitmap(art, Rect(sx, sy, sx + stripW, sBottom), RectF(0f, tB, lB, bB), bp)
        }
        if (bB > tB && rB < bwF) {
            bc.drawBitmap(art, Rect(sRight - stripW, sy, sRight, sBottom), RectF(rB, tB, bwF, bB), bp)
        }
        // Corner fills (only when shifted on both axes)
        if (lB > 0f && tB > 0f) {
            bc.drawBitmap(art, Rect(sx, sy, sx + stripW, sy + stripH), RectF(0f, 0f, lB, tB), bp)
        }
        if (rB < bwF && tB > 0f) {
            bc.drawBitmap(art, Rect(sRight - stripW, sy, sRight, sy + stripH), RectF(rB, 0f, bwF, tB), bp)
        }
        if (lB > 0f && bB < bhF) {
            bc.drawBitmap(art, Rect(sx, sBottom - stripH, sx + stripW, sBottom), RectF(0f, bB, lB, bhF), bp)
        }
        if (rB < bwF && bB < bhF) {
            bc.drawBitmap(art, Rect(sRight - stripW, sBottom - stripH, sRight, sBottom), RectF(rB, bB, bwF, bhF), bp)
        }

        if (blurRadius >= 1) StackBlur.blur(bg, blurRadius)
        return bg
    }

    private fun drawStretch(canvas: Canvas, art: Bitmap, w: Int, h: Int, layout: Layout): RectF {
        val size = min(w, h).toFloat()
        val left = (w - size) / 2f + artDx(w, layout)
        val top = (h - size) / 2f + artDy(h, layout)
        val coverRect = RectF(left, top, left + size, top + size)
        val blurRadius = (layout.blurStrength * 24 / 100f).roundToInt()

        val bg = makeEdgeBackdrop(art, w, h, coverRect, stripFrac = 0.02f, blurRadius = blurRadius)
        try {
            canvas.drawBitmap(bg, null, Rect(0, 0, w, h), smoothPaint())
        } finally {
            bg.recycle()
        }

        val cs = max(1, size.roundToInt())
        val layer = Bitmap.createBitmap(cs, cs, Bitmap.Config.ARGB_8888)
        try {
            val lc = Canvas(layer)
            drawCenterCrop(lc, art, RectF(0f, 0f, cs.toFloat(), cs.toFloat()), smoothPaint())

            val fadeFrac = 0.035f
            val mp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN)
                shader = LinearGradient(
                    0f, 0f, 0f, cs.toFloat(),
                    intArrayOf(Color.TRANSPARENT, Color.WHITE, Color.WHITE, Color.TRANSPARENT),
                    floatArrayOf(0f, fadeFrac, 1f - fadeFrac, 1f),
                    Shader.TileMode.CLAMP
                )
            }
            lc.drawRect(0f, 0f, cs.toFloat(), cs.toFloat(), mp)
            canvas.drawBitmap(layer, left, top, smoothPaint())
        } finally {
            layer.recycle()
        }
        return coverRect
    }

    // ---------------------------------------------------------------- soft fade

    /**
     * Full-width cover placed slightly below center with deep, smooth top and bottom fades
     * melting directly into its own surrounding blurred backdrop (moves together with the cover).
     */
    private fun drawSoftFade(canvas: Canvas, art: Bitmap, w: Int, h: Int, layout: Layout): RectF {
        val size = min(w, h).toFloat()
        val left = (w - size) / 2f + artDx(w, layout)
        val top = h * 0.30f + artDy(h, layout)
        val coverRect = RectF(left, top, left + size, top + size)
        val blurRadius = (layout.blurStrength * 44 / 100f).roundToInt()

        val bg = makeEdgeBackdrop(art, w, h, coverRect, stripFrac = 0.08f, blurRadius = blurRadius)
        try {
            canvas.drawBitmap(bg, null, Rect(0, 0, w, h), smoothPaint())
            canvas.drawColor(Color.argb(SOFT_FADE_DARKEN, 0, 0, 0))
        } finally {
            bg.recycle()
        }

        val cs = max(1, size.roundToInt())
        val layer = Bitmap.createBitmap(cs, cs, Bitmap.Config.ARGB_8888)
        try {
            val lc = Canvas(layer)
            drawCenterCrop(lc, art, RectF(0f, 0f, cs.toFloat(), cs.toFloat()), smoothPaint())

            val vMask = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN)
                shader = LinearGradient(
                    0f, 0f, 0f, cs.toFloat(),
                    intArrayOf(
                        Color.argb(0, 255, 255, 255),
                        Color.argb(90, 255, 255, 255),
                        Color.argb(210, 255, 255, 255),
                        Color.argb(255, 255, 255, 255),
                        Color.argb(255, 255, 255, 255),
                        Color.argb(195, 255, 255, 255),
                        Color.argb(65, 255, 255, 255),
                        Color.argb(0, 255, 255, 255)
                    ),
                    floatArrayOf(0f, 0.10f, 0.20f, 0.30f, 0.74f, 0.83f, 0.92f, 1f),
                    Shader.TileMode.CLAMP
                )
            }
            lc.drawRect(0f, 0f, cs.toFloat(), cs.toFloat(), vMask)

            // If shifted horizontally, softly fade any exposed side edges too
            if (left > 0f || left + size < w) {
                val hMask = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN)
                    shader = LinearGradient(
                        0f, 0f, cs.toFloat(), 0f,
                        intArrayOf(
                            Color.TRANSPARENT, Color.WHITE, Color.WHITE, Color.TRANSPARENT
                        ),
                        floatArrayOf(0f, 0.10f, 0.90f, 1f),
                        Shader.TileMode.CLAMP
                    )
                }
                lc.drawRect(0f, 0f, cs.toFloat(), cs.toFloat(), hMask)
            }

            canvas.drawBitmap(layer, left, top, smoothPaint())
        } finally {
            layer.recycle()
        }
        return coverRect
    }

    // ---------------------------------------------------------------- helpers

    /** Smooth blurred background: the art cropped to the screen, blurred, with a light dark layer. */
    private fun drawBackground(canvas: Canvas, p: Prepared, w: Int, h: Int) {
        val blur = p.blur
        if (blur != null && !blur.isRecycled) {
            canvas.drawBitmap(blur, null, Rect(0, 0, w, h), smoothPaint())
        }
        canvas.drawColor(Color.argb(BLUR_DARKEN, 0, 0, 0))
    }

    private fun makeBlur(art: Bitmap, w: Int, h: Int, bgX: Int = 0, bgY: Int = 0): Bitmap {
        val bw = max(w / 4, 48)
        val bh = max(h / 4, 96)
        val out = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888)
        drawCenterCrop(
            Canvas(out), art, RectF(0f, 0f, bw.toFloat(), bh.toFloat()),
            smoothPaint(), bgX.toFloat(), bgY.toFloat()
        )
        StackBlur.blur(out, BLUR_RADIUS)
        return out
    }

    /** Draws the art with soft, faded edges so it blends into the blurred background. */
    private fun drawFeatheredArt(canvas: Canvas, art: Bitmap, rect: RectF, feather: Float) {
        val sw = rect.width().toInt()
        val sh = rect.height().toInt()
        val layer = Bitmap.createBitmap(sw, sh, Bitmap.Config.ARGB_8888)
        val lc = Canvas(layer)
        drawCenterCrop(lc, art, RectF(0f, 0f, sw.toFloat(), sh.toFloat()), smoothPaint())

        val mask = Bitmap.createBitmap(sw, sh, Bitmap.Config.ARGB_8888)
        val mp = Paint(Paint.ANTI_ALIAS_FLAG)
        mp.color = Color.WHITE
        mp.maskFilter = BlurMaskFilter(feather, BlurMaskFilter.Blur.NORMAL)
        val inset = feather * 1.2f
        Canvas(mask).drawRoundRect(
            RectF(inset, inset, sw - inset, sh - inset), feather, feather, mp
        )

        val xp = Paint()
        xp.xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN)
        lc.drawBitmap(mask, 0f, 0f, xp)

        canvas.drawBitmap(layer, rect.left, rect.top, smoothPaint())
        layer.recycle()
        mask.recycle()
    }

    private fun drawRoundedArt(c: Canvas, art: Bitmap, rect: RectF, radius: Float) {
        c.save()
        val clip = Path().apply { addRoundRect(rect, radius, radius, Path.Direction.CW) }
        c.clipPath(clip)
        drawCenterCrop(c, art, rect, smoothPaint())
        c.restore()
    }

    /** Upscales small art smoothly, then sharpens it and adds a little color and contrast. */
    private fun enhance(src: Bitmap, target: Int): Bitmap {
        var cur = src
        var made = false
        try {
            while (cur.width < target && cur.height < target) {
                val factor = minOf(2f, target.toFloat() / max(cur.width, cur.height))
                val nw = (cur.width * factor).roundToInt()
                val nh = (cur.height * factor).roundToInt()
                if (nw <= cur.width && nh <= cur.height) break
                val next = Bitmap.createScaledBitmap(cur, nw, nh, true)
                if (made) cur.recycle()
                cur = next
                made = true
            }

            val boosted = Bitmap.createBitmap(cur.width, cur.height, Bitmap.Config.ARGB_8888)
            val cm = ColorMatrix().apply { setSaturation(1.12f) }
            val c = 1.06f
            val t = (-0.5f * c + 0.5f) * 255f
            cm.postConcat(
                ColorMatrix(
                    floatArrayOf(
                        c, 0f, 0f, 0f, t,
                        0f, c, 0f, 0f, t,
                        0f, 0f, c, 0f, t,
                        0f, 0f, 0f, 1f, 0f
                    )
                )
            )
            val p = Paint(Paint.FILTER_BITMAP_FLAG)
            p.colorFilter = ColorMatrixColorFilter(cm)
            Canvas(boosted).drawBitmap(cur, 0f, 0f, p)
            if (made) cur.recycle()

            return if (made) sharpen(boosted, 0.25f) else boosted
        } catch (e: Throwable) {
            return src.copy(Bitmap.Config.ARGB_8888, false) ?: src
        }
    }

    private fun sharpen(b: Bitmap, amount: Float): Bitmap {
        val w = b.width
        val h = b.height
        val px = IntArray(w * h)
        b.getPixels(px, 0, w, 0, 0, w, h)
        val out = px.copyOf()
        for (y in 1 until h - 1) {
            for (x in 1 until w - 1) {
                val i = y * w + x
                val cc = px[i]
                val l = px[i - 1]
                val r = px[i + 1]
                val u = px[i - w]
                val d = px[i + w]
                var res = 0xFF shl 24
                var shift = 16
                while (shift >= 0) {
                    val cv = (cc shr shift) and 0xFF
                    val sum = ((l shr shift) and 0xFF) + ((r shr shift) and 0xFF) +
                            ((u shr shift) and 0xFF) + ((d shr shift) and 0xFF)
                    var v = (cv + amount * (4 * cv - sum)).toInt()
                    if (v < 0) v = 0
                    if (v > 255) v = 255
                    res = res or (v shl shift)
                    shift -= 8
                }
                out[i] = res
            }
        }
        b.recycle()
        val result = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        result.setPixels(out, 0, w, 0, 0, w, h)
        return result
    }

    private fun drawCenterCrop(
        c: Canvas, src: Bitmap, dst: RectF, paint: Paint,
        panX: Float = 0f, panY: Float = 0f
    ) {
        val sw = src.width.toFloat()
        val sh = src.height.toFloat()
        val baseScale = max(dst.width() / sw, dst.height() / sh)
        val padScale = if (panX != 0f || panY != 0f) 1.2f else 1f
        val scale = baseScale * padScale
        val cw = min(sw, dst.width() / scale)
        val ch = min(sh, dst.height() / scale)
        val maxSx = max(0f, sw - cw)
        val maxSy = max(0f, sh - ch)
        val sx = (maxSx / 2f + (panX / 100f) * (maxSx / 2f)).coerceIn(0f, maxSx)
        val sy = (maxSy / 2f + (panY / 100f) * (maxSy / 2f)).coerceIn(0f, maxSy)
        c.drawBitmap(src, Rect(sx.toInt(), sy.toInt(), (sx + cw).toInt(), (sy + ch).toInt()), dst, paint)
    }

    private fun dominantColor(art: Bitmap): Int {
        val s = Bitmap.createScaledBitmap(art, 24, 24, true)
        var r = 0.0
        var g = 0.0
        var b = 0.0
        var total = 0.0
        val hsv = FloatArray(3)
        for (y in 0 until 24) {
            for (x in 0 until 24) {
                val px = s.getPixel(x, y)
                Color.colorToHSV(px, hsv)
                val wt = 0.05 + hsv[1] * hsv[2]
                r += Color.red(px) * wt
                g += Color.green(px) * wt
                b += Color.blue(px) * wt
                total += wt
            }
        }
        if (s !== art) s.recycle()
        return Color.rgb((r / total).toInt(), (g / total).toInt(), (b / total).toInt())
    }

    private fun darken(color: Int, f: Float) = Color.rgb(
        (Color.red(color) * f).toInt(),
        (Color.green(color) * f).toInt(),
        (Color.blue(color) * f).toInt()
    )

    private fun luminance(color: Int): Double =
        (0.299 * Color.red(color) + 0.587 * Color.green(color) + 0.114 * Color.blue(color)) / 255.0
}