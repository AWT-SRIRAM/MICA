# MICA Changelog

Simple, easy-to-read release notes for every MICA update.

## Unreleased (Next: v1.1.0.44)
- **Liquid Glass (iOS) Theme**: Replaced White Liquid Glass with a cleaner Apple-style `#F2F2F7` Liquid Glass theme, soft shadows, hairline borders, and `#007AFF` accent
- **Smoother Motion Everywhere**: Added spring press feedback, jelly Play/Pause button bounce, velocity-based player swipe dismiss, directional tab slides, blooming 3-dot menus, and smooth list reordering
- **Top 50 Fix**: Top Hits now reliably fills all 50 songs instead of stopping at 19–27
- **Cleaner UI & Splash**: Removed the white launch splash screen, stripped `(From "...")` movie tags from titles, and locked one consistent cover per song
- **Cold-Start Notification Tap**: Play/Pause/Next/Previous notification actions now use foreground service intents

## v1.1.0.43
- **Share Links & Intro**: Added Web `/s/#...` song share link playback, redesigned share page, and upgraded the `MICA ONE` intro screen
- **Better Covers & Feel**: Prefer official movie OST covers over compilation albums, added global spring press feedback, and improved Media3 cold-start ownership
- **Sync Metadata Fix**: Included artwork and real artist names in synced history

## v1.1.0.42
- **Rounded Liquid Dock**: Clipped dock spring animation inside a rounded-rectangle capsule with bouncy glide
- **Keep Playing on Swipe**: Swiping away the notification no longer closes playback
- **HD Covers & Language Chips**: Upgraded low-res thumbnails to HD and kept feed chips matched to your language

## v1.1.0.41
- **Full-Length Cloud Subtitles**: Sent full episodes as one audio file to `SRM Cloud v1.0` (fixes 3:50 cutoff)
- **Better Track Matching**: Added karaoke/cover filter so songs fall back to official YouTube Music masters when needed
- **Media3 Audio Engine**: Added standalone 32-bit float ExoPlayer + USB-C DAC bit-perfect foundation

## v1.1.0.40
- **Faster Release Build**: Turned on R8 optimization for smoother animations and a smaller APK
- **50-Song Top Hits**: Loaded Top Hits faster in parallel with auto-injected `SRM Cloud` tokens

## v1.1.0.39
- **Cold-Start Fix**: Auto-started `MicaMediaLibraryService` and removed duplicate media browser registration

## v1.1.0.38
- **120 FPS Dock**: Removed extra offscreen buffer and kept dock animations out of Compose recomposition

## v1.1.0.37
- **Recent Media Hook**: Added `EXTRA_RECENT` and `onPlayFromMediaId` for background playback resumption

## v1.1.0.36
- **Crash Fix**: Replaced an invalid LibVLC resampler flag with a safe fallback

## v1.1.0.35
- **Audio & Cloud Subs**: Added Phase 2 DSP (resampler, limiter, Opus priority, loudness normalization) and `SRM Cloud v1.0` subtitle client

## v1.1.0.34
- **PiP & Polish**: Added Android 12+ PiP, cleaner Settings sync styling, stopping video audio on Back, and improved subtitle layout

## v1.1.0.33
- **Subtitle Timing**: Fixed rapid word flashing and improved speech onset timing with Gemini polish

## v1.1.0.32
- **Stability**: Collapsed stretched subtitle words, added Gemini fallback, and fixed PiP buffering

## v1.1.0.31
- **Progress & Playback**: Added speech timing, live transcribe progress, clean `1.0x` audio, and playlist/PiP fixes

## v1.1.0.30
- **Upgraded ASR Subtitle Pipeline**: Added repetition-loop and outro hallucination filtering in `AutoSubEngine` and `SpeechToTextClient`, `0.55s` pause / `5.5s` max cue segmentation, `36`-char balanced wrapping (`34` Tamil / `18` CJK), natural line-2 casing, and `1920x1080` styled `.ass` output
- **Unique Audio Feed Thumbnails**: Deduplicated `thumbUrl` across Audio Home feeds in `FeedCacheManager` so compilation covers don't repeat across rows
- **Full-Bleed Music Player Artwork**: Automatically trims baked-in top/bottom letterbox black bars from loaded artwork in `MusicPlayer`

## v1.1.0.29
- **Fixed Liked Songs Bulk-Wipe Bug**: Fixed `CloudLibrarySync` key-mismatch (`jiosaavn:` vs `meta:`) and added base-title + empty-local safeguards so syncing on Android never wipes liked songs to `0`

## v1.1.0.28
- **Cross-Device Sync Parity**: Added multi-provider URI resolution (`jiosaavn:`, `yt:`, `ytmusic:`, `/api/`), stripped base-title cleanup, playlist deletion tombstones, and automatic background sync on app launch, foreground resume, and Library open
- **Spotify-Grade Audio Headroom**: Added `-4 dB` preamp headroom in `AudioEffects` when EQ or Bass Boost is active to prevent loud-track clipping distortion

## v1.1.0.27
- **Synced Artwork & Playlists**: Cloud sync now includes track artwork URLs and artists from `TrackArtworkStore` and skips uploading empty playlists
- **Styled `.ass` Subtitles**: Added styled `.ass` output format to the Transcribe audio-to-subtitles pipeline
- **Cleaner Video Player Gestures**: Single-tap toggles the timeline bar instead of double-tap ±10s seek

## v1.1.0.26
- **Instant Liked Songs & Unlikes**: Immediately refreshes `YourLibraryScreen` Liked Songs on unlike and cloud sync
- **Polished Cross-Device Sync Card**: Matches `Languages` and `Themes` smooth expand/collapse animation, toggles only on the arrow without touch-bar ripples, and removes stale Liked/Playlists counters from Settings
- **Search Footer Fix**: Adjusted `SearchHubScreen` spacing and bottom padding so the `CREATED BY SRIRAM S` footer clears the dock cleanly

## v1.1.0.23
- Cross-Device Library Sync: Link Liked Songs, Custom Playlists, and Recently Played tracks across Android, Web, and Windows PC with a single username
- Pure-Black Launcher Icon: Regenerated all 16 launcher and app icon assets with zero grey haze in the V-notch
- Accurate Version Reporting: Synced Settings version and CI release tags automatically

## v1.1.0.21
- Silky Zero-Touch-Mark Dock: Tuned the bottom Crystal Dock to glide smoothly like the Web player with zero tap flash or touch mark
- Frosted Local Video Player Bar: Updated the local video player dock with smooth fade/slide transitions, a circular Play/Pause pill ring, zero tap ripples, and all original player icons retained
- Pure-Black Crystal M Logo: Cleaned the V-notch and inner leg gaps of the MICA app icon to pure #000000 with zero grey haze

## v1.1.0.20
- Fluid Liquid Glass Dock & Creator Footer: Added fluid Liquid Glass dock spring physics and CREATED BY SRIRAM S footer across Search, Music, and Library

## v1.1.0.18
- **Like Playlists**: Tap the heart on any online playlist to save its songs and cover art straight to your Library
- **Smart Back Navigation**: Press Back to step through your open tabs, then press Back twice on the home screen to exit while keeping music playing

## v1.1.0.17
- **Trending Shortcut**: Tapping Trending Hits in Library jumps straight to the Trending music feed
- **Cleaner Tabs & Audio**: Removed extra clutter in Video Folders and Library, and hid WhatsApp voice notes and call recordings from your music list
- **Smoother Bottom Bar**: Upgraded dock animations and single-step Back gestures across every screen

## v1.1.0.16
- **Edge-to-Edge PiP**: Full YouTube videos and Shorts now fill the floating Picture-in-Picture window cleanly with no gray sidebars
- **Continuous Playback**: Videos and Shorts keep playing smoothly in PiP with fast ad-skipping and auto-next

## v1.1.0.15
- **1-Tap 60fps PiP**: Added a quick Picture-in-Picture button right in the browser toolbar
- **Cleaner Music Rows**: Song lists now show real album covers instead of artist portraits, with clean icons across Music tabs

## v1.1.0.14
- **Button-Free PiP**: Removed cluttering overlay buttons from Picture-in-Picture
- **Mood Tabs & Top 50**: Added Feel Good, Workout, Relax, Sleep, and Focus mood tabs, and expanded Top Hits and Trending to 50 songs

## v1.1.0.13
- **Smooth Long-Video PiP**: Long YouTube videos now play continuously in floating Picture-in-Picture without pausing when you go home
- **Restored Classic Look**: Brought back the classic Music Player controls and Rose Glow welcome tour

## v1.1.0.12
- **Instant First Video**: Removed the startup delay on the first YouTube video and smoothed out Picture-in-Picture playback
- **Fresh Player Design**: Updated the Music Player with breathing artwork and a frosted bottom bar

## v1.1.0.11
- **Clean Video PiP**: Simplified floating YouTube and Shorts playback with crisp -10s, Play/Pause, and +10s controls
- **Shorter Intro Tour**: Made the welcome slides faster and easier to read

## v1.1.0.10
- **Live Welcome Tour**: Redesigned the intro screens with animated visuals
- **Compact PiP Subtitles**: Movie subtitles automatically shrink to fit neatly inside floating Picture-in-Picture
- **Vertical Shorts PiP**: YouTube Shorts now floats cleanly in tall 9:16 view

## v1.1.0.9
- **Interactive Tour & Auto Settings**: Added live feature previews and turned on recommended playback settings by default
- **More Songs Everywhere**: Every Music tab now loads 25+ songs

## v1.1.0.8
- **Ad-Free Start**: YouTube videos begin playing right away without waiting for opening ads
- **Background YouTube**: Watch or listen in Picture-in-Picture and in the background

## v1.1.0.7
- **Auto-Skip Ads**: Ads between YouTube Shorts and full videos skip automatically
- **Cleaner Quick Picks**: Home Quick Picks focuses on real Tamil songs without long mixes

## v1.1.0.6
- **Short Song Links**: Share any song with a clean, short MICA link
- **Bigger Playlists**: Playlists load 100+ songs with duplicate songs removed automatically

## v1.1.0.5
- **Stability & Security**: Fixed crashes when opening large 60+ song shared playlists and tightened Cloud AI access protection

## v1.1.0.4
- **Auto-Play Next**: Downloaded songs, device music, Liked Songs, and Top 50 play the next song automatically
- **Reliable Sharing**: Shared playlist links open directly inside your Library even on slow connections

## v1.1.0.3
- **Ultra-Short Playlist Links**: Faster, shorter links for sharing playlists that open straight to the songs screen
- **Steadier Captions**: YouTube and Shorts captions stay visible reliably

## v1.1.0.2
- **Instant Captions**: YouTube captions appear right at 0:00
- **Better Shorts Fit**: YouTube Shorts fits your screen cleanly without cropping

## v1.1.0.1
- **Smart Fullscreen**: Improved portrait and landscape sizing for videos and Shorts
- **Large Playlist Sharing**: Share playlists with 60 to 500+ songs cleanly

## v1.1.0
- **Fresh Shorts Captions**: Each YouTube Short shows its own matching captions
- **Easy Link Importing**: Open or paste shared playlist links anywhere in MICA

## v1.0.9
- **Notch-Safe Shorts**: Buttons on YouTube Shorts never hide behind the camera notch or bottom bar
- **1-Swipe Exit**: Swipe back once to leave YouTube Shorts immediately

## v1.0.8
- **Long-Video Captions**: Fixed captions disappearing after 10 minutes on long YouTube videos
- **Direct Playlist Open**: Shared playlist links save and open straight into your Library

## v1.0.7
- **Instant Captions & Cleaner Links**: Faster YouTube captions and shorter playlist share links

## v1.0.6
- **Cleaner Home Feed**: Blocked sponsored ads on the YouTube Home feed and improved Shorts captions

## v1.0.5
- **Permanent Share Links**: Shared songs and playlists keep working links, with cleaner Settings text

## v1.0.4
- **Quality Picker & Dual Subtitles**: Choose YouTube quality in Settings and enjoy two subtitle languages at once

## v1.0.3
- **Direct Link Opening**: Paste a YouTube link into search to open it straight in MICA

## v1.0.2
- **Cleaner Captions**: Removed duplicate caption lines in portrait and landscape

## v1.0.1
- **Matched Caption Style**: YouTube captions automatically match your chosen subtitle style

## v1.0.0
- **YouTube Captions & Speed Boost**: Added manual, auto-generated, and translated YouTube captions with faster loading

## v0.9.21 – v0.9.29
- **Browser Captions & Dual Subtitles**: Added YouTube/Shorts captions, AI subtitle timing improvements, playlist cover fallbacks, and a What's New dialog in Settings

## v0.1.0
- **First Release**: Initial launch of MICA media player and Shield Browser
