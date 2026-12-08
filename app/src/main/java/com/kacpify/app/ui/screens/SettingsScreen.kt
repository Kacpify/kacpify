package com.kacpify.app.ui.screens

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
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Verified
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kacpify.app.BuildConfig
import com.kacpify.app.data.local.AppAccentColor
import com.kacpify.app.data.local.AppThemeMode
import com.kacpify.app.data.local.ArtworkCornerStyle
import com.kacpify.app.data.local.GlassIntensityPreset
import com.kacpify.app.data.local.GlassTintPreset
import com.kacpify.app.data.local.KacpifySettings
import com.kacpify.app.data.local.MotionIntensity
import com.kacpify.app.data.local.PerformanceMode
import com.kacpify.app.data.local.SettingsStore
import com.kacpify.app.data.model.AudioQuality
import com.kacpify.app.data.model.ExtractorMode
import com.kacpify.app.data.repository.DownloadManager
import com.kacpify.app.data.repository.MusicRepository
import com.kacpify.app.data.spotify.SpotifySession
import com.kacpify.app.player.KacpifyDataSourceFactory
import com.kacpify.app.ui.components.SpotifyUserAvatar
import com.kacpify.app.ui.components.rememberKacpifyHaptics
import com.kacpify.app.ui.components.spotifyBounceClick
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
import com.kacpify.app.ui.theme.SpotifyTextPrimary
import com.kacpify.app.ui.theme.SpotifyTextSecondary
import com.kacpify.app.ui.theme.rememberKacpifyGlassStyle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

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
    onCheckForUpdates: () -> Unit,
    onRerunSetup: () -> Unit,
    onLogout: () -> Unit,
    onShowToast: (String) -> Unit
) {
    val scope = rememberCoroutineScope()
    val settings by settingsStore.settingsFlow.collectAsState(initial = KacpifySettings())
    val pendingSyncCount by repository.observePendingSpotifyLikeCount().collectAsState(initial = 0)
    val syncState by repository.observeSpotifySyncState().collectAsState()
    val accent = LocalKacpifyAccent.current
    val bgColor = LocalKacpifyBackground.current
    val glassOn = LocalGlassEnabled.current
    val perfTier = LocalPerformanceTier.current
    val useRealBackdrop = glassOn && perfTier != PerformanceTier.LITE
    val haptics = rememberKacpifyHaptics()

    // Fixed: Load disk sizes off Main Thread so entering Settings stays 120fps!
    var cacheBytes by remember { mutableLongStateOf(0L) }
    var downloadsBytes by remember { mutableLongStateOf(0L) }
    LaunchedEffect(Unit) {
        val (c, d) = withContext(Dispatchers.IO) {
            dataSourceFactory.getCacheSizeBytes() to downloadManager.getDownloadsSizeBytes()
        }
        cacheBytes = c
        downloadsBytes = d
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .then(if (glassOn) Modifier else Modifier.background(bgColor))
            .statusBarsPadding()
    ) {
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
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = "Back",
                    tint = SpotifyTextPrimary
                )
            }
            Spacer(Modifier.width(12.dp))
            Text(
                text = "Settings",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Black,
                color = SpotifyTextPrimary
            )
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = bottomContentPadding + 28.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Interactive Liquid Glass Studio (Real optical lens preview over crisp colored stripes!)
            item {
                SettingsSectionHeader("Liquid Glass")
                SettingsCard {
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
                            .height(112.dp)
                            .clip(RoundedCornerShape(18.dp)),
                        contentAlignment = Alignment.Center
                    ) {
                        // Crisp high-contrast color bands so optical refraction & chromatic edges are unmistakably visible!
                        Row(
                            modifier = Modifier
                                .fillMaxSize()
                                .liquidGlassBackdropSource(if (useRealBackdrop) previewBackdrop else null)
                        ) {
                            val bands = listOf(
                                Color(0xFF0F172A),
                                accent,
                                Color(0xFF1E293B),
                                Color(0xFFFA2D48),
                                Color(0xFF38BDF8),
                                Color(0xFF18181B),
                                Color(0xFFA855F7)
                            )
                            bands.forEach { c ->
                                Box(modifier = Modifier.weight(1f).fillMaxSize().background(c))
                            }
                        }

                        // Real floating AGSL Liquid Glass preview pill sitting over the color bands
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(0.84f)
                                .height(62.dp)
                                .then(
                                    if (glassOn) {
                                        Modifier.liquidGlass(
                                            enabled = true,
                                            backdrop = if (useRealBackdrop) previewBackdrop else null,
                                            style = previewStyle,
                                            touchState = previewTouch
                                        )
                                    } else {
                                        Modifier.clip(RoundedCornerShape(26.dp)).background(Color(0xDD1C1C1E))
                                    }
                                )
                                .pointerInput(Unit) {
                                    detectDragGestures(
                                        onDragStart = { pos ->
                                            haptics.tick()
                                            previewTouch.onDown(scope, pos)
                                        },
                                        onDrag = { change, _ ->
                                            change.consume()
                                            previewTouch.onMove(change.position)
                                        },
                                        onDragEnd = { previewTouch.onUpOrCancel(scope) },
                                        onDragCancel = { previewTouch.onUpOrCancel(scope) }
                                    )
                                }
                                .padding(horizontal = 18.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text(
                                    text = "${settings.themeMode.label} • ${settings.glassIntensity.label}",
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = Color.White,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "Drag finger here to test optical lens",
                                    fontSize = 11.sp,
                                    color = Color.White.copy(alpha = 0.78f),
                                    maxLines = 1
                                )
                            }
                        }
                    }

                    HorizontalDivider(color = Color.White.copy(alpha = 0.09f))

                    // Theme Mode Selector
                    Column(modifier = Modifier.padding(14.dp)) {
                        Text("Visual Engine", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = SpotifyTextPrimary)
                        Spacer(Modifier.height(10.dp))
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(AppThemeMode.entries) { mode ->
                                val selected = settings.themeMode == mode
                                Surface(
                                    color = if (selected) accent.copy(alpha = 0.22f) else Color.White.copy(alpha = 0.05f),
                                    shape = RoundedCornerShape(14.dp),
                                    border = BorderStroke(1.2.dp, if (selected) accent else Color.White.copy(alpha = 0.14f)),
                                    modifier = Modifier.spotifyBounceClick(scaleDown = 0.94f) {
                                        scope.launch { settingsStore.setThemeMode(mode) }
                                    }
                                ) {
                                    Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                                        Text(
                                            text = mode.label,
                                            fontSize = 13.sp,
                                            fontWeight = FontWeight.ExtraBold,
                                            color = if (selected) accent else SpotifyTextPrimary
                                        )
                                        Text(
                                            text = if (mode.isGlass) "GPU Refraction" else "Classic Flat",
                                            fontSize = 10.5.sp,
                                            color = SpotifyTextSecondary
                                        )
                                    }
                                }
                            }
                        }
                    }

                    if (settings.isLiquidGlassEnabled) {
                        HorizontalDivider(color = Color.White.copy(alpha = 0.09f))

                        // Glass Optical Intensity
                        Column(modifier = Modifier.padding(14.dp)) {
                            Text("Optical Refraction Strength", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = SpotifyTextPrimary)
                            Spacer(Modifier.height(10.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                GlassIntensityPreset.entries.forEach { preset ->
                                    val selected = settings.glassIntensity == preset
                                    Surface(
                                        color = if (selected) accent.copy(alpha = 0.22f) else Color.White.copy(alpha = 0.05f),
                                        shape = RoundedCornerShape(12.dp),
                                        border = BorderStroke(1.dp, if (selected) accent else Color.White.copy(alpha = 0.12f)),
                                        modifier = Modifier
                                            .weight(1f)
                                            .spotifyBounceClick(scaleDown = 0.93f) {
                                                scope.launch { settingsStore.setGlassIntensity(preset) }
                                            }
                                    ) {
                                        Text(
                                            text = if (preset == GlassIntensityPreset.FROSTED) "Frosted" else preset.label,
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
                            }
                        }

                        HorizontalDivider(color = Color.White.copy(alpha = 0.09f))

                        // Glass Tint Medium
                        Column(modifier = Modifier.padding(14.dp)) {
                            Text("Glass Medium Tint", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = SpotifyTextPrimary)
                            Spacer(Modifier.height(10.dp))
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                items(GlassTintPreset.entries) { preset ->
                                    val selected = settings.glassTintPreset == preset
                                    Surface(
                                        color = if (selected) accent.copy(alpha = 0.22f) else Color.White.copy(alpha = 0.05f),
                                        shape = RoundedCornerShape(50),
                                        border = BorderStroke(1.dp, if (selected) accent else Color.White.copy(alpha = 0.14f)),
                                        modifier = Modifier.spotifyBounceClick(scaleDown = 0.93f) {
                                            scope.launch { settingsStore.setGlassTintPreset(preset) }
                                        }
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .size(12.dp)
                                                    .clip(CircleShape)
                                                    .background(if (preset == GlassTintPreset.CRYSTAL_CLEAR) Color.White.copy(alpha = 0.8f) else Color(preset.colorHex))
                                            )
                                            Spacer(Modifier.width(7.dp))
                                            Text(
                                                text = preset.label,
                                                fontSize = 12.sp,
                                                fontWeight = if (selected) FontWeight.ExtraBold else FontWeight.Medium,
                                                color = if (selected) accent else SpotifyTextPrimary
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        HorizontalDivider(color = Color.White.copy(alpha = 0.09f))
                        SettingsSwitchRow(
                            title = "Gravity-Sensor Specular Rim",
                            subtitle = "Shifts sapphire crystal catchlights smoothly as you tilt your phone (0 recompositions)",
                            checked = settings.sensorSpecularEnabled,
                            onCheckedChange = { scope.launch { settingsStore.setSensorSpecularEnabled(it) } }
                        )
                    }

                    HorizontalDivider(color = Color.White.copy(alpha = 0.09f))

                    // Performance Mode Selector (Auto budget-phone optimization)
                    Column(modifier = Modifier.padding(14.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Performance Mode", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = SpotifyTextPrimary)
                            Text(
                                text = "Active: ${perfTier.name.lowercase().replaceFirstChar { it.uppercase() }}",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = accent
                            )
                        }
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = settings.performanceMode.subtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = SpotifyTextSecondary
                        )
                        Spacer(Modifier.height(10.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            PerformanceMode.entries.forEach { pm ->
                                val selected = settings.performanceMode == pm
                                Surface(
                                    color = if (selected) accent.copy(alpha = 0.22f) else Color.White.copy(alpha = 0.05f),
                                    shape = RoundedCornerShape(12.dp),
                                    border = BorderStroke(1.dp, if (selected) accent else Color.White.copy(alpha = 0.12f)),
                                    modifier = Modifier
                                        .weight(1f)
                                        .spotifyBounceClick(scaleDown = 0.93f) {
                                            scope.launch { settingsStore.setPerformanceMode(pm) }
                                        }
                                ) {
                                    Text(
                                        text = pm.label,
                                        fontSize = 12.sp,
                                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                        color = if (selected) accent else SpotifyTextPrimary,
                                        textAlign = TextAlign.Center,
                                        maxLines = 1,
                                        modifier = Modifier.fillMaxWidth().padding(vertical = 9.dp, horizontal = 4.dp)
                                    )
                                }
                            }
                        }
                    }

                    HorizontalDivider(color = Color.White.copy(alpha = 0.09f))

                    // Motion Physics Intensity
                    Column(modifier = Modifier.padding(14.dp)) {
                        Text("Motion & Swipe Physics", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = SpotifyTextPrimary)
                        Spacer(Modifier.height(10.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            MotionIntensity.entries.forEach { m ->
                                val selected = settings.motionIntensity == m
                                Surface(
                                    color = if (selected) accent.copy(alpha = 0.22f) else Color.White.copy(alpha = 0.05f),
                                    shape = RoundedCornerShape(12.dp),
                                    border = BorderStroke(1.dp, if (selected) accent else Color.White.copy(alpha = 0.12f)),
                                    modifier = Modifier
                                        .weight(1f)
                                        .spotifyBounceClick(scaleDown = 0.93f) {
                                            scope.launch { settingsStore.setMotionIntensity(m) }
                                        }
                                ) {
                                    Text(
                                        text = m.label,
                                        fontSize = 12.5.sp,
                                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                        color = if (selected) accent else SpotifyTextPrimary,
                                        textAlign = TextAlign.Center,
                                        maxLines = 1,
                                        modifier = Modifier.fillMaxWidth().padding(vertical = 9.dp, horizontal = 6.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Connected Spotify Account
            item {
                SettingsSectionHeader("Spotify Account")
                SettingsCard {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        SpotifyUserAvatar(session = session, size = 48.dp, onClick = {})
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    text = session.displayName.ifBlank { "Spotify User" },
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = SpotifyTextPrimary
                                )
                                Spacer(Modifier.width(5.dp))
                                Icon(
                                    imageVector = Icons.Rounded.Verified,
                                    contentDescription = "Connected",
                                    tint = accent,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                            Text(
                                text = session.email.ifBlank { "Connected Spotify account (${session.country})" },
                                style = MaterialTheme.typography.bodySmall,
                                color = SpotifyTextSecondary
                            )
                        }
                    }
                    HorizontalDivider(color = Color.White.copy(alpha = 0.09f))
                    SettingsActionRow(
                        title = "Sync Spotify playlists & Liked Songs",
                        subtitle = when {
                            syncState.isSyncing -> "Syncing with Spotify right now..."
                            pendingSyncCount > 0 -> "$pendingSyncCount pending like change(s) queued — tap to sync immediately"
                            syncState.lastDiagnostic.isNotBlank() -> "${syncState.lastDiagnostic} • tap to sync now"
                            else -> "Two-way real-time sync active • tap to pull latest playlists & Liked Songs now"
                        },
                        onClick = onSyncSpotify
                    )
                    HorizontalDivider(color = Color.White.copy(alpha = 0.09f))
                    SettingsActionRow(
                        title = "Re-run setup options wizard",
                        subtitle = "Customize your initial audio & appearance options again",
                        onClick = onRerunSetup
                    )
                    HorizontalDivider(color = Color.White.copy(alpha = 0.09f))
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(onClick = onLogout)
                            .padding(horizontal = 14.dp, vertical = 13.dp)
                    ) {
                        Text(
                            text = "Log out",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = SpotifyError
                        )
                        Text(
                            text = "Disconnect Spotify account and return to sign-in",
                            style = MaterialTheme.typography.bodySmall,
                            color = SpotifyTextSecondary
                        )
                    }
                }
            }

            // Theme & Appearance Customization
            item {
                SettingsSectionHeader("Appearance & Customization")
                SettingsCard {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Text("Theme Accent Color", style = MaterialTheme.typography.titleMedium, color = SpotifyTextPrimary)
                        Spacer(Modifier.height(10.dp))
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            items(AppAccentColor.entries) { opt ->
                                val selected = settings.accentColor == opt
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    modifier = Modifier.spotifyBounceClick(scaleDown = 0.88f) {
                                        scope.launch { settingsStore.setAccentColor(opt) }
                                    }
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(38.dp)
                                            .clip(CircleShape)
                                            .background(Color(opt.colorHex))
                                            .border(
                                                width = if (selected) 2.5.dp else 0.dp,
                                                color = if (selected) Color.White else Color.Transparent,
                                                shape = CircleShape
                                            ),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        if (selected) {
                                            Icon(Icons.Rounded.Check, contentDescription = null, tint = SpotifyPureBlack, modifier = Modifier.size(20.dp))
                                        }
                                    }
                                    Spacer(Modifier.height(4.dp))
                                    Text(
                                        text = opt.label.split(" ").first(),
                                        fontSize = 10.sp,
                                        color = if (selected) Color.White else SpotifyTextSecondary
                                    )
                                }
                            }
                        }
                    }

                    HorizontalDivider(color = Color.White.copy(alpha = 0.09f))

                    Column(modifier = Modifier.padding(14.dp)) {
                        Text("Artwork Corner Style", style = MaterialTheme.typography.titleMedium, color = SpotifyTextPrimary)
                        Spacer(Modifier.height(10.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            ArtworkCornerStyle.entries.forEach { style ->
                                val selected = settings.artworkCornerStyle == style
                                Surface(
                                    color = if (selected) accent.copy(alpha = 0.18f) else Color.Transparent,
                                    shape = RoundedCornerShape(10.dp),
                                    border = BorderStroke(1.dp, if (selected) accent else SpotifyDivider),
                                    modifier = Modifier
                                        .weight(1f)
                                        .spotifyBounceClick(scaleDown = 0.94f) {
                                            scope.launch { settingsStore.setArtworkCornerStyle(style) }
                                        }
                                ) {
                                    Text(
                                        text = style.label,
                                        fontSize = 13.sp,
                                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                        color = if (selected) accent else SpotifyTextPrimary,
                                        modifier = Modifier.padding(vertical = 9.dp, horizontal = 12.dp)
                                    )
                                }
                            }
                        }
                    }

                    HorizontalDivider(color = Color.White.copy(alpha = 0.09f))
                    SettingsSwitchRow(
                        title = "AMOLED Pure Black Mode",
                        subtitle = "Uses #000000 pure black voids across all screens",
                        checked = settings.oledBlackMode,
                        onCheckedChange = { scope.launch { settingsStore.setOledBlackMode(it) } }
                    )
                    HorizontalDivider(color = Color.White.copy(alpha = 0.09f))
                    SettingsSwitchRow(
                        title = "Dynamic Album Colors",
                        subtitle = "Drive Fluid Mesh, Now Playing & Mini-Player aura from cover art",
                        checked = settings.dynamicArtworkColors,
                        onCheckedChange = { scope.launch { settingsStore.setDynamicArtworkColors(it) } }
                    )
                    HorizontalDivider(color = Color.White.copy(alpha = 0.09f))
                    SettingsSwitchRow(
                        title = "Smooth Motion & Animations",
                        subtitle = "Enable spring bounce, swipe actions, 3D tilts & animated mesh",
                        checked = settings.animationsEnabled,
                        onCheckedChange = { scope.launch { settingsStore.setAnimationsEnabled(it) } }
                    )
                    HorizontalDivider(color = Color.White.copy(alpha = 0.09f))
                    SettingsSwitchRow(
                        title = "Show Stream Bitrate & Codec",
                        subtitle = "Displays OPUS / AAC quality label in Now Playing",
                        checked = settings.showCodecBadge,
                        onCheckedChange = { scope.launch { settingsStore.setShowCodecBadge(it) } }
                    )
                }
            }

            // Playback & Studio Audio
            item {
                SettingsSectionHeader("Playback & Audio Matching")
                SettingsCard {
                    SettingsSwitchRow(
                        title = "Official Studio Songs Only",
                        subtitle = "Strictly match Spotify ISRC & YouTube Music ATV studio masters (filters out music videos)",
                        checked = settings.strictOfficialSongs,
                        onCheckedChange = { scope.launch { settingsStore.setStrictOfficialSongs(it) } }
                    )
                    HorizontalDivider(color = Color.White.copy(alpha = 0.09f))
                    SettingsSwitchRow(
                        title = "Skip Silence",
                        subtitle = "Automatically trims silent gaps in tracks",
                        checked = settings.skipSilence,
                        onCheckedChange = { scope.launch { settingsStore.setSkipSilence(it) } }
                    )
                    HorizontalDivider(color = Color.White.copy(alpha = 0.09f))
                    SettingsSwitchRow(
                        title = "Autoplay Similar Songs",
                        subtitle = "Keep playing similar studio tracks automatically when your queue ends",
                        checked = settings.autoplayRadio,
                        onCheckedChange = { scope.launch { settingsStore.setAutoplayRadio(it) } }
                    )
                    HorizontalDivider(color = Color.White.copy(alpha = 0.09f))
                    SettingsSwitchRow(
                        title = "Time-Synced Lyrics",
                        subtitle = "Display live scrolling lyrics card in Now Playing",
                        checked = settings.showSyncedLyrics,
                        onCheckedChange = { scope.launch { settingsStore.setShowSyncedLyrics(it) } }
                    )
                }
            }

            // Audio Quality
            item {
                SettingsSectionHeader("Streaming Audio Quality")
                SettingsCard {
                    AudioQuality.entries.forEachIndexed { idx, quality ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { scope.launch { settingsStore.setAudioQuality(quality) } }
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(quality.label, style = MaterialTheme.typography.titleMedium, color = SpotifyTextPrimary)
                                Text(quality.subtitle, style = MaterialTheme.typography.bodySmall, color = SpotifyTextSecondary)
                            }
                            RadioButton(
                                selected = settings.audioQuality == quality,
                                onClick = { scope.launch { settingsStore.setAudioQuality(quality) } },
                                colors = RadioButtonDefaults.colors(selectedColor = accent)
                            )
                        }
                        if (idx < AudioQuality.entries.lastIndex) HorizontalDivider(color = Color.White.copy(alpha = 0.09f))
                    }
                }
            }

            // YouTube Music Audio Engine
            item {
                SettingsSectionHeader("YouTube Music Stream Engine")
                SettingsCard {
                    ExtractorMode.entries.forEachIndexed { idx, mode ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { scope.launch { settingsStore.setExtractorMode(mode) } }
                                .padding(horizontal = 14.dp, vertical = 10.dp),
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
                        if (idx < ExtractorMode.entries.lastIndex) HorizontalDivider(color = Color.White.copy(alpha = 0.09f))
                    }
                }
            }

            // Storage & Cache
            item {
                SettingsSectionHeader("Storage & Cache")
                SettingsCard {
                    SettingsActionRow(
                        title = "Clear audio stream cache",
                        subtitle = "Currently using ${formatBytes(cacheBytes)}",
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
                    HorizontalDivider(color = Color.White.copy(alpha = 0.09f))
                    SettingsActionRow(
                        title = "Reset studio track match cache",
                        subtitle = "Re-match Spotify tracks to YouTube Music studio masters",
                        onClick = {
                            scope.launch {
                                repository.clearStudioMatchCache()
                                onShowToast("Track match cache reset")
                            }
                        }
                    )
                    HorizontalDivider(color = Color.White.copy(alpha = 0.09f))
                    SettingsActionRow(
                        title = "Fix playlist track covers cache",
                        subtitle = "Repairs any cached tracks that saved a playlist cover instead of album art",
                        onClick = {
                            scope.launch {
                                repository.repairBrokenArtworkCache()
                                onShowToast("Artwork cache repaired")
                            }
                        }
                    )
                    HorizontalDivider(color = Color.White.copy(alpha = 0.09f))
                    SettingsActionRow(
                        title = "Offline downloads",
                        subtitle = "Using ${formatBytes(downloadsBytes)} on device",
                        onClick = {
                            scope.launch {
                                downloadsBytes = withContext(Dispatchers.IO) { downloadManager.getDownloadsSizeBytes() }
                                onShowToast("Manage offline tracks in Your Library -> Downloaded")
                            }
                        }
                    )
                    HorizontalDivider(color = Color.White.copy(alpha = 0.09f))
                    SettingsActionRow(
                        title = "Clear search & listening history",
                        subtitle = "Clears local recents, Wrapped counts, and search queries",
                        onClick = {
                            scope.launch {
                                repository.clearSearchHistory()
                                repository.clearPlayHistory()
                                onShowToast("History cleared")
                            }
                        }
                    )
                }
            }

            // About & Updates
            item {
                SettingsSectionHeader("About & Updates")
                SettingsCard {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text(
                            text = "Kacpify v${BuildConfig.VERSION_NAME}",
                            style = MaterialTheme.typography.titleLarge,
                            color = accent,
                            fontWeight = FontWeight.Black
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "Real two-way Spotify sync, zero-lag adaptive performance engine, autofocus lyrics, and studio YouTube Music streaming.",
                            style = MaterialTheme.typography.bodySmall,
                            color = SpotifyTextSecondary
                        )
                    }
                    HorizontalDivider(color = Color.White.copy(alpha = 0.09f))
                    SettingsActionRow(
                        title = "Check for app updates",
                        subtitle = "Checks GitHub Releases (Kacpify/kacpify) for newer APKs",
                        onClick = onCheckForUpdates
                    )
                }
            }
        }
    }
}

@Composable
private fun SettingsSectionHeader(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.titleMedium,
        color = LocalKacpifyAccent.current,
        fontWeight = FontWeight.ExtraBold,
        modifier = Modifier.padding(bottom = 6.dp, top = 4.dp, start = 4.dp)
    )
}

@Composable
private fun SettingsCard(content: @Composable () -> Unit) {
    val glassOn = LocalGlassEnabled.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .then(
                if (glassOn) Modifier.appleGlassSurface(cornerRadius = 18.dp, fillAlpha = 0.08f, borderAlpha = 0.16f)
                else Modifier
                    .clip(RoundedCornerShape(14.dp))
                    .background(LocalKacpifySurface.current)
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
    val haptics = rememberKacpifyHaptics()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable {
                haptics.tap()
                onCheckedChange(!checked)
            }
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = SpotifyTextPrimary)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = SpotifyTextSecondary)
        }
        Spacer(Modifier.width(10.dp))
        Switch(
            checked = checked,
            onCheckedChange = {
                haptics.tap()
                onCheckedChange(it)
            },
            colors = SwitchDefaults.colors(
                checkedThumbColor = SpotifyPureBlack,
                checkedTrackColor = accent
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
            .spotifyBounceClick(scaleDown = 0.98f, enable3DTilt = false, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 13.dp)
    ) {
        Text(title, style = MaterialTheme.typography.titleMedium, color = SpotifyTextPrimary)
        Spacer(Modifier.height(2.dp))
        Text(subtitle, style = MaterialTheme.typography.bodySmall, color = SpotifyTextSecondary)
    }
}

private fun formatBytes(bytes: Long): String {
    if (bytes <= 0L) return "0 MB"
    val mb = bytes / (1024.0 * 1024.0)
    return if (mb < 1024.0) "%.1f MB".format(mb) else "%.2f GB".format(mb / 1024.0)
}
