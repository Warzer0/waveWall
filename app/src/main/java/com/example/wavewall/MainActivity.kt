package com.example.wavewall

import android.content.ComponentName
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.View
import android.widget.Button
import android.widget.CompoundButton
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.NotificationManagerCompat
import java.io.File

class MainActivity : AppCompatActivity() {

    private lateinit var tvStatus: TextView
    private lateinit var tvAccess: TextView
    private lateinit var ivArt: ImageView
    private lateinit var btnHome: Button
    private lateinit var btnLock: Button
    private var promptShown = false

    private val pickHome =
        registerForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
            if (uri != null) saveOriginal(uri, "original_home.png", "Home screen")
        }

    private val pickLock =
        registerForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
            if (uri != null) saveOriginal(uri, "original_lock.png", "Lock screen")
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        tvStatus = findViewById(R.id.tvStatus)
        tvAccess = findViewById(R.id.tvAccess)
        ivArt = findViewById(R.id.ivArt)
        btnHome = findViewById(R.id.btnHome)
        btnLock = findViewById(R.id.btnLock)

        // On / off switch (turning it off restores your wallpapers, turning it on resets the listener)
        val swEnabled = findViewById<CompoundButton>(R.id.swEnabled)
        swEnabled.isChecked = Prefs.enabled(this)
        swEnabled.setOnCheckedChangeListener { _, on ->
            Prefs.setEnabled(this, on)
            if (on) restartListener(this)
            WallpaperController.resetState()
            WallpaperController.update(this)
        }

        // Smooth fade
        val swFade = findViewById<CompoundButton>(R.id.swFade)
        swFade.isChecked = Prefs.fade(this)
        swFade.setOnCheckedChangeListener { _, on -> Prefs.setFade(this, on) }

        findViewById<Button>(R.id.btnStyle).setOnClickListener {
            startActivity(Intent(this, PreviewActivity::class.java))
        }

        btnHome.setOnClickListener { pickHome.launch("image/*") }
        btnLock.setOnClickListener { pickLock.launch("image/*") }

        tvAccess.setOnClickListener { openNotificationAccess() }

        val tvAutostart = findViewById<TextView>(R.id.tvAutostart)
        val maker = "${Build.MANUFACTURER} ${Build.BRAND}".lowercase()
        val isXiaomi = maker.contains("xiaomi") || maker.contains("redmi") || maker.contains("poco")
        tvAutostart.visibility = if (isXiaomi) View.VISIBLE else View.GONE
        tvAutostart.setOnClickListener { openAutostart() }

        updateFallbackLabels()
    }

    private fun updateFallbackLabels() {
        val homeSaved = File(filesDir, "original_home.png").exists()
        val lockSaved = File(filesDir, "original_lock.png").exists()
        btnHome.text = if (homeSaved) "Home fallback wallpaper (Saved)" else "Home fallback wallpaper (Not set)"
        btnLock.text = if (lockSaved) "Lock fallback wallpaper (Saved)" else "Lock fallback wallpaper (Not set)"
    }

    override fun onResume() {
        super.onResume()
        NowPlaying.onChange = { runOnUiThread { render() } }
        render()
        updateFallbackLabels()

        val hasAccess = hasNotificationAccess()
        tvAccess.text =
            if (hasAccess) "Notification access: ON" else "Notification access: OFF (tap to fix)"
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
        NowPlaying.onChange = null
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
        } catch (e: Throwable) {
            startActivity(
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName"))
            )
        }
    }

    private fun saveOriginal(uri: Uri, fileName: String, label: String) {
        try {
            val bmp = contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it)
            }
            if (bmp == null) {
                Toast.makeText(this, "Could not read that image", Toast.LENGTH_SHORT).show()
                return
            }
            File(filesDir, fileName).outputStream().use {
                bmp.compress(Bitmap.CompressFormat.PNG, 100, it)
            }
            updateFallbackLabels()
            Toast.makeText(this, "$label wallpaper saved", Toast.LENGTH_SHORT).show()
        } catch (e: Throwable) {
            Toast.makeText(this, "Save failed: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    private fun render() {
        val title = NowPlaying.title
        val artist = NowPlaying.artist
        val playing = NowPlaying.isPlaying && title != null

        tvStatus.text =
            if (playing) "$title — ${artist ?: ""}"
            else getString(R.string.status_idle)

        ivArt.setImageBitmap(if (playing) NowPlaying.art else null)
    }
}