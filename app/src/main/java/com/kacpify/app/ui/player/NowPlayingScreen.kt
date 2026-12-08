package com.kacpify.app.ui.player

import android.app.Activity
import android.view.WindowManager
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.OpenInFull
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Tune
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.Player
import com.kacpify.app.data.local.DoubleTapArtAction
import com.kacpify.app.data.local.NowPlayingBackdrop
import com.kacpify.app.data.local.NowPlayingLayout
import com.kacpify.app.data.local.SeekbarStyle
import com.kacpify.app.data.model.LyricsResult
import com.kacpify.app.data.model.Track
import com.kacpify.app.data.model.formatDurationMs
import com.kacpify.app.data.model.formatRemainingMs
import com.kacpify.app.player.PlaybackUiState
import com.kacpify.app.ui.components.KacpifyArtwork
import com.kacpify.app.ui.components.LikeBurstIconButton
import com.kacpify.app.ui.components.LocalPlaybackProgress
import com.kacpify.app.ui.components.PlayPauseMorphIcon
import com.kacpify.app.ui.components.rememberKacpifyHaptics
import com.kacpify.app.ui.components.spotifyBounceClick
import com.kacpify.app.ui.glass.AlbumArtBlurBackdrop
import com.kacpify.app.ui.glass.LiquidGlassDialog
import com.kacpify.app.ui.glass.LocalLiquidGlassBackdrop
import com.kacpify.app.ui.glass.LocalLiquidGlassComposite
import com.kacpify.app.ui.glass.appleGlassSurface
import com.kacpify.app.ui.theme.LocalAnimationsEnabled
import com.kacpify.app.ui.theme.LocalArtworkCornerStyle
import com.kacpify.app.ui.theme.LocalGlassEnabled
import com.kacpify.app.ui.theme.LocalKacpifyAccent
import com.kacpify.app.ui.theme.LocalKacpifyBackground
import com.kacpify.app.ui.theme.LocalKacpifySettings
import com.kacpify.app.ui.theme.LocalMotionIntensity
import com.kacpify.app.ui.theme.LocalPerformanceTier
import com.kacpify.app.ui.theme.PerformanceTier
import com.kacpify.app.ui.theme.SpotifyError
import com.kacpify.app.ui.theme.SpotifyPureBlack
import com.kacpify.app.ui.theme.SpotifySurfaceElevated
import com.kacpify.app.ui.theme.SpotifyTextPrimary
import com.kacpify.app.ui.theme.SpotifyTextSecondary
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun NowPlayingScreen(
    state: PlaybackUiState,
    isLiked: Boolean,
    isDownloaded: Boolean,
    downloadProgress: Float?,
    showLyricsCard: Boolean,
    showCodecBadge: Boolean,
    lyrics: LyricsResult,
    isLoadingLyrics: Boolean,
    onDragProgressChanged: (Float) -> Unit = {},
    onCollapse: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onSkipNext: () -> Unit,
    onSkipPrevious: () -> Unit,
    onSeekTo: (Long) -> Unit,
    onToggleShuffle: () -> Unit,
    onCycleRepeat: () -> Unit,
    onToggleLike: () -> Unit,
    onToggleDownload: () -> Unit,
    onOpenQueue: () -> Unit,
    onOpenLyrics: () -> Unit,
    onOpenEqualizer: () -> Unit = {},
    onToggleABLoop: () -> Unit = {},
    onSeekByStep: (Boolean) -> Unit = {},
    onShare: () -> Unit,
    onOpenTrackMenu: (Track) -> Unit,
    onArtistClick: (String) -> Unit,
    onSetSleepTimer: (Int) -> Unit,
    onSetSleepEndOfTrack: () -> Unit = {},
    onSetPlaybackSpeed: (Float) -> Unit,
    onRetry: () -> Unit
) {
    val track = state.currentTrack ?: return
    val context = LocalContext.current
    val accent = LocalKacpifyAccent.current
    val bgBase = LocalKacpifyBackground.current
    val settings = LocalKacpifySettings.current
    val glassOn = LocalGlassEnabled.current
    val animationsOn = LocalAnimationsEnabled.current
    val motion = LocalMotionIntensity.current
    val perfTier = LocalPerformanceTier.current
    val rawPlayerCorner = LocalArtworkCornerStyle.current.playerDp
    val haptics = rememberKacpifyHaptics()
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val scrollState = rememberScrollState()

    // Keep screen awake on Now Playing if configured
    DisposableEffect(settings.keepScreenAwakeOnPlayer) {
        val window = (context as? Activity)?.window
        if (settings.keepScreenAwakeOnPlayer) {
            window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
        onDispose {
            if (settings.keepScreenAwakeOnPlayer) {
                window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            }
        }
    }

    var showSleepDialog by remember { mutableStateOf(false) }
    var showSpeedDialog by remember { mutableStateOf(false) }
    var lastSkipDir by remember { mutableIntStateOf(1) }

    // Interactive swipe-down-to-collapse state
    val collapseDragY = remember { Animatable(0f) }
    val collapseThresholdPx = with(density) { 140.dp.toPx() }
    val dragFrac = (collapseDragY.value / (collapseThresholdPx * 2.2f)).coerceIn(0f, 1f)

    LaunchedEffect(dragFrac) {
        onDragProgressChanged(dragFrac)
    }
    DisposableEffect(Unit) {
        onDispose { onDragProgressChanged(0f) }
    }

    // 3D swipe-to-skip artwork physics
    val artDragX = remember { Animatable(0f) }
    val skipThresholdPx = with(density) { 92.dp.toPx() }
    val prevKick = remember { Animatable(0f) }
    val nextKick = remember { Animatable(0f) }

    val topColor by animateColorAsState(
        targetValue = Color(state.dominantColor),
        animationSpec = tween(durationMillis = if (animationsOn) 650 else 0),
        label = "npTopColor"
    )
    val midColor by animateColorAsState(
        targetValue = Color(state.darkVibrantColor),
        animationSpec = tween(durationMillis = if (animationsOn) 650 else 0),
        label = "npMidColor"
    )
    val popColor by animateColorAsState(
        targetValue = Color(state.vibrantAccentColor),
        animationSpec = tween(durationMillis = if (animationsOn) 650 else 0),
        label = "npPopColor"
    )

    // Authentic Apple Music Play/Pause album cover breathing scale (customizable)
    val artworkBreathScale by animateFloatAsState(
        targetValue = if (!settings.artworkBreathingEnabled || state.isPlaying || !animationsOn) 1.0f else 0.87f,
        animationSpec = spring(dampingRatio = 0.64f, stiffness = Spring.StiffnessMediumLow),
        label = "npArtBreath"
    )
    val artworkShadowDp by animateDpAsState(
        targetValue = if (!settings.artworkShadowEnabled) 0.dp else if (state.isPlaying) 28.dp else 10.dp,
        animationSpec = spring(dampingRatio = 0.72f, stiffness = Spring.StiffnessLow),
        label = "npArtShadow"
    )

    val screenCornerDp = (34f * dragFrac).dp

    Box(
        modifier = Modifier
            .fillMaxSize()
            .graphicsLayer {
                val sc = 1f - 0.10f * dragFrac
                translationY = collapseDragY.value
                scaleX = sc
                scaleY = sc
                shape = RoundedCornerShape(screenCornerDp)
                clip = dragFrac > 0.005f
            }
    ) {
        // Customizable Now Playing Backdrop (4 real styles!)
        when (settings.nowPlayingBackdrop) {
            NowPlayingBackdrop.BLURRED_ART -> {
                if (glassOn) {
                    AlbumArtBlurBackdrop(
                        artworkUrl = track.cardThumbnailUrl.ifBlank { track.thumbnailUrl },
                        primaryColor = topColor,
                        secondaryColor = midColor,
                        accentColor = popColor,
                        isPlaying = state.isPlaying,
                        pureBlack = settings.usePureBlackBackground
                    )
                } else {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(Brush.verticalGradient(listOf(topColor, midColor, bgBase)))
                    )
                }
            }
            NowPlayingBackdrop.SMOOTH_GRADIENT -> {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                colorStops = arrayOf(
                                    0.0f to topColor.copy(alpha = 0.85f),
                                    0.55f to midColor.copy(alpha = 0.72f),
                                    1.0f to bgBase
                                )
                            )
                        )
                )
            }
            NowPlayingBackdrop.SOLID_DARK -> {
                Box(modifier = Modifier.fillMaxSize().background(bgBase))
            }
            NowPlayingBackdrop.SUBTLE_MESH -> {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.radialGradient(
                                colors = listOf(topColor.copy(alpha = 0.42f), bgBase),
                                radius = 980f
                            )
                        )
                )
            }
        }

        val horizontalPadDp = when (settings.nowPlayingLayout) {
            NowPlayingLayout.FULL_BLEED -> 14.dp
            else -> 24.dp
        }

        CompositionLocalProvider(
            LocalLiquidGlassBackdrop provides null,
            LocalLiquidGlassComposite provides null
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .verticalScroll(scrollState)
                    .padding(horizontal = horizontalPadDp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                // Interactive Swipe-Down Handle + Spacious Clean Top Chrome
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .pointerInput(Unit) {
                            var snapped = false
                            detectVerticalDragGestures(
                                onDragStart = { snapped = false },
                                onVerticalDrag = { _, dragAmount ->
                                    if (scrollState.value == 0 || collapseDragY.value > 0f) {
                                        val next = (collapseDragY.value + dragAmount).coerceAtLeast(0f)
                                        scope.launch { collapseDragY.snapTo(next) }
                                        val past = next >= collapseThresholdPx
                                        if (past != snapped) {
                                            snapped = past
                                            haptics.tick()
                                        }
                                    }
                                },
                                onDragEnd = {
                                    if (collapseDragY.value >= collapseThresholdPx) {
                                        haptics.snap()
                                        onCollapse()
                                    } else {
                                        scope.launch {
                                            collapseDragY.animateTo(
                                                0f,
                                                spring(dampingRatio = 0.65f, stiffness = Spring.StiffnessMedium)
                                            )
                                        }
                                    }
                                },
                                onDragCancel = {
                                    scope.launch { collapseDragY.animateTo(0f, spring(dampingRatio = 0.7f)) }
                                }
                            )
                        },
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Spacer(Modifier.height(6.dp))
                    Box(
                        modifier = Modifier
                            .width(40.dp)
                            .height(4.dp)
                            .clip(CircleShape)
                            .background(Color.White.copy(alpha = 0.38f))
                    )
                    Spacer(Modifier.height(10.dp))

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        AppleGlassCircleIcon(
                            icon = Icons.Rounded.KeyboardArrowDown,
                            contentDescription = "Collapse",
                            size = 40.dp,
                            iconSize = 26.dp,
                            glassOn = glassOn,
                            onClick = onCollapse
                        )

                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .padding(horizontal = 12.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(
                                text = "PLAYING FROM",
                                fontSize = 9.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = Color.White.copy(alpha = 0.65f),
                                letterSpacing = 1.2.sp
                            )
                            Text(
                                text = state.contextTitle,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold,
                                color = SpotifyTextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        AppleGlassCircleIcon(
                            icon = Icons.Rounded.MoreVert,
                            contentDescription = "Options",
                            size = 40.dp,
                            iconSize = 21.dp,
                            glassOn = glassOn,
                            onClick = { onOpenTrackMenu(track) }
                        )
                    }
                }

                Spacer(Modifier.height(10.dp))

                // 3D Perspective Swipe-to-Skip Album Artwork with Layout & Double-Tap Support
                val artContainerModifier = when (settings.nowPlayingLayout) {
                    NowPlayingLayout.COMPACT_MINIMAL -> Modifier.size(228.dp)
                    NowPlayingLayout.VINYL_SPIN -> Modifier.fillMaxWidth(0.86f).aspectRatio(1f)
                    NowPlayingLayout.FULL_BLEED -> Modifier.fillMaxWidth().aspectRatio(1f)
                    NowPlayingLayout.CLASSIC -> Modifier.fillMaxWidth().aspectRatio(1f)
                }
                Box(
                    modifier = artContainerModifier,
                    contentAlignment = Alignment.Center
                ) {
                    val dragXVal = artDragX.value
                    val peekFrac = (abs(dragXVal) / skipThresholdPx).coerceIn(0f, 1f)
                    if (peekFrac > 0.10f) {
                        Box(
                            modifier = Modifier
                                .align(if (dragXVal < 0f) Alignment.CenterEnd else Alignment.CenterStart)
                                .padding(horizontal = 10.dp)
                                .size(48.dp)
                                .graphicsLayer {
                                    alpha = peekFrac
                                    val s = 0.75f + 0.30f * peekFrac
                                    scaleX = s
                                    scaleY = s
                                }
                                .appleGlassSurface(cornerRadius = 24.dp, fillAlpha = 0.18f, borderAlpha = 0.30f),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = if (dragXVal < 0f) Icons.Rounded.SkipNext else Icons.Rounded.SkipPrevious,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(28.dp)
                            )
                        }
                    }

                    AnimatedContent(
                        targetState = track,
                        transitionSpec = {
                            val dir = lastSkipDir
                            if (animationsOn) {
                                (fadeIn(tween(240)) +
                                    slideInHorizontally(spring(dampingRatio = 0.76f, stiffness = Spring.StiffnessMediumLow)) { dir * it / 2 } +
                                    scaleIn(spring(dampingRatio = 0.76f), initialScale = 0.88f)) togetherWith
                                    (fadeOut(tween(170)) +
                                        slideOutHorizontally(tween(190)) { -dir * it / 2 } +
                                        scaleOut(tween(170), targetScale = 0.88f))
                            } else {
                                fadeIn(tween(0)) togetherWith fadeOut(tween(0))
                            }
                        },
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer {
                                val x = artDragX.value
                                val m = motion.physicsScale
                                val dragScale = 1f - (abs(x) / 1450f).coerceAtMost(0.09f) * m
                                val totalScale = artworkBreathScale * dragScale
                                translationX = x
                                scaleX = totalScale
                                scaleY = totalScale
                                rotationY = (x / 24f).coerceIn(-16f, 16f) * m
                                rotationZ = (x / 76f).coerceIn(-5f, 5f) * m
                                cameraDistance = 14f * this.density
                            }
                            .pointerInput(track.id) {
                                var detent = false
                                detectHorizontalDragGestures(
                                    onDragStart = { detent = false },
                                    onHorizontalDrag = { change, amount ->
                                        change.consume()
                                        val next = (artDragX.value + amount).coerceIn(-skipThresholdPx * 1.75f, skipThresholdPx * 1.75f)
                                        scope.launch { artDragX.snapTo(next) }
                                        val past = abs(next) >= skipThresholdPx
                                        if (past != detent) {
                                            detent = past
                                            if (past) haptics.snap() else haptics.tick()
                                        }
                                    },
                                    onDragEnd = {
                                        val endX = artDragX.value
                                        if (endX <= -skipThresholdPx) {
                                            lastSkipDir = 1
                                            haptics.confirm()
                                            onSkipNext()
                                        } else if (endX >= skipThresholdPx) {
                                            lastSkipDir = -1
                                            haptics.confirm()
                                            onSkipPrevious()
                                        }
                                        scope.launch {
                                            artDragX.animateTo(
                                                0f,
                                                spring(dampingRatio = 0.62f, stiffness = Spring.StiffnessMedium)
                                            )
                                        }
                                    },
                                    onDragCancel = {
                                        scope.launch { artDragX.animateTo(0f, spring(dampingRatio = 0.68f)) }
                                    }
                                )
                            }
                            .pointerInput(track.id, settings.doubleTapArtAction) {
                                detectTapGestures(
                                    onDoubleTap = { offset ->
                                        when (settings.doubleTapArtAction) {
                                            DoubleTapArtAction.LIKE -> {
                                                haptics.confirm()
                                                onToggleLike()
                                            }
                                            DoubleTapArtAction.SEEK_STEP -> {
                                                haptics.tap()
                                                onSeekByStep(offset.x >= size.width / 2f)
                                            }
                                            DoubleTapArtAction.PLAY_PAUSE -> {
                                                haptics.pop()
                                                onTogglePlayPause()
                                            }
                                            DoubleTapArtAction.OFF -> Unit
                                        }
                                    }
                                )
                            },
                        label = "npArtTransition"
                    ) { activeArtTrack ->
                        val isCircularArt = settings.nowPlayingLayout == NowPlayingLayout.VINYL_SPIN || rawPlayerCorner >= 500
                        val artShape = if (isCircularArt) CircleShape else RoundedCornerShape(rawPlayerCorner.coerceAtLeast(2).dp)
                        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            KacpifyArtwork(
                                url = activeArtTrack.highResThumbnailUrl,
                                fallbackUrl = activeArtTrack.thumbnailUrl,
                                contentDescription = activeArtTrack.title,
                                shape = artShape,
                                decodeSizePx = 640,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .then(
                                        if (perfTier == PerformanceTier.LITE || !settings.artworkShadowEnabled) Modifier
                                        else Modifier.shadow(
                                            elevation = artworkShadowDp,
                                            shape = artShape,
                                            ambientColor = Color.Black,
                                            spotColor = popColor
                                        )
                                    )
                            )
                            if (settings.nowPlayingLayout == NowPlayingLayout.VINYL_SPIN) {
                                Box(
                                    modifier = Modifier
                                        .size(34.dp)
                                        .clip(CircleShape)
                                        .background(Color.Black.copy(alpha = 0.85f))
                                )
                            }
                        }
                    }
                }

                Spacer(Modifier.height(26.dp))

                if (state.errorMessage != null) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 12.dp)
                            .appleGlassSurface(cornerRadius = 14.dp, tint = SpotifyError.copy(alpha = 0.28f), enabled = true)
                            .spotifyBounceClick(scaleDown = 0.97f, onClick = onRetry)
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Rounded.Refresh, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = state.errorMessage,
                            style = MaterialTheme.typography.bodySmall,
                            color = Color.White,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }

                // Track Title, Artist & Like Burst Button
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    AnimatedContent(
                        targetState = track,
                        transitionSpec = { fadeIn(tween(220)) togetherWith fadeOut(tween(140)) },
                        modifier = Modifier.weight(1f),
                        label = "npTrackInfo"
                    ) { t ->
                        Column {
                            Text(
                                text = t.title,
                                fontSize = 22.sp,
                                fontWeight = FontWeight.ExtraBold,
                                color = SpotifyTextPrimary,
                                maxLines = 1,
                                modifier = Modifier.basicMarquee()
                            )
                            Spacer(Modifier.height(2.dp))
                            Text(
                                text = t.artist,
                                fontSize = 15.5.sp,
                                fontWeight = FontWeight.Medium,
                                color = Color.White.copy(alpha = 0.72f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.clickable(enabled = !t.artistId.isNullOrBlank()) {
                                    t.artistId?.let(onArtistClick)
                                }
                            )
                        }
                    }
                    Spacer(Modifier.width(8.dp))
                    LikeBurstIconButton(
                        isLiked = isLiked,
                        onToggle = onToggleLike,
                        iconSize = 28.dp,
                        activeColor = accent,
                        inactiveColor = SpotifyTextPrimary
                    )
                }

                Spacer(Modifier.height(14.dp))

                // Elastic Scrubber + Audio Quality / Speed / Pitch Badge
                NowPlayingScrubSection(
                    fallbackPosMs = state.positionMs,
                    fallbackDurMs = state.durationMs,
                    codecBadge = if (showCodecBadge) state.streamQualityBadge.ifBlank { "Studio Audio" } else null,
                    playbackSpeed = state.playbackSpeed,
                    playbackPitch = state.playbackPitch,
                    seekbarStyle = settings.seekbarStyle,
                    showRemainingTime = settings.showRemainingTime,
                    loopStartMs = state.loopStartMs,
                    loopEndMs = state.loopEndMs,
                    accent = accent,
                    onBadgeClick = { showSpeedDialog = true },
                    onSeekTo = onSeekTo
                )

                Spacer(Modifier.height(18.dp))

                // Spacious, Authentic Apple Music Transport Controls
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Box(
                            modifier = Modifier
                                .size(44.dp)
                                .clip(CircleShape)
                                .spotifyBounceClick(scaleDown = 0.86f) {
                                    haptics.pop()
                                    onToggleShuffle()
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Shuffle,
                                contentDescription = "Shuffle",
                                tint = if (state.shuffleEnabled) accent else Color.White.copy(alpha = 0.85f),
                                modifier = Modifier.size(23.dp)
                            )
                        }
                        ActiveDot(visible = state.shuffleEnabled, color = accent)
                    }

                    Box(
                        modifier = Modifier
                            .size(54.dp)
                            .graphicsLayer { translationX = prevKick.value }
                            .clip(CircleShape)
                            .spotifyBounceClick(scaleDown = 0.84f) {
                                lastSkipDir = -1
                                scope.launch {
                                    prevKick.snapTo(-9f)
                                    prevKick.animateTo(0f, spring(dampingRatio = 0.50f, stiffness = Spring.StiffnessMedium))
                                }
                                onSkipPrevious()
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.SkipPrevious,
                            contentDescription = "Previous",
                            tint = SpotifyTextPrimary,
                            modifier = Modifier.size(40.dp)
                        )
                    }

                    // Center Frosted Crystal / White Play-Pause Orb
                    Box(
                        modifier = Modifier
                            .size(72.dp)
                            .then(
                                if (glassOn) {
                                    Modifier.appleGlassSurface(
                                        cornerRadius = 36.dp,
                                        fillAlpha = 0.22f,
                                        borderAlpha = 0.42f
                                    )
                                } else {
                                    Modifier
                                        .clip(CircleShape)
                                        .background(Color.White)
                                }
                            )
                            .spotifyBounceClick(scaleDown = 0.88f) {
                                haptics.pop()
                                onTogglePlayPause()
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        if (state.isBuffering && !state.isPlaying) {
                            CircularProgressIndicator(
                                color = if (glassOn) Color.White else SpotifyPureBlack,
                                strokeWidth = 3.dp,
                                modifier = Modifier.size(26.dp)
                            )
                        } else {
                            PlayPauseMorphIcon(
                                isPlaying = state.isPlaying,
                                tint = if (glassOn) Color.White else SpotifyPureBlack,
                                size = 38.dp
                            )
                        }
                    }

                    Box(
                        modifier = Modifier
                            .size(54.dp)
                            .graphicsLayer { translationX = nextKick.value }
                            .clip(CircleShape)
                            .spotifyBounceClick(scaleDown = 0.84f) {
                                lastSkipDir = 1
                                scope.launch {
                                    nextKick.snapTo(9f)
                                    nextKick.animateTo(0f, spring(dampingRatio = 0.50f, stiffness = Spring.StiffnessMedium))
                                }
                                onSkipNext()
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.SkipNext,
                            contentDescription = "Next",
                            tint = SpotifyTextPrimary,
                            modifier = Modifier.size(40.dp)
                        )
                    }

                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        val repeatIcon = if (state.repeatMode == Player.REPEAT_MODE_ONE) {
                            Icons.Rounded.RepeatOne
                        } else {
                            Icons.Rounded.Repeat
                        }
                        val repeatActive = state.repeatMode != Player.REPEAT_MODE_OFF
                        Box(
                            modifier = Modifier
                                .size(44.dp)
                                .clip(CircleShape)
                                .spotifyBounceClick(scaleDown = 0.86f) {
                                    haptics.pop()
                                    onCycleRepeat()
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = repeatIcon,
                                contentDescription = "Repeat",
                                tint = if (repeatActive) accent else Color.White.copy(alpha = 0.85f),
                                modifier = Modifier.size(23.dp)
                            )
                        }
                        ActiveDot(visible = repeatActive, color = accent)
                    }
                }

                Spacer(Modifier.height(22.dp))

                // Spacious Evenly-Distributed Bottom Utility Bar (All 5 icons cleanly centered inside 44dp circles — ZERO clipping!)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    AppleGlassCircleIcon(
                        icon = Icons.Rounded.Lyrics,
                        contentDescription = "Lyrics",
                        size = 44.dp,
                        iconSize = 20.dp,
                        tint = if (lyrics.hasAny) Color.White else Color.White.copy(alpha = 0.55f),
                        glassOn = glassOn,
                        onClick = onOpenLyrics
                    )

                    if (downloadProgress != null) {
                        Box(
                            modifier = Modifier
                                .size(44.dp)
                                .appleGlassSurface(cornerRadius = 22.dp, enabled = glassOn),
                            contentAlignment = Alignment.Center
                        ) {
                            CircularProgressIndicator(
                                progress = { downloadProgress },
                                color = accent,
                                strokeWidth = 2.dp,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    } else {
                        AppleGlassCircleIcon(
                            icon = if (isDownloaded) Icons.Rounded.DownloadDone else Icons.Rounded.Download,
                            contentDescription = "Download",
                            size = 44.dp,
                            iconSize = 20.dp,
                            tint = if (isDownloaded) accent else Color.White.copy(alpha = 0.88f),
                            activeTint = if (isDownloaded) accent.copy(alpha = 0.16f) else Color.Transparent,
                            glassOn = glassOn,
                            onClick = onToggleDownload
                        )
                    }

                    AppleGlassCircleIcon(
                        icon = Icons.Rounded.Tune,
                        contentDescription = "Audio & Equalizer Studio",
                        size = 44.dp,
                        iconSize = 20.dp,
                        tint = if (settings.eqEnabled || settings.bassBoostStrength > 0 || settings.loudnessEnhancerMb > 0) accent else Color.White.copy(alpha = 0.88f),
                        activeTint = if (settings.eqEnabled || settings.bassBoostStrength > 0) accent.copy(alpha = 0.16f) else Color.Transparent,
                        glassOn = glassOn,
                        onClick = onOpenEqualizer
                    )

                    AppleGlassCircleIcon(
                        icon = Icons.Rounded.Bedtime,
                        contentDescription = "Sleep Timer",
                        size = 44.dp,
                        iconSize = 20.dp,
                        tint = if (state.sleepTimerRemainingMs != null || state.sleepAtEndOfTrack) accent else Color.White.copy(alpha = 0.88f),
                        activeTint = if (state.sleepTimerRemainingMs != null || state.sleepAtEndOfTrack) accent.copy(alpha = 0.16f) else Color.Transparent,
                        glassOn = glassOn,
                        onClick = { showSleepDialog = true }
                    )

                    AppleGlassCircleIcon(
                        icon = Icons.Rounded.Share,
                        contentDescription = "Share",
                        size = 44.dp,
                        iconSize = 19.dp,
                        tint = Color.White.copy(alpha = 0.88f),
                        glassOn = glassOn,
                        onClick = onShare
                    )

                    AppleGlassCircleIcon(
                        icon = Icons.AutoMirrored.Rounded.QueueMusic,
                        contentDescription = "Queue",
                        size = 44.dp,
                        iconSize = 21.dp,
                        tint = Color.White,
                        glassOn = glassOn,
                        onClick = onOpenQueue
                    )
                }

                // Compact A-B Loop & Sleep Timer status strip
                Row(
                    modifier = Modifier.padding(top = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val abLabel = when {
                        state.loopStartMs != null && state.loopEndMs != null ->
                            "Loop ${formatDurationMs(state.loopStartMs)}–${formatDurationMs(state.loopEndMs)} (Tap clear)"
                        state.loopStartMs != null ->
                            "Loop A: ${formatDurationMs(state.loopStartMs)} (Tap for B)"
                        else -> "A–B Loop"
                    }
                    val abActive = state.loopStartMs != null
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(if (abActive) accent.copy(alpha = 0.22f) else Color.White.copy(alpha = 0.08f))
                            .spotifyBounceClick(scaleDown = 0.94f) {
                                haptics.tap()
                                onToggleABLoop()
                            }
                            .padding(horizontal = 12.dp, vertical = 5.dp)
                    ) {
                        Text(
                            text = abLabel,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (abActive) accent else Color.White.copy(alpha = 0.72f)
                        )
                    }
                    if (state.sleepTimerRemainingMs != null) {
                        Text(
                            text = "Sleep • ${formatDurationMs(state.sleepTimerRemainingMs)}",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = accent
                        )
                    } else if (state.sleepAtEndOfTrack) {
                        Text(
                            text = "Sleep • End of track",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = accent
                        )
                    }
                }

                // Below-the-fold Frosted Glass Lyrics Card
                if (showLyricsCard) {
                    Spacer(Modifier.height(24.dp))
                    InlineLyricsGlassCard(
                        lyrics = lyrics,
                        isLoading = isLoadingLyrics,
                        fallbackPositionMs = state.positionMs,
                        auraColor = topColor,
                        onExpand = onOpenLyrics
                    )
                }

                // Below-the-fold Frosted Glass "About the artist" Card
                if (!track.artistId.isNullOrBlank()) {
                    Spacer(Modifier.height(16.dp))
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .then(
                                if (glassOn) Modifier.appleGlassSurface(cornerRadius = 22.dp, fillAlpha = 0.12f, borderAlpha = 0.24f)
                                else Modifier.clip(RoundedCornerShape(16.dp)).background(SpotifySurfaceElevated)
                            )
                            .spotifyBounceClick(scaleDown = 0.975f) { onArtistClick(track.artistId) }
                            .padding(18.dp)
                    ) {
                        Text(
                            text = "About the artist",
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color.White
                        )
                        Spacer(Modifier.height(12.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            KacpifyArtwork(
                                url = track.cardThumbnailUrl,
                                fallbackUrl = track.thumbnailUrl,
                                contentDescription = track.artist,
                                shape = CircleShape,
                                modifier = Modifier.size(52.dp)
                            )
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = track.artist,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = Color.White
                                )
                                Text(
                                    text = "Explore artist top tracks & albums",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = Color.White.copy(alpha = 0.72f)
                                )
                            }
                        }
                    }
                }

                Spacer(Modifier.height(34.dp))
            }

            if (showSleepDialog) {
                SleepTimerGlassDialog(
                    hasActiveTimer = state.sleepTimerRemainingMs != null || state.sleepAtEndOfTrack,
                    onDismiss = { showSleepDialog = false },
                    onSelectMinutes = { mins ->
                        onSetSleepTimer(mins)
                        showSleepDialog = false
                    },
                    onSelectEndOfTrack = {
                        onSetSleepEndOfTrack()
                        showSleepDialog = false
                    }
                )
            }

            if (showSpeedDialog) {
                PlaybackSpeedGlassDialog(
                    currentSpeed = state.playbackSpeed,
                    onDismiss = { showSpeedDialog = false },
                    onSelectSpeed = { spd ->
                        onSetPlaybackSpeed(spd)
                        showSpeedDialog = false
                    }
                )
            }
        }
    }
}

@Composable
private fun AppleGlassCircleIcon(
    icon: ImageVector,
    contentDescription: String,
    size: Dp,
    iconSize: Dp,
    tint: Color = SpotifyTextPrimary,
    activeTint: Color = Color.Transparent,
    glassOn: Boolean,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .size(size)
            .then(
                if (glassOn) {
                    Modifier.appleGlassSurface(
                        cornerRadius = size / 2,
                        tint = activeTint,
                        fillAlpha = 0.11f,
                        borderAlpha = 0.24f
                    )
                } else {
                    Modifier
                        .clip(CircleShape)
                        .background(if (activeTint.alpha > 0f) activeTint else Color.White.copy(alpha = 0.08f))
                }
            )
            .spotifyBounceClick(scaleDown = 0.88f, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = tint,
            modifier = Modifier.size(iconSize)
        )
    }
}

/**
 * Apple Music Elastic Scrubber with centered Lossless-style Codec/Speed badge underneath.
 */
@Composable
private fun NowPlayingScrubSection(
    fallbackPosMs: Long,
    fallbackDurMs: Long,
    codecBadge: String?,
    playbackSpeed: Float,
    playbackPitch: Float = 1.0f,
    seekbarStyle: SeekbarStyle = SeekbarStyle.MINIMAL_PILL,
    showRemainingTime: Boolean = false,
    loopStartMs: Long? = null,
    loopEndMs: Long? = null,
    accent: Color = Color.White,
    onBadgeClick: () -> Unit,
    onSeekTo: (Long) -> Unit
) {
    val progressFlow = LocalPlaybackProgress.current
    val live = progressFlow?.collectAsState()?.value
    val livePosMs = live?.positionMs ?: fallbackPosMs
    val durationMs = (live?.durationMs ?: fallbackDurMs).coerceAtLeast(1L)

    val haptics = rememberKacpifyHaptics()

    var isDragging by remember { mutableStateOf(false) }
    var dragRatio by remember { mutableFloatStateOf(0f) }
    var barWidthPx by remember { mutableFloatStateOf(1f) }
    var lastHapticBucket by remember { mutableIntStateOf(-1) }

    val activeRatio = if (isDragging) dragRatio else (livePosMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
    val displayPosMs = if (isDragging) (dragRatio * durationMs).toLong() else livePosMs

    val restHeight = when (seekbarStyle) {
        SeekbarStyle.THICK_BAR -> 9.dp
        SeekbarStyle.CLASSIC_DOT -> 4.dp
        SeekbarStyle.SEGMENTED -> 6.dp
        SeekbarStyle.MINIMAL_PILL -> 4.5.dp
    }
    val trackHeightDp by animateDpAsState(
        targetValue = if (isDragging) (restHeight + 4.dp) else restHeight,
        animationSpec = spring(dampingRatio = 0.60f, stiffness = Spring.StiffnessMedium),
        label = "scrubTrackH"
    )

    Column(modifier = Modifier.fillMaxWidth()) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(38.dp)
                .onSizeChanged { barWidthPx = it.width.toFloat().coerceAtLeast(1f) },
            contentAlignment = Alignment.BottomCenter
        ) {
            androidx.compose.animation.AnimatedVisibility(
                visible = isDragging,
                enter = fadeIn(tween(110)) + scaleIn(spring(dampingRatio = 0.62f), initialScale = 0.80f),
                exit = fadeOut(tween(110)) + scaleOut(tween(110), targetScale = 0.84f),
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .offset {
                        val bubbleHalfPx = 28.dp.toPx()
                        val rawX = (activeRatio * barWidthPx - bubbleHalfPx).coerceIn(0f, (barWidthPx - bubbleHalfPx * 2f).coerceAtLeast(0f))
                        IntOffset(rawX.roundToInt(), (-10).dp.roundToPx())
                    }
            ) {
                Box(
                    modifier = Modifier
                        .appleGlassSurface(cornerRadius = 12.dp, fillAlpha = 0.22f, borderAlpha = 0.35f)
                        .padding(horizontal = 9.dp, vertical = 3.dp)
                ) {
                    Text(
                        text = formatDurationMs(displayPosMs),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color.White
                    )
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(28.dp)
                    .pointerInput(durationMs) {
                        detectTapGestures { offset ->
                            val r = (offset.x / size.width.toFloat()).coerceIn(0f, 1f)
                            haptics.tick()
                            onSeekTo((r * durationMs).toLong())
                        }
                    }
                    .pointerInput(durationMs) {
                        detectHorizontalDragGestures(
                            onDragStart = { startOffset ->
                                isDragging = true
                                dragRatio = (startOffset.x / size.width.toFloat()).coerceIn(0f, 1f)
                                lastHapticBucket = (dragRatio * 20).toInt()
                                haptics.snap()
                            },
                            onHorizontalDrag = { change, _ ->
                                change.consume()
                                val r = (change.position.x / size.width.toFloat()).coerceIn(0f, 1f)
                                dragRatio = r
                                val bucket = (r * 20).toInt()
                                if (bucket != lastHapticBucket) {
                                    lastHapticBucket = bucket
                                    haptics.tick()
                                }
                            },
                            onDragEnd = {
                                haptics.tap()
                                onSeekTo((dragRatio * durationMs).toLong())
                                isDragging = false
                            },
                            onDragCancel = { isDragging = false }
                        )
                    },
                contentAlignment = Alignment.Center
            ) {
                Canvas(modifier = Modifier.fillMaxWidth().height(18.dp)) {
                    val trackH = trackHeightDp.toPx()
                    val centerY = size.height / 2f
                    val r = CornerRadius(trackH / 2f, trackH / 2f)
                    val activeW = size.width * activeRatio.coerceIn(0f, 1f)

                    if (seekbarStyle == SeekbarStyle.SEGMENTED) {
                        val segments = 28
                        val gap = 3.dp.toPx()
                        val segW = (size.width - gap * (segments - 1)) / segments
                        for (i in 0 until segments) {
                            val sx = i * (segW + gap)
                            val filled = (sx + segW * 0.5f) <= activeW
                            drawRoundRect(
                                color = if (filled) Color.White.copy(alpha = 0.92f) else Color.White.copy(alpha = 0.20f),
                                topLeft = Offset(sx, centerY - trackH / 2f),
                                size = Size(segW.coerceAtLeast(2f), trackH),
                                cornerRadius = CornerRadius(trackH / 2f, trackH / 2f)
                            )
                        }
                    } else {
                        drawRoundRect(
                            color = Color.White.copy(alpha = 0.22f),
                            topLeft = Offset(0f, centerY - trackH / 2f),
                            size = Size(size.width, trackH),
                            cornerRadius = r
                        )
                        if (activeW > 1f) {
                            drawRoundRect(
                                color = Color.White.copy(alpha = if (isDragging) 1f else 0.90f),
                                topLeft = Offset(0f, centerY - trackH / 2f),
                                size = Size(activeW, trackH),
                                cornerRadius = r
                            )
                        }
                        if (seekbarStyle == SeekbarStyle.CLASSIC_DOT) {
                            val thumbR = if (isDragging) 8.dp.toPx() else 6.dp.toPx()
                            drawCircle(
                                color = Color.White,
                                radius = thumbR,
                                center = Offset(activeW.coerceIn(thumbR, size.width - thumbR), centerY)
                            )
                        }
                    }

                    // A-B Loop marker ticks on scrubber
                    if (loopStartMs != null) {
                        val ax = (loopStartMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f) * size.width
                        drawCircle(color = accent, radius = 4.dp.toPx(), center = Offset(ax, centerY))
                    }
                    if (loopEndMs != null) {
                        val bx = (loopEndMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f) * size.width
                        drawCircle(color = accent, radius = 4.dp.toPx(), center = Offset(bx, centerY))
                    }
                }
            }
        }

        Spacer(Modifier.height(2.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = formatDurationMs(displayPosMs),
                fontSize = 11.5.sp,
                fontWeight = FontWeight.Medium,
                color = Color.White.copy(alpha = 0.65f)
            )

            // Centered Audio Quality / Speed / Pitch pill right under the scrubber
            val badgeText = buildString {
                if (!codecBadge.isNullOrBlank()) append(codecBadge)
                if (abs(playbackSpeed - 1.0f) > 0.02f) {
                    if (isNotEmpty()) append(" • ")
                    append("%.2fx".format(playbackSpeed))
                }
                if (abs(playbackPitch - 1.0f) > 0.02f) {
                    if (isNotEmpty()) append(" • ")
                    append("Pitch %.2f".format(playbackPitch))
                }
            }
            if (badgeText.isNotBlank()) {
                Box(
                    modifier = Modifier
                        .padding(horizontal = 8.dp)
                        .appleGlassSurface(cornerRadius = 10.dp, fillAlpha = 0.11f, borderAlpha = 0.22f)
                        .spotifyBounceClick(scaleDown = 0.93f, onClick = onBadgeClick)
                        .padding(horizontal = 10.dp, vertical = 3.dp)
                ) {
                    Text(
                        text = badgeText,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color.White.copy(alpha = 0.85f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Text(
                text = if (showRemainingTime) formatRemainingMs(displayPosMs, durationMs) else formatDurationMs(durationMs),
                fontSize = 11.5.sp,
                fontWeight = FontWeight.Medium,
                color = Color.White.copy(alpha = 0.65f)
            )
        }
    }
}

@Composable
private fun ActiveDot(visible: Boolean, color: Color) {
    val sc by animateFloatAsState(
        targetValue = if (visible) 1f else 0f,
        animationSpec = spring(dampingRatio = 0.55f, stiffness = Spring.StiffnessMedium),
        label = "activeDot"
    )
    Box(
        modifier = Modifier
            .size(4.5.dp)
            .graphicsLayer { scaleX = sc; scaleY = sc }
            .clip(CircleShape)
            .background(color)
    )
}

@Composable
private fun InlineLyricsGlassCard(
    lyrics: LyricsResult,
    isLoading: Boolean,
    fallbackPositionMs: Long,
    auraColor: Color,
    onExpand: () -> Unit
) {
    val progressFlow = LocalPlaybackProgress.current
    val settings = LocalKacpifySettings.current
    val glassOn = LocalGlassEnabled.current
    val perfTier = LocalPerformanceTier.current
    val inlineListState = rememberLazyListState()
    val offsetMs = settings.lyricsOffsetMs

    val activeIdx by produceState(
        initialValue = if (lyrics.hasSynced) {
            val initPos = (progressFlow?.value?.positionMs ?: fallbackPositionMs) + offsetMs
            lyrics.syncedLines.indexOfLast { it.timeMs <= initPos + 120L }.coerceAtLeast(0)
        } else -1,
        key1 = lyrics.syncedLines,
        key2 = progressFlow,
        key3 = offsetMs
    ) {
        if (!lyrics.hasSynced) {
            value = -1
            return@produceState
        }
        if (progressFlow == null) {
            value = lyrics.syncedLines.indexOfLast { it.timeMs <= fallbackPositionMs + offsetMs + 120L }.coerceAtLeast(0)
            return@produceState
        }
        progressFlow
            .map { prog ->
                lyrics.syncedLines.indexOfLast { it.timeMs <= prog.positionMs + offsetMs + 120L }.coerceAtLeast(0)
            }
            .distinctUntilChanged()
            .collect { value = it }
    }

    LaunchedEffect(activeIdx, lyrics.syncedLines) {
        if (lyrics.hasSynced && activeIdx >= 0 && activeIdx < lyrics.syncedLines.size) {
            val target = (activeIdx - 1).coerceAtLeast(0)
            if (perfTier == PerformanceTier.LITE) {
                inlineListState.scrollToItem(target)
            } else {
                inlineListState.animateScrollToItem(target)
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .then(
                if (glassOn) Modifier.appleGlassSurface(cornerRadius = 22.dp, tint = auraColor.copy(alpha = 0.22f), fillAlpha = 0.12f, borderAlpha = 0.22f)
                else Modifier.clip(RoundedCornerShape(18.dp)).background(auraColor.copy(alpha = 0.85f))
            )
            .spotifyBounceClick(scaleDown = 0.975f, onClick = onExpand)
            .padding(20.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Lyrics",
                style = MaterialTheme.typography.titleMedium,
                color = Color.White,
                fontWeight = FontWeight.Bold
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(Color.White.copy(alpha = 0.16f))
                    .padding(horizontal = 10.dp, vertical = 4.dp)
            ) {
                Text(
                    text = "MORE",
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color.White
                )
                Spacer(Modifier.width(4.dp))
                Icon(
                    imageVector = Icons.Rounded.OpenInFull,
                    contentDescription = "Expand lyrics",
                    tint = Color.White,
                    modifier = Modifier.size(12.dp)
                )
            }
        }
        Spacer(Modifier.height(14.dp))
        when {
            isLoading -> {
                Text(
                    text = "Loading lyrics...",
                    style = MaterialTheme.typography.titleMedium,
                    color = Color.White.copy(alpha = 0.72f)
                )
            }
            lyrics.hasSynced -> {
                LazyColumn(
                    state = inlineListState,
                    userScrollEnabled = false,
                    contentPadding = PaddingValues(vertical = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(176.dp)
                ) {
                    itemsIndexed(lyrics.syncedLines, key = { i, l -> "${i}_${l.timeMs}" }) { idx, line ->
                        val isCurrent = idx == activeIdx
                        val lineAlpha by animateFloatAsState(
                            targetValue = if (isCurrent) 1f else if (idx < activeIdx) 0.34f else 0.52f,
                            animationSpec = tween(220),
                            label = "inlineLyricAlpha"
                        )
                        Text(
                            text = line.text,
                            fontSize = 19.sp,
                            lineHeight = 26.sp,
                            fontWeight = FontWeight.ExtraBold,
                            color = Color.White.copy(alpha = lineAlpha)
                        )
                    }
                }
            }
            !lyrics.plainLyrics.isNullOrBlank() -> {
                val preview = lyrics.plainLyrics.lines().take(5).joinToString("\n")
                Text(
                    text = preview,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color.White.copy(alpha = 0.92f),
                    lineHeight = 26.sp
                )
            }
            else -> {
                Text(
                    text = "Looks like we don't have the lyrics for this song.",
                    style = MaterialTheme.typography.bodyLarge,
                    color = Color.White.copy(alpha = 0.65f)
                )
            }
        }
        if (lyrics.source.isNotBlank()) {
            Spacer(Modifier.height(10.dp))
            Text(
                text = "Lyrics provided by ${lyrics.source}",
                fontSize = 11.sp,
                color = Color.White.copy(alpha = 0.55f)
            )
        }
    }
}

@Composable
private fun SleepTimerGlassDialog(
    hasActiveTimer: Boolean,
    onDismiss: () -> Unit,
    onSelectMinutes: (Int) -> Unit,
    onSelectEndOfTrack: () -> Unit = {}
) {
    val accent = LocalKacpifyAccent.current
    val options = listOf(5, 10, 15, 30, 45, 60)
    LiquidGlassDialog(onDismiss = onDismiss) {
        Text("Sleep timer", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, color = SpotifyTextPrimary)
        Spacer(Modifier.height(12.dp))
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                text = "End of current song",
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Bold,
                color = accent,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .spotifyBounceClick(scaleDown = 0.97f, onClick = onSelectEndOfTrack)
                    .padding(vertical = 11.dp, horizontal = 12.dp)
            )
            options.forEach { mins ->
                Text(
                    text = "$mins minutes",
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Medium,
                    color = SpotifyTextPrimary,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .spotifyBounceClick(scaleDown = 0.97f) { onSelectMinutes(mins) }
                        .padding(vertical = 11.dp, horizontal = 12.dp)
                )
            }
            if (hasActiveTimer) {
                Text(
                    text = "Turn off timer",
                    style = MaterialTheme.typography.bodyLarge,
                    color = SpotifyError,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .spotifyBounceClick(scaleDown = 0.97f) { onSelectMinutes(0) }
                        .padding(vertical = 11.dp, horizontal = 12.dp)
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            TextButton(onClick = onDismiss) {
                Text("Close", color = SpotifyTextSecondary)
            }
        }
    }
}

@Composable
private fun PlaybackSpeedGlassDialog(
    currentSpeed: Float,
    onDismiss: () -> Unit,
    onSelectSpeed: (Float) -> Unit
) {
    val accent = LocalKacpifyAccent.current
    val speeds = listOf(0.75f, 0.9f, 1.0f, 1.15f, 1.25f, 1.5f, 1.75f, 2.0f)
    LiquidGlassDialog(onDismiss = onDismiss) {
        Text("Playback speed", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, color = SpotifyTextPrimary)
        Spacer(Modifier.height(12.dp))
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            speeds.forEach { spd ->
                val selected = abs(spd - currentSpeed) < 0.02f
                Text(
                    text = "${spd}x" + if (spd == 1.0f) " (Normal)" else "",
                    style = MaterialTheme.typography.bodyLarge,
                    color = if (selected) accent else SpotifyTextPrimary,
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                    textAlign = TextAlign.Start,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(if (selected) accent.copy(alpha = 0.14f) else Color.Transparent)
                        .spotifyBounceClick(scaleDown = 0.97f) { onSelectSpeed(spd) }
                        .padding(vertical = 10.dp, horizontal = 12.dp)
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            TextButton(onClick = onDismiss) {
                Text("Close", color = SpotifyTextSecondary)
            }
        }
    }
}
