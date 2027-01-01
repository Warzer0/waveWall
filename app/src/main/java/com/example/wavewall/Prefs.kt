package com.example.wavewall

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Color
import android.service.notification.NotificationListenerService
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.TextView

object Prefs {
    private fun sp(ctx: Context) =
        ctx.applicationContext.getSharedPreferences("wavewall_settings", Context.MODE_PRIVATE)

    fun enabled(ctx: Context) = sp(ctx).getBoolean("enabled", true)
    fun setEnabled(ctx: Context, v: Boolean) = sp(ctx).edit().putBoolean("enabled", v).apply()

    // Home screen effect: 0 = Default (your original look), 1 = Blur, 2 = Square,
    // 3 = Cover Card, 4 = Glass Card, 5 = Spinning CD, 6 = Zoom Blur, 7 = Edge Stretch, 8 = Soft Fade, 9 = Cassette
    fun effect(ctx: Context) = sp(ctx).getInt("effect", 0)
    fun setEffect(ctx: Context, v: Int) = sp(ctx).edit().putInt("effect", v).apply()

    // Lock screen effect: 0 = Lock look (default), 1 = Blur, 2 = Square, 3 = Cover Card,
    // 4 = Glass Card, 5 = Spinning CD, 6 = Classic, 7 = Zoom Blur, 8 = Edge Stretch, 9 = Soft Fade, 10 = Cassette
    fun lockEffect(ctx: Context) = sp(ctx).getInt("lockEffect", 0)
    fun setLockEffect(ctx: Context, v: Int) = sp(ctx).edit().putInt("lockEffect", v).apply()

    private fun k(base: String, isLock: Boolean) = if (isLock) "lock_$base" else base

    // Used by the Default / Classic look only: 0 = blurred background, 1 = solid, 2 = gradient, 3 = art only
    fun style(ctx: Context, isLock: Boolean = false) =
        sp(ctx).getInt(k("style", isLock), 0)
    fun setStyle(ctx: Context, v: Int, isLock: Boolean = false) =
        sp(ctx).edit().putInt(k("style", isLock), v).apply()

    fun showText(ctx: Context, isLock: Boolean = false) =
        sp(ctx).getBoolean(k("showText", isLock), true)
    fun setShowText(ctx: Context, v: Boolean, isLock: Boolean = false) =
        sp(ctx).edit().putBoolean(k("showText", isLock), v).apply()

    fun autoColors(ctx: Context, isLock: Boolean = false) =
        sp(ctx).getBoolean(k("autoColors", isLock), true)
    fun setAutoColors(ctx: Context, v: Boolean, isLock: Boolean = false) =
        sp(ctx).edit().putBoolean(k("autoColors", isLock), v).apply()

    // 0 = home + lock, 1 = home only, 2 = lock only (legacy fallback for screenEnabled)
    fun target(ctx: Context) = sp(ctx).getInt("target", 0)
    fun setTarget(ctx: Context, v: Int) = sp(ctx).edit().putInt("target", v).apply()

    fun screenEnabled(ctx: Context, isLock: Boolean): Boolean {
        val key = if (isLock) "lock_enabled" else "home_enabled"
        val p = sp(ctx)
        if (p.contains(key)) return p.getBoolean(key, false)
        if (p.contains("target")) {
            return when (p.getInt("target", 0)) {
                1 -> !isLock
                2 -> isLock
                else -> true
            }
        }
        return false
    }

    fun setScreenEnabled(ctx: Context, v: Boolean, isLock: Boolean) {
        val key = if (isLock) "lock_enabled" else "home_enabled"
        sp(ctx).edit().putBoolean(key, v).apply()
    }

    fun fade(ctx: Context) = sp(ctx).getBoolean("fade", false)
    fun setFade(ctx: Context, v: Boolean) = sp(ctx).edit().putBoolean("fade", v).apply()

    // Layout controls (-100..100, 0 = default center) — stored independently for Home and Lock
    const val TEXT_ALIGN_LEFT = 0
    const val TEXT_ALIGN_CENTER = 1
    const val TEXT_ALIGN_RIGHT = 2

    const val TEXT_COLOR_AUTO = 0
    const val TEXT_COLOR_LIGHT = 1
    const val TEXT_COLOR_DARK = 2

    const val TEXT_SIZE_MIN = 50
    const val TEXT_SIZE_MAX = 200
    const val TEXT_SIZE_DEFAULT = 100

    const val ART_SIZE_MIN = 40
    const val ART_SIZE_MAX = 150
    const val ART_SIZE_DEFAULT = 100

    const val BLUR_MIN = 0
    const val BLUR_MAX = 100
    const val BLUR_DEFAULT = 50

    const val CASSETTE_ROT_MIN = -180
    const val CASSETTE_ROT_MAX = 180
    const val CASSETTE_ROT_DEFAULT = 0

    fun artSize(ctx: Context, isLock: Boolean = false) =
        sp(ctx).getInt(k("artSize", isLock), ART_SIZE_DEFAULT)
            .coerceIn(ART_SIZE_MIN, ART_SIZE_MAX)
    fun setArtSize(ctx: Context, v: Int, isLock: Boolean = false) =
        sp(ctx).edit().putInt(k("artSize", isLock), v.coerceIn(ART_SIZE_MIN, ART_SIZE_MAX)).apply()

    fun cassetteRotation(ctx: Context, isLock: Boolean = false) =
        sp(ctx).getInt(k("cassetteRotation", isLock), CASSETTE_ROT_DEFAULT)
            .coerceIn(CASSETTE_ROT_MIN, CASSETTE_ROT_MAX)
    fun setCassetteRotation(ctx: Context, v: Int, isLock: Boolean = false) =
        sp(ctx).edit().putInt(
            k("cassetteRotation", isLock), v.coerceIn(CASSETTE_ROT_MIN, CASSETTE_ROT_MAX)
        ).apply()

    fun artOffsetX(ctx: Context, isLock: Boolean = false) =
        sp(ctx).getInt(k("artOffsetX", isLock), 0).coerceIn(-100, 100)
    fun setArtOffsetX(ctx: Context, v: Int, isLock: Boolean = false) =
        sp(ctx).edit().putInt(k("artOffsetX", isLock), v.coerceIn(-100, 100)).apply()

    fun artOffsetY(ctx: Context, isLock: Boolean = false) =
        sp(ctx).getInt(k("artOffsetY", isLock), 0).coerceIn(-100, 100)
    fun setArtOffsetY(ctx: Context, v: Int, isLock: Boolean = false) =
        sp(ctx).edit().putInt(k("artOffsetY", isLock), v.coerceIn(-100, 100)).apply()

    fun bgOffsetX(ctx: Context, isLock: Boolean = false) =
        sp(ctx).getInt(k("bgOffsetX", isLock), 0).coerceIn(-100, 100)
    fun setBgOffsetX(ctx: Context, v: Int, isLock: Boolean = false) =
        sp(ctx).edit().putInt(k("bgOffsetX", isLock), v.coerceIn(-100, 100)).apply()

    fun bgOffsetY(ctx: Context, isLock: Boolean = false) =
        sp(ctx).getInt(k("bgOffsetY", isLock), 0).coerceIn(-100, 100)
    fun setBgOffsetY(ctx: Context, v: Int, isLock: Boolean = false) =
        sp(ctx).edit().putInt(k("bgOffsetY", isLock), v.coerceIn(-100, 100)).apply()

    fun textOffsetX(ctx: Context, isLock: Boolean = false) =
        sp(ctx).getInt(k("textOffsetX", isLock), 0).coerceIn(-100, 100)
    fun setTextOffsetX(ctx: Context, v: Int, isLock: Boolean = false) =
        sp(ctx).edit().putInt(k("textOffsetX", isLock), v.coerceIn(-100, 100)).apply()

    fun textOffsetY(ctx: Context, isLock: Boolean = false) =
        sp(ctx).getInt(k("textOffsetY", isLock), 0).coerceIn(-100, 100)
    fun setTextOffsetY(ctx: Context, v: Int, isLock: Boolean = false) =
        sp(ctx).edit().putInt(k("textOffsetY", isLock), v.coerceIn(-100, 100)).apply()

    fun textAlign(ctx: Context, isLock: Boolean = false) =
        sp(ctx).getInt(k("textAlign", isLock), TEXT_ALIGN_CENTER).coerceIn(0, 2)
    fun setTextAlign(ctx: Context, v: Int, isLock: Boolean = false) =
        sp(ctx).edit().putInt(k("textAlign", isLock), v.coerceIn(0, 2)).apply()

    fun textColorMode(ctx: Context, isLock: Boolean = false) =
        sp(ctx).getInt(k("textColorMode", isLock), TEXT_COLOR_AUTO).coerceIn(0, 2)
    fun setTextColorMode(ctx: Context, v: Int, isLock: Boolean = false) =
        sp(ctx).edit().putInt(k("textColorMode", isLock), v.coerceIn(0, 2)).apply()

    fun textShadow(ctx: Context, isLock: Boolean = false) =
        sp(ctx).getBoolean(k("textShadow", isLock), true)
    fun setTextShadow(ctx: Context, v: Boolean, isLock: Boolean = false) =
        sp(ctx).edit().putBoolean(k("textShadow", isLock), v).apply()

    fun textSize(ctx: Context, isLock: Boolean = false) =
        sp(ctx).getInt(k("textSize", isLock), TEXT_SIZE_DEFAULT)
            .coerceIn(TEXT_SIZE_MIN, TEXT_SIZE_MAX)
    fun setTextSize(ctx: Context, v: Int, isLock: Boolean = false) =
        sp(ctx).edit().putInt(k("textSize", isLock), v.coerceIn(TEXT_SIZE_MIN, TEXT_SIZE_MAX)).apply()

    fun blurStrength(ctx: Context, isLock: Boolean = false) =
        sp(ctx).getInt(k("blurStrength", isLock), BLUR_DEFAULT)
            .coerceIn(BLUR_MIN, BLUR_MAX)
    fun setBlurStrength(ctx: Context, v: Int, isLock: Boolean = false) =
        sp(ctx).edit().putInt(k("blurStrength", isLock), v.coerceIn(BLUR_MIN, BLUR_MAX)).apply()

    fun resetLayout(ctx: Context, isLock: Boolean = false) {
        sp(ctx).edit()
            .putInt(k("artSize", isLock), ART_SIZE_DEFAULT)
            .putInt(k("cassetteRotation", isLock), CASSETTE_ROT_DEFAULT)
            .putInt(k("artOffsetX", isLock), 0)
            .putInt(k("artOffsetY", isLock), 0)
            .putInt(k("bgOffsetX", isLock), 0)
            .putInt(k("bgOffsetY", isLock), 0)
            .putInt(k("textOffsetX", isLock), 0)
            .putInt(k("textOffsetY", isLock), 0)
            .putInt(k("textAlign", isLock), TEXT_ALIGN_CENTER)
            .putInt(k("textColorMode", isLock), TEXT_COLOR_AUTO)
            .putBoolean(k("textShadow", isLock), true)
            .putInt(k("textSize", isLock), TEXT_SIZE_DEFAULT)
            .putInt(k("blurStrength", isLock), BLUR_DEFAULT)
            .apply()
    }

    // Normal (fallback) wallpaper crop state — stored independently for Home and Lock
    fun cropZoom(ctx: Context, isLock: Boolean = false) =
        sp(ctx).getFloat(k("cropZoom", isLock), 1f).coerceIn(1f, 4f)
    fun cropRotation(ctx: Context, isLock: Boolean = false) =
        sp(ctx).getFloat(k("cropRotation", isLock), 0f).coerceIn(-180f, 180f)
    fun cropOffsetX(ctx: Context, isLock: Boolean = false) =
        sp(ctx).getFloat(k("cropOffsetX", isLock), 0f)
    fun cropOffsetY(ctx: Context, isLock: Boolean = false) =
        sp(ctx).getFloat(k("cropOffsetY", isLock), 0f)

    fun saveCrop(
        ctx: Context, isLock: Boolean,
        zoom: Float, rotation: Float, offsetXFrac: Float, offsetYFrac: Float
    ) {
        sp(ctx).edit()
            .putFloat(k("cropZoom", isLock), zoom.coerceIn(1f, 4f))
            .putFloat(k("cropRotation", isLock), rotation.coerceIn(-180f, 180f))
            .putFloat(k("cropOffsetX", isLock), offsetXFrac)
            .putFloat(k("cropOffsetY", isLock), offsetYFrac)
            .apply()
    }

    fun resetCrop(ctx: Context, isLock: Boolean = false) {
        sp(ctx).edit()
            .remove(k("cropZoom", isLock))
            .remove(k("cropRotation", isLock))
            .remove(k("cropOffsetX", isLock))
            .remove(k("cropOffsetY", isLock))
            .apply()
    }
}

/** Forces Android to disconnect and reconnect the notification listener. */
fun restartListener(ctx: Context) {
    try {
        val cn = ComponentName(ctx, SpotifyListenerService::class.java)
        val pm = ctx.packageManager
        pm.setComponentEnabledSetting(
            cn, PackageManager.COMPONENT_ENABLED_STATE_DISABLED, PackageManager.DONT_KILL_APP
        )
        pm.setComponentEnabledSetting(
            cn, PackageManager.COMPONENT_ENABLED_STATE_ENABLED, PackageManager.DONT_KILL_APP
        )
        NotificationListenerService.requestRebind(cn)
    } catch (_: Throwable) {
    }
}

fun whiteAdapter(ctx: Context, items: List<String>): ArrayAdapter<String> =
    object : ArrayAdapter<String>(ctx, android.R.layout.simple_spinner_item, items) {
        init {
            setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
        }

        override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
            val v = super.getView(position, convertView, parent) as TextView
            v.setTextColor(Color.WHITE)
            return v
        }

        override fun getDropDownView(position: Int, convertView: View?, parent: ViewGroup): View {
            val v = super.getDropDownView(position, convertView, parent) as TextView
            v.setTextColor(Color.WHITE)
            v.setBackgroundColor(0xFF1A1A24.toInt())
            return v
        }
    }