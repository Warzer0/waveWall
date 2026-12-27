package com.example.wavewall

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Bundle
import android.view.GestureDetector
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.widget.Button
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.slider.Slider
import java.io.File
import kotlin.math.max
import kotlin.math.roundToInt

class CropWallpaperActivity : AppCompatActivity() {

    private lateinit var cropView: CropView
    private lateinit var slZoom: Slider
    private lateinit var slRotate: Slider
    private lateinit var tvZoom: TextView
    private lateinit var tvRotate: TextView
    private lateinit var btnSave: TextView

    private var sourceBitmap: Bitmap? = null
    private var isLock = false
    private var syncing = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_crop_wallpaper)

        isLock = intent.getBooleanExtra(EXTRA_IS_LOCK, false)

        cropView = findViewById(R.id.cropView)
        slZoom = findViewById(R.id.slCropZoom)
        slRotate = findViewById(R.id.slCropRotate)
        tvZoom = findViewById(R.id.tvCropZoom)
        tvRotate = findViewById(R.id.tvCropRotate)
        btnSave = findViewById(R.id.btnCropSave)

        findViewById<TextView>(R.id.tvCropTitle).text =
            if (isLock) "Crop Lock wallpaper" else "Crop Home wallpaper"
        findViewById<TextView>(R.id.btnCropCancel).setOnClickListener { finish() }

        val rawFile = File(filesDir, rawFileName(isLock))
        val croppedFile = File(filesDir, croppedFileName(isLock))
        val targetFile = when {
            rawFile.exists() -> rawFile
            croppedFile.exists() -> croppedFile
            else -> null
        }

        if (targetFile == null) {
            Toast.makeText(this, "Pick a wallpaper first", Toast.LENGTH_SHORT).show()
            finish()
            return
        }

        val bmp = decodeSampledFile(targetFile, MAX_SOURCE_SIDE)
        if (bmp == null) {
            Toast.makeText(this, "Could not load wallpaper", Toast.LENGTH_SHORT).show()
            finish()
            return
        }
        sourceBitmap = bmp

        val (screenW, screenH) = WallpaperMaker.screenSize(this)
        val initZoom = Prefs.cropZoom(this, isLock)
        val initRot = Prefs.cropRotation(this, isLock)
        val initOx = Prefs.cropOffsetX(this, isLock)
        val initOy = Prefs.cropOffsetY(this, isLock)

        cropView.setImage(bmp, screenW, screenH, initZoom, initRot, initOx, initOy)
        syncSliders(initZoom, initRot)

        cropView.onTransformChanged = { zoom, rot ->
            syncSliders(zoom, rot)
        }

        slZoom.addOnChangeListener { _, value, fromUser ->
            val pct = value.roundToInt().coerceIn(100, 400)
            tvZoom.text = "$pct%"
            if (fromUser && !syncing) cropView.setZoom(pct / 100f)
        }

        slRotate.addOnChangeListener { _, value, fromUser ->
            val deg = value.roundToInt().coerceIn(-180, 180)
            tvRotate.text = "$deg°"
            if (fromUser && !syncing) cropView.setRotationDeg(deg.toFloat())
        }

        bindDoubleTapReset(findViewById(R.id.hdrCropZoom)) {
            cropView.setZoom(1f)
            syncSliders(1f, cropView.rotationDeg)
        }
        bindDoubleTapReset(findViewById(R.id.hdrCropRotate)) {
            cropView.setRotationDeg(0f)
            syncSliders(cropView.zoomFactor, 0f)
        }

        findViewById<Button>(R.id.btnCropRotate90).setOnClickListener {
            cropView.rotateBy90()
        }
        findViewById<Button>(R.id.btnCropReset).setOnClickListener {
            cropView.resetTransform()
        }

        btnSave.setOnClickListener { saveCropped(screenW, screenH) }
    }

    private fun syncSliders(zoom: Float, rotDeg: Float) {
        syncing = true
        try {
            val pct = (zoom * 100f).roundToInt().coerceIn(100, 400)
            val deg = rotDeg.roundToInt().coerceIn(-180, 180)
            slZoom.value = pct.toFloat()
            tvZoom.text = "$pct%"
            slRotate.value = deg.toFloat()
            tvRotate.text = "$deg°"
        } finally {
            syncing = false
        }
    }

    private fun bindDoubleTapReset(header: View, onReset: () -> Unit) {
        val detector = GestureDetector(this, object : GestureDetector.SimpleOnGestureListener() {
            override fun onDown(e: MotionEvent): Boolean = true

            override fun onDoubleTap(e: MotionEvent): Boolean {
                header.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                onReset()
                return true
            }
        })
        header.setOnTouchListener { v, event ->
            val handled = detector.onTouchEvent(event)
            if (event.action == MotionEvent.ACTION_UP) v.performClick()
            handled
        }
    }

    private fun saveCropped(screenW: Int, screenH: Int) {
        btnSave.isEnabled = false
        val outBmp = cropView.renderCropped(screenW, screenH)
        if (outBmp == null) {
            btnSave.isEnabled = true
            Toast.makeText(this, "Could not crop image", Toast.LENGTH_SHORT).show()
            return
        }
        val zoom = cropView.zoomFactor
        val rot = cropView.rotationDeg
        val ox = cropView.offsetXFraction()
        val oy = cropView.offsetYFraction()
        val outFile = File(filesDir, croppedFileName(isLock))
        val label = if (isLock) "Lock screen" else "Home screen"

        Thread {
            try {
                outFile.outputStream().use {
                    outBmp.compress(Bitmap.CompressFormat.PNG, 100, it)
                }
                Prefs.saveCrop(this, isLock, zoom, rot, ox, oy)
                WallpaperController.resetState()
                WallpaperController.update(this)
                runOnUiThread {
                    Toast.makeText(this, "$label wallpaper cropped", Toast.LENGTH_SHORT).show()
                    setResult(RESULT_OK)
                    finish()
                }
            } catch (e: Throwable) {
                runOnUiThread {
                    btnSave.isEnabled = true
                    Toast.makeText(this, "Save failed: ${e.message}", Toast.LENGTH_LONG).show()
                }
            } finally {
                if (!outBmp.isRecycled) outBmp.recycle()
            }
        }.start()
    }

    override fun onDestroy() {
        sourceBitmap?.let { if (!it.isRecycled) it.recycle() }
        sourceBitmap = null
        super.onDestroy()
    }

    private fun decodeSampledFile(file: File, maxSide: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (max(bounds.outWidth, bounds.outHeight) / sample > maxSide) {
            sample *= 2
        }
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        return BitmapFactory.decodeFile(file.path, opts)
    }

    companion object {
        const val EXTRA_IS_LOCK = "is_lock"
        private const val MAX_SOURCE_SIDE = 2560

        fun rawFileName(isLock: Boolean) =
            if (isLock) "original_lock_raw.jpg" else "original_home_raw.jpg"

        fun croppedFileName(isLock: Boolean) =
            if (isLock) "original_lock.png" else "original_home.png"
    }
}
