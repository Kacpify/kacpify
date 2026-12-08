package com.kacpify.app.ui.glass

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.kacpify.app.ui.components.rememberKacpifyHaptics
import com.kacpify.app.ui.theme.LocalGlassEnabled
import com.kacpify.app.ui.theme.LocalKacpifyAccent
import com.kacpify.app.ui.theme.LocalKacpifySurface
import com.kacpify.app.ui.theme.SpotifyTextPrimary
import com.kacpify.app.ui.theme.rememberKacpifyGlassStyle
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs

/**
 * Shared overlay scale state so opening any in-window LiquidGlassBottomSheet smoothly recesses
 * the underlying app surface (Apple iOS 26 depth scale-back: 1.0f -> 0.945f).
 */
@Stable
class ModalBackdropScaleState {
    var activeSheetDepth by mutableFloatStateOf(0f)
}

val LocalModalBackdropScale = staticCompositionLocalOf { ModalBackdropScaleState() }

/**
 * Root-level overlay portal so any [LiquidGlassBottomSheet] or [LiquidGlassDialog] opened from
 * inside a NavHost destination (e.g., playlist 3-dots menu, settings dialogs) always renders in
 * LAYER 4 above the floating MiniPlayer and Bottom Navigation Bar with live backdrop refraction.
 */
@Stable
class OverlayPortalEntry(
    val id: Any,
    initialContent: @Composable () -> Unit
) {
    var content by mutableStateOf(initialContent)
}

@Stable
class RootOverlayPortalState {
    val entries = mutableStateListOf<OverlayPortalEntry>()

    fun upsert(id: Any, content: @Composable () -> Unit) {
        val existing = entries.firstOrNull { it.id === id }
        if (existing != null) {
            existing.content = content
        } else {
            entries.add(OverlayPortalEntry(id, content))
        }
    }

    fun remove(id: Any) {
        entries.removeAll { it.id === id }
    }
}

val LocalRootOverlayPortal = staticCompositionLocalOf<RootOverlayPortalState?> { null }
val LocalInsideRootOverlayPortal = staticCompositionLocalOf { false }

@Composable
fun RootOverlayPortalHost(state: RootOverlayPortalState) {
    CompositionLocalProvider(LocalInsideRootOverlayPortal provides true) {
        state.entries.forEach { entry ->
            key(entry.id) {
                entry.content()
            }
        }
    }
}

/**
 * In-window Apple Music / iOS 26 Liquid Glass floating bottom sheet.
 * Because it renders in the same window as the captured backdrop layers (and automatically portals
 * above MiniPlayer & NavBar when opened from inside NavHost), it achieves full-screen coverage and
 * real-time AGSL optical refraction without bottom-bar overlap.
 */
@Composable
fun LiquidGlassBottomSheet(
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    maxHeightFraction: Float = 0.86f,
    content: @Composable ColumnScope.() -> Unit
) {
    val portal = LocalRootOverlayPortal.current
    val insidePortal = LocalInsideRootOverlayPortal.current
    if (portal != null && !insidePortal) {
        val entryId = remember { Any() }
        val onDismissState = rememberUpdatedState(onDismiss)
        val modifierState = rememberUpdatedState(modifier)
        val maxHeightState = rememberUpdatedState(maxHeightFraction)
        val contentState = rememberUpdatedState(content)
        DisposableEffect(portal, entryId) {
            portal.upsert(entryId) {
                LiquidGlassBottomSheetContent(
                    onDismiss = { onDismissState.value() },
                    modifier = modifierState.value,
                    maxHeightFraction = maxHeightState.value,
                    content = { contentState.value.invoke(this) }
                )
            }
            onDispose { portal.remove(entryId) }
        }
        return
    }
    LiquidGlassBottomSheetContent(
        onDismiss = onDismiss,
        modifier = modifier,
        maxHeightFraction = maxHeightFraction,
        content = content
    )
}

@Composable
private fun LiquidGlassBottomSheetContent(
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    maxHeightFraction: Float = 0.86f,
    content: @Composable ColumnScope.() -> Unit
) {
    val glassOn = LocalGlassEnabled.current
    val surfaceColor = LocalKacpifySurface.current
    val modalScaleState = LocalModalBackdropScale.current
    val haptics = rememberKacpifyHaptics()
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val screenHeightDp = LocalConfiguration.current.screenHeightDp.dp
    val maxSheetHeight: Dp = (screenHeightDp * maxHeightFraction).coerceAtLeast(240.dp)
    val dismissThresholdPx = with(density) { 130.dp.toPx() }
    val enterOffsetPx = with(density) { 420.dp.toPx() }

    val sheetOffsetY = remember { Animatable(enterOffsetPx) }
    val scrimAlpha = remember { Animatable(0f) }
    var dismissed by remember { mutableStateOf(false) }
    var snappedThreshold by remember { mutableStateOf(false) }

    fun animateDismiss() {
        if (dismissed) return
        dismissed = true
        scope.launch {
            launch { scrimAlpha.animateTo(0f, tween(200)) }
            launch {
                sheetOffsetY.animateTo(
                    targetValue = enterOffsetPx * 1.15f,
                    animationSpec = spring(dampingRatio = 0.9f, stiffness = Spring.StiffnessMedium)
                )
            }
            modalScaleState.activeSheetDepth = 0f
            delay(180L)
            onDismiss()
        }
    }

    LaunchedEffect(Unit) {
        haptics.tap()
        launch { scrimAlpha.animateTo(1f, tween(260)) }
        launch {
            sheetOffsetY.animateTo(
                targetValue = 0f,
                animationSpec = spring(
                    dampingRatio = 0.74f,
                    stiffness = Spring.StiffnessMediumLow
                )
            )
        }
    }

    LaunchedEffect(sheetOffsetY.value, scrimAlpha.value) {
        val openProgress = (1f - (sheetOffsetY.value / enterOffsetPx).coerceIn(0f, 1f)) * scrimAlpha.value
        modalScaleState.activeSheetDepth = openProgress.coerceIn(0f, 1f)
    }

    DisposableEffect(Unit) {
        onDispose {
            modalScaleState.activeSheetDepth = 0f
        }
    }

    BackHandler(enabled = !dismissed) {
        animateDismiss()
    }

    val glassStyle = rememberKacpifyGlassStyle(
        cornerRadius = 30.dp,
        blurScale = 1.25f,
        surfaceAlpha = 0.36f,
        tier = LiquidGlassTier.CHROME,
        elevationShadowAlpha = 0.45f
    )

    Box(
        modifier = Modifier
            .fillMaxSize()
            .zIndex(80f)
    ) {
        // Scrim tap-to-dismiss
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.68f * scrimAlpha.value))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = ::animateDismiss
                )
        )

        // Floating iOS 26 Curved Liquid Glass Sheet
        Column(
            modifier = modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .navigationBarsPadding()
                .imePadding()
                .padding(horizontal = 10.dp, vertical = 10.dp)
                .heightIn(max = maxSheetHeight)
                .graphicsLayer {
                    translationY = sheetOffsetY.value
                }
                .then(
                    if (glassOn) {
                        Modifier.liquidGlass(enabled = true, style = glassStyle)
                    } else {
                        Modifier
                            .clip(RoundedCornerShape(28.dp))
                            .background(surfaceColor)
                    }
                )
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = {}
                )
        ) {
            // Draggable Liquid Glass Grabber Zone
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .pointerInput(Unit) {
                        detectVerticalDragGestures(
                            onDragStart = { snappedThreshold = false },
                            onVerticalDrag = { _, dragAmount ->
                                scope.launch {
                                    val cur = sheetOffsetY.value
                                    val next = if (cur + dragAmount < 0f) {
                                        // Rubber-band stretch upward
                                        cur + dragAmount * 0.20f
                                    } else {
                                        cur + dragAmount
                                    }
                                    sheetOffsetY.snapTo(next)
                                    val past = next > dismissThresholdPx
                                    if (past != snappedThreshold) {
                                        snappedThreshold = past
                                        haptics.tick()
                                    }
                                }
                            },
                            onDragEnd = {
                                if (sheetOffsetY.value > dismissThresholdPx) {
                                    haptics.snap()
                                    animateDismiss()
                                } else {
                                    scope.launch {
                                        sheetOffsetY.animateTo(
                                            targetValue = 0f,
                                            animationSpec = spring(
                                                dampingRatio = 0.65f,
                                                stiffness = Spring.StiffnessMedium
                                            )
                                        )
                                    }
                                }
                            },
                            onDragCancel = {
                                scope.launch {
                                    sheetOffsetY.animateTo(0f, spring(dampingRatio = 0.7f))
                                }
                            }
                        )
                    }
                    .padding(top = 12.dp, bottom = 10.dp),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .width(42.dp)
                        .height(4.5.dp)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.38f))
                )
            }

            content()
        }
    }
}

/**
 * In-window Liquid Glass floating dialog with spring overshoot pop-in and live GPU refraction.
 * Automatically portals to LAYER 4 when opened from inside a NavHost screen.
 */
@Composable
fun LiquidGlassDialog(
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit
) {
    val portal = LocalRootOverlayPortal.current
    val insidePortal = LocalInsideRootOverlayPortal.current
    if (portal != null && !insidePortal) {
        val entryId = remember { Any() }
        val onDismissState = rememberUpdatedState(onDismiss)
        val modifierState = rememberUpdatedState(modifier)
        val contentState = rememberUpdatedState(content)
        DisposableEffect(portal, entryId) {
            portal.upsert(entryId) {
                LiquidGlassDialogContent(
                    onDismiss = { onDismissState.value() },
                    modifier = modifierState.value,
                    content = { contentState.value.invoke(this) }
                )
            }
            onDispose { portal.remove(entryId) }
        }
        return
    }
    LiquidGlassDialogContent(
        onDismiss = onDismiss,
        modifier = modifier,
        content = content
    )
}

@Composable
private fun LiquidGlassDialogContent(
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit
) {
    val glassOn = LocalGlassEnabled.current
    val surfaceColor = LocalKacpifySurface.current
    val haptics = rememberKacpifyHaptics()
    var visible by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        haptics.tap()
        visible = true
    }

    val scale by animateFloatAsState(
        targetValue = if (visible) 1f else 0.86f,
        animationSpec = spring(dampingRatio = 0.66f, stiffness = Spring.StiffnessMedium),
        label = "glassDialogScale"
    )
    val alpha by animateFloatAsState(
        targetValue = if (visible) 1f else 0f,
        animationSpec = tween(200),
        label = "glassDialogAlpha"
    )

    BackHandler(onBack = onDismiss)

    val glassStyle = rememberKacpifyGlassStyle(
        cornerRadius = 28.dp,
        blurScale = 1.3f,
        surfaceAlpha = 0.40f,
        tier = LiquidGlassTier.CHROME,
        elevationShadowAlpha = 0.50f
    )

    Box(
        modifier = Modifier
            .fillMaxSize()
            .zIndex(95f)
            .imePadding(),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.68f * alpha))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onDismiss
                )
        )

        Column(
            modifier = modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp)
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                    this.alpha = alpha
                }
                .then(
                    if (glassOn) {
                        Modifier.liquidGlass(enabled = true, style = glassStyle)
                    } else {
                        Modifier
                            .clip(RoundedCornerShape(26.dp))
                            .background(surfaceColor)
                    }
                )
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = {}
                )
                .padding(22.dp),
            content = content
        )
    }
}

/**
 * Floating Apple-style Liquid Glass pill toast replacing flat Material snackbars.
 * Springs in dynamically and supports swipe left/right to dismiss.
 */
@Composable
fun FloatingLiquidGlassToast(
    message: String?,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    val accent = LocalKacpifyAccent.current
    val glassOn = LocalGlassEnabled.current
    val scope = rememberCoroutineScope()
    val offsetX = remember { Animatable(0f) }

    LaunchedEffect(message) {
        if (message != null) {
            offsetX.snapTo(0f)
            delay(2600L)
            onDismiss()
        }
    }

    val style = rememberKacpifyGlassStyle(
        cornerRadius = 28.dp,
        blurScale = 1.15f,
        surfaceAlpha = 0.22f,
        tier = LiquidGlassTier.CHROME,
        elevationShadowAlpha = 0.34f
    )

    AnimatedVisibility(
        visible = message != null,
        enter = fadeIn(tween(180)) +
            slideInVertically(spring(dampingRatio = 0.65f, stiffness = Spring.StiffnessMedium)) { it / 2 } +
            scaleIn(spring(dampingRatio = 0.65f, stiffness = Spring.StiffnessMedium), initialScale = 0.88f),
        exit = fadeOut(tween(160)) + slideOutVertically(tween(180)) { it / 2 } + scaleOut(tween(160), targetScale = 0.90f),
        modifier = modifier
    ) {
        if (message != null) {
            Row(
                modifier = Modifier
                    .padding(horizontal = 18.dp, vertical = 6.dp)
                    .graphicsLayer {
                        translationX = offsetX.value
                        alpha = (1f - abs(offsetX.value) / 360f).coerceIn(0f, 1f)
                    }
                    .pointerInput(message) {
                        detectHorizontalDragGestures(
                            onHorizontalDrag = { _, drag ->
                                scope.launch { offsetX.snapTo(offsetX.value + drag) }
                            },
                            onDragEnd = {
                                if (abs(offsetX.value) > 110f) {
                                    onDismiss()
                                } else {
                                    scope.launch {
                                        offsetX.animateTo(0f, spring(dampingRatio = 0.6f))
                                    }
                                }
                            }
                        )
                    }
                    .then(
                        if (glassOn) Modifier.liquidGlass(enabled = true, style = style)
                        else Modifier
                            .clip(RoundedCornerShape(28.dp))
                            .background(Color(0xFF242424))
                    )
                    .padding(horizontal = 16.dp, vertical = 11.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Rounded.CheckCircle,
                    contentDescription = null,
                    tint = accent,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(Modifier.width(9.dp))
                Text(
                    text = message,
                    color = SpotifyTextPrimary,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}
