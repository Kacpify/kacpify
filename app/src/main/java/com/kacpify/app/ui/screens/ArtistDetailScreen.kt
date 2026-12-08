package com.kacpify.app.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.Verified
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.kacpify.app.data.model.ArtistDetail
import com.kacpify.app.data.model.BrowseItem
import com.kacpify.app.data.model.BrowseItemType
import com.kacpify.app.data.model.Track
import com.kacpify.app.data.repository.MusicRepository
import com.kacpify.app.ui.components.EmptyOrErrorState
import com.kacpify.app.ui.components.SquareMediaCard
import com.kacpify.app.ui.components.TrackListShimmer
import com.kacpify.app.ui.components.TrackRow
import com.kacpify.app.ui.components.carouselCardMotion
import com.kacpify.app.ui.components.spotifyBounceClick
import com.kacpify.app.ui.glass.appleGlassSurface
import com.kacpify.app.ui.theme.LocalGlassEnabled
import com.kacpify.app.ui.theme.LocalKacpifyAccent
import com.kacpify.app.ui.theme.LocalKacpifyBackground
import com.kacpify.app.ui.theme.SpotifyPureBlack
import com.kacpify.app.ui.theme.SpotifySurfaceElevated
import com.kacpify.app.ui.theme.SpotifyTextPrimary
import com.kacpify.app.ui.theme.SpotifyTextSecondary
import com.kacpify.app.ui.theme.rememberKacpifyGlassStyle
import kotlinx.coroutines.launch

@Composable
fun ArtistDetailScreen(
    browseId: String,
    repository: MusicRepository,
    currentPlayingTrackId: String?,
    likedTrackIds: Set<String>,
    downloadedTrackIds: Set<String>,
    activeDownloads: Map<String, Float>,
    bottomContentPadding: Dp,
    onBack: () -> Unit,
    onPlayTracks: (List<Track>, Int, String, Boolean) -> Unit,
    onOpenBrowseItem: (BrowseItem) -> Unit,
    onShowToast: (String) -> Unit = {},
    onTrackMoreClick: (Track) -> Unit
) {
    val scope = rememberCoroutineScope()
    val accent = LocalKacpifyAccent.current
    val bgColor = LocalKacpifyBackground.current
    val glassOn = LocalGlassEnabled.current
    val listState = rememberLazyListState()

    var artist by remember { mutableStateOf<ArtistDetail?>(null) }
    var isLoading by remember { mutableStateOf(true) }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    var expandPopular by remember { mutableStateOf(false) }

    val isFollowed by repository.observeIsCollectionSaved(browseId).collectAsState(initial = false)

    fun load() {
        scope.launch {
            isLoading = true
            errorMsg = null
            try {
                artist = repository.fetchArtistDetail(browseId)
            } catch (e: Exception) {
                errorMsg = e.message ?: "Failed to load artist"
            } finally {
                isLoading = false
            }
        }
    }

    LaunchedEffect(browseId) { load() }

    val showStickyTopBar by remember {
        derivedStateOf {
            listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 420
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
            item(key = "artist_hero") {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(330.dp)
                        .background(SpotifySurfaceElevated)
                ) {
                    artist?.highResThumbnailUrl?.takeIf { it.isNotBlank() }?.let { artworkUrl ->
                        AsyncImage(
                            model = artworkUrl,
                            contentDescription = artist?.name,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .fillMaxSize()
                                .graphicsLayer {
                                    val scrollPx = if (listState.firstVisibleItemIndex == 0) {
                                        listState.firstVisibleItemScrollOffset.toFloat()
                                    } else 600f
                                    translationY = scrollPx * 0.42f
                                    val sc = 1f + (scrollPx / 2200f).coerceAtMost(0.16f)
                                    scaleX = sc
                                    scaleY = sc
                                }
                        )
                    }
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(
                                Brush.verticalGradient(
                                    colorStops = arrayOf(
                                        0.0f to Color.Black.copy(alpha = 0.45f),
                                        0.50f to Color.Transparent,
                                        1.0f to if (glassOn) Color(0xCC0A0D12) else bgColor
                                    )
                                )
                            )
                    )

                    Box(
                        modifier = Modifier
                            .statusBarsPadding()
                            .padding(14.dp)
                            .size(40.dp)
                            .then(
                                if (glassOn) Modifier.clip(CircleShape).background(Color(0x88000000)).appleGlassSurface(cornerRadius = 20.dp)
                                else Modifier.clip(CircleShape).background(Color.Black.copy(alpha = 0.45f))
                            )
                            .spotifyBounceClick(scaleDown = 0.90f, onClick = onBack),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = "Back",
                            tint = Color.White
                        )
                    }

                    Column(
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .padding(horizontal = 18.dp, vertical = 16.dp)
                    ) {
                        if (artist?.isVerified == true) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = Icons.Rounded.Verified,
                                    contentDescription = "Verified",
                                    tint = Color(0xFF3D91F4),
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(Modifier.width(5.dp))
                                Text(
                                    text = "Verified Artist",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = Color.White
                                )
                            }
                            Spacer(Modifier.height(4.dp))
                        }
                        Text(
                            text = artist?.name ?: if (isLoading) "Loading..." else "Artist",
                            fontSize = 40.sp,
                            lineHeight = 44.sp,
                            fontWeight = FontWeight.Black,
                            color = Color.White,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        artist?.subscriberCount?.takeIf { it.isNotBlank() }?.let { subscriberCount ->
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = "$subscriberCount followers",
                                fontSize = 13.sp,
                                color = Color.White.copy(alpha = 0.78f)
                            )
                        }
                    }
                }
            }

            artist?.let { art ->
                item(key = "artist_actions") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .then(
                                    if (glassOn) Modifier.appleGlassSurface(
                                        cornerRadius = 20.dp,
                                        tint = if (isFollowed) accent.copy(alpha = 0.20f) else Color.Transparent,
                                        borderAlpha = if (isFollowed) 0.36f else 0.22f
                                    )
                                    else Modifier.clip(RoundedCornerShape(50)).background(Color.White.copy(alpha = 0.12f))
                                )
                                .spotifyBounceClick(scaleDown = 0.94f) {
                                    scope.launch {
                                        val outcome = repository.toggleSaveCollection(
                                            id = art.browseId,
                                            title = art.name,
                                            subtitle = "Artist",
                                            thumbnailUrl = art.thumbnailUrl,
                                            type = "ARTIST",
                                            currentlySaved = isFollowed
                                        )
                                        onShowToast(
                                            when {
                                                outcome.isSaved && outcome.syncedWithSpotify ->
                                                    "Following ${art.name} on Kacpify & Spotify"
                                                !outcome.isSaved && outcome.syncedWithSpotify ->
                                                    "Unfollowed ${art.name} on Kacpify & Spotify"
                                                outcome.isSaved ->
                                                    "Following ${art.name} in Your Library"
                                                else ->
                                                    "Unfollowed ${art.name}"
                                            }
                                        )
                                    }
                                }
                                .padding(horizontal = 20.dp, vertical = 9.dp)
                        ) {
                            Text(
                                text = if (isFollowed) "Following" else "Follow",
                                color = if (isFollowed) accent else Color.White,
                                fontSize = 13.5.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }

                        Spacer(Modifier.weight(1f))

                        if (art.topSongs.isNotEmpty()) {
                            Box(
                                modifier = Modifier
                                    .size(44.dp)
                                    .appleGlassSurface(cornerRadius = 22.dp, enabled = glassOn)
                                    .spotifyBounceClick(scaleDown = 0.90f) {
                                        onPlayTracks(art.topSongs, 0, art.name, true)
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
                            Spacer(Modifier.width(10.dp))
                            Box(
                                modifier = Modifier
                                    .size(54.dp)
                                    .shadow(14.dp, CircleShape, ambientColor = accent, spotColor = accent)
                                    .clip(CircleShape)
                                    .background(accent)
                                    .spotifyBounceClick(scaleDown = 0.90f) {
                                        onPlayTracks(art.topSongs, 0, art.name, false)
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.PlayArrow,
                                    contentDescription = "Play artist",
                                    tint = SpotifyPureBlack,
                                    modifier = Modifier.size(32.dp)
                                )
                            }
                        }
                    }
                }
            }

            when {
                isLoading -> item { TrackListShimmer(count = 6) }
                errorMsg != null -> {
                    item {
                        EmptyOrErrorState(
                            title = "Couldn't load artist",
                            subtitle = errorMsg ?: "Network error",
                            actionLabel = "Retry",
                            onAction = { load() }
                        )
                    }
                }
                artist != null -> {
                    val art = artist!!
                    if (art.topSongs.isNotEmpty()) {
                        item {
                            Text(
                                text = "Popular",
                                fontSize = 20.sp,
                                fontWeight = FontWeight.Black,
                                color = SpotifyTextPrimary,
                                modifier = Modifier.padding(horizontal = 18.dp, vertical = 10.dp)
                            )
                        }
                        val visibleTop = if (expandPopular) art.topSongs else art.topSongs.take(5)
                        itemsIndexed(visibleTop, key = { idx, t -> "top_${t.id}_$idx" }) { index, track ->
                            TrackRow(
                                track = track,
                                isPlaying = track.id == currentPlayingTrackId,
                                isLiked = track.id in likedTrackIds,
                                isDownloaded = track.id in downloadedTrackIds,
                                downloadProgress = activeDownloads[track.id],
                                trackNumber = index + 1,
                                onClick = { onPlayTracks(art.topSongs, index, art.name, false) },
                                onMoreClick = { onTrackMoreClick(track) }
                            )
                        }
                        if (art.topSongs.size > 5) {
                            item {
                                TextButton(
                                    onClick = { expandPopular = !expandPopular },
                                    modifier = Modifier.padding(horizontal = 8.dp)
                                ) {
                                    Text(
                                        text = if (expandPopular) "Show less" else "See more",
                                        color = accent,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                        }
                    }

                    items(art.sections, key = { "art_sec_${it.title}" }) { section ->
                        val rowState = rememberLazyListState()
                        val sectionTracks = remember(section.items) { section.items.mapNotNull { it.toTrackOrNull() } }
                        Column(modifier = Modifier.fillMaxWidth().padding(top = 18.dp)) {
                            Text(
                                text = section.title,
                                fontSize = 20.sp,
                                fontWeight = FontWeight.Black,
                                color = SpotifyTextPrimary,
                                modifier = Modifier.padding(horizontal = 18.dp, vertical = 8.dp)
                            )
                            LazyRow(
                                state = rowState,
                                contentPadding = PaddingValues(horizontal = 16.dp),
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                items(section.items, key = { "${section.title}_${it.id}_${it.title}" }) { item ->
                                    val key = "${section.title}_${item.id}_${item.title}"
                                    SquareMediaCard(
                                        item = item,
                                        onClick = {
                                            val asTrack = if (item.type == BrowseItemType.SONG) item.toTrackOrNull() else null
                                            if (asTrack != null) {
                                                onPlayTracks(sectionTracks, sectionTracks.indexOfFirst { it.id == asTrack.id }.coerceAtLeast(0), art.name, false)
                                            } else {
                                                onOpenBrowseItem(item)
                                            }
                                        },
                                        modifier = Modifier.carouselCardMotion(rowState, key)
                                    )
                                }
                            }
                        }
                    }

                    if (!art.description.isNullOrBlank()) {
                        item {
                            Column(
                                modifier = Modifier
                                    .padding(horizontal = 16.dp, vertical = 22.dp)
                                    .appleGlassSurface(cornerRadius = 18.dp, enabled = glassOn)
                                    .padding(16.dp)
                            ) {
                                Text(
                                    text = "About",
                                    fontSize = 19.sp,
                                    fontWeight = FontWeight.Black,
                                    color = SpotifyTextPrimary
                                )
                                Spacer(Modifier.height(8.dp))
                                Text(
                                    text = art.description,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = SpotifyTextSecondary
                                )
                            }
                        }
                    }
                }
            }
        }

        // Scroll-Reactive Floating Liquid Glass Top Bar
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
                            .appleGlassSurface(cornerRadius = 26.dp, fillAlpha = 0.08f, borderAlpha = 0.28f)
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
                    text = artist?.name.orEmpty(),
                    fontSize = 15.5.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = SpotifyTextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                val songs = artist?.topSongs.orEmpty()
                if (songs.isNotEmpty()) {
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .background(accent)
                            .spotifyBounceClick(scaleDown = 0.86f) {
                                onPlayTracks(songs, 0, artist?.name ?: "Artist", false)
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Rounded.PlayArrow, contentDescription = "Play", tint = SpotifyPureBlack, modifier = Modifier.size(22.dp))
                    }
                }
            }
        }
    }
}
