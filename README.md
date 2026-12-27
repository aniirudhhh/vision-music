# VISION Music

A clean, AMOLED-first Android music client built with Jetpack Compose and Media3.

## Features

- **Home & Discovery:** Speed dial carousel, mood exploration, infinite shelves, and artwork-tinted ambient header glow.
- **High-Quality Audio:** Dual-source streaming (320 kbps AAC primary with automatic YouTube Music Opus/AAC fallback), chunked range loading, background playback, notification/Bluetooth controls, and last-song resume.
- **AutoMix Transitions:** Dual-deck playback with silence trimming, tempo matching, and bass-swap DSP blending (respects full albums and Repeat-One).
- **Official Music Videos:** Seamless Audio/Video switcher with silent video synced to the audio clock, persistent mode across tracks, selectable resolution (`360p`–`1080p`), and automatic letterbox cropping.
- **Synced Lyrics:** Timed lyrics with tap-to-seek and auto-scroll, plus YouTube Music plain lyrics fallback.
- **Search & Library:** Live search suggestions, recent searches, liked songs, recently played history, local playlists, and optional YouTube Music sign-in (encrypted on-device) for personalized feeds, saved playlists, and two-way like sync.
- **Deep Links:** Supports `music.youtube.com`, `youtube.com`, and `youtu.be` links via Share or Android App Links.
- **Customization:** 6 AMOLED theme presets (`Obsidian`, `Graphite`, `Midnight`, `Emerald`, `Rose`, `Amber`), sleep timer, playback speed, and skip silence.

## Requirements

- Android 8.0+ (API 26)
- JDK 17 & Android SDK (for building from source)

## Build

```bash
./gradlew :app:assembleDebug
```

The APK will be generated at `app/build/outputs/apk/debug/app-debug.apk`.

## Credits

- Design and UI inspiration from [BitChord](https://github.com/TeamBitChord/BitChord).
- Built with [Jetpack Compose](https://developer.android.com/compose), [Media3](https://developer.android.com/media/media3), [Coil](https://coil-kt.github.io/coil/), [Haze](https://github.com/chrisbanes/haze), [NewPipeExtractor](https://github.com/TeamNewPipe/NewPipeExtractor), and [LRCLIB](https://lrclib.net/).
