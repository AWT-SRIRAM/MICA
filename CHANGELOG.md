## v1.0.9
- Kept dark #000000 system status and navigation bars visible on YouTube Shorts for authentic fit without notch clipping
- Added one-gesture back exit from YouTube Shorts (skips all swiped Shorts history in one step)
- Instant SPA URL tracking across Shorts swipes via pushState, replaceState, and popstate hooks

## v1.0.8
- Fixed long-video captions disappearing after 10 minutes (chunk merging, srv3/VTT parsing, overlap-safe lookup, fullscreen re-attach)
- Fixed shared playlist links opening and immediately closing MICA (singleTask launchMode, IO-thread auto-save, HTTP 200 handoff pages)

## v1.0.7
- Instant YouTube and Shorts captions via playerResponse and reel_item_watch prefetch with per-video cache
- Fixed Open in MICA deep-link guard so webpage links never open a blank video player
- Compact v2 playlist share links and in-app Shared Playlist Preview (Play Now / Save to Library)
- Removed on-screen quality pill from YouTube and Shorts browser

## v1.0.6
- Short awt-sriram.github.io/MICA playlist links
- Blocked YouTube Home and Feed sponsored ad cards
- Added in-player YouTube and Shorts quality pill (Auto, 1080p, 720p, 480p, 360p)
- Fixed YouTube and Shorts captions overlay when mobile CC button is absent

## v1.0.5
- Complete release history added to CHANGELOG.md
- Permanent awt-sriram.github.io/MICA links for shared songs and playlists
- Cleaner Settings descriptions
- Wider Transcribe and Translate subtitle boxes for landscape screens
- Immediate YouTube video and Shorts captions on initial page load

## v1.0.4
- Full-screen YouTube Shorts with quality selector (Auto, 1080p, 720p, 480p, 360p)
- Back, URL, Refresh, and Close bar for normal YouTube videos
- Dropdown cards and short explanations in Settings
- Removed Equalizer UI from video and music players
- Wider Transcribe and Translate subtitle boxes with Dual Subtitles by default
- Filtered out podcasts so Personalized feeds only show songs
- Fixed music player getting stuck on stale stream links
- Upgraded MICA webpage at awt-sriram.github.io/MICA

## v1.0.3
- Cleaner subtitle tools without extra AI access screens
- YouTube link redirection in search bars
- Full-screen YouTube Shorts support

## v1.0.2
- Restored crisp native YouTube captions across portrait, landscape, inline autoplay, and miniplayer
- Restricted fallback captions overlay to /watch and /shorts when native DOM captions are absent

## v1.0.1
- Kept Shield Browser toolbar clean (browser captions silently inherit saved SubtitleStyle)
- Eliminated double YouTube captions and deduplicated rolling ASR cues

## v1.0.0
- Added YouTube json3 and /api/timedtext interception + DOM mirroring for manual, AI, and auto-translated captions
- Added live Subtitle Style support in MICA Shield Browser
- Fast-start stream resolution with parallel client racing and 2h video stream cache
- Fixed secondary top-docking in NativeSubtitleOverlay

## v0.9.29
- Fixed YouTube full-length watch video captions by targeting the active player video
- Debounced ad-skip MutationObserver and guarded seeks to prevent buffer stalls
- Restored playlist cover thumbnails with MICA logo fallback

## v0.9.28
- Added #mica-yt-captions overlay in MICA Browser for YouTube and Shorts CC captions
- Removed (Primary) and (Secondary) labels from dual-subtitle selection
- Unified SubtitleStyle to .ass conversion for streaming subtitles
- Security and CI hygiene improvements with unit tests enabled in CI

## v0.9.27
- Removed Chapters UI from the local video player
- Prioritized Groq Whisper and Deepgram for AI subtitle timestamp alignment
- Restored YouTube Mobile and Desktop captions visibility across SPA navigation

## v0.9.26
- Restored multi-subtitle selection (Primary + Secondary) in the local video player
- Preserved full .ass / .ssa formatting via LibVLC native renderer

## v0.9.25
- Simplified Settings About layout and Cloud AI Access subtitle
- Pure #000000 black background on launcher, adaptive foreground, and widget logo assets

## v0.9.24
- Restricted SubDL, SubSource, Wyzie, and TMDB keys behind Settings access gate
- Added What's New dialog in Settings
- Fixed streaming .ass subtitle loading race and added dynamic [Events] Format parsing

## v0.9.23
- Added TOTP-restricted Cloud AI Access unlocked via Settings
- Hardened .ass / .ssa subtitle Dialogue parsing for streaming subtitles
- Enabled WebView databaseEnabled for YouTube captions

## v0.9.22
- Streaming video subtitles now render directly via StrokeView matching local player
- Ensured YouTube and Shorts CC captions stay visible in MICA Browser

## v0.9.21
- Restored YouTube video and Shorts captions in MICA Browser
- Pasted YouTube links in Streaming Options redirect straight to MICA Browser
- Faster YouTube stream resolution with parallel 3-client racing

## v0.1.0
- Initial public release baseline of MICA media player and Shield Browser
