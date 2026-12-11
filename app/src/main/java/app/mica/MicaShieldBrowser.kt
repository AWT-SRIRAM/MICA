package app.mica

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.PictureInPictureAlt
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayInputStream
import java.net.URI

object MicaAdShield {
    private val blockedHosts = hashSetOf(
        "doubleclick.net", "googlesyndication.com", "googleadservices.com",
        "adservice.google.com", "admob.com", "popads.net", "popcash.net",
        "propellerads.com", "adcash.com", "exoclick.com", "adnxs.com",
        "criteo.com", "taboola.com", "outbrain.com", "juicyads.com",
        "trafficjunky.com", "scorecardresearch.com", "quantserve.com",
        "moatads.com", "rubiconproject.com", "pubmatic.com", "openx.net",
        "casalemedia.com", "adroll.com", "zemanta.com", "smartadserver.com",
        "revcontent.com", "mgid.com", "infolinks.com", "bidswitch.net",
        "amazon-adsystem.com", "applovin.com", "unityads.unity3d.com",
        "vungle.com", "ironsrc.com", "chartboost.com", "adcolony.com",
        "adblade.com", "adfox.ru", "adtechus.com", "advertising.com",
        "adversal.com", "adzerk.net", "affiliatetracking.com", "clicksor.com",
        "ero-advertising.com", "feedjit.com", "histats.com", "imrworldwide.com",
        "kontera.com", "media.net", "statcounter.com", "trafficshop.com",
        "yandexadexchange.net", "zergnet.com", "track.adform.net", "disqus.com",
        "ay267.com"
    )

    // Pattern to catch numbered ad redirect domains like ay123.com, ay456.com etc.
    private val adRedirectPattern = Regex("""^ay\d+\.com$""", RegexOption.IGNORE_CASE)

    fun preload(context: Context) {
        // Pre-warm ad-blocking HashSet
    }

    fun isAdHost(host: String?): Boolean {
        if (host.isNullOrBlank()) return false
        val clean = host.lowercase().trim()
        if (clean in blockedHosts) return true
        if (blockedHosts.any { bad -> clean.endsWith(".$bad") }) return true
        // Block numbered ad redirect domains like ay123.com, ay456.com
        if (adRedirectPattern.matches(clean)) return true
        // Block common ad redirect pattern hosts
        val parts = clean.split('.')
        if (parts.size >= 2) {
            val domain = parts[parts.size - 2]
            if (domain.matches(Regex("""^(redirect|click|track|pop|ads?)\d*$"""))) return true
        }
        return false
    }

    fun isAdRequest(url: String, host: String?): Boolean {
        if (isAdHost(host)) return true
        val lower = url.lowercase()
        return lower.contains("youtube.com/api/stats/ads") ||
            lower.contains("youtube.com/pagead/") ||
            lower.contains("youtube.com/ptracking") ||
            lower.contains("youtube.com/get_midroll_info") ||
            lower.contains("youtubei/v1/player/ad_break") ||
            (lower.contains("googlevideo.com/videoplayback") && (lower.contains("&oad=") || lower.contains("?oad=") || lower.contains("&adformat=") || lower.contains("?adformat="))) ||
            lower.contains("doubleclick.net") ||
            lower.contains("googlesyndication.com") ||
            lower.contains("googleadservices.com")
    }

    val COSMETIC_CSS = """
        iframe[id*='google_ads'], .adsbygoogle, [class*='ad-banner'], 
        [id*='ad-banner'], .ad-container, .ad-box,
        .banner-ad, .pop-ad, .popup-overlay, #disqus_thread,
        .modal-backdrop, [class*='telegram'], [class*='Telegram'],
        [class*='app-download'], [class*='download-app'],
        [class*='mobile-app'],
        ytm-promoted-sparkles-web-renderer, ytd-ad-slot-renderer,
        ytd-promoted-sparkles-web-renderer, ytm-companion-ad-renderer,
        ytm-ad-slot-renderer, ytm-in-feed-ad-layout-renderer,
        ytm-ad-inline-playback-meta-block, ytm-promoted-video-renderer,
        ytm-promoted-sparkles-text-search-renderer, ad-slot-renderer,
        ytd-in-feed-ad-layout-renderer, [data-ad-slot],
        ytm-rich-item-renderer:has(ytm-ad-slot-renderer),
        ytm-item-section-renderer:has(ytm-ad-slot-renderer),
        ytm-reel-video-renderer:has(ytm-ad-slot-renderer),
        ytm-reel-video-renderer:has([aria-label*="Sponsored" i]),
        reel-video-in-sequence-new:has(ad-slot-renderer),
        reel-video-in-sequence-new:has(ytm-ad-slot-renderer),
        reel-video-in-sequence-new:has([aria-label*="Sponsored" i]),
        .ytp-ad-module, .ytp-ad-overlay-container, #player-ads,
        ytm-mealbar-promo-renderer, ytd-banner-promo-renderer { 
            display: none !important; 
            visibility: hidden !important; 
            height: 0 !important; 
            width: 0 !important; 
            opacity: 0 !important;
            pointer-events: none !important;
        }
        html.mica-pip-mode,
        html.mica-pip-mode body {
            position: fixed !important;
            inset: 0 !important;
            top: 0 !important;
            left: 0 !important;
            right: 0 !important;
            bottom: 0 !important;
            width: 100% !important;
            height: 100% !important;
            min-width: 0 !important;
            min-height: 0 !important;
            max-width: 100% !important;
            max-height: 100% !important;
            margin: 0 !important;
            padding: 0 !important;
            background: #000 !important;
            background-color: #000 !important;
            overflow: hidden !important;
        }
        html.mica-pip-mode ytm-app,
        html.mica-pip-mode .page-container,
        html.mica-pip-mode ytm-watch,
        html.mica-pip-mode ytm-watch-flexy,
        html.mica-pip-mode .player-size,
        html.mica-pip-mode .player-container,
        html.mica-pip-mode #player,
        html.mica-pip-mode #player-container-id,
        html.mica-pip-mode ytm-player,
        html.mica-pip-mode #movie_player,
        html.mica-pip-mode .html5-video-player,
        html.mica-pip-mode .html5-video-container,
        html.mica-pip-mode :fullscreen,
        html.mica-pip-mode :-webkit-full-screen,
        html.mica-pip-mode.mica-pip-locked [data-mica-pip-anc="1"] {
            position: fixed !important;
            inset: 0 !important;
            top: 0 !important;
            left: 0 !important;
            right: 0 !important;
            bottom: 0 !important;
            transform: none !important;
            perspective: none !important;
            contain: none !important;
            filter: none !important;
            backdrop-filter: none !important;
            will-change: auto !important;
            margin: 0 !important;
            padding: 0 !important;
            border: 0 !important;
            width: 100% !important;
            height: 100% !important;
            min-width: 0 !important;
            min-height: 0 !important;
            max-width: 100% !important;
            max-height: 100% !important;
            overflow: hidden !important;
            background: #000 !important;
            background-color: #000 !important;
            box-shadow: none !important;
        }
        html.mica-pip-mode.mica-pip-locked body :not([data-mica-pip-anc="1"]):not([data-mica-pip-active="1"]) {
            display: none !important;
            visibility: hidden !important;
            opacity: 0 !important;
            width: 0 !important;
            height: 0 !important;
            pointer-events: none !important;
        }
        html.mica-pip-mode ytm-reel-player-header-renderer,
        html.mica-pip-mode reel-player-header-renderer,
        html.mica-pip-mode ytm-reel-channel-bar-renderer,
        html.mica-pip-mode yt-reel-channel-bar-view-model,
        html.mica-pip-mode yt-reel-metapanel-view-model,
        html.mica-pip-mode reel-action-bar-view-model,
        html.mica-pip-mode ytm-reel-metapanel-view-model,
        html.mica-pip-mode ytm-reel-player-overlay-renderer,
        html.mica-pip-mode reel-player-overlay-renderer,
        html.mica-pip-mode ytm-shorts-player-controls,
        html.mica-pip-mode ytm-subscribe-button-renderer,
        html.mica-pip-mode ytm-reel-multi-format-link-view-model,
        html.mica-pip-mode ytm-reel-sound-metadata-renderer,
        html.mica-pip-mode .reel-player-overlay-actions,
        html.mica-pip-mode .ytm-reel-player-overlay-renderer > :not(video),
        html.mica-pip-mode #actions,
        html.mica-pip-mode like-button-view-model,
        html.mica-pip-mode dislike-button-view-model,
        html.mica-pip-mode ytm-pivot-bar-renderer,
        html.mica-pip-mode ytm-mobile-topbar-renderer,
        html.mica-pip-mode ytm-header-bar-renderer,
        html.mica-pip-mode #masthead-container,
        html.mica-pip-mode #player-control-overlay,
        html.mica-pip-mode #player-control-container,
        html.mica-pip-mode ytm-custom-control,
        html.mica-pip-mode .player-controls-background-container,
        html.mica-pip-mode .player-controls-background,
        html.mica-pip-mode .ytm-player-controls-background,
        html.mica-pip-mode .player-controls-content,
        html.mica-pip-mode .player-controls-top,
        html.mica-pip-mode .player-controls-middle,
        html.mica-pip-mode .player-controls-bottom,
        html.mica-pip-mode .ytp-gradient-top,
        html.mica-pip-mode .ytp-gradient-bottom,
        html.mica-pip-mode .ytp-chrome-top,
        html.mica-pip-mode .ytp-chrome-bottom,
        html.mica-pip-mode .ytp-pause-overlay,
        html.mica-pip-mode .ytp-cued-thumbnail-overlay,
        html.mica-pip-mode .ytp-spinner,
        html.mica-pip-mode .ytp-bezel,
        html.mica-pip-mode .ytp-bezel-text-wrapper,
        html.mica-pip-mode .ytp-ce-element,
        html.mica-pip-mode .ytp-cards-teaser,
        html.mica-pip-mode .ytp-watermark,
        html.mica-pip-mode .ytp-caption-window-container,
        html.mica-pip-mode .caption-window,
        html.mica-pip-mode .ytm-closed-captioning-button,
        html.mica-pip-mode .ytp-autonav-toggle-button,
        html.mica-pip-mode .ytp-settings-button,
        html.mica-pip-mode .ytp-subtitles-button,
        html.mica-pip-mode .ytp-play-button,
        html.mica-pip-mode .ytp-next-button,
        html.mica-pip-mode .ytm-autonav-bar,
        html.mica-pip-mode ytm-watch-metadata,
        html.mica-pip-mode ytm-single-column-watch-next-results-renderer,
        html.mica-pip-mode ytm-engagement-panel-section-list-renderer,
        html.mica-pip-mode ytm-item-section-renderer,
        html.mica-pip-mode #below,
        html.mica-pip-mode #secondary,
        html.mica-pip-mode [aria-label*="Back" i],
        html.mica-pip-mode [aria-label*="Captions" i],
        html.mica-pip-mode [aria-label*="Autoplay" i],
        html.mica-pip-mode [aria-label*="Settings" i],
        html.mica-pip-mode [aria-label*="Next" i],
        html.mica-pip-mode ytm-shorts-player [aria-label*="Like" i],
        html.mica-pip-mode ytm-shorts-player [aria-label*="Dislike" i],
        html.mica-pip-mode ytm-shorts-player [aria-label*="Comment" i],
        html.mica-pip-mode ytm-shorts-player [aria-label*="Share" i],
        html.mica-pip-mode ytm-shorts-player [aria-label*="Remix" i] {
            display: none !important;
            visibility: hidden !important;
            opacity: 0 !important;
            pointer-events: none !important;
        }
        html.mica-pip-mode video[data-mica-pip-active="1"],
        html.mica-pip-mode #movie_player video.html5-main-video,
        html.mica-pip-mode ytm-player video.html5-main-video {
            position: fixed !important;
            inset: 0 !important;
            left: 0 !important;
            top: 0 !important;
            right: 0 !important;
            bottom: 0 !important;
            width: 100% !important;
            height: 100% !important;
            min-width: 100% !important;
            min-height: 100% !important;
            max-width: 100% !important;
            max-height: 100% !important;
            margin: 0 !important;
            padding: 0 !important;
            object-fit: contain !important;
            transform: none !important;
            background: #000 !important;
            background-color: #000 !important;
            opacity: 1 !important;
            visibility: visible !important;
            display: block !important;
            zoom: 1 !important;
            z-index: 2147483647 !important;
        }
        html.mica-pip-mode video[data-mica-pip-active="1"]::-webkit-media-controls,
        html.mica-pip-mode video[data-mica-pip-active="1"]::-webkit-media-controls-enclosure {
            display: none !important;
        }
        html.mica-pip-mode video:not([data-mica-pip-active="1"]) {
            opacity: 0 !important;
            pointer-events: none !important;
        }
        ytm-shorts-player video, #shorts-player video, ytm-reel-video-renderer video,
        reel-video-in-sequence-new video, #player-shorts-container video,
        ytm-shorts-lockup-view-model video, .reel-video-in-sequence-item video {
            object-fit: contain !important;
            inset: 0 !important;
            left: 0 !important;
            top: 0 !important;
            width: 100% !important;
            height: 100% !important;
            max-width: 100% !important;
            max-height: 100% !important;
            transform: none !important;
            background-color: #000 !important;
        }
    """.trimIndent()

    val EARLY_AD_PAYLOAD_STRIPPER = """
        (function() {
            function stripAdFields(obj) {
                if (!obj || typeof obj !== 'object') return obj;
                try {
                    delete obj.adPlacements;
                    delete obj.playerAds;
                    delete obj.adSlots;
                    delete obj.adBreakHeartbeatParams;
                    if (Array.isArray(obj.entries)) {
                        obj.entries = obj.entries.filter(function(e) {
                            if (!e || typeof e !== 'object') return true;
                            var s = JSON.stringify(e);
                            return s.indexOf('adClientParams') === -1 &&
                                s.indexOf('adSlotRenderer') === -1 &&
                                s.indexOf('"isAd":true') === -1;
                        });
                    }
                } catch (_) {}
                return obj;
            }
            if (!window._micaPlayerRespTrapped) {
                window._micaPlayerRespTrapped = true;
                var _cachedPlayerResp = stripAdFields(window.ytInitialPlayerResponse);
                try {
                    Object.defineProperty(window, 'ytInitialPlayerResponse', {
                        configurable: true,
                        enumerable: true,
                        get: function() { return _cachedPlayerResp; },
                        set: function(val) { _cachedPlayerResp = stripAdFields(val); }
                    });
                } catch (_) {}
            } else if (window.ytInitialPlayerResponse) {
                stripAdFields(window.ytInitialPlayerResponse);
            }
            if (!window._micaJsonParsePatched && typeof JSON !== 'undefined' && typeof JSON.parse === 'function') {
                window._micaJsonParsePatched = true;
                var origParse = JSON.parse;
                JSON.parse = function(text) {
                    var res = origParse.apply(this, arguments);
                    if (typeof text === 'string' && (text.indexOf('adPlacements') !== -1 || text.indexOf('playerAds') !== -1 || text.indexOf('adSlots') !== -1 || text.indexOf('adSlotRenderer') !== -1)) {
                        stripAdFields(res);
                    }
                    return res;
                };
            }
            if (!window._micaXhrPatched && typeof XMLHttpRequest !== 'undefined') {
                window._micaXhrPatched = true;
                var origOpen = XMLHttpRequest.prototype.open;
                XMLHttpRequest.prototype.open = function(method, url) {
                    this._micaUrl = (typeof url === 'string') ? url : '';
                    return origOpen.apply(this, arguments);
                };
                var respDesc = Object.getOwnPropertyDescriptor(XMLHttpRequest.prototype, 'responseText');
                if (respDesc && respDesc.get) {
                    Object.defineProperty(XMLHttpRequest.prototype, 'responseText', {
                        configurable: true,
                        get: function() {
                            var txt = respDesc.get.call(this);
                            var u = this._micaUrl || '';
                            if (txt && (u.indexOf('/youtubei/v1/player') !== -1 || u.indexOf('/youtubei/v1/reel/reel_watch_sequence') !== -1)) {
                                try {
                                    return JSON.stringify(stripAdFields(JSON.parse(txt)));
                                } catch (_) {}
                            }
                            return txt;
                        }
                    });
                }
            }
            if (window._micaEarlyFetchPatched || typeof window.fetch !== 'function') return;
            window._micaEarlyFetchPatched = true;
            var origFetch = window.fetch;
            window.fetch = function(input, init) {
                var url = (typeof input === 'string') ? input : (input && input.url ? input.url : '');
                var isTarget = url.indexOf('/youtubei/v1/player') !== -1 || url.indexOf('/youtubei/v1/reel/reel_watch_sequence') !== -1;
                if (!isTarget) return origFetch.apply(this, arguments);
                return origFetch.apply(this, arguments).then(function(resp) {
                    try {
                        var cloned = resp.clone();
                        return cloned.text().then(function(txt) {
                            try {
                                var data = JSON.parse(txt);
                                stripAdFields(data);
                                return new Response(JSON.stringify(data), {
                                    status: resp.status,
                                    statusText: resp.statusText,
                                    headers: resp.headers
                                });
                            } catch (_) {
                                return resp;
                            }
                        });
                    } catch (_) {
                        return resp;
                    }
                });
            };
        })();
    """.trimIndent()

    val DISABLE_PIP_STRIPPER_SCRIPT = """
        (function() {
            if (window._micaPipStripInit) return;
            window._micaPipStripInit = true;
            try {
                Object.defineProperty(HTMLVideoElement.prototype, 'disablePictureInPicture', {
                    configurable: true,
                    get: function() { return false; },
                    set: function() {}
                });
            } catch (_) {}
            function stripAll() {
                if (window._micaInPip) return;
                var vs = document.querySelectorAll('video[disablepictureinpicture], video[disablePictureInPicture]');
                for (var i = 0; i < vs.length; i++) {
                    vs[i].removeAttribute('disablepictureinpicture');
                    vs[i].removeAttribute('disablePictureInPicture');
                    try { vs[i].disablePictureInPicture = false; } catch (_) {}
                }
            }
            stripAll();
            try {
                var stripTimer = null;
                new MutationObserver(function() {
                    if (window._micaInPip || stripTimer) return;
                    stripTimer = setTimeout(function() {
                        stripTimer = null;
                        stripAll();
                    }, 500);
                }).observe(document.documentElement || document, {
                    childList: true,
                    subtree: true,
                    attributes: true,
                    attributeFilter: ['disablepictureinpicture', 'disablePictureInPicture']
                });
            } catch (_) {}
        })();
    """.trimIndent()

    val BACKGROUND_PLAY_SCRIPT = """
        (function() {
            if (window._micaBgPlayInit) return;
            window._micaBgPlayInit = true;
            try {
                Object.defineProperty(Document.prototype, 'hidden', { configurable: true, get: function() { return false; } });
                Object.defineProperty(Document.prototype, 'visibilityState', { configurable: true, get: function() { return 'visible'; } });
            } catch (_) {
                try {
                    Object.defineProperty(document, 'hidden', { configurable: true, get: function() { return false; } });
                    Object.defineProperty(document, 'visibilityState', { configurable: true, get: function() { return 'visible'; } });
                } catch (_) {}
            }
            function isPipOrTransition() {
                return !!(
                    window._micaInPip ||
                    document.documentElement.classList.contains('mica-pip-mode') ||
                    (window._micaPipTransitionUntil && Date.now() < window._micaPipTransitionUntil)
                );
            }
            function hasPlayingVideo() {
                var vs = document.querySelectorAll('video');
                for (var i = 0; i < vs.length; i++) {
                    if (!vs[i].paused && !vs[i].ended && vs[i].readyState >= 2) return true;
                }
                return false;
            }
            ['visibilitychange', 'webkitvisibilitychange', 'pagehide', 'freeze'].forEach(function(evt) {
                window.addEventListener(evt, function(e) { e.stopImmediatePropagation(); }, true);
                document.addEventListener(evt, function(e) { e.stopImmediatePropagation(); }, true);
            });
            ['blur', 'focusout'].forEach(function(evt) {
                window.addEventListener(evt, function(e) {
                    var ae = document.activeElement;
                    var isInput = ae && (ae.tagName === 'INPUT' || ae.tagName === 'TEXTAREA' || ae.isContentEditable);
                    if (!isInput && (isPipOrTransition() || hasPlayingVideo())) {
                        e.stopImmediatePropagation();
                    }
                }, true);
            });
            try {
                Document.prototype.hasFocus = function() { return true; };
            } catch (_) {}

            // Block unwanted programmatic pauses from YouTube/Chromium during PiP & PiP transitions
            try {
                var _origPause = HTMLMediaElement.prototype.pause;
                window._micaOrigPause = _origPause;
                HTMLMediaElement.prototype.pause = function() {
                    if (
                        this.tagName === 'VIDEO' &&
                        isPipOrTransition() &&
                        !window._micaAllowPause &&
                        !window._micaUserPaused &&
                        !this.ended &&
                        this.readyState >= 2 &&
                        (!window._micaActivePipVideo || this === window._micaActivePipVideo)
                    ) {
                        return;
                    }
                    return _origPause.apply(this, arguments);
                };
            } catch (_) {}

            try {
                if (navigator.mediaSession && typeof navigator.mediaSession.setActionHandler === 'function') {
                    var _origSetAction = navigator.mediaSession.setActionHandler.bind(navigator.mediaSession);
                    navigator.mediaSession.setActionHandler = function(action, handler) {
                        if (action === 'pause' && typeof handler === 'function') {
                            return _origSetAction(action, function() {
                                if (isPipOrTransition() && !window._micaUserPaused) return;
                                return handler.apply(this, arguments);
                            });
                        }
                        return _origSetAction(action, handler);
                    };
                }
            } catch (_) {}

            function forcePlaySafe(v) {
                if (!v || window._micaUserPaused) return;
                try {
                    var p = v.play();
                    if (p && typeof p.catch === 'function') {
                        p.catch(function() {});
                    }
                } catch (_) {}
            }

            function pinVideoInlineStyle(v) {
                if (!v) return;
                try {
                    if (v._micaSavedStyle === undefined) {
                        v._micaSavedStyle = v.getAttribute('style') || '';
                    }
                    v.style.setProperty('position', 'fixed', 'important');
                    v.style.setProperty('inset', '0', 'important');
                    v.style.setProperty('top', '0', 'important');
                    v.style.setProperty('left', '0', 'important');
                    v.style.setProperty('right', '0', 'important');
                    v.style.setProperty('bottom', '0', 'important');
                    v.style.setProperty('width', '100%', 'important');
                    v.style.setProperty('height', '100%', 'important');
                    v.style.setProperty('min-width', '100%', 'important');
                    v.style.setProperty('min-height', '100%', 'important');
                    v.style.setProperty('max-width', '100%', 'important');
                    v.style.setProperty('max-height', '100%', 'important');
                    v.style.setProperty('margin', '0', 'important');
                    v.style.setProperty('padding', '0', 'important');
                    v.style.setProperty('transform', 'none', 'important');
                    v.style.setProperty('object-fit', 'contain', 'important');
                    v.style.setProperty('background', '#000', 'important');
                    v.style.setProperty('opacity', '1', 'important');
                    v.style.setProperty('visibility', 'visible', 'important');
                    v.style.setProperty('display', 'block', 'important');
                    v.style.setProperty('z-index', '2147483647', 'important');
                } catch (_) {}
            }

            function restoreVideoInlineStyles() {
                try {
                    var vs = document.querySelectorAll('video');
                    for (var i = 0; i < vs.length; i++) {
                        var v = vs[i];
                        if (v._micaSavedStyle !== undefined) {
                            if (v._micaSavedStyle) v.setAttribute('style', v._micaSavedStyle);
                            else v.removeAttribute('style');
                            delete v._micaSavedStyle;
                        }
                        v.removeAttribute('data-mica-pip-active');
                    }
                    var ancs = document.querySelectorAll('[data-mica-pip-anc="1"]');
                    for (var j = 0; j < ancs.length; j++) {
                        ancs[j].removeAttribute('data-mica-pip-anc');
                    }
                } catch (_) {}
            }

            window._micaMarkActivePipVideo = function() {
                var all = document.querySelectorAll('video');
                var active = null;
                var isShorts = window.location.pathname.indexOf('/shorts') !== -1;
                for (var i = 0; i < all.length; i++) {
                    if (!all[i].paused && !all[i].ended && all[i].readyState >= 2) {
                        active = all[i];
                        break;
                    }
                }
                if (!active && isShorts) {
                    active = document.querySelector('ytm-reel-video-renderer[is-active] video, reel-video-in-sequence-new[is-active] video');
                }
                if (!active) {
                    active = document.querySelector('#movie_player video.html5-main-video, ytm-player video.html5-main-video, #shorts-player video, ytm-shorts-player video');
                }
                if (!active) {
                    var bestArea = -1;
                    for (var k = 0; k < all.length; k++) {
                        var v = all[k];
                        var r = v.getBoundingClientRect();
                        var area = Math.max(0, r.width) * Math.max(0, r.height);
                        if (area > bestArea || (!active && v.readyState >= 1)) {
                            bestArea = area;
                            active = v;
                        }
                    }
                }
                window._micaActivePipVideo = active;
                for (var j = 0; j < all.length; j++) {
                    if (all[j] === active) all[j].setAttribute('data-mica-pip-active', '1');
                    else all[j].removeAttribute('data-mica-pip-active');
                }
                var prevAnc = document.querySelectorAll('[data-mica-pip-anc="1"]');
                for (var a = 0; a < prevAnc.length; a++) {
                    prevAnc[a].removeAttribute('data-mica-pip-anc');
                }
                if (active) {
                    var el = active.parentElement;
                    while (el && el !== document.documentElement) {
                        el.setAttribute('data-mica-pip-anc', '1');
                        el = el.parentElement;
                    }
                }
                return active;
            };

            window._micaApplyPipLayout = function() {
                try {
                    var v = window._micaMarkActivePipVideo();
                    document.documentElement.classList.add('mica-pip-mode');
                    if (v) {
                        document.documentElement.classList.add('mica-pip-locked');
                        pinVideoInlineStyle(v);
                        if (window.location.pathname.indexOf('/shorts') !== -1) {
                            v.loop = true;
                        }
                        if (v.videoWidth > 0 && v.videoHeight > 0 && window.MicaSniffer && window.MicaSniffer.onVideoPlaybackState) {
                            var isShortsNow = window.location.pathname.indexOf('/shorts') !== -1;
                            var playingNow = (!v.paused && !v.ended) || (window._micaInPip && !window._micaUserPaused);
                            window.MicaSniffer.onVideoPlaybackState(playingNow, isShortsNow || v.videoHeight > v.videoWidth, v.videoWidth, v.videoHeight);
                        }
                    }
                    var vp = document.querySelector('meta[name="viewport"]');
                    if (vp) {
                        if (window._micaSavedViewport === undefined) {
                            window._micaSavedViewport = vp.getAttribute('content') || '';
                        }
                        vp.setAttribute('content', 'width=device-width, initial-scale=1.0, minimum-scale=1.0, maximum-scale=1.0, user-scalable=no');
                    }
                    try {
                        window.scrollTo(0, 0);
                        document.documentElement.scrollTop = 0;
                        document.documentElement.scrollLeft = 0;
                        if (document.body) {
                            document.body.scrollTop = 0;
                            document.body.scrollLeft = 0;
                        }
                    } catch (_) {}
                    return v;
                } catch (_) {
                    return null;
                }
            };

            function advanceNextFullVideoInPip() {
                var now = Date.now();
                if (window._micaLastEndedAdvanceAt && now - window._micaLastEndedAdvanceAt < 4000) return;
                window._micaLastEndedAdvanceAt = now;
                try {
                    var mp = document.getElementById('movie_player') || document.querySelector('ytm-player');
                    if (mp && typeof mp.nextVideo === 'function') {
                        mp.nextVideo();
                        return;
                    }
                    var nextBtn = document.querySelector('.ytp-next-button, button[aria-label*="Next video" i], a.ytp-next-button');
                    if (nextBtn) {
                        nextBtn.click();
                        return;
                    }
                    var nextLink = document.querySelector('ytm-compact-video-renderer a[href*="/watch"], ytm-video-with-context-renderer a[href*="/watch"], a[href*="/watch?v="]');
                    if (nextLink) {
                        nextLink.click();
                    }
                } catch (_) {}
            }

            function pipWatchdogTick() {
                if (!window._micaInPip) return;
                try {
                    var v = window._micaActivePipVideo;
                    if (!v || !v.isConnected) {
                        v = window._micaApplyPipLayout();
                    } else if (
                        v.style.width !== '100%' ||
                        v.style.height !== '100%' ||
                        (v.style.left !== '0px' && v.style.left !== '0') ||
                        (v.style.top !== '0px' && v.style.top !== '0')
                    ) {
                        pinVideoInlineStyle(v);
                    }
                    if (!v) return;
                    var isShorts = window.location.pathname.indexOf('/shorts') !== -1;
                    if (!isShorts) {
                        // O(1) ID lookup for mid-roll ads during full-video PiP (zero DOM tree scans)
                        var mp = document.getElementById('movie_player');
                        if (mp && (mp.classList.contains('ad-showing') || mp.classList.contains('ad-interrupting'))) {
                            v.muted = true;
                            if (isFinite(v.duration) && v.duration > 0.15 && v.currentTime < v.duration - 0.25) {
                                v.currentTime = v.duration;
                            }
                            var skipBtn = mp.querySelector('.ytp-ad-skip-button, .ytp-ad-skip-button-modern, .ytp-skip-ad-button');
                            if (skipBtn) { try { skipBtn.click(); } catch (_) {} }
                            return;
                        } else if (v.muted && !window._micaUserMuted && v.playbackRate > 4.0) {
                            v.playbackRate = 1.0;
                            v.muted = false;
                        }
                    }
                    if (isShorts) {
                        if (!v.loop) v.loop = true;
                        if (v.ended || (isFinite(v.duration) && v.duration > 0.5 && v.currentTime >= v.duration - 0.15 && v.paused)) {
                            v.currentTime = 0;
                            forcePlaySafe(v);
                            return;
                        }
                    } else if (v.ended) {
                        if (!window._micaVideoEndedAt) {
                            window._micaVideoEndedAt = Date.now();
                        } else if (Date.now() - window._micaVideoEndedAt >= 1200) {
                            window._micaVideoEndedAt = 0;
                            advanceNextFullVideoInPip();
                        }
                        return;
                    } else {
                        window._micaVideoEndedAt = 0;
                    }
                    if (v.paused && !v.ended && !window._micaUserPaused) {
                        if (!isShorts) {
                            // Only scan for "Continue watching?" dialog if video actually paused
                            var confirmBtns = document.querySelectorAll('ytm-confirm-dialog-renderer button, .yt-confirm-dialog-renderer button');
                            for (var c = 0; c < confirmBtns.length; c++) {
                                var txt = (confirmBtns[c].textContent || '').trim().toLowerCase();
                                if (txt === 'yes' || txt.indexOf('continue') !== -1) {
                                    try { confirmBtns[c].click(); } catch (_) {}
                                }
                            }
                        }
                        forcePlaySafe(v);
                    }
                } catch (_) {}
            }

            window._micaSetPipMode = function(enabled) {
                window._micaInPip = !!enabled;
                if (enabled) {
                    window._micaUserPaused = false;
                    window._micaPipTransitionUntil = Date.now() + 2500;
                    var v = window._micaApplyPipLayout();
                    if (v && v.paused && !v.ended) {
                        forcePlaySafe(v);
                    }
                    if (!window._micaPipWatchdogId) {
                        window._micaPipWatchdogId = setInterval(pipWatchdogTick, 1000);
                    }
                } else {
                    window._micaPipTransitionUntil = 0;
                    window._micaVideoEndedAt = 0;
                    if (window._micaPipWatchdogId) {
                        clearInterval(window._micaPipWatchdogId);
                        window._micaPipWatchdogId = null;
                    }
                    document.documentElement.classList.remove('mica-pip-mode');
                    document.documentElement.classList.remove('mica-pip-locked');
                    restoreVideoInlineStyles();
                    try {
                        var vp = document.querySelector('meta[name="viewport"]');
                        if (vp && window._micaSavedViewport !== undefined) {
                            if (window._micaSavedViewport) vp.setAttribute('content', window._micaSavedViewport);
                            delete window._micaSavedViewport;
                        }
                        window.dispatchEvent(new Event('resize'));
                    } catch (_) {}
                }
            };

            window._micaPipSeek = function(deltaSec) {
                var v = window._micaMarkActivePipVideo();
                if (!v || !isFinite(v.duration)) return;
                try { v.currentTime = Math.max(0, Math.min(v.duration || 1e9, (v.currentTime || 0) + deltaSec)); } catch (_) {}
            };
            window._micaPipTogglePlay = function() {
                var v = window._micaMarkActivePipVideo();
                if (!v) return;
                try {
                    if (v.paused) {
                        window._micaUserPaused = false;
                        forcePlaySafe(v);
                    } else {
                        window._micaUserPaused = true;
                        window._micaAllowPause = true;
                        try {
                            if (window._micaOrigPause) window._micaOrigPause.call(v);
                            else v.pause();
                        } finally {
                            window._micaAllowPause = false;
                        }
                    }
                } catch (_) {}
            };

            document.addEventListener('play', function(e) {
                var t = e.target;
                if (!t || t.tagName !== 'VIDEO') return;
                window._micaUserPaused = false;
                window._micaVideoEndedAt = 0;
                if (window._micaInPip) window._micaApplyPipLayout();
                else window._micaMarkActivePipVideo();
            }, true);

            ['loadeddata', 'canplay'].forEach(function(evt) {
                document.addEventListener(evt, function(e) {
                    var t = e.target;
                    if (!t || t.tagName !== 'VIDEO') return;
                    if (window._micaInPip && !window._micaUserPaused) {
                        window._micaApplyPipLayout();
                        if (t.paused) forcePlaySafe(t);
                    }
                }, true);
            });

            document.addEventListener('ended', function(e) {
                var t = e.target;
                if (!t || t.tagName !== 'VIDEO') return;
                if (!window._micaInPip || window._micaUserPaused) return;
                if (window.location.pathname.indexOf('/shorts') !== -1) {
                    try {
                        t.loop = true;
                        t.currentTime = 0;
                        forcePlaySafe(t);
                    } catch (_) {}
                } else {
                    window._micaVideoEndedAt = Date.now();
                }
            }, true);

            document.addEventListener('pause', function(e) {
                var t = e.target;
                if (!t || t.tagName !== 'VIDEO') return;
                if (!window._micaUserPaused && !window._micaAllowPause && isPipOrTransition()) {
                    [40, 180, 500].forEach(function(delayMs) {
                        setTimeout(function() {
                            try {
                                if (isPipOrTransition() && t.paused && !t.ended && !window._micaUserPaused) {
                                    forcePlaySafe(t);
                                }
                            } catch (_) {}
                        }, delayMs);
                    });
                }
            }, true);

            window.addEventListener('resize', function() {
                if (window._micaInPip) {
                    window._micaApplyPipLayout();
                }
            });
        })();
    """.trimIndent()

    val YOUTUBE_SKIP_SCRIPT = """
        (function() {
            if (window._micaYtSkipInit) return;
            window._micaYtSkipInit = true;
            function fireClick(el) {
                if (!el) return;
                try {
                    if (typeof PointerEvent === 'function') {
                        el.dispatchEvent(new PointerEvent('pointerdown', { bubbles: true, cancelable: true, view: window }));
                        el.dispatchEvent(new PointerEvent('pointerup', { bubbles: true, cancelable: true, view: window }));
                    }
                    ['mousedown', 'mouseup', 'click'].forEach(function(type) {
                        el.dispatchEvent(new MouseEvent(type, { bubbles: true, cancelable: true, view: window }));
                    });
                    el.click();
                } catch (e) { try { el.click(); } catch (_) {} }
            }
            function hideFeedAds() {
                var adNodes = document.querySelectorAll('ytm-ad-slot-renderer, ytm-in-feed-ad-layout-renderer, ytm-promoted-sparkles-web-renderer, ytm-promoted-video-renderer, ad-slot-renderer');
                for (var a = 0; a < adNodes.length; a++) {
                    var host = adNodes[a].closest('ytm-rich-item-renderer, ytm-item-section-renderer, ytm-video-with-context-renderer') || adNodes[a];
                    host.style.setProperty('display', 'none', 'important');
                }
                var badges = document.querySelectorAll('badge-shape-wiz__text, .ytm-badge-and-byline-renderer, [aria-label*="Sponsored" i]');
                for (var b = 0; b < badges.length; b++) {
                    var label = ((badges[b].textContent || '') + ' ' + (badges[b].getAttribute('aria-label') || '')).trim().toLowerCase();
                    if (label === 'sponsored' || label.indexOf('sponsored') === 0) {
                        var card = badges[b].closest('ytm-rich-item-renderer, ytm-item-section-renderer, ytm-video-with-context-renderer');
                        if (card) card.style.setProperty('display', 'none', 'important');
                    }
                }
            }
            function fitShortsVideo() {
                try {
                    if (window.location.pathname.indexOf('/shorts') === -1) return;
                    var vids = document.querySelectorAll('ytm-shorts-player video, #shorts-player video, ytm-reel-video-renderer video, reel-video-in-sequence-new video, #player-shorts-container video, .html5-video-container video, video');
                    for (var vi = 0; vi < vids.length; vi++) {
                        var v = vids[vi];
                        if (!v) continue;
                        v.style.setProperty('position', 'absolute', 'important');
                        v.style.setProperty('inset', '0', 'important');
                        v.style.setProperty('left', '0', 'important');
                        v.style.setProperty('top', '0', 'important');
                        v.style.setProperty('right', '0', 'important');
                        v.style.setProperty('bottom', '0', 'important');
                        v.style.setProperty('width', '100%', 'important');
                        v.style.setProperty('height', '100%', 'important');
                        v.style.setProperty('max-width', '100%', 'important');
                        v.style.setProperty('max-height', '100%', 'important');
                        v.style.setProperty('object-fit', 'contain', 'important');
                        v.style.setProperty('transform', 'none', 'important');
                        v.style.setProperty('background-color', '#000', 'important');
                    }
                } catch (_) {}
            }
            function skipShortsAd() {
                try {
                    if (window.location.pathname.indexOf('/shorts') === -1) return;
                    var activeReel = document.querySelector('reel-video-in-sequence-new[is-active], ytm-reel-video-renderer[is-active]') ||
                        document.querySelector('reel-video-in-sequence-new, ytm-reel-video-renderer');
                    if (!activeReel) return;
                    var hasAdNode = activeReel.querySelector('ytm-ad-slot-renderer, ad-slot-renderer, ytm-promoted-sparkles-web-renderer, .ytp-ad-player-overlay, [aria-label*="Sponsored" i]');
                    var hasAdClass = activeReel.classList.contains('ad-showing') || !!document.querySelector('#shorts-player.ad-showing, ytm-shorts-player.ad-showing, .html5-video-player.ad-showing');
                    if (!hasAdNode && !hasAdClass) return;
                    var rv = activeReel.querySelector('video') || document.querySelector('#shorts-player video, ytm-shorts-player video, video');
                    if (rv) {
                        rv.muted = true;
                        if (isFinite(rv.duration) && rv.duration > 0.1 && rv.currentTime < rv.duration - 0.1) {
                            rv.currentTime = rv.duration;
                        } else {
                            rv.playbackRate = 16.0;
                        }
                    }
                    activeReel.style.setProperty('display', 'none', 'important');
                    var nextBtn = document.querySelector('#navigation-button-down button, button[aria-label*="Next" i]');
                    if (nextBtn) {
                        fireClick(nextBtn);
                    } else if (typeof window.scrollBy === 'function') {
                        window.scrollBy(0, window.innerHeight || 800);
                    }
                } catch (_) {}
            }
            function skipAd() {
                if (window._micaInPip || document.documentElement.classList.contains('mica-pip-mode')) {
                    return;
                }
                if (window.ytInitialPlayerResponse) {
                    try {
                        delete window.ytInitialPlayerResponse.adPlacements;
                        delete window.ytInitialPlayerResponse.playerAds;
                        delete window.ytInitialPlayerResponse.adSlots;
                    } catch (_) {}
                }
                fitShortsVideo();
                skipShortsAd();
                hideFeedAds();
                var skipSelectors = '.ytp-ad-skip-button, .ytp-ad-skip-button-modern, .ytp-skip-ad-button, ytm-skip-ad-button, .ytp-ad-skip-button-slot button, [id^="skip-button"] button, button[aria-label*="Skip" i]';
                var btns = document.querySelectorAll(skipSelectors);
                for (var i = 0; i < btns.length; i++) { fireClick(btns[i]); }
                var playerBtns = document.querySelectorAll('#movie_player button, .html5-video-player button, ytm-player button, [role="button"]');
                for (var k = 0; k < playerBtns.length; k++) {
                    var b = playerBtns[k];
                    var txt = ((b.innerText || b.textContent || '') + ' ' + (b.getAttribute('aria-label') || '')).trim().toLowerCase();
                    if (txt.indexOf('skip ad') !== -1 || txt === 'skip') { fireClick(b); }
                }
                var overlayClose = document.querySelector('.ytp-ad-overlay-close-button');
                if (overlayClose) { fireClick(overlayClose); }
                function wakeNativeCaptionsIfNeeded() {
                    try {
                        var curPath = window.location.href;
                        var ps = document.querySelectorAll('#movie_player, ytm-player, #shorts-player, ytm-shorts-player');
                        for (var pi = 0; pi < ps.length; pi++) {
                            var p = ps[pi];
                            if (!p) continue;
                            var ccBtn = p.querySelector('.ytp-subtitles-button, button[aria-label*="Captions" i], button[aria-label*="Subtitles" i]');
                            if (ccBtn && ccBtn.getAttribute('aria-pressed') === 'false') continue;
                            if (p.loadModule) {
                                p.loadModule('captions');
                            }
                        }
                        window._micaLastCaptionWakeHref = curPath;
                    } catch (_) {}
                }
                var video = document.querySelector('#movie_player video, .html5-main-video') || document.querySelector('video');
                try {
                    if (window.MicaSniffer && window.MicaSniffer.onVideoPlaybackState) {
                        var isPlayingNow = !!(video && !video.paused && !video.ended && video.readyState >= 2);
                        var isShortsPath = window.location.pathname.indexOf('/shorts') !== -1;
                        var vW = (video && video.videoWidth) ? video.videoWidth : 0;
                        var vH = (video && video.videoHeight) ? video.videoHeight : 0;
                        var isPortraitNow = isShortsPath || (vH > vW);
                        if (isPlayingNow !== window._micaLastPlayingState || isPortraitNow !== window._micaLastPortraitState || vW !== window._micaLastVideoW || vH !== window._micaLastVideoH) {
                            window._micaLastPlayingState = isPlayingNow;
                            window._micaLastPortraitState = isPortraitNow;
                            window._micaLastVideoW = vW;
                            window._micaLastVideoH = vH;
                            window.MicaSniffer.onVideoPlaybackState(isPlayingNow, isPortraitNow, vW, vH);
                        }
                    }
                } catch (_) {}
                var adContainer = document.querySelector('.html5-video-player.ad-showing, .html5-video-player.ad-interrupting, .ad-showing, .ytp-ad-player-overlay, ytm-ad-player-overlay-renderer');
                if (video && adContainer) {
                    window._micaWasAdShowing = true;
                    video.muted = true;
                    if (isFinite(video.duration) && video.duration > 0.15) {
                        if (!video.seeking && video.currentTime < video.duration - 0.25) {
                            video.currentTime = video.duration;
                        }
                    } else {
                        video.playbackRate = 16.0;
                    }
                } else {
                    if (video && video.playbackRate > 4.0) {
                        video.playbackRate = 1.0;
                        video.muted = false;
                    }
                    if (window._micaWasAdShowing) {
                        window._micaWasAdShowing = false;
                        wakeNativeCaptionsIfNeeded();
                    } else if (video && !video.paused && window._micaLastCaptionWakeHref !== window.location.href) {
                        wakeNativeCaptionsIfNeeded();
                    }
                }
            }
            skipAd();
            ['loadedmetadata', 'durationchange', 'play', 'playing'].forEach(function(evt) {
                document.addEventListener(evt, skipAd, true);
            });
            setInterval(skipAd, 120);
        })();
    """.trimIndent()
}

data class DetectedStream(
    val url: String,
    val title: String,
    val mimeType: String = "video/mp4",
)

private class BackgroundPlayWebView(
    context: Context,
    private val allowBackground: () -> Boolean,
    private val onPipSizeChanged: (WebView) -> Unit = {},
) : WebView(context) {
    override fun onWindowVisibilityChanged(visibility: Int) {
        if (allowBackground() && visibility != android.view.View.VISIBLE) {
            super.onWindowVisibilityChanged(android.view.View.VISIBLE)
        } else {
            super.onWindowVisibilityChanged(visibility)
        }
    }

    override fun dispatchWindowVisibilityChanged(visibility: Int) {
        if (allowBackground() && visibility != android.view.View.VISIBLE) {
            super.dispatchWindowVisibilityChanged(android.view.View.VISIBLE)
        } else {
            super.dispatchWindowVisibilityChanged(visibility)
        }
    }

    override fun onVisibilityChanged(changedView: android.view.View, visibility: Int) {
        if (allowBackground() && visibility != android.view.View.VISIBLE) {
            super.onVisibilityChanged(changedView, android.view.View.VISIBLE)
        } else {
            super.onVisibilityChanged(changedView, visibility)
        }
    }

    override fun onWindowFocusChanged(hasWindowFocus: Boolean) {
        if (allowBackground() && !hasWindowFocus) {
            super.onWindowFocusChanged(true)
        } else {
            super.onWindowFocusChanged(hasWindowFocus)
        }
    }

    override fun onPause() {
        if (!allowBackground()) {
            super.onPause()
        }
    }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        super.onSizeChanged(w, h, ow, oh)
        if (w > 0 && h > 0 && (w != ow || h != oh)) {
            onPipSizeChanged(this)
        }
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun MicaShieldBrowserScreen(
    initialUrl: String,
    title: String,
    isInPip: Boolean = false,
    onVideoPlaybackStateChanged: (playing: Boolean, isPortrait: Boolean, videoWidth: Int, videoHeight: Int) -> Unit = { _, _, _, _ -> },
    onVideoSourceRectChanged: (android.graphics.Rect) -> Unit = {},
    onRegisterPipControl: ((String) -> Unit) -> Unit = {},
    onRegisterPipPrepare: (() -> Unit) -> Unit = {},
    onRegisterPipTransition: (() -> Unit) -> Unit = {},
    onRegisterPipModeChanged: ((Boolean) -> Unit) -> Unit = {},
    onRequestEnterPip: () -> Unit = {},
    onBack: () -> Unit,
    onPlayInMica: (MediaItem) -> Unit,
) {
    var webViewRef by remember { mutableStateOf<WebView?>(null) }
    val latestIsInPip by androidx.compose.runtime.rememberUpdatedState(isInPip)
    val inPipRef = remember { java.util.concurrent.atomic.AtomicBoolean(isInPip) }
    var currentUrl by remember { mutableStateOf(initialUrl) }
    var pageTitle by remember { mutableStateOf(title) }
    var blockedCount by remember { mutableIntStateOf(0) }
    var loadingProgress by remember { mutableIntStateOf(0) }
    var isLoading by remember { mutableStateOf(true) }
    var detectedStream by remember { mutableStateOf<DetectedStream?>(null) }
    var detectedSubtitleUrl by remember { mutableStateOf<String?>(null) }
    var canGoBack by remember { mutableStateOf(false) }

    val scope = rememberCoroutineScope()
    var isResolvingStream by remember { mutableStateOf(false) }
    var lastResolvedUrl by remember { mutableStateOf("") }
    var autoLaunchedStreamUrl by remember { mutableStateOf("") }
    var hasForceRefreshedFirstYtVideo by remember { mutableStateOf(false) }
    var isFirstVideoRefreshing by remember { mutableStateOf(false) }
    var pendingPipAfterFullscreen by remember { mutableStateOf(false) }
    var autoEnteredFullscreenForPip by remember { mutableStateOf(false) }
    var wasInPip by remember { mutableStateOf(false) }

    fun maybeForceRefreshFirstYtWatch(url: String?, view: WebView?) {
        val u = url ?: return
        if (hasForceRefreshedFirstYtVideo) return
        val isYtWatch = (u.contains("youtube.com/watch", ignoreCase = true) || u.contains("m.youtube.com/watch", ignoreCase = true)) &&
            u.contains("v=", ignoreCase = true)
        if (!isYtWatch) return
        hasForceRefreshedFirstYtVideo = true
        isFirstVideoRefreshing = true
        view?.post { view.reload() }
    }
    var fullscreenView by remember { mutableStateOf<android.view.View?>(null) }
    var fullscreenCallback by remember { mutableStateOf<WebChromeClient.CustomViewCallback?>(null) }
    val browserContext = androidx.compose.ui.platform.LocalContext.current
    val ytQuality = remember { Store.prefs(browserContext).getString("yt_preferred_quality", "auto") ?: "auto" }
    var lastActiveVideoIsPortrait by remember { mutableStateOf(false) }
    fun buildYtQualityJs(q: String): String {
        val safeQ = if (q == "auto") "auto" else q
        return "(function(){try{var q='$safeQ';" +
            "if(q==='auto'){localStorage.removeItem('yt-player-quality');}" +
            "else{localStorage.setItem('yt-player-quality',JSON.stringify({data:q,expiration:Date.now()+2592000000,creation:Date.now()}));}" +
            "var ps=document.querySelectorAll('#movie_player,ytm-player,#shorts-player,ytm-shorts-player');" +
            "for(var i=0;i<ps.length;i++){var p=ps[i];" +
            "if(q!=='auto'&&p.setPlaybackQualityRange){p.setPlaybackQualityRange(q,q);}" +
            "if(q!=='auto'&&p.setPlaybackQuality){p.setPlaybackQuality(q);}}" +
            "}catch(_){}})();"
    }
    val browserActivity = browserContext as? android.app.Activity
    val fullscreenHost = remember {
        android.widget.FrameLayout(browserContext).apply {
            setBackgroundColor(android.graphics.Color.BLACK)
            visibility = android.view.View.GONE
        }
    }

    fun exitFullscreen() {
        fullscreenHost.removeAllViews()
        fullscreenHost.visibility = android.view.View.GONE
        fullscreenCallback?.onCustomViewHidden()
        fullscreenCallback = null
        fullscreenView = null
        if (!isInPip) {
            browserActivity?.let { act ->
                act.requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                androidx.core.view.WindowCompat.getInsetsController(act.window, act.window.decorView)
                    .show(androidx.core.view.WindowInsetsCompat.Type.systemBars())
            }
        }
    }

    fun autoLaunchInMica(stream: DetectedStream) {
        if (stream.url.isBlank() || stream.url == autoLaunchedStreamUrl) return
        autoLaunchedStreamUrl = stream.url
        // Immediately pause and mute all HTML5 audio/video inside WebView to prevent dual audio!
        webViewRef?.evaluateJavascript(
            "window._micaAllowPause=true;document.querySelectorAll('video, audio').forEach(function(el) { el.pause(); el.muted = true; });window._micaAllowPause=false;",
            null
        )
        val cleanTitle = (stream.title.ifBlank { pageTitle })
            .replace(Regex("""(?i)\s*[-|]\s*reaper.*"""), "")
            .replace(Regex("""(?i)^watch\s+"""), "")
            .trim()
        val mediaItem = MediaItem(
            uri = stream.url,
            title = cleanTitle.ifBlank { "Playing Stream" },
            audio = false,
            folder = "Stream Sniffer",
            subtitleUri = detectedSubtitleUrl
        )
        onPlayInMica(mediaItem)
    }

    fun isYouTubeWatchUrl(u: String?): Boolean {
        if (u.isNullOrBlank()) return false
        val clean = u.lowercase()
        return (clean.contains("youtube.com/watch") || clean.contains("youtu.be/") || clean.contains("youtube.com/shorts/")) &&
            !clean.contains("accounts.google.com")
    }

    fun playInMicaDirect(rawUrl: String, customTitle: String? = null) {
        if (rawUrl.isBlank() || rawUrl == lastResolvedUrl || isResolvingStream) return
        isResolvingStream = true
        lastResolvedUrl = rawUrl
        // Immediately pause and mute all HTML5 audio/video inside WebView to prevent dual audio!
        webViewRef?.evaluateJavascript(
            "window._micaAllowPause=true;document.querySelectorAll('video, audio').forEach(function(el) { el.pause(); el.muted = true; });window._micaAllowPause=false;",
            null
        )
        scope.launch {
            val resolved = withContext(Dispatchers.IO) {
                StreamResolver.resolve(rawUrl)
            }
            isResolvingStream = false
            if (resolved.streamUrl.isNotBlank()) {
                val cleanTitle = (customTitle?.takeIf { it.isNotBlank() } ?: resolved.title)
                    .replace(Regex("""(?i)\s*[-|]\s*reaper.*"""), "")
                    .replace(Regex("""(?i)^watch\s+"""), "")
                    .trim()
                val mediaItem = MediaItem(
                    uri = resolved.streamUrl,
                    title = cleanTitle.ifBlank { "Playing Stream" },
                    audio = false,
                    folder = "Stream Sniffer",
                    subtitleUri = resolved.subtitleUrl ?: detectedSubtitleUrl,
                    streamUserAgent = resolved.userAgent
                )
                onPlayInMica(mediaItem)
            }
        }
    }

    DisposableEffect(Unit) {
        webViewRef?.onResume()
        onDispose { }
    }

    val isYouTube = currentUrl.contains("youtube.com", ignoreCase = true) || currentUrl.contains("youtu.be", ignoreCase = true)
    val isShorts = currentUrl.contains("/shorts", ignoreCase = true)

    var lastNonShortsUrl by remember {
        mutableStateOf(if (initialUrl.contains("/shorts", ignoreCase = true)) "" else initialUrl)
    }

    fun exitShortsInOneStep() {
        val wv = webViewRef ?: run { onBack(); return }
        val list = wv.copyBackForwardList()
        val currIdx = list.currentIndex
        var stepBack = -1
        while (currIdx + stepBack >= 0) {
            val itemUrl = list.getItemAtIndex(currIdx + stepBack).url.orEmpty()
            val host = runCatching { Uri.parse(itemUrl).host }.getOrNull()
            if (itemUrl.contains("/shorts", ignoreCase = true) || MicaAdShield.isAdHost(host) || itemUrl == currentUrl) {
                stepBack--
            } else {
                break
            }
        }
        when {
            currIdx + stepBack >= 0 -> wv.goBackOrForward(stepBack)
            lastNonShortsUrl.isNotBlank() -> wv.loadUrl(lastNonShortsUrl)
            initialUrl.isNotBlank() && !initialUrl.contains("/shorts", ignoreCase = true) -> wv.loadUrl(initialUrl)
            else -> onBack()
        }
    }

    fun navigateBackSafely() {
        val wv = webViewRef ?: run { onBack(); return }
        if (!wv.canGoBack()) {
            // If we're on the initial URL, exit; otherwise go back to the initial URL
            if (currentUrl == initialUrl || currentUrl.isBlank()) {
                onBack()
            } else {
                wv.loadUrl(initialUrl)
            }
            return
        }
        val list = wv.copyBackForwardList()
        val currIdx = list.currentIndex
        if (currIdx <= 0) {
            if (currentUrl == initialUrl || currentUrl.isBlank()) {
                onBack()
            } else {
                wv.loadUrl(initialUrl)
            }
            return
        }
        var stepBack = -1
        while (currIdx + stepBack >= 0) {
            val item = list.getItemAtIndex(currIdx + stepBack)
            val host = Uri.parse(item.url).host
            if (MicaAdShield.isAdHost(host) || item.url == currentUrl) {
                stepBack--
            } else {
                break
            }
        }
        if (currIdx + stepBack >= 0) {
            wv.goBackOrForward(stepBack)
        } else {
            // All history entries were ad redirects; reload the initial URL instead of exiting
            wv.loadUrl(initialUrl)
        }
    }

    BackHandler {
        when {
            fullscreenView != null -> exitFullscreen()
            isShorts -> exitShortsInOneStep()
            else -> navigateBackSafely()
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            if (fullscreenView != null) exitFullscreen()
            webViewRef?.destroy()
        }
    }

    androidx.compose.runtime.LaunchedEffect(currentUrl) {
        if (currentUrl.isNotBlank() && !isShorts) {
            val host = runCatching { Uri.parse(currentUrl).host }.getOrNull()
            if (!MicaAdShield.isAdHost(host)) {
                lastNonShortsUrl = currentUrl
            }
        }
    }

    androidx.compose.runtime.LaunchedEffect(isFirstVideoRefreshing) {
        if (isFirstVideoRefreshing) {
            kotlinx.coroutines.delay(1800)
            isFirstVideoRefreshing = false
        }
    }

    fun applyNativePipState(inPipNow: Boolean) {
        inPipRef.set(inPipNow)
        val wv = webViewRef
        if (inPipNow) {
            wasInPip = true
            browserActivity?.requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            wv?.settings?.useWideViewPort = false
            wv?.scrollTo(0, 0)
            wv?.onResume()
            wv?.resumeTimers()
        } else if (wasInPip) {
            wasInPip = false
            wv?.settings?.useWideViewPort = true
            if (autoEnteredFullscreenForPip) {
                autoEnteredFullscreenForPip = false
                if (fullscreenView != null) exitFullscreen()
            }
        }
        wv?.evaluateJavascript(
            "(function(){if(window._micaSetPipMode){window._micaSetPipMode($inPipNow);}else{window._micaInPip=$inPipNow;document.documentElement.classList.toggle('mica-pip-mode', $inPipNow);}})();",
            null,
        )
        if (inPipNow) {
            wv?.postDelayed({
                if (inPipRef.get() || latestIsInPip) {
                    wv.scrollTo(0, 0)
                    wv.evaluateJavascript(
                        "(function(){if(window._micaApplyPipLayout){window._micaApplyPipLayout();}})();",
                        null,
                    )
                }
            }, 180L)
        }
    }

    fun armPipTransitionGuard() {
        val wv = webViewRef ?: return
        wv.onResume()
        wv.resumeTimers()
        wv.evaluateJavascript(
            "(function(){window._micaUserPaused=false;window._micaPipTransitionUntil=Date.now()+4000;if(window._micaMarkActivePipVideo){window._micaMarkActivePipVideo();}})();",
            null,
        )
    }

    fun triggerBraveStylePip() {
        browserActivity?.requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        armPipTransitionGuard()
        onRequestEnterPip()
    }

    androidx.compose.runtime.LaunchedEffect(isInPip, currentUrl) {
        applyNativePipState(isInPip)
    }

    androidx.compose.runtime.LaunchedEffect(webViewRef) {
        onRegisterPipControl { action ->
            val js = when (action) {
                "rewind" -> "window._micaPipSeek && window._micaPipSeek(-10);"
                "forward" -> "window._micaPipSeek && window._micaPipSeek(10);"
                "play_pause" -> "window._micaPipTogglePlay && window._micaPipTogglePlay();"
                else -> null
            }
            if (js != null) webViewRef?.evaluateJavascript(js, null)
        }
        onRegisterPipPrepare { triggerBraveStylePip() }
        onRegisterPipTransition { armPipTransitionGuard() }
        onRegisterPipModeChanged { inPipNow -> applyNativePipState(inPipNow) }
    }

    androidx.compose.runtime.LaunchedEffect(isShorts, fullscreenView, isInPip) {
        if (isInPip) return@LaunchedEffect
        browserActivity?.let { act ->
            val controller = androidx.core.view.WindowCompat.getInsetsController(act.window, act.window.decorView)
            if (fullscreenView == null) {
                act.requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                controller.show(androidx.core.view.WindowInsetsCompat.Type.systemBars())
                if (isShorts) {
                    controller.isAppearanceLightStatusBars = false
                    controller.isAppearanceLightNavigationBars = false
                }
            }
        }
    }

    DisposableEffect(Unit) {
        webViewRef?.onResume()
        onDispose {
            browserActivity?.let { act ->
                androidx.core.view.WindowCompat.getInsetsController(act.window, act.window.decorView)
                    .show(androidx.core.view.WindowInsetsCompat.Type.systemBars())
            }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(if (isShorts || isInPip || fullscreenView != null) Color.Black else Color(0xFF0A0E1A))
            .then(
                if (fullscreenView != null || isInPip) Modifier
                else Modifier.statusBarsPadding().navigationBarsPadding()
            )
    ) {
        Column(Modifier.fillMaxSize()) {
            // Linear Top Bar: Back | URL | Refresh | X (hidden on YouTube Shorts and PiP for full screen)
            if (!isShorts && !isInPip && fullscreenView == null) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp)
                        .background(Color(0xFF111827))
                        .padding(horizontal = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                IconButton(onClick = { navigateBackSafely() }) {
                    Icon(Icons.Rounded.ArrowBack, "Back", tint = Color.White, modifier = Modifier.size(20.dp))
                }

                // Single-line editable URL & Search bar
                var isEditingAddress by remember { mutableStateOf(false) }
                var addressInput by remember(currentUrl) { mutableStateOf(currentUrl) }
                val focusManager = androidx.compose.ui.platform.LocalFocusManager.current
                fun submitAddress(raw: String) {
                    val q = raw.trim()
                    if (q.isBlank()) {
                        isEditingAddress = false
                        return
                    }
                    val target = when {
                        q.startsWith("http://", true) || q.startsWith("https://", true) -> q
                        q.contains('.') && !q.contains(' ') -> "https://$q"
                        else -> "https://www.google.com/search?q=" + java.net.URLEncoder.encode(q, "UTF-8")
                    }
                    isEditingAddress = false
                    focusManager.clearFocus()
                    webViewRef?.loadUrl(target)
                }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(100.dp))
                        .background(Color(0xFF1F2937))
                        .clickable {
                            addressInput = currentUrl
                            isEditingAddress = true
                        }
                        .padding(horizontal = 14.dp, vertical = 8.dp)
                ) {
                    if (isEditingAddress) {
                        androidx.compose.foundation.text.BasicTextField(
                            value = addressInput,
                            onValueChange = { addressInput = it },
                            singleLine = true,
                            textStyle = androidx.compose.ui.text.TextStyle(color = Color.White, fontSize = 13.sp),
                            cursorBrush = androidx.compose.ui.graphics.SolidColor(Color(0xFF38BDF8)),
                            keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(imeAction = androidx.compose.ui.text.input.ImeAction.Go),
                            keyboardActions = androidx.compose.foundation.text.KeyboardActions(onGo = { submitAddress(addressInput) }),
                            modifier = Modifier.fillMaxWidth()
                        )
                    } else {
                        Text(
                            currentUrl.removePrefix("https://").removePrefix("http://").ifBlank { "Search or type URL" },
                            color = Color.White.copy(alpha = 0.88f),
                            fontSize = 12.5.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                val isYtToolbarPage = currentUrl.contains("youtube.com", ignoreCase = true) ||
                    currentUrl.contains("youtu.be", ignoreCase = true)
                if (isYtToolbarPage) {
                    IconButton(onClick = { triggerBraveStylePip() }) {
                        Icon(
                            Icons.Rounded.PictureInPictureAlt,
                            contentDescription = "Picture-in-Picture",
                            tint = Color.White,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }

                IconButton(onClick = { webViewRef?.reload() }) {
                    Icon(Icons.Rounded.Refresh, "Refresh", tint = Color.White, modifier = Modifier.size(20.dp))
                }

                    IconButton(onClick = onBack) {
                        Icon(Icons.Rounded.Close, "Close", tint = Color.White, modifier = Modifier.size(20.dp))
                    }
                }
            }

            // Web Loading Progress
            if (!isInPip && isLoading && loadingProgress in 1..99) {
                LinearProgressIndicator(
                    progress = { loadingProgress / 100f },
                    modifier = Modifier.fillMaxWidth().height(2.5.dp),
                    color = Color(0xFF38BDF8),
                    trackColor = Color.Transparent,
                )
            }

            // Embedded Android WebView
            AndroidView(
                factory = { ctx ->
                    BackgroundPlayWebView(
                        context = ctx,
                        allowBackground = {
                            val prefs = Store.prefs(ctx)
                            prefs.getBoolean("background", true) || prefs.getBoolean("auto_pip", true)
                        },
                        onPipSizeChanged = { wv ->
                            if (inPipRef.get() || latestIsInPip) {
                                wv.scrollTo(0, 0)
                                wv.evaluateJavascript(
                                    "(function(){if(window._micaApplyPipLayout){window._micaApplyPipLayout();}})();",
                                    null,
                                )
                            }
                        },
                    ).apply {
                        setBackgroundColor(android.graphics.Color.BLACK)
                        if (androidx.webkit.WebViewFeature.isFeatureSupported(androidx.webkit.WebViewFeature.DOCUMENT_START_SCRIPT)) {
                            runCatching {
                                androidx.webkit.WebViewCompat.addDocumentStartJavaScript(
                                    this,
                                    MicaAdShield.EARLY_AD_PAYLOAD_STRIPPER,
                                    setOf("*"),
                                )
                                val prefs = Store.prefs(ctx)
                                if (prefs.getBoolean("background", true) || prefs.getBoolean("auto_pip", true)) {
                                    androidx.webkit.WebViewCompat.addDocumentStartJavaScript(
                                        this,
                                        MicaAdShield.DISABLE_PIP_STRIPPER_SCRIPT,
                                        setOf("*"),
                                    )
                                    androidx.webkit.WebViewCompat.addDocumentStartJavaScript(
                                        this,
                                        MicaAdShield.BACKGROUND_PLAY_SCRIPT,
                                        setOf("*"),
                                    )
                                }
                            }
                        }
                        layoutParams = android.view.ViewGroup.LayoutParams(
                            android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                            android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                        )
                        webViewRef = this
                        android.webkit.CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
                        settings.apply {
                            javaScriptEnabled = true
                            domStorageEnabled = true
                            @Suppress("DEPRECATION")
                            databaseEnabled = true
                            useWideViewPort = true
                            loadWithOverviewMode = false
                            textZoom = 100
                            setSupportZoom(false)
                            builtInZoomControls = false
                            displayZoomControls = false
                            layoutAlgorithm = WebSettings.LayoutAlgorithm.NORMAL
                            mediaPlaybackRequiresUserGesture = false
                            mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
                            val baseUa = runCatching { WebSettings.getDefaultUserAgent(ctx) }.getOrNull()
                            userAgentString = if (!baseUa.isNullOrBlank()) {
                                baseUa.replace("; wv)", ")").replace("Version/4.0 ", "")
                            } else {
                                "Mozilla/5.0 (Linux; Android 14; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"
                            }
                            setSupportMultipleWindows(false)
                            javaScriptCanOpenWindowsAutomatically = false
                        }

                        // Stream sniffer JS interface
                        fun isSafeHttpUrl(u: String?): Boolean {
                            if (u.isNullOrBlank()) return false
                            val scheme = runCatching { Uri.parse(u).scheme?.lowercase() }.getOrNull()
                            return scheme == "http" || scheme == "https"
                        }
                        addJavascriptInterface(object {
                            @JavascriptInterface
                            fun onVideoFound(videoUrl: String, videoTitle: String) {
                                if (isSafeHttpUrl(videoUrl)) {
                                    post {
                                        val clean = (if (videoTitle.isNotBlank()) videoTitle else pageTitle)
                                            .replace(Regex("""(?i)\s*[-|]\s*reaper.*"""), "")
                                            .replace(Regex("""(?i)^watch\s+"""), "")
                                            .trim()
                                        val s = DetectedStream(
                                            url = videoUrl,
                                            title = clean.ifBlank { "Playing Stream" }
                                        )
                                        val isYouTubePage = currentUrl.contains("youtube.com", ignoreCase = true) ||
                                            currentUrl.contains("youtu.be", ignoreCase = true)
                                        if (!isYouTubePage) {
                                            detectedStream = s
                                            autoLaunchInMica(s)
                                        }
                                    }
                                }
                            }

                            @JavascriptInterface
                            fun onSubtitleFound(subUrl: String, label: String) {
                                if (isSafeHttpUrl(subUrl)) {
                                    post {
                                        detectedSubtitleUrl = subUrl
                                    }
                                }
                            }

                            @JavascriptInterface
                            fun onUrlChanged(newUrl: String) {
                                if (isSafeHttpUrl(newUrl)) {
                                    post {
                                        currentUrl = newUrl
                                        maybeForceRefreshFirstYtWatch(newUrl, webViewRef)
                                    }
                                }
                            }

                            @JavascriptInterface
                            fun onVideoAspectChanged(isPortrait: Boolean) {
                                post {
                                    lastActiveVideoIsPortrait = isPortrait
                                }
                            }

                            @JavascriptInterface
                            fun onVideoPlaybackState(playing: Boolean, isPortrait: Boolean, videoWidth: Int, videoHeight: Int) {
                                post { onVideoPlaybackStateChanged(playing, isPortrait, videoWidth, videoHeight) }
                            }

                            @JavascriptInterface
                            fun onYouTubeWatch(watchUrl: String, watchTitle: String) {
                                post {
                                    if (isSafeHttpUrl(watchUrl) && isYouTubeWatchUrl(watchUrl)) {
                                        currentUrl = watchUrl
                                        if (watchTitle.isNotBlank()) pageTitle = watchTitle
                                    }
                                }
                            }
                        }, "MicaSniffer")

                        webViewClient = object : WebViewClient() {
                            override fun shouldOverrideUrlLoading(
                                view: WebView?,
                                request: WebResourceRequest?
                            ): Boolean {
                                val reqUrl = request?.url ?: return false
                                val host = reqUrl.host
                                val urlStr = reqUrl.toString()
                                if (MicaAdShield.isAdRequest(urlStr, host)) {
                                    post { blockedCount++ }
                                    return true
                                }
                                if (!urlStr.startsWith("http://") && !urlStr.startsWith("https://")) {
                                    return true
                                }
                                return false
                            }

                            override fun doUpdateVisitedHistory(
                                view: WebView?,
                                url: String?,
                                isReload: Boolean
                            ) {
                                super.doUpdateVisitedHistory(view, url, isReload)
                                val u = url ?: return
                                currentUrl = u
                                maybeForceRefreshFirstYtWatch(u, view)
                                val cssCode = "(function() { if (!document.getElementById('mica-shield-css')) { " +
                                    "var s = document.createElement('style'); s.id = 'mica-shield-css'; s.type = 'text/css'; " +
                                    "s.textContent = " + org.json.JSONObject.quote(MicaAdShield.COSMETIC_CSS.replace("\n", " ")) + "; " +
                                    "(document.head || document.documentElement).appendChild(s); } })();"
                                view?.evaluateJavascript(cssCode, null)
                                view?.evaluateJavascript(MicaAdShield.DISABLE_PIP_STRIPPER_SCRIPT, null)
                                view?.evaluateJavascript(MicaAdShield.BACKGROUND_PLAY_SCRIPT, null)
                                view?.evaluateJavascript(MicaAdShield.YOUTUBE_SKIP_SCRIPT, null)
                                if (latestIsInPip) {
                                    view?.evaluateJavascript(
                                        "(function(){if(window._micaSetPipMode){window._micaSetPipMode(true);}else{document.documentElement.classList.add('mica-pip-mode');if(window._micaMarkActivePipVideo){window._micaMarkActivePipVideo();}}})();",
                                        null,
                                    )
                                }
                            }

                            override fun shouldInterceptRequest(
                                view: WebView?,
                                request: WebResourceRequest?
                            ): WebResourceResponse? {
                                val reqUrl = request?.url ?: return null
                                val host = reqUrl.host

                                // 1. Ad & Tracker Interception (Brave-style 200 OK stub for YouTube telemetry/ad JSON so player never stalls)
                                val reqStr = reqUrl.toString()
                                if (MicaAdShield.isAdRequest(reqStr, host)) {
                                    post { blockedCount++ }
                                    val isJsonStub = reqStr.contains("youtubei/v1/", ignoreCase = true) ||
                                        reqStr.contains("get_midroll_info", ignoreCase = true)
                                    return if (isJsonStub) {
                                        val emptyAdJson = """{"playerAds":[],"adPlacements":[],"adSlots":[]}"""
                                        WebResourceResponse(
                                            "application/json",
                                            "UTF-8",
                                            200,
                                            "OK",
                                            mapOf("Access-Control-Allow-Origin" to "*"),
                                            ByteArrayInputStream(emptyAdJson.toByteArray()),
                                        )
                                    } else {
                                        WebResourceResponse(
                                            "text/plain",
                                            "UTF-8",
                                            204,
                                            "No Content",
                                            mapOf("Access-Control-Allow-Origin" to "*"),
                                            ByteArrayInputStream(ByteArray(0)),
                                        )
                                    }
                                }

                                // 2. Video Stream Sniffer (.m3u8 / .mp4 / video streams / anime / cartoons)
                                val urlStr = reqUrl.toString()
                                val path = reqUrl.path?.lowercase() ?: ""
                                val isYtHost = host?.contains("youtube.com", ignoreCase = true) == true ||
                                    host?.contains("googlevideo.com", ignoreCase = true) == true
                                val isVideoCandidate = !isYtHost && (
                                    path.endsWith(".m3u8") ||
                                    path.endsWith(".mp4") ||
                                    path.endsWith(".mkv") ||
                                    urlStr.contains(".m3u8", ignoreCase = true) ||
                                    urlStr.contains(".mp4", ignoreCase = true) ||
                                    urlStr.contains("/stream/", ignoreCase = true) ||
                                    urlStr.contains("get_video", ignoreCase = true) ||
                                    urlStr.contains("master.m3u8", ignoreCase = true) ||
                                    urlStr.contains("/hls/", ignoreCase = true)
                                )

                                if (isVideoCandidate && !urlStr.contains(".js") && !urlStr.contains(".css") && !urlStr.contains(".png") && !urlStr.contains(".jpg")) {
                                    if (detectedStream?.url != urlStr) {
                                        post {
                                            if (detectedStream?.url != urlStr) {
                                                val s = DetectedStream(
                                                    url = urlStr,
                                                    title = view?.title ?: pageTitle
                                                )
                                                detectedStream = s
                                                autoLaunchInMica(s)
                                            }
                                        }
                                    }
                                }

                                // 3. Subtitle Sniffer (.vtt / .srt / timedtext / /captions/)
                                val isSubtitleCandidate = path.endsWith(".vtt") ||
                                    path.endsWith(".srt") ||
                                    urlStr.contains(".vtt", ignoreCase = true) ||
                                    urlStr.contains(".srt", ignoreCase = true) ||
                                    urlStr.contains("timedtext", ignoreCase = true) ||
                                    urlStr.contains("/captions/", ignoreCase = true)

                                if (isSubtitleCandidate && !urlStr.contains(".js") && !urlStr.contains(".css") && !urlStr.contains(".png") && !urlStr.contains(".jpg")) {
                                    if (detectedSubtitleUrl != urlStr) {
                                        post {
                                            detectedSubtitleUrl = urlStr
                                        }
                                    }
                                }

                                return super.shouldInterceptRequest(view, request)
                            }

                            private val spaUrlSyncJs = """
                                (function() {
                                    if (window._micaSpaSyncInit) return;
                                    window._micaSpaSyncInit = true;
                                    try {
                                        var notifyUrl = function() {
                                            if (window.MicaSniffer && window.MicaSniffer.onUrlChanged) {
                                                window.MicaSniffer.onUrlChanged(window.location.href);
                                            }
                                        };
                                        var origPush = history.pushState;
                                        if (origPush) {
                                            history.pushState = function() {
                                                var r = origPush.apply(this, arguments);
                                                notifyUrl();
                                                return r;
                                            };
                                        }
                                        var origReplace = history.replaceState;
                                        if (origReplace) {
                                            history.replaceState = function() {
                                                var r = origReplace.apply(this, arguments);
                                                notifyUrl();
                                                return r;
                                            };
                                        }
                                        window.addEventListener('popstate', notifyUrl);
                                    } catch (_) {}
                                })();
                            """.trimIndent()

                            override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                                super.onPageStarted(view, url, favicon)
                                isLoading = true
                                currentUrl = url.orEmpty()
                                canGoBack = view?.canGoBack() == true
                                view?.evaluateJavascript(MicaAdShield.EARLY_AD_PAYLOAD_STRIPPER, null)
                                val earlyCss = "(function() { if (!document.getElementById('mica-shield-css')) { " +
                                    "var style = document.createElement('style'); " +
                                    "style.id = 'mica-shield-css'; " +
                                    "style.type = 'text/css'; " +
                                    "style.textContent = " + org.json.JSONObject.quote(MicaAdShield.COSMETIC_CSS.replace("\n", " ")) + "; " +
                                    "(document.head || document.documentElement).appendChild(style); " +
                                    "} })();"
                                view?.evaluateJavascript(earlyCss, null)
                                view?.evaluateJavascript(MicaAdShield.DISABLE_PIP_STRIPPER_SCRIPT, null)
                                view?.evaluateJavascript(MicaAdShield.BACKGROUND_PLAY_SCRIPT, null)
                                view?.evaluateJavascript(MicaAdShield.YOUTUBE_SKIP_SCRIPT, null)
                                view?.evaluateJavascript(spaUrlSyncJs, null)
                                view?.evaluateJavascript(buildYtQualityJs(ytQuality), null)
                            }

                            override fun onPageFinished(view: WebView?, url: String?) {
                                super.onPageFinished(view, url)
                                isLoading = false
                                isFirstVideoRefreshing = false
                                currentUrl = url.orEmpty()
                                pageTitle = view?.title.orEmpty().ifBlank { title }
                                canGoBack = view?.canGoBack() == true

                                // Inject Cosmetic CSS to collapse ads (idempotent)
                                val cssCode = "(function() { if (!document.getElementById('mica-shield-css')) { " +
                                    "var style = document.createElement('style'); " +
                                    "style.id = 'mica-shield-css'; " +
                                    "style.type = 'text/css'; " +
                                    "style.textContent = " + org.json.JSONObject.quote(MicaAdShield.COSMETIC_CSS.replace("\n", " ")) + "; " +
                                    "(document.head || document.documentElement).appendChild(style); " +
                                    "} })();"
                                view?.evaluateJavascript(cssCode, null)

                                // Sync SPA URLs without touching fetch/XHR or native captions
                                view?.evaluateJavascript(spaUrlSyncJs, null)

                                // Inject YouTube skip script (keep preferred quality on onPageStarted only so SPA nav doesn't reset captions)
                                view?.evaluateJavascript(MicaAdShield.DISABLE_PIP_STRIPPER_SCRIPT, null)
                                view?.evaluateJavascript(MicaAdShield.BACKGROUND_PLAY_SCRIPT, null)
                                view?.evaluateJavascript(MicaAdShield.YOUTUBE_SKIP_SCRIPT, null)
                                if (latestIsInPip) {
                                    view?.evaluateJavascript(
                                        "(function(){if(window._micaSetPipMode){window._micaSetPipMode(true);}})();",
                                        null,
                                    )
                                }

                                // Inject HTML5 video, iframe & subtitle track listener for anime & cartoons (ReaperClubz)
                                val videoSniffScript = """
                                    (function() {
                                        if (window._micaSniffInit) return;
                                        window._micaSniffInit = true;
                                        // Update MICA Shield state on YouTube SPA navigation without touching native captions
                                        window.addEventListener('yt-navigate-finish', function() {
                                            var u = window.location.href;
                                            if (window.MicaSniffer && window.MicaSniffer.onUrlChanged) {
                                                window.MicaSniffer.onUrlChanged(u);
                                            }
                                            if (u.indexOf('/watch') !== -1 || u.indexOf('/shorts') !== -1) {
                                                window.MicaSniffer.onYouTubeWatch(u, document.title || '');
                                            }
                                            if (!document.getElementById('mica-shield-css')) {
                                                var st = document.createElement('style');
                                                st.id = 'mica-shield-css';
                                                st.type = 'text/css';
                                                st.textContent = ${org.json.JSONObject.quote(MicaAdShield.COSMETIC_CSS.replace("\n", " "))};
                                                (document.head || document.documentElement).appendChild(st);
                                            }
                                            if (window._micaInPip && window._micaApplyPipLayout) {
                                                var nv = window._micaApplyPipLayout();
                                                if (nv && nv.paused && !window._micaUserPaused) {
                                                    try { nv.play(); } catch (_) {}
                                                }
                                            }
                                        });
                                        function getCleanPageTitle() {
                                            var heading = document.querySelector('h1, h2, .anime-title, .title, .film-name, .entry-title');
                                            var raw = (heading ? (heading.innerText || heading.textContent) : '') || document.title || '';
                                            return raw.replace(/[-|]\s*reaper.*/i, '').replace(/^watch\s+/i, '').trim();
                                        }
                                        function checkVideoAndSubs() {
                                            if (window._micaInPip) return;
                                            var cleanTitle = getCleanPageTitle();
                                            var vList = document.querySelectorAll('video');
                                            for (var i = 0; i < vList.length; i++) {
                                                var v = vList[i];
                                                if (v.videoWidth > 0 && v.videoHeight > 0 && !v.paused && window.MicaSniffer && window.MicaSniffer.onVideoAspectChanged) {
                                                    window.MicaSniffer.onVideoAspectChanged(v.videoHeight > v.videoWidth);
                                                }
                                                var s = v.src || (v.querySelector('source') ? v.querySelector('source').src : '');
                                                if (s && s.startsWith('http')) {
                                                    window.MicaSniffer.onVideoFound(s, cleanTitle);
                                                }
                                                var tracks = v.querySelectorAll('track');
                                                for (var j = 0; j < tracks.length; j++) {
                                                    var t = tracks[j];
                                                    if (t.src && t.src.startsWith('http')) {
                                                        window.MicaSniffer.onSubtitleFound(t.src, t.label || t.srclang || 'Subtitles');
                                                    }
                                                }
                                            }
                                            var allTracks = document.querySelectorAll('track');
                                            for (var k = 0; k < allTracks.length; k++) {
                                                var trk = allTracks[k];
                                                if (trk.src && trk.src.startsWith('http')) {
                                                    window.MicaSniffer.onSubtitleFound(trk.src, trk.label || 'Subtitles');
                                                }
                                            }
                                        }
                                        setInterval(checkVideoAndSubs, 1500);
                                    })();
                                """.trimIndent()
                                view?.evaluateJavascript(videoSniffScript, null)
                            }
                        }

                        webChromeClient = object : WebChromeClient() {
                            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                                loadingProgress = newProgress
                                if (newProgress == 100) isLoading = false
                            }

                            override fun onReceivedTitle(view: WebView?, t: String?) {
                                if (!t.isNullOrBlank()) pageTitle = t
                            }

                            override fun onShowCustomView(view: android.view.View?, callback: CustomViewCallback?) {
                                if (view == null) {
                                    callback?.onCustomViewHidden()
                                    return
                                }
                                if (fullscreenView != null) {
                                    callback?.onCustomViewHidden()
                                    return
                                }
                                fullscreenView = view
                                fullscreenCallback = callback
                                fullscreenHost.removeAllViews()
                                fullscreenHost.translationX = 0f
                                fullscreenHost.scaleX = 1f
                                view.translationX = 0f
                                view.scaleX = 1f
                                fullscreenHost.addView(
                                    view,
                                    android.widget.FrameLayout.LayoutParams(
                                        android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                                        android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                                        android.view.Gravity.FILL,
                                    )
                                )
                                fullscreenHost.visibility = android.view.View.VISIBLE
                                val enteringPipNow = pendingPipAfterFullscreen || latestIsInPip
                                if (!enteringPipNow) {
                                    browserActivity?.let { act ->
                                        act.requestedOrientation = if (lastActiveVideoIsPortrait || isShorts) {
                                            android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
                                        } else {
                                            android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                                        }
                                    }
                                }
                                browserActivity?.let { act ->
                                    val controller = androidx.core.view.WindowCompat.getInsetsController(act.window, act.window.decorView)
                                    controller.systemBarsBehavior = androidx.core.view.WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                                    controller.hide(androidx.core.view.WindowInsetsCompat.Type.systemBars())
                                }
                                if (pendingPipAfterFullscreen) {
                                    pendingPipAfterFullscreen = false
                                    onRequestEnterPip()
                                }
                            }

                            override fun onHideCustomView() {
                                exitFullscreen()
                            }
                        }

                        loadUrl(initialUrl)
                    }
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .onGloballyPositioned { coords ->
                        if (!latestIsInPip) {
                            val b = coords.boundsInWindow()
                            if (b.width > 0f && b.height > 0f) {
                                onVideoSourceRectChanged(
                                    android.graphics.Rect(
                                        b.left.toInt(),
                                        b.top.toInt(),
                                        b.right.toInt(),
                                        b.bottom.toInt(),
                                    )
                                )
                            }
                        }
                    }
            )
        }

        // Animated Stream Sniffer Floating Banner: "▶ Play in Mica Video Player"
        AnimatedVisibility(
            visible = !isInPip && detectedStream != null,
            enter = slideInVertically(initialOffsetY = { it }) + fadeIn(),
            exit = slideOutVertically(targetOffsetY = { it }) + fadeOut(),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 16.dp, start = 16.dp, end = 16.dp)
        ) {
            detectedStream?.let { stream ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(20.dp))
                        .background(
                            Brush.horizontalGradient(
                                listOf(Color(0xFF2563EB), Color(0xFF7C3AED))
                            )
                        )
                        .border(1.dp, Color.White.copy(alpha = 0.35f), RoundedCornerShape(20.dp))
                        .clickable {
                            val cleanTitle = (stream.title.ifBlank { pageTitle })
                                .replace(Regex("""(?i)\s*[-|]\s*reaper.*"""), "")
                                .replace(Regex("""(?i)^watch\s+"""), "")
                                .trim()
                            val mediaItem = MediaItem(
                                uri = stream.url,
                                title = cleanTitle.ifBlank { "Playing Stream" },
                                audio = false,
                                folder = "Stream Sniffer",
                                subtitleUri = detectedSubtitleUrl
                            )
                            // Immediately pause and mute all HTML5 audio/video inside WebView to prevent dual audio!
                            webViewRef?.evaluateJavascript(
                                "window._micaAllowPause=true;document.querySelectorAll('video, audio').forEach(function(el) { el.pause(); el.muted = true; });window._micaAllowPause=false;",
                                null
                            )
                            onPlayInMica(mediaItem)
                        }
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(36.dp)
                                .clip(CircleShape)
                                .background(Color.White),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.Rounded.PlayArrow, "Play", tint = Color(0xFF2563EB), modifier = Modifier.size(24.dp))
                        }
                        Column {
                            Text(
                                "Play in MICA Video Player",
                                color = Color.White,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                "LibVLC 4K • Hardware Accel • Subtitles",
                                color = Color.White.copy(alpha = 0.85f),
                                fontSize = 11.sp
                            )
                        }
                    }

                    IconButton(
                        onClick = { detectedStream = null },
                        modifier = Modifier.size(28.dp)
                    ) {
                        Icon(Icons.Rounded.Close, "Dismiss", tint = Color.White.copy(alpha = 0.8f), modifier = Modifier.size(18.dp))
                    }
                }
            }
        }

        // Animated Resolving Stream Indicator: "Opening in MICA Video Player..."
        AnimatedVisibility(
            visible = !isInPip && isResolvingStream,
            enter = slideInVertically(initialOffsetY = { it }) + fadeIn(),
            exit = slideOutVertically(targetOffsetY = { it }) + fadeOut(),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 16.dp, start = 16.dp, end = 16.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(20.dp))
                    .background(Color(0xFF1E293B))
                    .border(1.2.dp, Color(0xFF38BDF8), RoundedCornerShape(20.dp))
                    .padding(horizontal = 18.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                CircularProgressIndicator(
                    modifier = Modifier.size(26.dp),
                    color = Color(0xFF38BDF8),
                    strokeWidth = 2.8.dp
                )
                Column {
                    Text(
                        "Opening in MICA Video Player...",
                        color = Color.White,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        "Resolving high quality stream & hardware acceleration",
                        color = Color.White.copy(alpha = 0.75f),
                        fontSize = 11.5.sp
                    )
                }
            }
        }

        AndroidView(
            factory = { fullscreenHost },
            modifier = Modifier.fillMaxSize()
        )
    }
}
