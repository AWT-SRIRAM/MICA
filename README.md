<div align="center">
  <img src="app/src/main/res/mipmap-xxxhdpi/ic_ms_logo.png" width="120" height="120" alt="MICA" style="border-radius: 26px;" />
  <h1>MICA</h1>
  <h3>ONE APP. EVERY EXPERIENCE.</h3>
  <p><strong>The Universe of Entertainment — Music • 4K Cinema • Shield Browser • AI Subtitles • Beyond</strong></p>
  <p><sub>CREATED BY SRIRAM S</sub></p>

  <p>
    <a href="https://github.com/AWT-SRIRAM/MICA/releases/tag/v1.1.0.18">
      <img src="https://img.shields.io/badge/Download-v1.1.0.18-00C2FF?style=for-the-badge&logo=android&logoColor=white" alt="Download v1.1.0.18" />
    </a>
    <img src="https://img.shields.io/badge/Android-8.0%2B-1DB954?style=for-the-badge" alt="Android 8.0+" />
    <img src="https://img.shields.io/badge/ARM64-v8a-FF6D00?style=for-the-badge" alt="ARM64-v8a" />
    <img src="https://img.shields.io/badge/License-MIT-7C4DFF?style=for-the-badge" alt="MIT License" />
  </p>

  <p>
    <a href="#-explore-experiences">Explore</a> •
    <a href="#-download">Download</a> •
    <a href="#-build-from-source">Build</a> •
    <a href="MICA_DOCUMENTARY.md">Story &amp; Guide</a> •
    <a href="CHANGELOG.md">Changelog</a>
  </p>
</div>

---

**MICA** brings music streaming, 4K HDR cinema, ad-free web browsing, AI subtitles, and live social listening together inside a fluid **Liquid Glass** interface.

---

## ✨ Explore Experiences

> Tap any section below to expand.

| Experience | What You Get |
| :--- | :--- |
| 🎵 **Music Hub** | 320 kbps streaming, 100+ track playlists, & one-tap **Like Playlist** saving |
| 🎬 **4K Cinema** | Smooth HDR playback, touch gestures, & drag-to-scale AI subtitles |
| 🛡️ **Shield Browser** | Ad-free browsing, 60fps floating PiP, & 1-tap video handoff |
| 👥 **MICA JAM** | Listen in real-time sync with friends using a 4-digit code |
| 💎 **Liquid Glass** | 4 glass themes, springy Crystal Dock, & 4x2 home widget |

<details open>
<summary><b>🎵 Music Hub &amp; One-Tap Playlist Saving</b></summary>

- **High-Fidelity Streaming**: Crisp 320 kbps audio with fast fallback so tracks start smoothly.
- **Like Any Playlist**: Tap the heart on Home carousels, search results, or playlist pages to save tracks and cover art straight into **Your Playlists** — with automatic rename and delete sync.
- **Clean Music Library**: Automatically keeps WhatsApp voice notes, audio clips, and call recordings out of your music tab.
- **Studio Controls**: 10-band equalizer, sleep timer with gentle fade-out, live lyrics, and symmetrical player controls.

</details>

<details>
<summary><b>🎬 4K Cinema &amp; Smart Subtitles</b></summary>

- **Ultra-Smooth Playback**: Plays 4K/8K HDR local videos and network streams effortlessly.
- **Drag-to-Scale Subtitles**: Crisp subtitle outlines with smooth vertical drag resizing (50%–300%) that remembers your preference.
- **AI Subtitles &amp; Translation**: Search online subtitles, translate tracks, or generate captions automatically.
- **Fluid Gestures**: Swipe for volume and brightness, double-tap edges to seek, pinch to zoom, and press-and-hold for instant speed control.

</details>

<details>
<summary><b>🛡️ Shield Browser &amp; 60fps Floating PiP</b></summary>

- **Distraction-Free Browsing**: Built-in ad and popup blocking for cleaner, faster pages.
- **Edge-to-Edge 60fps PiP**: Watch full YouTube videos and Shorts in a smooth floating window with zero gray borders, fast ad-skipping, and seamless background playback.
- **Instant Video Handoff**: Automatically detects playable web video streams and lets you open them directly in the cinema player in one tap.

</details>

<details>
<summary><b>👥 MICA JAM — Listen Together Anywhere</b></summary>

- **Global Sync**: Host or join a room with a simple 4-digit code over Wi-Fi, hotspot, or 4G/5G mobile data.
- **Seamless Tempo Matching**: Gently aligns playback across friends without audio stutter or pitch distortion.

</details>

<details>
<summary><b>💎 Liquid Glass, Crystal Dock &amp; Home Widget</b></summary>

- **Crystal Bottom Dock**: Springy droplet animations, active icon lift, and smooth tab transitions.
- **Smart Back Navigation**: Steps cleanly through your visited tabs and confirms double-back before exiting, while keeping your music playing in the background.
- **4x2 Home Screen Widget**: Live album art, playback controls, timeline progress, and 4 quick-pick cards right on your launcher.
- **4 Glass Themes**: White Liquid Glass, Light Liquid Glass, Dark Liquid Glass, and AMOLED Pure Dark.
- **Instant Playlist Sharing**: Share playlists with short links that open directly inside MICA.

</details>

---

## 📥 Download & Platforms

| App / Platform | Version | Architecture | Link |
| :--- | :--- | :--- | :--- |
| **MICA (Android)** | `v1.1.0.18` | Android ARM64 | [**Get `MICA-v1.1.0.18-arm64.apk`**](https://github.com/AWT-SRIRAM/MICA/releases/tag/v1.1.0.18) |
| **MICA PC (Windows 10/11)** | `v1.1.1` | Windows x64 (`.exe` + Bundled `libVLC` & Brave Shield) | [**Get `MICA_1.1.1_x64-setup.exe`**](https://github.com/AWT-SRIRAM/MICA-2/releases/tag/v1.1.1) |
| **MICA Web Player (PWA)** | Live | Any Browser (Mobile & Desktop) | [**Launch Web Player**](https://mica-gateway.tgbsri2006.workers.dev) |
| **Kodai 100.5 FM** | Live | Direct 1-Tap Radio Stream | [**Listen Live**](https://mica-gateway.tgbsri2006.workers.dev/kodai) |

---

## 🛠️ Build From Source

<details>
<summary><b>Show build commands (JDK 17 • Android SDK 36)</b></summary>

```bash
git clone https://github.com/AWT-SRIRAM/MICA.git
cd MICA

# Run tests
./gradlew testDebugUnitTest --no-daemon

# Build APK
./gradlew assembleDebug --no-daemon
```

</details>

---

## ⚖️ License

**MICA** — Copyright © 2026 SRIRAM S &amp; ANTIGRAVITY ([MIT License](LICENSE))  
Built with LibVLC Android ([LGPL-2.1](app/src/main/assets/licenses/LGPL-2.1.txt)) • [Third-Party Notices](THIRD-PARTY-NOTICES.md)
