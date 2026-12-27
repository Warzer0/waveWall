package com.example.wavewall

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Interactive fixed-aspect crop view: the phone-screen border stays fixed while
 * the user drags (pans), pinches (zooms), and rotates the image inside it.
 * Automatic inverse-rotated clamping ensures zero empty corners at any angle.
 */
class CropView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    var onTransformChanged: ((zoomFactor: Float, rotationDeg: Float) -> Unit)? = null

    private var bitmap: Bitmap? = null
    private var targetAspect = 9f / 20f
    private val cropRect = RectF()
    private val drawMatrix = Matrix()
    private val scrimPath = Path().apply { fillType = Path.FillType.EVEN_ODD }

    private val imgPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val scrimPaint = Paint().apply { color = Color.argb(185, 0, 0, 0) }
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.STROKE
        strokeWidth = resources.displayMetrics.density * 2f
    }
    private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(95, 255, 255, 255)
        style = Paint.Style.STROKE
        strokeWidth = resources.displayMetrics.density * 1f
    }

    var zoomFactor = 1f
        private set
    var rotationDeg = 0f
        private set
    private var offsetX = 0f
    private var offsetY = 0f

    private var pendingOffsetXFrac = 0f
    private var pendingOffsetYFrac = 0f
    private var hasPendingOffsets = false

    private var activePointerId = MotionEvent.INVALID_POINTER_ID
    private var lastTouchX = 0f
    private var lastTouchY = 0f
    private var isInteracting = false

    private val scaleDetector = ScaleGestureDetector(
        context,
        object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScale(detector: ScaleGestureDetector): Boolean {
                val newZoom = (zoomFactor * detector.scaleFactor).coerceIn(MIN_ZOOM, MAX_ZOOM)
                if (newZoom != zoomFactor) {
                    zoomFactor = newZoom
                    clampOffsets()
                    invalidate()
                    onTransformChanged?.invoke(zoomFactor, rotationDeg)
                }
                return true
            }
        }
    )

    fun setImage(
        bmp: Bitmap,
        aspectWidth: Int,
        aspectHeight: Int,
        initialZoom: Float = 1f,
        initialRotation: Float = 0f,
        initialOffsetXFrac: Float = 0f,
        initialOffsetYFrac: Float = 0f
    ) {
        bitmap = bmp
        targetAspect = if (aspectWidth > 0 && aspectHeight > 0) {
            aspectWidth.toFloat() / aspectHeight.toFloat()
        } else {
            9f / 20f
        }
        zoomFactor = initialZoom.coerceIn(MIN_ZOOM, MAX_ZOOM)
        rotationDeg = normalizeAngle(initialRotation)
        pendingOffsetXFrac = initialOffsetXFrac
        pendingOffsetYFrac = initialOffsetYFrac
        hasPendingOffsets = true

        if (width > 0 && height > 0) {
            updateCropRect(width, height)
            applyPendingOffsets()
        }
        invalidate()
    }

    fun setZoom(zoom: Float) {
        zoomFactor = zoom.coerceIn(MIN_ZOOM, MAX_ZOOM)
        clampOffsets()
        invalidate()
    }

    fun setRotationDeg(deg: Float) {
        rotationDeg = normalizeAngle(deg)
        clampOffsets()
        invalidate()
    }

    fun rotateBy90() {
        val next = normalizeAngle(rotationDeg + 90f)
        rotationDeg = next
        clampOffsets()
        invalidate()
        onTransformChanged?.invoke(zoomFactor, rotationDeg)
    }

    fun resetTransform() {
        zoomFactor = 1f
        rotationDeg = 0f
        offsetX = 0f
        offsetY = 0f
        clampOffsets()
        invalidate()
        onTransformChanged?.invoke(zoomFactor, rotationDeg)
    }

    fun offsetXFraction(): Float =
        if (cropRect.width() > 0f) offsetX / cropRect.width() else 0f

    fun offsetYFraction(): Float =
        if (cropRect.height() > 0f) offsetY / cropRect.height() else 0f

    fun renderCropped(outW: Int, outH: Int): Bitmap? {
        val bmp = bitmap ?: return null
        if (cropRect.width() <= 0f || cropRect.height() <= 0f) return null
        val out = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        c.drawColor(Color.BLACK)

        val outScale = outW / cropRect.width()
        val scale = minCoverScale(bmp, rotationDeg) * zoomFactor
        val m = Matrix()
        m.postTranslate(-bmp.width / 2f, -bmp.height / 2f)
        m.postScale(scale * outScale, scale * outScale)
        m.postRotate(rotationDeg)
        m.postTranslate(outW / 2f + offsetX * outScale, outH / 2f + offsetY * outScale)
        c.drawBitmap(bmp, m, imgPaint)
        return out
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        updateCropRect(w, h)
        if (hasPendingOffsets) {
            applyPendingOffsets()
        } else {
            clampOffsets()
        }
    }

    private fun updateCropRect(w: Int, h: Int) {
        val pad = resources.displayMetrics.density * 24f
        val availW = max(1f, w - pad * 2f)
        val availH = max(1f, h - pad * 2f)
        val rectW: Float
        val rectH: Float
        if (availW / availH > targetAspect) {
            rectH = availH
            rectW = rectH * targetAspect
        } else {
            rectW = availW
            rectH = rectW / targetAspect
        }
        val left = (w - rectW) / 2f
        val top = (h - rectH) / 2f
        cropRect.set(left, top, left + rectW, top + rectH)

        scrimPath.reset()
        scrimPath.addRect(0f, 0f, w.toFloat(), h.toFloat(), Path.Direction.CW)
        scrimPath.addRect(cropRect, Path.Direction.CW)
    }

    private fun applyPendingOffsets() {
        offsetX = pendingOffsetXFrac * cropRect.width()
        offsetY = pendingOffsetYFrac * cropRect.height()
        hasPendingOffsets = false
        clampOffsets()
    }

    private fun minCoverScale(bmp: Bitmap, angleDeg: Float): Float {
        if (cropRect.width() <= 0f || cropRect.height() <= 0f) return 1f
        val rad = Math.toRadians(angleDeg.toDouble())
        val c = abs(cos(rad)).toFloat()
        val s = abs(sin(rad)).toFloat()
        val reqW = cropRect.width() * c + cropRect.height() * s
        val reqH = cropRect.width() * s + cropRect.height() * c
        return max(reqW / bmp.width, reqH / bmp.height)
    }

    private fun clampOffsets() {
        val bmp = bitmap ?: return
        if (cropRect.width() <= 0f || cropRect.height() <= 0f) return
        val scale = minCoverScale(bmp, rotationDeg) * zoomFactor
        val rad = Math.toRadians(rotationDeg.toDouble())
        val cosA = cos(rad).toFloat()
        val sinA = sin(rad).toFloat()
        val absCos = abs(cosA)
        val absSin = abs(sinA)

        val reqW = cropRect.width() * absCos + cropRect.height() * absSin
        val reqH = cropRect.width() * absSin + cropRect.height() * absCos
        val maxOx = max(0f, (bmp.width * scale - reqW) / 2f)
        val maxOy = max(0f, (bmp.height * scale - reqH) / 2f)

        // Transform offset into image-local coordinates (-rotationDeg)
        val lx = (offsetX * cosA + offsetY * sinA).coerceIn(-maxOx, maxOx)
        val ly = (-offsetX * sinA + offsetY * cosA).coerceIn(-maxOy, maxOy)

        // Transform back to view coordinates (+rotationDeg)
        offsetX = lx * cosA - ly * sinA
        offsetY = lx * sinA + ly * cosA
    }

    private fun normalizeAngle(deg: Float): Float {
        var a = deg % 360f
        if (a > 180f) a -= 360f
        if (a <= -180f) a += 360f
        return a
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        canvas.drawColor(0xFF0A0A0E.toInt())

        val bmp = bitmap
        if (bmp != null && cropRect.width() > 0f && cropRect.height() > 0f) {
            val scale = minCoverScale(bmp, rotationDeg) * zoomFactor
            drawMatrix.reset()
            drawMatrix.postTranslate(-bmp.width / 2f, -bmp.height / 2f)
            drawMatrix.postScale(scale, scale)
            drawMatrix.postRotate(rotationDeg)
            drawMatrix.postTranslate(cropRect.centerX() + offsetX, cropRect.centerY() + offsetY)
            canvas.drawBitmap(bmp, drawMatrix, imgPaint)
        }

        // Translucent dark mask outside the fixed screen-sized crop frame
        canvas.drawPath(scrimPath, scrimPaint)

        // Subtle rule-of-thirds grid while dragging/adjusting
        if (isInteracting && cropRect.width() > 0f && cropRect.height() > 0f) {
            val thirdW = cropRect.width() / 3f
            val thirdH = cropRect.height() / 3f
            for (i in 1..2) {
                val x = cropRect.left + thirdW * i
                canvas.drawLine(x, cropRect.top, x, cropRect.bottom, gridPaint)
                val y = cropRect.top + thirdH * i
                canvas.drawLine(cropRect.left, y, cropRect.right, y, gridPaint)
            }
        }

        // Fixed crop border
        canvas.drawRect(cropRect, borderPaint)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (bitmap == null) return false
        scaleDetector.onTouchEvent(event)

        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                isInteracting = true
                activePointerId = event.getPointerId(0)
                lastTouchX = event.x
                lastTouchY = event.y
                invalidate()
            }

            MotionEvent.ACTION_MOVE -> {
                if (!scaleDetector.isInProgress) {
                    val idx = event.findPointerIndex(activePointerId)
                    if (idx >= 0) {
                        val x = event.getX(idx)
                        val y = event.getY(idx)
                        offsetX += x - lastTouchX
                        offsetY += y - lastTouchY
                        lastTouchX = x
                        lastTouchY = y
                        clampOffsets()
                        invalidate()
                    }
                }
            }

            MotionEvent.ACTION_POINTER_UP -> {
                val upIdx = event.actionIndex
                if (event.getPointerId(upIdx) == activePointerId) {
                    val newIdx = if (upIdx == 0) 1 else 0
                    activePointerId = event.getPointerId(newIdx)
                    lastTouchX = event.getX(newIdx)
                    lastTouchY = event.getY(newIdx)
                }
            }

            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                isInteracting = false
                activePointerId = MotionEvent.INVALID_POINTER_ID
                invalidate()
                if (event.actionMasked == MotionEvent.ACTION_UP) performClick()
            }
        }
        return true
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }

    companion object {
        const val MIN_ZOOM = 1f
        const val MAX_ZOOM = 4f
    }
}
