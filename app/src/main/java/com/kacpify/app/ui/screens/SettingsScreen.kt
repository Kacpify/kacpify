package com.kacpify.app.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Colorize
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Verified
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kacpify.app.BuildConfig
import com.kacpify.app.data.local.AppAccentColor
import com.kacpify.app.data.local.AppFontStyle
import com.kacpify.app.data.local.AppThemeMode
import com.kacpify.app.data.local.ArtworkCornerStyle
import com.kacpify.app.data.local.AudioFocusMode
import com.kacpify.app.data.local.DoubleTapArtAction
import com.kacpify.app.data.local.EqPreset
import com.kacpify.app.data.local.GlassBorderStyle
import com.kacpify.app.data.local.GlassIntensityPreset
import com.kacpify.app.data.local.GlassTintPreset
import com.kacpify.app.data.local.HapticStrength
import com.kacpify.app.data.local.KacpifySettings
import com.kacpify.app.data.local.ListDensity
import com.kacpify.app.data.local.LyricsActiveStyle
import com.kacpify.app.data.local.LyricsAlignment
import com.kacpify.app.data.local.LyricsFontSize
import com.kacpify.app.data.local.LyricsWeight
import com.kacpify.app.data.local.MiniPlayerProgressPos
import com.kacpify.app.data.local.MiniPlayerStyle
import com.kacpify.app.data.local.MotionIntensity
import com.kacpify.app.data.local.NavBarStyle
import com.kacpify.app.data.local.NowPlayingBackdrop
import com.kacpify.app.data.local.NowPlayingLayout
import com.kacpify.app.data.local.PerformanceMode
import com.kacpify.app.data.local.SeekbarStyle
import com.kacpify.app.data.local.SettingsStore
import com.kacpify.app.data.local.ShakeSensitivity
import com.kacpify.app.data.local.StartupTab
import com.kacpify.app.data.local.SurfaceContrast
import com.kacpify.app.data.local.SyncIntervalMode
import com.kacpify.app.data.local.TrackSwipeAction
import com.kacpify.app.data.model.AudioQuality
import com.kacpify.app.data.model.ExtractorMode
import com.kacpify.app.data.repository.DownloadManager
import com.kacpify.app.data.repository.MusicRepository
import com.kacpify.app.data.spotify.SpotifySession
import com.kacpify.app.player.KacpifyDataSourceFactory
import com.kacpify.app.ui.components.SpotifyUserAvatar
import com.kacpify.app.ui.components.rememberKacpifyHaptics
import com.kacpify.app.ui.components.spotifyBounceClick
import com.kacpify.app.ui.glass.LiquidGlassDialog
import com.kacpify.app.ui.glass.LiquidGlassTier
import com.kacpify.app.ui.glass.appleGlassSurface
import com.kacpify.app.ui.glass.liquidGlass
import com.kacpify.app.ui.glass.liquidGlassBackdropSource
import com.kacpify.app.ui.glass.rememberGlassTouchState
import com.kacpify.app.ui.glass.rememberLiquidGlassBackdrop
import com.kacpify.app.ui.theme.LocalGlassEnabled
import com.kacpify.app.ui.theme.LocalKacpifyAccent
import com.kacpify.app.ui.theme.LocalKacpifyBackground
import com.kacpify.app.ui.theme.LocalKacpifySurface
import com.kacpify.app.ui.theme.LocalPerformanceTier
import com.kacpify.app.ui.theme.PerformanceTier
import com.kacpify.app.ui.theme.SpotifyDivider
import com.kacpify.app.ui.theme.SpotifyError
import com.kacpify.app.ui.theme.SpotifyPureBlack
import com.kacpify.app.ui.theme.SpotifyTextMuted
import com.kacpify.app.ui.theme.SpotifyTextPrimary
import com.kacpify.app.ui.theme.SpotifyTextSecondary
import com.kacpify.app.ui.theme.rememberKacpifyGlassStyle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

private enum class SettingsTab(val label: String) {
    ALL("All"),
    APPEARANCE("Appearance"),
    AUDIO("Audio & DSP"),
    PLAYBACK("Playback"),
    SPOTIFY("Spotify Sync"),
    LYRICS("Lyrics"),
    OFFLINE("Offline"),
    SYSTEM("System")
}

@Composable
fun SettingsScreen(
    settingsStore: SettingsStore,
    session: SpotifySession,
    dataSourceFactory: KacpifyDataSourceFactory,
    downloadManager: DownloadManager,
    repository: MusicRepository,
    bottomContentPadding: Dp,
    onBack: () -> Unit,
    onSyncSpotify: () -> Unit,
    onOpenEqualizer: () -> Unit = {},
    onCheckForUpdates: () -> Unit,
    onRerunSetup: () -> Unit,
    onToggleLiveListening: (Boolean) -> Unit = {},
    onClearLiveStatus: () -> Unit = {},
    onLogout: () -> Unit,
    onShowToast: (String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val settings by settingsStore.settingsFlow.collectAsState(initial = KacpifySettings())
    val pendingLikeCount by repository.observePendingSpotifyLikeCount().collectAsState(initial = 0)
    val pendingMutationCount by repository.observePendingSpotifyMutationCount().collectAsState(initial = 0)
    val totalPlayCount by repository.observeTotalPlayCount().collectAsState(initial = 0)
    val totalListeningMs by repository.observeTotalListeningMs().collectAsState(initial = 0L)
    val syncState by repository.observeSpotifySyncState().collectAsState()
    val accent = LocalKacpifyAccent.current
    val bgColor = LocalKacpifyBackground.current
    val glassOn = LocalGlassEnabled.current
    val perfTier = LocalPerformanceTier.current
    val useRealBackdrop = glassOn && perfTier != PerformanceTier.LITE
    val haptics = rememberKacpifyHaptics()

    var selectedTab by remember { mutableStateOf(SettingsTab.ALL) }
    var searchQuery by remember { mutableStateOf("") }
    var showHexDialog by remember { mutableStateOf(false) }
    var showImportJsonDialog by remember { mutableStateOf(false) }

    var cacheBytes by remember { mutableLongStateOf(0L) }
    var downloadsBytes by remember { mutableLongStateOf(0L) }
    LaunchedEffect(Unit) {
        val (c, d) = withContext(Dispatchers.IO) {
            dataSourceFactory.getCacheSizeBytes() to downloadManager.getDownloadsSizeBytes()
        }
        cacheBytes = c
        downloadsBytes = d
    }

    val q = searchQuery.trim().lowercase()
    fun sectionVisible(tab: SettingsTab, keywords: String): Boolean {
        val tabOk = q.isNotBlank() || selectedTab == SettingsTab.ALL || selectedTab == tab
        val queryOk = q.isBlank() || keywords.contains(q)
        return tabOk && queryOk
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .then(if (glassOn) Modifier else Modifier.background(bgColor))
            .statusBarsPadding()
    ) {
        // Header
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .appleGlassSurface(cornerRadius = 20.dp, enabled = glassOn)
                    .spotifyBounceClick(scaleDown = 0.90f, onClick = onBack),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back", tint = SpotifyTextPrimary)
            }
            Spacer(Modifier.width(12.dp))
            Text(
                text = "Settings",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Black,
                color = SpotifyTextPrimary
            )
            Spacer(Modifier.width(8.dp))
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(accent.copy(alpha = 0.18f))
                    .padding(horizontal = 7.dp, vertical = 2.dp)
            ) {
                Text("2.0", fontSize = 11.sp, fontWeight = FontWeight.Black, color = accent)
            }
        }

        // Instant Search across all 85+ options
        OutlinedTextField(
            value = searchQuery,
            onValueChange = { searchQuery = it },
            singleLine = true,
            leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null, tint = SpotifyTextSecondary, modifier = Modifier.size(19.dp)) },
            trailingIcon = {
                if (searchQuery.isNotBlank()) {
                    IconButton(onClick = { searchQuery = "" }) {
                        Icon(Icons.Rounded.Close, contentDescription = "Clear", tint = SpotifyTextSecondary, modifier = Modifier.size(18.dp))
                    }
                }
            },
            placeholder = { Text("Search 85+ options (eq, hex, seekbar, sync...)", color = SpotifyTextMuted, fontSize = 13.sp) },
            shape = RoundedCornerShape(16.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = accent,
                unfocusedBorderColor = Color.White.copy(alpha = 0.14f),
                focusedTextColor = SpotifyTextPrimary,
                unfocusedTextColor = SpotifyTextPrimary,
                cursorColor = accent
            ),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 2.dp)
        )

        // Category Filter Chips
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(SettingsTab.entries) { tab ->
                val active = selectedTab == tab && q.isBlank()
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(if (active) accent else Color.White.copy(alpha = 0.07f))
                        .spotifyBounceClick(scaleDown = 0.94f) {
                            selectedTab = tab
                            if (q.isNotBlank()) searchQuery = ""
                        }
                        .padding(horizontal = 14.dp, vertical = 7.dp)
                ) {
                    Text(
                        text = tab.label,
                        fontSize = 12.sp,
                        fontWeight = if (active) FontWeight.ExtraBold else FontWeight.Medium,
                        color = if (active) SpotifyPureBlack else SpotifyTextPrimary
                    )
                }
            }
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = bottomContentPadding + 28.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // ==================== 1. THEME, COLOR & GLASS STUDIO ====================
            if (sectionVisible(
                    SettingsTab.APPEARANCE,
                    "theme visual engine glass obsidian amoled slate carbon accent color hex custom dynamic album contrast oled opacity border refraction tint specular"
                )
            ) {
                item(key = "sec_theme_glass") {
                    SettingsSectionHeader("Theme, Colors & Glass Studio")
                    SettingsCard {
                        // Interactive Liquid Glass Preview
                        val previewBackdrop = rememberLiquidGlassBackdrop()
                        val previewTouch = rememberGlassTouchState()
                        val previewStyle = rememberKacpifyGlassStyle(
                            cornerRadius = 26.dp,
                            dynamicAuraColor = accent,
                            blurScale = 1.1f,
                            surfaceAlpha = 0.18f,
                            tier = LiquidGlassTier.CHROME,
                            elevationShadowAlpha = 0.34f
                        )
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp)
                                .height(98.dp)
                                .clip(RoundedCornerShape(18.dp)),
                            contentAlignment = Alignment.Center
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .liquidGlassBackdropSource(if (useRealBackdrop) previewBackdrop else null)
                            ) {
                                listOf(Color(0xFF0F172A), accent, Color(0xFF1E293B), Color(0xFFFA2D48), Color(0xFF38BDF8), Color(0xFF18181B), Color(0xFFA855F7)).forEach { c ->
                                    Box(modifier = Modifier.weight(1f).fillMaxSize().background(c))
                                }
                            }
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth(0.84f)
                                    .height(54.dp)
                                    .then(
                                        if (glassOn) Modifier.liquidGlass(enabled = true, backdrop = if (useRealBackdrop) previewBackdrop else null, style = previewStyle, touchState = previewTouch)
                                        else Modifier.clip(RoundedCornerShape(22.dp)).background(Color(0xDD1C1C1E))
                                    )
                                    .pointerInput(Unit) {
                                        detectDragGestures(
                                            onDragStart = { pos -> haptics.tick(); previewTouch.onDown(scope, pos) },
                                            onDrag = { change, _ -> change.consume(); previewTouch.onMove(change.position) },
                                            onDragEnd = { previewTouch.onUpOrCancel(scope) },
                                            onDragCancel = { previewTouch.onUpOrCancel(scope) }
                                        )
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = "${settings.themeMode.label} • ${settings.glassIntensity.label}",
                                    fontSize = 13.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = Color.White
                                )
                            }
                        }

                        SettingsDivider()

                        // 1. Visual Theme Mode (6 themes)
                        SettingsPillStrip(
                            title = "Visual Theme Engine",
                            items = AppThemeMode.entries,
                            selected = settings.themeMode,
                            label = { it.label },
                            onSelect = { m -> scope.launch { settingsStore.setThemeMode(m) } }
                        )

                        SettingsDivider()

                        // 2 & 3. 12 Accent Presets + Custom Hex Color Picker
                        Column(modifier = Modifier.padding(14.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("Accent Color & Custom Hex", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = SpotifyTextPrimary)
                                Row(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(50))
                                        .background(accent.copy(alpha = 0.16f))
                                        .spotifyBounceClick(scaleDown = 0.94f) { showHexDialog = true }
                                        .padding(horizontal = 10.dp, vertical = 5.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(Icons.Rounded.Colorize, contentDescription = null, tint = accent, modifier = Modifier.size(14.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text(
                                        text = if (settings.customAccentHex.isNotBlank()) settings.customAccentHex else "Custom Hex",
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = accent
                                    )
                                }
                            }
                            Spacer(Modifier.height(10.dp))
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(11.dp)) {
                                items(AppAccentColor.entries) { opt ->
                                    val selected = settings.customAccentHex.isBlank() && settings.accentColor == opt
                                    Column(
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        modifier = Modifier.spotifyBounceClick(scaleDown = 0.88f) {
                                            scope.launch { settingsStore.setAccentColor(opt) }
                                        }
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(36.dp)
                                                .clip(CircleShape)
                                                .background(Color(opt.colorHex))
                                                .border(if (selected) 2.5.dp else 0.dp, if (selected) Color.White else Color.Transparent, CircleShape),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            if (selected) Icon(Icons.Rounded.Check, contentDescription = null, tint = SpotifyPureBlack, modifier = Modifier.size(18.dp))
                                        }
                                        Spacer(Modifier.height(3.dp))
                                        Text(opt.label.split(" ").first(), fontSize = 9.5.sp, color = if (selected) Color.White else SpotifyTextSecondary)
                                    }
                                }
                            }
                        }

                        SettingsDivider()
                        SettingsSwitchRow(
                            title = "Dynamic Album-Driven Accent",
                            subtitle = "Automatically tint app buttons & highlights from the current track's cover art",
                            checked = settings.dynamicAlbumAccent,
                            onCheckedChange = { v -> scope.launch { settingsStore.update { it.copy(dynamicAlbumAccent = v) } } }
                        )
                        SettingsDivider()
                        SettingsSwitchRow(
                            title = "Dynamic Artwork Backdrop Colors",
                            subtitle = "Drive Now Playing & Mini-Player colors from album covers",
                            checked = settings.dynamicArtworkColors,
                            onCheckedChange = { v -> scope.launch { settingsStore.setDynamicArtworkColors(v) } }
                        )
                        SettingsDivider()
                        SettingsRowSelector(
                            title = "Surface Contrast & Darkness",
                            items = SurfaceContrast.entries,
                            selected = settings.surfaceContrast,
                            label = { it.label },
                            onSelect = { c ->
                                scope.launch {
                                    settingsStore.update { it.copy(surfaceContrast = c, oledBlackMode = c == SurfaceContrast.PURE_OLED) }
                                }
                            }
                        )

                        if (settings.isLiquidGlassEnabled) {
                            SettingsDivider()
                            SettingsRowSelector(
                                title = "Optical Refraction Strength",
                                items = GlassIntensityPreset.entries,
                                selected = settings.glassIntensity,
                                label = { if (it == GlassIntensityPreset.FROSTED) "Frosted" else it.label },
                                onSelect = { p -> scope.launch { settingsStore.setGlassIntensity(p) } }
                            )
                            SettingsDivider()
                            SettingsPillStrip(
                                title = "Glass Medium Tint",
                                items = GlassTintPreset.entries,
                                selected = settings.glassTintPreset,
                                label = { it.label },
                                onSelect = { p -> scope.launch { settingsStore.setGlassTintPreset(p) } }
                            )
                            SettingsDivider()
                            SettingsSliderRow(
                                title = "Glass Surface Opacity",
                                valueLabel = "${(settings.glassOpacity * 100).roundToInt()}%",
                                value = settings.glassOpacity,
                                range = 0.20f..1.0f,
                                onValueChange = { v -> scope.launch { settingsStore.update { it.copy(glassOpacity = v) } } }
                            )
                            SettingsDivider()
                            SettingsRowSelector(
                                title = "Glass Rim & Hairline Borders",
                                items = GlassBorderStyle.entries,
                                selected = settings.glassBorderStyle,
                                label = { it.label },
                                onSelect = { b -> scope.launch { settingsStore.update { it.copy(glassBorderStyle = b) } } }
                            )
                            SettingsDivider()
                            SettingsSwitchRow(
                                title = "Gravity-Sensor Specular Rim",
                                subtitle = "Subtly shifts edge catchlights as you tilt your phone",
                                checked = settings.sensorSpecularEnabled,
                                onCheckedChange = { v -> scope.launch { settingsStore.setSensorSpecularEnabled(v) } }
                            )
                        }
                    }
                }
            }

            // ==================== 2. NOW PLAYING, MINI-PLAYER, NAV & TYPOGRAPHY UI ====================
            if (sectionVisible(
                    SettingsTab.APPEARANCE,
                    "now playing layout classic full bleed compact vinyl backdrop blurred gradient dark mesh seekbar scrubber dot pill thick segmented artwork corner shadow glow breathing codec remaining time mini player docked slim progress bar skip buttons navigation bar capsule labels startup tab density track row explicit duration home quick access wrapped font style typography scale performance xiaomi motion animations haptics"
                )
            ) {
                item(key = "sec_now_playing_ui") {
                    SettingsSectionHeader("Now Playing Customization")
                    SettingsCard {
                        SettingsPillStrip(
                            title = "Now Playing Layout",
                            items = NowPlayingLayout.entries,
                            selected = settings.nowPlayingLayout,
                            label = { it.label },
                            onSelect = { l -> scope.launch { settingsStore.update { it.copy(nowPlayingLayout = l) } } }
                        )
                        SettingsDivider()
                        SettingsPillStrip(
                            title = "Now Playing Backdrop",
                            items = NowPlayingBackdrop.entries,
                            selected = settings.nowPlayingBackdrop,
                            label = { it.label },
                            onSelect = { b -> scope.launch { settingsStore.update { it.copy(nowPlayingBackdrop = b) } } }
                        )
                        SettingsDivider()
                        SettingsPillStrip(
                            title = "Seekbar Style",
                            items = SeekbarStyle.entries,
                            selected = settings.seekbarStyle,
                            label = { it.label },
                            onSelect = { s -> scope.launch { settingsStore.update { it.copy(seekbarStyle = s) } } }
                        )
                        SettingsDivider()
                        SettingsPillStrip(
                            title = "Artwork Corner Radius",
                            items = ArtworkCornerStyle.entries,
                            selected = settings.artworkCornerStyle,
                            label = { it.label },
                            onSelect = { s -> scope.launch { settingsStore.setArtworkCornerStyle(s) } }
                        )
                        SettingsDivider()
                        SettingsSwitchRow(
                            title = "Artwork Ambient Drop Glow",
                            subtitle = "Cast subtle album-colored shadow behind Now Playing cover art",
                            checked = settings.artworkShadowEnabled,
                            onCheckedChange = { v -> scope.launch { settingsStore.update { it.copy(artworkShadowEnabled = v) } } }
                        )
                        SettingsDivider()
                        SettingsSwitchRow(
                            title = "Play / Pause Artwork Breathing",
                            subtitle = "Scale cover art down softly when paused",
                            checked = settings.artworkBreathingEnabled,
                            onCheckedChange = { v -> scope.launch { settingsStore.update { it.copy(artworkBreathingEnabled = v) } } }
                        )
                        SettingsDivider()
                        SettingsSwitchRow(
                            title = "Show Stream Bitrate & Codec Pill",
                            subtitle = "Display OPUS / AAC quality & speed pill below seekbar",
                            checked = settings.showCodecBadge,
                            onCheckedChange = { v -> scope.launch { settingsStore.setShowCodecBadge(v) } }
                        )
                        SettingsDivider()
                        SettingsSwitchRow(
                            title = "Show Remaining Time (-m:ss)",
                            subtitle = "Show countdown remaining instead of total track duration",
                            checked = settings.showRemainingTime,
                            onCheckedChange = { v -> scope.launch { settingsStore.update { it.copy(showRemainingTime = v) } } }
                        )
                    }
                }

                item(key = "sec_nav_mini_feed_ui") {
                    SettingsSectionHeader("Mini-Player, Navigation & Layout")
                    SettingsCard {
                        SettingsRowSelector(
                            title = "Mini-Player Style",
                            items = MiniPlayerStyle.entries,
                            selected = settings.miniPlayerStyle,
                            label = { it.label },
                            onSelect = { s -> scope.launch { settingsStore.update { it.copy(miniPlayerStyle = s) } } }
                        )
                        SettingsDivider()
                        SettingsRowSelector(
                            title = "Mini-Player Progress Bar",
                            items = MiniPlayerProgressPos.entries,
                            selected = settings.miniPlayerProgressPos,
                            label = { it.label },
                            onSelect = { p -> scope.launch { settingsStore.update { it.copy(miniPlayerProgressPos = p) } } }
                        )
                        SettingsDivider()
                        SettingsSwitchRow(
                            title = "Mini-Player Skip Buttons",
                            subtitle = "Show Previous & Next buttons directly on the Mini-Player",
                            checked = settings.miniPlayerShowSkipButtons,
                            onCheckedChange = { v -> scope.launch { settingsStore.update { it.copy(miniPlayerShowSkipButtons = v) } } }
                        )
                        SettingsDivider()
                        SettingsSwitchRow(
                            title = "Mini-Player Like Button",
                            subtitle = "Quick heart/like toggle directly on the Mini-Player",
                            checked = settings.miniPlayerShowLikeButton,
                            onCheckedChange = { v -> scope.launch { settingsStore.update { it.copy(miniPlayerShowLikeButton = v) } } }
                        )
                        SettingsDivider()
                        SettingsRowSelector(
                            title = "Navigation Bar Style",
                            items = NavBarStyle.entries,
                            selected = settings.navBarStyle,
                            label = { it.label },
                            onSelect = { s -> scope.launch { settingsStore.update { it.copy(navBarStyle = s) } } }
                        )
                        SettingsDivider()
                        SettingsSwitchRow(
                            title = "Show Navigation Tab Labels",
                            subtitle = "Show Home / Search / Library text underneath tab icons",
                            checked = settings.navBarShowLabels,
                            onCheckedChange = { v -> scope.launch { settingsStore.update { it.copy(navBarShowLabels = v) } } }
                        )
                        SettingsDivider()
                        SettingsRowSelector(
                            title = "Default Startup Tab",
                            items = StartupTab.entries,
                            selected = settings.startupTab,
                            label = { it.label },
                            onSelect = { t -> scope.launch { settingsStore.update { it.copy(startupTab = t) } } }
                        )
                        SettingsDivider()
                        SettingsRowSelector(
                            title = "Track List Density",
                            items = ListDensity.entries,
                            selected = settings.listDensity,
                            label = { it.label },
                            onSelect = { d -> scope.launch { settingsStore.update { it.copy(listDensity = d) } } }
                        )
                        SettingsDivider()
                        SettingsSwitchRow("Show Cover Art on Song Rows", "Display thumbnails beside every track", settings.showTrackRowArt) { v ->
                            scope.launch { settingsStore.update { it.copy(showTrackRowArt = v) } }
                        }
                        SettingsDivider()
                        SettingsSwitchRow("Show Explicit (E) Badges", "Indicate explicit tracks in song lists", settings.showExplicitBadges) { v ->
                            scope.launch { settingsStore.update { it.copy(showExplicitBadges = v) } }
                        }
                        SettingsDivider()
                        SettingsSwitchRow("Show Track Duration in Lists", "Display song length next to artist name", settings.showTrackDurations) { v ->
                            scope.launch { settingsStore.update { it.copy(showTrackDurations = v) } }
                        }
                        SettingsDivider()
                        SettingsSwitchRow("Home: Quick Access Grid", "Show 8-tile shortcut grid at the top of Home", settings.homeShowQuickAccess) { v ->
                            scope.launch { settingsStore.update { it.copy(homeShowQuickAccess = v) } }
                        }
                        SettingsDivider()
                        SettingsSwitchRow("Home: 2026 Wrapped Card", "Show live Spotify Wrapped banner on Home", settings.homeShowWrappedBanner) { v ->
                            scope.launch { settingsStore.update { it.copy(homeShowWrappedBanner = v) } }
                        }
                        SettingsDivider()
                        SettingsSwitchRow("Home: Jump Back In Carousel", "Show recently played horizontal row", settings.homeShowRecentlyPlayed) { v ->
                            scope.launch { settingsStore.update { it.copy(homeShowRecentlyPlayed = v) } }
                        }
                        SettingsDivider()
                        SettingsSwitchRow("Home: Spotify Recommendations", "Show curated Spotify home shelves & mixes", settings.homeShowRecommendations) { v ->
                            scope.launch { settingsStore.update { it.copy(homeShowRecommendations = v) } }
                        }
                    }
                }

                item(key = "sec_type_perf_ui") {
                    SettingsSectionHeader("Typography, Performance & Haptics")
                    SettingsCard {
                        SettingsPillStrip(
                            title = "Typography Font Family",
                            items = AppFontStyle.entries,
                            selected = settings.appFontStyle,
                            label = { it.label },
                            onSelect = { f -> scope.launch { settingsStore.update { it.copy(appFontStyle = f) } } }
                        )
                        SettingsDivider()
                        SettingsRowSelector(
                            title = "Text Size Scale",
                            items = listOf(0.90f, 1.0f, 1.10f),
                            selected = settings.fontScale,
                            label = { "${(it * 100).roundToInt()}%" },
                            onSelect = { sc -> scope.launch { settingsStore.update { it.copy(fontScale = sc) } } }
                        )
                        SettingsDivider()
                        Column(modifier = Modifier.padding(14.dp)) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Text("Performance Mode", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = SpotifyTextPrimary)
                                Text("Active: ${perfTier.name.lowercase().replaceFirstChar { it.uppercase() }}", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = accent)
                            }
                            Spacer(Modifier.height(4.dp))
                            Text(settings.performanceMode.subtitle, style = MaterialTheme.typography.bodySmall, color = SpotifyTextSecondary)
                            Spacer(Modifier.height(10.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                PerformanceMode.entries.forEach { pm ->
                                    val selected = settings.performanceMode == pm
                                    SettingsChoiceChip(pm.label, selected, accent, Modifier.weight(1f)) {
                                        scope.launch { settingsStore.setPerformanceMode(pm) }
                                    }
                                }
                            }
                        }
                        SettingsDivider()
                        SettingsRowSelector(
                            title = "Motion & Spring Physics",
                            items = MotionIntensity.entries,
                            selected = settings.motionIntensity,
                            label = { it.label },
                            onSelect = { m -> scope.launch { settingsStore.setMotionIntensity(m) } }
                        )
                        SettingsDivider()
                        SettingsRowSelector(
                            title = "Haptic Feedback Strength",
                            items = HapticStrength.entries,
                            selected = settings.hapticStrength,
                            label = { it.label },
                            onSelect = { h -> scope.launch { settingsStore.update { it.copy(hapticStrength = h) } } }
                        )
                    }
                }
            }

            // ==================== 3. AUDIO ENGINE & DSP STUDIO ====================
            if (sectionVisible(
                    SettingsTab.AUDIO,
                    "audio dsp equalizer eq preset bass boost virtualizer spatializer loudness volume boost normalization crossfade gapless mono pitch speed nightcore slowed skip silence quality wifi cellular bitrate opus aac stream engine newpipe innertube"
                )
            ) {
                item(key = "sec_audio_dsp") {
                    SettingsSectionHeader("Audio Engine & DSP Studio")
                    SettingsCard {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable(onClick = onOpenEqualizer)
                                .padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(40.dp)
                                    .clip(CircleShape)
                                    .background(accent.copy(alpha = 0.16f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(Icons.Rounded.Tune, contentDescription = null, tint = accent, modifier = Modifier.size(21.dp))
                            }
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Open 5-Band Equalizer & DSP Studio", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = SpotifyTextPrimary)
                                Text(
                                    text = buildString {
                                        append(if (settings.eqEnabled) "EQ: ${settings.eqPreset.label}" else "EQ Off")
                                        if (settings.bassBoostStrength > 0) append(" • Bass ${settings.bassBoostStrength / 10}%")
                                        if (settings.loudnessEnhancerMb > 0) append(" • +%.1fdB".format(settings.loudnessEnhancerMb / 100f))
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = accent
                                )
                            }
                        }
                        SettingsDivider()
                        SettingsPillStrip(
                            title = "Quick EQ Preset",
                            items = EqPreset.entries.filter { it != EqPreset.CUSTOM },
                            selected = settings.eqPreset,
                            label = { it.label },
                            onSelect = { p ->
                                scope.launch {
                                    settingsStore.update { it.copy(eqEnabled = p != EqPreset.FLAT, eqPreset = p, eqBandLevelsMb = p.bandsMb) }
                                }
                            }
                        )
                        SettingsDivider()
                        SettingsSliderRow(
                            title = "Bass Boost",
                            valueLabel = "${settings.bassBoostStrength / 10}%",
                            value = settings.bassBoostStrength.toFloat(),
                            range = 0f..1000f,
                            onValueChange = { v -> scope.launch { settingsStore.update { it.copy(bassBoostStrength = v.roundToInt()) } } }
                        )
                        SettingsDivider()
                        SettingsSliderRow(
                            title = "3D Virtualizer",
                            valueLabel = "${settings.virtualizerStrength / 10}%",
                            value = settings.virtualizerStrength.toFloat(),
                            range = 0f..1000f,
                            onValueChange = { v -> scope.launch { settingsStore.update { it.copy(virtualizerStrength = v.roundToInt()) } } }
                        )
                        SettingsDivider()
                        SettingsSliderRow(
                            title = "Volume Boost (Loudness Enhancer)",
                            valueLabel = "+%.1f dB".format(settings.loudnessEnhancerMb / 100f),
                            value = settings.loudnessEnhancerMb.toFloat(),
                            range = 0f..1000f,
                            onValueChange = { v -> scope.launch { settingsStore.update { it.copy(loudnessEnhancerMb = v.roundToInt()) } } }
                        )
                        SettingsDivider()
                        SettingsSliderRow(
                            title = "Crossfade Between Songs",
                            valueLabel = if (settings.crossfadeSeconds == 0) "Off" else "${settings.crossfadeSeconds}s",
                            value = settings.crossfadeSeconds.toFloat(),
                            range = 0f..12f,
                            onValueChange = { v -> scope.launch { settingsStore.update { it.copy(crossfadeSeconds = v.roundToInt()) } } }
                        )
                        SettingsDivider()
                        SettingsSliderRow(
                            title = "Playback Speed",
                            valueLabel = "%.2fx".format(settings.playbackSpeed),
                            value = settings.playbackSpeed,
                            range = 0.5f..2.0f,
                            onValueChange = { v ->
                                val snapped = (v * 20f).roundToInt() / 20f
                                scope.launch { settingsStore.update { it.copy(playbackSpeed = snapped) } }
                            }
                        )
                        SettingsDivider()
                        SettingsSliderRow(
                            title = "Playback Pitch",
                            valueLabel = "%.2fx".format(settings.playbackPitch),
                            value = settings.playbackPitch,
                            range = 0.5f..1.5f,
                            onValueChange = { v ->
                                val snapped = (v * 20f).roundToInt() / 20f
                                scope.launch { settingsStore.update { it.copy(playbackPitch = snapped) } }
                            }
                        )
                        SettingsDivider()
                        SettingsSwitchRow("Audio Normalization", "Keep consistent loudness across quiet and loud songs", settings.audioNormalization) { v ->
                            scope.launch { settingsStore.update { it.copy(audioNormalization = v) } }
                        }
                        SettingsDivider()
                        SettingsSwitchRow("Mono Audio Downmix", "Combine left and right stereo channels into mono", settings.monoAudio) { v ->
                            scope.launch { settingsStore.update { it.copy(monoAudio = v) } }
                        }
                        SettingsDivider()
                        SettingsSwitchRow("Skip Silence", "Automatically trim silent intros/outros", settings.skipSilence) { v ->
                            scope.launch { settingsStore.setSkipSilence(v) }
                        }
                        SettingsDivider()
                        SettingsSwitchRow("Gapless Playback", "Seamless transitions on continuous albums", settings.gaplessPlayback) { v ->
                            scope.launch { settingsStore.update { it.copy(gaplessPlayback = v) } }
                        }
                        SettingsDivider()
                        SettingsRowSelector(
                            title = "Wi-Fi Streaming Quality",
                            items = AudioQuality.entries,
                            selected = settings.audioQuality,
                            label = { it.label },
                            onSelect = { aq -> scope.launch { settingsStore.setAudioQuality(aq) } }
                        )
                        SettingsDivider()
                        SettingsRowSelector(
                            title = "Cellular / Mobile Data Quality",
                            items = AudioQuality.entries,
                            selected = settings.cellularAudioQuality,
                            label = { it.label },
                            onSelect = { aq -> scope.launch { settingsStore.update { it.copy(cellularAudioQuality = aq) } } }
                        )
                        SettingsDivider()
                        ExtractorMode.entries.forEachIndexed { idx, mode ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { scope.launch { settingsStore.setExtractorMode(mode) } }
                                    .padding(horizontal = 14.dp, vertical = 9.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(mode.label, style = MaterialTheme.typography.titleMedium, color = SpotifyTextPrimary)
                                    Text(mode.subtitle, style = MaterialTheme.typography.bodySmall, color = SpotifyTextSecondary)
                                }
                                RadioButton(
                                    selected = settings.extractorMode == mode,
                                    onClick = { scope.launch { settingsStore.setExtractorMode(mode) } },
                                    colors = RadioButtonDefaults.colors(selectedColor = accent)
                                )
                            }
                            if (idx < ExtractorMode.entries.lastIndex) SettingsDivider()
                        }
                    }
                }
            }

            // ==================== 4. PLAYBACK & GESTURE CONTROLS ====================
            if (sectionVisible(
                    SettingsTab.PLAYBACK,
                    "playback resume startup bluetooth headset disconnect audio focus duck shake skip sensitivity double tap artwork seek step sleep timer fade prebuffer studio official autoplay radio swipe gesture right left"
                )
            ) {
                item(key = "sec_playback") {
                    SettingsSectionHeader("Playback, Queue & Smart Gestures")
                    SettingsCard {
                        SettingsSwitchRow("Resume Playback on Startup", "Restore your last queue and track position when opening Kacpify", settings.resumeOnStartup) { v ->
                            scope.launch { settingsStore.update { it.copy(resumeOnStartup = v) } }
                        }
                        SettingsDivider()
                        SettingsSwitchRow("Auto-Play on Bluetooth / Headset", "Automatically resume music when headphones connect", settings.autoPlayOnBluetooth) { v ->
                            scope.launch { settingsStore.update { it.copy(autoPlayOnBluetooth = v) } }
                        }
                        SettingsDivider()
                        SettingsSwitchRow("Pause on Headset Disconnect", "Instantly pause playback when headphones unplug", settings.pauseOnHeadsetDisconnect) { v ->
                            scope.launch { settingsStore.update { it.copy(pauseOnHeadsetDisconnect = v) } }
                        }
                        SettingsDivider()
                        SettingsRowSelector(
                            title = "Audio Focus Behavior",
                            items = AudioFocusMode.entries,
                            selected = settings.audioFocusMode,
                            label = { it.label },
                            onSelect = { m -> scope.launch { settingsStore.update { it.copy(audioFocusMode = m) } } }
                        )
                        SettingsDivider()
                        SettingsSwitchRow("Shake Phone to Skip Track", "Shake to jump to the next song in queue", settings.shakeToSkipEnabled) { v ->
                            scope.launch { settingsStore.update { it.copy(shakeToSkipEnabled = v) } }
                        }
                        if (settings.shakeToSkipEnabled) {
                            SettingsDivider()
                            SettingsRowSelector(
                                title = "Shake Sensitivity",
                                items = ShakeSensitivity.entries,
                                selected = settings.shakeSensitivity,
                                label = { it.label },
                                onSelect = { s -> scope.launch { settingsStore.update { it.copy(shakeSensitivity = s) } } }
                            )
                        }
                        SettingsDivider()
                        SettingsPillStrip(
                            title = "Double-Tap Artwork Action",
                            items = DoubleTapArtAction.entries,
                            selected = settings.doubleTapArtAction,
                            label = { it.label },
                            onSelect = { a -> scope.launch { settingsStore.update { it.copy(doubleTapArtAction = a) } } }
                        )
                        SettingsDivider()
                        SettingsRowSelector(
                            title = "Seek Skip Interval",
                            items = listOf(5, 10, 15, 30),
                            selected = settings.seekStepSeconds,
                            label = { "${it}s" },
                            onSelect = { s -> scope.launch { settingsStore.update { it.copy(seekStepSeconds = s) } } }
                        )
                        SettingsDivider()
                        SettingsSwitchRow("Sleep Timer Smooth Fade-Out", "Gradually lower volume during the final 15 seconds", settings.sleepTimerFadeOut) { v ->
                            scope.launch { settingsStore.update { it.copy(sleepTimerFadeOut = v) } }
                        }
                        SettingsDivider()
                        SettingsSwitchRow("Pre-Buffer Next Song", "Resolve upcoming track audio early for instant skips", settings.prebufferNextTrack) { v ->
                            scope.launch { settingsStore.update { it.copy(prebufferNextTrack = v) } }
                        }
                        SettingsDivider()
                        SettingsSwitchRow("Official Studio Songs Only", "Strictly match studio audio masters instead of music videos", settings.strictOfficialSongs) { v ->
                            scope.launch { settingsStore.setStrictOfficialSongs(v) }
                        }
                        SettingsDivider()
                        SettingsSwitchRow("Autoplay Similar Songs", "Automatically queue similar tracks when your queue ends", settings.autoplayRadio) { v ->
                            scope.launch { settingsStore.setAutoplayRadio(v) }
                        }
                        SettingsDivider()
                        SettingsPillStrip(
                            title = "Track Row Swipe-Right Gesture",
                            items = TrackSwipeAction.entries,
                            selected = settings.swipeRightAction,
                            label = { it.label },
                            onSelect = { a -> scope.launch { settingsStore.update { it.copy(swipeRightAction = a) } } }
                        )
                        SettingsDivider()
                        SettingsPillStrip(
                            title = "Track Row Swipe-Left Gesture",
                            items = TrackSwipeAction.entries,
                            selected = settings.swipeLeftAction,
                            label = { it.label },
                            onSelect = { a -> scope.launch { settingsStore.update { it.copy(swipeLeftAction = a) } } }
                        )
                    }
                }
            }

            // ==================== 5. 100% SPOTIFY INTEGRATION & DIAGNOSTICS ====================
            if (sectionVisible(
                    SettingsTab.SPOTIFY,
                    "spotify account sync interval wifi only playlists follows likes diagnostic spclient outbox migrate legacy local logout live listening activity presence status share"
                )
            ) {
                item(key = "sec_spotify") {
                    SettingsSectionHeader("100% Spotify Integration & Sync")
                    SettingsCard {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            SpotifyUserAvatar(session = session, size = 48.dp, onClick = {})
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(session.displayName.ifBlank { "Spotify User" }, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = SpotifyTextPrimary)
                                    Spacer(Modifier.width(5.dp))
                                    Icon(Icons.Rounded.Verified, contentDescription = null, tint = accent, modifier = Modifier.size(16.dp))
                                }
                                Text(
                                    text = "Username: ${session.userId.ifBlank { "Resolving..." }} • ${session.country}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = SpotifyTextSecondary
                                )
                            }
                        }
                        SettingsDivider()
                        val totalPending = pendingLikeCount + pendingMutationCount
                        SettingsActionRow(
                            title = "Sync Everything with Spotify Now",
                            subtitle = when {
                                syncState.isSyncing -> "Syncing playlists, likes, follows & recents..."
                                totalPending > 0 -> "$totalPending queued mutation(s) waiting — tap to push & sync now"
                                syncState.lastDiagnostic.isNotBlank() -> "${syncState.lastDiagnostic} • Tap to sync now"
                                else -> "Two-way real-time sync active across likes, playlists, albums, follows & history"
                            },
                            onClick = onSyncSpotify
                        )
                        SettingsDivider()
                        Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                            Text("Sync Diagnostics", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = accent)
                            Spacer(Modifier.height(3.dp))
                            Text(
                                text = "Endpoint: ${repository.activeSpclientHost}\nQueued likes: $pendingLikeCount • Queued library edits: $pendingMutationCount",
                                fontSize = 11.5.sp,
                                lineHeight = 16.sp,
                                color = SpotifyTextSecondary
                            )
                        }
                        SettingsDivider()
                        SettingsPillStrip(
                            title = "Background Auto-Sync Interval",
                            items = SyncIntervalMode.entries,
                            selected = settings.syncIntervalMode,
                            label = { it.label },
                            onSelect = { m -> scope.launch { settingsStore.update { it.copy(syncIntervalMode = m) } } }
                        )
                        SettingsDivider()
                        SettingsSwitchRow("Sync on Wi-Fi Only", "Skip automatic background Spotify polling on mobile data", settings.syncWifiOnly) { v ->
                            scope.launch { settingsStore.update { it.copy(syncWifiOnly = v) } }
                        }
                        SettingsDivider()
                        SettingsSwitchRow(
                            title = "Share Live Music Profile & Activity",
                            subtitle = "Opt-in: share live song, minutes, play counts, top artists, playlists (with tracks) & history on Kacpify Live",
                            checked = settings.shareLiveListening,
                            onCheckedChange = onToggleLiveListening
                        )
                        SettingsDivider()
                        SettingsActionRow(
                            title = "Clear My Live Listening Status",
                            subtitle = "Immediately delete your live status from Firebase",
                            onClick = onClearLiveStatus
                        )
                        SettingsDivider()
                        SettingsActionRow(
                            title = "Migrate Legacy v1 Local Playlists to Spotify",
                            subtitle = "Moves any older local-only playlists directly onto your real Spotify account",
                            onClick = {
                                scope.launch {
                                    onShowToast("Checking for legacy local playlists...")
                                    val moved = repository.migrateAllLegacyLocalPlaylistsToSpotify()
                                    if (moved > 0) onShowToast("Migrated $moved playlist(s) to Spotify!")
                                    else onShowToast("All playlists are already 100% Spotify-native")
                                }
                            }
                        )
                        SettingsDivider()
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable(onClick = onLogout)
                                .padding(horizontal = 14.dp, vertical = 13.dp)
                        ) {
                            Text("Log out of Spotify", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = SpotifyError)
                            Text("Disconnect Spotify session and return to sign-in", style = MaterialTheme.typography.bodySmall, color = SpotifyTextSecondary)
                        }
                    }
                }
            }

            // ==================== 6. LYRICS STUDIO ====================
            if (sectionVisible(
                    SettingsTab.LYRICS,
                    "lyrics synced card font size alignment weight bold active highlight offset timing delay awake screen keep"
                )
            ) {
                item(key = "sec_lyrics") {
                    SettingsSectionHeader("Lyrics Studio")
                    SettingsCard {
                        SettingsSwitchRow("Inline Time-Synced Lyrics Card", "Show auto-scrolling lyrics card inside Now Playing", settings.showSyncedLyrics) { v ->
                            scope.launch { settingsStore.setShowSyncedLyrics(v) }
                        }
                        SettingsDivider()
                        SettingsRowSelector(
                            title = "Lyrics Font Size",
                            items = LyricsFontSize.entries,
                            selected = settings.lyricsFontSize,
                            label = { it.label },
                            onSelect = { s -> scope.launch { settingsStore.update { it.copy(lyricsFontSize = s) } } }
                        )
                        SettingsDivider()
                        SettingsRowSelector(
                            title = "Lyrics Text Alignment",
                            items = LyricsAlignment.entries,
                            selected = settings.lyricsAlignment,
                            label = { it.label },
                            onSelect = { a -> scope.launch { settingsStore.update { it.copy(lyricsAlignment = a) } } }
                        )
                        SettingsDivider()
                        SettingsRowSelector(
                            title = "Lyrics Font Weight",
                            items = LyricsWeight.entries,
                            selected = settings.lyricsFontWeight,
                            label = { it.label },
                            onSelect = { w -> scope.launch { settingsStore.update { it.copy(lyricsFontWeight = w) } } }
                        )
                        SettingsDivider()
                        SettingsRowSelector(
                            title = "Active Line Highlight",
                            items = LyricsActiveStyle.entries,
                            selected = settings.lyricsActiveStyle,
                            label = { it.label },
                            onSelect = { st -> scope.launch { settingsStore.update { it.copy(lyricsActiveStyle = st) } } }
                        )
                        SettingsDivider()
                        SettingsSliderRow(
                            title = "Lyrics Timing Offset",
                            valueLabel = "%+.1fs".format(settings.lyricsOffsetMs / 1000f),
                            value = settings.lyricsOffsetMs.toFloat(),
                            range = -2000f..2000f,
                            onValueChange = { v ->
                                val snapped = ((v / 100f).roundToInt() * 100L).coerceIn(-2000L, 2000L)
                                scope.launch { settingsStore.update { it.copy(lyricsOffsetMs = snapped) } }
                            }
                        )
                        SettingsDivider()
                        SettingsSwitchRow("Keep Screen Awake on Lyrics", "Prevent screen timeout while reading full-screen lyrics", settings.keepScreenAwakeOnLyrics) { v ->
                            scope.launch { settingsStore.update { it.copy(keepScreenAwakeOnLyrics = v) } }
                        }
                        SettingsDivider()
                        SettingsSwitchRow("Keep Screen Awake on Now Playing", "Keep display on while Now Playing is open", settings.keepScreenAwakeOnPlayer) { v ->
                            scope.launch { settingsStore.update { it.copy(keepScreenAwakeOnPlayer = v) } }
                        }
                    }
                }
            }

            // ==================== 7. OFFLINE, DOWNLOADS & STORAGE ====================
            if (sectionVisible(
                    SettingsTab.OFFLINE,
                    "offline mode download liked songs wifi only cache limit storage clear match history"
                )
            ) {
                item(key = "sec_offline") {
                    SettingsSectionHeader("Offline, Downloads & Storage")
                    SettingsCard {
                        SettingsSwitchRow("Offline Mode", "Play downloaded songs only without using mobile data", settings.offlineMode) { v ->
                            scope.launch { settingsStore.update { it.copy(offlineMode = v) } }
                        }
                        SettingsDivider()
                        SettingsSwitchRow("Auto-Download Liked Songs", "Automatically save newly liked songs offline", settings.autoDownloadLikedSongs) { v ->
                            scope.launch { settingsStore.update { it.copy(autoDownloadLikedSongs = v) } }
                        }
                        SettingsDivider()
                        SettingsSwitchRow("Download on Wi-Fi Only", "Never download songs over cellular data", settings.wifiOnlyDownloads) { v ->
                            scope.launch { settingsStore.update { it.copy(wifiOnlyDownloads = v) } }
                        }
                        SettingsDivider()
                        SettingsPillStrip(
                            title = "Audio Stream Cache Limit",
                            items = listOf(100, 250, 500, 1024, 2048),
                            selected = settings.audioCacheLimitMb,
                            label = { if (it >= 1024) "${it / 1024} GB" else "$it MB" },
                            onSelect = { mb -> scope.launch { settingsStore.update { it.copy(audioCacheLimitMb = mb) } } }
                        )
                        SettingsDivider()
                        SettingsActionRow(
                            title = "Clear audio stream cache",
                            subtitle = "Using ${formatBytes(cacheBytes)} • Offline downloads: ${formatBytes(downloadsBytes)}",
                            onClick = {
                                scope.launch {
                                    cacheBytes = withContext(Dispatchers.IO) {
                                        dataSourceFactory.clearCache()
                                        dataSourceFactory.getCacheSizeBytes()
                                    }
                                    onShowToast("Audio cache cleared")
                                }
                            }
                        )
                        SettingsDivider()
                        SettingsActionRow(
                            title = "Reset studio track match cache",
                            subtitle = "Re-match Spotify tracks to studio audio masters",
                            onClick = {
                                scope.launch {
                                    repository.clearStudioMatchCache()
                                    onShowToast("Match cache cleared")
                                }
                            }
                        )
                        SettingsDivider()
                        SettingsActionRow(
                            title = "Clear listening & search history",
                            subtitle = "Clears local Kacpify recents and search history",
                            onClick = {
                                scope.launch {
                                    repository.clearPlayHistory()
                                    repository.clearSearchHistory()
                                    onShowToast("History cleared")
                                }
                            }
                        )
                    }
                }
            }

            // ==================== 8. SYSTEM, BACKUP & KACPIFY 2.0 ====================
            if (sectionVisible(
                    SettingsTab.SYSTEM,
                    "system stats minutes plays backup export import restore json reset defaults update auto check version kacpify 2.0 setup wizard"
                )
            ) {
                item(key = "sec_system") {
                    SettingsSectionHeader("Stats, Backup & Kacpify 2.0")
                    SettingsCard {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(14.dp),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column {
                                Text("Kacpify Listening", fontSize = 11.5.sp, color = SpotifyTextSecondary)
                                Text("${(totalListeningMs / 60_000L)} min • $totalPlayCount plays", fontSize = 15.sp, fontWeight = FontWeight.ExtraBold, color = SpotifyTextPrimary)
                            }
                            Column(horizontalAlignment = Alignment.End) {
                                Text("Storage Used", fontSize = 11.5.sp, color = SpotifyTextSecondary)
                                Text(formatBytes(cacheBytes + downloadsBytes), fontSize = 15.sp, fontWeight = FontWeight.ExtraBold, color = accent)
                            }
                        }
                        SettingsDivider()
                        SettingsActionRow(
                            title = "Export Settings Backup (JSON)",
                            subtitle = "Copy & share your exact Kacpify 2.0 UI, theme & DSP preset",
                            onClick = {
                                scope.launch {
                                    val json = settingsStore.exportBackupJson()
                                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                    cm?.setPrimaryClip(ClipData.newPlainText("Kacpify 2.0 Settings", json))
                                    val intent = Intent(Intent.ACTION_SEND).apply {
                                        type = "text/plain"
                                        putExtra(Intent.EXTRA_TEXT, json)
                                    }
                                    context.startActivity(Intent.createChooser(intent, "Share Kacpify Settings Backup"))
                                    onShowToast("Settings JSON copied to clipboard")
                                }
                            }
                        )
                        SettingsDivider()
                        SettingsActionRow(
                            title = "Import Settings Backup (JSON)",
                            subtitle = "Restore a saved Kacpify 2.0 configuration",
                            onClick = { showImportJsonDialog = true }
                        )
                        SettingsDivider()
                        SettingsActionRow(
                            title = "Reset All Settings to Defaults",
                            subtitle = "Restores default dark theme, audio & gesture settings (keeps Spotify login)",
                            onClick = {
                                scope.launch {
                                    settingsStore.resetToDefaults()
                                    onShowToast("Settings reset to Kacpify 2.0 defaults")
                                }
                            }
                        )
                        SettingsDivider()
                        SettingsSwitchRow("Automatic Update Checks", "Silently check GitHub Releases for new permanently signed APKs", settings.autoCheckUpdates) { v ->
                            scope.launch { settingsStore.update { it.copy(autoCheckUpdates = v) } }
                        }
                        SettingsDivider()
                        SettingsActionRow(
                            title = "Check for Updates Now",
                            subtitle = "Kacpify v${BuildConfig.VERSION_NAME} • Permanent in-place signing active",
                            onClick = onCheckForUpdates
                        )
                        SettingsDivider()
                        SettingsActionRow(
                            title = "Re-run Setup Wizard",
                            subtitle = "Customize initial audio & appearance options again",
                            onClick = onRerunSetup
                        )
                    }
                }
            }
        }
    }

    // Custom Hex Accent Color Picker Dialog
    if (showHexDialog) {
        var hexInput by remember { mutableStateOf(settings.customAccentHex.ifBlank { "#1ED760" }) }
        val previewHex = KacpifySettings.parseCustomHexOrNull(hexInput)
        LiquidGlassDialog(onDismiss = { showHexDialog = false }) {
            Text("Custom Accent Hex", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, color = SpotifyTextPrimary)
            Spacer(Modifier.height(6.dp))
            Text("Enter any 6-digit hex color (e.g. #FF4D8D or #00E5FF).", style = MaterialTheme.typography.bodySmall, color = SpotifyTextSecondary)
            Spacer(Modifier.height(12.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(previewHex?.let { Color(it) } ?: SpotifyTextMuted)
                        .border(1.5.dp, Color.White.copy(alpha = 0.35f), CircleShape)
                )
                Spacer(Modifier.width(12.dp))
                OutlinedTextField(
                    value = hexInput,
                    onValueChange = { hexInput = it.take(7) },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = accent,
                        unfocusedBorderColor = Color.White.copy(alpha = 0.24f),
                        focusedTextColor = SpotifyTextPrimary,
                        unfocusedTextColor = SpotifyTextPrimary,
                        cursorColor = accent
                    ),
                    modifier = Modifier.weight(1f)
                )
            }
            Spacer(Modifier.height(16.dp))
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = { showHexDialog = false }) { Text("Cancel", color = SpotifyTextSecondary) }
                TextButton(
                    enabled = previewHex != null,
                    onClick = {
                        val normalized = "#" + hexInput.trim().removePrefix("#").uppercase()
                        showHexDialog = false
                        scope.launch { settingsStore.update { it.copy(customAccentHex = normalized) } }
                    }
                ) { Text("Apply", color = accent, fontWeight = FontWeight.ExtraBold) }
            }
        }
    }

    // Import Settings Backup JSON Dialog
    if (showImportJsonDialog) {
        var jsonInput by remember { mutableStateOf("") }
        LiquidGlassDialog(onDismiss = { showImportJsonDialog = false }) {
            Text("Import Settings Backup", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, color = SpotifyTextPrimary)
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = jsonInput,
                onValueChange = { jsonInput = it },
                maxLines = 5,
                placeholder = { Text("Paste Kacpify settings JSON...", color = SpotifyTextMuted) },
                shape = RoundedCornerShape(14.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = accent,
                    unfocusedBorderColor = Color.White.copy(alpha = 0.24f),
                    focusedTextColor = SpotifyTextPrimary,
                    unfocusedTextColor = SpotifyTextPrimary,
                    cursorColor = accent
                ),
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(14.dp))
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = { showImportJsonDialog = false }) { Text("Cancel", color = SpotifyTextSecondary) }
                TextButton(
                    enabled = jsonInput.isNotBlank(),
                    onClick = {
                        scope.launch {
                            val ok = settingsStore.importBackupJson(jsonInput)
                            showImportJsonDialog = false
                            onShowToast(if (ok) "Settings backup restored!" else "Invalid settings JSON")
                        }
                    }
                ) { Text("Restore", color = accent, fontWeight = FontWeight.ExtraBold) }
            }
        }
    }
}

@Composable
private fun SettingsDivider() {
    HorizontalDivider(color = Color.White.copy(alpha = 0.08f))
}

@Composable
private fun SettingsSectionHeader(title: String) {
    Text(
        text = title.uppercase(),
        fontSize = 11.5.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = 1.sp,
        color = LocalKacpifyAccent.current,
        modifier = Modifier.padding(start = 6.dp, bottom = 7.dp)
    )
}

@Composable
private fun SettingsCard(content: @Composable () -> Unit) {
    val surface = LocalKacpifySurface.current
    val glassOn = LocalGlassEnabled.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .then(
                if (glassOn) Modifier.appleGlassSurface(cornerRadius = 20.dp, fillAlpha = 0.11f, borderAlpha = 0.22f)
                else Modifier.clip(RoundedCornerShape(18.dp)).background(surface)
            )
    ) {
        content()
    }
}

@Composable
private fun SettingsSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    val accent = LocalKacpifyAccent.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) }
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = SpotifyTextPrimary)
            Spacer(Modifier.height(2.dp))
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = SpotifyTextSecondary)
        }
        Spacer(Modifier.width(12.dp))
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = SpotifyPureBlack,
                checkedTrackColor = accent,
                uncheckedThumbColor = SpotifyTextSecondary,
                uncheckedTrackColor = SpotifyDivider
            )
        )
    }
}

@Composable
private fun SettingsActionRow(
    title: String,
    subtitle: String,
    onClick: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 13.dp)
    ) {
        Text(title, style = MaterialTheme.typography.titleMedium, color = SpotifyTextPrimary)
        Spacer(Modifier.height(2.dp))
        Text(subtitle, style = MaterialTheme.typography.bodySmall, color = SpotifyTextSecondary)
    }
}

@Composable
private fun SettingsSliderRow(
    title: String,
    valueLabel: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit
) {
    val accent = LocalKacpifyAccent.current
    Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = SpotifyTextPrimary)
            Text(valueLabel, fontSize = 12.5.sp, fontWeight = FontWeight.Bold, color = accent)
        }
        Slider(
            value = value.coerceIn(range.start, range.endInclusive),
            onValueChange = onValueChange,
            valueRange = range,
            colors = SliderDefaults.colors(
                thumbColor = accent,
                activeTrackColor = accent,
                inactiveTrackColor = Color.White.copy(alpha = 0.14f)
            )
        )
    }
}

@Composable
private fun <T> SettingsRowSelector(
    title: String,
    items: List<T>,
    selected: T,
    label: (T) -> String,
    onSelect: (T) -> Unit
) {
    val accent = LocalKacpifyAccent.current
    Column(modifier = Modifier.padding(14.dp)) {
        Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = SpotifyTextPrimary)
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items.forEach { item ->
                SettingsChoiceChip(
                    text = label(item),
                    selected = item == selected,
                    accent = accent,
                    modifier = Modifier.weight(1f),
                    onClick = { onSelect(item) }
                )
            }
        }
    }
}

@Composable
private fun <T> SettingsPillStrip(
    title: String,
    items: List<T>,
    selected: T,
    label: (T) -> String,
    onSelect: (T) -> Unit
) {
    val accent = LocalKacpifyAccent.current
    Column(modifier = Modifier.padding(14.dp)) {
        Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = SpotifyTextPrimary)
        Spacer(Modifier.height(10.dp))
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(items) { item ->
                val isSel = item == selected
                Surface(
                    color = if (isSel) accent.copy(alpha = 0.22f) else Color.White.copy(alpha = 0.05f),
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, if (isSel) accent else Color.White.copy(alpha = 0.13f)),
                    modifier = Modifier.spotifyBounceClick(scaleDown = 0.94f) { onSelect(item) }
                ) {
                    Text(
                        text = label(item),
                        fontSize = 12.sp,
                        fontWeight = if (isSel) FontWeight.Bold else FontWeight.Medium,
                        color = if (isSel) accent else SpotifyTextPrimary,
                        modifier = Modifier.padding(horizontal = 13.dp, vertical = 8.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun SettingsChoiceChip(
    text: String,
    selected: Boolean,
    accent: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Surface(
        color = if (selected) accent.copy(alpha = 0.22f) else Color.White.copy(alpha = 0.05f),
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, if (selected) accent else Color.White.copy(alpha = 0.12f)),
        modifier = modifier.spotifyBounceClick(scaleDown = 0.93f, onClick = onClick)
    ) {
        Text(
            text = text,
            fontSize = 11.5.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            color = if (selected) accent else SpotifyTextPrimary,
            textAlign = TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.fillMaxWidth().padding(vertical = 9.dp, horizontal = 4.dp)
        )
    }
}

private fun formatBytes(bytes: Long): String {
    if (bytes <= 0L) return "0 MB"
    val mb = bytes / (1024.0 * 1024.0)
    return if (mb >= 1024.0) "%.2f GB".format(mb / 1024.0) else "%.1f MB".format(mb)
}
