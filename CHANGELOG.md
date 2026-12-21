# MICA Changelog

Simple, easy-to-read release notes for every MICA update.

## v1.1.0.60
- **Faster Local Video Startup**: Lowered local `:file-caching` to `300ms` (keeping `2500ms` for online streams) and kept `SurfaceView` alive across normal screen-off/on wakes to eliminate the multi-second black screen delay

## v1.1.0.59
- **Pause Local Video on Screen-Off**: Immediately pauses and saves local video position on `ACTION_SCREEN_OFF` / `onStop()` before the surface tears down — stopping background lag, stutter, and buffering while keeping the **Music Player** playing uninterrupted
- **Clean Wake Recovery**: Skips the `Vout` hard-restart watchdog when a video is cleanly paused

## v1.1.0.58
- **Smoother Movie Playback**: Raised LibVLC cache buffers (`1500ms` local/live, `2500ms` video streams), enabled `--drop-late-frames` & `--skip-frames`, and added `--no-stats`
- **Background Wake Lock**: Added `PARTIAL_WAKE_LOCK` (`Mica::PlaybackWakeLock`) while playing so playback stays alive when the screen turns off

## v1.1.0.57
- **Permanent Screen-Off Video Fix**: Switched default video output to `SurfaceView` (with one-time migration for existing installs), recreated a fresh `VLCVideoLayout` + `Surface` on every wake, and added an 800ms `Vout` recovery watchdog

## v1.1.0.56
- **Categorized Compilation Cover Filters**: Added strict & title-guarded compilation regexes (decade/retro, anthologies, charts/seasonal, format collages)
- **YouTube Music Fallback & Cache v2**: Falls back to YouTube Music ATV square covers (`w544-h544`) when JioSaavn only has compilations, and bumped `TrackArtworkStore` to `v2`

## v1.1.0.55
- **TextureView Screen-On Fix**: Fixed `resumeVideoSurface()` looking up `surface_video` when `use_texture_view` was enabled, and waited on a one-shot `SurfaceTextureListener` before re-attaching LibVLC

## v1.1.0.54
- **Smart OST Cover Matching**: Matches movie name (`From "X"`), single title, and oldest release year so official movie/single covers win over compilation albums automatically
- **iOS 26 Motion Polish**: Faster zero-recomposition dock bar with 2-end rubber-band overscroll, smoked 3-dot menu bloom (no thin white flash), and instant spring intro
- **Screen-Off Video Fix**: Flushes `MediaCodec` keyframe and updates video surfaces on screen-on so video never stays black while audio plays
- **Playlist Rename Sync Fix**: Sends `deletedAt` tombstones when renaming or unliking playlists so the old name never comes back as a duplicate
- **Local Video Thumbnail Guard**: Keeps Spotify and audio cover caches strictly on audio items so local video thumbnails always use their real frame

## v1.1.0.53
- **Automatic Movie OST Covers**: Automatically replaces compilation-collage thumbnails (like *Tamil on Repeat*, *Kollywood Patriotic*, *Love Notes*, and *The Indie Isai*) with real official movie OST / single covers across feed rows, mini-player, full player, and lockscreen notification
- **Faster & Safer Artwork Lookup**: Capped background lookups to 3 at a time with negative caching, `title::artist` keys, and a rapid-skip race guard

## v1.1.0.52
- **Auto-Verified Share Links**: Added `android:autoVerify="true"` and `.well-known/assetlinks.json` for seamless App Links support
- **Redesigned GitHub Pages**: Minimal Liquid Glass landing page featuring the framed MICA logo and direct Web/APK links

## v1.1.0.51
- **Separate Libraries per Username**: Switching sync usernames now loads only that account's songs instead of merging the previous username's library into it
- **Redesigned MICA Tile**: New rounded squircle Play icon with live **Playing / Tap to play** subtitle in Control Center
- **Fixed Missing Tracks & Covers**: Penalized `Think Indie` label releases so movie OST covers (like *Aeroplane*) win cleanly, and stopped hiding distinct songs that share a movie cover
- **Language-Locked Playback**: Locked Auto-Queue, Recommend, and Personalized mixes to the language(s) selected on your music bar

## v1.1.0.50
- **Fresh Movie OST Covers**: Reset stale cached thumbnails (`online_music_cache_v5`), invalidated cached feeds with compilation covers, ranked duplicate tracks by official OST quality score, and matched canonical artwork across Home, Search, and YouTube Music
- **MICA Quick Settings Tile**: Renamed the Control Center cold-start tile label to **MICA**

## v1.1.0.49
- **1-Tap Control Center Cold Start**: Added the **MICA** Quick Settings tile to resume playback with one tap from Control Center even when the app is swiped out of Recents
- **Cleaner Covers & R8 Rules**: Filtered `on-repeat` compilation albums (fixes *Aeroplane*), kept the Quick Settings tile in ProGuard, and cleaned up crash report file names

## v1.1.0.48
- **Official Media3 MediaButtonReceiver**: Registered `androidx.media3.session.MediaButtonReceiver` and forwarded media button key events straight to `PlaybackService` for reliable cold-start playback resumption
- **Better Movie OST Covers**: Filtered out `patriotic`, `kollywood-`, `-songs-20`, and mood compilation albums so official covers win (fixes *Raavana Mavandaa* & *Aeroplane*)

## v1.1.0.47
- **No Auto-Skip on Weak Network**: Retries the current song on mid-stream drops and pauses cleanly instead of chain-skipping your queue
- **Better Movie OST Covers**: Official 500×500 movie soundtrack covers now replace compilation or wrong first-loaded thumbnails
- **Keep Media3 Session on Swipe**: Keeps the paused audio session anchored when swiping Mica out of Recents so Control Center resumes Mica instead of Spotify

## v1.1.0.46
- **Single Media3 Session**: Retired the duplicate legacy `MediaSessionCompat` and synced live LibVLC track metadata, artwork, position, and play state into `MicaMediaLibraryService` for reliable cold-start playback resumption

## v1.1.0.45
- **Framed App Icon**: Added the `#7DD3FC → #818CF8 → #F43F5E` intro gradient border ring around the launcher icon
- **Light Mode Dock Fix**: Fixed the bottom dock turning dark in Light mode (now crisp white with `#E2E8F0` border)
- **Media3 Cold-Start Fix**: Removed the legacy manifest `MediaButtonReceiver` so Media3 owns playback resumption

## v1.1.0.44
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
- Upgraded subtitle timing, line wrapping, and styled `.ass` output
- Deduplicated audio feed covers and trimmed black bars in the player

## v1.1.0.29
- Fixed a sync bug that could wipe Liked Songs to `0`

## v1.1.0.28
- Improved cross-device sync and added audio headroom to stop clipping

## v1.1.0.27
- Synced artwork with playlists, added `.ass` export, and simplified video taps

## v1.1.0.26
- Instant Liked Songs refresh and smoother Settings sync card

## v1.1.0.23
- Cross-device Library sync, pure-black app icon, and synced version display

## v1.1.0.21
- Smoother Crystal Dock glide and frosted local video player bar

## v1.1.0.20
- Added Liquid Glass dock spring motion and creator footer

## v1.1.0.18
- Like online playlists and step back cleanly through tabs

## v1.1.0.17
- Trending Hits shortcut in Library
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
