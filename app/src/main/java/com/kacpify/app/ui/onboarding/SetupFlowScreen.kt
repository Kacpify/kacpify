package com.kacpify.app.ui.onboarding

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.HighQuality
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Radio
import androidx.compose.material.icons.rounded.Verified
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kacpify.app.data.local.AppAccentColor
import com.kacpify.app.data.local.KacpifySettings
import com.kacpify.app.data.model.AudioQuality
import com.kacpify.app.data.repository.SpotifySyncSummary
import com.kacpify.app.data.spotify.SpotifySession
import com.kacpify.app.di.AppContainer
import com.kacpify.app.ui.components.KacpifyArtwork
import com.kacpify.app.ui.components.spotifyBounceClick
import com.kacpify.app.ui.theme.SpotifyDivider
import com.kacpify.app.ui.theme.SpotifyError
import com.kacpify.app.ui.theme.SpotifyGreen
import com.kacpify.app.ui.theme.SpotifyPureBlack
import com.kacpify.app.ui.theme.SpotifyTextPrimary
import com.kacpify.app.ui.theme.SpotifyTextSecondary
import kotlinx.coroutines.launch

private enum class SetupStep {
    WELCOME,
    SPOTIFY_LOGIN,
    OPTIONS
}

@Composable
fun SetupFlowScreen(
    container: AppContainer,
    initialSession: SpotifySession,
    onSetupComplete: () -> Unit
) {
    val scope = rememberCoroutineScope()
    val settings by container.settingsStore.settingsFlow.collectAsState(initial = KacpifySettings())
    val session by container.spotifySessionStore.sessionFlow.collectAsState(initial = initialSession)

    var step by remember(initialSession.isLoggedIn) {
        mutableStateOf(if (initialSession.isLoggedIn) SetupStep.OPTIONS else SetupStep.WELCOME)
    }
    var isVerifying by remember { mutableStateOf(false) }
    var statusMsg by remember { mutableStateOf<String?>(null) }
    var loginError by remember { mutableStateOf<String?>(null) }
    var syncSummary by remember { mutableStateOf<SpotifySyncSummary?>(null) }
    var isSyncingLibrary by remember { mutableStateOf(false) }

    val accent = Color(settings.accentColor.colorHex)

    AnimatedContent(
        targetState = step,
        transitionSpec = { fadeIn(tween(220)) togetherWith fadeOut(tween(160)) },
        label = "setupStepAnim"
    ) { currentStep ->
        when (currentStep) {
            SetupStep.WELCOME -> {
                SpotifyWelcomeStep(
                    accent = accent,
                    errorMessage = loginError,
                    onLoginClick = {
                        loginError = null
                        step = SetupStep.SPOTIFY_LOGIN
                    }
                )
            }

            SetupStep.SPOTIFY_LOGIN -> {
                SpotifyWebLoginScreen(
                    isVerifyingAccount = isVerifying,
                    statusMessage = statusMsg,
                    onBack = {
                        if (!isVerifying) step = SetupStep.WELCOME
                    },
                    onAuthCaptured = { captured ->
                        scope.launch {
                            isVerifying = true
                            statusMsg = "Saving your Spotify profile & library..."
                            try {
                                val harvested = captured.harvestedData
                                val profile = harvested.profile
                                    ?: runCatching {
                                        container.pathfinderClient.fetchProfile(captured.accessToken, captured.clientToken)
                                    }.getOrNull()

                                container.spotifySessionStore.saveSession(
                                    SpotifySession(
                                        accessToken = captured.accessToken,
                                        clientToken = captured.clientToken,
                                        spDcCookie = captured.spDcCookie,
                                        expiresAtMs = captured.expiresAtMs,
                                        userId = profile?.id?.ifBlank { "spotify_user" } ?: "spotify_user",
                                        displayName = profile?.displayName?.ifBlank { "Spotify Listener" } ?: "Spotify Listener",
                                        email = profile?.email.orEmpty(),
                                        avatarUrl = profile?.avatarUrl.orEmpty(),
                                        country = profile?.country?.ifBlank { "US" } ?: "US",
                                        product = profile?.product?.ifBlank { "spotify" } ?: "spotify"
                                    )
                                )
                                container.spotifySessionStore.updatePathfinderHashes(captured.pathfinderHashes)

                                statusMsg = "Importing your playlists & Liked Songs..."
                                isSyncingLibrary = true
                                val harvestedSummary = container.musicRepository.saveHarvestedSpotifyData(harvested)
                                val full = runCatching { container.musicRepository.syncSpotifyLibrary() }.getOrNull()
                                syncSummary = if (full != null && (full.likedSongsSynced > 0 || full.playlistsSynced > 0)) full else harvestedSummary
                                isSyncingLibrary = false
                                isVerifying = false
                                statusMsg = null
                                step = SetupStep.OPTIONS
                            } catch (e: Exception) {
                                isVerifying = false
                                statusMsg = null
                                loginError = "Login interrupted (${e.message}). Please try signing in again."
                                step = SetupStep.WELCOME
                            }
                        }
                    }
                )
            }

            SetupStep.OPTIONS -> {
                FirstStartOptionsStep(
                    session = session,
                    settings = settings,
                    syncSummary = syncSummary,
                    isSyncing = isSyncingLibrary,
                    onSelectQuality = { q -> scope.launch { container.settingsStore.setAudioQuality(q) } },
                    onSelectAccent = { a -> scope.launch { container.settingsStore.setAccentColor(a) } },
                    onToggleOled = { v -> scope.launch { container.settingsStore.setOledBlackMode(v) } },
                    onToggleStrictSongs = { v -> scope.launch { container.settingsStore.setStrictOfficialSongs(v) } },
                    onToggleAutoplay = { v -> scope.launch { container.settingsStore.setAutoplayRadio(v) } },
                    onToggleSyncedLyrics = { v -> scope.launch { container.settingsStore.setShowSyncedLyrics(v) } },
                    onToggleDynamicColors = { v -> scope.launch { container.settingsStore.setDynamicArtworkColors(v) } },
                    onFinish = {
                        scope.launch {
                            container.settingsStore.setOnboardingCompleted(true)
                            onSetupComplete()
                        }
                    }
                )
            }
        }
    }
}

@Composable
private fun SpotifyWelcomeStep(
    accent: Color,
    errorMessage: String?,
    onLoginClick: () -> Unit
) {
    // Clean, minimal, dark real-app welcome screen (zero neon mesh blobs or buzzword bloat)
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colorStops = arrayOf(
                        0.0f to Color(0xFF131418),
                        0.45f to Color(0xFF07080A),
                        1.0f to Color(0xFF000000)
                    )
                )
            )
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = 28.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(bottom = 36.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Bottom
        ) {
            Spacer(Modifier.weight(1f))

            Box(
                modifier = Modifier
                    .size(64.dp)
                    .clip(RoundedCornerShape(18.dp))
                    .background(accent),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "K",
                    color = SpotifyPureBlack,
                    fontSize = 34.sp,
                    fontWeight = FontWeight.Black
                )
            }

            Spacer(Modifier.height(24.dp))

            Text(
                text = "Millions of songs.\nFree on Kacpify.",
                fontSize = 30.sp,
                lineHeight = 36.sp,
                fontWeight = FontWeight.ExtraBold,
                color = Color.White,
                textAlign = TextAlign.Center,
                letterSpacing = (-0.5).sp
            )

            Spacer(Modifier.height(12.dp))

            Text(
                text = "Sign in with Spotify to sync your playlists, Liked Songs, and library.",
                style = MaterialTheme.typography.bodyMedium,
                color = SpotifyTextSecondary,
                textAlign = TextAlign.Center,
                lineHeight = 20.sp
            )

            Spacer(Modifier.weight(0.75f))

            if (errorMessage != null) {
                Text(
                    text = errorMessage,
                    style = MaterialTheme.typography.bodySmall,
                    color = SpotifyError,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(bottom = 14.dp)
                )
            }

            Button(
                onClick = onLoginClick,
                colors = ButtonDefaults.buttonColors(
                    containerColor = accent,
                    contentColor = SpotifyPureBlack
                ),
                shape = RoundedCornerShape(50),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
            ) {
                Text(
                    text = "Continue with Spotify",
                    fontSize = 15.5.sp,
                    fontWeight = FontWeight.Bold
                )
            }

            Spacer(Modifier.height(14.dp))

            Text(
                text = "Your Spotify account is used strictly on-device to personalize your library.",
                style = MaterialTheme.typography.labelSmall,
                color = SpotifyTextSecondary.copy(alpha = 0.65f),
                textAlign = TextAlign.Center
            )
        }
    }
}

@Composable
private fun FirstStartOptionsStep(
    session: SpotifySession,
    settings: KacpifySettings,
    syncSummary: SpotifySyncSummary?,
    isSyncing: Boolean,
    onSelectQuality: (AudioQuality) -> Unit,
    onSelectAccent: (AppAccentColor) -> Unit,
    onToggleOled: (Boolean) -> Unit,
    onToggleStrictSongs: (Boolean) -> Unit,
    onToggleAutoplay: (Boolean) -> Unit,
    onToggleSyncedLyrics: (Boolean) -> Unit,
    onToggleDynamicColors: (Boolean) -> Unit,
    onFinish: () -> Unit
) {
    val activeAccent = Color(settings.accentColor.colorHex)
    val cardBg = Color(0xFF101116)
    val cardBorder = Color(0xFF20222A)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF060608))
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 18.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(cardBg)
                    .border(1.dp, cardBorder, RoundedCornerShape(16.dp))
                    .padding(14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (session.avatarUrl.isNotBlank()) {
                    KacpifyArtwork(
                        url = session.avatarUrl,
                        contentDescription = session.displayName,
                        shape = CircleShape,
                        modifier = Modifier.size(50.dp)
                    )
                } else {
                    Box(
                        modifier = Modifier
                            .size(50.dp)
                            .clip(CircleShape)
                            .background(activeAccent),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = session.initialLetter,
                            color = SpotifyPureBlack,
                            fontSize = 20.sp,
                            fontWeight = FontWeight.Black
                        )
                    }
                }
                Spacer(Modifier.width(14.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = "Welcome, ${session.displayName.ifBlank { "Listener" }}",
                            style = MaterialTheme.typography.titleLarge,
                            color = Color.White,
                            fontWeight = FontWeight.Bold
                        )
                        Spacer(Modifier.width(6.dp))
                        Icon(
                            imageVector = Icons.Rounded.Verified,
                            contentDescription = "Connected",
                            tint = activeAccent,
                            modifier = Modifier.size(17.dp)
                        )
                    }
                    Spacer(Modifier.height(3.dp))
                    if (isSyncing) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            CircularProgressIndicator(
                                color = activeAccent,
                                strokeWidth = 2.dp,
                                modifier = Modifier.size(12.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = "Syncing your Spotify library...",
                                style = MaterialTheme.typography.bodySmall,
                                color = activeAccent
                            )
                        }
                    } else {
                        val sub = if (syncSummary != null) {
                            "${syncSummary.playlistsSynced} playlists · ${syncSummary.likedSongsSynced} liked songs synced"
                        } else {
                            "Spotify account connected"
                        }
                        Text(
                            text = sub,
                            style = MaterialTheme.typography.bodySmall,
                            color = activeAccent
                        )
                    }
                }
            }

            Spacer(Modifier.height(22.dp))

            Text(
                text = "Set up your preferences",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                color = Color.White
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = "You can adjust any of these later in Settings.",
                style = MaterialTheme.typography.bodyMedium,
                color = SpotifyTextSecondary
            )

            Spacer(Modifier.height(18.dp))

            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.HighQuality, contentDescription = null, tint = activeAccent, modifier = Modifier.size(19.dp))
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "Streaming Audio Quality",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = Color.White
                )
            }
            Spacer(Modifier.height(10.dp))

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                AudioQuality.entries.forEach { q ->
                    val selected = settings.audioQuality == q
                    Surface(
                        color = if (selected) activeAccent.copy(alpha = 0.14f) else cardBg,
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(
                            width = if (selected) 1.3.dp else 1.dp,
                            color = if (selected) activeAccent else cardBorder
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .spotifyBounceClick(scaleDown = 0.97f) { onSelectQuality(q) }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = q.label,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = if (selected) activeAccent else Color.White
                                )
                                Text(
                                    text = q.subtitle,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = SpotifyTextSecondary
                                )
                            }
                            if (selected) {
                                Icon(
                                    imageVector = Icons.Rounded.CheckCircle,
                                    contentDescription = "Selected",
                                    tint = activeAccent,
                                    modifier = Modifier.size(21.dp)
                                )
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(20.dp))

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(cardBg)
                    .border(1.dp, cardBorder, RoundedCornerShape(16.dp))
            ) {
                SetupToggleRow(
                    icon = Icons.Rounded.Headphones,
                    accent = activeAccent,
                    title = "Official Studio Songs Only",
                    subtitle = "Match studio masters (ATV / ISRC) and filter out music videos",
                    checked = settings.strictOfficialSongs,
                    onCheckedChange = onToggleStrictSongs
                )
                HorizontalDivider(color = SpotifyDivider)
                SetupToggleRow(
                    icon = Icons.Rounded.Radio,
                    accent = activeAccent,
                    title = "Autoplay Similar Songs",
                    subtitle = "Continue playing related tracks when your queue finishes",
                    checked = settings.autoplayRadio,
                    onCheckedChange = onToggleAutoplay
                )
                HorizontalDivider(color = SpotifyDivider)
                SetupToggleRow(
                    icon = Icons.Rounded.Lyrics,
                    accent = activeAccent,
                    title = "Time-Synced Lyrics",
                    subtitle = "Show live scrolling lyrics in Now Playing",
                    checked = settings.showSyncedLyrics,
                    onCheckedChange = onToggleSyncedLyrics
                )
                HorizontalDivider(color = SpotifyDivider)
                SetupToggleRow(
                    icon = Icons.Rounded.Palette,
                    accent = activeAccent,
                    title = "Dynamic Album Colors",
                    subtitle = "Adapt player backdrop to match cover artwork",
                    checked = settings.dynamicArtworkColors,
                    onCheckedChange = onToggleDynamicColors
                )
                HorizontalDivider(color = SpotifyDivider)
                SetupToggleRow(
                    icon = Icons.Rounded.DarkMode,
                    accent = activeAccent,
                    title = "AMOLED Pure Black",
                    subtitle = "True #000000 black backgrounds",
                    checked = settings.oledBlackMode,
                    onCheckedChange = onToggleOled
                )
            }

            Spacer(Modifier.height(18.dp))

            Text(
                text = "Accent Color",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = Color.White
            )
            Spacer(Modifier.height(10.dp))
            LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                items(AppAccentColor.entries) { opt ->
                    val selected = settings.accentColor == opt
                    Box(
                        modifier = Modifier
                            .size(38.dp)
                            .clip(CircleShape)
                            .background(Color(opt.colorHex))
                            .border(
                                width = if (selected) 2.5.dp else 0.dp,
                                color = if (selected) Color.White else Color.Transparent,
                                shape = CircleShape
                            )
                            .spotifyBounceClick(scaleDown = 0.90f) { onSelectAccent(opt) },
                        contentAlignment = Alignment.Center
                    ) {
                        if (selected) {
                            Icon(Icons.Rounded.Check, contentDescription = null, tint = SpotifyPureBlack, modifier = Modifier.size(19.dp))
                        }
                    }
                }
            }

            Spacer(Modifier.height(24.dp))
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(Color(0xFF060608))
                .padding(horizontal = 20.dp, vertical = 14.dp)
        ) {
            Button(
                onClick = onFinish,
                colors = ButtonDefaults.buttonColors(
                    containerColor = activeAccent,
                    contentColor = SpotifyPureBlack
                ),
                shape = RoundedCornerShape(50),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
            ) {
                Text(
                    text = "Start Listening",
                    fontSize = 15.5.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }
}

@Composable
private fun SetupToggleRow(
    icon: ImageVector,
    accent: Color = SpotifyGreen,
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) }
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = accent,
            modifier = Modifier.size(21.dp)
        )
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = SpotifyTextPrimary
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = SpotifyTextSecondary
            )
        }
        Spacer(Modifier.width(8.dp))
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = SpotifyPureBlack,
                checkedTrackColor = accent
            )
        )
    }
}
