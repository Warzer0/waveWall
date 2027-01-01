package com.example.wavewall

import android.app.WallpaperManager
import android.content.ComponentName
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Shader
import android.media.ExifInterface
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.view.GestureDetector
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.widget.AdapterView
import android.widget.Button
import android.widget.CompoundButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.NotificationManagerCompat
import com.google.android.material.chip.ChipGroup
import com.google.android.material.materialswitch.MaterialSwitch
import com.google.android.material.slider.Slider
import com.google.android.material.tabs.TabLayout
import java.io.File
import kotlin.math.max
import kotlin.math.roundToInt

class PreviewActivity : AppCompatActivity() {

    private lateinit var iv: ImageView
    private lateinit var tvNowPlaying: TextView
    private lateinit var tvAccessBadge: TextView
    private lateinit var swScreenEnabled: CompoundButton
    private lateinit var btnFallbackWallpaper: Button
    private lateinit var btnCropFallback: TextView
    private lateinit var btnClearFallback: TextView
    private lateinit var spStyle: Spinner
    private lateinit var swText: CompoundButton
    private lateinit var swAuto: CompoundButton
    private lateinit var tvDefaultHint: TextView
    private lateinit var llHomeEffects: View
    private lateinit var llLockEffects: View
    private lateinit var llBgControls: View
    private lateinit var llBlurControls: View
    private lateinit var llRotationControls: View
    private lateinit var llTextControls: View
    private lateinit var cgTextAlign: ChipGroup
    private lateinit var cgTextColor: ChipGroup
    private lateinit var swTextShadow: CompoundButton

    private lateinit var slArtSize: Slider
    private lateinit var slRotation: Slider
    private lateinit var slArtX: Slider
    private lateinit var slArtY: Slider
    private lateinit var slBgX: Slider
    private lateinit var slBgY: Slider
    private lateinit var slBlur: Slider
    private lateinit var slTextX: Slider
    private lateinit var slTextY: Slider
    private lateinit var slTextSize: Slider

    private lateinit var tvArtSize: TextView
    private lateinit var tvRotation: TextView
    private lateinit var tvArtX: TextView
    private lateinit var tvArtY: TextView
    private lateinit var tvBgX: TextView
    private lateinit var tvBgY: TextView
    private lateinit var tvBlur: TextView
    private lateinit var tvTextX: TextView
    private lateinit var tvTextY: TextView
    private lateinit var tvTextSize: TextView

    private var shown: Bitmap? = null
    private var animBuffer: Bitmap? = null
    private var cachedPrepared: WallpaperMaker.Prepared? = null
    private var cachedPreparedKey: String? = null
    private var lockView = false
    private var syncingControls = false
    private var promptShown = false
    private var pickingForLock = false
    private var resumed = false
    private var spinDeg = 0f
    private var lastSpinMs = 0L
    private val spinHandler = Handler(Looper.getMainLooper())
    private val spinTick = object : Runnable {
        override fun run() {
            if (!resumed || !shouldAnimatePreview()) {
                lastSpinMs = 0L
                return
            }
            val now = SystemClock.elapsedRealtime()
            if (lastSpinMs > 0L) {
                val dtSec = ((now - lastSpinMs).coerceIn(0L, 120L)) / 1000f
                spinDeg = (spinDeg + dtSec * 36f) % 360f
            }
            lastSpinMs = now
            drawAnimatedPreviewFrame()
            spinHandler.postDelayed(this, 40L)
        }
    }

    private val pickFallback =
        registerForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
            if (uri != null) {
                val forLock = pickingForLock
                val label = if (forLock) "Lock screen" else "Home screen"
                saveOriginal(uri, forLock, label)
            }
        }

    // home chip id -> effect number (same order as WallpaperMaker.EFFECT_*)
    private val effectIds = listOf(
        R.id.chipDefault, R.id.chipBlur, R.id.chipSquare,
        R.id.chipCover, R.id.chipGlass, R.id.chipCd, R.id.chipZoom,
        R.id.chipStretch, R.id.chipSoftFade, R.id.chipCassette
    )

    // lock chip id -> lock effect number (0 = Lock look, 1-5 = same effects, 6 = Classic, 7 = Zoom Blur, 8 = Edge Stretch, 9 = Soft Fade, 10 = Cassette)
    private val lockEffectIds = listOf(
        R.id.chipLockLook, R.id.chipLBlur, R.id.chipLSquare,
        R.id.chipLCover, R.id.chipLGlass, R.id.chipLCd, R.id.chipLClassic, R.id.chipLZoom,
        R.id.chipLStretch, R.id.chipLSoftFade, R.id.chipLCassette
    )

    private val alignIds = listOf(
        R.id.chipAlignLeft, R.id.chipAlignCenter, R.id.chipAlignRight
    )

    private val textColorIds = listOf(
        R.id.chipTextAuto, R.id.chipTextLight, R.id.chipTextDark
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_preview)

        iv = findViewById(R.id.ivPreview)
        tvNowPlaying = findViewById(R.id.tvNowPlaying)
        tvAccessBadge = findViewById(R.id.tvAccessBadge)
        swScreenEnabled = findViewById(R.id.swScreenEnabled)
        btnFallbackWallpaper = findViewById(R.id.btnFallbackWallpaper)
        btnCropFallback = findViewById(R.id.btnCropFallback)
        btnClearFallback = findViewById(R.id.btnClearFallback)
        spStyle = findViewById(R.id.spStyle)
        swText = findViewById(R.id.swText)
        swAuto = findViewById(R.id.swAuto)
        tvDefaultHint = findViewById(R.id.tvDefaultHint)
        llHomeEffects = findViewById(R.id.llHomeEffects)
        llLockEffects = findViewById(R.id.llLockEffects)
        llBgControls = findViewById(R.id.llBgControls)
        llBlurControls = findViewById(R.id.llBlurControls)
        llRotationControls = findViewById(R.id.llRotationControls)
        llTextControls = findViewById(R.id.llTextControls)
        val tabLayoutScreens = findViewById<TabLayout>(R.id.tabLayoutScreens)
        val cgEffect = findViewById<ChipGroup>(R.id.cgEffect)
        val cgLockEffect = findViewById<ChipGroup>(R.id.cgLockEffect)
        cgTextAlign = findViewById(R.id.cgTextAlign)
        cgTextColor = findViewById(R.id.cgTextColor)
        swTextShadow = findViewById(R.id.swTextShadow)

        slArtSize = findViewById(R.id.slArtSize)
        slRotation = findViewById(R.id.slRotation)
        slArtX = findViewById(R.id.slArtX)
        slArtY = findViewById(R.id.slArtY)
        slBgX = findViewById(R.id.slBgX)
        slBgY = findViewById(R.id.slBgY)
        slBlur = findViewById(R.id.slBlur)
        slTextX = findViewById(R.id.slTextX)
        slTextY = findViewById(R.id.slTextY)
        slTextSize = findViewById(R.id.slTextSize)

        tvArtSize = findViewById(R.id.tvArtSize)
        tvRotation = findViewById(R.id.tvRotation)
        tvArtX = findViewById(R.id.tvArtX)
        tvArtY = findViewById(R.id.tvArtY)
        tvBgX = findViewById(R.id.tvBgX)
        tvBgY = findViewById(R.id.tvBgY)
        tvBlur = findViewById(R.id.tvBlur)
        tvTextX = findViewById(R.id.tvTextX)
        tvTextY = findViewById(R.id.tvTextY)
        tvTextSize = findViewById(R.id.tvTextSize)

        tvAccessBadge.setOnClickListener { openNotificationAccess() }
        findViewById<TextView>(R.id.btnSettings).setOnClickListener { showSettingsDialog() }

        // Separate Home Screen / Lock Screen tabs
        tabLayoutScreens.addOnTabSelectedListener(object : TabLayout.OnTabSelectedListener {
            override fun onTabSelected(tab: TabLayout.Tab) {
                lockView = tab.position == 1
                syncControlsToCurrentTab()
                updateOptionsVisibility()
                refresh()
            }

            override fun onTabUnselected(tab: TabLayout.Tab) {}
            override fun onTabReselected(tab: TabLayout.Tab) {}
        })

        // Independent per-screen ON/OFF switch
        swScreenEnabled.setOnCheckedChangeListener { _, on ->
            if (syncingControls) return@setOnCheckedChangeListener
            Prefs.setScreenEnabled(this, on, lockView)
            if (on) restartListener(this)
            WallpaperController.resetState()
            WallpaperController.update(this)
        }

        // Per-tab normal (fallback) wallpaper picker, crop editor & clear action
        btnFallbackWallpaper.setOnClickListener {
            pickingForLock = lockView
            pickFallback.launch("image/*")
        }
        btnCropFallback.setOnClickListener {
            startActivity(
                Intent(this, CropWallpaperActivity::class.java)
                    .putExtra(CropWallpaperActivity.EXTRA_IS_LOCK, lockView)
            )
        }
        btnClearFallback.setOnClickListener {
            val cropped = File(filesDir, CropWallpaperActivity.croppedFileName(lockView))
            val raw = File(filesDir, CropWallpaperActivity.rawFileName(lockView))
            val deleted = cropped.delete() or raw.delete()
            Prefs.resetCrop(this, lockView)
            if (deleted) {
                updateFallbackButton()
                val label = if (lockView) "Lock screen" else "Home screen"
                Toast.makeText(this, "$label fallback cleared", Toast.LENGTH_SHORT).show()
            }
        }

        // Home effect chips
        cgEffect.check(effectIds[Prefs.effect(this).coerceIn(0, effectIds.size - 1)])
        cgEffect.setOnCheckedStateChangeListener { _, ids ->
            val idx = effectIds.indexOf(ids.firstOrNull())
            if (idx >= 0 && idx != Prefs.effect(this)) {
                Prefs.setEffect(this, idx)
                updateOptionsVisibility()
                refresh()
            }
        }

        // Lock effect chips
        cgLockEffect.check(lockEffectIds[Prefs.lockEffect(this).coerceIn(0, lockEffectIds.size - 1)])
        cgLockEffect.setOnCheckedStateChangeListener { _, ids ->
            val idx = lockEffectIds.indexOf(ids.firstOrNull())
            if (idx >= 0 && idx != Prefs.lockEffect(this)) {
                Prefs.setLockEffect(this, idx)
                updateOptionsVisibility()
                refresh()
            }
        }

        spStyle.adapter = whiteAdapter(
            this,
            listOf("Blurred background (default)", "Solid color", "Gradient", "Art only")
        )
        spStyle.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(p: AdapterView<*>?, v: View?, pos: Int, id: Long) {
                if (syncingControls) return
                if (pos != Prefs.style(this@PreviewActivity, lockView)) {
                    Prefs.setStyle(this@PreviewActivity, pos, lockView)
                    updateOptionsVisibility()
                    refresh()
                }
            }

            override fun onNothingSelected(p: AdapterView<*>?) {}
        }

        swText.setOnCheckedChangeListener { _, on ->
            if (syncingControls) return@setOnCheckedChangeListener
            Prefs.setShowText(this, on, lockView)
            updateOptionsVisibility()
            refresh()
        }

        swAuto.setOnCheckedChangeListener { _, on ->
            if (syncingControls) return@setOnCheckedChangeListener
            Prefs.setAutoColors(this, on, lockView)
            refresh()
        }

        // Sliders — double-tap the slider's header label row to reset to its default value
        bindSlider(
            findViewById(R.id.hdrArtSize), slArtSize, tvArtSize,
            Prefs.ART_SIZE_MIN, Prefs.ART_SIZE_MAX,
            defaultVal = Prefs.ART_SIZE_DEFAULT,
            format = { "$it%" }
        ) { Prefs.setArtSize(this, it, lockView) }
        bindSlider(
            findViewById(R.id.hdrRotation), slRotation, tvRotation,
            Prefs.CASSETTE_ROT_MIN, Prefs.CASSETTE_ROT_MAX,
            defaultVal = Prefs.CASSETTE_ROT_DEFAULT,
            format = { "$it°" }
        ) { Prefs.setCassetteRotation(this, it, lockView) }
        bindSlider(findViewById(R.id.hdrArtX), slArtX, tvArtX, -100, 100, defaultVal = 0) {
            Prefs.setArtOffsetX(this, it, lockView)
        }
        bindSlider(findViewById(R.id.hdrArtY), slArtY, tvArtY, -100, 100, defaultVal = 0) {
            Prefs.setArtOffsetY(this, it, lockView)
        }
        bindSlider(findViewById(R.id.hdrBgX), slBgX, tvBgX, -100, 100, defaultVal = 0) {
            Prefs.setBgOffsetX(this, it, lockView)
        }
        bindSlider(findViewById(R.id.hdrBgY), slBgY, tvBgY, -100, 100, defaultVal = 0) {
            Prefs.setBgOffsetY(this, it, lockView)
        }
        bindSlider(
            findViewById(R.id.hdrBlur), slBlur, tvBlur,
            Prefs.BLUR_MIN, Prefs.BLUR_MAX, defaultVal = Prefs.BLUR_DEFAULT
        ) { Prefs.setBlurStrength(this, it, lockView) }
        bindSlider(findViewById(R.id.hdrTextX), slTextX, tvTextX, -100, 100, defaultVal = 0) {
            Prefs.setTextOffsetX(this, it, lockView)
        }
        bindSlider(findViewById(R.id.hdrTextY), slTextY, tvTextY, -100, 100, defaultVal = 0) {
            Prefs.setTextOffsetY(this, it, lockView)
        }
        bindSlider(
            findViewById(R.id.hdrTextSize), slTextSize, tvTextSize,
            Prefs.TEXT_SIZE_MIN, Prefs.TEXT_SIZE_MAX,
            defaultVal = Prefs.TEXT_SIZE_DEFAULT,
            format = { "$it%" }
        ) { Prefs.setTextSize(this, it, lockView) }

        // Text alignment chips (Left / Center / Right)
        cgTextAlign.setOnCheckedStateChangeListener { _, ids ->
            if (syncingControls) return@setOnCheckedStateChangeListener
            val idx = alignIds.indexOf(ids.firstOrNull())
            if (idx >= 0 && idx != Prefs.textAlign(this, lockView)) {
                Prefs.setTextAlign(this, idx, lockView)
                refresh()
            }
        }

        // Text color mode (Auto / Light / Dark)
        cgTextColor.setOnCheckedStateChangeListener { _, ids ->
            if (syncingControls) return@setOnCheckedStateChangeListener
            val idx = textColorIds.indexOf(ids.firstOrNull())
            if (idx >= 0 && idx != Prefs.textColorMode(this, lockView)) {
                Prefs.setTextColorMode(this, idx, lockView)
                refresh()
            }
        }

        // Text drop shadow
        swTextShadow.setOnCheckedChangeListener { _, on ->
            if (syncingControls) return@setOnCheckedChangeListener
            if (on != Prefs.textShadow(this, lockView)) {
                Prefs.setTextShadow(this, on, lockView)
                refresh()
            }
        }

        findViewById<TextView>(R.id.btnResetLayout).setOnClickListener {
            Prefs.resetLayout(this, lockView)
            syncControlsToCurrentTab()
            refresh()
        }

        syncControlsToCurrentTab()
        updateOptionsVisibility()
        refresh()
    }

    override fun onResume() {
        super.onResume()
        resumed = true
        NowPlaying.onChange = {
            runOnUiThread {
                updateNowPlayingText()
                refresh()
                updatePreviewAnimation()
            }
        }
        updateNowPlayingText()
        updateFallbackButton()
        refresh()
        updatePreviewAnimation()

        val hasAccess = hasNotificationAccess()
        tvAccessBadge.visibility = if (hasAccess) View.GONE else View.VISIBLE
        if (!hasAccess && !promptShown) {
            promptShown = true
            AlertDialog.Builder(this)
                .setTitle("Allow notification access")
                .setMessage(
                    "WaveWall needs notification access to see what music is playing.\n\n" +
                        "Tap Open settings, find WaveWall, and turn it on.\n\n" +
                        "Xiaomi: if it is greyed out, go to App info > ⋮ > Allow restricted settings first."
                )
                .setPositiveButton("Open settings") { _, _ -> openNotificationAccess() }
                .setNegativeButton("Later", null)
                .show()
        }
    }

    override fun onPause() {
        super.onPause()
        resumed = false
        spinHandler.removeCallbacks(spinTick)
        lastSpinMs = 0L
        NowPlaying.onChange = null
        NowPlaying.onLiveChange?.invoke()
        WallpaperController.resetState()
        WallpaperController.update(this)
    }

    private fun updateNowPlayingText() {
        val title = NowPlaying.title
        val artist = NowPlaying.artist
        val playing = NowPlaying.isPlaying && title != null
        val art = NowPlaying.art
        val dim = when {
            playing && art != null && !art.isRecycled -> " · ${art.width}×${art.height}"
            playing && NowPlaying.artStatus.isNotBlank() -> " · ${NowPlaying.artStatus}"
            else -> ""
        }
        tvNowPlaying.text =
            if (playing) "$title — ${artist ?: ""}$dim"
            else getString(R.string.status_idle)
    }

    private fun updateFallbackButton() {
        val cropped = File(filesDir, CropWallpaperActivity.croppedFileName(lockView))
        val raw = File(filesDir, CropWallpaperActivity.rawFileName(lockView))
        val label = if (lockView) "Lock" else "Home"
        val exists = cropped.exists() || raw.exists()
        btnFallbackWallpaper.text =
            if (exists) "$label wallpaper (Saved)" else "Pick $label wallpaper"
        btnCropFallback.visibility = if (exists) View.VISIBLE else View.GONE
        btnClearFallback.visibility = if (exists) View.VISIBLE else View.GONE
    }

    private fun hasNotificationAccess() =
        NotificationManagerCompat.getEnabledListenerPackages(this).contains(packageName)

    private fun openNotificationAccess() {
        startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
    }

    private fun openAutostart() {
        try {
            startActivity(
                Intent().setComponent(
                    ComponentName(
                        "com.miui.securitycenter",
                        "com.miui.permcenter.autostart.AutoStartManagementActivity"
                    )
                )
            )
        } catch (_: Throwable) {
            startActivity(
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName"))
            )
        }
    }

    private fun isXiaomiDevice(): Boolean {
        val maker = "${Build.MANUFACTURER} ${Build.BRAND}".lowercase()
        return maker.contains("xiaomi") || maker.contains("redmi") || maker.contains("poco")
    }

    private fun showSettingsDialog() {
        val padH = (24 * resources.displayMetrics.density).toInt()
        val padV = (12 * resources.displayMetrics.density).toInt()
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(padH, padV, padH, padV)
        }

        val swFade = MaterialSwitch(this).apply {
            text = "Smooth fade between songs"
            isChecked = Prefs.fade(this@PreviewActivity)
            setOnCheckedChangeListener { _, on -> Prefs.setFade(this@PreviewActivity, on) }
        }
        container.addView(swFade)

        val liveActive = isLiveWallpaperActive()
        val tvLive = TextView(this).apply {
            text = if (liveActive) "Live wallpaper: ON (spinning CD & Cassette)"
            else "Use as Live Wallpaper (spinning CD & Cassette)"
            setPadding(0, padV, 0, padV)
            setTextColor(if (liveActive) 0xFF81C784.toInt() else 0xFFC4B5FD.toInt())
            textSize = 14f
            setOnClickListener { openLiveWallpaperPicker() }
        }
        container.addView(tvLive)

        val hasAccess = hasNotificationAccess()
        val tvAccess = TextView(this).apply {
            text = if (hasAccess) "Notification access: ON (tap to manage)"
            else "Notification access: OFF (tap to fix)"
            setPadding(0, padV, 0, padV)
            setTextColor(if (hasAccess) 0xFF81C784.toInt() else 0xFFFFAB91.toInt())
            textSize = 14f
            setOnClickListener { openNotificationAccess() }
        }
        container.addView(tvAccess)

        if (isXiaomiDevice()) {
            val tvAutostart = TextView(this).apply {
                text = "Allow autostart (Xiaomi)"
                setPadding(0, padV, 0, padV)
                setTextColor(0xFFB39DDB.toInt())
                textSize = 14f
                setOnClickListener { openAutostart() }
            }
            container.addView(tvAutostart)
        }

        val curArt = NowPlaying.art
        val artInfo = when {
            curArt != null && !curArt.isRecycled -> "${curArt.width}×${curArt.height}"
            NowPlaying.artStatus.isNotBlank() -> NowPlaying.artStatus
            else -> "Waiting for playback"
        }
        val tvArtInfo = TextView(this).apply {
            text = "Artwork: $artInfo"
            setPadding(0, padV / 2, 0, 0)
            setTextColor(0xFF9A9AA8.toInt())
            textSize = 12f
        }
        container.addView(tvArtInfo)

        AlertDialog.Builder(this)
            .setTitle("Settings")
            .setView(container)
            .setPositiveButton("Done", null)
            .show()
    }

    private fun saveOriginal(uri: Uri, forLock: Boolean, label: String) {
        Thread {
            var bmp: Bitmap? = null
            var fitted: Bitmap? = null
            try {
                bmp = decodeSampledAndOriented(uri, maxSide = 2560)
                if (bmp == null) {
                    runOnUiThread {
                        Toast.makeText(this, "Could not read that image", Toast.LENGTH_SHORT).show()
                    }
                    return@Thread
                }
                val rawFile = File(filesDir, CropWallpaperActivity.rawFileName(forLock))
                rawFile.outputStream().use {
                    bmp.compress(Bitmap.CompressFormat.JPEG, 95, it)
                }
                fitted = WallpaperMaker.fitToScreen(this, bmp)
                val croppedFile = File(filesDir, CropWallpaperActivity.croppedFileName(forLock))
                croppedFile.outputStream().use {
                    fitted.compress(Bitmap.CompressFormat.PNG, 100, it)
                }
                Prefs.resetCrop(this, forLock)
                runOnUiThread {
                    updateFallbackButton()
                    Toast.makeText(this, "$label wallpaper saved — tap Crop to adjust", Toast.LENGTH_SHORT).show()
                }
            } catch (e: Throwable) {
                runOnUiThread {
                    Toast.makeText(this, "Save failed: ${e.message}", Toast.LENGTH_LONG).show()
                }
            } finally {
                if (fitted != null && fitted !== bmp && !fitted.isRecycled) fitted.recycle()
                if (bmp != null && !bmp.isRecycled) bmp.recycle()
            }
        }.start()
    }

    private fun decodeSampledAndOriented(uri: Uri, maxSide: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

        var sample = 1
        while (max(bounds.outWidth, bounds.outHeight) / sample > maxSide) {
            sample *= 2
        }
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        val decoded = contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, opts)
        } ?: return null

        val orientation = try {
            contentResolver.openInputStream(uri)?.use {
                ExifInterface(it).getAttributeInt(
                    ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL
                )
            } ?: ExifInterface.ORIENTATION_NORMAL
        } catch (_: Throwable) {
            ExifInterface.ORIENTATION_NORMAL
        }

        val m = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> m.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> m.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> m.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> m.postScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> m.postScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> {
                m.postRotate(90f)
                m.postScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_TRANSVERSE -> {
                m.postRotate(270f)
                m.postScale(-1f, 1f)
            }
            else -> return decoded
        }
        val rotated = Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, m, true)
        if (rotated !== decoded) decoded.recycle()
        return rotated
    }

    private fun syncControlsToCurrentTab() {
        syncingControls = true
        try {
            swScreenEnabled.text =
                if (lockView) "Change Lock Screen wallpaper" else "Change Home Screen wallpaper"
            swScreenEnabled.isChecked = Prefs.screenEnabled(this, lockView)
            updateFallbackButton()
            spStyle.setSelection(Prefs.style(this, lockView))
            swText.isChecked = Prefs.showText(this, lockView)
            swAuto.isChecked = Prefs.autoColors(this, lockView)

            val artSz = Prefs.artSize(this, lockView)
            val rot = Prefs.cassetteRotation(this, lockView)
            val ax = Prefs.artOffsetX(this, lockView)
            val ay = Prefs.artOffsetY(this, lockView)
            val bx = Prefs.bgOffsetX(this, lockView)
            val by = Prefs.bgOffsetY(this, lockView)
            val bl = Prefs.blurStrength(this, lockView)
            val tx = Prefs.textOffsetX(this, lockView)
            val ty = Prefs.textOffsetY(this, lockView)
            val ts = Prefs.textSize(this, lockView)

            slArtSize.value = artSz.toFloat()
            tvArtSize.text = "$artSz%"
            slRotation.value = rot.toFloat()
            tvRotation.text = "$rot°"
            slArtX.value = ax.toFloat()
            tvArtX.text = ax.toString()
            slArtY.value = ay.toFloat()
            tvArtY.text = ay.toString()
            slBgX.value = bx.toFloat()
            tvBgX.text = bx.toString()
            slBgY.value = by.toFloat()
            tvBgY.text = by.toString()
            slBlur.value = bl.toFloat()
            tvBlur.text = bl.toString()
            slTextX.value = tx.toFloat()
            tvTextX.text = tx.toString()
            slTextY.value = ty.toFloat()
            tvTextY.text = ty.toString()
            slTextSize.value = ts.toFloat()
            tvTextSize.text = "$ts%"

            cgTextAlign.check(alignIds[Prefs.textAlign(this, lockView).coerceIn(0, alignIds.size - 1)])
            cgTextColor.check(textColorIds[Prefs.textColorMode(this, lockView).coerceIn(0, textColorIds.size - 1)])
            swTextShadow.isChecked = Prefs.textShadow(this, lockView)
        } finally {
            syncingControls = false
        }
    }

    private fun bindSlider(
        header: View,
        slider: Slider,
        label: TextView,
        minVal: Int,
        maxVal: Int,
        defaultVal: Int,
        format: (Int) -> String = { it.toString() },
        save: (Int) -> Unit
    ) {
        slider.addOnChangeListener { _, value, fromUser ->
            val v = value.roundToInt().coerceIn(minVal, maxVal)
            label.text = format(v)
            if (fromUser && !syncingControls) {
                save(v)
                refresh()
            }
        }
        val detector = GestureDetector(this, object : GestureDetector.SimpleOnGestureListener() {
            override fun onDown(e: MotionEvent): Boolean = true

            override fun onDoubleTap(e: MotionEvent): Boolean {
                if (syncingControls) return false
                header.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                slider.value = defaultVal.toFloat()
                label.text = format(defaultVal)
                save(defaultVal)
                refresh()
                return true
            }
        })
        header.setOnTouchListener { v, event ->
            val handled = detector.onTouchEvent(event)
            if (event.action == MotionEvent.ACTION_UP) v.performClick()
            handled
        }
    }

    override fun onDestroy() {
        spinHandler.removeCallbacks(spinTick)
        iv.setImageBitmap(null)
        shown?.let { if (!it.isRecycled) it.recycle() }
        shown = null
        animBuffer?.let { if (!it.isRecycled) it.recycle() }
        animBuffer = null
        cachedPrepared?.recycle()
        cachedPrepared = null
        cachedPreparedKey = null
        super.onDestroy()
    }

    private fun isLiveWallpaperActive(): Boolean {
        return try {
            WallpaperManager.getInstance(this).wallpaperInfo?.packageName == packageName
        } catch (_: Throwable) {
            false
        }
    }

    private fun openLiveWallpaperPicker() {
        try {
            val intent = Intent(WallpaperManager.ACTION_CHANGE_LIVE_WALLPAPER).apply {
                putExtra(
                    WallpaperManager.EXTRA_LIVE_WALLPAPER_COMPONENT,
                    ComponentName(this@PreviewActivity, WaveWallLiveService::class.java)
                )
            }
            startActivity(intent)
        } catch (_: Throwable) {
            try {
                startActivity(Intent(WallpaperManager.ACTION_LIVE_WALLPAPER_CHOOSER))
            } catch (_: Throwable) {
                Toast.makeText(this, "Live wallpaper picker not available", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun activeEffectForCurrentTab(): Int = if (lockView) {
        when (Prefs.lockEffect(this)) {
            6 -> WallpaperMaker.EFFECT_DEFAULT
            7 -> WallpaperMaker.EFFECT_ZOOM
            8 -> WallpaperMaker.EFFECT_STRETCH
            9 -> WallpaperMaker.EFFECT_SOFT_FADE
            10 -> WallpaperMaker.EFFECT_CASSETTE
            0 -> -1
            else -> Prefs.lockEffect(this)
        }
    } else {
        Prefs.effect(this)
    }

    private fun shouldAnimatePreview(): Boolean {
        val eff = activeEffectForCurrentTab()
        val isAnimStyle = eff == WallpaperMaker.EFFECT_CD || eff == WallpaperMaker.EFFECT_CASSETTE
        val art = NowPlaying.art
        return isAnimStyle && NowPlaying.isPlaying && art != null && !art.isRecycled
    }

    private fun updatePreviewAnimation() {
        spinHandler.removeCallbacks(spinTick)
        if (resumed && shouldAnimatePreview()) {
            lastSpinMs = SystemClock.elapsedRealtime()
            spinHandler.postDelayed(spinTick, 40L)
        } else {
            lastSpinMs = 0L
        }
    }

    private fun drawAnimatedPreviewFrame() {
        val prep = cachedPrepared ?: return
        if (prep.art.isRecycled) return
        val (screenW, screenH) = WallpaperMaker.screenSize(this)
        val bw = (screenW / 2).coerceAtLeast(1)
        val bh = (screenH / 2).coerceAtLeast(1)

        // Ping-pong two half-res buffers so ImageView always uploads the new frame on every GPU
        val prev = shown
        val reuse = animBuffer
        val target = if (reuse != null && !reuse.isRecycled && reuse.width == bw && reuse.height == bh) {
            reuse
        } else {
            reuse?.let { if (!it.isRecycled) it.recycle() }
            Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888)
        }

        val eff = activeEffectForCurrentTab()
        val title = NowPlaying.title ?: "Sample song"
        val artist = NowPlaying.artist ?: "Sample artist"
        val layout = WallpaperMaker.readLayout(this, lockView)
        val showText = Prefs.showText(this, lockView)
        val c = Canvas(target)
        c.scale(bw.toFloat() / screenW, bh.toFloat() / screenH)
        WallpaperMaker.renderAnimatedFrame(
            c, prep, title, artist, screenW, screenH, eff, layout, showText,
            spinDeg = spinDeg, tapeProgress = NowPlaying.progressFraction()
        )
        iv.setImageBitmap(target)
        shown = target
        animBuffer = prev
    }

    /** Shows the effect row for the screen being previewed and context-relevant options. */
    private fun updateOptionsVisibility() {
        llHomeEffects.visibility = if (lockView) View.GONE else View.VISIBLE
        llLockEffects.visibility = if (lockView) View.VISIBLE else View.GONE

        val showDefaultOptions =
            if (lockView) Prefs.lockEffect(this) == 6
            else Prefs.effect(this) == WallpaperMaker.EFFECT_DEFAULT
        val defaultVis = if (showDefaultOptions) View.VISIBLE else View.GONE
        tvDefaultHint.visibility = defaultVis
        spStyle.visibility = defaultVis

        val style = Prefs.style(this, lockView)
        val usesAutoColor = showDefaultOptions &&
            (style == WallpaperMaker.STYLE_SOLID || style == WallpaperMaker.STYLE_GRADIENT)
        swAuto.visibility = if (usesAutoColor) View.VISIBLE else View.GONE

        val activeEffect = activeEffectForCurrentTab()
        val isEdgeStyle = activeEffect == WallpaperMaker.EFFECT_STRETCH ||
            activeEffect == WallpaperMaker.EFFECT_SOFT_FADE
        val hasBlurBg = !showDefaultOptions || style == WallpaperMaker.STYLE_BLUR
        llBgControls.visibility = if (isEdgeStyle) View.GONE else View.VISIBLE
        llBlurControls.visibility = if (hasBlurBg) View.VISIBLE else View.GONE
        llRotationControls.visibility =
            if (activeEffect == WallpaperMaker.EFFECT_CASSETTE) View.VISIBLE else View.GONE

        swText.visibility = View.VISIBLE
        llTextControls.visibility = if (Prefs.showText(this, lockView)) View.VISIBLE else View.GONE
        updatePreviewAnimation()
    }

    private fun refresh() {
        val art = NowPlaying.art ?: sampleArt()
        val title = NowPlaying.title ?: "Sample song"
        val artist = NowPlaying.artist ?: "Sample artist"
        val layout = WallpaperMaker.readLayout(this, lockView)
        val needBlur = if (lockView) {
            WallpaperMaker.needsSharedBlurForLock(Prefs.lockEffect(this))
        } else {
            WallpaperMaker.needsSharedBlur(Prefs.effect(this))
        }

        val prepKey = if (needBlur) {
            "${System.identityHashCode(art)}:${art.width}x${art.height}:1:${layout.bgX}:${layout.bgY}:${layout.blurStrength}"
        } else {
            "${System.identityHashCode(art)}:${art.width}x${art.height}:0"
        }
        val prepared = if (prepKey == cachedPreparedKey && cachedPrepared != null) {
            cachedPrepared!!
        } else {
            cachedPrepared?.recycle()
            WallpaperMaker.prepare(this, art, layout, needBlur = needBlur).also {
                cachedPrepared = it
                cachedPreparedKey = prepKey
            }
        }

        val bmp = if (lockView) {
            WallpaperMaker.buildLock(this, prepared, title, artist, layout, spinDeg = spinDeg)
        } else {
            WallpaperMaker.buildHome(
                this, prepared, title, artist, Prefs.effect(this), layout,
                isLock = false, spinDeg = spinDeg
            )
        }

        val old = shown
        iv.setImageBitmap(bmp)
        shown = bmp
        if (old != null && !old.isRecycled) old.recycle()
        NowPlaying.onLiveChange?.invoke()
    }

    private fun sampleArt(): Bitmap {
        val b = Bitmap.createBitmap(600, 600, Bitmap.Config.ARGB_8888)
        val p = Paint()
        p.shader = LinearGradient(
            0f, 0f, 600f, 600f, 0xFFFF7043.toInt(), 0xFF5C6BC0.toInt(), Shader.TileMode.CLAMP
        )
        Canvas(b).drawRect(0f, 0f, 600f, 600f, p)
        return b
    }
}