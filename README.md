<div align="center">

# 🎵 Tuned

### Improve your music listening experience: a Material 3 music player for Android

One search across your music sources, a radio that follows the vibe of what you play, and sound tuned to your headphones.

![Platform](https://img.shields.io/badge/platform-Android%208.0%2B-3DDC84?logo=android&logoColor=white)
![Language](https://img.shields.io/badge/Kotlin-100%25-7F52FF?logo=kotlin&logoColor=white)
![UI](https://img.shields.io/badge/Jetpack%20Compose-Material%203%20Expressive-4285F4?logo=jetpackcompose&logoColor=white)
[![Release](https://img.shields.io/github/v/release/rifatrajbd/Tuned-Music-Improve-Your-Music-Listening-Eperince?color=82D3E0)](https://github.com/rifatrajbd/Tuned-Music-Improve-Your-Music-Listening-Eperince/releases/latest)
[![Downloads](https://img.shields.io/github/downloads/rifatrajbd/Tuned-Music-Improve-Your-Music-Listening-Eperince/total?color=82D3E0)](https://github.com/rifatrajbd/Tuned-Music-Improve-Your-Music-Listening-Eperince/releases)

**[⬇️ Download the latest APK](https://github.com/rifatrajbd/Tuned-Music-Improve-Your-Music-Listening-Eperince/releases/latest)**

</div>

---

## ✨ Features

### 🎧 Listening
- **Gapless playback**: the next song is preloaded while the current one plays
- **Loudness normalization**: every song plays at the same level (−14 LUFS), with no sudden jumps
- **Headphone EQ**: pick your headphones from thousands of AutoEq profiles to correct their sound
- **Fades and crossfade**: smooth fade on pause and play, a 0–12 s crossfade, and a sleep timer that fades out (or stops at the end of the song)
- **Best quality on Wi-Fi**: on Wi-Fi every source streams its highest quality automatically; on mobile data you pick the quality, with an optional data saver
- **Better streaming quality**: Opus audio where available

### 🔍 Discovery
- **Radio / Up next**: a YouTube-Music-style queue that follows the vibe of what you're playing
- **Smart home feed**: Listen again, "Because you listened to…", More from artist, and picks from your liked songs
- **First-time setup**: choose artists you like from a photo grid to start your recommendations
- **Several sources**: online streaming (including JioSaavn Direct) and music stored on your phone, with automatic fallback when one source fails

### 🎨 Design
- **Material 3 Expressive, like current Pixel apps**: Google Sans Flex, wallpaper colors, springy motion, a morphing loading indicator and wavy progress bars
- **Pixel-style screens**: a carousel on Home, Android 16-style grouped settings, and big play controls that change shape
- **Apple-style synced lyrics**: tap Lyrics and the cover flips into full-screen lyrics
- **AMOLED black theme** and light/dark modes
- **Library**: liked songs, playlists, downloads, history and listening stats
- Lock-screen and notification controls, ready for Bluetooth

---

## 📥 Install

1. Download `Tuned-x.y.z.apk` from the [**Releases**](https://github.com/rifatrajbd/Tuned-Music-Improve-Your-Music-Listening-Eperince/releases/latest) page.
2. Open it on your phone and allow installing from this source if Android asks.

Requires Android 8.0 (API 26) or newer.

> **Coming from Sonora?** Tuned has a new package name (`com.tunedplus.music`), so it installs next to Sonora rather than replacing it.

---

## 🧱 Tech stack

| Layer | Choice |
|-------|--------|
| Language / UI | Kotlin · Jetpack Compose · Material 3 Expressive · Google Sans Flex |
| Playback | Media3 / ExoPlayer, with a custom audio processor (EQ + loudness) |
| Storage | Room |
| DI | Hilt |
| Networking | Retrofit · OkHttp · kotlinx.serialization |
| Images | Coil |

### Architecture

```
UI (Compose) ─► MusicRepository ─► SourceResolver ─► [ MusicSource providers ]
                     │                   │ fallback
                     └► Room (library)   └► resolve stream URL on demand
PlayerConnection ─► PlaybackService (Media3/ExoPlayer ─► TunedAudioProcessor: EQ · loudness)
HomeFeedRepository ─► cached, progressive home rows
```

Every provider implements one `MusicSource` interface (`search`, `getStream`, `getLyrics`, `isHealthy`).

---

## 🔧 Build it yourself

```bash
git clone https://github.com/rifatrajbd/Tuned-Music-Improve-Your-Music-Listening-Eperince.git
cd Tuned-Music-Improve-Your-Music-Listening-Eperince
./gradlew :app:assembleDebug        # or open in Android Studio and Run
```

Requires JDK 17+ (JDK 21 tested) and Android SDK 35. Optional provider endpoints go in
`local.properties` or a hosted `config.json`; see [`config.sample.json`](config.sample.json).

---

## ⚠️ Disclaimer

Tuned is for **personal, educational use**. It hosts no music; how you configure and use it is
your responsibility. Respect the terms of any service you connect it to.

Tuned is not affiliated with YouTube, JioSaavn, Apple, AutoEq or any streaming service.

---

<div align="center">

Built with ☕ and Kotlin · Formerly Sonora · Inspired by [InnerTune](https://github.com/z-huang/InnerTune)

</div>
