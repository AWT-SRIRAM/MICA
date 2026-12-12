# MICA — Architectural Documentary & System Specification

| Field | Value |
| :--- | :--- |
| **Product Name** | MICA |
| **Tagline** | *One app. Every experience. — The Universe of Entertainment* |
| **Application ID** | `app.mica` |
| **Internal Namespace** | `app.mica` |
| **Repository** | [https://github.com/AWT-SRIRAM/MICA](https://github.com/AWT-SRIRAM/MICA) |
| **Authors** | SRIRAM S & ANTIGRAVITY |
| **Target Architecture** | Android ARM64 (`arm64-v8a`, API 26–36) |
| **Current Version** | `v1.1.0.18` (`versionCode = 97`) |

---

## 1. Executive Summary

### 1.1 System Overview
MICA unifies local high-bitrate video playback, lossless music streaming, ad-shielded web browsing, AI-assisted subtitle workflows, and real-time social listening into a single native Kotlin and Jetpack Compose application.

Core architectural pillars:
1. **Hardware-Accelerated Cinema Core**: LibVLC 3.7.7 JNI decoding for 4K/8K HDR video with unified single-engine subtitle rendering (`StrokeView`).
2. **Dual-Engine Music Pipeline**: 320 kbps `JioSaavnClient` primary resolution paired with `YtMusicClient` fallback, fuzzy deduplication (`FeedCacheManager`), and persistent playlist saving (`OnlinePlaylistLikeCoordinator`).
3. **MICA Shield Browser & 60fps PiP**: Host-level ad blocking (`MicaAdShield`), stream sniffing, and edge-to-edge 1:1 hardware Picture-in-Picture for YouTube videos and Shorts.
4. **Interactive Home Widget**: Native 4x2 Android widget (`MicaMusicWidgetProvider`) with live artwork, transport controls, sub-second timeline sync, and quick-pick triggers.
5. **MICA JAM Worldwide**: Cross-network social listening over HTTPS Server-Sent Events (`ntfy.sh`) with micro-tempo phase steering.
6. **Optical Liquid Glass & Crystal Dock UI**: Dynamic optical glass refraction, frosted dialogs, droplet spring dock physics, and deterministic tab back-stack navigation (`TabBackNavigator`).

---

## 2. High-Level System Architecture

```mermaid
flowchart TD
    subgraph UI_Layer["Presentation Layer (Jetpack Compose)"]
        A1["MainActivity & Crystal Dock: TabBackNavigator & Root Hosting"]
        A2["OnlineMusicScreen: Music Hub, Moods & Like-a-Playlist"]
        A3["YourLibraryScreen: Playlists, Downloaded & Liked Sync"]
        A4["SearchHubScreen: Discovery & Shield Browser Launch"]
        A5["MicaShieldBrowser: Ad-Shield, Stream Sniffer & 60fps PiP"]
        A6["MicaMusicWidgetProvider: 4x2 Home Launcher Widget"]
    end

    subgraph Service_Layer["Core Media Service & Coordinators"]
        B1["PlaybackService: Foreground Media3 Service"]
        B2["OnlinePlaylistLikeCoordinator: Playlist Save & Library Sync"]
        B3["JamSyncController: HTTPS SSE Social Listening"]
        B4["FeedCacheManager: Cold-Start Cache & Track Deduplication"]
        B5["AudioDownloadManager & TrackArtworkStore: Offline Storage & Art"]
    end

    subgraph Native_Engines["Native Decoding & Media Engines"]
        C1["LibVLC 3.7.7 JNI: Hardware Video/Audio Decoder"]
        C2["10-Band Biquad Graphic Equalizer & Audio Focus"]
        C3["StrokeView & SubtitleTranslator: Outline & AI Subtitles"]
        C4["AudioStreamResolver: JioSaavn, YtMusic & Stream Sniffer"]
    end

    subgraph Storage_Layer["Persistence, Caching & Deep Links"]
        D1["Room Database: PlayerDatabase (PlayerDao, PlaylistEntry, SavedMedia)"]
        D2["Feed & Artwork Cache: JSON Feeds & Local Cover Cache"]
        D3["Cloudflare Worker + GitHub Pages: Short Playlist Share Links"]
    end

    UI_Layer --> Service_Layer
    Service_Layer --> Native_Engines
    Service_Layer --> Storage_Layer
```

---

## 3. Subsystem Specifications

### 3.1 Music Hub, Deduplication & Like a Playlist
- **Dual-Engine Stream Resolution**:
  - `JioSaavnClient`: Resolves 320 kbps AAC/MP4 streams with album art and metadata.
  - `YtMusicClient`: Resolves direct audio streams as fallback while filtering out long mixes and artist-portrait mismatches (`ArtworkSanitizer`).
- **Track Deduplication**:
  - `FeedCacheManager.deduplicated()` and `normalizeTrackDedupeKey` strip redundant edition suffixes and merge duplicate tracks before rendering.
- **Like a Playlist (`OnlinePlaylistLikeCoordinator`)**:
  - Surfaces synchronized heart toggles across Home Featured Playlists, Playlists tab/search rows, and the Playlist Detail header.
  - Persists tracks atomically via `PlayerDatabase.runInTransaction` using durable URIs (`saavn_*`, `yt_*`, `resolve://audio/...`), caches playlist cover art via `TrackArtworkStore`, guards reserved playlist names (`Favorites`, `Liked Songs`), and keeps `OnlineMusicScreen`, `YourLibraryScreen`, and `MainActivity` synced on rename or delete.

### 3.2 Playlist Sharing & Deep-Link Handoff
- **Short Links**: Shares playlists via the MICA Cloudflare Worker (`https://mica-paste.tgbsri2006.workers.dev`) backed by KV storage.
- **Web Handoff**: GitHub Pages endpoints (`docs/p/`, `docs/s/`) decode shared payloads and launch the app via `mica://` intent URIs into `MainActivity` (`launchMode="singleTask"`).

### 3.3 Home Screen Widget (`MicaMusicWidgetProvider`)
- **Layout (`widget_mica_music.xml`)**: 4x2 widget featuring rounded album art, track metadata, Previous / Play-Pause / Next controls, and 4 quick-pick cards.
- **IPC**: Dispatches `ACTION_WIDGET_PLAY_PICK` broadcasts to `PlaybackService` for instant background playback without opening the full UI.
- **Timeline Updates**: Synchronizes progress smoothly via `partiallyUpdateAppWidget`.

### 3.4 Cinema Video Engine & AI Subtitles
- **LibVLC 3.7.7**: Plays 10-bit HEVC, AV1, VP9, and complex subtitle formats (ASS/SSA, PGS, SRT) directly via JNI surface buffers.
- **Unified Single-Engine Subtitles**: `StrokeView` renders crisp outlines without dual-border artifacts, supporting continuous 50%–300% vertical drag-to-scale persistence.
- **Online & AI Subtitles**: Integrates `OpenSubtitlesClient`, `SubtitleTranslator`, and `AutoSubEngine` for searching, translating, and generating subtitles.

### 3.5 MICA Shield Browser & 60fps Edge-to-Edge PiP
- **Ad Blocking (`MicaAdShield`)**: Intercepts advertising requests in `shouldInterceptRequest` and injects cosmetic DOM cleanup rules.
- **Stream Sniffer**: Detects `.m3u8`, `.mp4`, HLS, and DASH streams and surfaces a floating action pill to hand playback directly to LibVLC.
- **Edge-to-Edge 60fps PiP**: Isolates active YouTube video elements to a 1:1 edge-to-edge viewport, prevents pause stalls during home/PiP transitions, fast-skips mid-roll ads, supports Shorts looping/auto-next, and restores standard browser state when returning to fullscreen.

### 3.6 MICA JAM Worldwide Social Listening
- **HTTPS SSE Relay (Port 443)**: Synchronizes rooms over `ntfy.sh` Server-Sent Events, operating reliably across mobile carrier NAT, hotspots, and restricted Wi-Fi.
- **Micro-Tempo Steering**: Smoothly adjusts playback tempo (`0.92f`–`1.08f`) to eliminate drift within 1–2 seconds without pitch artifacts or rebuffering.
- **Session Persistence**: Backed by a dedicated `SupervisorJob` in `JamSyncController` so rooms survive navigation, rotation, and background playback.

### 3.7 Crystal Dock, Navigation & Audio Hygiene
- **Smart Tab Back-Stack (`TabBackNavigator`)**: Deduplicates visited tab history (`MAX_HISTORY_SIZE = 10`), clears history when returning to `"Folders"`, steps back one tab at a time from `Audio`/`Online`/`Library`, and enforces a `2000ms` double-back `"Press back again to exit"` confirmation at `"Folders"` root while keeping background audio alive.
- **Audio Hygiene (`Library.isExcludedNonMusicAudio`)**: Excludes WhatsApp Audio, Voice Notes, call recordings, and `.amr`/`.3gp`/`.3gpp`/`.awb` recorder files across media scans and cached loads.
- **App-Scoped Downloads**: Restricts **Library → Downloaded** to `AudioDownloadManager.getDownloadDir()` (`Music/MSPlayer`), sorted newest-first.

---

## 4. Verification, Build & Compliance

| Domain | Specification | Status |
| :--- | :--- | :--- |
| **Application ID** | `app.mica` | Verified in `app/build.gradle.kts` |
| **Launcher & In-App Label** | `MICA` | Verified across manifest & UI |
| **Minimum / Target SDK** | Android 8.0 (API 26) / API 36 | Verified in `app/build.gradle.kts` |
| **ABI Target** | `arm64-v8a` | Verified in `app/build.gradle.kts` |
| **CI Pipeline** | GitHub Actions (`testDebugUnitTest`, `assembleDebug`, GitHub Release) | Verified on `v1.1.0.18` |
| **APK Artifact** | `MICA-v1.1.0.18-arm64.apk` | Published on GitHub Releases |

---

## 5. Provenance & Attribution
- **Application Source**: Copyright © 2026 SRIRAM S & ANTIGRAVITY. Licensed under the [MIT License](LICENSE).
- **LibVLC Android**: Licensed under [LGPL-2.1](app/src/main/assets/licenses/LGPL-2.1.txt) by VideoLAN and contributors.
- **Third-Party Notices**: See [THIRD-PARTY-NOTICES.md](THIRD-PARTY-NOTICES.md).
