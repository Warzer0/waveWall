package com.example.wavewall

import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.service.notification.NotificationListenerService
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
     * keeping the original URL as a fallback. Non-Spotify URIs are returned unchanged.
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
            out.add("https://image-cdn.spotifycdn.com/image/$normalizedId")
        }

        if (trimmed.startsWith("http://") || trimmed.startsWith("https://") ||
            !trimmed.startsWith("spotify:")
        ) {
            out.add(trimmed)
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
                (bmp.width.toLong() * bmp.height.toLong() >=
                    currentArt.width.toLong() * currentArt.height.toLong())) -> bmp
            else -> currentArt
        }
        NowPlaying.isPlaying = c?.playbackState?.state == PlaybackState.STATE_PLAYING

        val uri = meta?.getString(MediaMetadata.METADATA_KEY_ALBUM_ART_URI)
            ?: meta?.getString(MediaMetadata.METADATA_KEY_ART_URI)
            ?: meta?.getString(MediaMetadata.METADATA_KEY_DISPLAY_ICON_URI)
        if (uri != null && (songChanged || uri != lastTriedArtUri)) {
            lastTriedArtUri = uri
            fetchArt(uri, title, artist)
        } else if (songChanged) {
            lastTriedArtUri = null
        }

        val cur = NowPlaying.art
        val dim = if (cur != null && !cur.isRecycled) "${cur.width}x${cur.height}" else "none"
        Log.d(
            "WaveWall",
            "pkg=${c?.packageName} title=${NowPlaying.title} playing=${NowPlaying.isPlaying} art=$dim uri=$uri"
        )
        main.post { NowPlaying.onChange?.invoke() }
        schedulePush()
    }

    private fun schedulePush() {
        main.removeCallbacks(pushWallpaper)
        main.postDelayed(pushWallpaper, if (NowPlaying.isPlaying) 150L else 1500L)
    }

    private fun fetchUrlBitmap(urlStr: String): Bitmap? {
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                connectTimeout = 8000
                readTimeout = 8000
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", "WaveWall/1.0")
            }
            if (conn.responseCode !in 200..299) {
                Log.w("WaveWall", "art HTTP ${conn.responseCode} for $urlStr")
                return null
            }
            val bytes = conn.inputStream.use { it.readBytes() }
            if (bytes.isEmpty()) null else BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
        } catch (e: Throwable) {
            Log.e("WaveWall", "art fetch failed for $urlStr", e)
            null
        } finally {
            conn?.disconnect()
        }
    }

    private fun fetchArt(uriStr: String, title: String?, artist: String?) {
        val candidates = artUrlCandidates(uriStr)
        Thread {
            var bmp: Bitmap? = null
            var usedUrl: String? = null
            for (candidate in candidates) {
                val uri = Uri.parse(candidate)
                val decoded = if (uri.scheme == "http" || uri.scheme == "https") {
                    fetchUrlBitmap(candidate)
                } else {
                    try {
                        contentResolver.openInputStream(uri)?.use { stream ->
                            val bytes = stream.readBytes()
                            if (bytes.isEmpty()) null else BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                        }
                    } catch (e: Throwable) {
                        Log.e("WaveWall", "content art failed for $candidate", e)
                        null
                    }
                }
                if (decoded != null) {
                    bmp = decoded
                    usedUrl = candidate
                    break
                }
            }
            val result = bmp
            main.post {
                if (result != null && NowPlaying.title == title && NowPlaying.artist == artist) {
                    val current = NowPlaying.art
                    val currentPixels = if (current != null && !current.isRecycled) {
                        current.width.toLong() * current.height.toLong()
                    } else 0L
                    val resultPixels = result.width.toLong() * result.height.toLong()
                    Log.d("WaveWall", "art fetched ${result.width}x${result.height} from $usedUrl")
                    if (resultPixels >= currentPixels) {
                        NowPlaying.art = result
                        NowPlaying.onChange?.invoke()
                        schedulePush()
                    } else {
                        result.recycle()
                    }
                } else {
                    if (result != null && !result.isRecycled) result.recycle()
                    // Allow retry on the next callback if fetch failed for the current song
                    if (result == null && lastTriedArtUri == uriStr &&
                        NowPlaying.title == title && NowPlaying.artist == artist
                    ) {
                        lastTriedArtUri = null
                    }
                }
            }
        }.start()
    }
}
