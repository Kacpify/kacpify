package com.kacpify.app.ui.onboarding

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.browser.customtabs.CustomTabsIntent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.OpenInBrowser
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.webkit.UserAgentMetadata
import androidx.webkit.WebSettingsCompat
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import com.kacpify.app.data.model.Track
import com.kacpify.app.data.spotify.HarvestedSpotifyData
import com.kacpify.app.data.spotify.SpotifyPathfinderParser
import com.kacpify.app.data.spotify.SpotifyProfile
import com.kacpify.app.ui.theme.SpotifyBlack
import com.kacpify.app.ui.theme.SpotifyGreen
import com.kacpify.app.ui.theme.SpotifySurface
import com.kacpify.app.ui.theme.SpotifySurfaceElevated
import com.kacpify.app.ui.theme.SpotifyTextMuted
import com.kacpify.app.ui.theme.SpotifyTextPrimary
import com.kacpify.app.ui.theme.SpotifyTextSecondary
import java.util.concurrent.atomic.AtomicBoolean

data class CapturedSpotifyAuth(
    val accessToken: String,
    val clientToken: String,
    val spDcCookie: String,
    val expiresAtMs: Long,
    val harvestedData: HarvestedSpotifyData = HarvestedSpotifyData(),
    val pathfinderHashes: Map<String, String> = emptyMap()
)

private const val SPOTIFY_LOGIN_URL =
    "https://accounts.spotify.com/en/login?continue=https%3A%2F%2Fopen.spotify.com%2Fcollection%2Ftracks"

private const val SPOTIFY_WEB_PLAYER_URL = "https://open.spotify.com/collection/tracks"

/**
 * Dual-engine Spotify Web Player Harvester (Pathfinder fetch hook + live DOM Liked Songs scraper):
 * Captures Bearer token, client-token, profile name/avatar, playlists/albums/artists (libraryV3),
 * AND real Liked Songs from BOTH Pathfinder JSON AND rendered `[data-testid="tracklist-row"]` DOM rows!
 */
private const val JS_SPOTIFY_HARVESTER = """
(function() {
  if (window.__kacpifyHooked) return;
  window.__kacpifyHooked = true;
  var latestClientToken = "";
  var lastDomTracksCount = 0;

  function reportToken(bearer, expMs) {
    if (!bearer || bearer.length < 30) return;
    try {
      window.KacpifyAuthBridge.onTokenCaptured(bearer, latestClientToken || "", expMs || 0);
    } catch (e) {}
  }

  function reportPathfinder(opName, bodyText) {
    if (!bodyText) return;
    try {
      window.KacpifyAuthBridge.onPathfinderPayload(opName || "auto", bodyText);
    } catch (e) {}
  }

  function scanDom() {
    try {
      var btn = document.querySelector('button[data-testid="user-widget-link"]');
      if (btn) {
        var name = btn.getAttribute("aria-label") || btn.getAttribute("title") || "";
        var img = btn.querySelector("img");
        var avatar = img ? (img.getAttribute("src") || "") : "";
        if (name) {
          window.KacpifyAuthBridge.onDomProfile(name, avatar);
        }
      }
    } catch (e) {}

    // Scrape rendered Liked Songs rows directly from /collection/tracks DOM as bulletproof fallback
    try {
      if (location.pathname.indexOf("/collection/tracks") !== -1) {
        var rows = document.querySelectorAll('[data-testid="tracklist-row"]');
        if (rows && rows.length > lastDomTracksCount) {
          var out = [];
          for (var i = 0; i < rows.length; i++) {
            var row = rows[i];
            var trackLink = row.querySelector('a[href*="/track/"]');
            if (!trackLink) continue;
            var href = trackLink.getAttribute("href") || "";
            var idMatch = href.match(/\/track\/([A-Za-z0-9]+)/);
            if (!idMatch) continue;
            var tid = idMatch[1];
            var title = (trackLink.textContent || "").trim();
            var artistLinks = row.querySelectorAll('a[href*="/artist/"]');
            var artistNames = [];
            var firstArtistId = "";
            for (var a = 0; a < artistLinks.length; a++) {
              var an = (artistLinks[a].textContent || "").trim();
              if (an) artistNames.push(an);
              if (!firstArtistId) {
                var am = (artistLinks[a].getAttribute("href") || "").match(/\/artist\/([A-Za-z0-9]+)/);
                if (am) firstArtistId = am[1];
              }
            }
            var albumLink = row.querySelector('a[href*="/album/"]');
            var albumName = albumLink ? (albumLink.textContent || "").trim() : "";
            var albumId = "";
            if (albumLink) {
              var alm = (albumLink.getAttribute("href") || "").match(/\/album\/([A-Za-z0-9]+)/);
              if (alm) albumId = alm[1];
            }
            var imgEl = row.querySelector("img");
            var thumb = imgEl ? (imgEl.getAttribute("src") || "") : "";
            // Duration is usually the last MM:SS text node in the row
            var durMatch = (row.textContent || "").match(/(\d{1,2}:\d{2})(?!.*\d{1,2}:\d{2})/);
            var dur = durMatch ? durMatch[1] : "";
            out.push({
              id: tid,
              title: title,
              artist: artistNames.join(", "),
              artistId: firstArtistId,
              album: albumName,
              albumId: albumId,
              thumb: thumb,
              duration: dur
            });
          }
          if (out.length > lastDomTracksCount) {
            lastDomTracksCount = out.length;
            window.KacpifyAuthBridge.onLikedTracksDom(JSON.stringify(out));
          }
        }
      }
    } catch (e) {}
  }

  setInterval(scanDom, 650);

  var origFetch = window.fetch;
  if (origFetch) {
    window.fetch = function(input, init) {
      var reqUrl = (typeof input === "string") ? input : (input && input.url ? input.url : "");
      var opName = "";
      function inspectHeaders(hdrs) {
        if (!hdrs) return;
        if (typeof hdrs.forEach === "function") {
          hdrs.forEach(function(v, k) {
            var kl = String(k).toLowerCase();
            if (kl === "client-token") latestClientToken = String(v);
            if (kl === "authorization" && String(v).indexOf("Bearer ") === 0) {
              reportToken(String(v).substring(7).trim(), 0);
            }
          });
        } else {
          for (var k in hdrs) {
            var kl = String(k).toLowerCase();
            if (kl === "client-token") latestClientToken = String(hdrs[k]);
            if (kl === "authorization" && String(hdrs[k]).indexOf("Bearer ") === 0) {
              reportToken(String(hdrs[k]).substring(7).trim(), 0);
            }
          }
        }
      }
      function inspectPathfinderBodyText(bodyText) {
        try {
          var bodyObj = JSON.parse(bodyText);
          if (bodyObj && bodyObj.operationName) opName = String(bodyObj.operationName);
          var h = bodyObj && bodyObj.extensions && bodyObj.extensions.persistedQuery && bodyObj.extensions.persistedQuery.sha256Hash;
          if (opName && h && String(h).length === 64) {
            try { window.KacpifyAuthBridge.onPathfinderHash(opName, String(h)); } catch (e2) {}
          }
        } catch (e4) {}
      }
      try {
        if (input && typeof input === "object" && input.headers) inspectHeaders(input.headers);
        if (init && init.headers) inspectHeaders(init.headers);
        if (reqUrl.indexOf("pathfinder") !== -1) {
          if (init && typeof init.body === "string") {
            inspectPathfinderBodyText(init.body);
          } else if (input && typeof input === "object" && typeof input.clone === "function") {
            try {
              input.clone().text().then(function(bt) {
                if (bt) inspectPathfinderBodyText(bt);
              }).catch(function(){});
            } catch (e5) {}
          }
          if (!opName && reqUrl.indexOf("operationName=") !== -1) {
            var m = reqUrl.match(/operationName=([^&]+)/);
            if (m && m[1]) opName = decodeURIComponent(m[1]);
          }
          if (reqUrl.indexOf("extensions=") !== -1) {
            var em = reqUrl.match(/extensions=([^&]+)/);
            if (em && em[1] && opName) {
              try {
                var extObj = JSON.parse(decodeURIComponent(em[1]));
                var gh = extObj && extObj.persistedQuery && extObj.persistedQuery.sha256Hash;
                if (gh && String(gh).length === 64) {
                  window.KacpifyAuthBridge.onPathfinderHash(opName, String(gh));
                }
              } catch (e3) {}
            }
          }
        }
      } catch (e) {}

      var p = origFetch.apply(this, arguments);
      try {
        if (reqUrl.indexOf("/api/token") !== -1 || reqUrl.indexOf("get_access_token") !== -1) {
          p.then(function(resp) {
            return resp.clone().json().then(function(data) {
              if (data && data.accessToken && data.isAnonymous === false) {
                reportToken(data.accessToken, data.accessTokenExpirationTimestampMs || 0);
              }
            }).catch(function(){});
          }).catch(function(){});
        } else if (reqUrl.indexOf("pathfinder") !== -1) {
          var capturedOp = opName;
          p.then(function(resp) {
            return resp.clone().text().then(function(txt) {
              if (txt && (
                capturedOp === "profileAttributes" ||
                capturedOp === "libraryV3" ||
                capturedOp.toLowerCase().indexOf("library") !== -1 ||
                capturedOp.toLowerCase().indexOf("track") !== -1 ||
                txt.indexOf('"libraryV3"') !== -1 ||
                txt.indexOf('"avatar"') !== -1 ||
                txt.indexOf('spotify:track:') !== -1
              )) {
                reportPathfinder(capturedOp || "auto", txt);
              }
            }).catch(function(){});
          }).catch(function(){});
        }
      } catch (e) {}
      return p;
    };
  }

  var origSetHeader = XMLHttpRequest.prototype.setRequestHeader;
  XMLHttpRequest.prototype.setRequestHeader = function(name, value) {
    try {
      var nl = String(name).toLowerCase();
      if (nl === "client-token") latestClientToken = String(value);
      if (nl === "authorization" && String(value).indexOf("Bearer ") === 0) {
        reportToken(String(value).substring(7).trim(), 0);
      }
    } catch (e) {}
    return origSetHeader.apply(this, arguments);
  };
})();
"""

@Suppress("DEPRECATION")
private fun configureChromeLikeWebSettings(context: Context, settings: WebSettings, desktopMode: Boolean) {
    val defaultUa = WebSettings.getDefaultUserAgent(context)
    val chromeMatch = Regex("""Chrome/(\d+)\.(\d+)\.(\d+)\.(\d+)""").find(defaultUa)
    val major = chromeMatch?.groupValues?.getOrNull(1) ?: "134"
    val fullVersion = chromeMatch?.let {
        "${it.groupValues[1]}.${it.groupValues[2]}.${it.groupValues[3]}.${it.groupValues[4]}"
    } ?: "134.0.0.0"

    if (desktopMode) {
        settings.userAgentString =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/$major.0.0.0 Safari/537.36"
    } else {
        val cleanMobileUa = defaultUa
            .replace("; wv)", ")")
            .replace(Regex("""Version/\d+\.\d+\s*"""), "")
            .replace(Regex("""\s{2,}"""), " ")
            .trim()
        settings.userAgentString = cleanMobileUa
    }

    if (WebViewFeature.isFeatureSupported(WebViewFeature.USER_AGENT_METADATA)) {
        val brands = listOf(
            UserAgentMetadata.BrandVersion.Builder()
                .setBrand("Chromium")
                .setMajorVersion(major)
                .setFullVersion(fullVersion)
                .build(),
            UserAgentMetadata.BrandVersion.Builder()
                .setBrand("Google Chrome")
                .setMajorVersion(major)
                .setFullVersion(fullVersion)
                .build(),
            UserAgentMetadata.BrandVersion.Builder()
                .setBrand("Not:A-Brand")
                .setMajorVersion("24")
                .setFullVersion("24.0.0.0")
                .build()
        )
        val meta = UserAgentMetadata.Builder()
            .setBrandVersionList(brands)
            .setFullVersion(fullVersion)
            .setPlatform(if (desktopMode) "Windows" else "Android")
            .setPlatformVersion(if (desktopMode) "15.0.0" else Build.VERSION.RELEASE)
            .setMobile(!desktopMode)
            .setModel(if (desktopMode) "" else Build.MODEL)
            .build()
        WebSettingsCompat.setUserAgentMetadata(settings, meta)
    }

    if (WebViewFeature.isFeatureSupported(WebViewFeature.REQUESTED_WITH_HEADER_ALLOW_LIST)) {
        WebSettingsCompat.setRequestedWithHeaderOriginAllowList(settings, emptySet())
    }

    settings.javaScriptEnabled = true
    settings.domStorageEnabled = true
    settings.javaScriptCanOpenWindowsAutomatically = true
    settings.setSupportMultipleWindows(false)
    settings.mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
}

private class HarvestAccumulator(
    private val fallbackSpDc: String = "",
    private val onProgress: (String) -> Unit = {},
    private val onReady: (CapturedSpotifyAuth) -> Unit
) {
    private val mainHandler = Handler(Looper.getMainLooper())
    private val delivered = AtomicBoolean(false)
    private var scheduledFinish = false

    @Volatile var accessToken: String = ""
    @Volatile var clientToken: String = ""
    @Volatile var expiresAtMs: Long = 0L
    @Volatile var profile: SpotifyProfile? = null
    @Volatile var library: HarvestedSpotifyData = HarvestedSpotifyData()
    private val likedTracksMap = LinkedHashMap<String, Track>()
    private val harvestedHashes = java.util.concurrent.ConcurrentHashMap<String, String>()

    fun recordPathfinderHash(opName: String, hash: String) {
        if (opName.isNotBlank() && hash.length == 64) {
            harvestedHashes[opName] = hash
        }
    }

    fun recordToken(token: String, clientTok: String?, expMs: Long) {
        if (token.length < 30) return
        val spDc = extractSpDcCookie().ifBlank { fallbackSpDc }
        if (spDc.isBlank()) return

        accessToken = token
        if (!clientTok.isNullOrBlank()) clientToken = clientTok
        if (expMs > 0L) expiresAtMs = expMs

        // Give open.spotify.com/collection/tracks up to 5s to finish capturing client-token + profile
        synchronized(this) {
            if (!scheduledFinish && !delivered.get()) {
                scheduledFinish = true
                notifyProgress()
                mainHandler.postDelayed({ deliverNow() }, 5000L)
            }
        }
        checkEarlyCompletion()
    }

    fun recordPathfinder(opName: String, body: String) {
        if (opName == "profileAttributes" || body.contains("\"avatar\"")) {
            SpotifyPathfinderParser.parseProfileAttributes(body)?.let { profile = it }
        }
        if (opName == "libraryV3" || body.contains("\"libraryV3\"")) {
            val parsed = SpotifyPathfinderParser.parseLibraryV3(body)
            if (parsed.playlists.isNotEmpty() || parsed.albums.isNotEmpty() || parsed.artists.isNotEmpty()) {
                library = parsed
            }
        }
        if (body.contains("spotify:track:")) {
            val parsedTracks = SpotifyPathfinderParser.parseAnyPathfinderTracks(body)
            if (parsedTracks.isNotEmpty()) {
                synchronized(likedTracksMap) {
                    parsedTracks.forEach { t ->
                        val existing = likedTracksMap[t.id]
                        if (existing == null || (existing.thumbnailUrl.isBlank() && t.thumbnailUrl.isNotBlank())) {
                            likedTracksMap[t.id] = t
                        }
                    }
                }
            }
        }
        notifyProgress()
        checkEarlyCompletion()
    }

    fun recordDomLikedTracks(jsonArray: String) {
        val parsed = SpotifyPathfinderParser.parseDomLikedTracksJson(jsonArray)
        if (parsed.isNotEmpty()) {
            synchronized(likedTracksMap) {
                parsed.forEach { t ->
                    val existing = likedTracksMap[t.id]
                    if (existing == null || (existing.thumbnailUrl.isBlank() && t.thumbnailUrl.isNotBlank())) {
                        likedTracksMap[t.id] = t
                    }
                }
            }
            notifyProgress()
            checkEarlyCompletion()
        }
    }

    fun recordDomProfile(name: String, avatarUrl: String) {
        if (profile == null && name.isNotBlank()) {
            profile = SpotifyProfile(
                id = name,
                displayName = name,
                email = "",
                avatarUrl = avatarUrl,
                country = "US",
                product = "spotify"
            )
            notifyProgress()
            checkEarlyCompletion()
        }
    }

    private fun notifyProgress() {
        val plCount = library.playlists.size
        val likedCount = synchronized(likedTracksMap) { likedTracksMap.size }
        val msg = when {
            likedCount > 0 && plCount > 0 -> "Synced $plCount playlists & $likedCount Liked Songs..."
            plCount > 0 -> "Found $plCount playlists — syncing your Liked Songs..."
            likedCount > 0 -> "Found $likedCount Liked Songs — syncing your playlists..."
            profile != null -> "Hi ${profile?.displayName}! Importing your Spotify library..."
            else -> "Syncing your Spotify profile, playlists & Liked Songs..."
        }
        mainHandler.post { onProgress(msg) }
    }

    private fun checkEarlyCompletion() {
        val hasProfile = profile != null
        val hasLiked = synchronized(likedTracksMap) { likedTracksMap.isNotEmpty() }
        if (accessToken.isNotBlank() && (clientToken.isNotBlank() || hasLiked) && hasProfile) {
            mainHandler.postDelayed({ deliverNow() }, 900L)
        }
    }

    private fun deliverNow() {
        val spDc = extractSpDcCookie().ifBlank { fallbackSpDc }
        if (spDc.isBlank() || accessToken.isBlank()) return
        if (delivered.compareAndSet(false, true)) {
            CookieManager.getInstance().flush()
            val exp = if (expiresAtMs > 0L) expiresAtMs else System.currentTimeMillis() + 50 * 60_000L
            val tracksSnapshot = synchronized(likedTracksMap) { likedTracksMap.values.toList() }
            val merged = HarvestedSpotifyData(
                profile = profile,
                playlists = library.playlists,
                albums = library.albums,
                artists = library.artists,
                likedTracks = tracksSnapshot
            )
            mainHandler.post {
                onReady(
                    CapturedSpotifyAuth(
                        accessToken = accessToken,
                        clientToken = clientToken,
                        spDcCookie = spDc,
                        expiresAtMs = exp,
                        harvestedData = merged,
                        pathfinderHashes = HashMap(harvestedHashes)
                    )
                )
            }
        }
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun SpotifyWebLoginScreen(
    isVerifyingAccount: Boolean,
    statusMessage: String?,
    onBack: () -> Unit,
    onAuthCaptured: (CapturedSpotifyAuth) -> Unit
) {
    val context = LocalContext.current
    var pageLoading by remember { mutableStateOf(true) }
    var currentHint by remember { mutableStateOf("Sign in with email, code, or password") }
    var liveHarvestStatus by remember { mutableStateOf("Syncing your Spotify profile, playlists & Liked Songs...") }
    var onGoogleWarning by remember { mutableStateOf(false) }
    var harvestingOverlay by remember { mutableStateOf(false) }
    var showSpDcDialog by remember { mutableStateOf(false) }
    var spDcCapturing by remember { mutableStateOf(false) }
    var webViewRef by remember { mutableStateOf<WebView?>(null) }

    val accumulator = remember {
        HarvestAccumulator(
            onProgress = { msg -> liveHarvestStatus = msg },
            onReady = { auth ->
                harvestingOverlay = false
                onAuthCaptured(auth)
            }
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(SpotifyBlack)
            .statusBarsPadding()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(SpotifySurface)
                .padding(horizontal = 6.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack, enabled = !isVerifyingAccount && !spDcCapturing && !harvestingOverlay) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = "Back",
                    tint = SpotifyTextPrimary
                )
            }
            Icon(
                imageVector = Icons.Rounded.Lock,
                contentDescription = null,
                tint = SpotifyGreen,
                modifier = Modifier.size(15.dp)
            )
            Spacer(Modifier.width(6.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Log in to Spotify",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = SpotifyTextPrimary
                )
                Text(
                    text = statusMessage ?: currentHint,
                    style = MaterialTheme.typography.bodySmall,
                    color = SpotifyTextSecondary
                )
            }
            IconButton(
                onClick = { showSpDcDialog = true },
                enabled = !isVerifyingAccount && !spDcCapturing && !harvestingOverlay
            ) {
                Icon(
                    imageVector = Icons.Rounded.Key,
                    contentDescription = "Sign in with sp_dc cookie",
                    tint = SpotifyTextSecondary
                )
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(Color(0xFF1A2920))
                .padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = if (onGoogleWarning) {
                    "Google blocks embedded sign-in. Tap 'Email Login' — Spotify sends a 6-digit code even for Google accounts!"
                } else {
                    "Use your Spotify email & password or 6-digit email code (works for Google-linked accounts too)."
                },
                fontSize = 11.5.sp,
                lineHeight = 15.sp,
                color = Color(0xFFD5F5E1),
                modifier = Modifier.weight(1f)
            )
            if (onGoogleWarning) {
                Spacer(Modifier.width(8.dp))
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(SpotifyGreen)
                        .clickable {
                            onGoogleWarning = false
                            webViewRef?.loadUrl(SPOTIFY_LOGIN_URL)
                        }
                        .padding(horizontal = 10.dp, vertical = 5.dp)
                ) {
                    Text("Email Login", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = Color.Black)
                }
            }
        }

        if (pageLoading || isVerifyingAccount || spDcCapturing || harvestingOverlay) {
            LinearProgressIndicator(
                color = SpotifyGreen,
                trackColor = SpotifySurface,
                modifier = Modifier.fillMaxWidth().height(2.dp)
            )
        }

        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { ctx ->
                    CookieManager.getInstance().setAcceptCookie(true)
                    WebView(ctx).apply {
                        webViewRef = this
                        layoutParams = ViewGroup.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT
                        )
                        CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
                        configureChromeLikeWebSettings(ctx, settings, desktopMode = false)
                        if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
                            runCatching {
                                WebViewCompat.addDocumentStartJavaScript(
                                    this,
                                    JS_SPOTIFY_HARVESTER,
                                    setOf("https://open.spotify.com")
                                )
                            }
                        }

                        var switchedToDesktopPlayer = false
                        var lastClientToken = ""

                        addJavascriptInterface(
                            object {
                                @JavascriptInterface
                                fun onTokenCaptured(token: String, clientTok: String, expiresMs: Long) {
                                    if (clientTok.isNotBlank()) lastClientToken = clientTok
                                    post { harvestingOverlay = true }
                                    accumulator.recordToken(token, clientTok, expiresMs)
                                }

                                @JavascriptInterface
                                fun onPathfinderPayload(opName: String, body: String) {
                                    accumulator.recordPathfinder(opName, body)
                                }

                                @JavascriptInterface
                                fun onPathfinderHash(opName: String, hash: String) {
                                    accumulator.recordPathfinderHash(opName, hash)
                                }

                                @JavascriptInterface
                                fun onLikedTracksDom(jsonArray: String) {
                                    accumulator.recordDomLikedTracks(jsonArray)
                                }

                                @JavascriptInterface
                                fun onDomProfile(name: String, avatar: String) {
                                    accumulator.recordDomProfile(name, avatar)
                                }
                            },
                            "KacpifyAuthBridge"
                        )

                        webChromeClient = WebChromeClient()
                        webViewClient = object : WebViewClient() {
                            override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                                pageLoading = true
                                val u = url.orEmpty()
                                onGoogleWarning = u.contains("accounts.google.com")

                                if (u.contains("open.spotify.com")) {
                                    val spDc = extractSpDcCookie()
                                    if (spDc.isNotBlank() && !switchedToDesktopPlayer && view != null) {
                                        switchedToDesktopPlayer = true
                                        harvestingOverlay = true
                                        currentHint = "Syncing your Spotify profile & library..."
                                        configureChromeLikeWebSettings(ctx, view.settings, desktopMode = true)
                                        view.loadUrl(SPOTIFY_WEB_PLAYER_URL)
                                        return
                                    }
                                    view?.evaluateJavascript(JS_SPOTIFY_HARVESTER, null)
                                }
                            }

                            override fun onPageFinished(view: WebView?, url: String?) {
                                pageLoading = false
                                val u = url.orEmpty()
                                if (u.contains("open.spotify.com")) {
                                    if (extractSpDcCookie().isNotBlank()) {
                                        currentHint = "Importing playlists & Liked Songs..."
                                    }
                                    view?.evaluateJavascript(JS_SPOTIFY_HARVESTER, null)
                                }
                            }

                            override fun shouldInterceptRequest(
                                view: WebView?,
                                request: WebResourceRequest?
                            ): WebResourceResponse? {
                                val reqUrl = request?.url?.toString().orEmpty()
                                val hdrs = request?.requestHeaders
                                if (hdrs != null && (reqUrl.contains("api.spotify.com") || reqUrl.contains("api-partner.spotify.com") || reqUrl.contains("spclient.wg.spotify.com"))) {
                                    val ct = hdrs["client-token"] ?: hdrs["Client-Token"]
                                    if (!ct.isNullOrBlank()) lastClientToken = ct
                                    val auth = hdrs["Authorization"] ?: hdrs["authorization"]
                                    if (auth != null && auth.startsWith("Bearer ")) {
                                        post { harvestingOverlay = true }
                                        accumulator.recordToken(auth.removePrefix("Bearer ").trim(), lastClientToken, 0L)
                                    }
                                }
                                return super.shouldInterceptRequest(view, request)
                            }
                        }

                        loadUrl(SPOTIFY_LOGIN_URL)
                    }
                }
            )

            if (spDcCapturing) {
                SilentSpotifyTokenRefresher(
                    onProgress = { msg -> liveHarvestStatus = msg },
                    onRefreshed = { auth ->
                        spDcCapturing = false
                        onAuthCaptured(auth)
                    }
                )
            }

            if (isVerifyingAccount || spDcCapturing || harvestingOverlay) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(SpotifyBlack.copy(alpha = 0.94f)),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.padding(horizontal = 32.dp)
                    ) {
                        CircularProgressIndicator(
                            color = SpotifyGreen,
                            strokeWidth = 3.5.dp,
                            modifier = Modifier.size(44.dp)
                        )
                        Spacer(Modifier.height(18.dp))
                        Text(
                            text = statusMessage ?: liveHarvestStatus,
                            style = MaterialTheme.typography.titleMedium,
                            color = Color.White,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            }
        }
    }

    if (showSpDcDialog) {
        SpDcCookieDialog(
            onDismiss = { showSpDcDialog = false },
            onOpenInChrome = {
                runCatching {
                    CustomTabsIntent.Builder().build()
                        .launchUrl(context, Uri.parse("https://open.spotify.com/"))
                }
            },
            onSubmitCookie = { rawCookie ->
                val cleaned = rawCookie.trim().removePrefix("sp_dc=").substringBefore(";").trim()
                if (cleaned.length >= 20) {
                    showSpDcDialog = false
                    val cm = CookieManager.getInstance()
                    cm.setAcceptCookie(true)
                    cm.setCookie(
                        "https://open.spotify.com",
                        "sp_dc=$cleaned; Domain=.spotify.com; Path=/; Secure; HttpOnly"
                    )
                    cm.flush()
                    spDcCapturing = true
                }
            }
        )
    }
}

@Composable
private fun SpDcCookieDialog(
    onDismiss: () -> Unit,
    onOpenInChrome: () -> Unit,
    onSubmitCookie: (String) -> Unit
) {
    var cookieInput by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = SpotifySurfaceElevated,
        title = { Text("Connect via sp_dc Cookie", color = SpotifyTextPrimary) },
        text = {
            Column {
                Text(
                    text = "If you prefer signing into open.spotify.com in Chrome or on PC, paste your sp_dc cookie value below:",
                    style = MaterialTheme.typography.bodySmall,
                    color = SpotifyTextSecondary
                )
                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(SpotifySurface)
                        .clickable(onClick = onOpenInChrome)
                        .padding(horizontal = 12.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Rounded.OpenInBrowser, contentDescription = null, tint = SpotifyGreen, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Open open.spotify.com in Chrome", fontSize = 13.sp, color = SpotifyGreen, fontWeight = FontWeight.SemiBold)
                }
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(
                    value = cookieInput,
                    onValueChange = { cookieInput = it },
                    singleLine = true,
                    placeholder = { Text("AQB...", color = SpotifyTextMuted) },
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = SpotifyGreen,
                        unfocusedBorderColor = SpotifyTextMuted,
                        focusedTextColor = SpotifyTextPrimary,
                        unfocusedTextColor = SpotifyTextPrimary,
                        cursorColor = SpotifyGreen
                    )
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = cookieInput.trim().length >= 20,
                onClick = { onSubmitCookie(cookieInput) }
            ) {
                Text("Connect", color = SpotifyGreen, fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel", color = SpotifyTextSecondary)
            }
        }
    )
}

/**
 * Tiny invisible WebView used to silently refresh the Spotify Bearer token AND harvest
 * fresh profile, playlists, saved albums, followed artists & Liked Songs (Pathfinder + DOM).
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun SilentSpotifyTokenRefresher(
    spDcCookie: String = "",
    onProgress: (String) -> Unit = {},
    onTimeout: () -> Unit = {},
    onRefreshed: (CapturedSpotifyAuth) -> Unit
) {
    val accumulator = remember(spDcCookie) {
        HarvestAccumulator(
            fallbackSpDc = spDcCookie,
            onProgress = onProgress,
            onReady = onRefreshed
        )
    }
    var webViewInstance by remember { mutableStateOf<WebView?>(null) }

    // Safety timeout so token refresh never gets wedged open forever on flaky networks
    LaunchedEffect(spDcCookie) {
        kotlinx.coroutines.delay(15_000L)
        onTimeout()
    }

    // Immediately destroy Chromium WebView upon dispose so budget 3GB RAM phones never leak 120MB+ RAM
    DisposableEffect(Unit) {
        onDispose {
            runCatching {
                webViewInstance?.apply {
                    stopLoading()
                    loadUrl("about:blank")
                    clearHistory()
                    removeAllViews()
                    destroy()
                }
                webViewInstance = null
            }
        }
    }

    Box(
        modifier = Modifier
            .size(1.dp)
            .clipToBounds()
            .alpha(0f)
    ) {
        AndroidView(
            modifier = Modifier.layout { measurable, _ ->
                // Give Spotify Web Player a full desktop viewport so virtualized Liked Songs rows render!
                val w = 1080
                val h = 1920
                val placeable = measurable.measure(
                    androidx.compose.ui.unit.Constraints.fixed(w, h)
                )
                layout(1, 1) {
                    placeable.place(0, 0)
                }
            },
            factory = { ctx ->
                val cm = CookieManager.getInstance()
                cm.setAcceptCookie(true)
                // Re-inject saved sp_dc cookie in case Android/MIUI cleared WebView cookie store!
                val cleanSpDc = spDcCookie.trim().removePrefix("sp_dc=").substringBefore(";").trim()
                if (cleanSpDc.length >= 20) {
                    cm.setCookie(
                        "https://open.spotify.com",
                        "sp_dc=$cleanSpDc; Domain=.spotify.com; Path=/; Secure; HttpOnly"
                    )
                    cm.flush()
                }
                WebView(ctx).apply {
                    webViewInstance = this
                    isFocusable = false
                    isFocusableInTouchMode = false
                    CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
                    configureChromeLikeWebSettings(ctx, settings, desktopMode = true)
                    if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
                        runCatching {
                            WebViewCompat.addDocumentStartJavaScript(
                                this,
                                JS_SPOTIFY_HARVESTER,
                                setOf("https://open.spotify.com")
                            )
                        }
                    }
                var lastClientToken = ""

                addJavascriptInterface(
                    object {
                        @JavascriptInterface
                        fun onTokenCaptured(token: String, clientTok: String, expiresMs: Long) {
                            if (clientTok.isNotBlank()) lastClientToken = clientTok
                            accumulator.recordToken(token, clientTok, expiresMs)
                        }

                        @JavascriptInterface
                        fun onPathfinderPayload(opName: String, body: String) {
                            accumulator.recordPathfinder(opName, body)
                        }

                        @JavascriptInterface
                        fun onPathfinderHash(opName: String, hash: String) {
                            accumulator.recordPathfinderHash(opName, hash)
                        }

                        @JavascriptInterface
                        fun onLikedTracksDom(jsonArray: String) {
                            accumulator.recordDomLikedTracks(jsonArray)
                        }

                        @JavascriptInterface
                        fun onDomProfile(name: String, avatar: String) {
                            accumulator.recordDomProfile(name, avatar)
                        }
                    },
                    "KacpifyAuthBridge"
                )

                webViewClient = object : WebViewClient() {
                    override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                        if (url != null && url.contains("open.spotify.com")) {
                            view?.evaluateJavascript(JS_SPOTIFY_HARVESTER, null)
                        }
                    }

                    override fun onPageFinished(view: WebView?, url: String?) {
                        if (url != null && url.contains("open.spotify.com")) {
                            view?.evaluateJavascript(JS_SPOTIFY_HARVESTER, null)
                        }
                    }

                    override fun shouldInterceptRequest(
                        view: WebView?,
                        request: WebResourceRequest?
                    ): WebResourceResponse? {
                        val reqUrl = request?.url?.toString().orEmpty()
                        val hdrs = request?.requestHeaders
                        if (hdrs != null && (reqUrl.contains("api.spotify.com") || reqUrl.contains("api-partner.spotify.com"))) {
                            val ct = hdrs["client-token"] ?: hdrs["Client-Token"]
                            if (!ct.isNullOrBlank()) lastClientToken = ct
                            val auth = hdrs["Authorization"] ?: hdrs["authorization"]
                            if (auth != null && auth.startsWith("Bearer ")) {
                                accumulator.recordToken(auth.removePrefix("Bearer ").trim(), lastClientToken, 0L)
                            }
                        }
                        return super.shouldInterceptRequest(view, request)
                    }
                }

                loadUrl(SPOTIFY_WEB_PLAYER_URL)
            }
        }
    )
    }
}

fun extractSpDcCookie(): String {
    val raw = CookieManager.getInstance().getCookie("https://open.spotify.com").orEmpty()
    return raw.split(";")
        .map { it.trim() }
        .firstOrNull { it.startsWith("sp_dc=") }
        ?.removePrefix("sp_dc=")
        .orEmpty()
}

fun clearSpotifyWebCookies() {
    val cm = CookieManager.getInstance()
    cm.removeAllCookies(null)
    cm.flush()
}
