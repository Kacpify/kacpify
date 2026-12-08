package com.kacpify.app.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material.icons.rounded.MusicOff
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.kacpify.app.ui.glass.appleGlassSurface
import com.kacpify.app.ui.theme.LocalGlassEnabled
import com.kacpify.app.ui.theme.LocalKacpifyAccent
import com.kacpify.app.ui.theme.SpotifyPureBlack
import com.kacpify.app.ui.theme.SpotifySurfaceElevated
import com.kacpify.app.ui.theme.SpotifyTextSecondary
import com.kacpify.app.ui.theme.rememberKacpifyGlassStyle

@Composable
fun rememberShimmerPhase(): Float {
    val transition = rememberInfiniteTransition(label = "glassShimmer")
    val phase by transition.animateFloat(
        initialValue = -0.6f,
        targetValue = 1.6f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1250, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "shimmerSweep"
    )
    return phase
}

@Composable
fun ShimmerBox(
    modifier: Modifier = Modifier,
    cornerRadius: Int = 12
) {
    val phase = rememberShimmerPhase()
    val glassOn = LocalGlassEnabled.current
    val base = if (glassOn) Color.White.copy(alpha = 0.08f) else SpotifySurfaceElevated.copy(alpha = 0.45f)
    val highlight = if (glassOn) Color.White.copy(alpha = 0.22f) else Color.White.copy(alpha = 0.14f)

    Box(
        modifier = modifier
            .clip(RoundedCornerShape(cornerRadius.dp))
            .drawBehind {
                val w = size.width
                val h = size.height
                val sweepStart = Offset(w * (phase - 0.35f), 0f)
                val sweepEnd = Offset(w * (phase + 0.35f), h)
                drawRoundRect(
                    brush = Brush.linearGradient(
                        colors = listOf(base, highlight, base),
                        start = sweepStart,
                        end = sweepEnd
                    ),
                    cornerRadius = CornerRadius(cornerRadius.dp.toPx(), cornerRadius.dp.toPx())
                )
                if (glassOn) {
                    drawRoundRect(
                        color = Color.White.copy(alpha = 0.10f),
                        cornerRadius = CornerRadius(cornerRadius.dp.toPx(), cornerRadius.dp.toPx()),
                        style = Stroke(width = 0.8.dp.toPx())
                    )
                }
            }
    )
}

@Composable
fun HomeShimmerLoading() {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            repeat(2) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ShimmerBox(modifier = Modifier.weight(1f).height(58.dp), cornerRadius = 14)
                    ShimmerBox(modifier = Modifier.weight(1f).height(58.dp), cornerRadius = 14)
                }
            }
        }
        repeat(3) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                ShimmerBox(modifier = Modifier.width(170.dp).height(22.dp), cornerRadius = 8)
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    repeat(3) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            ShimmerBox(modifier = Modifier.size(144.dp), cornerRadius = 16)
                            ShimmerBox(modifier = Modifier.width(120.dp).height(14.dp), cornerRadius = 6)
                            ShimmerBox(modifier = Modifier.width(90.dp).height(12.dp), cornerRadius = 6)
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun TrackListShimmer(count: Int = 8) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        repeat(count) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                ShimmerBox(modifier = Modifier.size(50.dp), cornerRadius = 10)
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    ShimmerBox(modifier = Modifier.fillMaxWidth(0.7f).height(15.dp), cornerRadius = 6)
                    ShimmerBox(modifier = Modifier.fillMaxWidth(0.45f).height(12.dp), cornerRadius = 6)
                }
            }
        }
    }
}

@Composable
fun EmptyOrErrorState(
    title: String,
    subtitle: String,
    icon: ImageVector = Icons.Rounded.MusicOff,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val accent = LocalKacpifyAccent.current
    val glassOn = LocalGlassEnabled.current

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp, vertical = 32.dp)
            .then(
                if (glassOn) Modifier.appleGlassSurface(cornerRadius = 22.dp, fillAlpha = 0.09f, borderAlpha = 0.18f)
                else Modifier
                    .clip(RoundedCornerShape(24.dp))
                    .background(Color.White.copy(alpha = 0.05f))
            )
            .padding(horizontal = 24.dp, vertical = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Box(
            modifier = Modifier
                .size(64.dp)
                .clip(CircleShape)
                .background(accent.copy(alpha = 0.16f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = accent,
                modifier = Modifier.size(34.dp)
            )
        }
        Spacer(Modifier.height(16.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
            color = Color.White,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = subtitle,
            style = MaterialTheme.typography.bodyMedium,
            color = SpotifyTextSecondary,
            textAlign = TextAlign.Center
        )
        if (actionLabel != null && onAction != null) {
            Spacer(Modifier.height(20.dp))
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(accent)
                    .spotifyBounceClick(scaleDown = 0.92f, onClick = onAction)
                    .padding(horizontal = 22.dp, vertical = 11.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Rounded.Refresh, contentDescription = null, tint = SpotifyPureBlack, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(7.dp))
                Text(actionLabel, style = MaterialTheme.typography.labelLarge, color = SpotifyPureBlack, fontWeight = FontWeight.ExtraBold)
            }
        }
    }
}
