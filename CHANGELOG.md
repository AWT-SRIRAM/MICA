# MICA Changelog

Simple, easy-to-read release notes for every MICA update.

## v1.2.0.1
- Online music now plays through the clean Media3 audio engine (zero EQ/compressor, attenuation-only `-14 LUFS` leveling, and gapless next-track preloading)
- Videos, local files, HLS streams, and live radio stay on LibVLC with automatic single-engine handoff
- Switching Audio Source keeps your pause state, and expired preloaded URLs retry once automatically after Wi-Fi/4G switches
- Added on-device YouTube Opus (`itag=251`) extraction with dubbed-track filtering
- Added Audio Source selector (`Auto`, `YT Opus`, `Saavn 320k`) and Auto Volume Leveling toggle in Settings
- Fixed duplicate songs, podcast/lyric-video leaks, and compilation covers in Search and Home feeds
- Aligned song thumbnails into uniform `1:1` squares without cropping dark covers, and fixed duplicate playing highlights
- Added extra bottom scroll space so Home sections clear the mini-player and dock bar
- Fixed Track Info showing wrong formats for song titles containing dots (like *O.M: Operation Mole*)
- Fully removed YouTube `IOS` client from LibVLC stream resolution to stop `HTTP 403` loops (*Mutta Kalakki*, *Muththa Mazhai*, and other tracks)
- Added *Top Tamil Hits* to the cover collage filter

## v1.1.0.82
- Fixed YouTube Music `HTTP 403` playback errors by preferring `ANDROID_VR` / `ANDROID` streams over `IOS`
- On retry, automatically skips the exact YouTube client (`c=IOS`) that failed instead of retrying the same blocked URL

## v1.1.0.81
- Updated the dock bar to the smooth `.58` rounded-rectangle style with the sliding glass lens strictly inside the dock (refraction enabled on Liquid Glass & Light themes only)
- Fixed Telugu and other-language songs leaking into Tamil auto-queues
- Removed dead/blocked fallback hosts that slowed down playback retries and made alternative hosts remotely configurable via `config.json`

## v1.1.0.80
- New OriginOS 7 liquid glass dock bar with live frosted blur behind the capsule and real optical lens refraction while sliding or holding
- Upgraded the player seek bar with smooth expand-on-drag liquid flow and glowing glass thumb
- Flushed cached song covers (`v8`) so old mismatched thumbnails clear automatically
- Includes stricter song/cover/audio matching and alternate-engine playback retry fixes

## v1.1.0.79
- Stricter song matching so titles, covers, and audio always belong to the same track (duration check ±5s / ±12s for lyric videos, blocks wrong remix/slowed/lofi versions)
- Smarter artist matching for YouTube Music label uploads (*Sony Music South*, *Think Music*, `- Topic`)
- Keyed artwork cache by track ID and cleared old broad-keyed covers (`v7`)
- Cancelled stale background loads when tapping songs rapidly

## v1.1.0.78
- Fixed songs getting stuck on *Playback Interrupted* (*Mutta Kalakki*, *Katchi Sera*, *Naan Un*, *Powerhouse*) by properly retrying the alternate engine
- Improved mobile 4G stream startup reliability with longer JioSaavn and YouTube Music timeouts
- Fixed the **MICA** Control Center tile to automatically resume your last song instead of only opening the app
- Cleared old cached *Beat The Heat Dance Hits* covers

## v1.1.0.77
- Enabled full Release/R8 optimization for noticeably smoother 120 Hz scrolling and animations
- Tabs now stay loaded in memory after first open for instant switching with no lag spikes
- Cleaner dock bar without the capsule box behind the active icon and zero drag lag
- Removed the "Playing from Playlist" caption from the player header
- Tightened artwork filters for *Dance Hits*, *Beat The Heat*, *Tamil On Repeat*, and 2026 compilation covers (without blocking real 2026 movie soundtracks)

## v1.1.0.76
- Smooth 120 Hz liquid dock bar with a full capsule pill that stretches and settles naturally when switching tabs
- Added fling-to-switch drag momentum across the bottom dock bar
- Added subtle icon pop, tilt, smooth color fade, and a tap pulse when re-tapping the active tab
- Fixed double vibration when tapping tabs and made tab switching feel faster with less stutter

## v1.1.0.75
- Rebuilt the 3 new home screen widgets to match the first widget so Play/Pause updates instantly with zero stuck icons
- Fixed missing covers on short-title tracks like *POP* and *Popopo*

## v1.1.0.74
- Fixed missing covers on *Trending Tamil Songs* and synced playlists
- Cleared old cached collage covers (*Social Media*, *Tamil Love Vibes*, *Feelings*, *Tamil On Repeat*)
- Stopped dropping remix and alternate song versions during playlist sync

## v1.1.0.73
- Fixed home screen widgets getting stuck on Pause or Play after toggling
- Loaded full online playlists beyond 100–125 songs
- Added disk caching and faster loading for playlist covers
- Blocked social media, *Feelings Pop Songs*, *Tamil Love Vibes*, and *Pop Remix* collage covers

## v1.1.0.72
- Removed the 150-song limit on online playlists
- Kept notification Like and Loop/Shuffle buttons showing reliably
- Fixed Play/Pause toggling and live updates on home screen widgets
- Faster playlist cover loading and better matching for remix/trending song versions
- Fixed pull-to-refresh so it clears old caches and reloads the current screen

## v1.1.0.71
- Fixed tapping the Now Playing widget opening a blank `CALLBACK` player
- Now Playing and Quick Play widgets now show live album covers
- Online playlists now fetch up to 150 songs

## v1.1.0.70
- Fixed build error in Music row cover lock (`v1.1.0.69` fixes included)

## v1.1.0.69
- Fixed widget pause/stop button and live track updates
- Fixed missing covers and artist names inside saved playlists and Liked Songs
- Fixed Liked Songs sync dropping tracks with missing IDs or metadata
- Blocked more Trending collage covers (*Romantic Hits*, *Blockbuster Hits*, *Blockbuster Pongal*, *World Music Day*) and cleared old cached covers
- Fixed stray `")` on titles like *Aeroplane")* and *Aaruyire")*
- Synced Like and Loop/Shuffle buttons into the active Media3 session

## v1.1.0.68
- Fixed stray `")` text on search titles (like *Aeroplane")*)
- Bound verified cover lock directly into Music rows so covers never revert
- Faster scrolling by cutting per-row regex and upgrade checks
- Synced Like and Loop/Shuffle buttons into the active Media3 session

## v1.1.0.67
- Fixed notification Like and Loop/Shuffle buttons by activating the playback session
- Fixed a crash when tapping the **MICA** Control Center tile from the background

## v1.1.0.66
- Fixed notification Like and Loop/Shuffle buttons
- Added a Play/Pause badge to the active tile on the Quick Picks widget
- Fixed verified song covers reverting back to playlist collages
- Blocked *romantic melody* and *violin/instrumental cover* thumbnails
- Fixed missing song versions when searching *Aeroplane*
- Smoother timeline updates and faster, smoother scrolling

## v1.1.0.65
- Fixed YouTube Music covers and movie posters not loading for movie songs
- Blocked 2026 festival and playlist collage covers (*2026 Tamil Hits*, *Beat The Heat*, *Namma Pongal*, *Tamil on Repeat*)
- Fixed songs skipping early near the end (e.g. stopping at 3:01 on a 3:13 track)
- Instant full intro screen (no static logo flash) with a slightly longer hold while files load
- Added remote settings updates so future artwork and tuning tweaks apply without a new APK

## v1.1.0.64
- Added 3 new home screen widgets (Now Playing, Quick Play, and Quick Picks)
- Added search suggestions under the Audio search bar
- Fixed missing versions when searching songs like *Aeroplane*
- Fixed Liked Songs sync dropping tracks from Web
- Fixed playback errors and the last-10-seconds loop
- Fixed notification seek bar drag and brought back Like and Loop/Shuffle buttons
- Fixed the **MICA** Control Center tile state getting reversed
- Removed the old `MSPLAYER` label from the player header

## v1.1.0.63
- Fixed deleted and renamed playlists coming back after sync

## v1.1.0.62
- Fixed renamed playlists showing up twice

## v1.1.0.61
- Smarter search with typo matching (e.g. "assa kooda" finds *Aasa Kooda*)
- Cleaner search results with real song covers and Auto-Queue

## v1.1.0.60
- Faster local video startup with less black screen delay on unlock

## v1.1.0.59
- Local videos now pause when you turn off the screen
- Music keeps playing normally with the screen off

## v1.1.0.58
- Smoother movie playback with better buffering
- Improved background playback reliability

## v1.1.0.57
- Fixed black screen when returning to video playback

## v1.1.0.56
- Better official movie and single song covers
- Added YouTube Music cover fallback

## v1.1.0.55
- Improved video resume after turning the screen back on

## v1.1.0.54
- Smarter official song cover matching
- Smoother dock bar with bounce at both ends
- Cleaner 3-dot menu animation and faster intro
- Fixed duplicate playlists after renaming
- Fixed local video thumbnails

## v1.1.0.53
- Auto-replaces playlist collage covers with official song art

## v1.1.0.52
- Redesigned GitHub page with the MICA logo
- Added automatic app link support

## v1.1.0.51
- Separate libraries for each sync username
- New rounded **MICA** Control Center tile
- Fixed missing songs that share the same movie cover
- Music bar language now filters recommendations and queue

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
