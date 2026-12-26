package com.example.wavewall

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.os.Bundle
import android.view.View
import android.widget.AdapterView
import android.widget.CompoundButton
import android.widget.ImageView
import android.widget.Spinner
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.chip.ChipGroup
import com.google.android.material.slider.Slider
import com.google.android.material.tabs.TabLayout
import kotlin.math.roundToInt

class PreviewActivity : AppCompatActivity() {

    private lateinit var iv: ImageView
    private lateinit var spStyle: Spinner
    private lateinit var swText: CompoundButton
    private lateinit var swAuto: CompoundButton
    private lateinit var tvDefaultHint: TextView
    private lateinit var llHomeEffects: View
    private lateinit var llLockEffects: View
    private lateinit var llTextControls: View
    private lateinit var cgTextAlign: ChipGroup
    private lateinit var cgTextColor: ChipGroup
    private lateinit var swTextShadow: CompoundButton

    private lateinit var slArtX: Slider
    private lateinit var slArtY: Slider
    private lateinit var slBgX: Slider
    private lateinit var slBgY: Slider
    private lateinit var slTextX: Slider
    private lateinit var slTextY: Slider
    private lateinit var slTextSize: Slider

    private lateinit var tvArtX: TextView
    private lateinit var tvArtY: TextView
    private lateinit var tvBgX: TextView
    private lateinit var tvBgY: TextView
    private lateinit var tvTextX: TextView
    private lateinit var tvTextY: TextView
    private lateinit var tvTextSize: TextView

    private var shown: Bitmap? = null
    private var cachedPrepared: WallpaperMaker.Prepared? = null
    private var cachedPreparedKey: String? = null
    private var lockView = false
    private var syncingControls = false

    // home chip id -> effect number (same order as WallpaperMaker.EFFECT_*)
    private val effectIds = listOf(
        R.id.chipDefault, R.id.chipBlur, R.id.chipSquare,
        R.id.chipCover, R.id.chipGlass, R.id.chipCd, R.id.chipZoom,
        R.id.chipStretch, R.id.chipSoftFade
    )

    // lock chip id -> lock effect number (0 = Lock look, 1-5 = same effects, 6 = Classic, 7 = Zoom Blur, 8 = Edge Stretch, 9 = Soft Fade)
    private val lockEffectIds = listOf(
        R.id.chipLockLook, R.id.chipLBlur, R.id.chipLSquare,
        R.id.chipLCover, R.id.chipLGlass, R.id.chipLCd, R.id.chipLClassic, R.id.chipLZoom,
        R.id.chipLStretch, R.id.chipLSoftFade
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
        spStyle = findViewById(R.id.spStyle)
        swText = findViewById(R.id.swText)
        swAuto = findViewById(R.id.swAuto)
        tvDefaultHint = findViewById(R.id.tvDefaultHint)
        llHomeEffects = findViewById(R.id.llHomeEffects)
        llLockEffects = findViewById(R.id.llLockEffects)
        llTextControls = findViewById(R.id.llTextControls)
        val tabLayoutScreens = findViewById<TabLayout>(R.id.tabLayoutScreens)
        val cgEffect = findViewById<ChipGroup>(R.id.cgEffect)
        val cgLockEffect = findViewById<ChipGroup>(R.id.cgLockEffect)
        cgTextAlign = findViewById(R.id.cgTextAlign)
        cgTextColor = findViewById(R.id.cgTextColor)
        swTextShadow = findViewById(R.id.swTextShadow)

        slArtX = findViewById(R.id.slArtX)
        slArtY = findViewById(R.id.slArtY)
        slBgX = findViewById(R.id.slBgX)
        slBgY = findViewById(R.id.slBgY)
        slTextX = findViewById(R.id.slTextX)
        slTextY = findViewById(R.id.slTextY)
        slTextSize = findViewById(R.id.slTextSize)

        tvArtX = findViewById(R.id.tvArtX)
        tvArtY = findViewById(R.id.tvArtY)
        tvBgX = findViewById(R.id.tvBgX)
        tvBgY = findViewById(R.id.tvBgY)
        tvTextX = findViewById(R.id.tvTextX)
        tvTextY = findViewById(R.id.tvTextY)
        tvTextSize = findViewById(R.id.tvTextSize)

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

        // Position sliders (-100..100, 0 = center) & text size (50%..200%, 100% = default)
        bindSlider(slArtX, tvArtX, -100, 100) { Prefs.setArtOffsetX(this, it, lockView) }
        bindSlider(slArtY, tvArtY, -100, 100) { Prefs.setArtOffsetY(this, it, lockView) }
        bindSlider(slBgX, tvBgX, -100, 100) { Prefs.setBgOffsetX(this, it, lockView) }
        bindSlider(slBgY, tvBgY, -100, 100) { Prefs.setBgOffsetY(this, it, lockView) }
        bindSlider(slTextX, tvTextX, -100, 100) { Prefs.setTextOffsetX(this, it, lockView) }
        bindSlider(slTextY, tvTextY, -100, 100) { Prefs.setTextOffsetY(this, it, lockView) }
        bindSlider(
            slTextSize, tvTextSize, Prefs.TEXT_SIZE_MIN, Prefs.TEXT_SIZE_MAX,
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

    private fun syncControlsToCurrentTab() {
        syncingControls = true
        try {
            spStyle.setSelection(Prefs.style(this, lockView))
            swText.isChecked = Prefs.showText(this, lockView)
            swAuto.isChecked = Prefs.autoColors(this, lockView)

            val ax = Prefs.artOffsetX(this, lockView)
            val ay = Prefs.artOffsetY(this, lockView)
            val bx = Prefs.bgOffsetX(this, lockView)
            val by = Prefs.bgOffsetY(this, lockView)
            val tx = Prefs.textOffsetX(this, lockView)
            val ty = Prefs.textOffsetY(this, lockView)
            val ts = Prefs.textSize(this, lockView)

            slArtX.value = ax.toFloat()
            tvArtX.text = ax.toString()
            slArtY.value = ay.toFloat()
            tvArtY.text = ay.toString()
            slBgX.value = bx.toFloat()
            tvBgX.text = bx.toString()
            slBgY.value = by.toFloat()
            tvBgY.text = by.toString()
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
        slider: Slider,
        label: TextView,
        minVal: Int,
        maxVal: Int,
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
    }

    override fun onPause() {
        super.onPause()
        WallpaperController.resetState()
        WallpaperController.update(this)
    }

    override fun onDestroy() {
        iv.setImageBitmap(null)
        shown?.let { if (!it.isRecycled) it.recycle() }
        shown = null
        cachedPrepared?.recycle()
        cachedPrepared = null
        cachedPreparedKey = null
        super.onDestroy()
    }

    /** Shows the effect row for the screen being previewed and context-relevant options. */
    private fun updateOptionsVisibility() {
        llHomeEffects.visibility = if (lockView) View.GONE else View.VISIBLE
        llLockEffects.visibility = if (lockView) View.VISIBLE else View.GONE

        val showDefaultOptions =
            if (lockView) Prefs.lockEffect(this) == 6
            else Prefs.effect(this) == WallpaperMaker.EFFECT_DEFAULT
        val vis = if (showDefaultOptions) View.VISIBLE else View.GONE
        tvDefaultHint.visibility = vis
        spStyle.visibility = vis
        swAuto.visibility = vis

        val activeEffect = if (lockView) {
            when (Prefs.lockEffect(this)) {
                6 -> WallpaperMaker.EFFECT_DEFAULT
                7 -> WallpaperMaker.EFFECT_ZOOM
                8 -> WallpaperMaker.EFFECT_STRETCH
                9 -> WallpaperMaker.EFFECT_SOFT_FADE
                0 -> -1
                else -> Prefs.lockEffect(this)
            }
        } else {
            Prefs.effect(this)
        }
        val supportsText = activeEffect == WallpaperMaker.EFFECT_DEFAULT ||
            activeEffect == WallpaperMaker.EFFECT_COVER_CARD ||
            activeEffect == WallpaperMaker.EFFECT_GLASS_CARD
        swText.visibility = if (supportsText) View.VISIBLE else View.GONE
        llTextControls.visibility =
            if (supportsText && Prefs.showText(this, lockView)) View.VISIBLE else View.GONE
    }

    private fun refresh() {
        val art = NowPlaying.art ?: sampleArt()
        val title = NowPlaying.title ?: "Sample song"
        val artist = NowPlaying.artist ?: "Sample artist"
        val layout = WallpaperMaker.readLayout(this, lockView)

        val prepKey = "${System.identityHashCode(art)}:${art.width}x${art.height}:${layout.bgX}:${layout.bgY}"
        val prepared = if (prepKey == cachedPreparedKey && cachedPrepared != null) {
            cachedPrepared!!
        } else {
            cachedPrepared?.recycle()
            WallpaperMaker.prepare(this, art, layout).also {
                cachedPrepared = it
                cachedPreparedKey = prepKey
            }
        }

        val bmp = if (lockView) {
            WallpaperMaker.buildLock(this, prepared, title, artist, layout)
        } else {
            WallpaperMaker.buildHome(
                this, prepared, title, artist, Prefs.effect(this), layout, isLock = false
            )
        }

        val old = shown
        iv.setImageBitmap(bmp)
        shown = bmp
        if (old != null && !old.isRecycled) old.recycle()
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