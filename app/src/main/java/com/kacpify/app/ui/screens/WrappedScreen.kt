package com.kacpify.app.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateIntAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.LibraryAdd
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kacpify.app.data.model.Track
import com.kacpify.app.data.spotify.SpotifySession
import com.kacpify.app.ui.components.KacpifyArtwork
import com.kacpify.app.ui.components.SpotifyUserAvatar
import com.kacpify.app.ui.components.rememberKacpifyHaptics
import com.kacpify.app.ui.components.spotifyBounceClick
import com.kacpify.app.ui.components.staggeredSpringEntrance
import com.kacpify.app.ui.glass.FluidMeshBackdrop
import com.kacpify.app.ui.glass.LiquidGlassTier
import com.kacpify.app.ui.glass.LocalLiquidGlassBackdrop
import com.kacpify.app.ui.glass.LocalLiquidGlassComposite
import com.kacpify.app.ui.glass.liquidGlass
import com.kacpify.app.ui.glass.liquidGlassBackdropSource
import com.kacpify.app.ui.glass.rememberGlassTouchState
import com.kacpify.app.ui.glass.rememberLiquidGlassBackdrop
import com.kacpify.app.ui.theme.LocalGlassEnabled
import com.kacpify.app.ui.theme.LocalKacpifyAccent
import com.kacpify.app.ui.theme.LocalPerformanceTier
import com.kacpify.app.ui.theme.PerformanceTier
import com.kacpify.app.ui.theme.SpotifyPureBlack
import com.kacpify.app.ui.theme.rememberKacpifyGlassStyle
import kotlinx.coroutines.launch

data class WrappedStats(
    val userName: String,
    val totalMinutes: Int,
    val totalStreams: Int,
    val topTracks: List<Track>,
    val topArtists: List<Pair<String, Track?>>,
    val soundAura: String,
    val topGenre: String
)

fun buildWrappedStats(
    session: SpotifySession,
    mostPlayed: List<Track>,
    likedTracks: List<Track>,
    recentlyPlayed: List<Track>,
    totalPlayCount: Int,
    totalListeningMs: Long
): WrappedStats {
    val mergedTracks = (mostPlayed + recentlyPlayed + likedTracks)
        .distinctBy { it.id }

    val artistCounts = LinkedHashMap<String, Pair<Int, Track>>()
    mergedTracks.forEachIndexed { idx, track ->
        val primaryArtist = track.artist.split(",", "&").first().trim().ifBlank { "Various Artists" }
        val weight = if (idx < mostPlayed.size) 5 else 2
        val cur = artistCounts[primaryArtist]
        if (cur == null) {
            artistCounts[primaryArtist] = weight to track
        } else {
            artistCounts[primaryArtist] = (cur.first + weight) to cur.second
        }
    }

    val topArtists = artistCounts.entries
        .sortedByDescending { it.value.first }
        .take(5)
        .map { it.key to it.value.second }

    val trackedMins = (totalListeningMs / 60_000L).toInt()
    val displayMinutes = if (trackedMins >= 5) trackedMins else (mergedTracks.size * 18).coerceAtLeast(120)
    val displayStreams = if (totalPlayCount > 0) totalPlayCount else (mergedTracks.size * 4).coerceAtLeast(24)

    val auras = listOf(
        "Midnight Electric",
        "Golden Synthwave",
        "Velvet Late-Night",
        "High-Voltage Pulse"
    )
    val aura = auras[(displayMinutes + mergedTracks.size) % auras.size]

    return WrappedStats(
        userName = session.displayName.ifBlank { "Listener" },
        totalMinutes = displayMinutes,
        totalStreams = displayStreams,
        topTracks = mergedTracks.take(5),
        topArtists = topArtists,
        soundAura = aura,
        topGenre = if (mergedTracks.any { it.artist.contains("Weeknd", true) || it.artist.contains("Daft", true) }) {
            "Synth-Pop & Electronic"
        } else {
            "Modern Studio Hits"
        }
    )
}

@Composable
fun WrappedStoryScreen(
    stats: WrappedStats,
    session: SpotifySession,
    onClose: () -> Unit,
    onPlayTopTracks: (List<Track>, Int) -> Unit,
    onSaveTopSongsPlaylist: (List<Track>) -> Unit,
    onShareSummary: (WrappedStats) -> Unit
) {
    val totalSlides = 6
    val accent = LocalKacpifyAccent.current
    val glassOn = LocalGlassEnabled.current
    val haptics = rememberKacpifyHaptics()
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current

    var currentSlide by remember { mutableIntStateOf(0) }
    var slideDir by remember { mutableIntStateOf(1) }
    var isPaused by remember { mutableStateOf(false) }

    val progressAnim = remember { Animatable(0f) }
    val swipeDownY = remember { Animatable(0f) }
    val closeThresholdPx = with(density) { 140.dp.toPx() }
    val wrappedBackdrop = rememberLiquidGlassBackdrop()

    LaunchedEffect(currentSlide, isPaused) {
        if (isPaused) return@LaunchedEffect
        progressAnim.snapTo(0f)
        progressAnim.animateTo(
            targetValue = 1f,
            animationSpec = tween(durationMillis = 6500, easing = LinearEasing)
        )
        if (currentSlide < totalSlides - 1) {
            slideDir = 1
            currentSlide += 1
        }
    }

    val slidePalettes = remember {
        listOf(
            listOf(Color(0xFF4C1D95), Color(0xFF1A0B2E), Color(0xFFEC4899), Color(0xFF0F172A)),
            listOf(Color(0xFF14532D), Color(0xFF052E16), Color(0xFF1ED760), Color(0xFF064E3B)),
            listOf(Color(0xFF9D174D), Color(0xFF4A044E), Color(0xFFF43F5E), Color(0xFF1E1B4B)),
            listOf(Color(0xFF1D4ED8), Color(0xFF0C4A6E), Color(0xFF38BDF8), Color(0xFF1E1B4B)),
            listOf(Color(0xFFEA580C), Color(0xFF7C2D12), Color(0xFFFACC15), Color(0xFF18181B)),
            listOf(Color(0xFF312E81), Color(0xFF111827), Color(0xFF10B981), Color(0xFF065F46))
        )
    }

    val palette = slidePalettes[currentSlide % slidePalettes.size]
    val dragFrac = (swipeDownY.value / (closeThresholdPx * 2f)).coerceIn(0f, 1f)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .graphicsLayer {
                val sc = 1f - 0.10f * dragFrac
                translationY = swipeDownY.value
                scaleX = sc
                scaleY = sc
                shape = RoundedCornerShape((32f * dragFrac).dp)
                clip = dragFrac > 0.01f
            }
            .pointerInput(currentSlide) {
                var horizAccum = 0f
                detectHorizontalDragGestures(
                    onDragStart = {
                        horizAccum = 0f
                        isPaused = true
                    },
                    onHorizontalDrag = { _, drag -> horizAccum += drag },
                    onDragEnd = {
                        isPaused = false
                        if (horizAccum < -65f && currentSlide < totalSlides - 1) {
                            haptics.snap()
                            slideDir = 1
                            currentSlide += 1
                        } else if (horizAccum > 65f && currentSlide > 0) {
                            haptics.snap()
                            slideDir = -1
                            currentSlide -= 1
                        }
                    },
                    onDragCancel = { isPaused = false }
                )
            }
            .pointerInput(Unit) {
                detectVerticalDragGestures(
                    onDragStart = { isPaused = true },
                    onVerticalDrag = { _, drag ->
                        val next = (swipeDownY.value + drag).coerceAtLeast(0f)
                        scope.launch { swipeDownY.snapTo(next) }
                    },
                    onDragEnd = {
                        isPaused = false
                        if (swipeDownY.value >= closeThresholdPx) {
                            haptics.snap()
                            onClose()
                        } else {
                            scope.launch {
                                swipeDownY.animateTo(0f, spring(dampingRatio = 0.65f, stiffness = Spring.StiffnessMedium))
                            }
                        }
                    },
                    onDragCancel = {
                        isPaused = false
                        scope.launch { swipeDownY.animateTo(0f, spring(dampingRatio = 0.7f)) }
                    }
                )
            }
            .pointerInput(currentSlide) {
                detectTapGestures(
                    onPress = {
                        isPaused = true
                        tryAwaitRelease()
                        isPaused = false
                    },
                    onTap = { offset ->
                        if (offset.x < size.width * 0.34f) {
                            if (currentSlide > 0) {
                                haptics.tick()
                                slideDir = -1
                                currentSlide -= 1
                            }
                        } else {
                            if (currentSlide < totalSlides - 1) {
                                haptics.tick()
                                slideDir = 1
                                currentSlide += 1
                            }
                        }
                    }
                )
            }
    ) {
    val perfTier = LocalPerformanceTier.current
    val useRealBackdrop = glassOn && perfTier != PerformanceTier.LITE
    Box(
        modifier = Modifier
            .fillMaxSize()
            .liquidGlassBackdropSource(if (useRealBackdrop) wrappedBackdrop else null)
    ) {
            FluidMeshBackdrop(
                primaryColor = palette[0],
                secondaryColor = palette[1],
                accentColor = palette[2],
                mutedColor = palette[3],
                isPlaying = !isPaused,
                pureBlack = false,
                intensity = 0.94f,
                backdropState = wrappedBackdrop
            )
        }

        CompositionLocalProvider(
            LocalLiquidGlassBackdrop provides if (useRealBackdrop) wrappedBackdrop else null,
            LocalLiquidGlassComposite provides null
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .padding(horizontal = 18.dp, vertical = 10.dp)
            ) {
                // Story Progress Bars
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    repeat(totalSlides) { idx ->
                        val fill = when {
                            idx < currentSlide -> 1f
                            idx == currentSlide -> progressAnim.value
                            else -> 0f
                        }
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(3.5.dp)
                                .clip(RoundedCornerShape(2.dp))
                                .background(Color.White.copy(alpha = 0.28f))
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth(fill)
                                    .fillMaxHeight()
                                    .background(Color.White)
                            )
                        }
                    }
                }

                // Header bar with user & Glass Close button
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    SpotifyUserAvatar(session = session, size = 32.dp, onClick = {})
                    Spacer(Modifier.width(10.dp))
                    Text(
                        text = "2026 WRAPPED",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Black,
                        letterSpacing = 1.8.sp,
                        color = Color.White,
                        modifier = Modifier.weight(1f)
                    )
                    val closeStyle = rememberKacpifyGlassStyle(cornerRadius = 19.dp, surfaceAlpha = 0.16f, tier = LiquidGlassTier.SURFACE)
                    Box(
                        modifier = Modifier
                            .size(38.dp)
                            .then(if (glassOn) Modifier.liquidGlass(enabled = true, style = closeStyle) else Modifier.clip(CircleShape).background(Color.White.copy(alpha = 0.16f)))
                            .spotifyBounceClick(scaleDown = 0.86f, onClick = onClose),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Rounded.Close, contentDescription = "Close Wrapped", tint = Color.White, modifier = Modifier.size(20.dp))
                    }
                }

                // Animated Directional Slide Body
                AnimatedContent(
                    targetState = currentSlide,
                    transitionSpec = {
                        val dir = slideDir
                        (fadeIn(tween(320)) +
                            slideInHorizontally(spring(dampingRatio = 0.78f, stiffness = Spring.StiffnessMediumLow)) { dir * it / 4 } +
                            scaleIn(spring(dampingRatio = 0.78f), initialScale = 0.92f)) togetherWith
                            (fadeOut(tween(180)) + slideOutHorizontally(tween(200)) { -dir * it / 4 })
                    },
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    label = "wrappedSlide"
                ) { slide ->
                    when (slide) {
                        0 -> WrappedIntroSlide(stats, accent)
                        1 -> WrappedMinutesSlide(stats, glassOn)
                        2 -> WrappedTopArtistSlide(stats)
                        3 -> WrappedTopSongSlide(
                            stats = stats,
                            onPlay = { if (stats.topTracks.isNotEmpty()) onPlayTopTracks(stats.topTracks, 0) }
                        )
                        4 -> WrappedTopFiveSongsSlide(
                            stats = stats,
                            accent = accent,
                            glassOn = glassOn,
                            onPlayIndex = { idx -> if (stats.topTracks.isNotEmpty()) onPlayTopTracks(stats.topTracks, idx) }
                        )
                        else -> WrappedSummarySlide(
                            stats = stats,
                            accent = accent,
                            glassOn = glassOn,
                            onSavePlaylist = { onSaveTopSongsPlaylist(stats.topTracks) },
                            onShare = { onShareSummary(stats) }
                        )
                    }
                }

                Text(
                    text = "Swipe or tap to navigate • Swipe down to close",
                    fontSize = 11.sp,
                    color = Color.White.copy(alpha = 0.68f),
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp)
                )
            }
        }
    }
}

@Composable
private fun WrappedIntroSlide(stats: WrappedStats, accent: Color) {
    Column(
        modifier = Modifier.fillMaxSize().padding(horizontal = 10.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(
            imageVector = Icons.Rounded.AutoAwesome,
            contentDescription = null,
            tint = accent,
            modifier = Modifier.size(60.dp).staggeredSpringEntrance(0)
        )
        Spacer(Modifier.height(22.dp))
        Text(
            text = "${stats.userName},\nyour 2026\nWrapped is here.",
            fontSize = 38.sp,
            lineHeight = 44.sp,
            fontWeight = FontWeight.Black,
            color = Color.White,
            textAlign = TextAlign.Center,
            modifier = Modifier.staggeredSpringEntrance(1)
        )
        Spacer(Modifier.height(16.dp))
        Text(
            text = "A look back at the songs, artists, and studio vibes that defined your year on Kacpify.",
            fontSize = 16.sp,
            color = Color.White.copy(alpha = 0.86f),
            textAlign = TextAlign.Center,
            modifier = Modifier.staggeredSpringEntrance(2)
        )
    }
}

@Composable
private fun WrappedMinutesSlide(stats: WrappedStats, glassOn: Boolean) {
    var started by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { started = true }
    val animatedMinutes by animateIntAsState(
        targetValue = if (started) stats.totalMinutes else 0,
        animationSpec = tween(durationMillis = 1200),
        label = "minsAnim"
    )
    val cardStyle = rememberKacpifyGlassStyle(cornerRadius = 22.dp, surfaceAlpha = 0.18f, tier = LiquidGlassTier.SURFACE)

    Column(
        modifier = Modifier.fillMaxSize().padding(horizontal = 12.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = "YOU LISTENED NON-STOP",
            fontSize = 13.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 1.6.sp,
            color = Color.White.copy(alpha = 0.82f)
        )
        Spacer(Modifier.height(18.dp))
        Text(
            text = "%,d".format(animatedMinutes),
            fontSize = 68.sp,
            fontWeight = FontWeight.Black,
            color = Color.White
        )
        Text(
            text = "minutes of music",
            fontSize = 24.sp,
            fontWeight = FontWeight.ExtraBold,
            color = Color.White
        )
        Spacer(Modifier.height(24.dp))
        Box(
            modifier = Modifier
                .then(
                    if (glassOn) Modifier.liquidGlass(enabled = true, style = cardStyle)
                    else Modifier.clip(RoundedCornerShape(18.dp)).background(Color.Black.copy(alpha = 0.30f))
                )
                .padding(horizontal = 22.dp, vertical = 16.dp)
        ) {
            Text(
                text = "Your 2026 Audio Aura: ${stats.soundAura} ✨\n${stats.totalStreams} total plays • ${stats.topGenre}",
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
                color = Color.White,
                textAlign = TextAlign.Center
            )
        }
    }
}

@Composable
private fun WrappedTopArtistSlide(stats: WrappedStats) {
    val top = stats.topArtists.firstOrNull()
    Column(
        modifier = Modifier.fillMaxSize().padding(horizontal = 12.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = "YOUR #1 TOP ARTIST",
            fontSize = 13.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 1.6.sp,
            color = Color.White.copy(alpha = 0.85f)
        )
        Spacer(Modifier.height(24.dp))
        KacpifyArtwork(
            url = top?.second?.highResThumbnailUrl.orEmpty(),
            fallbackUrl = top?.second?.thumbnailUrl,
            contentDescription = top?.first,
            shape = CircleShape,
            modifier = Modifier
                .size(214.dp)
                .staggeredSpringEntrance(1)
                .shadow(28.dp, CircleShape)
        )
        Spacer(Modifier.height(24.dp))
        Text(
            text = top?.first ?: "Your Favorite Artist",
            fontSize = 32.sp,
            fontWeight = FontWeight.Black,
            color = Color.White,
            textAlign = TextAlign.Center
        )
        if (stats.topArtists.size > 1) {
            Spacer(Modifier.height(22.dp))
            Text(
                text = "Followed by: " + stats.topArtists.drop(1).joinToString(" • ") { it.first },
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                color = Color.White.copy(alpha = 0.82f),
                textAlign = TextAlign.Center
            )
        }
    }
}

@Composable
private fun WrappedTopSongSlide(
    stats: WrappedStats,
    onPlay: () -> Unit
) {
    val topSong = stats.topTracks.firstOrNull()
    Column(
        modifier = Modifier.fillMaxSize().padding(horizontal = 12.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = "YOUR #1 SONG OF 2026",
            fontSize = 13.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 1.6.sp,
            color = Color.White.copy(alpha = 0.85f)
        )
        Spacer(Modifier.height(24.dp))
        KacpifyArtwork(
            url = topSong?.highResThumbnailUrl.orEmpty(),
            fallbackUrl = topSong?.thumbnailUrl,
            contentDescription = topSong?.title,
            shape = RoundedCornerShape(20.dp),
            modifier = Modifier
                .size(224.dp)
                .staggeredSpringEntrance(1)
                .shadow(28.dp, RoundedCornerShape(20.dp))
        )
        Spacer(Modifier.height(22.dp))
        Text(
            text = topSong?.title ?: "No songs played yet",
            fontSize = 26.sp,
            fontWeight = FontWeight.Black,
            color = Color.White,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = topSong?.artist.orEmpty(),
            fontSize = 17.sp,
            fontWeight = FontWeight.SemiBold,
            color = Color.White.copy(alpha = 0.82f)
        )
        if (topSong != null) {
            Spacer(Modifier.height(22.dp))
            Button(
                onClick = onPlay,
                colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = SpotifyPureBlack),
                shape = RoundedCornerShape(50)
            ) {
                Icon(Icons.Rounded.PlayArrow, contentDescription = null)
                Spacer(Modifier.width(6.dp))
                Text("Play #1 Song", fontWeight = FontWeight.ExtraBold)
            }
        }
    }
}

@Composable
private fun WrappedTopFiveSongsSlide(
    stats: WrappedStats,
    accent: Color,
    glassOn: Boolean,
    onPlayIndex: (Int) -> Unit
) {
    val rowStyle = rememberKacpifyGlassStyle(cornerRadius = 18.dp, surfaceAlpha = 0.16f, tier = LiquidGlassTier.SURFACE)
    Column(
        modifier = Modifier.fillMaxSize().padding(horizontal = 6.dp),
        verticalArrangement = Arrangement.Center
    ) {
        Text(
            text = "Your Top 5 Songs",
            fontSize = 30.sp,
            fontWeight = FontWeight.Black,
            color = Color.White
        )
        Spacer(Modifier.height(18.dp))
        if (stats.topTracks.isEmpty()) {
            Text(
                text = "Listen to a few tracks to build your Top 5 list!",
                color = Color.White.copy(alpha = 0.8f),
                fontSize = 16.sp
            )
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                stats.topTracks.forEachIndexed { idx, track ->
                    val touch = rememberGlassTouchState()
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .staggeredSpringEntrance(idx)
                            .then(
                                if (glassOn) Modifier.liquidGlass(enabled = true, style = rowStyle, touchState = touch)
                                else Modifier.clip(RoundedCornerShape(14.dp)).background(Color.Black.copy(alpha = 0.28f))
                            )
                            .spotifyBounceClick(scaleDown = 0.96f, touchState = touch) { onPlayIndex(idx) }
                            .padding(11.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "${idx + 1}",
                            fontSize = 22.sp,
                            fontWeight = FontWeight.Black,
                            color = accent,
                            modifier = Modifier.width(30.dp)
                        )
                        KacpifyArtwork(
                            url = track.cardThumbnailUrl,
                            fallbackUrl = track.thumbnailUrl,
                            contentDescription = track.title,
                            modifier = Modifier.size(50.dp),
                            shape = RoundedCornerShape(10.dp)
                        )
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = track.title,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Bold,
                                color = Color.White,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = track.artist,
                                fontSize = 13.sp,
                                color = Color.White.copy(alpha = 0.78f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun WrappedSummarySlide(
    stats: WrappedStats,
    accent: Color,
    glassOn: Boolean,
    onSavePlaylist: () -> Unit,
    onShare: () -> Unit
) {
    val cardStyle = rememberKacpifyGlassStyle(cornerRadius = 26.dp, surfaceAlpha = 0.20f, tier = LiquidGlassTier.SURFACE)
    val btnStyle = rememberKacpifyGlassStyle(cornerRadius = 26.dp, surfaceAlpha = 0.16f, tier = LiquidGlassTier.SURFACE)

    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .then(
                    if (glassOn) Modifier.liquidGlass(enabled = true, style = cardStyle)
                    else Modifier
                        .clip(RoundedCornerShape(22.dp))
                        .background(Brush.linearGradient(listOf(Color(0xFF1E1B4B), Color(0xFF831843), Color(0xFF065F46))))
                )
                .padding(22.dp)
        ) {
            Text(
                text = "KACPIFY 2026 WRAPPED",
                fontSize = 11.sp,
                fontWeight = FontWeight.Black,
                letterSpacing = 1.6.sp,
                color = accent
            )
            Spacer(Modifier.height(12.dp))
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Top Artists", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Color.White.copy(alpha = 0.72f))
                    Spacer(Modifier.height(6.dp))
                    stats.topArtists.take(5).forEachIndexed { i, (name, _) ->
                        Text(
                            text = "${i + 1}. $name",
                            fontSize = 13.5.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text("Top Songs", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Color.White.copy(alpha = 0.72f))
                    Spacer(Modifier.height(6.dp))
                    stats.topTracks.take(5).forEachIndexed { i, track ->
                        Text(
                            text = "${i + 1}. ${track.title}",
                            fontSize = 13.5.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
            Spacer(Modifier.height(18.dp))
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Column {
                    Text("Minutes Listened", fontSize = 11.sp, color = Color.White.copy(alpha = 0.7f))
                    Text("%,d".format(stats.totalMinutes), fontSize = 22.sp, fontWeight = FontWeight.Black, color = accent)
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text("Top Genre", fontSize = 11.sp, color = Color.White.copy(alpha = 0.7f))
                    Text(stats.topGenre, fontSize = 15.sp, fontWeight = FontWeight.ExtraBold, color = Color.White)
                }
            }
        }

        Spacer(Modifier.height(22.dp))

        if (stats.topTracks.isNotEmpty()) {
            Button(
                onClick = onSavePlaylist,
                colors = ButtonDefaults.buttonColors(containerColor = accent, contentColor = SpotifyPureBlack),
                shape = RoundedCornerShape(50),
                modifier = Modifier.fillMaxWidth().height(50.dp)
            ) {
                Icon(Icons.Rounded.LibraryAdd, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text("Save 'Your Top Songs 2026' Playlist", fontWeight = FontWeight.ExtraBold)
            }
            Spacer(Modifier.height(10.dp))
        }

        val shareTouch = rememberGlassTouchState()
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .then(
                    if (glassOn) Modifier.liquidGlass(enabled = true, style = btnStyle, touchState = shareTouch)
                    else Modifier.clip(RoundedCornerShape(50)).background(Color.White.copy(alpha = 0.14f))
                )
                .spotifyBounceClick(scaleDown = 0.95f, touchState = shareTouch, onClick = onShare),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(Icons.Rounded.Share, contentDescription = null, tint = Color.White)
            Spacer(Modifier.width(8.dp))
            Text("Share Wrapped Summary", color = Color.White, fontWeight = FontWeight.Bold)
        }
    }
}
