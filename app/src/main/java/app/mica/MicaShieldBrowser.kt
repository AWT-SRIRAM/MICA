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
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material3.CircularProgressIndicator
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
            lower.contains("youtube.com/get_midroll_info") ||
            lower.contains("youtubei/v1/player/ad_break") ||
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
        .ytp-ad-module, .ytp-ad-overlay-container, #player-ads,
        ytm-mealbar-promo-renderer, ytd-banner-promo-renderer { 
            display: none !important; 
            visibility: hidden !important; 
            height: 0 !important; 
            width: 0 !important; 
            opacity: 0 !important;
            pointer-events: none !important;
        }
        #mica-yt-captions {
            position: absolute !important;
            left: 50% !important;
            bottom: 12% !important;
            transform: translateX(-50%) !important;
            max-width: 90% !important;
            padding: 4px 10px !important;
            border-radius: 6px !important;
            background: rgba(0, 0, 0, 0.8) !important;
            color: #ffffff !important;
            font-family: sans-serif !important;
            font-size: 14px !important;
            line-height: 1.35 !important;
            text-align: center !important;
            white-space: pre-line !important;
            pointer-events: none !important;
            z-index: 99999 !important;
            display: none;
        }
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
            function skipAd() {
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
                var video = document.querySelector('#movie_player video, .html5-main-video') || document.querySelector('video');
                var adContainer = document.querySelector('.html5-video-player.ad-showing, .html5-video-player.ad-interrupting, .ad-showing, .ytp-ad-player-overlay, ytm-ad-player-overlay-renderer');
                if (video && adContainer) {
                    video.muted = true;
                    if (isFinite(video.duration) && video.duration > 0.15) {
                        if (!video.seeking && video._micaLastSkippedDur !== video.duration) {
                            video._micaLastSkippedDur = video.duration;
                            video.currentTime = video.duration - 0.05;
                        }
                    } else {
                        video.playbackRate = 16.0;
                    }
                } else if (video && video.playbackRate > 4.0) {
                    video.playbackRate = 1.0;
                    video.muted = false;
                }
            }
            skipAd();
            setInterval(skipAd, 250);
            try {
                var _skipTimer = null;
                new MutationObserver(function() {
                    if (_skipTimer) return;
                    _skipTimer = setTimeout(function() {
                        _skipTimer = null;
                        skipAd();
                    }, 150);
                }).observe(document.documentElement || document.body, { childList: true, subtree: true });
            } catch (e) {}
        })();
    """.trimIndent()
}

data class DetectedStream(
    val url: String,
    val title: String,
    val mimeType: String = "video/mp4",
)

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun MicaShieldBrowserScreen(
    initialUrl: String,
    title: String,
    onBack: () -> Unit,
    onPlayInMica: (MediaItem) -> Unit,
) {
    var webViewRef by remember { mutableStateOf<WebView?>(null) }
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
    var fullscreenView by remember { mutableStateOf<android.view.View?>(null) }
    var fullscreenCallback by remember { mutableStateOf<WebChromeClient.CustomViewCallback?>(null) }
    val browserContext = androidx.compose.ui.platform.LocalContext.current
    val browserSubStyle = remember { SubtitleStyle.load(browserContext) }
    val ytQuality = remember { Store.prefs(browserContext).getString("yt_preferred_quality", "auto") ?: "auto" }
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
    fun pushBrowserSubtitleCss(style: SubtitleStyle) {
        val cssJs = "(function(){var el=document.getElementById('mica-subtitle-style-css');" +
            "if(!el){el=document.createElement('style');el.id='mica-subtitle-style-css';el.type='text/css';" +
            "(document.head||document.documentElement).appendChild(el);}" +
            "el.textContent=" + org.json.JSONObject.quote(style.toBrowserOverlayCss().replace("\n", " ")) + ";})();"
        webViewRef?.evaluateJavascript(cssJs, null)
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
        browserActivity?.let { act ->
            act.requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            androidx.core.view.WindowCompat.getInsetsController(act.window, act.window.decorView)
                .show(androidx.core.view.WindowInsetsCompat.Type.systemBars())
        }
    }

    fun autoLaunchInMica(stream: DetectedStream) {
        if (stream.url.isBlank() || stream.url == autoLaunchedStreamUrl) return
        autoLaunchedStreamUrl = stream.url
        // Immediately pause and mute all HTML5 audio/video inside WebView to prevent dual audio!
        webViewRef?.evaluateJavascript(
            "document.querySelectorAll('video, audio').forEach(function(el) { el.pause(); el.muted = true; });",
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
            "document.querySelectorAll('video, audio').forEach(function(el) { el.pause(); el.muted = true; });",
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

    androidx.compose.runtime.LaunchedEffect(isShorts, fullscreenView) {
        browserActivity?.let { act ->
            val controller = androidx.core.view.WindowCompat.getInsetsController(act.window, act.window.decorView)
            if (fullscreenView == null) {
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
            .background(if (isShorts) Color.Black else Color(0xFF0A0E1A))
            .then(
                if (fullscreenView != null) Modifier
                else Modifier.statusBarsPadding().navigationBarsPadding()
            )
    ) {
        Column(Modifier.fillMaxSize()) {
            // Linear Top Bar: Back | URL | Refresh | X (hidden on YouTube Shorts for full screen)
            if (!isShorts) {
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

                IconButton(onClick = { webViewRef?.reload() }) {
                    Icon(Icons.Rounded.Refresh, "Refresh", tint = Color.White, modifier = Modifier.size(20.dp))
                }

                    IconButton(onClick = onBack) {
                        Icon(Icons.Rounded.Close, "Close", tint = Color.White, modifier = Modifier.size(20.dp))
                    }
                }
            }

            // Web Loading Progress
            if (isLoading && loadingProgress in 1..99) {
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
                    WebView(ctx).apply {
                        layoutParams = android.view.ViewGroup.LayoutParams(
                            android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                            android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                        )
                        setLayerType(android.view.View.LAYER_TYPE_HARDWARE, null)
                        webViewRef = this
                        android.webkit.CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
                        settings.apply {
                            javaScriptEnabled = true
                            domStorageEnabled = true
                            @Suppress("DEPRECATION")
                            databaseEnabled = true
                            useWideViewPort = true
                            loadWithOverviewMode = true
                            textZoom = 100
                            setSupportZoom(true)
                            builtInZoomControls = true
                            displayZoomControls = false
                            layoutAlgorithm = WebSettings.LayoutAlgorithm.TEXT_AUTOSIZING
                            mediaPlaybackRequiresUserGesture = false
                            mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
                            userAgentString = "Mozilla/5.0 (Linux; Android 14; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"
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
                                    }
                                }
                            }

                            @JavascriptInterface
                            fun onYouTubeWatch(watchUrl: String, watchTitle: String) {
                                post {
                                    if (isSafeHttpUrl(watchUrl) && isYouTubeWatchUrl(watchUrl)) {
                                        currentUrl = watchUrl
                                        if (watchTitle.isNotBlank()) pageTitle = watchTitle
                                        val vid = runCatching { Uri.parse(watchUrl).getQueryParameter("v") }.getOrNull()
                                            ?: watchUrl.substringAfter("/shorts/", "").substringBefore("?").substringBefore("/")
                                        if (!vid.isNullOrBlank()) {
                                            scope.launch(Dispatchers.IO) {
                                                runCatching { YtMusicClient.resolveVideoStreamUrlWithUa(vid) }
                                            }
                                        }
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
                                val cssCode = "(function() { if (!document.getElementById('mica-shield-css')) { " +
                                    "var s = document.createElement('style'); s.id = 'mica-shield-css'; s.type = 'text/css'; " +
                                    "s.textContent = " + org.json.JSONObject.quote(MicaAdShield.COSMETIC_CSS.replace("\n", " ")) + "; " +
                                    "(document.head || document.documentElement).appendChild(s); } })();"
                                view?.evaluateJavascript(cssCode, null)
                                view?.evaluateJavascript(MicaAdShield.YOUTUBE_SKIP_SCRIPT, null)
                                view?.evaluateJavascript(buildYtQualityJs(ytQuality), null)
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
                                        WebResourceResponse(
                                            "application/json",
                                            "UTF-8",
                                            200,
                                            "OK",
                                            mapOf("Access-Control-Allow-Origin" to "*"),
                                            ByteArrayInputStream("{}".toByteArray()),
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

                            private val timedTextHookJs = """
                                (function() {
                                    if (window._micaTimedTextHooked) return;
                                    window._micaTimedTextHooked = true;
                                    window._micaCaptionCache = {};
                                    window._micaCaptionKeys = [];
                                    window._micaPendingPrefetch = {};
                                    window._micaYtTimedTextCues = [];
                                    window._micaYtTimedTextVid = '';
                                    window._micaExtractVidFromUrl = function(rawUrl) {
                                        try {
                                            var u = new URL(rawUrl, window.location.href);
                                            var v = u.searchParams.get('v');
                                            if (v) return v;
                                            var m = (u.pathname || '').match(/\/shorts\/([A-Za-z0-9_-]{6,})/);
                                            if (m && m[1]) return m[1];
                                        } catch (_) {}
                                        return '';
                                    };
                                    window._micaCurrentYtVideoId = function() {
                                        var byUrl = window._micaExtractVidFromUrl(window.location.href);
                                        if (byUrl) return byUrl;
                                        return window.location.pathname || 'default';
                                    };
                                    try {
                                        var notifyUrl = function() {
                                            if (window.MicaSniffer && window.MicaSniffer.onUrlChanged) {
                                                window.MicaSniffer.onUrlChanged(window.location.href);
                                            }
                                            var curVid = window._micaCurrentYtVideoId();
                                            if (curVid !== window._micaYtTimedTextVid) {
                                                window._micaYtTimedTextVid = curVid;
                                                window._micaYtTimedTextCues = (curVid && window._micaCaptionCache[curVid]) ? window._micaCaptionCache[curVid] : [];
                                                var capEl = document.getElementById('mica-yt-captions');
                                                if (capEl) { capEl.textContent = ''; capEl.style.display = 'none'; }
                                                if (window._micaScanPlayerCaptions) window._micaScanPlayerCaptions(false);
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
                                    window._micaCacheCues = function(vid, newCues) {
                                        if (!vid || !newCues || newCues.length === 0) return;
                                        var existing = window._micaCaptionCache[vid] || [];
                                        var seen = {};
                                        var merged = [];
                                        for (var i = 0; i < existing.length; i++) {
                                            var eKey = existing[i].startMs + '::' + existing[i].text;
                                            if (!seen[eKey]) { seen[eKey] = true; merged.push(existing[i]); }
                                        }
                                        for (var j = 0; j < newCues.length; j++) {
                                            var nKey = newCues[j].startMs + '::' + newCues[j].text;
                                            if (!seen[nKey]) { seen[nKey] = true; merged.push(newCues[j]); }
                                        }
                                        merged.sort(function(a, b) { return a.startMs - b.startMs; });
                                        var runMax = 0;
                                        for (var k = 0; k < merged.length; k++) {
                                            if (merged[k].endMs > runMax) runMax = merged[k].endMs;
                                            merged[k].maxEndSoFar = runMax;
                                        }
                                        merged._maxCueEndMs = runMax;
                                        merged._videoId = vid;
                                        window._micaCaptionCache[vid] = merged;
                                        var idx = window._micaCaptionKeys.indexOf(vid);
                                        if (idx !== -1) window._micaCaptionKeys.splice(idx, 1);
                                        window._micaCaptionKeys.push(vid);
                                        if (window._micaCaptionKeys.length > 30) {
                                            var old = window._micaCaptionKeys.shift();
                                            delete window._micaCaptionCache[old];
                                        }
                                        if (vid === window._micaCurrentYtVideoId()) {
                                            window._micaYtTimedTextVid = vid;
                                            window._micaYtTimedTextCues = merged;
                                        }
                                    };
                                    window._micaParseVttTime = function(ts) {
                                        var parts = String(ts || '').trim().replace(',', '.').split(':');
                                        if (parts.length === 3) return (parseFloat(parts[0]) * 3600 + parseFloat(parts[1]) * 60 + parseFloat(parts[2])) * 1000;
                                        if (parts.length === 2) return (parseFloat(parts[0]) * 60 + parseFloat(parts[1])) * 1000;
                                        return 0;
                                    };
                                    window._micaParseTimedTextBody = function(body, vidOverride) {
                                        try {
                                            var t = (body || '').trim();
                                            if (!t) return 0;
                                            var parsed = [];
                                            if (t.charAt(0) === '{') {
                                                var j = JSON.parse(t);
                                                var evs = j && j.events ? j.events : [];
                                                for (var i = 0; i < evs.length; i++) {
                                                    var ev = evs[i];
                                                    if (!ev || !ev.segs || typeof ev.tStartMs !== 'number') continue;
                                                    var sMs = ev.tStartMs;
                                                    var fallbackDur = (i + 1 < evs.length && typeof evs[i + 1].tStartMs === 'number' && evs[i + 1].tStartMs > sMs)
                                                        ? Math.min(8000, evs[i + 1].tStartMs - sMs)
                                                        : 3000;
                                                    var dMs = (typeof ev.dDurationMs === 'number' && ev.dDurationMs > 0) ? Math.max(250, ev.dDurationMs) : fallbackDur;
                                                    var buf = '';
                                                    for (var k = 0; k < ev.segs.length; k++) {
                                                        if (ev.segs[k] && ev.segs[k].utf8) buf += ev.segs[k].utf8;
                                                    }
                                                    buf = buf.replace(/\r/g, '').trim();
                                                    if (buf) parsed.push({ startMs: sMs, endMs: sMs + dMs, text: buf });
                                                }
                                            } else if (t.indexOf('<p ') !== -1 || t.indexOf('<p>') !== -1) {
                                                var dpSrv = new DOMParser();
                                                var docSrv = dpSrv.parseFromString(t, 'text/xml');
                                                var pNodes = docSrv.querySelectorAll('p');
                                                for (var p = 0; p < pNodes.length; p++) {
                                                    var pn = pNodes[p];
                                                    var pStart = parseFloat(pn.getAttribute('t') || '0');
                                                    var pDur = parseFloat(pn.getAttribute('d') || '3000');
                                                    var pTxt = (pn.textContent || '').replace(/\s+/g, ' ').trim();
                                                    if (pTxt) parsed.push({ startMs: pStart, endMs: pStart + Math.max(250, pDur), text: pTxt });
                                                }
                                            } else if (t.indexOf('<text') !== -1) {
                                                var dp = new DOMParser();
                                                var doc = dp.parseFromString(t, 'text/xml');
                                                var nodes = doc.querySelectorAll('text');
                                                for (var m = 0; m < nodes.length; m++) {
                                                    var n = nodes[m];
                                                    var st = parseFloat(n.getAttribute('start') || '0') * 1000;
                                                    var du = parseFloat(n.getAttribute('dur') || '2.5') * 1000;
                                                    var txt = (n.textContent || '').trim();
                                                    if (txt) parsed.push({ startMs: st, endMs: st + Math.max(250, du), text: txt });
                                                }
                                            } else if (t.indexOf('-->') !== -1) {
                                                var blocks = t.replace(/\r/g, '').split(/\n\n+/);
                                                for (var bi = 0; bi < blocks.length; bi++) {
                                                    var bLines = blocks[bi].split('\n');
                                                    for (var li = 0; li < bLines.length; li++) {
                                                        if (bLines[li].indexOf('-->') !== -1) {
                                                            var lr = bLines[li].split('-->');
                                                            var vs = window._micaParseVttTime(lr[0]);
                                                            var ve = window._micaParseVttTime((lr[1] || '').trim().split(' ')[0]);
                                                            var vTxt = bLines.slice(li + 1).join('\n').replace(/<[^>]+>/g, '').trim();
                                                            if (vTxt && ve > vs) parsed.push({ startMs: vs, endMs: ve, text: vTxt });
                                                            break;
                                                        }
                                                    }
                                                }
                                            }
                                            if (parsed.length > 0) {
                                                window._micaCacheCues(vidOverride || window._micaCurrentYtVideoId(), parsed);
                                            }
                                            return parsed.length;
                                        } catch (_) { return 0; }
                                    };
                                    window._micaPrefetchFromPlayerResp = function(resp, vidHint, forceRetry) {
                                        try {
                                            if (!resp) return;
                                            var vid = vidHint || (resp.videoDetails && resp.videoDetails.videoId) || window._micaCurrentYtVideoId();
                                            if (!vid) return;
                                            if (!forceRetry && (window._micaCaptionCache[vid] || window._micaPendingPrefetch[vid])) return;
                                            if (forceRetry && window._micaPendingPrefetch[vid]) return;
                                            var tracks = resp.captions && resp.captions.playerCaptionsTracklistRenderer && resp.captions.playerCaptionsTracklistRenderer.captionTracks;
                                            if (!tracks || !tracks.length) return;
                                            var chosen = null;
                                            for (var i = 0; i < tracks.length; i++) {
                                                if (tracks[i].languageCode && tracks[i].languageCode.indexOf('en') === 0 && tracks[i].kind !== 'asr') { chosen = tracks[i]; break; }
                                            }
                                            if (!chosen) {
                                                for (var j = 0; j < tracks.length; j++) {
                                                    if (tracks[j].languageCode && tracks[j].languageCode.indexOf('en') === 0) { chosen = tracks[j]; break; }
                                                }
                                            }
                                            if (!chosen) chosen = tracks[0];
                                            if (!chosen || !chosen.baseUrl) return;
                                            window._micaPendingPrefetch[vid] = true;
                                            var u = chosen.baseUrl;
                                            if (u.indexOf('fmt=') === -1) u += (u.indexOf('?') === -1 ? '?' : '&') + 'fmt=json3';
                                            fetch(u, { credentials: 'include' })
                                                .then(function(r) { return r.text(); })
                                                .then(function(txt) {
                                                    var count = window._micaParseTimedTextBody(txt, vid);
                                                    if (!count) delete window._micaPendingPrefetch[vid];
                                                })
                                                .catch(function() { delete window._micaPendingPrefetch[vid]; });
                                        } catch (_) {}
                                    };
                                    window._micaLastRetryAt = 0;
                                    window._micaScanPlayerCaptions = function(forceRetry) {
                                        try {
                                            var vid = window._micaCurrentYtVideoId();
                                            if (vid !== window._micaYtTimedTextVid) {
                                                window._micaYtTimedTextVid = vid;
                                                window._micaYtTimedTextCues = (vid && window._micaCaptionCache[vid]) ? window._micaCaptionCache[vid] : [];
                                            }
                                            if (!forceRetry && vid && window._micaCaptionCache[vid]) {
                                                window._micaYtTimedTextCues = window._micaCaptionCache[vid];
                                                return;
                                            }
                                            if (forceRetry) {
                                                var nowTs = Date.now();
                                                if (nowTs - (window._micaLastRetryAt || 0) < 10000) return;
                                                window._micaLastRetryAt = nowTs;
                                                if (vid) delete window._micaPendingPrefetch[vid];
                                            }
                                            var initResp = window.ytInitialPlayerResponse;
                                            var initVid = initResp && initResp.videoDetails && initResp.videoDetails.videoId;
                                            if (initResp && initVid && initVid === vid) {
                                                window._micaPrefetchFromPlayerResp(initResp, vid, !!forceRetry);
                                            }
                                            var ps = document.querySelectorAll('#movie_player, ytm-player, #shorts-player, ytm-shorts-player, ytm-reel-video-renderer[is-active]');
                                            for (var i = 0; i < ps.length; i++) {
                                                if (ps[i] && ps[i].getPlayerResponse) {
                                                    var pResp = ps[i].getPlayerResponse();
                                                    var pVid = pResp && pResp.videoDetails && pResp.videoDetails.videoId;
                                                    if (pResp && (!pVid || pVid === vid)) {
                                                        window._micaPrefetchFromPlayerResp(pResp, pVid || vid, !!forceRetry);
                                                    }
                                                }
                                            }
                                        } catch (_) {}
                                    };
                                    var origFetch = window.fetch;
                                    if (origFetch) {
                                        window.fetch = function() {
                                            var p = origFetch.apply(this, arguments);
                                            try {
                                                var reqUrl = typeof arguments[0] === 'string' ? arguments[0] : (arguments[0] && arguments[0].url) || '';
                                                if (reqUrl.indexOf('/api/timedtext') !== -1) {
                                                    var urlVid = window._micaExtractVidFromUrl ? window._micaExtractVidFromUrl(reqUrl) : '';
                                                    p.then(function(res) {
                                                        if (res && res.clone) res.clone().text().then(function(t) { window._micaParseTimedTextBody(t, urlVid || null); });
                                                    }).catch(function(){});
                                                } else if (reqUrl.indexOf('/youtubei/v1/player') !== -1 || reqUrl.indexOf('/youtubei/v1/reel/reel_item_watch') !== -1) {
                                                    p.then(function(res) {
                                                        if (res && res.clone) res.clone().json().then(function(j) {
                                                            window._micaPrefetchFromPlayerResp(j && (j.playerResponse || j), null);
                                                        }).catch(function(){});
                                                    }).catch(function(){});
                                                }
                                            } catch (_) {}
                                            return p;
                                        };
                                    }
                                    var origOpen = XMLHttpRequest.prototype.open;
                                    var origSend = XMLHttpRequest.prototype.send;
                                    XMLHttpRequest.prototype.open = function(m, u) {
                                        this._micaUrl = u || '';
                                        return origOpen.apply(this, arguments);
                                    };
                                    XMLHttpRequest.prototype.send = function() {
                                        if (this._micaUrl) {
                                            var uStr = String(this._micaUrl);
                                            if (uStr.indexOf('/api/timedtext') !== -1) {
                                                var xhrVid = window._micaExtractVidFromUrl ? window._micaExtractVidFromUrl(uStr) : '';
                                                this.addEventListener('load', function() {
                                                    if (this.status >= 200 && this.status < 300) window._micaParseTimedTextBody(this.responseText, xhrVid || null);
                                                });
                                            } else if (uStr.indexOf('/youtubei/v1/player') !== -1 || uStr.indexOf('/youtubei/v1/reel/reel_item_watch') !== -1) {
                                                this.addEventListener('load', function() {
                                                    if (this.status >= 200 && this.status < 300) {
                                                        try {
                                                            var j = JSON.parse(this.responseText);
                                                            window._micaPrefetchFromPlayerResp(j && (j.playerResponse || j), null);
                                                        } catch (_) {}
                                                    }
                                                });
                                            }
                                        }
                                        return origSend.apply(this, arguments);
                                    };
                                })();
                            """.trimIndent()

                            override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                                super.onPageStarted(view, url, favicon)
                                isLoading = true
                                currentUrl = url.orEmpty()
                                canGoBack = view?.canGoBack() == true
                                view?.evaluateJavascript(timedTextHookJs, null)
                                view?.evaluateJavascript(buildYtQualityJs(ytQuality), null)
                            }

                            override fun onPageFinished(view: WebView?, url: String?) {
                                super.onPageFinished(view, url)
                                isLoading = false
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

                                // Inject live SubtitleStyle CSS for #mica-yt-captions
                                pushBrowserSubtitleCss(browserSubStyle)
                                view?.evaluateJavascript(timedTextHookJs, null)
                                val subSniff = detectedSubtitleUrl
                                if (!subSniff.isNullOrBlank() && subSniff.contains("timedtext", ignoreCase = true)) {
                                    val primeJs = "(function(){try{if((!window._micaYtTimedTextCues||window._micaYtTimedTextCues.length===0)&&window._micaParseTimedTextBody){fetch(${org.json.JSONObject.quote(subSniff)},{credentials:'include'}).then(function(r){return r.text();}).then(window._micaParseTimedTextBody).catch(function(){});}}catch(_){}})();"
                                    view?.evaluateJavascript(primeJs, null)
                                }

                                // Inject YouTube skip script & preferred quality
                                view?.evaluateJavascript(MicaAdShield.YOUTUBE_SKIP_SCRIPT, null)
                                view?.evaluateJavascript(buildYtQualityJs(ytQuality), null)

                                // Inject HTML5 video, iframe & subtitle track listener for anime & cartoons (ReaperClubz)
                                val videoSniffScript = """
                                    (function() {
                                        if (window._micaSniffInit) return;
                                        window._micaSniffInit = true;
                                        // Update MICA Shield state on YouTube SPA navigation without leaving the browser
                                        window.addEventListener('yt-navigate-finish', function() {
                                            var u = window.location.href;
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
                                            var capEl = document.getElementById('mica-yt-captions');
                                            if (capEl) { capEl.textContent = ''; capEl.style.display = 'none'; }
                                            var curVid = window._micaCurrentYtVideoId ? window._micaCurrentYtVideoId() : '';
                                            window._micaYtTimedTextCues = (curVid && window._micaCaptionCache && window._micaCaptionCache[curVid]) ? window._micaCaptionCache[curVid] : [];
                                            if (window._micaScanPlayerCaptions) window._micaScanPlayerCaptions();
                                        });
                                        function hasVisibleDomCaptions(vRect) {
                                            var nodes = document.querySelectorAll('.ytp-caption-segment, .captions-text, ytm-closed-captions-overlay');
                                            for (var i = 0; i < nodes.length; i++) {
                                                var n = nodes[i];
                                                if (n && n.offsetParent !== null && (n.textContent || '').trim().length > 0) {
                                                    var cs = window.getComputedStyle(n);
                                                    var r = n.getBoundingClientRect();
                                                    if (!cs || cs.visibility === 'hidden' || cs.opacity === '0' || r.width <= 2 || r.height <= 2) continue;
                                                    if (vRect && (r.bottom < vRect.top || r.top > vRect.bottom)) continue;
                                                    var anc = n.parentElement;
                                                    var hiddenAnc = false;
                                                    for (var d = 0; d < 4 && anc; d++) {
                                                        var acs = window.getComputedStyle(anc);
                                                        if (acs && (acs.opacity === '0' || acs.visibility === 'hidden' || acs.display === 'none')) { hiddenAnc = true; break; }
                                                        anc = anc.parentElement;
                                                    }
                                                    if (!hiddenAnc) return true;
                                                }
                                            }
                                            return false;
                                        }
                                        function isYtCcButtonActive() {
                                            var btn = document.querySelector('.ytp-subtitles-button, button[aria-label*="Captions" i], button[aria-label*="Subtitles" i]');
                                            if (!btn) return false;
                                            return btn.getAttribute('aria-pressed') === 'true';
                                        }
                                        function getActiveYtVideo() {
                                            var pathNow = window.location.pathname || '';
                                            if (pathNow.indexOf('/shorts') !== -1) {
                                                var activeReelVid = document.querySelector('ytm-reel-video-renderer[is-active] video');
                                                if (activeReelVid) return activeReelVid;
                                            }
                                            var mainVid = document.querySelector('#movie_player video, .html5-main-video');
                                            if (mainVid && (mainVid.readyState > 0 || !mainVid.paused)) return mainVid;
                                            var vids = document.querySelectorAll('video');
                                            var best = mainVid || null;
                                            var bestArea = 0;
                                            for (var i = 0; i < vids.length; i++) {
                                                var cand = vids[i];
                                                var r = cand.getBoundingClientRect();
                                                var inView = r.bottom > 40 && r.top < window.innerHeight - 40;
                                                var area = (r.width > 0 && r.height > 0 && inView) ? (r.width * r.height) : 0;
                                                if (!cand.paused && area > 0) return cand;
                                                if (area > bestArea) { bestArea = area; best = cand; }
                                            }
                                            return best || vids[0] || null;
                                        }
                                        function updateYtCaptionOverlay() {
                                            var hostUrl = (window.location.hostname || '').toLowerCase();
                                            if (hostUrl.indexOf('youtube.com') === -1 && hostUrl.indexOf('youtu.be') === -1) return;
                                            var overlay = document.getElementById('mica-yt-captions');
                                            var pathNow = window.location.pathname || '';
                                            if (pathNow.indexOf('/watch') === -1 && pathNow.indexOf('/shorts') === -1) {
                                                if (overlay) { overlay.textContent = ''; overlay.style.display = 'none'; }
                                                return;
                                            }
                                            var v = getActiveYtVideo();
                                            if (!v) {
                                                if (overlay) { overlay.textContent = ''; overlay.style.display = 'none'; }
                                                return;
                                            }
                                            var vRect = v.getBoundingClientRect();
                                            if (vRect.width < 220 || vRect.height < 140 || (v.closest && v.closest('ytm-miniplayer, .miniplayer, [miniplayer]'))) {
                                                if (overlay) { overlay.textContent = ''; overlay.style.display = 'none'; }
                                                return;
                                            }
                                            if (hasVisibleDomCaptions(vRect)) {
                                                if (overlay) { overlay.textContent = ''; overlay.style.display = 'none'; }
                                                return;
                                            }
                                            var host = (v.closest && v.closest('#shorts-player, ytm-shorts-player, ytm-reel-video-renderer[is-active], #movie_player, ytm-player, #player-container-id')) || document.querySelector('#shorts-player, ytm-shorts-player, #player-container-id, ytm-player') || v.parentElement;
                                            if (!host) return;
                                            if (!overlay) {
                                                overlay = document.createElement('div');
                                                overlay.id = 'mica-yt-captions';
                                            }
                                            if (overlay.parentElement !== host) {
                                                if (window.getComputedStyle(host).position === 'static') {
                                                    host.style.position = 'relative';
                                                }
                                                host.appendChild(overlay);
                                            }
                                            if (!v._micaEventsBound) {
                                                v._micaEventsBound = true;
                                                v.addEventListener('timeupdate', updateYtCaptionOverlay);
                                                v.addEventListener('seeking', updateYtCaptionOverlay);
                                                v.addEventListener('loadedmetadata', function() {
                                                    if (window._micaScanPlayerCaptions) window._micaScanPlayerCaptions();
                                                    updateYtCaptionOverlay();
                                                });
                                            }
                                            if (v.textTracks && !v._micaTracksBound) {
                                                v._micaTracksBound = true;
                                                for (var t = 0; t < v.textTracks.length; t++) {
                                                    try { v.textTracks[t].addEventListener('cuechange', updateYtCaptionOverlay); } catch (_) {}
                                                }
                                                try {
                                                    v.textTracks.addEventListener('addtrack', function(e) {
                                                        if (e && e.track) {
                                                            try { e.track.addEventListener('cuechange', updateYtCaptionOverlay); } catch (_) {}
                                                        }
                                                    });
                                                } catch (_) {}
                                            }
                                            var lines = [];
                                            if (v.textTracks) {
                                                for (var idx = 0; idx < v.textTracks.length; idx++) {
                                                    var tr = v.textTracks[idx];
                                                    if (tr && tr.mode === 'showing' && tr.activeCues && tr.activeCues.length > 0) {
                                                        for (var c = 0; c < tr.activeCues.length; c++) {
                                                            var rawTxt = (tr.activeCues[c].text || '').replace(/<[^>]+>/g, '').trim();
                                                            if (rawTxt && lines.indexOf(rawTxt) === -1) lines.push(rawTxt);
                                                        }
                                                    }
                                                }
                                            }
                                            if (lines.length === 0) {
                                                if (window._micaScanPlayerCaptions) window._micaScanPlayerCaptions(false);
                                                var curVidNow = window._micaCurrentYtVideoId ? window._micaCurrentYtVideoId() : '';
                                                var ttCues = (curVidNow && window._micaCaptionCache && window._micaCaptionCache[curVidNow])
                                                    ? window._micaCaptionCache[curVidNow]
                                                    : null;
                                                if (ttCues && ttCues.length > 0 && (!ttCues._videoId || ttCues._videoId === curVidNow)) {
                                                    var ccExplicitlyOff = false;
                                                    var scopeRoot = host || document;
                                                    var ccBtn = scopeRoot.querySelector('.ytp-subtitles-button, button[aria-label*="Captions" i], button[aria-label*="Subtitles" i]');
                                                    if (ccBtn && ccBtn.getAttribute('aria-pressed') === 'false') {
                                                        ccExplicitlyOff = true;
                                                    }
                                                    if (!ccExplicitlyOff) {
                                                        var nowMs = (v.currentTime || 0) * 1000;
                                                        if (ttCues._maxCueEndMs && nowMs > ttCues._maxCueEndMs + 3000 && window._micaScanPlayerCaptions) {
                                                            window._micaScanPlayerCaptions(true);
                                                        }
                                                        var lo = 0, hi = ttCues.length - 1, startIdx = 0;
                                                        while (lo <= hi) {
                                                            var mid = (lo + hi) >> 1;
                                                            if ((ttCues[mid].maxEndSoFar || ttCues[mid].endMs) < nowMs) {
                                                                lo = mid + 1;
                                                            } else {
                                                                startIdx = mid;
                                                                hi = mid - 1;
                                                            }
                                                        }
                                                        for (var ci = startIdx; ci < ttCues.length; ci++) {
                                                            if (ttCues[ci].startMs > nowMs) break;
                                                            if (nowMs >= ttCues[ci].startMs && nowMs <= ttCues[ci].endMs) {
                                                                if (lines.indexOf(ttCues[ci].text) === -1) lines.push(ttCues[ci].text);
                                                            }
                                                        }
                                                    }
                                                }
                                            }
                                            if (lines.length > 0) {
                                                overlay.textContent = lines.slice(-2).join('\n');
                                                overlay.style.display = 'block';
                                            } else {
                                                overlay.textContent = '';
                                                overlay.style.display = 'none';
                                            }
                                        }
                                        document.addEventListener('fullscreenchange', updateYtCaptionOverlay);
                                        document.addEventListener('webkitfullscreenchange', updateYtCaptionOverlay);
                                        if (window._micaScanPlayerCaptions) window._micaScanPlayerCaptions(false);
                                        updateYtCaptionOverlay();
                                        setInterval(function() {
                                            if (window._micaScanPlayerCaptions) window._micaScanPlayerCaptions(false);
                                            updateYtCaptionOverlay();
                                        }, 500);
                                        function getCleanPageTitle() {
                                            var heading = document.querySelector('h1, h2, .anime-title, .title, .film-name, .entry-title');
                                            var raw = (heading ? (heading.innerText || heading.textContent) : '') || document.title || '';
                                            return raw.replace(/[-|]\s*reaper.*/i, '').replace(/^watch\s+/i, '').trim();
                                        }
                                        function checkVideoAndSubs() {
                                            var cleanTitle = getCleanPageTitle();
                                            var vList = document.querySelectorAll('video');
                                            for (var i = 0; i < vList.length; i++) {
                                                var v = vList[i];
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
                                fullscreenHost.addView(
                                    view,
                                    android.widget.FrameLayout.LayoutParams(
                                        android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                                        android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                                    )
                                )
                                fullscreenHost.visibility = android.view.View.VISIBLE
                                browserActivity?.let { act ->
                                    act.requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                                    val controller = androidx.core.view.WindowCompat.getInsetsController(act.window, act.window.decorView)
                                    controller.systemBarsBehavior = androidx.core.view.WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                                    controller.hide(androidx.core.view.WindowInsetsCompat.Type.systemBars())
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
            )
        }

        // Animated Stream Sniffer Floating Banner: "▶ Play in Mica Video Player"
        AnimatedVisibility(
            visible = detectedStream != null,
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
                                "document.querySelectorAll('video, audio').forEach(function(el) { el.pause(); el.muted = true; });",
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
            visible = isResolvingStream,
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
