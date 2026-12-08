package com.kacpify.app.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material.icons.outlined.AddCircleOutline
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kacpify.app.ui.glass.GlassTouchState
import com.kacpify.app.ui.glass.LiquidGlassTier
import com.kacpify.app.ui.glass.liquidGlass
import com.kacpify.app.ui.theme.LocalAnimationsEnabled
import com.kacpify.app.ui.theme.LocalGlassEnabled
import com.kacpify.app.ui.theme.LocalKacpifyAccent
import com.kacpify.app.ui.theme.LocalMotionIntensity
import com.kacpify.app.ui.theme.SpotifyTextPrimary
import com.kacpify.app.ui.theme.rememberKacpifyGlassStyle
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/**
 * Tactile spring jelly bounce + optional 3D perspective touch-tilt + AGSL Liquid Glass ripple wiring.
 * Safely uses [PressInteraction] from [clickable] so it NEVER interferes with parent LazyColumn/LazyRow scrolling
 * and NEVER triggers recursive GraphicsLayer capture.
 */
fun Modifier.spotifyBounceClick(
    enabled: Boolean = true,
    scaleDown: Float = 0.955f,
    enable3DTilt: Boolean = false,
    tiltDegrees: Float = 3.5f,
    hapticOnTap: Boolean = true,
    touchState: GlassTouchState? = null,
    interactionSource: MutableInteractionSource? = null,
    onClick: () -> Unit
): Modifier = composed {
    val animationsOn = LocalAnimationsEnabled.current
    val motion = LocalMotionIntensity.current
    val haptics = rememberKacpifyHaptics()
    val scope = rememberCoroutineScope()
    val actualSource = interactionSource ?: remember { MutableInteractionSource() }

    var sizePx by remember { mutableStateOf(IntSize.Zero) }
    var isPressed by remember { mutableStateOf(false) }
    var targetTiltX by remember { mutableFloatStateOf(0f) }
    var targetTiltY by remember { mutableFloatStateOf(0f) }

    LaunchedEffect(actualSource, animationsOn, motion, enable3DTilt) {
        actualSource.interactions.collect { interaction ->
            when (interaction) {
                is PressInteraction.Press -> {
                    isPressed = true
                    touchState?.onDown(scope, interaction.pressPosition)
                    if (animationsOn && enable3DTilt && sizePx.width > 0 && sizePx.height > 0) {
                        val nx = ((interaction.pressPosition.x / sizePx.width) - 0.5f).coerceIn(-0.5f, 0.5f) * 2f
                        val ny = ((interaction.pressPosition.y / sizePx.height) - 0.5f).coerceIn(-0.5f, 0.5f) * 2f
                        val maxDeg = tiltDegrees * motion.physicsScale
                        targetTiltY = nx * maxDeg
                        targetTiltX = -ny * maxDeg
                    }
                }
                is PressInteraction.Release, is PressInteraction.Cancel -> {
                    isPressed = false
                    targetTiltX = 0f
                    targetTiltY = 0f
                    touchState?.onUpOrCancel(scope)
                }
            }
        }
    }

    val effectiveScaleDown = 1f - (1f - scaleDown) * (0.55f + 0.45f * motion.physicsScale)
    val scale by animateFloatAsState(
        targetValue = if (isPressed && animationsOn) effectiveScaleDown else 1f,
        animationSpec = spring(
            dampingRatio = 0.52f,
            stiffness = Spring.StiffnessMedium
        ),
        label = "jellyScale"
    )
    val rotX by animateFloatAsState(
        targetValue = if (animationsOn && enable3DTilt) targetTiltX else 0f,
        animationSpec = spring(dampingRatio = 0.58f, stiffness = Spring.StiffnessMedium),
        label = "tiltX"
    )
    val rotY by animateFloatAsState(
        targetValue = if (animationsOn && enable3DTilt) targetTiltY else 0f,
        animationSpec = spring(dampingRatio = 0.58f, stiffness = Spring.StiffnessMedium),
        label = "tiltY"
    )

    this
        .onSizeChanged { sizePx = it }
        .graphicsLayer {
            scaleX = scale
            scaleY = scale
            if (enable3DTilt && animationsOn) {
                rotationX = rotX
                rotationY = rotY
                cameraDistance = 12f * density
            }
        }
        .clickable(
            interactionSource = actualSource,
            indication = null,
            enabled = enabled,
            onClick = {
                if (hapticOnTap) haptics.tap()
                onClick()
            }
        )
}

/**
 * Clean draw-phase entrance kept lightweight (no jerky pop/stagger on list recycling).
 */
fun Modifier.staggeredSpringEntrance(
    index: Int,
    maxStagger: Int = 8
): Modifier = this

/**
 * Subtle scroll-reactive scale lift for horizontal LazyRow carousels (zero dizzy wobble).
 */
fun Modifier.carouselCardMotion(
    listState: LazyListState,
    itemKey: Any
): Modifier = this

/**
 * Bi-directional elastic swipe-to-action container for track rows:
 * - Swipe RIGHT -> Play Next (adds track right after current)
 * - Swipe LEFT -> Toggle Like / Save
 */
@Composable
fun SwipeableTrackActionRow(
    isLiked: Boolean,
    onSwipePlayNext: (() -> Unit)?,
    onSwipeToggleLike: (() -> Unit)?,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit
) {
    val animationsOn = LocalAnimationsEnabled.current
    val accent = LocalKacpifyAccent.current
    val glassOn = LocalGlassEnabled.current
    val haptics = rememberKacpifyHaptics()
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current

    if (!animationsOn || (onSwipePlayNext == null && onSwipeToggleLike == null)) {
        Box(modifier = modifier.fillMaxWidth(), content = content)
        return
    }

    val thresholdPx = with(density) { 80.dp.toPx() }
    val maxSwipePx = with(density) { 118.dp.toPx() }
    val touchSlopPx = with(density) { 14.dp.toPx() }
    val offsetX = remember { Animatable(0f) }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .pointerInput(isLiked, onSwipePlayNext, onSwipeToggleLike) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    var totalX = 0f
                    var totalY = 0f
                    var horizLocked = false
                    var vertCanceled = false
                    var triggeredDetent = false

                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        if (!change.pressed) break
                        val delta = change.positionChange()
                        totalX += delta.x
                        totalY += delta.y

                        if (!horizLocked && !vertCanceled) {
                            if (abs(totalY) > touchSlopPx && abs(totalY) > abs(totalX)) {
                                vertCanceled = true
                                break
                            }
                            if (abs(totalX) > touchSlopPx && abs(totalX) > abs(totalY) * 1.6f) {
                                horizLocked = true
                            }
                        }

                        if (horizLocked) {
                            change.consume()
                            val allowRight = onSwipePlayNext != null
                            val allowLeft = onSwipeToggleLike != null
                            val clamped = when {
                                totalX > 0f && !allowRight -> 0f
                                totalX < 0f && !allowLeft -> 0f
                                abs(totalX) > thresholdPx -> {
                                    val sign = if (totalX > 0f) 1f else -1f
                                    val excess = abs(totalX) - thresholdPx
                                    sign * (thresholdPx + excess * 0.30f).coerceAtMost(maxSwipePx)
                                }
                                else -> totalX
                            }
                            scope.launch { offsetX.snapTo(clamped) }
                            val past = abs(clamped) >= thresholdPx
                            if (past != triggeredDetent) {
                                triggeredDetent = past
                                if (past) haptics.snap() else haptics.tick()
                            }
                        }
                    }

                    if (horizLocked) {
                        val finalX = offsetX.value
                        if (finalX >= thresholdPx && onSwipePlayNext != null) {
                            haptics.confirm()
                            onSwipePlayNext()
                        } else if (finalX <= -thresholdPx && onSwipeToggleLike != null) {
                            haptics.pop()
                            onSwipeToggleLike()
                        }
                        scope.launch {
                            offsetX.animateTo(
                                targetValue = 0f,
                                animationSpec = spring(dampingRatio = 0.65f, stiffness = Spring.StiffnessMedium)
                            )
                        }
                    }
                }
            }
    ) {
        val curX = offsetX.value
        val revealFrac = (abs(curX) / thresholdPx).coerceIn(0f, 1.15f)

        if (curX > 4f && onSwipePlayNext != null) {
            Row(
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .padding(start = 14.dp)
                    .graphicsLayer {
                        alpha = revealFrac.coerceIn(0f, 1f)
                        val s = 0.80f + 0.22f * revealFrac.coerceAtMost(1f)
                        scaleX = s
                        scaleY = s
                    }
                    .clip(RoundedCornerShape(18.dp))
                    .background(accent.copy(alpha = 0.22f))
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.PlaylistPlay,
                    contentDescription = "Play Next",
                    tint = accent,
                    modifier = Modifier.size(19.dp)
                )
                Spacer(Modifier.width(5.dp))
                Text(
                    text = "Play Next",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    color = SpotifyTextPrimary
                )
            }
        }

        if (curX < -4f && onSwipeToggleLike != null) {
            val likeColor = if (isLiked) Color(0xFFFF4D6D) else accent
            Row(
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .padding(end = 14.dp)
                    .graphicsLayer {
                        alpha = revealFrac.coerceIn(0f, 1f)
                        val s = 0.80f + 0.22f * revealFrac.coerceAtMost(1f)
                        scaleX = s
                        scaleY = s
                    }
                    .clip(RoundedCornerShape(18.dp))
                    .background(likeColor.copy(alpha = 0.22f))
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = if (isLiked) Icons.Rounded.FavoriteBorder else Icons.Rounded.Favorite,
                    contentDescription = if (isLiked) "Remove Like" else "Like",
                    tint = likeColor,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(Modifier.width(5.dp))
                Text(
                    text = if (isLiked) "Remove" else "Like",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    color = SpotifyTextPrimary
                )
            }
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .graphicsLayer {
                    translationX = offsetX.value
                },
            content = content
        )
    }
}

/**
 * Clean tactile Like / Save button (subtle native scale feedback, zero sparkle particle clutter).
 */
@Composable
fun LikeBurstIconButton(
    isLiked: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
    iconSize: Dp = 26.dp,
    activeColor: Color = LocalKacpifyAccent.current,
    inactiveColor: Color = SpotifyTextPrimary
) {
    val haptics = rememberKacpifyHaptics()
    val scale by animateFloatAsState(
        targetValue = if (isLiked) 1.0f else 0.94f,
        animationSpec = spring(dampingRatio = 0.65f, stiffness = Spring.StiffnessMedium),
        label = "likeScale"
    )

    Box(
        modifier = modifier
            .size(iconSize + 16.dp)
            .clip(CircleShape)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = {
                    if (!isLiked) haptics.pop() else haptics.tap()
                    onToggle()
                }
            ),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = if (isLiked) Icons.Rounded.CheckCircle else Icons.Outlined.AddCircleOutline,
            contentDescription = if (isLiked) "Saved" else "Save",
            tint = if (isLiked) activeColor else inactiveColor,
            modifier = Modifier
                .size(iconSize)
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                }
        )
    }
}

/**
 * Morphing Play / Pause icon with bouncy spring scale + subtle cross-rotation.
 */
@Composable
fun PlayPauseMorphIcon(
    isPlaying: Boolean,
    tint: Color,
    size: Dp = 32.dp,
    modifier: Modifier = Modifier
) {
    val animationsOn = LocalAnimationsEnabled.current
    AnimatedContent(
        targetState = isPlaying,
        transitionSpec = {
            if (animationsOn) {
                (fadeIn(tween(140)) + scaleIn(spring(dampingRatio = 0.56f, stiffness = Spring.StiffnessMedium), initialScale = 0.65f)) togetherWith
                    (fadeOut(tween(110)) + scaleOut(tween(110), targetScale = 0.65f))
            } else {
                fadeIn(tween(0)) togetherWith fadeOut(tween(0))
            }
        },
        label = "playPauseMorph",
        modifier = modifier
    ) { playing ->
        Icon(
            imageVector = if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
            contentDescription = if (playing) "Pause" else "Play",
            tint = tint,
            modifier = Modifier.size(size)
        )
    }
}

/**
 * Static zero-idle-cost radial aura wrapper (no infinite animation loop).
 */
@Composable
fun AmbientGlassAurora(
    primaryColor: Color,
    secondaryColor: Color,
    intensity: Float = 0.22f,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier.fillMaxSize()) {
        val w = size.width
        val h = size.height
        val r1 = maxOf(w, h) * 0.62f
        val r2 = maxOf(w, h) * 0.54f

        val c1 = Offset(x = w * 0.32f, y = h * 0.18f)
        val c2 = Offset(x = w * 0.80f, y = h * 0.72f)

        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(primaryColor.copy(alpha = intensity), primaryColor.copy(alpha = intensity * 0.35f), Color.Transparent),
                center = c1,
                radius = r1
            ),
            radius = r1,
            center = c1
        )
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(secondaryColor.copy(alpha = intensity * 0.80f), secondaryColor.copy(alpha = intensity * 0.25f), Color.Transparent),
                center = c2,
                radius = r2
            ),
            radius = r2,
            center = c2
        )
    }
}
