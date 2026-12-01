### v0.9.2
- Update popup now shows only the new version's changes
- Fixed music artwork/audio mismatches and Hindi/Kannada/Telugu wrong-language fallback on Spotify tracks
- Balanced Loop icon size (`19dp`) to match Shuffle
- Shorter MICA playlist share links (`mica://p?c=...`)
- Restored fluid S26 Ultra-style dock bar horizontal drag & spring stretch animation

### v0.9.1
- Ultra-compact playlist share links (`mica://playlist?c=...`, ~75-80% shorter)
- Changelog in Settings now only appears when a new update is available

### v0.9.0
- Smooth 60fps default refresh rate across all devices (removed LTPO/VRR display switching)
- Fixed occasional UI freezes & dropped music playback (serialized LibVLC calls on IO + off-main media info)
- Compact GZIP-compressed MICA playlist share links (`mica://playlist?gz=...`)
- Flaticon 24dp Music Player icons & 1-tap Shuffle ↔ Loop toggle

### v0.8.9
- Flaticon 24dp Music Player icons (Timer moon, Download, Lyrics, Share, Cast) aligned flush with artwork & seekbar
- Fixed 1-tap Shuffle ↔ 1-tap Loop toggle
- Fixed debug keystore signing & clean cumulative release notes in Settings update popup

### v0.8.7
- Cumulative clean release notes in Settings & update popup (v0.8.7 down to v0.8.3)

### v0.8.6
- Added in-app **What's New** release history in Settings (v0.8.6, v0.8.5, v0.8.4, v0.8.3)
- Cumulative clean release notes in the update dialog (no raw GitHub compare URLs)

### v0.8.5
- Translucent frosted-glass home screen widget
- Uniform 24dp Material Rounded icons in Music Player, aligned flush with artwork & seekbar
- Removed NEW badge and 3-dots on playlist song rows & playlist cards (long-press for options)
- Smoother 120Hz Music Player drag-down minimize transition
- Fixed occasional app freezes / ANRs by moving LibVLC stop & media setup off the main thread

### v0.8.4
- Fixed HTTPS/SSL certificate trust for album artwork & online music
- Improved Spotify & YouTube playlist import with custom naming, 1:1 square thumbnails & MICA sharing
- Playlist options menu (Rename, Change thumbnail, Share, Delete) & active playing song highlight
- Improved Tamil vs Kannada/Hindi audio stream matching & Settings update checker

### v0.8.3
- MICA JAM listen-together sync over LAN/Hotspot
- Lossless FLAC & ALAC playback with quality badges
- AI subtitle generation, translation & Liquid Glass UI
