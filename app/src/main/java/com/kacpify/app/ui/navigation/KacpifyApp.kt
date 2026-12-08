package com.kacpify.app.ui.navigation

import android.content.Context
import android.content.Intent
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.net.Uri
import kotlin.math.sqrt
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.LibraryMusic
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.kacpify.app.data.local.KacpifySettings
import com.kacpify.app.data.local.NavBarStyle
import com.kacpify.app.data.local.SettingsStore
import com.kacpify.app.data.local.SyncIntervalMode
import com.kacpify.app.data.model.BrowseItem
import com.kacpify.app.data.model.BrowseItemType
import com.kacpify.app.data.model.LyricsResult
import com.kacpify.app.data.model.Track
import com.kacpify.app.data.spotify.RealSpotifyWrappedBundle
import com.kacpify.app.data.spotify.SpotifySession
import com.kacpify.app.data.spotify.SpotifyTimeRange
import com.kacpify.app.data.update.AppUpdateRelease
import com.kacpify.app.data.update.UpdateCheckResult
import com.kacpify.app.data.update.UpdateDownloadState
import com.kacpify.app.di.AppContainer
import com.kacpify.app.ui.components.AddToPlaylistBottomSheet
import com.kacpify.app.ui.components.AppUpdateDialog
import com.kacpify.app.ui.components.LocalPlaybackIsPlaying
import com.kacpify.app.ui.components.LocalPlaybackProgress
import com.kacpify.app.ui.components.LocalTrackArtResolver
import com.kacpify.app.ui.components.LocalTrackQuickActions
import com.kacpify.app.ui.components.ProfileDrawerSheet
import com.kacpify.app.ui.components.SpotifyMiniPlayer
import com.kacpify.app.ui.components.TrackOptionsBottomSheet
import com.kacpify.app.ui.components.TrackQuickActions
import com.kacpify.app.ui.components.rememberKacpifyHaptics
import com.kacpify.app.ui.glass.AppleDarkAmbientCanvas
import com.kacpify.app.ui.glass.FloatingLiquidGlassToast
import com.kacpify.app.ui.glass.LiquidGlassDialog
import com.kacpify.app.ui.glass.LiquidGlassTier
import com.kacpify.app.ui.glass.LocalInsideRootOverlayPortal
import com.kacpify.app.ui.glass.LocalLiquidGlassBackdrop
import com.kacpify.app.ui.glass.LocalLiquidGlassComposite
import com.kacpify.app.ui.glass.LocalModalBackdropScale
import com.kacpify.app.ui.glass.LocalRootOverlayPortal
import com.kacpify.app.ui.glass.ModalBackdropScaleState
import com.kacpify.app.ui.glass.RootOverlayPortalHost
import com.kacpify.app.ui.glass.RootOverlayPortalState
import com.kacpify.app.ui.glass.liquidGlass
import com.kacpify.app.ui.glass.liquidGlassBackdropSource
import com.kacpify.app.ui.glass.rememberGlassTouchState
import com.kacpify.app.ui.glass.rememberLiquidGlassBackdrop
import com.kacpify.app.ui.glass.rememberLiquidGlassComposite
import com.kacpify.app.ui.onboarding.SetupFlowScreen
import com.kacpify.app.ui.onboarding.SilentSpotifyTokenRefresher
import com.kacpify.app.ui.onboarding.clearSpotifyWebCookies
import com.kacpify.app.ui.player.EqualizerBottomSheet
import com.kacpify.app.ui.player.LyricsFullScreen
import com.kacpify.app.ui.player.NowPlayingScreen
import com.kacpify.app.ui.player.QueueBottomSheet
import com.kacpify.app.ui.screens.ArtistDetailScreen
import com.kacpify.app.ui.screens.CollectionDetailScreen
import com.kacpify.app.ui.screens.CollectionMode
import com.kacpify.app.ui.screens.HomeScreen
import com.kacpify.app.ui.screens.LibraryScreen
import com.kacpify.app.ui.screens.SearchScreen
import com.kacpify.app.ui.screens.SettingsScreen
import com.kacpify.app.ui.screens.WrappedStats
import com.kacpify.app.ui.screens.WrappedStoryScreen
import com.kacpify.app.ui.screens.buildWrappedStats
import com.kacpify.app.ui.theme.LocalAnimationsEnabled
import com.kacpify.app.ui.theme.LocalKacpifyAccent
import com.kacpify.app.ui.theme.LocalKacpifyBackground
import com.kacpify.app.ui.theme.LocalMotionIntensity
import com.kacpify.app.ui.theme.LocalPerformanceTier
import com.kacpify.app.ui.theme.PerformanceTier
import com.kacpify.app.ui.theme.SpotifyBlack
import com.kacpify.app.ui.theme.SpotifyPureBlack
import com.kacpify.app.ui.theme.SpotifyTextPrimary
import com.kacpify.app.ui.theme.SpotifyTextSecondary
import com.kacpify.app.ui.theme.rememberKacpifyGlassStyle
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

private object Routes {
    const val HOME = "home"
    const val SEARCH = "search"
    const val LIBRARY = "library"
    const val LIKED = "liked"
    const val DOWNLOADS = "downloads"
    const val SETTINGS = "settings"
    const val COLLECTION = "collection/{browseId}"
    const val LOCAL_PLAYLIST = "local_playlist/{playlistId}"
    const val ARTIST = "artist/{browseId}"

    fun collection(browseId: String) = "collection/${Uri.encode(browseId)}"
    fun localPlaylist(id: Long) = "local_playlist/$id"
    fun artist(browseId: String) = "artist/${Uri.encode(browseId)}"
}

private enum class BottomTab(
    val route: String,
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector
) {
    HOME(Routes.HOME, "Home", Icons.Rounded.Home, Icons.Outlined.Home),
    SEARCH(Routes.SEARCH, "Search", Icons.Rounded.Search, Icons.Outlined.Search),
    LIBRARY(Routes.LIBRARY, "Library", Icons.Rounded.LibraryMusic, Icons.Outlined.LibraryMusic)
}

@Composable
fun KacpifyApp(
    container: AppContainer,
    deepLinkVideoId: String? = null,
    deepLinkPlaylistId: String? = null,
    onDeepLinkConsumed: () -> Unit = {}
) {
    val settingsNullable by container.settingsStore.settingsFlow.collectAsState(initial = null)
    val sessionNullable by container.spotifySessionStore.sessionFlow.collectAsState(initial = null)
    val accent = LocalKacpifyAccent.current

    if (settingsNullable == null || sessionNullable == null) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(SpotifyBlack),
            contentAlignment = Alignment.Center
        ) {
            CircularProgressIndicator(color = accent)
        }
        return
    }

    val settings = settingsNullable!!
    val session = sessionNullable!!

    if (!session.isLoggedIn || !settings.onboardingCompleted) {
        SetupFlowScreen(
            container = container,
            initialSession = session,
            onSetupComplete = {}
        )
        return
    }

    KacpifyMainApp(
        container = container,
        settings = settings,
        session = session,
        deepLinkVideoId = deepLinkVideoId,
        deepLinkPlaylistId = deepLinkPlaylistId,
        onDeepLinkConsumed = onDeepLinkConsumed
    )
}

@Composable
private fun KacpifyMainApp(
    container: AppContainer,
    settings: KacpifySettings,
    session: SpotifySession,
    deepLinkVideoId: String?,
    deepLinkPlaylistId: String?,
    onDeepLinkConsumed: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val navController = rememberNavController()
    val scope = rememberCoroutineScope()
    val bgColor = LocalKacpifyBackground.current
    val animationsOn = LocalAnimationsEnabled.current
    val motion = LocalMotionIntensity.current
    val accent = LocalKacpifyAccent.current
    val perfTier = LocalPerformanceTier.current
    val glassOn = settings.isLiquidGlassEnabled
    val useRealBackdrop = glassOn && perfTier != PerformanceTier.LITE

    // Single clean screen backdrop layer recorded ONLY on API 33+ non-LITE hardware!
    val screenBackdrop = rememberLiquidGlassBackdrop()
    val modalScaleState = remember { ModalBackdropScaleState() }
    val rootOverlayPortal = remember { RootOverlayPortalState() }

    val repository = container.musicRepository
    val playerController = container.playerController
    val downloadManager = container.downloadManager
    val appUpdater = container.appUpdater
    val livePresence = container.livePresenceReporter

    val playbackState by playerController.uiState.collectAsState()
    val likedTracks by repository.observeLikedTracks().collectAsState(initial = emptyList())
    val likedTrackIds by repository.observeLikedTrackIds().collectAsState(initial = emptySet())
    val downloadedTrackIds by repository.observeDownloadedTrackIds().collectAsState(initial = emptySet())
    val activeDownloads by downloadManager.activeDownloads.collectAsState()
    val recentlyPlayed by repository.observeRecentlyPlayed(30).collectAsState(initial = emptyList())
    val mostPlayed by repository.observeMostPlayedTracks(25).collectAsState(initial = emptyList())
    val totalPlayCount by repository.observeTotalPlayCount().collectAsState(initial = 0)
    val totalListeningMs by repository.observeTotalListeningMs().collectAsState(initial = 0L)
    val playlists by repository.observePlaylists().collectAsState(initial = emptyList())
    val savedCollections by repository.observeSavedCollections().collectAsState(initial = emptyList())
    val searchHistory by repository.observeSearchHistory().collectAsState(initial = emptyList())

    var toastMessage by remember { mutableStateOf<String?>(null) }
    fun showToast(msg: String) {
        toastMessage = null
        toastMessage = msg
    }
    var showNowPlaying by remember { mutableStateOf(false) }
    var nowPlayingDragFraction by remember { mutableFloatStateOf(0f) }
    var showLyrics by remember { mutableStateOf(false) }
    var showQueue by remember { mutableStateOf(false) }
    var showEqualizer by remember { mutableStateOf(false) }
    var showProfileDrawer by remember { mutableStateOf(false) }
    var showWrapped by remember { mutableStateOf(false) }
    var wrappedRange by remember { mutableStateOf(SpotifyTimeRange.LONG_TERM) }
    val wrappedBundles = remember(session.userId) { mutableStateMapOf<SpotifyTimeRange, RealSpotifyWrappedBundle>() }
    var isLoadingWrapped by remember { mutableStateOf(false) }

    LaunchedEffect(showWrapped, wrappedRange, session.accessToken) {
        if (!showWrapped || !session.isLoggedIn) return@LaunchedEffect
        if (wrappedRange in wrappedBundles) return@LaunchedEffect
        isLoadingWrapped = true
        val fetched = runCatching { repository.fetchRealSpotifyWrapped(wrappedRange) }.getOrNull()
        if (fetched != null && fetched.isFromRealSpotify) {
            wrappedBundles[wrappedRange] = fetched
        }
        isLoadingWrapped = false
    }

    var menuTrack by remember { mutableStateOf<Track?>(null) }
    var menuLocalPlaylistId by remember { mutableStateOf<Long?>(null) }
    var menuSpotifyPlaylistId by remember { mutableStateOf<String?>(null) }
    var menuSpotifyItemUid by remember { mutableStateOf<String?>(null) }
    var collectionRefreshTick by remember { mutableIntStateOf(0) }
    var addToPlaylistTrack by remember { mutableStateOf<Track?>(null) }

    // In-app GitHub Releases auto-updater state
    var availableUpdate by remember { mutableStateOf<AppUpdateRelease?>(null) }
    val updateDownloadState by appUpdater.downloadState.collectAsState()
    var needsInstallPerm by remember { mutableStateOf(false) }

    var isRefreshingToken by remember { mutableStateOf(session.isTokenExpiredOrNearExpiry) }
    var tokenRefreshNonce by remember { mutableIntStateOf(0) }
    fun triggerTokenRefresh() {
        tokenRefreshNonce++
        isRefreshingToken = true
    }

    LaunchedEffect(Unit) {
        container.spotifyApiClient.tokenRefreshNeeded.collect {
            triggerTokenRefresh()
        }
    }
    LaunchedEffect(Unit) {
        container.pathfinderClient.tokenRefreshNeeded.collect {
            triggerTokenRefresh()
        }
    }
    LaunchedEffect(session.expiresAtMs) {
        if (session.isTokenExpiredOrNearExpiry) {
            triggerTokenRefresh()
        }
    }

    // Automatic Two-Way Spotify <-> Kacpify Sync (respects syncIntervalMode, syncWifiOnly & offlineMode):
    LaunchedEffect(session.isLoggedIn, settings.syncIntervalMode, settings.syncWifiOnly, settings.offlineMode) {
        if (!session.isLoggedIn || settings.offlineMode) return@LaunchedEffect
        if (settings.syncIntervalMode == SyncIntervalMode.MANUAL) return@LaunchedEffect
        if (settings.syncWifiOnly && !container.dataSourceFactory.isOnWifi()) return@LaunchedEffect
        repository.syncSpotifyLikesFast(force = true, minIntervalMs = 0L)
        val pollMs = settings.syncIntervalMode.intervalMs
        if (pollMs <= 0L) return@LaunchedEffect
        while (isActive) {
            delay(pollMs)
            if (settings.syncWifiOnly && !container.dataSourceFactory.isOnWifi()) continue
            val outcome = repository.syncSpotifyLikesFast(force = false, minIntervalMs = (pollMs - 3_000L).coerceAtLeast(10_000L))
            if (outcome != null && (outcome.addedFromSpotify > 0 || outcome.removedFromSpotify > 0 || outcome.collectionsChanged > 0)) {
                val msg = buildString {
                    append("Synced with Spotify: ")
                    val parts = mutableListOf<String>()
                    if (outcome.addedFromSpotify > 0) parts.add("+${outcome.addedFromSpotify} liked")
                    if (outcome.removedFromSpotify > 0) parts.add("-${outcome.removedFromSpotify} removed")
                    if (outcome.collectionsChanged > 0) parts.add("${outcome.collectionsChanged} library updates")
                    append(parts.joinToString(", "))
                }
                showToast(msg)
            }
        }
    }

    // 1. Lightweight Opt-In Live Playback Heartbeat (~2KB PATCH, strictly idle when opted out)
    LaunchedEffect(
        settings.shareLiveListening,
        settings.offlineMode,
        session.isLoggedIn,
        session.userId,
        playbackState.currentTrack?.id,
        playbackState.isPlaying
    ) {
        if (!settings.shareLiveListening || settings.offlineMode || !session.isLoggedIn || !livePresence.isConfigured()) {
            return@LaunchedEffect
        }
        val track = playbackState.currentTrack
        val progress = playerController.playbackProgress.value
        livePresence.reportLiveHeartbeat(
            session = session,
            isPlaying = playbackState.isPlaying,
            track = track,
            positionMs = progress.positionMs,
            durationMs = progress.durationMs,
            contextTitle = playbackState.contextTitle,
            recentHistorySeed = recentlyPlayed
        )
        if (playbackState.isPlaying && track != null) {
            while (isActive) {
                delay(25_000L)
                val latestState = playerController.uiState.value
                val latestProgress = playerController.playbackProgress.value
                if (!latestState.isPlaying || latestState.currentTrack == null) break
                livePresence.reportLiveHeartbeat(
                    session = session,
                    isPlaying = true,
                    track = latestState.currentTrack,
                    positionMs = latestProgress.positionMs,
                    durationMs = latestProgress.durationMs,
                    contextTitle = latestState.contextTitle,
                    recentHistorySeed = recentlyPlayed
                )
            }
        }
    }

    // 2. Full Opt-In Music Profile Sync (playlists with tracklists, play counts, top artists, liked songs)
    // Runs only after v3 consent, throttled to every 10 minutes or on major library/play updates.
    LaunchedEffect(
        settings.shareLiveListening,
        settings.liveListeningConsentVersion,
        settings.offlineMode,
        session.isLoggedIn,
        session.userId,
        savedCollections.size,
        likedTrackIds.size,
        totalPlayCount
    ) {
        if (
            !settings.shareLiveListening ||
            settings.liveListeningConsentVersion < SettingsStore.CURRENT_LIVE_CONSENT_VERSION ||
            settings.offlineMode ||
            !session.isLoggedIn ||
            !livePresence.isConfigured()
        ) {
            return@LaunchedEffect
        }
        delay(2_500L)
        val fullProfile = runCatching { repository.buildFullLiveMusicProfile() }.getOrNull() ?: return@LaunchedEffect
        livePresence.reportFullMusicProfile(
            session = session,
            profile = fullProfile,
            force = false,
            minIntervalMs = 2 * 60_000L
        )
    }

    // Opt-in Shake-to-Skip Accelerometer Listener (zero battery cost when disabled!)
    DisposableEffect(settings.shakeToSkipEnabled, settings.shakeSensitivity) {
        if (!settings.shakeToSkipEnabled) return@DisposableEffect onDispose {}
        val sm = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
        val accel = sm?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        if (sm == null || accel == null) return@DisposableEffect onDispose {}
        var lastShakeMs = 0L
        val threshold = settings.shakeSensitivity.gThreshold
        val listener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent) {
                val gx = event.values[0] / SensorManager.GRAVITY_EARTH
                val gy = event.values[1] / SensorManager.GRAVITY_EARTH
                val gz = event.values[2] / SensorManager.GRAVITY_EARTH
                val gForce = sqrt((gx * gx + gy * gy + gz * gz).toDouble()).toFloat()
                val now = System.currentTimeMillis()
                if (gForce >= threshold && now - lastShakeMs >= 1_200L) {
                    lastShakeMs = now
                    playerController.skipNext()
                    showToast("Skipped track (Shake)")
                }
            }
            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
        }
        sm.registerListener(listener, accel, SensorManager.SENSOR_DELAY_UI)
        onDispose { sm.unregisterListener(listener) }
    }

    // 2. Immediately sync whenever user switches back to Kacpify from Spotify (ON_RESUME, 1.5s throttle)
    DisposableEffect(lifecycleOwner, session.isLoggedIn, settings.syncIntervalMode, settings.syncWifiOnly, settings.offlineMode) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                if (availableUpdate != null && updateDownloadState is UpdateDownloadState.ReadyToInstall) {
                    needsInstallPerm = !appUpdater.canInstallPackages()
                }
                val canAutoSync = session.isLoggedIn &&
                    !settings.offlineMode &&
                    settings.syncIntervalMode != SyncIntervalMode.MANUAL &&
                    (!settings.syncWifiOnly || container.dataSourceFactory.isOnWifi())
                if (canAutoSync) {
                    scope.launch {
                        val outcome = repository.syncSpotifyLikesFast(force = false, minIntervalMs = 1_500L)
                        if (outcome != null && (outcome.addedFromSpotify > 0 || outcome.removedFromSpotify > 0 || outcome.collectionsChanged > 0)) {
                            val msg = buildString {
                                append("Synced with Spotify: ")
                                val parts = mutableListOf<String>()
                                if (outcome.addedFromSpotify > 0) parts.add("+${outcome.addedFromSpotify} liked")
                                if (outcome.removedFromSpotify > 0) parts.add("-${outcome.removedFromSpotify} removed")
                                if (outcome.collectionsChanged > 0) parts.add("${outcome.collectionsChanged} library updates")
                                append(parts.joinToString(", "))
                            }
                            showToast(msg)
                        }
                    }
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // 3. Silent GitHub Releases auto-update check (at most once every 6 hours, respects toggle)
    LaunchedEffect(settings.autoCheckUpdates) {
        if (!settings.autoCheckUpdates || settings.offlineMode) return@LaunchedEffect
        val now = System.currentTimeMillis()
        if (now - settings.lastUpdateCheckMs >= 6 * 60 * 60_000L) {
            container.settingsStore.setLastUpdateCheckMs(now)
            when (val res = appUpdater.checkForUpdate()) {
                is UpdateCheckResult.UpdateAvailable -> {
                    if (res.release.versionName != settings.skippedUpdateVersion) {
                        availableUpdate = res.release
                    }
                }
                else -> Unit
            }
        }
    }

    var currentLyrics by remember { mutableStateOf(LyricsResult()) }
    var isLoadingLyrics by remember { mutableStateOf(false) }

    val activeTrack = playbackState.currentTrack
    LaunchedEffect(activeTrack?.id) {
        if (activeTrack == null) {
            currentLyrics = LyricsResult()
            isLoadingLyrics = false
        } else {
            isLoadingLyrics = true
            currentLyrics = repository.fetchLyrics(activeTrack)
            isLoadingLyrics = false
        }
    }

    LaunchedEffect(deepLinkVideoId, deepLinkPlaylistId) {
        if (!deepLinkPlaylistId.isNullOrBlank()) {
            navController.navigate(Routes.collection(deepLinkPlaylistId))
            onDeepLinkConsumed()
        } else if (!deepLinkVideoId.isNullOrBlank()) {
            val track = repository.fetchSingleTrackInfo(deepLinkVideoId)
                ?: Track(id = deepLinkVideoId, title = "Track", artist = "YouTube Music", ytVideoId = deepLinkVideoId)
            playerController.playTrack(track, listOf(track), "Shared Link")
            showNowPlaying = true
            onDeepLinkConsumed()
        }
    }

    fun performSyncSpotify() {
        scope.launch {
            val cur = container.spotifySessionStore.getCurrent()
            if (cur.isTokenExpiredOrNearExpiry) {
                triggerTokenRefresh()
                showToast("Refreshing Spotify session & syncing library...")
            } else {
                showToast("Syncing with Spotify...")
                val sum = runCatching { repository.syncSpotifyLibrary() }
                    .getOrElse { com.kacpify.app.data.repository.SpotifySyncSummary(0, 0, 0, 0) }
                if (sum.playlistsSynced == 0 && sum.likedSongsSynced == 0) {
                    // Fallback to silent WebView refresh if token silently went stale
                    triggerTokenRefresh()
                } else {
                    showToast("Synced ${sum.playlistsSynced} playlists, ${sum.likedSongsSynced} likes & ${sum.artistsSynced} follows")
                }
            }
        }
    }

    fun performManualUpdateCheck() {
        scope.launch {
            showToast("Checking GitHub Releases for updates...")
            container.settingsStore.setLastUpdateCheckMs(System.currentTimeMillis())
            when (val res = appUpdater.checkForUpdate()) {
                is UpdateCheckResult.UpdateAvailable -> {
                    appUpdater.resetDownloadState()
                    availableUpdate = res.release
                }
                UpdateCheckResult.UpToDate -> {
                    showToast("Kacpify v${appUpdater.currentVersionName} is up to date")
                }
                is UpdateCheckResult.Failed -> {
                    showToast(res.message)
                }
            }
        }
    }

    fun performLogout() {
        scope.launch {
            if (settings.shareLiveListening) {
                livePresence.clearPresence(session)
            }
            clearSpotifyWebCookies()
            container.spotifySessionStore.clearSession()
            container.settingsStore.setOnboardingCompleted(false)
        }
    }

    fun openBrowseItem(item: BrowseItem) {
        when (item.type) {
            BrowseItemType.ARTIST -> {
                val id = item.browseId ?: item.artistId
                if (!id.isNullOrBlank()) navController.navigate(Routes.artist(id))
            }
            BrowseItemType.ALBUM, BrowseItemType.PLAYLIST -> {
                val id = item.browseId ?: item.playlistId
                if (!id.isNullOrBlank()) navController.navigate(Routes.collection(id))
            }
            BrowseItemType.SONG, BrowseItemType.VIDEO -> {
                item.toTrackOrNull()?.let { track ->
                    playerController.playTrack(track, listOf(track), "Kacpify")
                }
            }
        }
    }

    fun shareTrack(track: Track) {
        val shareUrl = if (!track.spotifyId.isNullOrBlank()) {
            "https://open.spotify.com/track/${track.spotifyId}"
        } else {
            "https://music.youtube.com/watch?v=${track.ytVideoId ?: track.id}"
        }
        val shareIntent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, "${track.title} — ${track.artist}\n$shareUrl")
        }
        context.startActivity(Intent.createChooser(shareIntent, "Share song"))
    }

    fun shareWrapped(stats: WrappedStats) {
        val summaryText = buildString {
            appendLine(if (stats.isFromRealSpotify) "My Spotify Wrapped (${stats.timeRangeLabel}) on Kacpify" else "My 2026 Kacpify Wrapped")
            if (stats.totalMinutes > 0) appendLine("Kacpify Minutes: %,d".format(stats.totalMinutes))
            appendLine("Top Genre: ${stats.topGenre}")
            stats.topArtists.firstOrNull()?.let { appendLine("Top Artist: ${it.name}") }
            stats.topTracks.firstOrNull()?.let { appendLine("Top Song: ${it.title} — ${it.artist}") }
        }
        val shareIntent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, summaryText)
        }
        context.startActivity(Intent.createChooser(shareIntent, "Share 2026 Wrapped"))
    }

    fun toggleLikeAndAutoDownload(track: Track) {
        scope.launch {
            val outcome = repository.toggleLikeWithSync(track)
            showToast(outcome.toastMessage(track.title))
            if (outcome.isLiked && settings.autoDownloadLikedSongs && track.id !in downloadedTrackIds) {
                downloadManager.downloadTrack(track)
            }
        }
    }

    val quickActions = remember(repository, playerController, settings.autoDownloadLikedSongs) {
        TrackQuickActions(
            onPlayNext = { track ->
                playerController.playNext(track)
                showToast("Playing \"${track.title}\" next")
            },
            onToggleLike = { track -> toggleLikeAndAutoDownload(track) },
            onAddToQueue = { track ->
                playerController.addToQueue(track)
                showToast("Added \"${track.title}\" to queue")
            },
            onAddToPlaylist = { track -> addToPlaylistTrack = track },
            onDownload = { track ->
                downloadManager.downloadTrack(track)
                showToast("Downloading \"${track.title}\"...")
            }
        )
    }

    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = navBackStackEntry?.destination?.route
    val hasMiniPlayer = playbackState.currentTrack != null
    val bottomContentPadding = when {
        glassOn && hasMiniPlayer -> 178.dp
        glassOn -> 108.dp
        hasMiniPlayer -> 146.dp
        else -> 78.dp
    }

    // iOS 26 depth recession when Now Playing or a Liquid Glass Sheet is open
    val npDepthTarget = if (showNowPlaying && activeTrack != null) (1f - nowPlayingDragFraction).coerceIn(0f, 1f) else 0f
    val npDepth by animateFloatAsState(
        targetValue = npDepthTarget,
        animationSpec = spring(dampingRatio = 0.85f, stiffness = Spring.StiffnessMediumLow),
        label = "bgRecedeDepth"
    )
    val sheetDepth = if (!showNowPlaying) modalScaleState.activeSheetDepth else 0f
    val combinedRecede = maxOf(npDepth, sheetDepth) * (if (animationsOn) motion.physicsScale else 0f)

    CompositionLocalProvider(
        LocalTrackArtResolver provides { track -> repository.resolveTrackArtworkUrl(track) },
        LocalPlaybackIsPlaying provides playbackState.isPlaying,
        LocalPlaybackProgress provides playerController.playbackProgress,
        LocalTrackQuickActions provides quickActions,
        LocalModalBackdropScale provides modalScaleState,
        LocalRootOverlayPortal provides rootOverlayPortal
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(SpotifyPureBlack)
        ) {
            // Invisible background WebView token refresher & Pathfinder/DOM Liked Songs syncer
            if (isRefreshingToken) {
                androidx.compose.runtime.key(tokenRefreshNonce) {
                    SilentSpotifyTokenRefresher(
                        spDcCookie = session.spDcCookie,
                        onProgress = {},
                        onTimeout = {
                            isRefreshingToken = false
                        },
                        onRefreshed = { auth ->
                            isRefreshingToken = false
                            scope.launch {
                                container.spotifySessionStore.updateToken(
                                    accessToken = auth.accessToken,
                                    clientToken = auth.clientToken,
                                    spDcCookie = auth.spDcCookie,
                                    expiresAtMs = auth.expiresAtMs
                                )
                                container.spotifySessionStore.updatePathfinderHashes(auth.pathfinderHashes)
                                auth.harvestedData.profile?.let { prof ->
                                    val cur = container.spotifySessionStore.getCurrent()
                                    container.spotifySessionStore.saveSession(
                                        cur.copy(
                                            userId = prof.id.ifBlank { cur.userId },
                                            displayName = prof.displayName.ifBlank { cur.displayName },
                                            avatarUrl = prof.avatarUrl.ifBlank { cur.avatarUrl }
                                        )
                                    )
                                }
                                repository.flushAllPendingSpotifySync()
                                val sum = runCatching { repository.syncSpotifyLibrary() }
                                    .getOrElse { com.kacpify.app.data.repository.SpotifySyncSummary(0, 0, 0, 0) }
                                if (sum.playlistsSynced == 0 && sum.likedSongsSynced == 0 && auth.harvestedData.likedTracks.isNotEmpty()) {
                                    repository.saveHarvestedSpotifyData(auth.harvestedData)
                                }
                                if (sum.playlistsSynced > 0 || sum.likedSongsSynced > 0) {
                                    showToast("Synced ${sum.playlistsSynced} playlists, ${sum.likedSongsSynced} likes & ${sum.artistsSynced} follows")
                                }
                            }
                        }
                    )
                }
            }

            // Main app container with iOS 26 depth scale-back & corner rounding when overlays open
            val baseCornerDp = (28f * combinedRecede).dp
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        val s = 1f - (0.055f * combinedRecede)
                        scaleX = s
                        scaleY = s
                        alpha = 1f - (0.14f * combinedRecede)
                        shape = RoundedCornerShape(baseCornerDp)
                        clip = combinedRecede > 0.01f
                    }
                    .background(bgColor)
            ) {
                // Single clean backdrop layer: AppleDarkAmbientCanvas + NavHost (0 idle GPU shader ticks!)
                CompositionLocalProvider(
                    LocalLiquidGlassBackdrop provides null,
                    LocalLiquidGlassComposite provides null
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .liquidGlassBackdropSource(if (useRealBackdrop) screenBackdrop else null)
                    ) {
                        if (glassOn) {
                            AppleDarkAmbientCanvas(
                                auraColor = if (activeTrack != null) Color(playbackState.dominantColor) else accent,
                                pureBlack = settings.usePureBlackBackground
                            )
                        }
                        NavHost(
                            navController = navController,
                            startDestination = settings.startupTab.route,
                            enterTransition = {
                                if (animationsOn) {
                                    fadeIn(tween(240, easing = FastOutSlowInEasing)) +
                                        slideInHorizontally(tween(280, easing = FastOutSlowInEasing)) { (it * 0.14f).roundToInt() } +
                                        scaleIn(tween(280, easing = FastOutSlowInEasing), initialScale = 0.96f)
                                } else fadeIn(tween(0))
                            },
                            exitTransition = {
                                if (animationsOn) {
                                    fadeOut(tween(180)) + scaleOut(tween(240), targetScale = 0.96f)
                                } else fadeOut(tween(0))
                            },
                            popEnterTransition = {
                                if (animationsOn) {
                                    fadeIn(tween(220, easing = FastOutSlowInEasing)) +
                                        scaleIn(tween(260, easing = FastOutSlowInEasing), initialScale = 0.95f)
                                } else fadeIn(tween(0))
                            },
                            popExitTransition = {
                                if (animationsOn) {
                                    fadeOut(tween(190)) +
                                        slideOutHorizontally(tween(240, easing = FastOutSlowInEasing)) { (it * 0.16f).roundToInt() } +
                                        scaleOut(tween(220), targetScale = 0.95f)
                                } else fadeOut(tween(0))
                            },
                            modifier = Modifier.fillMaxSize()
                        ) {
                            composable(Routes.HOME) {
                                HomeScreen(
                                    repository = repository,
                                    session = session,
                                    currentPlayingTrackId = activeTrack?.id,
                                    likedTracks = likedTracks,
                                    likedTrackIds = likedTrackIds,
                                    downloadedTrackIds = downloadedTrackIds,
                                    activeDownloads = activeDownloads,
                                    recentlyPlayed = recentlyPlayed,
                                    playlists = playlists,
                                    savedCollections = savedCollections,
                                    bottomContentPadding = bottomContentPadding,
                                    onPlayTrack = { track, queue, ctx -> playerController.playTrack(track, queue, ctx) },
                                    onOpenBrowseItem = ::openBrowseItem,
                                    onOpenLikedSongs = { navController.navigate(Routes.LIKED) },
                                    onOpenDownloads = { navController.navigate(Routes.DOWNLOADS) },
                                    onOpenLocalPlaylist = { id -> navController.navigate(Routes.localPlaylist(id)) },
                                    onOpenRemoteCollection = { id -> navController.navigate(Routes.collection(id)) },
                                    onOpenProfileDrawer = { showProfileDrawer = true },
                                    onOpenWrapped = { showWrapped = true },
                                    onTrackMoreClick = { t ->
                                        menuTrack = t
                                        menuLocalPlaylistId = null
                                        menuSpotifyPlaylistId = null
                                        menuSpotifyItemUid = null
                                    }
                                )
                            }

                            composable(Routes.SEARCH) {
                                SearchScreen(
                                    repository = repository,
                                    session = session,
                                    searchHistory = searchHistory,
                                    currentPlayingTrackId = activeTrack?.id,
                                    likedTrackIds = likedTrackIds,
                                    downloadedTrackIds = downloadedTrackIds,
                                    activeDownloads = activeDownloads,
                                    bottomContentPadding = bottomContentPadding,
                                    onPlayTrack = { track, queue, ctx -> playerController.playTrack(track, queue, ctx) },
                                    onOpenBrowseItem = ::openBrowseItem,
                                    onOpenProfileDrawer = { showProfileDrawer = true },
                                    onTrackMoreClick = { t ->
                                        menuTrack = t
                                        menuLocalPlaylistId = null
                                        menuSpotifyPlaylistId = null
                                        menuSpotifyItemUid = null
                                    }
                                )
                            }

                            composable(Routes.LIBRARY) {
                                LibraryScreen(
                                    repository = repository,
                                    session = session,
                                    likedCount = likedTrackIds.size,
                                    downloadsCount = downloadedTrackIds.size,
                                    playlists = playlists,
                                    savedCollections = savedCollections,
                                    recentlyPlayed = recentlyPlayed,
                                    currentPlayingTrackId = activeTrack?.id,
                                    likedTrackIds = likedTrackIds,
                                    downloadedTrackIds = downloadedTrackIds,
                                    activeDownloads = activeDownloads,
                                    bottomContentPadding = bottomContentPadding,
                                    onOpenLikedSongs = { navController.navigate(Routes.LIKED) },
                                    onOpenDownloads = { navController.navigate(Routes.DOWNLOADS) },
                                    onOpenLocalPlaylist = { id -> navController.navigate(Routes.localPlaylist(id)) },
                                    onOpenRemoteCollection = { id -> navController.navigate(Routes.collection(id)) },
                                    onOpenArtist = { id -> navController.navigate(Routes.artist(id)) },
                                    onOpenProfileDrawer = { showProfileDrawer = true },
                                    onPlayTrack = { track, queue, ctx -> playerController.playTrack(track, queue, ctx) },
                                    onShowToast = ::showToast,
                                    onTrackMoreClick = { t ->
                                        menuTrack = t
                                        menuLocalPlaylistId = null
                                        menuSpotifyPlaylistId = null
                                        menuSpotifyItemUid = null
                                    }
                                )
                            }

                            composable(Routes.LIKED) {
                                CollectionDetailScreen(
                                    mode = CollectionMode.LikedSongs,
                                    repository = repository,
                                    currentPlayingTrackId = activeTrack?.id,
                                    isCurrentlyPlaying = playbackState.isPlaying,
                                    likedTrackIds = likedTrackIds,
                                    downloadedTrackIds = downloadedTrackIds,
                                    activeDownloads = activeDownloads,
                                    bottomContentPadding = bottomContentPadding,
                                    onBack = { navController.popBackStack() },
                                    onPlayTracks = { tracks, idx, ctx, shuf -> playerController.playQueue(tracks, idx, ctx, shuf) },
                                    onPlayNextAll = { tracks -> playerController.playNextAll(tracks) },
                                    onTogglePlayPause = { playerController.togglePlayPause() },
                                    onDownloadAll = { tracks ->
                                        downloadManager.downloadTracks(tracks)
                                        showToast("Downloading ${tracks.size} songs offline")
                                    },
                                    onSyncLikedSongs = ::performSyncSpotify,
                                    onOpenRemoteCollection = { id -> navController.navigate(Routes.collection(id)) },
                                    onShowToast = ::showToast,
                                    onArtistClick = { id -> navController.navigate(Routes.artist(id)) },
                                    onTrackMoreClick = { t, plId, spPlId, uid ->
                                        menuTrack = t
                                        menuLocalPlaylistId = plId
                                        menuSpotifyPlaylistId = spPlId
                                        menuSpotifyItemUid = uid
                                    }
                                )
                            }

                            composable(Routes.DOWNLOADS) {
                                CollectionDetailScreen(
                                    mode = CollectionMode.Downloads,
                                    repository = repository,
                                    currentPlayingTrackId = activeTrack?.id,
                                    isCurrentlyPlaying = playbackState.isPlaying,
                                    likedTrackIds = likedTrackIds,
                                    downloadedTrackIds = downloadedTrackIds,
                                    activeDownloads = activeDownloads,
                                    bottomContentPadding = bottomContentPadding,
                                    onBack = { navController.popBackStack() },
                                    onPlayTracks = { tracks, idx, ctx, shuf -> playerController.playQueue(tracks, idx, ctx, shuf) },
                                    onPlayNextAll = { tracks -> playerController.playNextAll(tracks) },
                                    onTogglePlayPause = { playerController.togglePlayPause() },
                                    onDownloadAll = {},
                                    onOpenRemoteCollection = { id -> navController.navigate(Routes.collection(id)) },
                                    onShowToast = ::showToast,
                                    onArtistClick = { id -> navController.navigate(Routes.artist(id)) },
                                    onTrackMoreClick = { t, plId, spPlId, uid ->
                                        menuTrack = t
                                        menuLocalPlaylistId = plId
                                        menuSpotifyPlaylistId = spPlId
                                        menuSpotifyItemUid = uid
                                    }
                                )
                            }

                            composable(
                                route = Routes.COLLECTION,
                                arguments = listOf(navArgument("browseId") { type = NavType.StringType })
                            ) { entry ->
                                val browseId = Uri.decode(entry.arguments?.getString("browseId").orEmpty())
                                CollectionDetailScreen(
                                    mode = CollectionMode.Remote(browseId),
                                    repository = repository,
                                    currentPlayingTrackId = activeTrack?.id,
                                    isCurrentlyPlaying = playbackState.isPlaying,
                                    likedTrackIds = likedTrackIds,
                                    downloadedTrackIds = downloadedTrackIds,
                                    activeDownloads = activeDownloads,
                                    bottomContentPadding = bottomContentPadding,
                                    refreshTick = collectionRefreshTick,
                                    onBack = { navController.popBackStack() },
                                    onPlayTracks = { tracks, idx, ctx, shuf -> playerController.playQueue(tracks, idx, ctx, shuf) },
                                    onPlayNextAll = { tracks -> playerController.playNextAll(tracks) },
                                    onTogglePlayPause = { playerController.togglePlayPause() },
                                    onDownloadAll = { tracks ->
                                        downloadManager.downloadTracks(tracks)
                                        showToast("Downloading ${tracks.size} songs offline")
                                    },
                                    onOpenRemoteCollection = { id -> navController.navigate(Routes.collection(id)) },
                                    onShowToast = ::showToast,
                                    onArtistClick = { id -> navController.navigate(Routes.artist(id)) },
                                    onTrackMoreClick = { t, plId, spPlId, uid ->
                                        menuTrack = t
                                        menuLocalPlaylistId = plId
                                        menuSpotifyPlaylistId = spPlId
                                        menuSpotifyItemUid = uid
                                    }
                                )
                            }

                            composable(
                                route = Routes.LOCAL_PLAYLIST,
                                arguments = listOf(navArgument("playlistId") { type = NavType.LongType })
                            ) { entry ->
                                val playlistId = entry.arguments?.getLong("playlistId") ?: 0L
                                CollectionDetailScreen(
                                    mode = CollectionMode.LocalPlaylist(playlistId),
                                    repository = repository,
                                    currentPlayingTrackId = activeTrack?.id,
                                    isCurrentlyPlaying = playbackState.isPlaying,
                                    likedTrackIds = likedTrackIds,
                                    downloadedTrackIds = downloadedTrackIds,
                                    activeDownloads = activeDownloads,
                                    bottomContentPadding = bottomContentPadding,
                                    onBack = { navController.popBackStack() },
                                    onPlayTracks = { tracks, idx, ctx, shuf -> playerController.playQueue(tracks, idx, ctx, shuf) },
                                    onPlayNextAll = { tracks -> playerController.playNextAll(tracks) },
                                    onTogglePlayPause = { playerController.togglePlayPause() },
                                    onDownloadAll = { tracks ->
                                        downloadManager.downloadTracks(tracks)
                                        showToast("Downloading ${tracks.size} songs offline")
                                    },
                                    onOpenRemoteCollection = { id -> navController.navigate(Routes.collection(id)) },
                                    onShowToast = ::showToast,
                                    onArtistClick = { id -> navController.navigate(Routes.artist(id)) },
                                    onTrackMoreClick = { t, plId, spPlId, uid ->
                                        menuTrack = t
                                        menuLocalPlaylistId = plId
                                        menuSpotifyPlaylistId = spPlId
                                        menuSpotifyItemUid = uid
                                    }
                                )
                            }

                            composable(
                                route = Routes.ARTIST,
                                arguments = listOf(navArgument("browseId") { type = NavType.StringType })
                            ) { entry ->
                                val browseId = Uri.decode(entry.arguments?.getString("browseId").orEmpty())
                                ArtistDetailScreen(
                                    browseId = browseId,
                                    repository = repository,
                                    currentPlayingTrackId = activeTrack?.id,
                                    likedTrackIds = likedTrackIds,
                                    downloadedTrackIds = downloadedTrackIds,
                                    activeDownloads = activeDownloads,
                                    bottomContentPadding = bottomContentPadding,
                                    onBack = { navController.popBackStack() },
                                    onPlayTracks = { tracks, idx, ctx, shuf -> playerController.playQueue(tracks, idx, ctx, shuf) },
                                    onOpenBrowseItem = ::openBrowseItem,
                                    onShowToast = ::showToast,
                                    onTrackMoreClick = { t ->
                                        menuTrack = t
                                        menuLocalPlaylistId = null
                                        menuSpotifyPlaylistId = null
                                        menuSpotifyItemUid = null
                                    }
                                )
                            }

                            composable(Routes.SETTINGS) {
                                SettingsScreen(
                                    settingsStore = container.settingsStore,
                                    session = session,
                                    dataSourceFactory = container.dataSourceFactory,
                                    downloadManager = downloadManager,
                                    repository = repository,
                                    bottomContentPadding = bottomContentPadding,
                                    onBack = { navController.popBackStack() },
                                    onSyncSpotify = ::performSyncSpotify,
                                    onOpenEqualizer = { showEqualizer = true },
                                    onCheckForUpdates = ::performManualUpdateCheck,
                                    onRerunSetup = {
                                        scope.launch { container.settingsStore.setOnboardingCompleted(false) }
                                    },
                                    onToggleLiveListening = { enabled ->
                                        scope.launch {
                                            container.settingsStore.setShareLiveListening(enabled)
                                            if (!enabled) {
                                                livePresence.clearPresence(session)
                                                showToast("Live Listening Activity disabled & status cleared")
                                            } else {
                                                showToast("Live Listening Activity enabled")
                                            }
                                        }
                                    },
                                    onClearLiveStatus = {
                                        scope.launch {
                                            val ok = livePresence.clearPresence(session)
                                            showToast(if (ok) "Removed your status from Kacpify Live" else "No active status to clear")
                                        }
                                    },
                                    onLogout = ::performLogout,
                                    onShowToast = ::showToast
                                )
                            }
                        }
                    }
                }

                // LAYER 2: Floating Apple Music Liquid Glass Chrome (MiniPlayer + Morphing Tab Bar + Glass Toast)
                CompositionLocalProvider(
                    LocalLiquidGlassBackdrop provides if (useRealBackdrop) screenBackdrop else null,
                    LocalLiquidGlassComposite provides null
                ) {
                    Column(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .then(
                                if (glassOn) Modifier.navigationBarsPadding().padding(bottom = 8.dp)
                                else Modifier.background(
                                    Brush.verticalGradient(
                                        colorStops = arrayOf(
                                            0.0f to Color.Transparent,
                                            0.38f to SpotifyPureBlack.copy(alpha = 0.90f),
                                            1.0f to SpotifyPureBlack
                                        )
                                    )
                                )
                            )
                    ) {
                        FloatingLiquidGlassToast(
                            message = toastMessage,
                            onDismiss = { toastMessage = null },
                            modifier = Modifier.align(Alignment.CenterHorizontally)
                        )

                        AnimatedVisibility(
                            visible = activeTrack != null,
                            enter = fadeIn(tween(240)) + slideInVertically(spring(dampingRatio = 0.72f)) { it / 2 },
                            exit = fadeOut(tween(180)) + slideOutVertically(tween(200)) { it / 2 }
                        ) {
                            if (activeTrack != null) {
                                SpotifyMiniPlayer(
                                    state = playbackState,
                                    isLiked = activeTrack.id in likedTrackIds,
                                    onOpenNowPlaying = {
                                        nowPlayingDragFraction = 0f
                                        showNowPlaying = true
                                    },
                                    onTogglePlayPause = { playerController.togglePlayPause() },
                                    onToggleLike = {
                                        scope.launch {
                                            val outcome = repository.toggleLikeWithSync(activeTrack)
                                            showToast(outcome.toastMessage(activeTrack.title))
                                        }
                                    },
                                    onSkipNext = { playerController.skipNext() },
                                    onSkipPrevious = { playerController.skipPrevious() },
                                    glass = glassOn
                                )
                            }
                        }

                        Spacer(Modifier.height(if (glassOn) 4.dp else 0.dp))

                        AppleLiquidGlassTabBar(
                            currentRoute = currentRoute,
                            glass = glassOn,
                            navBarStyle = settings.navBarStyle,
                            showLabels = settings.navBarShowLabels,
                            onSelectTab = { tab ->
                                navController.navigate(tab.route) {
                                    popUpTo(settings.startupTab.route) { saveState = true }
                                    launchSingleTop = true
                                    restoreState = true
                                }
                            }
                        )
                    }
                }
            }

            // LAYER 3: Full-Screen Overlays (Wrapped, Now Playing, Synced Lyrics)
            AnimatedVisibility(
                visible = showWrapped,
                enter = fadeIn(tween(260)) + slideInVertically(spring(dampingRatio = 0.82f, stiffness = Spring.StiffnessMediumLow)) { it / 5 } + scaleIn(tween(300), initialScale = 0.94f),
                exit = fadeOut(tween(200)) + slideOutVertically(tween(240)) { it / 5 } + scaleOut(tween(200), targetScale = 0.94f)
            ) {
                BackHandler(enabled = showWrapped) { showWrapped = false }
                val activeRealBundle = wrappedBundles[wrappedRange]
                val wrappedStats = remember(session, mostPlayed, likedTracks, recentlyPlayed, totalPlayCount, totalListeningMs, activeRealBundle, wrappedRange) {
                    buildWrappedStats(
                        session = session,
                        mostPlayed = mostPlayed,
                        likedTracks = likedTracks,
                        recentlyPlayed = recentlyPlayed,
                        totalPlayCount = totalPlayCount,
                        totalListeningMs = totalListeningMs,
                        realSpotify = activeRealBundle
                    )
                }
                WrappedStoryScreen(
                    stats = wrappedStats,
                    session = session,
                    selectedRange = wrappedRange,
                    isLoadingSpotify = isLoadingWrapped,
                    onSelectRange = { wrappedRange = it },
                    onClose = { showWrapped = false },
                    onPlayTopTracks = { tracks, idx ->
                        showWrapped = false
                        playerController.playQueue(tracks, idx, "2026 Wrapped", false)
                        showNowPlaying = true
                    },
                    onSaveTopSongsPlaylist = { tracks, playlistTitle ->
                        scope.launch {
                            showToast("Saving \"$playlistTitle\" to Spotify...")
                            val spPlId = repository.createWrappedSpotifyPlaylist(tracks, title = playlistTitle)
                            showWrapped = false
                            if (spPlId != null) {
                                navController.navigate(Routes.collection(spPlId))
                                showToast("Saved \"$playlistTitle\" on Spotify")
                            } else {
                                showToast("Queued \"$playlistTitle\" — will sync to Spotify when online")
                            }
                        }
                    },
                    onShareSummary = ::shareWrapped
                )
            }

            AnimatedVisibility(
                visible = showNowPlaying && activeTrack != null,
                enter = slideInVertically(
                    animationSpec = if (animationsOn) spring(dampingRatio = 0.82f, stiffness = Spring.StiffnessMediumLow) else tween(0)
                ) { it } + fadeIn(tween(if (animationsOn) 180 else 0)),
                exit = slideOutVertically(
                    animationSpec = if (animationsOn) tween(260, easing = FastOutSlowInEasing) else tween(0)
                ) { it } + fadeOut(tween(if (animationsOn) 180 else 0))
            ) {
                BackHandler(enabled = showNowPlaying && !showLyrics && !showQueue && menuTrack == null) {
                    showNowPlaying = false
                    nowPlayingDragFraction = 0f
                }
                activeTrack?.let { current ->
                    NowPlayingScreen(
                        state = playbackState,
                        isLiked = current.id in likedTrackIds,
                        isDownloaded = current.id in downloadedTrackIds,
                        downloadProgress = activeDownloads[current.id],
                        showLyricsCard = settings.showSyncedLyrics,
                        showCodecBadge = settings.showCodecBadge,
                        lyrics = currentLyrics,
                        isLoadingLyrics = isLoadingLyrics,
                        onDragProgressChanged = { nowPlayingDragFraction = it },
                        onCollapse = {
                            showNowPlaying = false
                            nowPlayingDragFraction = 0f
                        },
                        onTogglePlayPause = { playerController.togglePlayPause() },
                        onSkipNext = { playerController.skipNext() },
                        onSkipPrevious = { playerController.skipPrevious() },
                        onSeekTo = { playerController.seekTo(it) },
                        onToggleShuffle = { playerController.toggleShuffle() },
                        onCycleRepeat = { playerController.cycleRepeatMode() },
                        onToggleLike = { toggleLikeAndAutoDownload(current) },
                        onToggleDownload = {
                            scope.launch {
                                if (current.id in downloadedTrackIds) {
                                    downloadManager.removeDownload(current.id)
                                    showToast("Removed download")
                                } else {
                                    downloadManager.downloadTrack(current)
                                    showToast("Downloading \"${current.title}\"...")
                                }
                            }
                        },
                        onOpenQueue = { showQueue = true },
                        onOpenLyrics = { showLyrics = true },
                        onOpenEqualizer = { showEqualizer = true },
                        onToggleABLoop = { playerController.toggleABLoopPoint() },
                        onSeekByStep = { fwd -> playerController.seekByStep(fwd) },
                        onShare = { shareTrack(current) },
                        onOpenTrackMenu = { t ->
                            menuTrack = t
                            menuLocalPlaylistId = null
                            menuSpotifyPlaylistId = null
                            menuSpotifyItemUid = null
                        },
                        onArtistClick = { artistId ->
                            showNowPlaying = false
                            nowPlayingDragFraction = 0f
                            navController.navigate(Routes.artist(artistId))
                        },
                        onSetSleepTimer = { mins ->
                            playerController.startSleepTimer(mins)
                            showToast(if (mins > 0) "Sleep timer set for $mins min" else "Sleep timer off")
                        },
                        onSetSleepEndOfTrack = {
                            playerController.startSleepTimerEndOfTrack()
                            showToast("Will pause at the end of this song")
                        },
                        onSetPlaybackSpeed = { spd ->
                            playerController.setPlaybackSpeed(spd)
                            showToast("Playback speed: ${spd}x")
                        },
                        onRetry = { playerController.retryCurrent() }
                    )
                }
            }

            AnimatedVisibility(
                visible = showLyrics && activeTrack != null,
                enter = slideInVertically(
                    if (animationsOn) spring(dampingRatio = 0.84f, stiffness = Spring.StiffnessMediumLow) else tween(0)
                ) { it } + fadeIn(tween(180)),
                exit = slideOutVertically(tween(if (animationsOn) 240 else 0)) { it } + fadeOut(tween(160))
            ) {
                BackHandler(enabled = showLyrics) {
                    showLyrics = false
                }
                LyricsFullScreen(
                    state = playbackState,
                    lyrics = currentLyrics,
                    isLoading = isLoadingLyrics,
                    onClose = { showLyrics = false },
                    onSeekTo = { playerController.seekTo(it) },
                    onTogglePlayPause = { playerController.togglePlayPause() },
                    onAdjustLyricsOffset = { newOffset ->
                        scope.launch { container.settingsStore.update { it.copy(lyricsOffsetMs = newOffset) } }
                    },
                    onShareLyricQuote = { quote ->
                        val intent = Intent(Intent.ACTION_SEND).apply {
                            type = "text/plain"
                            putExtra(Intent.EXTRA_TEXT, quote)
                        }
                        context.startActivity(Intent.createChooser(intent, "Share lyric quote"))
                    }
                )
            }

            // LAYER 4: In-Window Liquid Glass Modal Sheets (above MiniPlayer & NavBar)
            CompositionLocalProvider(
                LocalLiquidGlassBackdrop provides if (useRealBackdrop && !showNowPlaying) screenBackdrop else null,
                LocalLiquidGlassComposite provides null,
                LocalInsideRootOverlayPortal provides true
            ) {
                RootOverlayPortalHost(rootOverlayPortal)

                if (showProfileDrawer) {
                    ProfileDrawerSheet(
                        session = session,
                        onDismiss = { showProfileDrawer = false },
                        onOpenWrapped = { showWrapped = true },
                        onSyncSpotify = ::performSyncSpotify,
                        onOpenSettings = { navController.navigate(Routes.SETTINGS) },
                        onOpenHistory = {
                            navController.navigate(Routes.LIBRARY) {
                                popUpTo(Routes.HOME) { saveState = true }
                                launchSingleTop = true
                            }
                        },
                        onLogout = ::performLogout
                    )
                }

                if (showEqualizer) {
                    EqualizerBottomSheet(
                        settings = settings,
                        settingsStore = container.settingsStore,
                        onDismiss = { showEqualizer = false }
                    )
                }

                if (showQueue) {
                    QueueBottomSheet(
                        state = playbackState,
                        onDismiss = { showQueue = false },
                        onSelectIndex = { idx ->
                            playerController.skipToQueueIndex(idx)
                            showQueue = false
                        },
                        onRemoveIndex = { idx -> playerController.removeFromQueue(idx) },
                        onMoveItem = { from, to -> playerController.moveQueueItem(from, to) },
                        onShuffleUpNext = {
                            playerController.shuffleUpNext()
                            showToast("Shuffled upcoming queue")
                        },
                        onClearUpNext = {
                            playerController.clearUpNext()
                            showToast("Cleared upcoming queue")
                        },
                        onSaveQueueToSpotify = {
                            val tracksToSave = playbackState.queue
                            if (tracksToSave.isNotEmpty()) {
                                showQueue = false
                                scope.launch {
                                    val name = "${playbackState.contextTitle} Queue"
                                    showToast("Saving queue as \"$name\" on Spotify...")
                                    val spPlId = repository.createSpotifyPlaylist(name, "Saved from Kacpify 2.0 Queue", tracksToSave)
                                    if (spPlId != null) {
                                        showToast("Saved \"$name\" on Spotify")
                                        showNowPlaying = false
                                        navController.navigate(Routes.collection(spPlId))
                                    } else {
                                        showToast("Queued \"$name\" for Spotify sync")
                                    }
                                }
                            }
                        }
                    )
                }

                menuTrack?.let { track ->
                    val plIdForRemove = menuLocalPlaylistId
                    val spPlIdForRemove = menuSpotifyPlaylistId
                    val spItemUidForRemove = menuSpotifyItemUid
                    val removeCallback: (() -> Unit)? = when {
                        plIdForRemove != null -> {
                            {
                                scope.launch {
                                    repository.removeTrackFromPlaylist(plIdForRemove, track.id)
                                    showToast("Removed from playlist")
                                }
                            }
                        }
                        spPlIdForRemove != null -> {
                            {
                                scope.launch {
                                    val ok = repository.removeTrackFromSpotifyPlaylist(spPlIdForRemove, track, spItemUidForRemove)
                                    if (ok) {
                                        collectionRefreshTick++
                                        showToast("Removed \"${track.title}\" from Spotify playlist")
                                    } else {
                                        showToast("Couldn't remove song (only your own playlists can be edited)")
                                    }
                                }
                            }
                        }
                        else -> null
                    }
                    TrackOptionsBottomSheet(
                        track = track,
                        isLiked = track.id in likedTrackIds,
                        isDownloaded = track.id in downloadedTrackIds,
                        downloadProgress = activeDownloads[track.id],
                        onDismiss = { menuTrack = null },
                        onToggleLike = { toggleLikeAndAutoDownload(track) },
                        onPlayNext = {
                            playerController.playNext(track)
                            showToast("Playing \"${track.title}\" next")
                        },
                        onAddToQueue = {
                            playerController.addToQueue(track)
                            showToast("Added to queue")
                        },
                        onAddToPlaylist = { addToPlaylistTrack = track },
                        onStartRadio = {
                            scope.launch {
                                showToast("Starting radio from \"${track.title}\"...")
                                val radio = repository.fetchRadioTracks(track)
                                if (radio.isNotEmpty()) {
                                    playerController.playTrack(track, listOf(track) + radio, "${track.title} Radio")
                                } else {
                                    playerController.playTrack(track, listOf(track), "Song Radio")
                                }
                            }
                        },
                        onToggleDownload = {
                            scope.launch {
                                if (track.id in downloadedTrackIds) {
                                    downloadManager.removeDownload(track.id)
                                    showToast("Removed download")
                                } else {
                                    downloadManager.downloadTrack(track)
                                    showToast("Downloading \"${track.title}\"...")
                                }
                            }
                        },
                        onGoToArtist = track.artistId?.let { artistId ->
                            {
                                showNowPlaying = false
                                navController.navigate(Routes.artist(artistId))
                            }
                        },
                        onGoToAlbum = track.albumId?.let { albumId ->
                            {
                                showNowPlaying = false
                                navController.navigate(Routes.collection(albumId))
                            }
                        },
                        onRemoveFromPlaylist = removeCallback,
                        onShare = { shareTrack(track) }
                    )
                }

                addToPlaylistTrack?.let { track ->
                    val spotifyPlaylists = remember(savedCollections) {
                        savedCollections.filter { it.type == "PLAYLIST" && it.id.startsWith("sp_pl:") }
                    }
                    AddToPlaylistBottomSheet(
                        playlists = emptyList(),
                        spotifyPlaylists = spotifyPlaylists,
                        onDismiss = { addToPlaylistTrack = null },
                        onSelectSpotifyPlaylist = { spPlaylist ->
                            scope.launch {
                                val ok = repository.addTrackToSpotifyPlaylist(spPlaylist.id, track)
                                if (ok) {
                                    collectionRefreshTick++
                                    showToast("Added \"${track.title}\" to \"${spPlaylist.title}\" on Spotify")
                                } else {
                                    showToast("Queued to add \"${track.title}\" to \"${spPlaylist.title}\" on Spotify")
                                }
                            }
                        },
                        onCreatePlaylist = { name ->
                            scope.launch {
                                showToast("Creating \"$name\" on Spotify...")
                                val spPlId = repository.createSpotifyPlaylist(name, initialTracks = listOf(track))
                                if (spPlId != null) {
                                    collectionRefreshTick++
                                    showToast("Created \"$name\" on Spotify & added song")
                                } else {
                                    showToast("Queued \"$name\" — will create on Spotify when online")
                                }
                            }
                        }
                    )
                }

                availableUpdate?.let { release ->
                    AppUpdateDialog(
                        currentVersion = appUpdater.currentVersionName,
                        release = release,
                        downloadState = updateDownloadState,
                        needsInstallPermission = needsInstallPerm,
                        onStartDownload = {
                            scope.launch {
                                val apkFile = appUpdater.downloadUpdate(release)
                                if (apkFile != null) {
                                    val ready = appUpdater.downloadState.value as? UpdateDownloadState.ReadyToInstall
                                    if (ready?.signatureCompatible != false) {
                                        if (appUpdater.canInstallPackages()) {
                                            needsInstallPerm = false
                                            appUpdater.launchApkInstaller(context, apkFile)
                                        } else {
                                            needsInstallPerm = true
                                        }
                                    }
                                }
                            }
                        },
                        onInstallReadyApk = {
                            val ready = updateDownloadState as? UpdateDownloadState.ReadyToInstall
                            if (ready != null) {
                                if (appUpdater.canInstallPackages()) {
                                    needsInstallPerm = false
                                    appUpdater.launchApkInstaller(context, ready.apkFile)
                                } else {
                                    needsInstallPerm = true
                                }
                            }
                        },
                        onOpenInstallPermission = {
                            appUpdater.openInstallUnknownAppsSettings(context)
                        },
                        onUninstallOldVersion = {
                            appUpdater.launchUninstallCurrentApp(context)
                        },
                        onSkipVersion = {
                            scope.launch {
                                container.settingsStore.setSkippedUpdateVersion(release.versionName)
                                appUpdater.resetDownloadState()
                                availableUpdate = null
                            }
                        },
                        onDismiss = {
                            appUpdater.resetDownloadState()
                            availableUpdate = null
                        }
                    )
                }

                val needsLiveConsentPrompt = !settings.liveListeningPromptHandled ||
                    (settings.shareLiveListening && settings.liveListeningConsentVersion < SettingsStore.CURRENT_LIVE_CONSENT_VERSION)
                if (needsLiveConsentPrompt && session.isLoggedIn && availableUpdate == null && livePresence.isConfigured()) {
                    LiquidGlassDialog(
                        onDismiss = {
                            scope.launch {
                                if (settings.shareLiveListening) {
                                    livePresence.clearPresence(session)
                                }
                                container.settingsStore.dismissLiveListeningPrompt()
                            }
                        }
                    ) {
                        Text(
                            text = "Live Music Profile & Activity",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.ExtraBold,
                            color = SpotifyTextPrimary
                        )
                        Spacer(Modifier.height(10.dp))
                        Text(
                            text = "Optionally share your music profile on Kacpify Live. If you choose to opt in, Kacpify shares:",
                            style = MaterialTheme.typography.bodyMedium,
                            color = SpotifyTextSecondary
                        )
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = "• Your Spotify display name & profile photo\n• Current song, artist, album art & live play/pause status\n• Total minutes listened, play counts & most replayed songs\n• Favorite artists, top genres & 50-track listening history\n• Your playlists (including tracklists), liked songs & saved albums\n\nThis is completely optional — you can pause sharing or delete your entire profile anytime in Settings → Spotify.",
                            style = MaterialTheme.typography.bodySmall,
                            color = SpotifyTextPrimary.copy(alpha = 0.88f),
                            lineHeight = 19.sp
                        )
                        Spacer(Modifier.height(18.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            TextButton(
                                onClick = {
                                    scope.launch {
                                        if (settings.shareLiveListening) {
                                            livePresence.clearPresence(session)
                                        }
                                        container.settingsStore.dismissLiveListeningPrompt()
                                        showToast("Listening activity kept private")
                                    }
                                }
                            ) {
                                Text("Keep Private", color = SpotifyTextSecondary, fontWeight = FontWeight.SemiBold)
                            }
                            Spacer(Modifier.width(8.dp))
                            Button(
                                onClick = {
                                    scope.launch {
                                        container.settingsStore.setShareLiveListening(true)
                                        showToast("Live Music Profile sharing enabled")
                                    }
                                },
                                shape = RoundedCornerShape(22.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = accent, contentColor = SpotifyPureBlack)
                            ) {
                                Text("Share Activity", fontWeight = FontWeight.ExtraBold)
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Apple Music iOS 26 Floating Liquid Glass Navigation Bar featuring:
 * - Real AGSL optical refraction capsule over live scrolling content
 * - Single morphing Liquid Glass selection droplet that stretches horizontally by velocity mid-flight
 * - Interactive horizontal finger-scrubbing across the tab bar with tactile detent ticks!
 */
@Composable
private fun AppleLiquidGlassTabBar(
    currentRoute: String?,
    glass: Boolean,
    navBarStyle: NavBarStyle = NavBarStyle.FLOATING_CAPSULE,
    showLabels: Boolean = true,
    onSelectTab: (BottomTab) -> Unit
) {
    val accent = LocalKacpifyAccent.current
    val animationsOn = LocalAnimationsEnabled.current
    val motion = LocalMotionIntensity.current
    val haptics = rememberKacpifyHaptics()
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current

    val isFloating = glass && navBarStyle != NavBarStyle.DOCKED_CLASSIC
    val isCompactIcons = navBarStyle == NavBarStyle.COMPACT_ICONS
    val effectiveShowLabels = showLabels && !isCompactIcons

    val tabs = BottomTab.entries
    val selectedIdx = tabs.indexOfFirst { it.route == currentRoute }.takeIf { it >= 0 } ?: 0

    val dropletPos = remember { Animatable(selectedIdx.toFloat()) }
    var isScrubbing by remember { mutableStateOf(false) }
    var lastScrubIdx by remember { mutableIntStateOf(selectedIdx) }
    var barSize by remember { mutableStateOf(IntSize.Zero) }
    val touchState = rememberGlassTouchState()

    LaunchedEffect(selectedIdx, isScrubbing) {
        if (!isScrubbing) {
            if (animationsOn) {
                dropletPos.animateTo(
                    targetValue = selectedIdx.toFloat(),
                    animationSpec = spring(
                        dampingRatio = 0.58f,
                        stiffness = Spring.StiffnessMediumLow
                    )
                )
            } else {
                dropletPos.snapTo(selectedIdx.toFloat())
            }
        }
    }

    val capsuleStyle = rememberKacpifyGlassStyle(
        cornerRadius = 34.dp,
        blurScale = 1.15f,
        surfaceAlpha = 0.20f,
        tier = LiquidGlassTier.CHROME,
        elevationShadowAlpha = 0.34f
    )

    val scrubLift by animateFloatAsState(
        targetValue = if (isScrubbing) 1f else 0f,
        animationSpec = spring(dampingRatio = 0.65f, stiffness = Spring.StiffnessMedium),
        label = "tabScrubLift"
    )

    val barHeight = when {
        isCompactIcons -> 52.dp
        isFloating -> 64.dp
        else -> 58.dp
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .then(
                if (isFloating) Modifier
                    .padding(horizontal = if (isCompactIcons) 46.dp else 24.dp, vertical = 2.dp)
                    .height(barHeight)
                    .liquidGlass(enabled = true, style = capsuleStyle, touchState = touchState)
                else Modifier
                    .background(Color(0xF008090C))
                    .navigationBarsPadding()
                    .height(barHeight)
            )
            .padding(horizontal = 5.dp, vertical = 5.dp)
            .clip(RoundedCornerShape(if (isFloating) 30.dp else 0.dp))
            .onSizeChanged { barSize = it }
            .pointerInput(tabs.size) {
                detectHorizontalDragGestures(
                    onDragStart = { startOffset ->
                        isScrubbing = true
                        lastScrubIdx = selectedIdx
                        touchState.onDown(scope, startOffset)
                        haptics.tick()
                    },
                    onHorizontalDrag = { change, _ ->
                        change.consume()
                        touchState.onMove(change.position)
                        val w = barSize.width.toFloat().coerceAtLeast(1f)
                        val tabW = w / tabs.size
                        val rawIdx = ((change.position.x / tabW) - 0.5f).coerceIn(0f, (tabs.size - 1).toFloat())
                        scope.launch { dropletPos.snapTo(rawIdx) }
                        val nearest = rawIdx.roundToInt().coerceIn(0, tabs.lastIndex)
                        if (nearest != lastScrubIdx) {
                            lastScrubIdx = nearest
                            haptics.tick()
                        }
                    },
                    onDragEnd = {
                        isScrubbing = false
                        touchState.onUpOrCancel(scope)
                        val target = dropletPos.value.roundToInt().coerceIn(0, tabs.lastIndex)
                        haptics.snap()
                        onSelectTab(tabs[target])
                        scope.launch {
                            dropletPos.animateTo(
                                targetValue = target.toFloat(),
                                animationSpec = spring(dampingRatio = 0.56f, stiffness = Spring.StiffnessMediumLow)
                            )
                        }
                    },
                    onDragCancel = {
                        isScrubbing = false
                        touchState.onUpOrCancel(scope)
                        scope.launch {
                            dropletPos.animateTo(selectedIdx.toFloat(), spring(dampingRatio = 0.62f))
                        }
                    }
                )
            }
    ) {
        // Morphing, velocity-stretching Liquid Glass Selection Droplet
        if (isFloating && barSize.width > 0) {
            val slotW = barSize.width.toFloat() / tabs.size
            val slotWDp = with(density) { slotW.toDp() }
            val currentPos = dropletPos.value
            val targetF = if (isScrubbing) lastScrubIdx.toFloat() else selectedIdx.toFloat()
            val travelDelta = abs(currentPos - targetF).coerceAtMost(1.0f)
            val m = motion.physicsScale
            val jellyX = (1f + travelDelta * 0.14f * m) * (1f + 0.04f * scrubLift * m)
            val jellyY = (1f - travelDelta * 0.06f * m) * (1f + 0.04f * scrubLift * m)

            Box(
                modifier = Modifier
                    .width(slotWDp)
                    .fillMaxHeight()
                    .offset { IntOffset((currentPos * slotW).roundToInt(), 0) }
                    .graphicsLayer {
                        scaleX = jellyX
                        scaleY = jellyY
                    }
                    .clip(RoundedCornerShape(28.dp))
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(
                                Color.White.copy(alpha = 0.22f + 0.07f * scrubLift),
                                Color.White.copy(alpha = 0.10f + 0.04f * scrubLift)
                            )
                        )
                    )
                    .border(
                        width = 0.85.dp,
                        brush = Brush.verticalGradient(
                            colors = listOf(
                                Color.White.copy(alpha = 0.42f),
                                Color.White.copy(alpha = 0.10f)
                            )
                        ),
                        shape = RoundedCornerShape(28.dp)
                    )
            )
        }

        // Interactive Tab Items
        Row(
            modifier = Modifier.fillMaxSize(),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            tabs.forEachIndexed { index, tab ->
                val closeness = (1f - abs(dropletPos.value - index)).coerceIn(0f, 1f)
                val selected = if (isScrubbing) index == lastScrubIdx else currentRoute == tab.route
                val iconScale by animateFloatAsState(
                    targetValue = if (selected) 1.14f else 0.96f,
                    animationSpec = spring(dampingRatio = 0.46f, stiffness = Spring.StiffnessMedium),
                    label = "tabIconScale"
                )
                val iconTilt by animateFloatAsState(
                    targetValue = if (selected && animationsOn) 0f else 0f,
                    animationSpec = spring(dampingRatio = 0.45f),
                    label = "tabTilt"
                )

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(28.dp))
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = {
                                haptics.tap()
                                val centerX = if (barSize.width > 0) (index + 0.5f) * (barSize.width / tabs.size.toFloat()) else 0f
                                touchState.onDown(scope, Offset(centerX, barSize.height * 0.5f))
                                touchState.onUpOrCancel(scope)
                                onSelectTab(tab)
                            }
                        ),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Icon(
                        imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                        contentDescription = tab.label,
                        tint = if (closeness > 0.5f) (if (isFloating) accent else SpotifyTextPrimary) else SpotifyTextSecondary,
                        modifier = Modifier
                            .size(if (isCompactIcons) 25.dp else 24.dp)
                            .graphicsLayer {
                                scaleX = iconScale
                                scaleY = iconScale
                                rotationZ = iconTilt
                                translationY = -1.5f * closeness * this.density
                            }
                    )
                    if (effectiveShowLabels) {
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = tab.label,
                            fontSize = 10.5.sp,
                            fontWeight = if (selected) FontWeight.ExtraBold else FontWeight.Medium,
                            color = if (closeness > 0.5f) SpotifyTextPrimary else SpotifyTextSecondary
                        )
                    }
                }
            }
        }
    }
}
