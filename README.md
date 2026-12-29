<p align="center">
  <img src="assets/logo.png" alt="VISION Music" width="128" />
</p>

<h1 align="center">VISION Music</h1>

<p align="center">
  <strong>VISION Music (vision-music)</strong> — An AMOLED-first Android YouTube Music client with high-quality audio, official music videos, synced lyrics, Smart Downloads, and DJ-style AutoMix transitions.
</p>

<p align="center">
  <a href="https://github.com/aniirudhhh/vision-music/releases/latest">
    <img src="https://img.shields.io/github/v/release/aniirudhhh/vision-music?style=flat-square&color=1C1C22&label=release" alt="Latest Release" />
  </a>
  <img src="https://img.shields.io/badge/Android-8.0%2B-1C1C22?style=flat-square" alt="Android 8.0+" />
  <img src="https://img.shields.io/badge/Kotlin-Compose%20%2B%20Media3-1C1C22?style=flat-square" alt="Kotlin Compose + Media3" />
</p>

<p align="center">
  <a href="https://vision-yt.netlify.app/music">Website</a>
  &nbsp;&middot;&nbsp;
  <a href="https://github.com/aniirudhhh/vision-music/releases/latest">Download APK</a>
  &nbsp;&middot;&nbsp;
  <a href="https://github.com/aniirudhhh/vision-yt">VISION (YouTube client)</a>
</p>

---

## Features

- **Home & Discovery:** 3-page Speed Dial grid with an animated **Black Vinyl "Surprise me"** tile, mood exploration, infinite shelves, and artwork-tinted ambient header glow.
- **High-Quality Audio:** Dual-source streaming (320 kbps AAC primary with automatic YouTube Music Opus/AAC fallback), chunked range loading, fast seek with a 30s back-buffer, background playback, notification/Bluetooth controls, and last-song resume.
- **AutoMix & Song Transitions:** Dual-deck engine with silence trimming, tempo matching, bass-swap EQ, warm low-pass sweep, tempo-synced **Echo Out** tail, mid-blend headroom trim, 50% midpoint handoff, and smooth sleep timer fade-out. Fully customizable under **Settings → AutoMix & transitions**, with album and Repeat-One bypass.
- **Official Music Videos:** Persistent Audio/Video switcher synced to the audio clock, edge-to-edge hero view with automatic letterbox cropping, selectable resolution (`360p`–`1080p`), keep-screen-on option, and smart no-video caching.
- **Synced Lyrics:** Timed lyrics with auto-scroll and tap-to-seek, plus YouTube Music plain lyrics fallback.
- **Search, Library & Account:** Live search suggestions, recent searches, liked songs, listening history, local playlists with rename/delete and sorting, and optional encrypted YouTube Music sign-in for personalized feeds, saved playlists, and two-way like sync.
- **Deep Links & Updates:** Opens `music.youtube.com`, `youtube.com`, and `youtu.be` links via Share or Android App Links, and includes a built-in GitHub Releases updater under **Settings → About**.
- **Themes & Icon:** 6 AMOLED theme presets (`Obsidian`, `Graphite`, `Midnight`, `Emerald`, `Rose`, `Amber`) plus an adaptive icon with Android 13+ monochrome support.

## Installation

1. Download the latest signed APK from [**Releases**](https://github.com/aniirudhhh/vision-music/releases/latest).
2. Install on Android 8.0+ (API 26) and allow installing updates from VISION Music when prompted for future in-app updates.
3. *(Optional)* To open `music.youtube.com` links with one tap on Android 12+, go to **App info → Open by default → Add link** and enable `music.youtube.com`.

## Build from Source

Requires **JDK 17** and the **Android SDK**.

```bash
./gradlew :app:assembleDebug
```

For an optimized release build:

```bash
./gradlew :app:assembleRelease
```

The release workflow in `.github/workflows/release.yml` builds signed APKs automatically on `v*` tag pushes with dynamic changelogs.

## Credits

- Design and UI inspiration from [BitChord](https://github.com/TeamBitChord/BitChord).
- Built with [Jetpack Compose](https://developer.android.com/compose), [Media3](https://developer.android.com/media/media3), [Coil](https://coil-kt.github.io/coil/), [Haze](https://github.com/chrisbanes/haze), [NewPipeExtractor](https://github.com/TeamNewPipe/NewPipeExtractor), and [LRCLIB](https://lrclib.net/).
