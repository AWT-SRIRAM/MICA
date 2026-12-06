v1.0.2
• Restored crisp native YouTube captions across portrait, landscape, inline autoplay, and miniplayer (eliminated duplicate #mica-yt-captions box over native DOM captions)
• Restricted #mica-yt-captions fallback to /watch and /shorts when native DOM captions are absent, capped to 2 lines

v1.0.1
• Kept Shield Browser toolbar clean (removed subtitle icon; browser captions silently inherit saved SubtitleStyle)
• Eliminated double YouTube captions (removed duplicate loadStreamSubtitlesAsync calls, hid ::-webkit-media-text-track-container, and deduplicated rolling ASR cues)

v1.0.0
• Added YouTube json3 & /api/timedtext interception + DOM mirroring so manual, AI (ASR), and auto-translated captions render in MICA Browser & Video Player
• Added SubtitleStyle.toBrowserOverlayCss() and a live Subtitle Style button in MICA Shield Browser
• Fast-start stream resolution: first-winner parallel client racing, 2h video stream cache, background watch pre-warm, oEmbed skip, and adaptive nearoptimal ramp-up
• Fixed secondary top-docking (dockTop = style.secondaryTop) in NativeSubtitleOverlay

v0.9.29
• Fixed YouTube full-length watch video captions by targeting the active player video and checking real caption bounding boxes
• Debounced ad-skip MutationObserver and guarded seeks to prevent video buffer stalls without refreshing
• Restored playlist cover thumbnails (custom or first track art) with MICA logo fallback for fresh empty playlists

v0.9.28
• Added #mica-yt-captions overlay in MICA Browser so YouTube & Shorts CC captions display reliably
• Removed (Primary) and (Secondary) labels from dual-subtitle selection in the Subtitle menu
• Unified SubtitleStyle → .ass conversion for streaming .srt/.vtt subtitles to match local playback
• Security & CI hygiene: strict http/https JS bridge validation, scrubbed personal paths/secrets, and enabled unit tests in CI

v0.9.27
• Removed Chapters UI from the local video player
• Prioritized Groq Whisper & Deepgram over Gemini for accurate AI subtitle timestamp alignment and tightened line wrapping to 1–2 lines
• Restored YouTube Mobile and Desktop captions visibility across SPA navigation in MICA Browser

v0.9.26
• Restored multi-subtitle selection (Primary + Secondary) in the local video player
• Preserved full .ass / .ssa formatting via LibVLC native renderer for streaming and local .ass subtitles

v0.9.25
• Restored Settings → About layout (removed offline What's New entry) and simplified Cloud AI Access subtitle
• Pure #000000 black background on all launcher, adaptive foreground, and widget logo assets

v0.9.24
• Restricted SubDL, SubSource, Wyzie, and TMDB keys behind Settings access gate (OpenSubtitles stays open)
• Added offline "What's New" dialog in Settings → About
• Fixed streaming .ass subtitle loading race and added dynamic [Events] Format parsing
• Removed remaining white corner triangles on home screen widget icons

v0.9.23
• Added TOTP-restricted Cloud AI Access (Speech-to-Text, Translation, AI Personalize) unlocked only via Settings
• Hardened .ass / .ssa subtitle Dialogue parsing for streaming subtitles
• Enabled WebView databaseEnabled and removed player-container width clipping for YouTube captions
• Pure black #000000 icon bezel and removed duplicate Liked Songs entry in Library

v0.9.22
• Streaming video subtitles (.srt/.vtt/.ass) now render directly via StrokeView matching local player
• Ensured YouTube and Shorts CC captions stay visible in MICA Browser
• Capitalized "The Universe of Entertainment" and added clean black corner edges to app logo

v0.9.21
• Restored YouTube video and Shorts captions in MICA Browser
• Removed white top corners from the MICA app logo on playlists
• Crisp StrokeView subtitle rendering for streaming .srt/.ass subtitles matching local player
• Pasted YouTube links in Streaming Options now redirect straight to MICA Browser
• Faster YouTube stream resolution with parallel 3-client racing

v0.9.20
• Converted all streaming .srt and .vtt subtitles into styled .ass subtitles automatically
• Fixed CSS injection SyntaxError so center-bottom YouTube and Shorts captions apply cleanly
• Stronger zero-click YouTube ad skipping for mobile Skip Ad buttons

v0.9.19
• Clean linear browser bar: Back, editable URL, Refresh, and Close (removed shield badge and title)
• Lag-free YouTube fullscreen switching via persistent native FrameLayout host
• Automatic zero-click YouTube ad skipping and faster mute/fast-forward
• Center-bottom aligned captions for both YouTube videos and Shorts
• Custom playlists now display the MICA app logo instead of random thumbnails

v0.9.18
• Fixed streaming video .ass subtitles not loading across streams
• Restored YouTube video and Shorts subtitles inside MICA Browser
• Full-width responsive YouTube playback in portrait mode (like Brave and native YouTube)
• Fixed custom playlists showing random thumbnails instead of playlist or track art

v0.9.17
• iOS 26 Liquid Glass dock bounce and smooth tab crossfade transitions
• Updated two-arrow Loop icon in the Music Player
• Fixed JioSaavn IDs leaking into YouTube Music share links and added playlist link fallback
• Forced landscape fullscreen and added Brave-style editable address/search bar in MICA Browser
• Language-aware YouTube Music playlist playback and fresh per-user For You recommendations
• Styled .ass subtitle rendering for streaming videos matching the local player

v0.9.16
• Removed the 3-second dark loading overlay so YouTube opens right away in MICA Shield
• Fixed YouTube Shorts captions sitting at the top (kept above bottom controls across navigation)
• Song Share now outputs a real clickable YouTube Music link (playable anywhere & openable in MICA)

v0.9.15
• Fixed YouTube video playback inside MICA Shield Browser (removed broken fetch/JSON intercept)
• Added full HTML5 fullscreen video support in MICA Shield Browser

v0.9.14
• Fixed YouTube videos jumping to the end and 1-3s black pause screen in MICA Shield
• Fixed YouTube Shorts captions appearing at the very top (now anchored above bottom controls)
• Always-clickable https:// song share links (paste.rs -> dpaste.org -> MICA link) that open in MICA Player
• Faster YouTube startup with 450ms network caching and parallel stream racing
• Fluid bottom dock bar animation tuned to feel smooth like 120fps at 60fps default

v0.9.13
• Update popup now shows only the latest version notes on all MICA versions
• Improved YouTube playback on Wi-Fi and VPN with VISIONOS client & adaptive fallback
• Stronger ad-free YouTube playback inside MICA Shield Browser (JSON ad pruning + stubs)
• Smoother LibVLC 4K hardware decoding (--mediacodec-dr) and network reconnects

v0.9.12
• Direct inline ad-free YouTube playback inside MICA Shield Browser (including Search -> Videos)
• Clickable shared song & playlist links open directly in MICA Player
• Create your own custom playlists (+ Create) and share Liked Songs
• Smoother 120fps bottom dock bar animation
• 60fps default and Continue Watching card OFF by default (both toggleable in Settings)
• Clean update notes without # symbols across all versions

v0.9.11
• Added automatic backup video engine when YouTube blocks VPN or Wi-Fi connections

v0.9.10
• Fixed MICA appearing for PDF and DOCX files (only shows for video and audio)
• Added "Creating shareable link..." feedback and link caching for faster playlist sharing

v0.9.9
• Removed the audio quality badge from the main music player screen (kept under 3 dots -> Information)
• Improved short playlist share link reliability

v0.9.8
• Playlist sharing now outputs a single short clickable link (no extra text)

v0.9.7
• Added 320 KBPS / 160 KBPS audio quality badge in the music player
• Higher video streaming quality (up to 4K when available)
• Fixed the 120Hz toggle in Settings to match the 60fps default

v0.9.6
• Fixed app signing key consistency so future updates install without uninstalling

v0.9.5
• Shared playlists now format cleanly as 5-7 lines of text with a MICA playlist code

v0.9.4
• Instant, fluid bottom navigation bar with zero tap delay (60fps default, 120fps option in Settings)
• Instant Next / Previous song swipe (stops previous track right away instead of keeping it playing)
• Circular two-arrow Loop icon in the music player
• Automatic backup music engines when a network blocks the primary music source
• Better lyrics loading for songs with multiple artists or movie titles

v0.9.3
• Clean, simple update notes showing only the latest version
• Smoother bottom navigation bar slide animation
• Music covers and audio now match properly in playlists
• Improved Tamil and preferred language song playback
• Balanced Loop icon size in the music player
• Shorter, easier-to-share MICA playlist links

v0.9.2
• Update popup now shows only the latest version's changes
• Fixed music cover and audio mismatches in playlists
• Improved language matching for Tamil and other regional songs
• Balanced Loop icon size in the music player
• Shorter MICA playlist share links
• Smoother bottom bar drag and slide animation

v0.9.1
• Shorter MICA playlist share links
• Update notes now appear only when a new version is available

v0.9.0
• Smooth 60fps default experience across all devices
• Fixed occasional app freezes and music not starting
• Compact playlist share links and updated music player icons

v0.8.9
• Seamless app updates without losing playlists
• Refreshed music player icons and 1-tap Shuffle / Loop switch

v0.8.7
• Clean release notes inside the Settings update popup

v0.8.6
• Updated Settings update dialog notes

v0.8.5
• Frosted-glass home screen music widget
• Cleaner playlist rows (long-press playlists for options)
• Smoother drag-down minimize animation on the music player
• Fixed occasional app freezes

v0.8.4
• Fixed album artwork loading over the internet
• Custom playlist naming, square thumbnails, and playlist sharing
• Highlighted currently playing song inside playlists

v0.8.3
• MICA JAM listen-together sync with friends
• High-quality lossless music playback and AI subtitles
