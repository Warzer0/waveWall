package com.example.wavewall

import android.app.Notification
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.drawable.BitmapDrawable
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Log
import androidx.core.content.ContextCompat
import java.net.HttpURLConnection
import java.net.URL

class SpotifyListenerService : NotificationListenerService() {

    private val main = Handler(Looper.getMainLooper())

    private var controller: MediaController? = null
    private var sessionManager: MediaSessionManager? = null
    private var receiverRegistered = false
    private var lastTriedArtUri: String? = null

    private val pushWallpaper = Runnable { WallpaperController.update(applicationContext) }

    private val sessionsListener =
        MediaSessionManager.OnActiveSessionsChangedListener { attachToPlayer(it) }

    private val controllerCallback = object : MediaController.Callback() {
        override fun onMetadataChanged(metadata: MediaMetadata?) = publish()
        override fun onPlaybackStateChanged(state: PlaybackState?) = publish()
        override fun onSessionDestroyed() = attachToPlayer(null)
    }

    private val packageReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.getBooleanExtra(Intent.EXTRA_REPLACING, false)) return
            if (intent.data?.schemeSpecificPart == controller?.packageName) {
                Log.d("WaveWall", "Player removed")
                attachToPlayer(null)
            }
        }
    }

    override fun onListenerConnected() {
        val sm = getSystemService(MEDIA_SESSION_SERVICE) as MediaSessionManager
        sessionManager = sm
        val component = ComponentName(this, SpotifyListenerService::class.java)

        try {
            sm.removeOnActiveSessionsChangedListener(sessionsListener)
            sm.addOnActiveSessionsChangedListener(sessionsListener, component)
            attachToPlayer(sm.getActiveSessions(component))
        } catch (e: SecurityException) {
            Log.e("WaveWall", "No notification access", e)
        }

        if (!receiverRegistered) {
            val filter = IntentFilter().apply {
                addAction(Intent.ACTION_PACKAGE_REMOVED)
                addAction(Intent.ACTION_PACKAGE_FULLY_REMOVED)
                addDataScheme("package")
            }
            ContextCompat.registerReceiver(
                this, packageReceiver, filter, ContextCompat.RECEIVER_EXPORTED
            )
            receiverRegistered = true
        }
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        val c = controller ?: return
        if (sbn == null || sbn.packageName != c.packageName) return
        if (NowPlaying.title == null) return
        tryApplyNotificationArt(sbn, NowPlaying.title)
    }

    override fun onListenerDisconnected() {
        cleanup()
        try {
            requestRebind(ComponentName(this, SpotifyListenerService::class.java))
        } catch (e: Throwable) {
            Log.e("WaveWall", "Rebind failed", e)
        }
    }

    override fun onDestroy() {
        cleanup()
        super.onDestroy()
    }

    private fun cleanup() {
        main.removeCallbacks(pushWallpaper)
        controller?.unregisterCallback(controllerCallback)
        controller = null
        try {
            sessionManager?.removeOnActiveSessionsChangedListener(sessionsListener)
        } catch (_: Throwable) {
        }
        if (receiverRegistered) {
            try {
                unregisterReceiver(packageReceiver)
            } catch (_: Throwable) {
            }
            receiverRegistered = false
        }
    }

    companion object {
        private val IGNORED_PACKAGES = setOf(
            "com.google.android.youtube"
        )
        private val SPOTIFY_ALBUM_ID =
            Regex("(ab67616d)(?:0000(?:4851|1e02|b273))([0-9a-f]+)", RegexOption.IGNORE_CASE)
        private val SPOTIFY_SCHEME_ID =
            Regex("^spotify:image:([0-9a-f]+)$", RegexOption.IGNORE_CASE)
    }

    /**
     * Resolves Spotify artwork URIs (including spotify:image:... and smaller i.scdn.co sizes)
     * to the same high-res path KLWP uses: https://image-cdn.spotifycdn.com/image/ab67616d0000b273<hash>,
     * falling back immediately to the original URI if needed. Non-Spotify URIs are untouched.
     */
    private fun artUrlCandidates(uriStr: String): List<String> {
        val trimmed = uriStr.trim()
        val out = LinkedHashSet<String>()
        val schemeMatch = SPOTIFY_SCHEME_ID.find(trimmed)
        val parsed = try {
            Uri.parse(trimmed)
        } catch (_: Throwable) {
            null
        }
        val normalizedId = schemeMatch?.groupValues?.get(1)
            ?: if (trimmed.contains("scdn.co/image/") || trimmed.contains("spotifycdn.com/image/")) {
                parsed?.lastPathSegment
            } else null

        if (!normalizedId.isNullOrBlank()) {
            val albumMatch = SPOTIFY_ALBUM_ID.matchEntire(normalizedId)
            if (albumMatch != null) {
                val prefix = albumMatch.groupValues[1]
                val hash = albumMatch.groupValues[2]
                out.add("https://image-cdn.spotifycdn.com/image/${prefix}0000b273$hash")
            }
        }

        if (trimmed.startsWith("http://") || trimmed.startsWith("https://") ||
            !trimmed.startsWith("spotify:")
        ) {
            out.add(trimmed)
        }

        if (!normalizedId.isNullOrBlank()) {
            out.add("https://image-cdn.spotifycdn.com/image/$normalizedId")
        }
        return out.toList()
    }

    private fun attachToPlayer(controllers: List<MediaController>?) {
        val old = controller
        val candidates = controllers?.filter {
            it.packageName != packageName && it.packageName !in IGNORED_PACKAGES
        } ?: emptyList()
        val picked = candidates.firstOrNull { it.playbackState?.state == PlaybackState.STATE_PLAYING }
            ?: candidates.firstOrNull { it.packageName == old?.packageName }
            ?: candidates.firstOrNull()

        old?.unregisterCallback(controllerCallback)
        controller = picked
        picked?.registerCallback(controllerCallback)
        publish()
    }

    private fun publish() {
        val c = controller
        val meta = c?.metadata

        val title = meta?.getString(MediaMetadata.METADATA_KEY_TITLE)
            ?: meta?.getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE)
        val artist = meta?.getString(MediaMetadata.METADATA_KEY_ARTIST)
            ?: meta?.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST)
            ?: meta?.getString(MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE)
        val bmp = meta?.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART)
            ?: meta?.getBitmap(MediaMetadata.METADATA_KEY_ART)
            ?: meta?.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON)

        val songChanged = title != NowPlaying.title || artist != NowPlaying.artist

        NowPlaying.title = title
        NowPlaying.artist = artist
        val currentArt = NowPlaying.art
        NowPlaying.art = when {
            songChanged -> bmp
            bmp != null && (currentArt == null || currentArt.isRecycled ||
                pixelCount(bmp) >= pixelCount(currentArt)) -> bmp
            else -> currentArt
        }
        NowPlaying.isPlaying = c?.playbackState?.state == PlaybackState.STATE_PLAYING
        val pbState = c?.playbackState
        NowPlaying.durationMs = meta?.getLong(MediaMetadata.METADATA_KEY_DURATION) ?: 0L
        NowPlaying.positionMs = pbState?.position?.coerceAtLeast(0L) ?: 0L
        NowPlaying.positionTimeMs = pbState?.lastPositionUpdateTime ?: 0L
        NowPlaying.playbackSpeed = pbState?.playbackSpeed ?: 1f

        // Also check the player's media notification icon if metadata art is missing or tiny
        if (c != null && title != null) {
            tryFallbackToNotificationArt(c.packageName, title)
        }

        val uri = meta?.getString(MediaMetadata.METADATA_KEY_ALBUM_ART_URI)
            ?: meta?.getString(MediaMetadata.METADATA_KEY_ART_URI)
            ?: meta?.getString(MediaMetadata.METADATA_KEY_DISPLAY_ICON_URI)

        if (uri != null && (songChanged || uri != lastTriedArtUri)) {
            lastTriedArtUri = uri
            NowPlaying.artStatus = if (NowPlaying.art == null) "fetching art…" else NowPlaying.artStatus
            fetchArt(uri, title, artist)
        } else if (songChanged) {
            lastTriedArtUri = null
            NowPlaying.artStatus = if (NowPlaying.art == null) "no art uri or bitmap" else ""
        } else if (NowPlaying.art == null && uri == null) {
            NowPlaying.artStatus = "no art uri or bitmap"
        }

        val cur = NowPlaying.art
        val dim = if (cur != null && !cur.isRecycled) "${cur.width}x${cur.height}" else "none"
        Log.d(
            "WaveWall",
            "pkg=${c?.packageName} title=${NowPlaying.title} playing=${NowPlaying.isPlaying} art=$dim uri=$uri status=${NowPlaying.artStatus}"
        )
        main.post { NowPlaying.notifyChanged() }
        schedulePush()
    }

    private fun pixelCount(b: Bitmap?): Long =
        if (b != null && !b.isRecycled) b.width.toLong() * b.height.toLong() else 0L

    private fun tryFallbackToNotificationArt(pkg: String, expectedTitle: String) {
        val list = try {
            activeNotifications
        } catch (_: Throwable) {
            return
        } ?: return
        val match = list.firstOrNull { it.packageName == pkg } ?: return
        tryApplyNotificationArt(match, expectedTitle)
    }

    private fun tryApplyNotificationArt(sbn: StatusBarNotification, expectedTitle: String?) {
        val notifTitle = sbn.notification?.extras?.getCharSequence(Notification.EXTRA_TITLE)?.toString()
        if (expectedTitle != null && !notifTitle.isNullOrBlank() && notifTitle != expectedTitle) {
            return
        }
        val bmp = extractNotificationArt(sbn) ?: return
        val cur = NowPlaying.art
        if (pixelCount(bmp) > pixelCount(cur)) {
            NowPlaying.art = bmp
            NowPlaying.artStatus = "notif ${bmp.width}x${bmp.height}"
            Log.d("WaveWall", "notif art ${bmp.width}x${bmp.height} from ${sbn.packageName}")
            main.post { NowPlaying.notifyChanged() }
            schedulePush()
        }
    }

    private fun extractNotificationArt(sbn: StatusBarNotification): Bitmap? {
        val n = sbn.notification ?: return null
        val iconBmp = try {
            val drawable = n.getLargeIcon()?.loadDrawable(this)
            when {
                drawable is BitmapDrawable && drawable.bitmap != null && !drawable.bitmap.isRecycled ->
                    drawable.bitmap
                drawable != null && drawable.intrinsicWidth > 0 && drawable.intrinsicHeight > 0 -> {
                    val b = Bitmap.createBitmap(
                        drawable.intrinsicWidth, drawable.intrinsicHeight, Bitmap.Config.ARGB_8888
                    )
                    val c = Canvas(b)
                    drawable.setBounds(0, 0, c.width, c.height)
                    drawable.draw(c)
                    b
                }
                else -> null
            }
        } catch (_: Throwable) {
            null
        }
        if (iconBmp != null) return iconBmp

        val extras = n.extras ?: return null
        for (key in listOf(
            Notification.EXTRA_LARGE_ICON_BIG,
            Notification.EXTRA_LARGE_ICON,
            Notification.EXTRA_PICTURE
        )) {
            val b = try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    extras.getParcelable(key, Bitmap::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    extras.getParcelable(key) as? Bitmap
                }
            } catch (_: Throwable) {
                null
            }
            if (b != null && !b.isRecycled) return b
        }
        return null
    }

    private fun schedulePush() {
        main.removeCallbacks(pushWallpaper)
        main.postDelayed(pushWallpaper, if (NowPlaying.isPlaying) 150L else 1500L)
    }

    private fun fetchUrlBitmap(urlStr: String): Pair<Bitmap?, String> {
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                connectTimeout = 5000
                readTimeout = 5000
                instanceFollowRedirects = true
            }
            val code = conn.responseCode
            if (code !in 200..299) {
                Log.w("WaveWall", "art HTTP $code for $urlStr")
                return null to "HTTP $code"
            }
            val bytes = conn.inputStream.use { it.readBytes() }
            if (bytes.isEmpty()) return null to "empty response"
            val decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
            if (decoded == null) {
                Log.w("WaveWall", "decode failed (${bytes.size}B, ${conn.contentType}) for $urlStr")
                null to "decode failed (${conn.contentType ?: "?"})"
            } else {
                decoded to "ok"
            }
        } catch (e: Throwable) {
            Log.e("WaveWall", "art fetch failed for $urlStr", e)
            null to (e.javaClass.simpleName + (e.message?.let { ": $it" } ?: ""))
        } finally {
            conn?.disconnect()
        }
    }

    private fun fetchArt(uriStr: String, title: String?, artist: String?) {
        val candidates = artUrlCandidates(uriStr)
        Thread {
            var bmp: Bitmap? = null
            var usedUrl: String? = null
            var lastErr = "fetch failed"
            for (candidate in candidates) {
                val uri = Uri.parse(candidate)
                val (decoded, status) = if (uri.scheme == "http" || uri.scheme == "https") {
                    fetchUrlBitmap(candidate)
                } else {
                    try {
                        val b = contentResolver.openInputStream(uri)?.use { stream ->
                            val bytes = stream.readBytes()
                            if (bytes.isEmpty()) null else BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                        }
                        if (b != null) b to "ok" else null to "empty content uri"
                    } catch (e: Throwable) {
                        Log.e("WaveWall", "content art failed for $candidate", e)
                        null to e.javaClass.simpleName
                    }
                }
                if (decoded != null) {
                    bmp = decoded
                    usedUrl = candidate
                    break
                } else {
                    lastErr = status
                }
            }
            val result = bmp
            val finalErr = lastErr
            main.post {
                if (result != null && NowPlaying.title == title && NowPlaying.artist == artist) {
                    val current = NowPlaying.art
                    val currentPixels = pixelCount(current)
                    val resultPixels = pixelCount(result)
                    Log.d("WaveWall", "art fetched ${result.width}x${result.height} from $usedUrl")
                    if (resultPixels >= currentPixels) {
                        NowPlaying.art = result
                        NowPlaying.artStatus = "${result.width}×${result.height}"
                        NowPlaying.notifyChanged()
                        schedulePush()
                    } else {
                        result.recycle()
                    }
                } else {
                    if (result != null && !result.isRecycled) result.recycle()
                    if (result == null && NowPlaying.title == title && NowPlaying.artist == artist) {
                        if (NowPlaying.art == null) {
                            NowPlaying.artStatus = finalErr
                            NowPlaying.notifyChanged()
                        }
                        // Allow retry on the next callback if fetch failed for the current song
                        if (lastTriedArtUri == uriStr) {
                            lastTriedArtUri = null
                        }
                    }
                }
            }
        }.start()
    }
}
