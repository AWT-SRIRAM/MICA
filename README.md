# MICA

<div align="center">
  <img src="app/src/main/res/mipmap-xxxhdpi/ic_ms_logo.png" width="128" height="128" alt="MICA Logo" style="border-radius: 28px;" />
  <h3>ONE APP. EVERY EXPERIENCE.</h3>
  <p><strong>Unified Multimedia Platform — Music • 4K Cinema • Shield Browser • AI Subtitles • Social Listening</strong></p>
  <p>
    <a href="https://github.com/AWT-SRIRAM/MICA/releases/tag/v1.1.0.18"><img src="https://img.shields.io/badge/Release-v1.1.0.18-blue?style=for-the-badge" alt="Release v1.1.0.18" /></a>
    <img src="https://img.shields.io/badge/Platform-Android%208.0+-green?style=for-the-badge" alt="Android 8.0+" />
    <img src="https://img.shields.io/badge/Architecture-ARM64--v8a-orange?style=for-the-badge" alt="ARM64-v8a" />
    <img src="https://img.shields.io/badge/License-MIT-purple?style=for-the-badge" alt="License MIT" />
  </p>
</div>

---

## Overview

**MICA** is an offline-first, privacy-focused Android multimedia application built natively with **Kotlin**, **Jetpack Compose**, and hardware-accelerated **LibVLC Android 3.7.7**.

MICA brings together a **Lossless Music Hub**, a **4K/8K HDR Video Player**, the **MICA Shield Ad-Blocking Browser with 60fps edge-to-edge Picture-in-Picture**, an **interactive Android Home Screen Widget**, and **MICA JAM worldwide social listening** inside a unified Liquid Glass interface.

| Property | Value |
| :--- | :--- |
| **Application ID** | `app.mica` |
| **Current Version** | `v1.1.0.18` (`versionCode = 97`) |
| **Target Architecture** | ARM64 (`arm64-v8a`), Android 8.0+ (API 26–36) |
| **Creators** | SRIRAM S & ANTIGRAVITY |
| **Repository** | [github.com/AWT-SRIRAM/MICA](https://github.com/AWT-SRIRAM/MICA) |

---

## Key Features

### 1. Music Hub, Like a Playlist & Library Sync
- **Dual-Engine Audio Streaming**: Resolves 320 kbps AAC/MP4 streams from `JioSaavnClient` with high-speed `YtMusicClient` fallback.
- **Like a Playlist**: One-tap heart toggles across Home Featured Playlists, Playlists tab/search rows, and the Playlist Detail header save tracks with durable URIs and locally cached cover art directly into **Library → Your Playlists**, with bidirectional rename and delete synchronization.
- **Smart Track Deduplication**: `FeedCacheManager` normalizes track titles and strips redundant suffixes across trending charts, playlists, and search results.
- **Audio Hygiene & App-Scoped Downloads**: Filters out WhatsApp audio, voice notes, and call recordings from local music scans (`Library.isExcludedNonMusicAudio`), and scopes **Library → Downloaded** to MICA downloads.
- **Full-Screen Player**: Symmetrical playback controls, Repeat All / Repeat One / Shuffle modes, synchronized lyrics, 10-band studio equalizer, sleep timer with fade-out, and codec inspection.

### 2. Android Home Screen Widget (`MicaMusicWidgetProvider`)
- **Interactive 4x2 Control Widget**: Displays live album artwork, track title, artist, previous/next transport controls, and Play/Pause state.
- **Sub-Second Timeline Sync**: Updates elapsed and total playback duration via `partiallyUpdateAppWidget`.
- **Quick-Pick Cards**: Four curated quick-play cards with cached artwork and direct playback triggers through `PlaybackService`.

### 3. 4K/8K Cinema Video Player & AI Subtitles
- **LibVLC 3.7.7 Engine**: Hardware-accelerated playback for HEVC/H.265, AV1, VP9, H.264, EAC3, TrueHD, DTS-HD, and network streams.
- **Single-Engine Subtitle Rendering**: Clean outline rendering (`StrokeView`) with 50%–300% vertical drag-to-scale persistence, ASS/PGS support, and online subtitle lookup (`OpenSubtitlesClient`).
- **AI Subtitle & Speech Tools**: Integrated translation and speech-to-text workflows (`SubtitleTranslator`, `AutoSubEngine`).
- **Gesture Controls**: Right-edge logarithmic volume (with boost), left-edge brightness, horizontal swipe seeking, double-tap seek arcs, pinch-to-zoom, and hold-to-speed playback.

### 4. MICA Shield Browser & 60fps Edge-to-Edge PiP
- **Ad-Shield Interception**: Built-in host filtering (`MicaAdShield`) and cosmetic element collapsing for distraction-free browsing.
- **Edge-to-Edge 60fps YouTube PiP**: Hardware-accelerated Picture-in-Picture for both full-length YouTube videos and Shorts, with 1:1 viewport isolation, continuous playback across background transitions, mid-roll ad fast-skip, and automatic fullscreen cleanup on return.
- **Stream Sniffer**: Detects `.m3u8`, `.mp4`, HLS, and DASH streams and offers one-tap handoff to the LibVLC cinema player.

### 5. MICA JAM — Worldwide Social Listening
- **Global HTTPS SSE Relay (Port 443)**: Synchronizes rooms over HTTPS Server-Sent Events (`ntfy.sh`) across 4G/5G mobile data, hotspots, and firewalled Wi-Fi.
- **Micro-Tempo Phase Sync**: Adjusts playback speed subtly (`0.92x`–`1.08x`) to align peers within milliseconds without audio pitch distortion or rebuffering.
- **Resilient Session Lifecycle**: `JamSyncController` uses a `SupervisorJob` to survive navigation, screen rotation, and background playback.

### 6. Liquid Glass UI, Crystal Dock & Smart Navigation
- **Crystal Bottom Dock**: Fluid droplet spring physics, active icon lift, directional tab transitions, and tap-vs-drag protection.
- **Smart Tab Back-Stack (`TabBackNavigator`)**: Steps backward cleanly through visited tabs, clears history on returning to the default Video/Folders root, and prompts `"Press back again to exit"` within a 2000ms double-back window while preserving background audio.
- **Playlist Sharing**: Short share links powered by the MICA Cloudflare Worker (`mica-paste.tgbsri2006.workers.dev`) and GitHub Pages deep-link handoff (`mica://`).
- **Four Custom Themes**: White Liquid Glass, Light Liquid Glass, Dark Liquid Glass, and AMOLED Pure Dark.

---

## Download & Installation

| Release Asset | Version | Target ABI | Download |
| :--- | :--- | :--- | :--- |
| **`MICA-v1.1.0.18-arm64.apk`** | `v1.1.0.18` | ARM64 (`arm64-v8a`) | [GitHub Releases](https://github.com/AWT-SRIRAM/MICA/releases/tag/v1.1.0.18) |

Verify package integrity before installing:
```bash
sha256sum MICA-v1.1.0.18-arm64.apk
```

---

## Building From Source

### Prerequisites
- **JDK 17** (Temurin / OpenJDK 17)
- **Android SDK API 36** (`compileSdk = 36`, `minSdk = 26`, `targetSdk = 36`)
- **Gradle 8.11.1** (via `./gradlew`)

### Commands
```bash
git clone https://github.com/AWT-SRIRAM/MICA.git
cd MICA

# Run unit tests
./gradlew testDebugUnitTest --no-daemon

# Build Debug APK
./gradlew assembleDebug --no-daemon

# Build Release APK (ARM64)
./gradlew assembleRelease -PtestAbi=arm64-v8a --no-daemon
```

---

## Documentation

- **System Architecture & Specifications**: [MICA_DOCUMENTARY.md](MICA_DOCUMENTARY.md)
- **Release Changelog**: [CHANGELOG.md](CHANGELOG.md)
- **Historical Verification & Early Releases**: [docs/RELEASE-HISTORY.md](docs/RELEASE-HISTORY.md)

---

## License & Attribution

- **MICA Application Source**: [MIT License](LICENSE) — Copyright © 2026 SRIRAM S & ANTIGRAVITY.
- **LibVLC Android**: [LGPL-2.1](app/src/main/assets/licenses/LGPL-2.1.txt) by VideoLAN and contributors.
- **Third-Party Notices**: See [THIRD-PARTY-NOTICES.md](THIRD-PARTY-NOTICES.md).
