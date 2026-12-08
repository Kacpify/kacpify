package com.kacpify.app.ui.screens

import android.graphics.drawable.BitmapDrawable
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.outlined.AddCircleOutline
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.ColorUtils
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.palette.graphics.Palette
import coil.Coil
import coil.request.ImageRequest
import coil.request.SuccessResult
import com.kacpify.app.data.model.CollectionDetail
import com.kacpify.app.data.model.Track
import com.kacpify.app.data.repository.MusicRepository
import com.kacpify.app.ui.components.EmptyOrErrorState
import com.kacpify.app.ui.components.KacpifyArtwork
import com.kacpify.app.ui.components.PlayPauseMorphIcon
import com.kacpify.app.ui.components.PlaylistMosaicArt
import com.kacpify.app.ui.components.RenamePlaylistDialog
import com.kacpify.app.ui.components.TrackListShimmer
import com.kacpify.app.ui.components.TrackRow
import com.kacpify.app.ui.components.spotifyBounceClick
import com.kacpify.app.ui.glass.LiquidGlassDialog
import com.kacpify.app.ui.glass.appleGlassSurface
import com.kacpify.app.ui.theme.DownloadsGradientEnd
import com.kacpify.app.ui.theme.DownloadsGradientStart
import com.kacpify.app.ui.theme.LikedGradientEnd
import com.kacpify.app.ui.theme.LikedGradientStart
import com.kacpify.app.ui.theme.LocalGlassEnabled
import com.kacpify.app.ui.theme.LocalKacpifyAccent
import com.kacpify.app.ui.theme.LocalKacpifyBackground
import com.kacpify.app.ui.theme.SpotifyError
import com.kacpify.app.ui.theme.SpotifyPureBlack
import com.kacpify.app.ui.theme.SpotifyTextPrimary
import com.kacpify.app.ui.theme.SpotifyTextSecondary
import com.kacpify.app.ui.theme.rememberKacpifyGlassStyle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

sealed interface CollectionMode {
    data class Remote(val browseId: String) : CollectionMode
    data class LocalPlaylist(val playlistId: Long) : CollectionMode
    data object LikedSongs : CollectionMode
    data object Downloads : CollectionMode
}

@Composable
fun CollectionDetailScreen(
    mode: CollectionMode,
    repository: MusicRepository,
    currentPlayingTrackId: String?,
    isCurrentlyPlaying: Boolean,
    likedTrackIds: Set<String>,
    downloadedTrackIds: Set<String>,
    activeDownloads: Map<String, Float>,
    bottomContentPadding: Dp,
    refreshTick: Int = 0,
    onBack: () -> Unit,
    onPlayTracks: (List<Track>, Int, String, Boolean) -> Unit,
    onTogglePlayPause: () -> Unit,
    onDownloadAll: (List<Track>) -> Unit,
    onSyncLikedSongs: () -> Unit = {},
    onShowToast: (String) -> Unit = {},
    onArtistClick: (String) -> Unit,
    onTrackMoreClick: (Track, Long?, String?) -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val accent = LocalKacpifyAccent.current
    val bgColor = LocalKacpifyBackground.current
    val glassOn = LocalGlassEnabled.current
    val listState = rememberLazyListState()

    var remoteDetail by remember { mutableStateOf<CollectionDetail?>(null) }
    var isLoading by remember { mutableStateOf(mode is CollectionMode.Remote) }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    var showDeleteConfirm by remember { mutableStateOf(false) }
    var showRenameDialog by remember { mutableStateOf(false) }

    val likedTracks by repository.observeLikedTracks().collectAsState(initial = emptyList())
    val downloadedTracks by repository.observeDownloadedTracks().collectAsState(initial = emptyList())
    val localPlaylistMeta by remember(mode) {
        if (mode is CollectionMode.LocalPlaylist) repository.observeLocalPlaylist(mode.playlistId)
        else kotlinx.coroutines.flow.flowOf(null)
    }.collectAsState(initial = null)
    val localPlaylistTracks by remember(mode) {
        if (mode is CollectionMode.LocalPlaylist) repository.observeLocalPlaylistTracks(mode.playlistId)
        else kotlinx.coroutines.flow.flowOf(emptyList())
    }.collectAsState(initial = emptyList())

    val remoteId = (mode as? CollectionMode.Remote)?.browseId
    val remoteSpotifyPlaylistId = remoteId?.takeIf { it.startsWith("sp_pl:") }
    val isRemoteSaved by remember(remoteId) {
        if (remoteId != null) repository.observeIsCollectionSaved(remoteId)
        else kotlinx.coroutines.flow.flowOf(false)
    }.collectAsState(initial = false)

    fun loadRemote(silent: Boolean = false) {
        val id = remoteId ?: return
        scope.launch {
            if (!silent) {
                isLoading = true
                errorMsg = null
            }
            try {
                remoteDetail = repository.fetchCollectionDetail(id)
                errorMsg = null
            } catch (e: Exception) {
                if (!silent) errorMsg = e.message ?: "Failed to load collection"
            } finally {
                if (!silent) isLoading = false
            }
        }
    }

    LaunchedEffect(mode) {
        when (mode) {
            is CollectionMode.Remote -> loadRemote(silent = false)
            is CollectionMode.LikedSongs -> {
                // Immediately pull latest Spotify likes/unlikes whenever opening Liked Songs!
                repository.syncSpotifyLikesFast(force = true, minIntervalMs = 0L)
            }
            else -> Unit
        }
    }

    LaunchedEffect(refreshTick) {
        if (refreshTick > 0 && mode is CollectionMode.Remote) {
            loadRemote(silent = true)
        }
    }

    DisposableEffect(lifecycleOwner, remoteSpotifyPlaylistId) {
        if (remoteSpotifyPlaylistId == null) return@DisposableEffect onDispose {}
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME && remoteDetail != null) {
                loadRemote(silent = true)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val detail: CollectionDetail? = when (mode) {
        is CollectionMode.Remote -> remoteDetail
        is CollectionMode.LikedSongs -> CollectionDetail(
            id = "liked_songs",
            title = "Liked Songs",
            subtitle = "${likedTracks.size} songs",
            tracks = likedTracks
        )
        is CollectionMode.Downloads -> CollectionDetail(
            id = "downloads",
            title = "Downloaded",
            subtitle = "${downloadedTracks.size} offline songs",
            tracks = downloadedTracks
        )
        is CollectionMode.LocalPlaylist -> localPlaylistMeta?.let { pl ->
            CollectionDetail(
                id = "local_${pl.id}",
                title = pl.name,
                subtitle = "${localPlaylistTracks.size} songs",
                description = pl.description.takeIf { it.isNotBlank() },
                isLocalPlaylist = true,
                localPlaylistId = pl.id,
                tracks = localPlaylistTracks
            )
        }
    }

    var rawTopColor by remember(mode) {
        mutableStateOf(
            when (mode) {
                is CollectionMode.LikedSongs -> LikedGradientStart.copy(alpha = 0.78f)
                is CollectionMode.Downloads -> DownloadsGradientStart.copy(alpha = 0.85f)
                else -> Color(0xFF2B3732)
            }
        )
    }
    val dynamicTopColor by animateColorAsState(rawTopColor, tween(650), label = "colTop")

    val artUrlForPalette = detail?.highResThumbnailUrl.orEmpty()
        .ifBlank { detail?.tracks?.firstOrNull()?.highResThumbnailUrl.orEmpty() }

    LaunchedEffect(artUrlForPalette) {
        if (mode is CollectionMode.LikedSongs || mode is CollectionMode.Downloads || artUrlForPalette.isBlank()) return@LaunchedEffect
        val colorInt = withContext(Dispatchers.IO) {
            try {
                val req = ImageRequest.Builder(context)
                    .data(artUrlForPalette)
                    .allowHardware(false)
                    .size(150)
                    .build()
                val res = Coil.imageLoader(context).execute(req)
                val bmp = ((res as? SuccessResult)?.drawable as? BitmapDrawable)?.bitmap
                if (bmp != null) {
                    val p = Palette.from(bmp).generate()
                    val base = p.getVibrantColor(p.getMutedColor(p.getDominantColor(0xFF2B3732.toInt())))
                    ColorUtils.blendARGB(base, 0xFF121212.toInt(), 0.24f)
                } else null
            } catch (_: Exception) {
                null
            }
        }
        if (colorInt != null) rawTopColor = Color(colorInt)
    }

    val localPlId = (mode as? CollectionMode.LocalPlaylist)?.playlistId
    val tracks = detail?.tracks.orEmpty()
    val isThisCollectionPlaying = tracks.any { it.id == currentPlayingTrackId } && isCurrentlyPlaying

    // Scroll-reactive trigger for Floating Liquid Glass Top Bar
    val showStickyTopBar by remember {
        derivedStateOf {
            listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 340
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .then(if (glassOn) Modifier else Modifier.background(bgColor))
    ) {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = bottomContentPadding + 28.dp)
        ) {
            item(key = "hero") {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(
                            Brush.verticalGradient(
                                colorStops = arrayOf(
                                    0.0f to dynamicTopColor.copy(alpha = if (glassOn) 0.72f else 1f),
                                    0.78f to if (glassOn) Color.Transparent else bgColor,
                                    1.0f to if (glassOn) Color.Transparent else bgColor
                                )
                            )
                        )
                        .statusBarsPadding()
                        .padding(horizontal = 16.dp, vertical = 8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(40.dp)
                                .then(if (glassOn) Modifier.appleGlassSurface(cornerRadius = 20.dp) else Modifier.clip(CircleShape).background(Color.Black.copy(alpha = 0.35f)))
                                .spotifyBounceClick(scaleDown = 0.90f, onClick = onBack),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                                contentDescription = "Back",
                                tint = SpotifyTextPrimary
                            )
                        }
                        Spacer(Modifier.weight(1f))
                        if (mode is CollectionMode.LikedSongs) {
                            Row(
                                modifier = Modifier
                                    .then(if (glassOn) Modifier.appleGlassSurface(cornerRadius = 20.dp) else Modifier.clip(RoundedCornerShape(50)).background(Color.White.copy(alpha = 0.14f)))
                                    .spotifyBounceClick(scaleDown = 0.94f, onClick = onSyncLikedSongs)
                                    .padding(horizontal = 13.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Rounded.Sync, contentDescription = "Sync", tint = accent, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(5.dp))
                                Text("Sync Spotify", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Color.White)
                            }
                        }
                        if (remoteSpotifyPlaylistId != null && detail != null) {
                            Box(
                                modifier = Modifier
                                    .size(40.dp)
                                    .appleGlassSurface(cornerRadius = 20.dp, enabled = glassOn)
                                    .spotifyBounceClick(scaleDown = 0.90f) { showRenameDialog = true },
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Edit,
                                    contentDescription = "Rename playlist",
                                    tint = SpotifyTextPrimary,
                                    modifier = Modifier.size(19.dp)
                                )
                            }
                        }
                        if (mode is CollectionMode.LocalPlaylist) {
                            Box(
                                modifier = Modifier
                                    .size(40.dp)
                                    .appleGlassSurface(cornerRadius = 20.dp, enabled = glassOn)
                                    .spotifyBounceClick(scaleDown = 0.90f) { showRenameDialog = true },
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Edit,
                                    contentDescription = "Rename playlist",
                                    tint = SpotifyTextPrimary,
                                    modifier = Modifier.size(19.dp)
                                )
                            }
                            Spacer(Modifier.width(8.dp))
                            Box(
                                modifier = Modifier
                                    .size(40.dp)
                                    .appleGlassSurface(cornerRadius = 20.dp, enabled = glassOn)
                                    .spotifyBounceClick(scaleDown = 0.90f) { showDeleteConfirm = true },
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Delete,
                                    contentDescription = "Delete playlist",
                                    tint = SpotifyTextSecondary
                                )
                            }
                        }
                    }

                    Spacer(Modifier.height(10.dp))

                    // Parallax Scaling Hero Artwork
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .graphicsLayer {
                                val scrollPx = if (listState.firstVisibleItemIndex == 0) {
                                    listState.firstVisibleItemScrollOffset.toFloat()
                                } else 500f
                                val frac = (scrollPx / 520f).coerceIn(0f, 1f)
                                val sc = 1f - 0.18f * frac
                                scaleX = sc
                                scaleY = sc
                                translationY = scrollPx * 0.24f
                                alpha = 1f - 0.55f * frac
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        val artShape = RoundedCornerShape(18.dp)
                        when (mode) {
                            is CollectionMode.LikedSongs -> {
                                Box(
                                    modifier = Modifier
                                        .size(220.dp)
                                        .shadow(26.dp, artShape, ambientColor = LikedGradientStart, spotColor = LikedGradientStart)
                                        .clip(artShape)
                                        .background(Brush.linearGradient(listOf(LikedGradientStart, LikedGradientEnd))),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(Icons.Rounded.Favorite, contentDescription = null, tint = Color.White, modifier = Modifier.size(86.dp))
                                }
                            }
                            is CollectionMode.Downloads -> {
                                Box(
                                    modifier = Modifier
                                        .size(220.dp)
                                        .shadow(26.dp, artShape, ambientColor = DownloadsGradientStart, spotColor = DownloadsGradientStart)
                                        .clip(artShape)
                                        .background(Brush.linearGradient(listOf(DownloadsGradientStart, DownloadsGradientEnd))),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(Icons.Rounded.DownloadDone, contentDescription = null, tint = Color.White, modifier = Modifier.size(86.dp))
                                }
                            }
                            is CollectionMode.LocalPlaylist -> {
                                PlaylistMosaicArt(
                                    urls = localPlaylistTracks.map { it.thumbnailUrl }.filter { it.isNotBlank() }.take(4),
                                    shape = artShape,
                                    modifier = Modifier
                                        .size(220.dp)
                                        .shadow(26.dp, artShape, ambientColor = dynamicTopColor, spotColor = dynamicTopColor)
                                )
                            }
                            is CollectionMode.Remote -> {
                                KacpifyArtwork(
                                    url = detail?.highResThumbnailUrl.orEmpty(),
                                    fallbackUrl = detail?.thumbnailUrl,
                                    contentDescription = detail?.title,
                                    shape = artShape,
                                    modifier = Modifier
                                        .size(220.dp)
                                        .shadow(26.dp, artShape, ambientColor = dynamicTopColor, spotColor = dynamicTopColor)
                                )
                            }
                        }
                    }

                    Spacer(Modifier.height(20.dp))

                    Text(
                        text = detail?.title ?: if (isLoading) "Loading..." else "Collection",
                        fontSize = 26.sp,
                        fontWeight = FontWeight.Black,
                        color = SpotifyTextPrimary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )

                    detail?.description?.takeIf { it.isNotBlank() }?.let { description ->
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = description,
                            style = MaterialTheme.typography.bodySmall,
                            color = SpotifyTextSecondary,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    detail?.artistName?.takeIf { it.isNotBlank() }?.let { artistName ->
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = artistName,
                            fontSize = 14.5.sp,
                            fontWeight = FontWeight.Bold,
                            color = SpotifyTextPrimary,
                            modifier = Modifier.clickable(enabled = !detail.artistId.isNullOrBlank()) {
                                detail.artistId?.let(onArtistClick)
                            }
                        )
                    }

                    detail?.subtitle?.takeIf { it.isNotBlank() }?.let { subtitle ->
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = subtitle,
                            fontSize = 12.5.sp,
                            color = SpotifyTextSecondary
                        )
                    }

                    Spacer(Modifier.height(14.dp))

                    // Liquid Glass Action Strip
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (mode is CollectionMode.Remote && detail != null) {
                            Box(
                                modifier = Modifier
                                    .size(44.dp)
                                    .appleGlassSurface(cornerRadius = 22.dp, enabled = glassOn)
                                    .spotifyBounceClick(scaleDown = 0.90f) {
                                        scope.launch {
                                            val outcome = repository.toggleSaveCollection(
                                                id = detail.id,
                                                title = detail.title,
                                                subtitle = detail.subtitle,
                                                thumbnailUrl = detail.thumbnailUrl,
                                                type = if (detail.isAlbum) "ALBUM" else "PLAYLIST",
                                                currentlySaved = isRemoteSaved
                                            )
                                            onShowToast(
                                                when {
                                                    outcome.isSaved && outcome.syncedWithSpotify ->
                                                        "Saved \"${detail.title}\" to Kacpify & Spotify"
                                                    !outcome.isSaved && outcome.syncedWithSpotify ->
                                                        "Removed \"${detail.title}\" from Kacpify & Spotify"
                                                    outcome.isSaved ->
                                                        "Saved \"${detail.title}\" to Library"
                                                    else ->
                                                        "Removed \"${detail.title}\" from Library"
                                                }
                                            )
                                        }
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = if (isRemoteSaved) Icons.Rounded.CheckCircle else Icons.Outlined.AddCircleOutline,
                                    contentDescription = "Save to Library",
                                    tint = if (isRemoteSaved) accent else SpotifyTextPrimary,
                                    modifier = Modifier.size(23.dp)
                                )
                            }
                        }

                        if (mode !is CollectionMode.Downloads && tracks.isNotEmpty()) {
                            Box(
                                modifier = Modifier
                                    .size(44.dp)
                                    .appleGlassSurface(cornerRadius = 22.dp, enabled = glassOn)
                                    .spotifyBounceClick(scaleDown = 0.90f) { onDownloadAll(tracks) },
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Download,
                                    contentDescription = "Download all",
                                    tint = SpotifyTextPrimary,
                                    modifier = Modifier.size(21.dp)
                                )
                            }
                        }

                        Spacer(Modifier.weight(1f))

                        if (tracks.isNotEmpty()) {
                            Box(
                                modifier = Modifier
                                    .size(44.dp)
                                    .appleGlassSurface(cornerRadius = 22.dp, enabled = glassOn)
                                    .spotifyBounceClick(scaleDown = 0.90f) {
                                        onPlayTracks(tracks, 0, detail?.title ?: "Playlist", true)
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Shuffle,
                                    contentDescription = "Shuffle",
                                    tint = accent,
                                    modifier = Modifier.size(22.dp)
                                )
                            }

                            Box(
                                modifier = Modifier
                                    .size(54.dp)
                                    .shadow(14.dp, CircleShape, ambientColor = accent, spotColor = accent)
                                    .clip(CircleShape)
                                    .background(accent)
                                    .spotifyBounceClick(scaleDown = 0.90f) {
                                        if (isThisCollectionPlaying) {
                                            onTogglePlayPause()
                                        } else {
                                            onPlayTracks(tracks, 0, detail?.title ?: "Playlist", false)
                                        }
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                PlayPauseMorphIcon(
                                    isPlaying = isThisCollectionPlaying,
                                    tint = SpotifyPureBlack,
                                    size = 32.dp
                                )
                            }
                        }
                    }
                }
            }

            when {
                isLoading -> item { TrackListShimmer(count = 8) }
                errorMsg != null -> {
                    item {
                        EmptyOrErrorState(
                            title = "Couldn't load tracks",
                            subtitle = errorMsg ?: "Check your connection",
                            actionLabel = "Retry",
                            onAction = { loadRemote() }
                        )
                    }
                }
                detail == null || detail.tracks.isEmpty() -> {
                    item {
                        EmptyOrErrorState(
                            title = "No songs here yet",
                            subtitle = when (mode) {
                                is CollectionMode.LikedSongs -> "Tap the + button on any song to save it here."
                                is CollectionMode.Downloads -> "Download songs from any playlist or track menu to listen offline."
                                is CollectionMode.LocalPlaylist -> "Use 'Add to playlist' on any song to build this playlist."
                                else -> "No playable tracks found in this collection."
                            },
                            icon = Icons.Rounded.MusicNote
                        )
                    }
                }
                else -> {
                    itemsIndexed(detail.tracks, key = { idx, t -> "${t.id}_$idx" }) { index, track ->
                        TrackRow(
                            track = track,
                            isPlaying = track.id == currentPlayingTrackId,
                            isLiked = track.id in likedTrackIds,
                            isDownloaded = track.id in downloadedTrackIds,
                            downloadProgress = activeDownloads[track.id],
                            trackNumber = if (detail.isAlbum) index + 1 else null,
                            onClick = { onPlayTracks(detail.tracks, index, detail.title, false) },
                            onMoreClick = { onTrackMoreClick(track, localPlId, remoteSpotifyPlaylistId) }
                        )
                    }
                }
            }
        }

        // Scroll-Reactive Floating Liquid Glass Sticky Top Pill Bar!
        AnimatedVisibility(
            visible = showStickyTopBar,
            enter = fadeIn(tween(200)) + slideInVertically(spring(dampingRatio = 0.72f, stiffness = Spring.StiffnessMedium)) { -it },
            exit = fadeOut(tween(160)) + slideOutVertically(tween(180)) { -it },
            modifier = Modifier
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .padding(horizontal = 14.dp, vertical = 8.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .then(
                        if (glassOn) Modifier
                            .clip(RoundedCornerShape(26.dp))
                            .background(Color(0xD9121318))
                            .appleGlassSurface(cornerRadius = 26.dp, tint = dynamicTopColor.copy(alpha = 0.18f), fillAlpha = 0.08f, borderAlpha = 0.28f)
                        else Modifier.clip(RoundedCornerShape(28.dp)).background(Color(0xE6181818))
                    )
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .spotifyBounceClick(scaleDown = 0.88f, onClick = onBack),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back", tint = Color.White, modifier = Modifier.size(20.dp))
                }
                Spacer(Modifier.width(8.dp))
                Text(
                    text = detail?.title.orEmpty(),
                    fontSize = 15.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = SpotifyTextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                if (tracks.isNotEmpty()) {
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .background(accent)
                            .spotifyBounceClick(scaleDown = 0.86f) {
                                if (isThisCollectionPlaying) onTogglePlayPause()
                                else onPlayTracks(tracks, 0, detail?.title ?: "Playlist", false)
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        PlayPauseMorphIcon(isPlaying = isThisCollectionPlaying, tint = SpotifyPureBlack, size = 22.dp)
                    }
                }
            }
        }

        if (showRenameDialog && detail != null) {
            RenamePlaylistDialog(
                currentName = detail.title,
                onDismiss = { showRenameDialog = false },
                onRename = { newName ->
                    showRenameDialog = false
                    scope.launch {
                        when {
                            mode is CollectionMode.LocalPlaylist -> {
                                repository.renamePlaylist(mode.playlistId, newName)
                                onShowToast("Renamed playlist to \"$newName\"")
                            }
                            remoteSpotifyPlaylistId != null -> {
                                val ok = repository.renameSpotifyPlaylist(remoteSpotifyPlaylistId, newName)
                                if (ok) {
                                    remoteDetail = remoteDetail?.copy(title = newName)
                                    onShowToast("Renamed \"$newName\" on Kacpify & Spotify")
                                } else {
                                    onShowToast("Couldn't rename playlist (only your own Spotify playlists can be edited)")
                                }
                            }
                        }
                    }
                }
            )
        }

        if (showDeleteConfirm && mode is CollectionMode.LocalPlaylist) {
            LiquidGlassDialog(onDismiss = { showDeleteConfirm = false }) {
                Text("Delete playlist?", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.ExtraBold, color = SpotifyTextPrimary)
                Spacer(Modifier.height(8.dp))
                Text(
                    "\"${detail?.title.orEmpty()}\" will be removed from Your Library.",
                    color = SpotifyTextSecondary
                )
                Spacer(Modifier.height(16.dp))
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = { showDeleteConfirm = false }) {
                        Text("Cancel", color = SpotifyTextSecondary)
                    }
                    Spacer(Modifier.width(6.dp))
                    TextButton(
                        onClick = {
                            showDeleteConfirm = false
                            scope.launch {
                                repository.deletePlaylist(mode.playlistId)
                                onBack()
                            }
                        }
                    ) {
                        Text("Delete", color = SpotifyError, fontWeight = FontWeight.ExtraBold)
                    }
                }
            }
        }
    }
}
