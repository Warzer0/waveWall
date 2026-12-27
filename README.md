# WaveWall

<p align="center">
  <img src="screenshots/icon.png" width="200" alt="WaveWall icon">
</p>

Android app that turns your home and lock screen wallpaper into artwork for the song you're listening to. When music plays, WaveWall builds a wallpaper from the album art. When it stops, your normal wallpaper comes back.

## Screenshots

<p align="center">
  <img src="screenshots/ss1.png" width="180" alt="Screenshot 1">
  <img src="screenshots/ss2.png" width="180" alt="Screenshot 2">
  <img src="screenshots/ss3.png" width="180" alt="Screenshot 3">
  <img src="screenshots/ss4.png" width="180" alt="Screenshot 4">
  <img src="screenshots/ss5.png" width="180" alt="Screenshot 5">
</p>

## Features

- **Live updates:** wallpaper updates with each song and restores your normal wallpaper when playback stops
- **Independent Home & Lock tabs:** separate on/off toggles, effects, styles, layout, text settings, and normal fallback wallpapers for each screen
- **KLWP-style split editor:** launches directly into the editor with a pinned live preview on top and an independently scrollable controls drawer below
- **9 visual effects:** Default (Original), Blur, Square, Cover Card, Glass Card (frosted glass texture), Spinning CD (tilted vinyl disc), Zoom Blur, Edge Stretch, and Soft Fade (plus the dedicated Lock look default on Lock Screen)
- **Full layout & text controls:**
  - Image size (`40%–150%`) and `X`/`Y` position (`-100..100`) for main image, background, and text
  - Blur strength slider (`0–100`) for Edge Stretch and Soft Fade
  - Title & artist toggle on every style, alignment (`Left`/`Center`/`Right`), color mode (`Auto`/`Light`/`Dark`), drop shadow, and text size (`50%–200%`)
  - Double-tap any slider label to reset it (or tap **Reset**)
- **Interactive wallpaper cropper:** pick normal Home and Lock wallpapers and open **Crop** to pan, pinch-zoom, and rotate inside a fixed phone-screen-aspect frame (with **Rotate 90°**, EXIF orientation handling, zero empty corners, and preserved uncropped source images for re-cropping anytime)
- **Original album art quality:** keeps album artwork untouched (no contrast/saturation/sharpen alteration), avoids downgrading high-res art on playback callbacks, normalizes Spotify URIs (`spotify:image:...`, `i.scdn.co`) to the `https://image-cdn.spotifycdn.com/image/ab67616d0000b273...` path with retries, and shows the active art resolution in the top bar
- **Music app filtering:** ignores regular YouTube (`com.google.android.youtube`) while keeping Spotify, YouTube Music, Apple Music, and other music apps working
- **True screen dimensions:** renders at physical screen size (`maximumWindowMetrics` on Android 11+) to avoid vertical stretching
- **Custom StackBlur:** pure Kotlin blur implementation that works on all API levels
- **Smooth crossfade:** optional fade between wallpapers (in **Settings**)
- **Minimal startup flash:** suppresses the Android 12+ splash icon flash with a matching dark background
- **Auto-restart & MIUI support:** restarts the listener after reboot or app update, with a Xiaomi/Redmi/POCO autostart shortcut in **Settings**

## How it works

`SpotifyListenerService` extends `NotificationListenerService` and watches active media sessions through `MediaSessionManager` (skipping regular YouTube). When a music session is playing, it reads title, artist, embedded artwork, and artwork URIs (upgrading Spotify URIs to `image-cdn.spotifycdn.com/...0000b273...` with retry support), then hands them to `WallpaperController`. The controller uses `WallpaperMaker` to render separate Home and Lock bitmaps at physical screen resolution and applies them with `WallpaperManager`. No Spotify API keys or login are needed.

## Tech

- Kotlin, Android (min SDK 26, target SDK 36)
- `NotificationListenerService`, `MediaSession`, `WallpaperManager`, `ExifInterface`
- Material 3 UI (`TabLayout`, `Slider`, `ChipGroup`, `MaterialSwitch`)
- Custom bitmap rendering (`StackBlur`, fixed-aspect `CropView`)
- GitHub Actions CI with persistent APK signing and automatic Releases on push to `main`

## Project structure

| File | Purpose |
|---|---|
| `PreviewActivity.kt` | Main launcher screen: live preview, Home/Lock tabs, layout/text controls, normal wallpaper picker, Settings dialog |
| `CropWallpaperActivity.kt` | Full-screen crop editor screen with zoom/rotate sliders and quick actions |
| `CropView.kt` | Custom fixed-screen-aspect crop view with drag, pinch-zoom, and rotation-aware clamping |
| `SpotifyListenerService.kt` | Detects playback, filters out regular YouTube, fetches high-res artwork, and tracks metadata |
| `WallpaperController.kt` | Builds, crossfades, and applies Home/Lock wallpapers; restores saved normal wallpapers |
| `WallpaperMaker.kt` | Generates all wallpaper styles, edge-stretch/soft-fade backdrops, and overlay text |
| `StackBlur.kt` | Fast CPU blur |
| `NowPlaying.kt` | Holds current track state |
| `Prefs.kt` | Independent persistent settings for Home and Lock screens (plus crop transforms) |
| `BootReceiver.kt` | Restarts the listener on boot or update |

## Setup

### Install from Releases
1. Download `waveWall.apk` from the latest release in [Releases](https://github.com/Warzer0/waveWall/releases).
2. Install it on Android 8.0 or newer.
3. Open **WaveWall**, grant **Notification access**, and turn on the **Home Screen** and/or **Lock Screen** toggle.
4. Pick your normal Home/Lock wallpapers and tap **Crop** to frame them as you like.

On Xiaomi/Redmi/POCO phones, open **Settings → Allow autostart (Xiaomi)** so it keeps running in the background.

### Build from source
1. Clone the repo: `git clone https://github.com/Warzer0/waveWall.git`
2. Open it in Android Studio and let Gradle sync.
3. Run on a device running Android 8.0 or newer.

## Permissions

`SET_WALLPAPER`, `BIND_NOTIFICATION_LISTENER_SERVICE`, `RECEIVE_BOOT_COMPLETED`, and `INTERNET` (no broad storage permissions needed — wallpapers use Android's system document picker).

## Credits & License

Forked from [Kennedy07g/waveWall](https://github.com/Kennedy07g/waveWall). Licensed under MIT.