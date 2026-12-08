package com.kacpify.app.ui.player

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.ClearAll
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.LibraryAdd
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kacpify.app.player.PlaybackUiState
import com.kacpify.app.ui.components.KacpifyArtwork
import com.kacpify.app.ui.components.rememberKacpifyHaptics
import com.kacpify.app.ui.components.spotifyBounceClick
import com.kacpify.app.ui.glass.LiquidGlassBottomSheet
import com.kacpify.app.ui.theme.LocalKacpifyAccent
import com.kacpify.app.ui.theme.SpotifyError
import com.kacpify.app.ui.theme.SpotifyTextPrimary
import com.kacpify.app.ui.theme.SpotifyTextSecondary
import kotlinx.coroutines.launch
import kotlin.math.abs

@Composable
fun QueueBottomSheet(
    state: PlaybackUiState,
    onDismiss: () -> Unit,
    onSelectIndex: (Int) -> Unit,
    onRemoveIndex: (Int) -> Unit,
    onMoveItem: (Int, Int) -> Unit = { _, _ -> },
    onShuffleUpNext: () -> Unit = {},
    onClearUpNext: () -> Unit = {},
    onSaveQueueToSpotify: () -> Unit = {}
) {
    val accent = LocalKacpifyAccent.current
    val haptics = rememberKacpifyHaptics()
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val removeThresholdPx = with(density) { 92.dp.toPx() }

    val upNext = if (state.currentIndex in state.queue.indices) {
        state.queue.drop(state.currentIndex + 1)
    } else emptyList()

    LiquidGlassBottomSheet(onDismiss = onDismiss) {
        Column(modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp)) {
            Text(
                text = "Queue",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Black,
                color = SpotifyTextPrimary,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp)
            )

            // Queue Pro Quick Action Bar (Save to Spotify, Shuffle Up Next, Clear Up Next)
            if (state.queue.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    QueueChipButton(
                        icon = Icons.Rounded.LibraryAdd,
                        label = "Save to Spotify",
                        tint = accent,
                        onClick = {
                            haptics.tap()
                            onSaveQueueToSpotify()
                        }
                    )
                    if (upNext.size > 1) {
                        QueueChipButton(
                            icon = Icons.Rounded.Shuffle,
                            label = "Shuffle",
                            tint = SpotifyTextPrimary,
                            onClick = {
                                haptics.snap()
                                onShuffleUpNext()
                            }
                        )
                    }
                    if (upNext.isNotEmpty()) {
                        QueueChipButton(
                            icon = Icons.Rounded.ClearAll,
                            label = "Clear",
                            tint = SpotifyError,
                            onClick = {
                                haptics.confirm()
                                onClearUpNext()
                            }
                        )
                    }
                }
            }

            state.currentTrack?.let { current ->
                Text(
                    text = "Now playing",
                    style = MaterialTheme.typography.labelLarge,
                    color = SpotifyTextSecondary,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp)
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 4.dp)
                        .clip(RoundedCornerShape(18.dp))
                        .background(accent.copy(alpha = 0.14f))
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    KacpifyArtwork(
                        url = current.cardThumbnailUrl,
                        fallbackUrl = current.thumbnailUrl,
                        contentDescription = current.title,
                        modifier = Modifier.size(48.dp),
                        shape = RoundedCornerShape(10.dp)
                    )
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = current.title,
                            style = MaterialTheme.typography.titleMedium,
                            color = accent,
                            fontWeight = FontWeight.ExtraBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = current.artist,
                            style = MaterialTheme.typography.bodySmall,
                            color = SpotifyTextSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            HorizontalDivider(color = Color.White.copy(alpha = 0.10f), modifier = Modifier.padding(vertical = 8.dp))

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Next in queue (${upNext.size})",
                    style = MaterialTheme.typography.labelLarge,
                    color = SpotifyTextSecondary,
                    modifier = Modifier.weight(1f)
                )
                if (upNext.isNotEmpty()) {
                    Text(
                        text = "Swipe left to remove",
                        fontSize = 11.sp,
                        color = SpotifyTextSecondary.copy(alpha = 0.65f)
                    )
                }
            }

            if (upNext.isEmpty()) {
                Text(
                    text = "Autoplay Radio will add similar studio songs automatically when this track finishes.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = SpotifyTextSecondary,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 14.dp)
                )
            } else {
                LazyColumn(
                    contentPadding = PaddingValues(bottom = 18.dp),
                    modifier = Modifier.fillMaxWidth().weight(1f, fill = false)
                ) {
                    itemsIndexed(upNext, key = { idx, t -> "${t.id}_$idx" }) { offset, track ->
                        val realIndex = state.currentIndex + 1 + offset
                        val swipeX = remember(track.id, offset) { Animatable(0f) }

                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .animateItem()
                                .pointerInput(realIndex) {
                                    detectHorizontalDragGestures(
                                        onHorizontalDrag = { _, drag ->
                                            val next = (swipeX.value + drag).coerceIn(-removeThresholdPx * 1.4f, 0f)
                                            scope.launch { swipeX.snapTo(next) }
                                        },
                                        onDragEnd = {
                                            if (swipeX.value <= -removeThresholdPx) {
                                                haptics.confirm()
                                                onRemoveIndex(realIndex)
                                            } else {
                                                scope.launch {
                                                    swipeX.animateTo(0f, spring(dampingRatio = 0.62f, stiffness = Spring.StiffnessMedium))
                                                }
                                            }
                                        },
                                        onDragCancel = {
                                            scope.launch { swipeX.animateTo(0f, spring(dampingRatio = 0.65f)) }
                                        }
                                    )
                                }
                        ) {
                            val reveal = (abs(swipeX.value) / removeThresholdPx).coerceIn(0f, 1f)
                            if (reveal > 0.06f) {
                                Row(
                                    modifier = Modifier
                                        .align(Alignment.CenterEnd)
                                        .padding(end = 18.dp)
                                        .graphicsLayer { alpha = reveal; scaleX = 0.8f + 0.25f * reveal; scaleY = 0.8f + 0.25f * reveal }
                                        .clip(RoundedCornerShape(14.dp))
                                        .background(SpotifyError.copy(alpha = 0.28f))
                                        .padding(horizontal = 10.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(Icons.Rounded.DeleteOutline, contentDescription = null, tint = SpotifyError, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Remove", fontSize = 11.5.sp, fontWeight = FontWeight.Bold, color = Color.White)
                                }
                            }

                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .graphicsLayer { translationX = swipeX.value }
                                    .padding(horizontal = 10.dp, vertical = 2.dp)
                                    .clip(RoundedCornerShape(16.dp))
                                    .spotifyBounceClick(scaleDown = 0.97f, enable3DTilt = false) { onSelectIndex(realIndex) }
                                    .padding(start = 10.dp, end = 2.dp, top = 6.dp, bottom = 6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                KacpifyArtwork(
                                    url = track.cardThumbnailUrl,
                                    fallbackUrl = track.thumbnailUrl,
                                    contentDescription = track.title,
                                    modifier = Modifier.size(44.dp),
                                    shape = RoundedCornerShape(8.dp)
                                )
                                Spacer(Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = track.title,
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = SpotifyTextPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = track.artist,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = SpotifyTextSecondary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                if (offset > 0) {
                                    IconButton(
                                        onClick = { haptics.tick(); onMoveItem(realIndex, realIndex - 1) },
                                        modifier = Modifier.size(32.dp)
                                    ) {
                                        Icon(Icons.Rounded.ArrowUpward, contentDescription = "Move up", tint = SpotifyTextSecondary, modifier = Modifier.size(16.dp))
                                    }
                                }
                                if (offset < upNext.lastIndex) {
                                    IconButton(
                                        onClick = { haptics.tick(); onMoveItem(realIndex, realIndex + 1) },
                                        modifier = Modifier.size(32.dp)
                                    ) {
                                        Icon(Icons.Rounded.ArrowDownward, contentDescription = "Move down", tint = SpotifyTextSecondary, modifier = Modifier.size(16.dp))
                                    }
                                }
                                IconButton(
                                    onClick = { haptics.tap(); onRemoveIndex(realIndex) },
                                    modifier = Modifier.size(34.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Close,
                                        contentDescription = "Remove from queue",
                                        tint = SpotifyTextSecondary,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun QueueChipButton(
    icon: ImageVector,
    label: String,
    tint: Color,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(Color.White.copy(alpha = 0.08f))
            .spotifyBounceClick(scaleDown = 0.94f, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(15.dp))
        Spacer(Modifier.width(5.dp))
        Text(label, fontSize = 11.5.sp, fontWeight = FontWeight.Bold, color = Color.White)
    }
}
