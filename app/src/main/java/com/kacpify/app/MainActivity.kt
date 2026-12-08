package com.kacpify.app

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.core.content.ContextCompat
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import com.kacpify.app.data.local.KacpifySettings
import com.kacpify.app.data.spotify.SpotifyApiClient
import com.kacpify.app.ui.navigation.KacpifyApp
import com.kacpify.app.ui.theme.KacpifyTheme

class MainActivity : ComponentActivity() {

    private var deepLinkVideoId by mutableStateOf<String?>(null)
    private var deepLinkPlaylistId by mutableStateOf<String?>(null)

    private val notificationPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { _ -> }

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)

        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        )

        val app = application as KacpifyApplication
        app.container.playerController.connect()
        requestNotificationPermissionIfNeeded()
        parseDeepLink(intent)

        setContent {
            val settings by app.container.settingsStore.settingsFlow.collectAsState(initial = KacpifySettings())
            val playback by app.container.playerController.uiState.collectAsState()
            val dynamicOverride = if (settings.dynamicAlbumAccent && playback.currentTrack != null) {
                Color(playback.vibrantAccentColor)
            } else null
            KacpifyTheme(settings = settings, dynamicAlbumAccentOverride = dynamicOverride) {
                KacpifyApp(
                    container = app.container,
                    deepLinkVideoId = deepLinkVideoId,
                    deepLinkPlaylistId = deepLinkPlaylistId,
                    onDeepLinkConsumed = {
                        deepLinkVideoId = null
                        deepLinkPlaylistId = null
                    }
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        parseDeepLink(intent)
    }

    private fun parseDeepLink(intent: Intent?) {
        val uri = intent?.data ?: return
        val host = uri.host.orEmpty()
        val path = uri.path.orEmpty()

        // Spotify deep links (open.spotify.com/playlist/... or /album/...)
        if (host.contains("spotify.com")) {
            val segs = uri.pathSegments
            val idxPl = segs.indexOf("playlist")
            val idxAlb = segs.indexOf("album")
            when {
                idxPl >= 0 && idxPl + 1 < segs.size -> {
                    deepLinkPlaylistId = "${SpotifyApiClient.SPOTIFY_PLAYLIST_PREFIX}${segs[idxPl + 1]}"
                }
                idxAlb >= 0 && idxAlb + 1 < segs.size -> {
                    deepLinkPlaylistId = "${SpotifyApiClient.SPOTIFY_ALBUM_PREFIX}${segs[idxAlb + 1]}"
                }
            }
            return
        }

        // YouTube / YouTube Music deep links
        val listParam = uri.getQueryParameter("list")
        val vParam = uri.getQueryParameter("v")
        when {
            !listParam.isNullOrBlank() && path.contains("playlist") -> {
                deepLinkPlaylistId = if (listParam.startsWith("VL")) listParam else "VL$listParam"
            }
            !vParam.isNullOrBlank() -> {
                deepLinkVideoId = vParam
            }
            host == "youtu.be" -> {
                uri.lastPathSegment?.takeIf { it.isNotBlank() }?.let { deepLinkVideoId = it }
            }
        }
    }

    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }
}
