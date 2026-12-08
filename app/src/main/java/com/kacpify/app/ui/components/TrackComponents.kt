package com.kacpify.app.ui.components

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.outlined.AddCircleOutline
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Insights
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Radio
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.Verified
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.kacpify.app.data.local.PlaylistSummary
import com.kacpify.app.data.local.SavedCollectionEntity
import com.kacpify.app.data.local.TrackSwipeAction
import com.kacpify.app.data.model.BrowseItem
import com.kacpify.app.data.model.BrowseItemType
import com.kacpify.app.data.model.Track
import com.kacpify.app.data.model.formatDurationMs
import com.kacpify.app.data.model.upgradeThumbnailUrl
import com.kacpify.app.data.spotify.SpotifySession
import com.kacpify.app.player.PlaybackProgress
import com.kacpify.app.ui.glass.LiquidGlassBottomSheet
import com.kacpify.app.ui.glass.LiquidGlassDialog
import com.kacpify.app.ui.glass.appleGlassSurface
import com.kacpify.app.ui.theme.LocalArtworkCornerStyle
import com.kacpify.app.ui.theme.LocalGlassEnabled
import com.kacpify.app.ui.theme.LocalKacpifyAccent
import com.kacpify.app.ui.theme.LocalKacpifySettings
import com.kacpify.app.ui.theme.LocalPerformanceTier
import com.kacpify.app.ui.theme.PerformanceTier
import com.kacpify.app.ui.theme.SpotifyDivider
import com.kacpify.app.ui.theme.SpotifyError
import com.kacpify.app.ui.theme.SpotifyPureBlack
import com.kacpify.app.ui.theme.SpotifySurfaceElevated
import com.kacpify.app.ui.theme.SpotifyTextMuted
import com.kacpify.app.ui.theme.SpotifyTextPrimary
import com.kacpify.app.ui.theme.SpotifyTextSecondary
import com.kacpify.app.ui.theme.rememberKacpifyGlassStyle
import kotlinx.coroutines.flow.StateFlow

@Immutable
data class TrackQuickActions(
    val onPlayNext: (Track) -> Unit,
    val onToggleLike: (Track) -> Unit,
    val onAddToQueue: (Track) -> Unit = {},
    val onAddToPlaylist: (Track) -> Unit = {},
    val onDownload: (Track) -> Unit = {}
)

val LocalTrackArtResolver = staticCompositionLocalOf<(suspend (Track) -> String)?> { null }
val LocalPlaybackIsPlaying = staticCompositionLocalOf { false }
val LocalPlaybackProgress = staticCompositionLocalOf<StateFlow<PlaybackProgress>?> { null }
val LocalTrackQuickActions = staticCompositionLocalOf<TrackQuickActions?> { null }

@Composable
fun KacpifyArtwork(
    url: String,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    fallbackUrl: String? = null,
    shape: Shape = RoundedCornerShape(LocalArtworkCornerStyle.current.cardDp.dp),
    placeholderIcon: ImageVector = Icons.Rounded.MusicNote,
    decodeSizePx: Int = 256
) {
    val context = LocalContext.current
    val perfTier = LocalPerformanceTier.current
    var useFallback by remember(url) { mutableStateOf(false) }
    val activeUrl = if (useFallback && !fallbackUrl.isNullOrBlank() && fallbackUrl != url) fallbackUrl else url
    val effectiveSize = if (perfTier == PerformanceTier.LITE) decodeSizePx.coerceAtMost(320) else decodeSizePx
    val imageRequest = remember(activeUrl, effectiveSize, perfTier) {
        if (activeUrl.isNotBlank()) {
            ImageRequest.Builder(context)
                .data(activeUrl)
                .size(effectiveSize)
                .allowRgb565(true)
                .crossfade(if (perfTier == PerformanceTier.LITE) 0 else 140)
                .build()
        } else null
    }

    Box(
        modifier = modifier
            .clip(shape)
            .background(SpotifySurfaceElevated),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = placeholderIcon,
            contentDescription = null,
            tint = SpotifyTextMuted,
            modifier = Modifier.size(26.dp)
        )
        if (imageRequest != null) {
            AsyncImage(
                model = imageRequest,
                contentDescription = contentDescription,
                contentScale = ContentScale.Crop,
                onError = {
                    if (!useFallback && !fallbackUrl.isNullOrBlank() && fallbackUrl != url) {
                        useFallback = true
                    }
                },
                modifier = Modifier.fillMaxSize()
            )
        }
    }
}

@Composable
fun SpotifyUserAvatar(
    session: SpotifySession,
    size: Dp = 32.dp,
    onClick: () -> Unit
) {
    val accent = LocalKacpifyAccent.current
    val glassOn = LocalGlassEnabled.current

    Box(
        modifier = Modifier
            .size(size + if (glassOn) 3.dp else 0.dp)
            .appleGlassSurface(cornerRadius = (size + 3.dp) / 2, fillAlpha = 0.08f, borderAlpha = 0.28f, enabled = glassOn)
            .spotifyBounceClick(scaleDown = 0.90f, onClick = onClick)
            .padding(if (glassOn) 1.5.dp else 0.dp),
        contentAlignment = Alignment.Center
    ) {
        if (session.avatarUrl.isNotBlank()) {
            KacpifyArtwork(
                url = session.avatarUrl,
                contentDescription = session.displayName,
                shape = CircleShape,
                placeholderIcon = Icons.Rounded.Person,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clip(CircleShape)
                    .background(accent),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = session.initialLetter,
                    color = SpotifyPureBlack,
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = (size.value * 0.46f).sp
                )
            }
        }
    }
}

@Composable
fun PlaylistMosaicArt(
    urls: List<String>,
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(LocalArtworkCornerStyle.current.cardDp.dp)
) {
    Box(
        modifier = modifier
            .clip(shape)
            .background(SpotifySurfaceElevated),
        contentAlignment = Alignment.Center
    ) {
        when {
            urls.isEmpty() -> {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.QueueMusic,
                    contentDescription = null,
                    tint = SpotifyTextSecondary,
                    modifier = Modifier.size(28.dp)
                )
            }
            urls.size < 4 -> {
                KacpifyArtwork(
                    url = upgradeThumbnailUrl(urls.first(), 360),
                    fallbackUrl = urls.first(),
                    contentDescription = null,
                    shape = shape,
                    modifier = Modifier.fillMaxSize()
                )
            }
            else -> {
                Column(Modifier.fillMaxSize()) {
                    Row(Modifier.weight(1f)) {
                        KacpifyArtwork(
                            url = upgradeThumbnailUrl(urls[0], 240),
                            fallbackUrl = urls[0],
                            contentDescription = null,
                            shape = RoundedCornerShape(0.dp),
                            modifier = Modifier.weight(1f).fillMaxSize()
                        )
                        KacpifyArtwork(
                            url = upgradeThumbnailUrl(urls[1], 240),
                            fallbackUrl = urls[1],
                            contentDescription = null,
                            shape = RoundedCornerShape(0.dp),
                            modifier = Modifier.weight(1f).fillMaxSize()
                        )
                    }
                    Row(Modifier.weight(1f)) {
                        KacpifyArtwork(
                            url = upgradeThumbnailUrl(urls[2], 240),
                            fallbackUrl = urls[2],
                            contentDescription = null,
                            shape = RoundedCornerShape(0.dp),
                            modifier = Modifier.weight(1f).fillMaxSize()
                        )
                        KacpifyArtwork(
                            url = upgradeThumbnailUrl(urls[3], 240),
                            fallbackUrl = urls[3],
                            contentDescription = null,
                            shape = RoundedCornerShape(0.dp),
                            modifier = Modifier.weight(1f).fillMaxSize()
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun TrackRow(
    track: Track,
    isPlaying: Boolean,
    isLiked: Boolean = false,
    isDownloaded: Boolean = false,
    downloadProgress: Float? = null,
    trackNumber: Int? = null,
    onClick: () -> Unit,
    onMoreClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val accent = LocalKacpifyAccent.current
    val settings = LocalKacpifySettings.current
    val glassOn = LocalGlassEnabled.current
    val perfTier = LocalPerformanceTier.current
    val artCorner = LocalArtworkCornerStyle.current.cardDp
    val density = settings.listDensity
    val artResolver = LocalTrackArtResolver.current
    val quickActions = LocalTrackQuickActions.current
    val haptics = rememberKacpifyHaptics()

    fun resolveSwipeCallback(action: TrackSwipeAction): (() -> Unit)? {
        val qa = quickActions ?: return null
        return when (action) {
            TrackSwipeAction.PLAY_NEXT -> { { qa.onPlayNext(track) } }
            TrackSwipeAction.LIKE -> { { qa.onToggleLike(track) } }
            TrackSwipeAction.ADD_TO_QUEUE -> { { qa.onAddToQueue(track) } }
            TrackSwipeAction.ADD_TO_PLAYLIST -> { { qa.onAddToPlaylist(track) } }
            TrackSwipeAction.DOWNLOAD -> { { qa.onDownload(track) } }
            TrackSwipeAction.OFF -> null
        }
    }

    var resolvedThumb by remember(track.id, track.thumbnailUrl) {
        mutableStateOf(track.thumbnailUrl)
    }

    val needsArt = resolvedThumb.isBlank() ||
        resolvedThumb.contains("mosaic.scdn.co") ||
        resolvedThumb.contains("ab67706f")
    if (needsArt && artResolver != null) {
        LaunchedEffect(track.id, resolvedThumb) {
            val fetched = runCatching { artResolver(track) }.getOrNull()
            if (!fetched.isNullOrBlank()) {
                resolvedThumb = fetched
            }
        }
    }

    val likedScale by animateFloatAsState(
        targetValue = if (isLiked) 1f else 0.78f,
        animationSpec = if (perfTier == PerformanceTier.LITE) {
            androidx.compose.animation.core.tween(120)
        } else {
            spring(dampingRatio = Spring.DampingRatioMediumBouncy)
        },
        label = "likedPop"
    )

    SwipeableTrackActionRow(
        isLiked = isLiked,
        onSwipePlayNext = resolveSwipeCallback(settings.swipeRightAction),
        onSwipeToggleLike = resolveSwipeCallback(settings.swipeLeftAction),
        modifier = modifier
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = if (isPlaying) 8.dp else 0.dp, vertical = if (isPlaying) 2.dp else 0.dp)
                .then(
                    if (isPlaying && glassOn) {
                        Modifier.appleGlassSurface(
                            cornerRadius = 14.dp,
                            tint = accent.copy(alpha = 0.12f),
                            fillAlpha = 0.08f,
                            borderAlpha = 0.22f
                        )
                    } else if (isPlaying) {
                        Modifier
                            .clip(RoundedCornerShape(14.dp))
                            .background(accent.copy(alpha = 0.10f))
                    } else Modifier
                )
                .clickable {
                    haptics.tap()
                    onClick()
                }
                .padding(
                    start = if (isPlaying) 10.dp else 16.dp,
                    end = if (isPlaying) 4.dp else 6.dp,
                    top = density.rowVerticalPadDp.dp,
                    bottom = density.rowVerticalPadDp.dp
                ),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (trackNumber != null) {
                Box(
                    modifier = Modifier.width(30.dp),
                    contentAlignment = Alignment.CenterStart
                ) {
                    Text(
                        text = "$trackNumber",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = if (isPlaying) FontWeight.Bold else FontWeight.Normal,
                        color = if (isPlaying) accent else SpotifyTextSecondary
                    )
                }
            } else if (settings.showTrackRowArt) {
                val displayUrl = remember(resolvedThumb) { upgradeThumbnailUrl(resolvedThumb, size = 180) }
                val rowArtShape = if (artCorner >= 500) CircleShape else RoundedCornerShape(artCorner.coerceAtMost(12).dp)
                KacpifyArtwork(
                    url = displayUrl,
                    fallbackUrl = resolvedThumb,
                    contentDescription = track.title,
                    modifier = Modifier.size(density.rowArtSizeDp.dp),
                    shape = rowArtShape,
                    decodeSizePx = 144
                )
                Spacer(Modifier.width(12.dp))
            }

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = track.title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = if (isPlaying) FontWeight.Bold else FontWeight.Medium,
                    color = if (isPlaying) accent else SpotifyTextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(2.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (downloadProgress != null) {
                        CircularProgressIndicator(
                            progress = { downloadProgress },
                            color = accent,
                            strokeWidth = 2.dp,
                            modifier = Modifier
                                .size(12.dp)
                                .padding(end = 5.dp)
                        )
                    } else if (isDownloaded) {
                        Icon(
                            imageVector = Icons.Rounded.DownloadDone,
                            contentDescription = "Downloaded",
                            tint = accent,
                            modifier = Modifier
                                .size(14.dp)
                                .padding(end = 4.dp)
                        )
                    }
                    if (track.isExplicit && settings.showExplicitBadges) {
                        Box(
                            modifier = Modifier
                                .padding(end = 5.dp)
                                .clip(RoundedCornerShape(3.dp))
                                .background(Color.White.copy(alpha = 0.62f))
                                .padding(horizontal = 4.dp, vertical = 0.5.dp)
                        ) {
                            Text(
                                text = "E",
                                color = SpotifyPureBlack,
                                fontSize = 9.sp,
                                fontWeight = FontWeight.ExtraBold
                            )
                        }
                    }
                    Text(
                        text = track.artist,
                        style = MaterialTheme.typography.bodySmall,
                        color = SpotifyTextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (settings.showTrackDurations && track.durationMs > 0L) {
                        Text(
                            text = " • ${formatDurationMs(track.durationMs)}",
                            style = MaterialTheme.typography.bodySmall,
                            color = SpotifyTextMuted,
                            maxLines = 1
                        )
                    }
                }
            }

            if (isLiked) {
                Icon(
                    imageVector = Icons.Rounded.CheckCircle,
                    contentDescription = "Saved in Liked Songs",
                    tint = accent,
                    modifier = Modifier
                        .padding(horizontal = 4.dp)
                        .size(18.dp)
                        .graphicsLayer {
                            scaleX = likedScale
                            scaleY = likedScale
                        }
                )
            }

            IconButton(onClick = {
                haptics.tap()
                onMoreClick()
            }) {
                Icon(
                    imageVector = Icons.Rounded.MoreVert,
                    contentDescription = "More options",
                    tint = SpotifyTextSecondary,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
    }
}

@Composable
fun SquareMediaCard(
    item: BrowseItem,
    onClick: () -> Unit,
    cardSize: Dp = 148.dp,
    modifier: Modifier = Modifier
) {
    val isArtist = item.type == BrowseItemType.ARTIST
    val artCorner = LocalArtworkCornerStyle.current.cardDp

    // Authentic Apple Music frameless sharp artwork directly on the dark canvas (zero bulky card frames!)
    Column(
        modifier = modifier
            .width(cardSize)
            .spotifyBounceClick(scaleDown = 0.95f, onClick = onClick),
        horizontalAlignment = if (isArtist) Alignment.CenterHorizontally else Alignment.Start
    ) {
        val artShape = if (isArtist) CircleShape else RoundedCornerShape(artCorner.dp)
        KacpifyArtwork(
            url = item.highResThumbnailUrl,
            fallbackUrl = item.thumbnailUrl,
            contentDescription = item.title,
            modifier = Modifier.size(cardSize),
            shape = artShape,
            placeholderIcon = if (isArtist) Icons.Rounded.Person else Icons.Rounded.MusicNote,
            decodeSizePx = 320
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = item.title,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            color = SpotifyTextPrimary,
            maxLines = if (isArtist) 1 else 2,
            overflow = TextOverflow.Ellipsis
        )
        if (!isArtist && item.subtitle.isNotBlank()) {
            Spacer(Modifier.height(2.dp))
            Text(
                text = item.subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = SpotifyTextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
fun QuickAccessTile(
    title: String,
    thumbnailUrl: String? = null,
    gradientColors: List<Color>? = null,
    icon: ImageVector? = null,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val glassOn = LocalGlassEnabled.current
    val cornerDp = if (glassOn) 11 else LocalArtworkCornerStyle.current.miniPlayerDp

    Row(
        modifier = modifier
            .height(56.dp)
            .then(
                if (glassOn) {
                    Modifier
                        .clip(RoundedCornerShape(cornerDp.dp))
                        .appleGlassSurface(cornerRadius = cornerDp.dp, fillAlpha = 0.085f, borderAlpha = 0.18f)
                } else {
                    Modifier
                        .clip(RoundedCornerShape(cornerDp.dp))
                        .background(Color(0xFF282828))
                }
            )
            .spotifyBounceClick(scaleDown = 0.96f, onClick = onClick),
        verticalAlignment = Alignment.CenterVertically
    ) {
        val artShape = RoundedCornerShape(topStart = cornerDp.dp, bottomStart = cornerDp.dp)

        if (gradientColors != null && icon != null) {
            Box(
                modifier = Modifier
                    .size(56.dp)
                    .clip(artShape)
                    .background(Brush.linearGradient(gradientColors)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = title,
                    tint = Color.White,
                    modifier = Modifier.size(22.dp)
                )
            }
        } else {
            val upgraded = remember(thumbnailUrl) { upgradeThumbnailUrl(thumbnailUrl.orEmpty(), 200) }
            KacpifyArtwork(
                url = upgraded,
                fallbackUrl = thumbnailUrl,
                contentDescription = title,
                modifier = Modifier.size(56.dp),
                shape = artShape
            )
        }
        Spacer(Modifier.width(9.dp))
        Text(
            text = title,
            fontSize = 12.5.sp,
            lineHeight = 16.sp,
            fontWeight = FontWeight.Bold,
            color = SpotifyTextPrimary,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(end = 9.dp)
        )
    }
}

@Composable
fun ProfileDrawerSheet(
    session: SpotifySession,
    onDismiss: () -> Unit,
    onOpenWrapped: () -> Unit,
    onSyncSpotify: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenHistory: () -> Unit,
    onLogout: () -> Unit
) {
    val accent = LocalKacpifyAccent.current
    LiquidGlassBottomSheet(onDismiss = onDismiss) {
        Column(modifier = Modifier.padding(bottom = 18.dp)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                SpotifyUserAvatar(session = session, size = 50.dp, onClick = {})
                Spacer(Modifier.width(14.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = session.displayName.ifBlank { "Spotify User" },
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                            color = SpotifyTextPrimary
                        )
                        Spacer(Modifier.width(6.dp))
                        Icon(
                            imageVector = Icons.Rounded.Verified,
                            contentDescription = "Connected",
                            tint = accent,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                    Text(
                        text = session.email.ifBlank { "Connected via Spotify" },
                        style = MaterialTheme.typography.bodySmall,
                        color = SpotifyTextSecondary
                    )
                }
            }

            HorizontalDivider(color = Color.White.copy(alpha = 0.10f), modifier = Modifier.padding(vertical = 8.dp))

            SheetActionItem(
                icon = Icons.Rounded.Insights,
                iconTint = Color(0xFFFF6B9D),
                label = "Your 2026 Wrapped",
                onClick = { onDismiss(); onOpenWrapped() }
            )
            SheetActionItem(
                icon = Icons.Rounded.Sync,
                iconTint = accent,
                label = "Sync Spotify library, follows & history",
                onClick = { onDismiss(); onSyncSpotify() }
            )
            SheetActionItem(
                icon = Icons.Rounded.History,
                label = "Listening history",
                onClick = { onDismiss(); onOpenHistory() }
            )
            SheetActionItem(
                icon = Icons.Rounded.Settings,
                label = "Settings & Liquid Glass Studio",
                onClick = { onDismiss(); onOpenSettings() }
            )
            HorizontalDivider(color = Color.White.copy(alpha = 0.10f), modifier = Modifier.padding(vertical = 6.dp))
            SheetActionItem(
                icon = Icons.AutoMirrored.Rounded.Logout,
                iconTint = SpotifyError,
                label = "Log out of Spotify",
                onClick = { onDismiss(); onLogout() }
            )
        }
    }
}

@Composable
fun TrackOptionsBottomSheet(
    track: Track,
    isLiked: Boolean,
    isDownloaded: Boolean,
    downloadProgress: Float?,
    onDismiss: () -> Unit,
    onToggleLike: () -> Unit,
    onPlayNext: () -> Unit,
    onAddToQueue: () -> Unit,
    onAddToPlaylist: () -> Unit,
    onStartRadio: () -> Unit,
    onToggleDownload: () -> Unit,
    onGoToArtist: (() -> Unit)? = null,
    onGoToAlbum: (() -> Unit)? = null,
    onRemoveFromPlaylist: (() -> Unit)? = null,
    onShare: () -> Unit
) {
    val accent = LocalKacpifyAccent.current
    LiquidGlassBottomSheet(onDismiss = onDismiss) {
        Column(modifier = Modifier.padding(bottom = 16.dp)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                KacpifyArtwork(
                    url = track.cardThumbnailUrl,
                    fallbackUrl = track.thumbnailUrl,
                    contentDescription = track.title,
                    modifier = Modifier.size(52.dp),
                    shape = RoundedCornerShape(10.dp)
                )
                Spacer(Modifier.width(14.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = track.title,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = SpotifyTextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = track.artist,
                        style = MaterialTheme.typography.bodyMedium,
                        color = SpotifyTextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            HorizontalDivider(color = Color.White.copy(alpha = 0.10f), modifier = Modifier.padding(vertical = 6.dp))

            LazyColumn(modifier = Modifier.fillMaxWidth().weight(1f, fill = false)) {
                item {
                    SheetActionItem(
                        icon = if (isLiked) Icons.Rounded.CheckCircle else Icons.Outlined.AddCircleOutline,
                        iconTint = if (isLiked) accent else SpotifyTextSecondary,
                        label = if (isLiked) "Remove from Liked Songs" else "Add to Liked Songs",
                        onClick = { onToggleLike(); onDismiss() }
                    )
                }
                item {
                    SheetActionItem(
                        icon = Icons.AutoMirrored.Rounded.PlaylistAdd,
                        label = "Add to playlist",
                        onClick = { onDismiss(); onAddToPlaylist() }
                    )
                }
                item {
                    SheetActionItem(
                        icon = Icons.AutoMirrored.Rounded.PlaylistPlay,
                        label = "Play next",
                        onClick = { onPlayNext(); onDismiss() }
                    )
                }
                item {
                    SheetActionItem(
                        icon = Icons.AutoMirrored.Rounded.QueueMusic,
                        label = "Add to queue",
                        onClick = { onAddToQueue(); onDismiss() }
                    )
                }
                item {
                    SheetActionItem(
                        icon = Icons.Rounded.Radio,
                        label = "Go to song radio",
                        onClick = { onStartRadio(); onDismiss() }
                    )
                }
                item {
                    SheetActionItem(
                        icon = if (isDownloaded) Icons.Rounded.DownloadDone else Icons.Rounded.Download,
                        iconTint = if (isDownloaded) accent else SpotifyTextSecondary,
                        label = when {
                            downloadProgress != null -> "Downloading (${(downloadProgress * 100).toInt()}%)"
                            isDownloaded -> "Remove download"
                            else -> "Download"
                        },
                        onClick = { onToggleDownload(); onDismiss() }
                    )
                }
                if (onGoToArtist != null && !track.artistId.isNullOrBlank()) {
                    item {
                        SheetActionItem(
                            icon = Icons.Rounded.Person,
                            label = "View artist",
                            onClick = { onDismiss(); onGoToArtist() }
                        )
                    }
                }
                if (onGoToAlbum != null && !track.albumId.isNullOrBlank()) {
                    item {
                        SheetActionItem(
                            icon = Icons.Rounded.Album,
                            label = "View album",
                            onClick = { onDismiss(); onGoToAlbum() }
                        )
                    }
                }
                if (onRemoveFromPlaylist != null) {
                    item {
                        SheetActionItem(
                            icon = Icons.Rounded.DeleteOutline,
                            iconTint = SpotifyError,
                            label = "Remove from this playlist",
                            onClick = { onRemoveFromPlaylist(); onDismiss() }
                        )
                    }
                }
                item {
                    SheetActionItem(
                        icon = Icons.Rounded.Share,
                        label = "Share",
                        onClick = { onShare(); onDismiss() }
                    )
                }
            }
        }
    }
}

@Composable
private fun SheetActionItem(
    icon: ImageVector,
    label: String,
    iconTint: Color = SpotifyTextSecondary,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 10.dp, vertical = 2.dp)
            .clip(RoundedCornerShape(16.dp))
            .spotifyBounceClick(scaleDown = 0.965f, enable3DTilt = false, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(34.dp)
                .clip(CircleShape)
                .background(Color.White.copy(alpha = 0.08f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = iconTint,
                modifier = Modifier.size(19.dp)
            )
        }
        Spacer(Modifier.width(14.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.bodyLarge,
            fontWeight = FontWeight.Medium,
            color = SpotifyTextPrimary
        )
    }
}

@Composable
fun AddToPlaylistBottomSheet(
    playlists: List<PlaylistSummary> = emptyList(),
    spotifyPlaylists: List<SavedCollectionEntity> = emptyList(),
    onDismiss: () -> Unit,
    onSelectPlaylist: (Long) -> Unit = {},
    onSelectSpotifyPlaylist: (SavedCollectionEntity) -> Unit = {},
    onCreatePlaylist: (String) -> Unit
) {
    val accent = LocalKacpifyAccent.current
    var showCreateDialog by remember { mutableStateOf(false) }
    var filterQuery by remember { mutableStateOf("") }

    val filteredSpotify = remember(spotifyPlaylists, filterQuery) {
        if (filterQuery.isBlank()) spotifyPlaylists
        else spotifyPlaylists.filter { it.title.contains(filterQuery.trim(), ignoreCase = true) }
    }

    LiquidGlassBottomSheet(onDismiss = onDismiss) {
        Column(modifier = Modifier.padding(bottom = 18.dp)) {
            Text(
                text = "Add to Spotify playlist",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.ExtraBold,
                color = SpotifyTextPrimary,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp)
            )
            SheetActionItem(
                icon = Icons.Rounded.Add,
                iconTint = accent,
                label = "New Spotify playlist",
                onClick = { showCreateDialog = true }
            )
            if (spotifyPlaylists.size > 5) {
                OutlinedTextField(
                    value = filterQuery,
                    onValueChange = { filterQuery = it },
                    singleLine = true,
                    placeholder = { Text("Filter playlists...", color = SpotifyTextMuted, fontSize = 13.sp) },
                    shape = RoundedCornerShape(14.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = accent,
                        unfocusedBorderColor = Color.White.copy(alpha = 0.18f),
                        focusedTextColor = SpotifyTextPrimary,
                        unfocusedTextColor = SpotifyTextPrimary,
                        cursorColor = accent
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 18.dp, vertical = 6.dp)
                )
            }
            HorizontalDivider(color = Color.White.copy(alpha = 0.10f), modifier = Modifier.padding(vertical = 6.dp))
            if (filteredSpotify.isEmpty() && playlists.isEmpty()) {
                Text(
                    text = if (filterQuery.isNotBlank()) "No playlists matching \"$filterQuery\"."
                    else "No Spotify playlists yet — tap 'New Spotify playlist' above.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = SpotifyTextSecondary,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 16.dp)
                )
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 420.dp)
                        .weight(1f, fill = false)
                ) {
                    items(filteredSpotify, key = { "sp_${it.id}" }) { pl ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 10.dp, vertical = 2.dp)
                                .clip(RoundedCornerShape(16.dp))
                                .spotifyBounceClick(scaleDown = 0.965f, enable3DTilt = false) {
                                    onSelectSpotifyPlaylist(pl)
                                    onDismiss()
                                }
                                .padding(horizontal = 12.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            val upgraded = remember(pl.thumbnailUrl) { upgradeThumbnailUrl(pl.thumbnailUrl, 180) }
                            KacpifyArtwork(
                                url = upgraded,
                                fallbackUrl = pl.thumbnailUrl,
                                contentDescription = pl.title,
                                modifier = Modifier.size(48.dp),
                                shape = RoundedCornerShape(10.dp),
                                decodeSizePx = 144
                            )
                            Spacer(Modifier.width(14.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = pl.title,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = SpotifyTextPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = pl.subtitle.ifBlank { "Spotify Playlist" },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = SpotifyTextSecondary,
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

    if (showCreateDialog) {
        CreatePlaylistDialog(
            onDismiss = { showCreateDialog = false },
            onCreate = { name ->
                showCreateDialog = false
                onCreatePlaylist(name)
                onDismiss()
            }
        )
    }
}

@Composable
fun CreatePlaylistDialog(
    onDismiss: () -> Unit,
    onCreate: (String) -> Unit
) {
    val accent = LocalKacpifyAccent.current
    var name by remember { mutableStateOf("") }
    LiquidGlassDialog(onDismiss = onDismiss) {
        Text(
            text = "New Spotify playlist",
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
            color = SpotifyTextPrimary
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = "Creates directly on your Spotify account and syncs everywhere.",
            style = MaterialTheme.typography.bodySmall,
            color = SpotifyTextSecondary
        )
        Spacer(Modifier.height(14.dp))
        OutlinedTextField(
            value = name,
            onValueChange = { name = it },
            singleLine = true,
            placeholder = { Text("My playlist #1", color = SpotifyTextMuted) },
            shape = RoundedCornerShape(16.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = accent,
                unfocusedBorderColor = Color.White.copy(alpha = 0.24f),
                focusedTextColor = SpotifyTextPrimary,
                unfocusedTextColor = SpotifyTextPrimary,
                cursorColor = accent
            ),
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(16.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End
        ) {
            TextButton(onClick = onDismiss) {
                Text("Cancel", color = SpotifyTextSecondary)
            }
            Spacer(Modifier.width(6.dp))
            TextButton(
                onClick = { if (name.isNotBlank()) onCreate(name.trim()) },
                enabled = name.isNotBlank()
            ) {
                Text("Create", color = accent, fontWeight = FontWeight.ExtraBold)
            }
        }
    }
}

@Composable
fun EditPlaylistDialog(
    currentName: String,
    currentDescription: String = "",
    onDismiss: () -> Unit,
    onSave: (String, String) -> Unit
) {
    val accent = LocalKacpifyAccent.current
    var name by remember(currentName) { mutableStateOf(currentName) }
    var description by remember(currentDescription) { mutableStateOf(currentDescription) }
    LiquidGlassDialog(onDismiss = onDismiss) {
        Text(
            text = "Edit Spotify playlist",
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
            color = SpotifyTextPrimary
        )
        Spacer(Modifier.height(14.dp))
        OutlinedTextField(
            value = name,
            onValueChange = { name = it },
            singleLine = true,
            label = { Text("Name", color = SpotifyTextSecondary) },
            shape = RoundedCornerShape(16.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = accent,
                unfocusedBorderColor = Color.White.copy(alpha = 0.24f),
                focusedTextColor = SpotifyTextPrimary,
                unfocusedTextColor = SpotifyTextPrimary,
                cursorColor = accent
            ),
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(10.dp))
        OutlinedTextField(
            value = description,
            onValueChange = { description = it },
            maxLines = 3,
            label = { Text("Description (optional)", color = SpotifyTextSecondary) },
            shape = RoundedCornerShape(16.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = accent,
                unfocusedBorderColor = Color.White.copy(alpha = 0.24f),
                focusedTextColor = SpotifyTextPrimary,
                unfocusedTextColor = SpotifyTextPrimary,
                cursorColor = accent
            ),
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(16.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End
        ) {
            TextButton(onClick = onDismiss) {
                Text("Cancel", color = SpotifyTextSecondary)
            }
            Spacer(Modifier.width(6.dp))
            TextButton(
                onClick = { if (name.isNotBlank()) onSave(name.trim(), description.trim()) },
                enabled = name.isNotBlank()
            ) {
                Text("Save", color = accent, fontWeight = FontWeight.ExtraBold)
            }
        }
    }
}

@Composable
fun RenamePlaylistDialog(
    currentName: String,
    onDismiss: () -> Unit,
    onRename: (String) -> Unit
) {
    EditPlaylistDialog(
        currentName = currentName,
        onDismiss = onDismiss,
        onSave = { newName, _ -> onRename(newName) }
    )
}
