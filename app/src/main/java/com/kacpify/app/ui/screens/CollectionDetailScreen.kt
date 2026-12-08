package com.kacpify.app.ui.screens

import android.content.Intent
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material.icons.outlined.AddCircleOutline
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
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
import androidx.compose.ui.graphics.vector.ImageVector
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
import com.kacpify.app.ui.components.EditPlaylistDialog
import com.kacpify.app.ui.components.EmptyOrErrorState
import com.kacpify.app.ui.components.KacpifyArtwork
import com.kacpify.app.ui.components.PlayPauseMorphIcon
import com.kacpify.app.ui.components.PlaylistMosaicArt
import com.kacpify.app.ui.components.TrackListShimmer
import com.kacpify.app.ui.components.TrackRow
import com.kacpify.app.ui.components.spotifyBounceClick
import com.kacpify.app.ui.glass.LiquidGlassBottomSheet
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

private enum class CollectionTrackSort(val label: String) {
    DEFAULT("Default"),
    TITLE_AZ("Title A–Z"),
    ARTIST_AZ("Artist A–Z"),
    SHORTEST("Shortest"),
    LONGEST("Longest")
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
    onPlayNextAll: (List<Track>) -> Unit = {},
    onTogglePlayPause: () -> Unit,
    onDownloadAll: (List<Track>) -> Unit,
    onSyncLikedSongs: () -> Unit = {},
    onOpenRemoteCollection: (String) -> Unit = {},
    onShowToast: (String) -> Unit = {},
    onArtistClick: (String) -> Unit,
    onTrackMoreClick: (Track, Long?, String?, String?) -> Unit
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
    var showToolsSheet by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    var showSearchBar by remember { mutableStateOf(false) }
    var trackSort by remember { mutableStateOf(CollectionTrackSort.DEFAULT) }
    var reorderMode by remember { mutableStateOf(false) }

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
    val visibleTracks = remember(tracks, searchQuery, trackSort) {
        val filtered = if (searchQuery.isBlank()) {
            tracks
        } else {
            val q = searchQuery.trim()
            tracks.filter { it.title.contains(q, ignoreCase = true) || it.artist.contains(q, ignoreCase = true) }
        }
        when (trackSort) {
            CollectionTrackSort.DEFAULT -> filtered
            CollectionTrackSort.TITLE_AZ -> filtered.sortedBy { it.title.lowercase() }
            CollectionTrackSort.ARTIST_AZ -> filtered.sortedBy { it.artist.lowercase() }
            CollectionTrackSort.SHORTEST -> filtered.sortedBy { if (it.durationMs > 0L) it.durationMs else Long.MAX_VALUE }
            CollectionTrackSort.LONGEST -> filtered.sortedByDescending { it.durationMs }
        }
    }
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
                        if (tracks.isNotEmpty()) {
                            Box(
                                modifier = Modifier
                                    .size(40.dp)
                                    .appleGlassSurface(cornerRadius = 20.dp, enabled = glassOn)
                                    .spotifyBounceClick(scaleDown = 0.90f) { showSearchBar = !showSearchBar },
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Search,
                                    contentDescription = "Filter songs",
                                    tint = if (showSearchBar || searchQuery.isNotBlank()) accent else SpotifyTextPrimary,
                                    modifier = Modifier.size(19.dp)
                                )
                            }
                            Spacer(Modifier.width(6.dp))
                        }
                        if (detail != null && (remoteSpotifyPlaylistId != null || tracks.isNotEmpty())) {
                            Box(
                                modifier = Modifier
                                    .size(40.dp)
                                    .appleGlassSurface(cornerRadius = 20.dp, enabled = glassOn)
                                    .spotifyBounceClick(scaleDown = 0.90f) { showToolsSheet = true },
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.MoreVert,
                                    contentDescription = "Playlist tools",
                                    tint = SpotifyTextPrimary,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                        if (mode is CollectionMode.LocalPlaylist) {
                            Spacer(Modifier.width(6.dp))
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

                    // Legacy v1 local playlist one-tap Move to Spotify banner
                    if (mode is CollectionMode.LocalPlaylist) {
                        Spacer(Modifier.height(14.dp))
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .background(accent.copy(alpha = 0.16f))
                                .spotifyBounceClick(scaleDown = 0.97f) {
                                    scope.launch {
                                        onShowToast("Moving playlist to your Spotify account...")
                                        val spPlId = repository.migrateLegacyLocalPlaylistToSpotify(mode.playlistId)
                                        if (spPlId != null) {
                                            onShowToast("Moved to Spotify successfully!")
                                            onBack()
                                            onOpenRemoteCollection(spPlId)
                                        } else {
                                            onShowToast("Couldn't move right now — check connection")
                                        }
                                    }
                                }
                                .padding(horizontal = 14.dp, vertical = 11.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Rounded.Sync, contentDescription = null, tint = accent, modifier = Modifier.size(20.dp))
                            Spacer(Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Move to Spotify", fontSize = 13.5.sp, fontWeight = FontWeight.ExtraBold, color = Color.White)
                                Text("Legacy v1 local playlist — tap to sync permanently to Spotify", fontSize = 11.5.sp, color = SpotifyTextSecondary)
                            }
                        }
                    }

                    // In-playlist search & sort bar
                    if (showSearchBar || searchQuery.isNotBlank() || trackSort != CollectionTrackSort.DEFAULT || reorderMode) {
                        Spacer(Modifier.height(12.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedTextField(
                                value = searchQuery,
                                onValueChange = { searchQuery = it },
                                singleLine = true,
                                placeholder = { Text("Search in playlist...", color = SpotifyTextSecondary, fontSize = 13.sp) },
                                shape = RoundedCornerShape(14.dp),
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedBorderColor = accent,
                                    unfocusedBorderColor = Color.White.copy(alpha = 0.18f),
                                    focusedTextColor = SpotifyTextPrimary,
                                    unfocusedTextColor = SpotifyTextPrimary,
                                    cursorColor = accent
                                ),
                                modifier = Modifier.weight(1f)
                            )
                            Row(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(Color.White.copy(alpha = 0.10f))
                                    .spotifyBounceClick(scaleDown = 0.94f) {
                                        val entries = CollectionTrackSort.entries
                                        trackSort = entries[(trackSort.ordinal + 1) % entries.size]
                                    }
                                    .padding(horizontal = 11.dp, vertical = 13.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Rounded.SwapVert, contentDescription = "Sort", tint = accent, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text(trackSort.label, fontSize = 11.5.sp, fontWeight = FontWeight.Bold, color = Color.White)
                            }
                        }
                    }
                    if (reorderMode && remoteSpotifyPlaylistId != null) {
                        Spacer(Modifier.height(8.dp))
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(accent.copy(alpha = 0.16f))
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text("Reorder mode • Syncs live to Spotify", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = accent)
                            Text(
                                text = "Done",
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.ExtraBold,
                                color = Color.White,
                                modifier = Modifier.clickable { reorderMode = false }
                            )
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
                    itemsIndexed(visibleTracks, key = { idx, t -> "${t.id}_$idx" }) { index, track ->
                        val itemUid = detail.trackUids[track.id]
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(modifier = Modifier.weight(1f)) {
                                TrackRow(
                                    track = track,
                                    isPlaying = track.id == currentPlayingTrackId,
                                    isLiked = track.id in likedTrackIds,
                                    isDownloaded = track.id in downloadedTrackIds,
                                    downloadProgress = activeDownloads[track.id],
                                    trackNumber = if (detail.isAlbum) index + 1 else null,
                                    onClick = { onPlayTracks(visibleTracks, index, detail.title, false) },
                                    onMoreClick = { onTrackMoreClick(track, localPlId, remoteSpotifyPlaylistId, itemUid) }
                                )
                            }
                            if (reorderMode && remoteSpotifyPlaylistId != null && itemUid != null && trackSort == CollectionTrackSort.DEFAULT && searchQuery.isBlank()) {
                                if (index > 0) {
                                    val prevUid = detail.trackUids[visibleTracks[index - 1].id]
                                    IconButton(
                                        onClick = {
                                            if (prevUid != null) {
                                                scope.launch {
                                                    val ok = repository.reorderSpotifyPlaylistTrack(
                                                        spotifyPlaylistId = remoteSpotifyPlaylistId,
                                                        itemUid = itemUid,
                                                        beforeUid = prevUid
                                                    )
                                                    if (ok) loadRemote(silent = true)
                                                    else onShowToast("Couldn't reorder track")
                                                }
                                            }
                                        },
                                        modifier = Modifier.size(34.dp)
                                    ) {
                                        Icon(Icons.Rounded.ArrowUpward, contentDescription = "Move up", tint = accent, modifier = Modifier.size(18.dp))
                                    }
                                }
                                if (index < visibleTracks.lastIndex) {
                                    val nextUid = detail.trackUids[visibleTracks[index + 1].id]
                                    IconButton(
                                        onClick = {
                                            if (nextUid != null) {
                                                scope.launch {
                                                    val ok = repository.reorderSpotifyPlaylistTrack(
                                                        spotifyPlaylistId = remoteSpotifyPlaylistId,
                                                        itemUid = itemUid,
                                                        afterUid = nextUid
                                                    )
                                                    if (ok) loadRemote(silent = true)
                                                    else onShowToast("Couldn't reorder track")
                                                }
                                            }
                                        },
                                        modifier = Modifier.size(34.dp)
                                    ) {
                                        Icon(Icons.Rounded.ArrowDownward, contentDescription = "Move down", tint = accent, modifier = Modifier.size(18.dp))
                                    }
                                }
                            }
                        }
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

        if (showToolsSheet && detail != null) {
            LiquidGlassBottomSheet(onDismiss = { showToolsSheet = false }) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 8.dp)
                ) {
                    Text(
                        text = detail.title,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Black,
                        color = SpotifyTextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp)
                    )
                    if (remoteSpotifyPlaylistId != null || mode is CollectionMode.LocalPlaylist) {
                        CollectionToolRow(Icons.Rounded.Edit, "Edit name & description", accent) {
                            showToolsSheet = false
                            showRenameDialog = true
                        }
                    }
                    if (remoteSpotifyPlaylistId != null && detail.trackUids.isNotEmpty()) {
                        CollectionToolRow(Icons.Rounded.SwapVert, if (reorderMode) "Exit track reorder mode" else "Reorder tracks on Spotify", accent) {
                            showToolsSheet = false
                            trackSort = CollectionTrackSort.DEFAULT
                            searchQuery = ""
                            reorderMode = !reorderMode
                        }
                    }
                    if (remoteSpotifyPlaylistId != null) {
                        CollectionToolRow(Icons.Rounded.CleaningServices, "Remove duplicate tracks on Spotify", accent) {
                            showToolsSheet = false
                            scope.launch {
                                onShowToast("Scanning playlist for duplicates...")
                                val removed = repository.removeDuplicateTracksFromSpotifyPlaylist(remoteSpotifyPlaylistId)
                                if (removed > 0) {
                                    loadRemote(silent = true)
                                    onShowToast("Removed $removed duplicate track(s) on Spotify")
                                } else {
                                    onShowToast("No duplicate tracks found")
                                }
                            }
                        }
                    }
                    if (tracks.isNotEmpty()) {
                        CollectionToolRow(Icons.Rounded.ContentCopy, "Duplicate as new Spotify playlist", SpotifyTextPrimary) {
                            showToolsSheet = false
                            scope.launch {
                                onShowToast("Copying \"${detail.title}\" to Spotify...")
                                val newId = repository.duplicateCollectionToSpotify(detail.title, tracks)
                                if (newId != null) {
                                    onShowToast("Created \"${detail.title} (Copy)\" on Spotify")
                                    onOpenRemoteCollection(newId)
                                } else {
                                    onShowToast("Queued playlist copy for Spotify sync")
                                }
                            }
                        }
                        CollectionToolRow(Icons.AutoMirrored.Rounded.PlaylistPlay, "Play next (all ${tracks.size} songs)", SpotifyTextPrimary) {
                            showToolsSheet = false
                            onPlayNextAll(tracks)
                            onShowToast("Added ${tracks.size} songs to Play Next")
                        }
                        CollectionToolRow(Icons.Rounded.Share, "Export tracklist as text", SpotifyTextPrimary) {
                            showToolsSheet = false
                            val body = buildString {
                                appendLine(detail.title)
                                appendLine()
                                tracks.forEachIndexed { idx, t ->
                                    appendLine("${idx + 1}. ${t.title} — ${t.artist}")
                                }
                            }
                            val intent = Intent(Intent.ACTION_SEND).apply {
                                type = "text/plain"
                                putExtra(Intent.EXTRA_TEXT, body)
                            }
                            context.startActivity(Intent.createChooser(intent, "Export tracklist"))
                        }
                    }
                    if (remoteSpotifyPlaylistId != null) {
                        CollectionToolRow(Icons.Rounded.Delete, "Delete / Unfollow on Spotify", SpotifyError) {
                            showToolsSheet = false
                            scope.launch {
                                repository.deleteOrUnfollowSpotifyPlaylist(remoteSpotifyPlaylistId)
                                onShowToast("Removed \"${detail.title}\" from Spotify")
                                onBack()
                            }
                        }
                    }
                    Spacer(Modifier.height(14.dp))
                }
            }
        }

        if (showRenameDialog && detail != null) {
            EditPlaylistDialog(
                currentName = detail.title,
                currentDescription = detail.description.orEmpty(),
                onDismiss = { showRenameDialog = false },
                onSave = { newName, newDesc ->
                    showRenameDialog = false
                    scope.launch {
                        when {
                            mode is CollectionMode.LocalPlaylist -> {
                                repository.renamePlaylist(mode.playlistId, newName, newDesc)
                                onShowToast("Updated playlist")
                            }
                            remoteSpotifyPlaylistId != null -> {
                                val ok = repository.renameSpotifyPlaylist(remoteSpotifyPlaylistId, newName, newDesc)
                                if (ok) {
                                    remoteDetail = remoteDetail?.copy(title = newName, description = newDesc.takeIf { it.isNotBlank() })
                                    onShowToast("Updated \"$newName\" on Spotify")
                                } else {
                                    onShowToast("Couldn't edit playlist (only your own Spotify playlists can be edited)")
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

@Composable
private fun CollectionToolRow(
    icon: ImageVector,
    label: String,
    tint: Color,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .spotifyBounceClick(scaleDown = 0.97f, onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, contentDescription = label, tint = tint, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(14.dp))
        Text(label, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium, color = SpotifyTextPrimary)
    }
}
