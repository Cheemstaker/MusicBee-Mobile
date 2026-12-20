# MusicBee Mobile (Android)

A standalone native Android (**Kotlin + Jetpack Compose + Material 3 + Media3 ExoPlayer + Room**) music player inspired by **MusicBee** ([getmusicbee.com](https://getmusicbee.com/)).

## Features
- **Full Library Browsing**: Tracks, Albums (artwork grid), Artists, Genres, Folders, and built-in **Internet Radio**.
- **100% Zero-Cost Legal Online Streaming** (`com.musicbee.mobile.online`):
  - **Live Radio (Radio Browser API)**: Keyless global & Indian live radio directory with automatic mirror rotation (`all.api.radio-browser.info`), country/genre chips, search, and on-device favorites.
  - **Free CC Music (Openverse + Internet Archive)**: Keyless Creative Commons & Public Domain music with automatic unlimited Internet Archive fallback and per-track License & Attribution dialog.
  - **On-Demand Online Music (Audius REST API v1)**: Free indie/electronic/hip-hop/lo-fi catalog with trending/genre discovery, 400ms debounced search, response caching, direct CDN streaming, and per-track License & Attribution dialog.
  - **Podcasts (RSS)** and **Subsonic / Navidrome / Jellyfin** self-hosted servers.
  - **Privacy & Compliance**: Zero dedicated backend, zero analytics SDKs, ephemeral streaming buffers only, and mandatory artist/source/license attribution.
- **Local Device Audio Scanning**: Scans Android `MediaStore` and app music folders for `FLAC`, `WAV`, `OPUS`, `OGG`, `AAC`, `M4A`, and `MP3` files with embedded artwork extraction, ReplayGain parsing, `.lrc` lyrics, and lossless codec badges.
- **Foreground Media Playback & Scrobbling**: Powered by Media3 `MusicBeePlaybackService` (`MediaLibraryService`) with `OkHttpDataSource`, HLS support, `WAKE_MODE_NETWORK`, automatic network-drop recovery, Android Auto browse tree, Home Screen Widget, and full `MediaSession` metadata compatible with the official **Last.fm** Android app.
- **Now Playing**: Dynamic Palette artwork-tinted gradient, synchronized `.lrc` lyrics, buffering & network-error banners, Track License & Attribution sheet, interactive 5-star ratings, AutoDJ, Shuffle/Repeat, playback speed, Sleep Timer, Up Next Queue reordering, and Tag & Lyrics Editor.
- **10-Band Equalizer & DSP**: Hardware-backed Android AudioFX EQ (`31 Hz`–`16 kHz`), 8 MusicBee presets, Preamp, Bass Boost, Virtualizer, real ReplayGain (`Off` / `Track` / `Album`), Gapless playback, and Crossfade.
- **Smart Auto-Playlists & Custom Playlists**: Auto-generated playlists (*Top Rated*, *Loved Tracks*, *Most Played*, *Lossless FLAC/WAV*, *Recently Added*) plus Room-persisted custom playlists.
- **MusicBee Skins**: **Dark Honey** (default), **AMOLED Pitch**, **Classic Slate**, and **Warm Light**.

## Build & Run
1. Open the project folder in Android Studio (or build with Gradle 8.10.2 + JDK 17 + Android SDK 35).
2. *(Optional for higher Audius rate limits)* Add your free Audius API key (from `docs.audius.org`) to `local.properties` (never committed):
   ```properties
   AUDIUS_API_KEY=your_free_audius_api_key
   ```
   *(Radio Browser works out-of-the-box with zero keys, and you can also paste an Audius key directly inside the app.)*
3. Run `gradle assembleDebug` to generate `app/build/outputs/apk/debug/app-debug.apk`.
4. Install on any Android 8.0+ (API 26+) device or emulator.
