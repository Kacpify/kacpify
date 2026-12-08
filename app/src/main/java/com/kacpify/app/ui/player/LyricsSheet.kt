package com.kacpify.app.ui.player

import android.app.Activity
import android.view.WindowManager
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kacpify.app.data.local.LyricsActiveStyle
import com.kacpify.app.data.local.LyricsAlignment
import com.kacpify.app.data.local.LyricsWeight
import com.kacpify.app.data.model.LyricsResult
import com.kacpify.app.player.PlaybackUiState
import com.kacpify.app.ui.components.EmptyOrErrorState
import com.kacpify.app.ui.components.KacpifyArtwork
import com.kacpify.app.ui.components.LocalPlaybackProgress
import com.kacpify.app.ui.components.PlayPauseMorphIcon
import com.kacpify.app.ui.components.rememberKacpifyHaptics
import com.kacpify.app.ui.components.spotifyBounceClick
import com.kacpify.app.ui.glass.AlbumArtBlurBackdrop
import com.kacpify.app.ui.glass.appleGlassSurface
import com.kacpify.app.ui.theme.LocalAnimationsEnabled
import com.kacpify.app.ui.theme.LocalGlassEnabled
import com.kacpify.app.ui.theme.LocalKacpifyAccent
import com.kacpify.app.ui.theme.LocalKacpifySettings
import com.kacpify.app.ui.theme.LocalPerformanceTier
import com.kacpify.app.ui.theme.PerformanceTier
import com.kacpify.app.ui.theme.SpotifyPureBlack
import com.kacpify.app.ui.theme.SpotifyTextPrimary
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlin.math.abs

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun LyricsFullScreen(
    state: PlaybackUiState,
    lyrics: LyricsResult,
    isLoading: Boolean,
    onClose: () -> Unit,
    onSeekTo: (Long) -> Unit,
    onTogglePlayPause: () -> Unit,
    onAdjustLyricsOffset: (Long) -> Unit = {},
    onShareLyricQuote: (String) -> Unit = {}
) {
    val track = state.currentTrack ?: return
    val context = LocalContext.current
    val glassOn = LocalGlassEnabled.current
    val settings = LocalKacpifySettings.current
    val animationsOn = LocalAnimationsEnabled.current
    val perfTier = LocalPerformanceTier.current
    val accent = LocalKacpifyAccent.current
    val haptics = rememberKacpifyHaptics()
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val listState = rememberLazyListState()

    // Keep Screen Awake while viewing Lyrics (if enabled)
    DisposableEffect(settings.keepScreenAwakeOnLyrics) {
        val window = (context as? Activity)?.window
        if (settings.keepScreenAwakeOnLyrics) {
            window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
        onDispose {
            if (settings.keepScreenAwakeOnLyrics && !settings.keepScreenAwakeOnPlayer) {
                window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            }
        }
    }

    val lyricsOffsetMs = settings.lyricsOffsetMs
    val lyricsTextAlign = when (settings.lyricsAlignment) {
        LyricsAlignment.LEFT -> TextAlign.Start
        LyricsAlignment.CENTER -> TextAlign.Center
        LyricsAlignment.RIGHT -> TextAlign.End
    }
    val lyricsTransformOriginX = when (settings.lyricsAlignment) {
        LyricsAlignment.LEFT -> 0f
        LyricsAlignment.CENTER -> 0.5f
        LyricsAlignment.RIGHT -> 1f
    }
    val lyricsFontWeight = when (settings.lyricsFontWeight) {
        LyricsWeight.MEDIUM -> FontWeight.Medium
        LyricsWeight.BOLD -> FontWeight.Bold
        LyricsWeight.BLACK -> FontWeight.Black
    }

    val progressFlow = LocalPlaybackProgress.current

    // Isolate recompositions strictly to active line index changes (zero 4Hz list recompositions!)
    val activeIdx by produceState(
        initialValue = if (lyrics.hasSynced) {
            val initPos = (progressFlow?.value?.positionMs ?: state.positionMs) + lyricsOffsetMs
            lyrics.syncedLines.indexOfLast { it.timeMs <= initPos + 120L }.coerceAtLeast(0)
        } else -1,
        key1 = lyrics.syncedLines,
        key2 = progressFlow,
        key3 = lyricsOffsetMs
    ) {
        if (!lyrics.hasSynced) {
            value = -1
            return@produceState
        }
        if (progressFlow == null) {
            value = lyrics.syncedLines.indexOfLast { it.timeMs <= state.positionMs + lyricsOffsetMs + 120L }.coerceAtLeast(0)
            return@produceState
        }
        progressFlow
            .map { prog ->
                lyrics.syncedLines.indexOfLast { it.timeMs <= prog.positionMs + lyricsOffsetMs + 120L }.coerceAtLeast(0)
            }
            .distinctUntilChanged()
            .collect { value = it }
    }

    var listViewportHeightPx by remember { mutableIntStateOf(0) }
    var hasSnappedInitial by remember(track.id, lyrics.syncedLines) { mutableStateOf(false) }

    // Track ONLY genuine finger drags (never tripped by programmatic autofocus scroll!)
    var isUserDragging by remember { mutableStateOf(false) }
    var manualBrowse by remember { mutableStateOf(false) }
    var resumeAutoScrollJob by remember { mutableStateOf<Job?>(null) }

    LaunchedEffect(listState.interactionSource) {
        listState.interactionSource.interactions.collect { interaction ->
            when (interaction) {
                is DragInteraction.Start -> {
                    resumeAutoScrollJob?.cancel()
                    isUserDragging = true
                    manualBrowse = true
                }
                is DragInteraction.Stop, is DragInteraction.Cancel -> {
                    isUserDragging = false
                    resumeAutoScrollJob?.cancel()
                    resumeAutoScrollJob = scope.launch {
                        delay(3000L)
                        manualBrowse = false
                    }
                }
            }
        }
    }

    // Wait for layout readiness, then snap cleanly to the active line on open / track change / async load
    LaunchedEffect(track.id, lyrics.syncedLines, listViewportHeightPx > 0) {
        if (!lyrics.hasSynced || listViewportHeightPx <= 0) return@LaunchedEffect
        manualBrowse = false
        snapshotFlow { listState.layoutInfo.totalItemsCount }
            .filter { it > 0 }
            .first()
        val target = activeIdx.coerceIn(0, lyrics.syncedLines.lastIndex)
        listState.scrollToItem(index = target, scrollOffset = 0)
        hasSnappedInitial = true
    }

    // Smoothly auto-focus every active lyric line into the upper-center focal band
    LaunchedEffect(activeIdx, manualBrowse, isUserDragging, hasSnappedInitial) {
        if (!hasSnappedInitial || !lyrics.hasSynced || activeIdx < 0 || manualBrowse || isUserDragging) {
            return@LaunchedEffect
        }
        val safeIdx = activeIdx.coerceIn(0, lyrics.syncedLines.lastIndex)
        listState.focusLyricLine(
            targetIndex = safeIdx,
            smooth = animationsOn && perfTier != PerformanceTier.LITE
        )
    }

    val topColor = Color(state.dominantColor)
    val darkColor = Color(state.darkVibrantColor)
    val popColor = Color(state.vibrantAccentColor)

    // Symmetric vertical padding places scrollOffset=0 right in the unobstructed upper-center focal zone!
    val topFocusPadDp = remember(listViewportHeightPx, density) {
        if (listViewportHeightPx > 0) {
            with(density) { (listViewportHeightPx * 0.34f).toDp() }.coerceIn(136.dp, 320.dp)
        } else 160.dp
    }
    val bottomFocusPadDp = remember(listViewportHeightPx, density) {
        if (listViewportHeightPx > 0) {
            with(density) { (listViewportHeightPx * 0.50f).toDp() }.coerceIn(220.dp, 460.dp)
        } else 260.dp
    }

    Box(modifier = Modifier.fillMaxSize()) {
        // One-shot pre-blurred album art backdrop (0ms live blur overhead on budget Xiaomis!)
        if (glassOn) {
            AlbumArtBlurBackdrop(
                artworkUrl = track.cardThumbnailUrl.ifBlank { track.thumbnailUrl },
                primaryColor = topColor,
                secondaryColor = darkColor,
                accentColor = popColor,
                isPlaying = state.isPlaying,
                pureBlack = settings.usePureBlackBackground
            )
        } else {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Brush.verticalGradient(listOf(topColor.copy(alpha = 0.72f), darkColor, Color(0xFF050608))))
            )
        }

        // Ultra-fast Autofocus Synced Lyrics Body (zero per-row blur, zero 4Hz recompositions!)
        when {
            isLoading -> {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = Color.White)
                }
            }
            lyrics.hasSynced -> {
                LazyColumn(
                    state = listState,
                    contentPadding = PaddingValues(
                        start = 26.dp,
                        end = 26.dp,
                        top = topFocusPadDp,
                        bottom = bottomFocusPadDp
                    ),
                    verticalArrangement = Arrangement.spacedBy(22.dp),
                    modifier = Modifier
                        .fillMaxSize()
                        .onSizeChanged { listViewportHeightPx = it.height }
                ) {
                    itemsIndexed(lyrics.syncedLines, key = { idx, l -> "${idx}_${l.timeMs}" }) { idx, line ->
                        val isActive = idx == activeIdx
                        val dist = abs(idx - activeIdx)
                        val isPast = idx < activeIdx
                        val targetAlpha = when {
                            isActive -> 1.0f
                            dist == 1 && !isPast -> 0.44f
                            dist == 1 && isPast -> 0.30f
                            isPast -> 0.20f
                            else -> 0.28f
                        }
                        val targetScale = if (isActive && animationsOn && perfTier != PerformanceTier.LITE) 1.04f else 0.97f

                        val animAlpha by animateFloatAsState(
                            targetValue = targetAlpha,
                            animationSpec = tween(220),
                            label = "lyAlpha"
                        )
                        val animScale by animateFloatAsState(
                            targetValue = if (animationsOn && perfTier != PerformanceTier.LITE) targetScale else 1f,
                            animationSpec = spring(dampingRatio = 0.78f, stiffness = Spring.StiffnessMediumLow),
                            label = "lyScale"
                        )

                        val activeColor = when (settings.lyricsActiveStyle) {
                            LyricsActiveStyle.ACCENT_TINT -> if (isActive) accent else Color.White.copy(alpha = animAlpha)
                            LyricsActiveStyle.HIGH_CONTRAST -> if (isActive) Color.White else Color.White.copy(alpha = (animAlpha * 0.65f))
                            LyricsActiveStyle.CRISP_WHITE -> Color.White.copy(alpha = animAlpha)
                        }

                        Text(
                            text = line.text,
                            fontSize = settings.lyricsFontSize.sp.sp,
                            lineHeight = settings.lyricsFontSize.lineHeightSp.sp,
                            fontWeight = lyricsFontWeight,
                            textAlign = lyricsTextAlign,
                            color = activeColor,
                            modifier = Modifier
                                .fillMaxWidth()
                                .graphicsLayer {
                                    scaleX = animScale
                                    scaleY = animScale
                                    transformOrigin = TransformOrigin(lyricsTransformOriginX, 0.5f)
                                }
                                .combinedClickable(
                                    onClick = {
                                        resumeAutoScrollJob?.cancel()
                                        manualBrowse = false
                                        haptics.tap()
                                        onSeekTo((line.timeMs - lyricsOffsetMs).coerceAtLeast(0L))
                                        scope.launch {
                                            listState.focusLyricLine(
                                                targetIndex = idx,
                                                smooth = animationsOn && perfTier != PerformanceTier.LITE
                                            )
                                        }
                                    },
                                    onLongClick = {
                                        haptics.confirm()
                                        onShareLyricQuote("\"${line.text}\"\n— ${track.title} by ${track.artist}")
                                    }
                                )
                        )
                    }
                    item(key = "lyrics_footer") {
                        Spacer(Modifier.height(24.dp))
                        Text(
                            text = "Synced lyrics via ${lyrics.source} • Tap to jump • Hold to share quote",
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White.copy(alpha = 0.46f)
                        )
                    }
                }
            }
            !lyrics.plainLyrics.isNullOrBlank() -> {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(start = 26.dp, end = 26.dp, top = 120.dp, bottom = 140.dp)
                ) {
                    Text(
                        text = lyrics.plainLyrics,
                        fontSize = 21.sp,
                        lineHeight = 32.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color.White.copy(alpha = 0.90f)
                    )
                    Spacer(Modifier.height(24.dp))
                    Text(
                        text = "Lyrics provided by ${lyrics.source}",
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White.copy(alpha = 0.48f)
                    )
                }
            }
            else -> {
                EmptyOrErrorState(
                    title = "No lyrics available",
                    subtitle = "We couldn't find lyrics for this track on LRCLIB or YouTube Music.",
                    icon = Icons.Rounded.Lyrics,
                    modifier = Modifier.align(Alignment.Center)
                )
            }
        }

        // Top Dark Fade + Smoked Glass Header Pill
        Box(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .height(118.dp)
                .background(
                    Brush.verticalGradient(
                        listOf(Color.Black.copy(alpha = 0.78f), Color.Transparent)
                    )
                )
        )

        Row(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp)
                .clip(RoundedCornerShape(26.dp))
                .background(Color(0xC208090D))
                .appleGlassSurface(cornerRadius = 26.dp, fillAlpha = 0.06f, borderAlpha = 0.16f, enabled = glassOn)
                .padding(start = 10.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            KacpifyArtwork(
                url = track.cardThumbnailUrl,
                fallbackUrl = track.thumbnailUrl,
                contentDescription = track.title,
                shape = RoundedCornerShape(10.dp),
                decodeSizePx = 128,
                modifier = Modifier.size(38.dp)
            )
            Spacer(Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = track.title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = SpotifyTextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = track.artist,
                    style = MaterialTheme.typography.bodySmall,
                    color = Color.White.copy(alpha = 0.66f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = 0.10f))
                    .spotifyBounceClick(scaleDown = 0.88f, onClick = onClose),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = "Close lyrics",
                    tint = Color.White,
                    modifier = Modifier.size(19.dp)
                )
            }
        }

        // Bottom Dark Fade + Resync Pill + Play/Pause Button
        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .height(132.dp)
                .background(
                    Brush.verticalGradient(
                        listOf(Color.Transparent, Color.Black.copy(alpha = 0.86f))
                    )
                )
        )

        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(bottom = 18.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            AnimatedVisibility(
                visible = manualBrowse && lyrics.hasSynced,
                enter = fadeIn(tween(160)) + scaleIn(spring(dampingRatio = 0.68f), initialScale = 0.86f),
                exit = fadeOut(tween(140)) + scaleOut(tween(140), targetScale = 0.88f)
            ) {
                Row(
                    modifier = Modifier
                        .padding(bottom = 12.dp)
                        .clip(RoundedCornerShape(50))
                        .background(Color(0xD4090A0E))
                        .appleGlassSurface(cornerRadius = 20.dp, fillAlpha = 0.08f, borderAlpha = 0.22f, enabled = glassOn)
                        .spotifyBounceClick(scaleDown = 0.94f) {
                            resumeAutoScrollJob?.cancel()
                            manualBrowse = false
                            haptics.snap()
                            scope.launch {
                                listState.focusLyricLine(
                                    targetIndex = activeIdx.coerceIn(0, lyrics.syncedLines.lastIndex),
                                    smooth = animationsOn
                                )
                            }
                        }
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Rounded.MyLocation, contentDescription = null, tint = accent, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Sync to current line", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Color.White)
                }
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                if (lyrics.hasSynced) {
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(Color(0xC2090A0E))
                            .appleGlassSurface(cornerRadius = 20.dp, fillAlpha = 0.08f, borderAlpha = 0.20f, enabled = glassOn)
                            .padding(horizontal = 6.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(30.dp)
                                .clip(CircleShape)
                                .spotifyBounceClick(scaleDown = 0.88f) {
                                    haptics.tick()
                                    onAdjustLyricsOffset((lyricsOffsetMs - 100L).coerceAtLeast(-2000L))
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.Rounded.Remove, contentDescription = "Earlier", tint = Color.White, modifier = Modifier.size(16.dp))
                        }
                        Text(
                            text = "%+.1fs".format(lyricsOffsetMs / 1000f),
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (lyricsOffsetMs != 0L) accent else Color.White.copy(alpha = 0.82f),
                            modifier = Modifier.padding(horizontal = 6.dp)
                        )
                        Box(
                            modifier = Modifier
                                .size(30.dp)
                                .clip(CircleShape)
                                .spotifyBounceClick(scaleDown = 0.88f) {
                                    haptics.tick()
                                    onAdjustLyricsOffset((lyricsOffsetMs + 100L).coerceAtMost(2000L))
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.Rounded.Add, contentDescription = "Later", tint = Color.White, modifier = Modifier.size(16.dp))
                        }
                    }
                }

                Box(
                    modifier = Modifier
                        .size(62.dp)
                        .then(
                            if (glassOn) {
                                Modifier
                                    .clip(CircleShape)
                                    .background(Color(0xB80A0B0F))
                                    .appleGlassSurface(cornerRadius = 31.dp, fillAlpha = 0.14f, borderAlpha = 0.28f)
                            } else {
                                Modifier.clip(CircleShape).background(Color.White)
                            }
                        )
                        .spotifyBounceClick(scaleDown = 0.88f) {
                            haptics.pop()
                            onTogglePlayPause()
                        },
                    contentAlignment = Alignment.Center
                ) {
                    PlayPauseMorphIcon(
                        isPlaying = state.isPlaying,
                        tint = if (glassOn) Color.White else SpotifyPureBlack,
                        size = 32.dp
                    )
                }
            }
        }
    }
}

/**
 * Smoothly glides the target lyric line right to the top focal anchor (offset == 0 inside contentPadding).
 * Uses animateScrollBy when the target is already in the visible window (silky cubic glide, zero Compose snap-jank),
 * falling back cleanly to animateScrollToItem / scrollToItem for distant jumps.
 */
private suspend fun LazyListState.focusLyricLine(targetIndex: Int, smooth: Boolean) {
    val visible = layoutInfo.visibleItemsInfo.firstOrNull { it.index == targetIndex }
    if (visible != null) {
        val delta = visible.offset.toFloat()
        if (abs(delta) > 2f) {
            if (smooth) {
                animateScrollBy(delta, tween(durationMillis = 340, easing = FastOutSlowInEasing))
            } else {
                scrollToItem(targetIndex, 0)
            }
        }
    } else {
        if (smooth) {
            animateScrollToItem(index = targetIndex, scrollOffset = 0)
        } else {
            scrollToItem(index = targetIndex, scrollOffset = 0)
        }
    }
}
