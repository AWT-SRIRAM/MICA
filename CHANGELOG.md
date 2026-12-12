## v1.1.0.18
- Added Like a Playlist heart toggles on Home Featured Playlists, Playlists tab/search rows, and the Playlist Detail header—saving tracks and cover art locally into Library → Your Playlists with bidirectional rename & delete sync
- Added TabBackNavigator and double-back exit ("Press back again to exit" within 2000ms) on the default Video/Folders root while preserving background audio playback

## v1.1.0.17
- Redirected Library Trending Hits straight to the Music tab with the Trending chip selected and scrolled into view
- Added universal single-step Back gesture unwinding across Library, Music, Search Hub, and Video folders
- Upgraded the Crystal bottom dock with smoother droplet spring physics, active icon lift, and directional tab transitions
- Removed the Recently Added shelf from Video Folders and the top filter chips row from Library
- Filtered WhatsApp Audio, voice notes, call recordings, and recorder files out of Local Audio and restricted Library Downloaded strictly to MICA downloads

## v1.1.0.16
- Fixed YouTube full-video Picture-in-Picture 25% gray area by isolating only the active video to 100% edge-to-edge black with exact aspect ratio and 1:1 WebView viewport scaling
- Fixed continuous Picture-in-Picture playback for both YouTube Shorts and full videos with synchronous PiP transition hooks, pause interception, mid-roll ad fast-skip, Shorts looping, and auto-next playback
- Eliminated PiP micro-stutters by throttling DOM observers and skipping DOM scans while playing in PiP

## v1.1.0.15
- Added Brave-architecture 3-step 60fps YouTube browser PiP with a 1-tap toolbar PiP icon, fullscreen-first hardware capture, and automatic fullscreen exit on return
- Upgraded Top Hits, Relax, Sign In, and Downloads to clean monochrome Material 3 icons with zero emojis
- Added ArtworkSanitizer and Artist Top Result filtering so Music song rows never show artist portraits

## v1.1.0.14
- Removed Seek, Pause, and Forward buttons from Picture-in-Picture and fixed cross-orientation sourceRectHint so YouTube PiP plays edge-to-edge at 60fps with zero left gray gap
- Switched Music category tabs to clean monochrome Material 3 Rounded icons while keeping the bottom dock bar untouched
- Expanded Top Hits and Trending to load a full 50 unique tracks
- Replaced Tamil Dance and Tamil Pop with Gemini-personalized Feel Good, Workout, Relax, Sleep, and Focus mood tabs

## v1.1.0.13
- Added seamless background-to-native hardware PiP handoff for long YouTube videos so PiP plays continuously at 60fps with zero left gray gap
- Fixed the swipe-home pause-guard bug and fullscreen WebView dismissal so YouTube Shorts and fallback PiP never stall
- Reverted the Music Player controls back to v1.1.0.11 while keeping the smooth Play/Pause thumbnail scale effect
- Applied Solar Bold-Duotone website icons strictly to the Music discovery tab bar
- Restored the v1.1.0.10 Rose Glow Intro Onboarding with clean, minimal copy

## v1.1.0.12
- Fixed the 0.25s PiP stutter and 35% dark-gray left gap on regular YouTube videos, hiding Autoplay, CC, Settings, Play, Next, and header bars in PiP
- Added an automatic one-time refresh on the first YouTube video so it starts without a 5-second delay
- Restored the Pink-based minimal Intro Tour and removed technical tags
- Redesigned the Music Player with breathing artwork, a frosted bottom dock, and Solar vector icons

## v1.1.0.11
- Cleaned up YouTube and Shorts Picture-in-Picture so only the video plays with zero overlays and native -10s, Play/Pause, and +10s controls
- Made Fullscreen-to-PiP transitions smooth with pre-armed window bounds and deferred orientation resets
- Simplified the MICA Intro Tour with shorter, easier-to-read slides
- Rebuilt Music tab icons as crisp 24dp filled multi-tone icons aligned cleanly with every label

## v1.1.0.10
- Redesigned the MICA Intro Tour with a live aurora backdrop and morphing 3D showcase
- Upgraded Music tab icons to larger, cleaner multi-tone icons without circles
- Local movie subtitles now shrink neatly to 1-2 compact lines in Picture-in-Picture
- YouTube Shorts now enters clean vertical 9:16 Picture-in-Picture with buttons hidden

## v1.1.0.9
- New interactive MICA Feature Tour with live previews
- Replaced plain emoji icons on Music tabs with crisp vector badges
- Fixed Picture-in-Picture video for movies so both video and audio play smoothly
- Every Music tab now loads 25+ songs, and Library Trending Hits opens Trending directly
- Tapping the 3 dots in Music Player opens Track Info right away with full-caps MICA branding
- Simplified Settings by enabling playback defaults automatically

## v1.1.0.8
- YouTube full videos now start ad-free right away from the very first video
- YouTube browser videos now support Picture-in-Picture and background playback
- Music Home and For You keep the exact same songs when returning from an artist or switching tabs
- Filtered out non-Tamil tracks like Telugu-tagged songs from Tamil Home Quick Picks

## v1.1.0.7
- YouTube full videos now start right away without waiting for ads to skip
- Ads between YouTube Shorts are blocked and skipped automatically
- Music Home Quick Picks now shows only real Tamil songs without mixes
- Additional settings in Settings is now a neat collapsible dropdown

## v1.1.0.6
- Share any song with a short, clean MICA link
- Importing a playlist now skips duplicate songs automatically
- All Music playlists now load 100+ songs, with Tamil set as the default
- Music Home Quick Picks now shows real songs instead of 1-hour mixes
- Languages in Settings is now a neat collapsible dropdown
- YouTube Shorts now fits the full video on screen without zooming in

## v1.1.0.5
- Fixed Liked Songs and Online Music becoming unresponsive after playing and stopping local downloaded audio
- Fixed 60+ track shared playlist links crashing or failing during deep link open and Import Playlist
- Removed the Cloud AI Direct Unlock bypass so Cloud AI Access stays strictly protected by your Authenticator TOTP code
- Added full SHA-1 / SHA-256 / SHA-512 (6- or 8-digit) Authenticator support and safe build key ID mismatch diagnostics

## v1.1.0.4
- Offline downloaded songs, device audio, Liked Songs, and Top 50 now auto-play the next track in order
- Fixed "Unable to open link" for capitalized or pasted MICA playlist links and ensured shared playlists open straight into your Library
- Added resilient short-link fallback for playlist sharing when the custom paste service briefly times out
- Fixed Cloud AI Access verification with clearer error diagnostics, backup passcode support, and direct unlock in Settings
- Steadier native YouTube and YouTube Shorts captions without mid-video reloads or layer glitches

## v1.1.0.3
- Connected MICA's live Cloudflare Worker for short ~41-char playlist links
- Shared playlist links now open straight inside the playlist's songs screen
- More reliable native YouTube and Shorts captions without sudden drops
- Automatic backup short-link hosts if the main server is briefly unreachable

## v1.1.0.2
- Native YouTube captions now start right at 0:00 without waiting 5 minutes after ads
- YouTube Shorts fits cleanly on screen with no cropped or stretched edges
- Added MICA custom paste short-link support for sharing large playlists

## v1.1.0.1
- Removed custom YouTube caption overlays so native YouTube captions work cleanly just like Brave
- Native aspect ratio on YouTube Shorts, mini-player, portrait videos, and smart portrait/landscape fullscreen
- Pure MICA webpage playlist sharing for 60 to 500+ songs without third-party paste sites

## v1.1.0
- Each YouTube Short now shows its own captions instead of keeping the first Short's captions
- Shared playlist links now work everywhere: tapping a link, sharing to MICA, or pasting in Import Playlist

## v1.0.9
- YouTube Shorts now fits cleanly on your screen without hiding buttons behind the camera notch or bottom bar
- Swipe back once to leave YouTube Shorts right away instead of going back through every Short you watched

## v1.0.8
- Fixed captions disappearing after 10 minutes on long YouTube videos
- Fixed shared playlist links opening and closing MICA right away; shared playlists now save and open directly in your Library

## v1.0.7
- YouTube video and Shorts captions now load right away
- Fixed "Open in MICA" links accidentally opening an empty video player
- Shorter, cleaner playlist share links
- Removed the floating quality button from the YouTube screen (still available in Settings)

## v1.0.6
- Blocked sponsored ads on the YouTube Home feed
- Shorter web links for shared playlists
- Improved captions on YouTube Shorts

## v1.0.5
- Added full version history to the changelog
- Permanent web links for shared songs and playlists
- Wider Transcribe and Translate boxes so buttons fit cleanly on screen
- Cleaner, shorter text in Settings

## v1.0.4
- Added a YouTube & Shorts video quality picker in Settings (Auto, 1080p, 720p, 480p, 360p)
- Added collapsible dropdown cards in Settings
- Removed Equalizer menus from the video and music players
- Dual Subtitles enabled by default when translating subtitles
- Removed podcasts from Personalized music feeds so only songs appear
- Fixed the music player getting stuck on old song links
- Upgraded the MICA webpage

## v1.0.3
- Simpler subtitle tools
- Pasted YouTube links in search bars open straight in MICA
- Full-screen YouTube Shorts support

## v1.0.2
- Cleaner YouTube captions in portrait, landscape, and mini-player without duplicates

## v1.0.1
- YouTube browser captions automatically match your saved subtitle style
- Removed duplicate caption lines

## v1.0.0
- Added support for manual, auto-generated, and translated YouTube captions
- Faster video and music loading

## v0.9.29
- Fixed captions on full-length YouTube videos
- Smoother ad-skipping without video buffering
- Restored playlist cover artwork with MICA logo fallback

## v0.9.28
- Added YouTube and Shorts caption support in MICA Browser
- Simpler dual-subtitle picker in the video player
- Styled streaming subtitles to match local video subtitles

## v0.9.27
- Removed Chapters from the local video player
- Better timing for AI-generated subtitles
- Improved YouTube captions while browsing

## v0.9.26
- Brought back dual subtitles (two subtitle tracks at once) in the video player
- Better formatting for styled (.ass) subtitles

## v0.9.25
- Cleaner About section in Settings
- Pure black background on the MICA app icon and widgets

## v0.9.24
- Added What's New dialog in Settings
- Better loading for online and styled subtitles

## v0.9.23
- Added Cloud AI Access controls in Settings
- More reliable styled subtitle loading

## v0.9.22
- Online video subtitles now match local video subtitle styling
- Kept YouTube and Shorts captions visible

## v0.9.21
- Restored YouTube and Shorts captions in MICA Browser
- Pasted YouTube links open directly in MICA Browser
- Faster YouTube playback startup

## v0.1.0
- First release of MICA media player and Shield Browser
