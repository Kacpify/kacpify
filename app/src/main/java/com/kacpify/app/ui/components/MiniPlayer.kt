package com.kacpify.app.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kacpify.app.data.local.MiniPlayerProgressPos
import com.kacpify.app.data.local.MiniPlayerStyle
import com.kacpify.app.player.PlaybackUiState
import com.kacpify.app.ui.glass.LiquidGlassTier
import com.kacpify.app.ui.glass.liquidGlass
import com.kacpify.app.ui.glass.rememberGlassTouchState
import com.kacpify.app.ui.theme.LocalAnimationsEnabled
import com.kacpify.app.ui.theme.LocalArtworkCornerStyle
import com.kacpify.app.ui.theme.LocalKacpifyAccent
import com.kacpify.app.ui.theme.LocalKacpifySettings
import com.kacpify.app.ui.theme.LocalMotionIntensity
import com.kacpify.app.ui.theme.SpotifyTextPrimary
import com.kacpify.app.ui.theme.SpotifyTextSecondary
import com.kacpify.app.ui.theme.rememberKacpifyGlassStyle
import kotlinx.coroutines.launch
import kotlin.math.abs

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun SpotifyMiniPlayer(
    state: PlaybackUiState,
    isLiked: Boolean,
    onOpenNowPlaying: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onToggleLike: () -> Unit,
    onSkipNext: () -> Unit,
    onSkipPrevious: () -> Unit,
    glass: Boolean = true,
    modifier: Modifier = Modifier
) {
    val track = state.currentTrack ?: return
    val accent = LocalKacpifyAccent.current
    val settings = LocalKacpifySettings.current
    val animationsOn = LocalAnimationsEnabled.current
    val motion = LocalMotionIntensity.current
    val artCorner = LocalArtworkCornerStyle.current.miniPlayerDp
    val isDocked = settings.miniPlayerStyle == MiniPlayerStyle.DOCKED_BAR
    val isCompact = settings.miniPlayerStyle == MiniPlayerStyle.COMPACT_SLIM
    val haptics = rememberKacpifyHaptics()
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current

    val bgColor by animateColorAsState(
        targetValue = Color(state.dominantColor),
        animationSpec = tween(durationMillis = if (animationsOn) 520 else 0),
        label = "miniBg"
    )
    val glowAccent by animateColorAsState(
        targetValue = Color(state.vibrantAccentColor),
        animationSpec = tween(durationMillis = if (animationsOn) 520 else 0),
        label = "miniAccent"
    )

    val touchState = rememberGlassTouchState()
    val dragOffsetX = remember { Animatable(0f) }
    val dragOffsetY = remember { Animatable(0f) }
    var lastSwipeDir by remember { mutableIntStateOf(1) } // 1 = next, -1 = prev

    val skipThresholdPx = with(density) { 78.dp.toPx() }
    val expandThresholdPx = with(density) { 54.dp.toPx() }
    val touchSlopPx = with(density) { 10.dp.toPx() }

    val pillCorner = if (isDocked) 0.dp else if (isCompact) 16.dp else 22.dp
    val glassStyle = rememberKacpifyGlassStyle(
        cornerRadius = pillCorner,
        dynamicAuraColor = bgColor,
        blurScale = 1.15f,
        surfaceAlpha = 0.17f,
        tier = LiquidGlassTier.CHROME,
        elevationShadowAlpha = 0.34f
    )

    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(
                horizontal = if (isDocked) 0.dp else 16.dp,
                vertical = if (isDocked) 0.dp else 4.dp
            )
    ) {
        // Peeking skip direction indicators behind the sliding Liquid Glass pill
        val curX = dragOffsetX.value
        val peekFrac = (abs(curX) / skipThresholdPx).coerceIn(0f, 1f)
        if (peekFrac > 0.08f) {
            Box(
                modifier = Modifier
                    .align(if (curX < 0f) Alignment.CenterEnd else Alignment.CenterStart)
                    .padding(horizontal = 14.dp)
                    .graphicsLayer {
                        alpha = peekFrac
                        val sc = 0.72f + 0.36f * peekFrac
                        scaleX = sc
                        scaleY = sc
                    }
            ) {
                Icon(
                    imageVector = if (curX < 0f) Icons.Rounded.SkipNext else Icons.Rounded.SkipPrevious,
                    contentDescription = null,
                    tint = glowAccent,
                    modifier = Modifier.size(28.dp)
                )
            }
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .graphicsLayer {
                    val x = dragOffsetX.value
                    val y = dragOffsetY.value
                    val m = motion.physicsScale
                    translationX = x
                    translationY = y
                    rotationZ = (x / 950f) * 3.8f * m
                    val liftScale = 1f + ((-y).coerceAtLeast(0f) / 600f) * 0.055f * m
                    val stretchX = 1f + (abs(x) / 900f) * 0.035f * m
                    scaleX = liftScale * stretchX
                    scaleY = liftScale
                }
                .then(
                    if (glass && !isDocked) {
                        Modifier.liquidGlass(enabled = true, style = glassStyle, touchState = touchState)
                    } else {
                        Modifier
                            .clip(RoundedCornerShape(if (isDocked) 0.dp else 18.dp))
                            .background(bgColor.copy(alpha = if (isDocked) 0.96f else 1f))
                    }
                )
                .spotifyBounceClick(
                    scaleDown = 0.975f,
                    enable3DTilt = false,
                    touchState = touchState,
                    onClick = onOpenNowPlaying
                )
                .pointerInput(track.id) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        touchState.onDown(scope, down.position)
                        var totalX = 0f
                        var totalY = 0f
                        var lockedAxis = 0 // 0 = undecided, 1 = horizontal, 2 = vertical
                        var detentFired = false

                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            if (!change.pressed) break
                            val delta = change.positionChange()
                            totalX += delta.x
                            totalY += delta.y

                            if (lockedAxis == 0) {
                                if (abs(totalX) > touchSlopPx && abs(totalX) > abs(totalY) * 1.15f) {
                                    lockedAxis = 1
                                } else if (totalY < -touchSlopPx && abs(totalY) > abs(totalX) * 1.15f) {
                                    lockedAxis = 2
                                }
                            }

                            if (lockedAxis == 1) {
                                change.consume()
                                touchState.onMove(change.position)
                                val clamped = totalX.coerceIn(-skipThresholdPx * 1.45f, skipThresholdPx * 1.45f)
                                scope.launch { dragOffsetX.snapTo(clamped) }
                                val past = abs(clamped) >= skipThresholdPx
                                if (past != detentFired) {
                                    detentFired = past
                                    if (past) haptics.snap() else haptics.tick()
                                }
                            } else if (lockedAxis == 2) {
                                change.consume()
                                touchState.onMove(change.position)
                                val clampedY = totalY.coerceIn(-expandThresholdPx * 1.6f, 0f)
                                scope.launch { dragOffsetY.snapTo(clampedY) }
                                val past = clampedY <= -expandThresholdPx
                                if (past != detentFired) {
                                    detentFired = past
                                    if (past) haptics.snap()
                                }
                            }
                        }

                        touchState.onUpOrCancel(scope)
                        val endX = dragOffsetX.value
                        val endY = dragOffsetY.value

                        if (lockedAxis == 1) {
                            if (endX <= -skipThresholdPx) {
                                lastSwipeDir = 1
                                haptics.confirm()
                                onSkipNext()
                            } else if (endX >= skipThresholdPx) {
                                lastSwipeDir = -1
                                haptics.confirm()
                                onSkipPrevious()
                            }
                        } else if (lockedAxis == 2 && endY <= -expandThresholdPx) {
                            haptics.pop()
                            onOpenNowPlaying()
                        }

                        scope.launch {
                            launch {
                                dragOffsetX.animateTo(
                                    0f,
                                    spring(dampingRatio = 0.56f, stiffness = Spring.StiffnessMedium)
                                )
                            }
                            launch {
                                dragOffsetY.animateTo(
                                    0f,
                                    spring(dampingRatio = 0.62f, stiffness = Spring.StiffnessMedium)
                                )
                            }
                        }
                    }
                }
        ) {
            if (settings.miniPlayerProgressPos == MiniPlayerProgressPos.TOP) {
                MiniPlayerProgressFilament(
                    fallbackPosMs = state.positionMs,
                    fallbackDurMs = state.durationMs,
                    accentColor = accent,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = if (isDocked) 0.dp else 12.dp, end = if (isDocked) 0.dp else 12.dp, top = 2.dp)
                        .height(2.4.dp)
                )
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(
                        start = 10.dp,
                        end = 6.dp,
                        top = if (isCompact) 5.dp else 8.dp,
                        bottom = if (isCompact) 5.dp else 7.dp
                    ),
                verticalAlignment = Alignment.CenterVertically
            ) {
                AnimatedContent(
                    targetState = track,
                    transitionSpec = {
                        val dir = lastSwipeDir
                        if (animationsOn) {
                            (fadeIn(tween(220)) + slideInHorizontally(spring(dampingRatio = 0.72f, stiffness = Spring.StiffnessMedium)) { dir * it / 3 }) togetherWith
                                (fadeOut(tween(150)) + slideOutHorizontally(tween(170)) { -dir * it / 3 })
                        } else {
                            fadeIn(tween(0)) togetherWith fadeOut(tween(0))
                        }
                    },
                    modifier = Modifier.weight(1f),
                    label = "miniTrackSlide"
                ) { t ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        val artShape = if (artCorner >= 500) CircleShape else RoundedCornerShape(artCorner.coerceAtLeast(4).dp)
                        KacpifyArtwork(
                            url = t.cardThumbnailUrl,
                            fallbackUrl = t.thumbnailUrl,
                            contentDescription = t.title,
                            modifier = Modifier.size(if (isCompact) 34.dp else 42.dp),
                            shape = artShape
                        )
                        Spacer(Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = t.title,
                                fontSize = if (isCompact) 12.5.sp else 13.5.sp,
                                fontWeight = FontWeight.Bold,
                                color = SpotifyTextPrimary,
                                maxLines = 1,
                                modifier = Modifier.basicMarquee()
                            )
                            Text(
                                text = t.artist,
                                fontSize = if (isCompact) 11.sp else 12.sp,
                                color = SpotifyTextSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }

                Spacer(Modifier.width(2.dp))

                if (settings.miniPlayerShowLikeButton) {
                    LikeBurstIconButton(
                        isLiked = isLiked,
                        onToggle = onToggleLike,
                        iconSize = 21.dp,
                        activeColor = accent,
                        inactiveColor = SpotifyTextPrimary
                    )
                }

                if (settings.miniPlayerShowSkipButtons) {
                    IconButton(
                        onClick = { haptics.tap(); onSkipPrevious() },
                        modifier = Modifier.size(34.dp)
                    ) {
                        Icon(Icons.Rounded.SkipPrevious, contentDescription = "Previous", tint = SpotifyTextPrimary, modifier = Modifier.size(22.dp))
                    }
                }

                IconButton(
                    onClick = {
                        haptics.tap()
                        onTogglePlayPause()
                    },
                    modifier = Modifier.size(if (isCompact) 36.dp else 42.dp)
                ) {
                    if (state.isBuffering && !state.isPlaying) {
                        CircularProgressIndicator(
                            color = SpotifyTextPrimary,
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(19.dp)
                        )
                    } else {
                        PlayPauseMorphIcon(
                            isPlaying = state.isPlaying,
                            tint = SpotifyTextPrimary,
                            size = if (isCompact) 24.dp else 28.dp
                        )
                    }
                }

                if (settings.miniPlayerShowSkipButtons) {
                    IconButton(
                        onClick = { haptics.tap(); onSkipNext() },
                        modifier = Modifier.size(34.dp)
                    ) {
                        Icon(Icons.Rounded.SkipNext, contentDescription = "Next", tint = SpotifyTextPrimary, modifier = Modifier.size(22.dp))
                    }
                }
            }

            // Isolated draw-phase progress filament (0 parent recompositions during playback!)
            if (settings.miniPlayerProgressPos == MiniPlayerProgressPos.BOTTOM) {
                MiniPlayerProgressFilament(
                    fallbackPosMs = state.positionMs,
                    fallbackDurMs = state.durationMs,
                    accentColor = accent,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(
                            start = if (isDocked) 0.dp else 12.dp,
                            end = if (isDocked) 0.dp else 12.dp,
                            bottom = if (isDocked) 0.dp else 5.dp
                        )
                        .height(2.6.dp)
                )
            }
        }
    }
}

@Composable
private fun MiniPlayerProgressFilament(
    fallbackPosMs: Long,
    fallbackDurMs: Long,
    accentColor: Color,
    modifier: Modifier = Modifier
) {
    val progressFlow = LocalPlaybackProgress.current
    val liveProgress = progressFlow?.collectAsState()?.value
    val pos = liveProgress?.positionMs ?: fallbackPosMs
    val dur = (liveProgress?.durationMs ?: fallbackDurMs).coerceAtLeast(1L)
    val frac = (pos.toFloat() / dur.toFloat()).coerceIn(0f, 1f)

    Canvas(modifier = modifier) {
        val h = size.height
        val r = CornerRadius(h / 2f, h / 2f)
        drawRoundRect(
            color = Color.White.copy(alpha = 0.18f),
            size = size,
            cornerRadius = r
        )
        val activeW = size.width * frac
        if (activeW > 1f) {
            drawRoundRect(
                brush = Brush.horizontalGradient(
                    colors = listOf(Color.White.copy(alpha = 0.85f), Color.White, accentColor),
                    startX = 0f,
                    endX = activeW
                ),
                size = Size(activeW, h),
                cornerRadius = r
            )
            // Tiny specular glowing bead at progress head
            drawCircle(
                color = Color.White.copy(alpha = 0.9f),
                radius = h * 0.72f,
                center = Offset(activeW.coerceIn(h, size.width), h / 2f)
            )
        }
    }
}
