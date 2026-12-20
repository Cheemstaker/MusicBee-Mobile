# MusicBee Mobile (Android)

A standalone native Android (**Kotlin + Jetpack Compose + Material 3 + Media3 ExoPlayer + Room**) music player inspired by **MusicBee** ([getmusicbee.com](https://getmusicbee.com/)).

## Features
- **Full Library Browsing**: Tracks, Albums (artwork grid), Artists, Genres, and built-in **Internet Radio** (SHOUTcast / Icecast streams).
- **Local Device Audio Scanning**: Scans Android `MediaStore` and app music folders for `FLAC`, `WAV`, `OPUS`, `OGG`, `AAC`, `M4A`, and `MP3` files with embedded tag extraction (`Title`, `Artist`, `Album`, `Genre`, `Year`, `Duration`) and lossless codec badges.
- **Foreground Media Playback & Scrobbling**: Powered by Media3 `MusicBeePlaybackService` (`MediaSessionService`) with Android MediaStyle notification, lock-screen controls, and full `MediaSession` metadata compatible with the official **Last.fm** Android app.
- **Now Playing**: Lyrics view, interactive 5-star ratings, heart/love toggle, AutoDJ, Shuffle/Repeat, playback speed (`0.75x`–`1.5x`), Sleep Timer, Up Next Queue, and Tag & Lyrics Editor.
- **10-Band Equalizer & DSP**: Hardware-backed Android AudioFX EQ (`31 Hz`–`16 kHz`), 8 MusicBee presets, Preamp, Bass Boost, Virtualizer, ReplayGain (`Off` / `Track` / `Album`), Gapless playback, and Crossfade.
- **Smart Auto-Playlists & Custom Playlists**: Auto-generated playlists (*Top Rated*, *Loved Tracks*, *Most Played*, *Lossless FLAC/WAV*, *Recently Added*) plus Room-persisted custom playlists.
- **MusicBee Skins**: **Dark Honey** (default), **AMOLED Pitch**, **Classic Slate**, and **Warm Light**.

## Build & Run
1. Open the project folder in Android Studio (or build with Gradle 8.10.2 + JDK 17 + Android SDK 35).
2. Run `gradle assembleDebug` to generate `app/build/outputs/apk/debug/app-debug.apk`.
3. Install on any Android 8.0+ (API 26+) device or emulator.
