package com.kacpify.app.ui.screens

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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.WifiOff
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kacpify.app.data.local.PlaylistSummary
import com.kacpify.app.data.local.SavedCollectionEntity
import com.kacpify.app.data.model.BrowseItem
import com.kacpify.app.data.model.BrowseItemType
import com.kacpify.app.data.model.HomeSection
import com.kacpify.app.data.model.Track
import com.kacpify.app.data.repository.MusicRepository
import com.kacpify.app.data.spotify.SpotifySession
import com.kacpify.app.ui.components.EmptyOrErrorState
import com.kacpify.app.ui.components.HomeShimmerLoading
import com.kacpify.app.ui.components.QuickAccessTile
import com.kacpify.app.ui.components.SpotifyUserAvatar
import com.kacpify.app.ui.components.SquareMediaCard
import com.kacpify.app.ui.components.TrackRow
import com.kacpify.app.ui.components.carouselCardMotion
import com.kacpify.app.ui.components.spotifyBounceClick
import com.kacpify.app.ui.components.staggeredSpringEntrance
import com.kacpify.app.ui.glass.appleGlassSurface
import com.kacpify.app.ui.theme.DownloadsGradientEnd
import com.kacpify.app.ui.theme.DownloadsGradientStart
import com.kacpify.app.ui.theme.LikedGradientEnd
import com.kacpify.app.ui.theme.LikedGradientStart
import com.kacpify.app.ui.theme.LocalGlassEnabled
import com.kacpify.app.ui.theme.LocalKacpifyAccent
import com.kacpify.app.ui.theme.LocalKacpifyBackground
import com.kacpify.app.ui.theme.LocalKacpifySettings
import com.kacpify.app.ui.theme.SpotifyPillUnselected
import com.kacpify.app.ui.theme.SpotifyPureBlack
import com.kacpify.app.ui.theme.SpotifyTextPrimary
import com.kacpify.app.ui.theme.SpotifyTextSecondary
import com.kacpify.app.ui.theme.rememberKacpifyGlassStyle
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

private enum class HomeChip(val label: String) {
    ALL("All"),
    MUSIC("Music"),
    PLAYLISTS("Playlists"),
    WRAPPED("Wrapped")
}

private data class HomeQuickTileSpec(
    val key: String,
    val title: String,
    val thumb: String? = null,
    val gradient: List<Color>? = null,
    val icon: ImageVector? = null,
    val onClick: () -> Unit
)

@Composable
fun HomeScreen(
    repository: MusicRepository,
    session: SpotifySession,
    currentPlayingTrackId: String?,
    likedTracks: List<Track>,
    likedTrackIds: Set<String>,
    downloadedTrackIds: Set<String>,
    activeDownloads: Map<String, Float>,
    recentlyPlayed: List<Track>,
    playlists: List<PlaylistSummary>,
    savedCollections: List<SavedCollectionEntity>,
    bottomContentPadding: Dp,
    onPlayTrack: (Track, List<Track>, String) -> Unit,
    onOpenBrowseItem: (BrowseItem) -> Unit,
    onOpenLikedSongs: () -> Unit,
    onOpenDownloads: () -> Unit,
    onOpenLocalPlaylist: (Long) -> Unit,
    onOpenRemoteCollection: (String) -> Unit,
    onOpenProfileDrawer: () -> Unit,
    onOpenWrapped: () -> Unit,
    onTrackMoreClick: (Track) -> Unit
) {
    val scope = rememberCoroutineScope()
    val accent = LocalKacpifyAccent.current
    val bgColor = LocalKacpifyBackground.current
    val settings = LocalKacpifySettings.current
    val glassOn = LocalGlassEnabled.current

    var sections by remember { mutableStateOf<List<HomeSection>>(emptyList()) }
    var quickPlaylists by remember { mutableStateOf<List<BrowseItem>>(emptyList()) }
    var isLoading by remember { mutableStateOf(true) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var selectedChip by remember { mutableStateOf(HomeChip.ALL) }
    var loadJob by remember { mutableStateOf<Job?>(null) }

    fun loadHome() {
        loadJob?.cancel()
        loadJob = scope.launch {
            isLoading = true
            errorMessage = null
            try {
                val bundle = repository.fetchHomeFeed()
                quickPlaylists = bundle.quickAccessPlaylists
                sections = bundle.sections
                if (bundle.sections.isEmpty()) {
                    errorMessage = "Could not load your music feed. Check your connection."
                }
            } catch (e: Exception) {
                errorMessage = e.message ?: "Network error loading feed"
            } finally {
                isLoading = false
            }
        }
    }

    LaunchedEffect(session.accessToken) {
        loadHome()
    }

    // Keep "From your Liked Songs" live-updated whenever Spotify <-> Kacpify syncs!
    val liveSections = remember(sections, likedTracks) {
        if (likedTracks.isEmpty()) {
            sections.filterNot { it.title == "From your Liked Songs" }
        } else {
            val liveLikedSection = HomeSection(
                title = "From your Liked Songs",
                items = likedTracks.take(16).map { t ->
                    BrowseItem(
                        id = t.id,
                        title = t.title,
                        subtitle = t.artist,
                        thumbnailUrl = t.thumbnailUrl,
                        type = BrowseItemType.SONG,
                        videoId = t.ytVideoId,
                        artistId = t.artistId,
                        albumId = t.albumId,
                        durationMs = t.durationMs,
                        isExplicit = t.isExplicit,
                        spotifyId = t.spotifyId,
                        isrc = t.isrc,
                        musicVideoType = t.musicVideoType
                    )
                },
                isTrackList = true
            )
            val idx = sections.indexOfFirst { it.title == "From your Liked Songs" }
            if (idx >= 0) {
                sections.toMutableList().apply { set(idx, liveLikedSection) }
            } else if (sections.isNotEmpty()) {
                val insertAt = if (sections.first().title == "Your playlists") 1 else 0
                sections.toMutableList().apply { add(insertAt, liveLikedSection) }
            } else {
                listOf(liveLikedSection)
            }
        }
    }

    val filteredSections = remember(liveSections, selectedChip) {
        when (selectedChip) {
            HomeChip.ALL, HomeChip.WRAPPED -> liveSections
            HomeChip.MUSIC -> liveSections.filter { s ->
                s.isTrackList || s.items.any {
                    it.type == BrowseItemType.SONG || it.type == BrowseItemType.ALBUM || it.type == BrowseItemType.ARTIST
                }
            }
            HomeChip.PLAYLISTS -> liveSections.filter { s ->
                s.items.any { it.type == BrowseItemType.PLAYLIST }
            }
        }
    }

    // Transparent root in glass mode so FluidMeshBackdrop shines vividly through every Liquid Glass surface!
    Column(
        modifier = Modifier
            .fillMaxSize()
            .then(if (glassOn) Modifier else Modifier.background(bgColor))
            .statusBarsPadding()
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "LISTEN NOW",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.ExtraBold,
                        letterSpacing = 2.2.sp,
                        color = accent.copy(alpha = 0.94f)
                    )
                    Text(
                        text = "Made for you",
                        fontSize = 30.sp,
                        lineHeight = 35.sp,
                        fontWeight = FontWeight.Black,
                        color = SpotifyTextPrimary
                    )
                }
                SpotifyUserAvatar(session = session, size = 42.dp, onClick = onOpenProfileDrawer)
            }
            LazyRow(
                contentPadding = PaddingValues(horizontal = 20.dp),
                horizontalArrangement = Arrangement.spacedBy(9.dp)
            ) {
                items(HomeChip.entries) { chip ->
                    val selected = chip == selectedChip
                    Box(
                        modifier = Modifier
                            .then(
                                if (glassOn) {
                                    Modifier.appleGlassSurface(
                                        cornerRadius = 20.dp,
                                        tint = if (selected) accent.copy(alpha = 0.24f) else Color.Transparent,
                                        fillAlpha = if (selected) 0.14f else 0.08f,
                                        borderAlpha = if (selected) 0.34f else 0.18f
                                    )
                                } else {
                                    Modifier
                                        .clip(RoundedCornerShape(50))
                                        .background(if (selected) accent else SpotifyPillUnselected)
                                }
                            )
                            .spotifyBounceClick(scaleDown = 0.94f) {
                                if (chip == HomeChip.WRAPPED) onOpenWrapped() else selectedChip = chip
                            }
                            .padding(horizontal = 17.dp, vertical = 8.dp)
                    ) {
                        Text(
                            text = chip.label,
                            fontSize = 13.sp,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                            color = when {
                                selected && glassOn -> Color.White
                                selected -> SpotifyPureBlack
                                else -> SpotifyTextPrimary
                            }
                        )
                    }
                }
            }
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = bottomContentPadding + 22.dp)
        ) {
            if (settings.offlineMode) {
                item(key = "offline_banner") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 6.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(accent.copy(alpha = 0.16f))
                            .spotifyBounceClick(scaleDown = 0.97f, onClick = onOpenDownloads)
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Offline Mode Active", fontSize = 13.5.sp, fontWeight = FontWeight.ExtraBold, color = accent)
                            Text("Tap to play your ${downloadedTrackIds.size} downloaded songs", fontSize = 11.5.sp, color = SpotifyTextSecondary)
                        }
                    }
                }
            }

            // 8-Tile (4x2) Liquid Glass Quick Access Grid
            if (settings.homeShowQuickAccess) {
                item(key = "quick_access") {
                    Spacer(Modifier.height(4.dp))
                    SpotifyQuickAccessGrid(
                        quickSpotifyPlaylists = quickPlaylists,
                        savedCollections = savedCollections,
                        localPlaylists = playlists,
                        recentlyPlayed = recentlyPlayed,
                        downloadsCount = downloadedTrackIds.size,
                        onOpenLikedSongs = onOpenLikedSongs,
                        onOpenDownloads = onOpenDownloads,
                        onOpenLocalPlaylist = onOpenLocalPlaylist,
                        onOpenRemoteCollection = onOpenRemoteCollection,
                        onPlayRecentTrack = { track -> onPlayTrack(track, recentlyPlayed, "Recently Played") }
                    )
                    Spacer(Modifier.height(16.dp))
                }
            }

            // 2026 Wrapped Banner
            if (settings.homeShowWrappedBanner) {
                item(key = "wrapped_banner") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(
                                Brush.horizontalGradient(
                                    listOf(Color(0xFF3B1A78), Color(0xFF9D174D), Color(0xFF065F46))
                                )
                            )
                            .appleGlassSurface(cornerRadius = 16.dp, fillAlpha = 0.04f, borderAlpha = 0.24f, enabled = glassOn)
                            .spotifyBounceClick(scaleDown = 0.965f, onClick = onOpenWrapped)
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(40.dp)
                                .clip(RoundedCornerShape(11.dp))
                                .background(Color.Black.copy(alpha = 0.30f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "26",
                                fontSize = 18.sp,
                                fontWeight = FontWeight.Black,
                                color = Color.White
                            )
                        }
                        Spacer(Modifier.width(14.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Your 2026 Wrapped",
                                fontSize = 16.5.sp,
                                fontWeight = FontWeight.Black,
                                color = Color.White
                            )
                            Text(
                                text = "Live top songs, artists & genres from your Spotify account",
                                fontSize = 12.sp,
                                color = Color.White.copy(alpha = 0.86f)
                            )
                        }
                    }
                    Spacer(Modifier.height(20.dp))
                }
            }

            // Local Jump Back In carousel
            val hasSpotifyJumpBack = sections.any { it.title.equals("Jump back in", ignoreCase = true) }
            if (settings.homeShowRecentlyPlayed && !hasSpotifyJumpBack && recentlyPlayed.isNotEmpty() && selectedChip != HomeChip.PLAYLISTS) {
                item(key = "local_jump_back") {
                    val jumpRowState = rememberLazyListState()
                    Text(
                        text = "Jump back in",
                        fontSize = 22.sp,
                        fontWeight = FontWeight.Black,
                        color = SpotifyTextPrimary,
                        modifier = Modifier.padding(horizontal = 18.dp, vertical = 8.dp)
                    )
                    LazyRow(
                        state = jumpRowState,
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        items(recentlyPlayed.take(12), key = { "recent_${it.id}" }) { track ->
                            val itemKey = "recent_${track.id}"
                            SquareMediaCard(
                                item = BrowseItem(
                                    id = track.id,
                                    title = track.title,
                                    subtitle = track.artist,
                                    thumbnailUrl = track.thumbnailUrl,
                                    type = BrowseItemType.SONG,
                                    videoId = track.ytVideoId,
                                    spotifyId = track.spotifyId,
                                    durationMs = track.durationMs
                                ),
                                cardSize = 138.dp,
                                onClick = { onPlayTrack(track, recentlyPlayed, "Jump Back In") },
                                modifier = Modifier.carouselCardMotion(jumpRowState, itemKey)
                            )
                        }
                    }
                    Spacer(Modifier.height(22.dp))
                }
            }

            if (settings.homeShowRecommendations) {
                when {
                    isLoading && sections.isEmpty() -> {
                        item { HomeShimmerLoading() }
                    }
                    errorMessage != null && sections.isEmpty() -> {
                        item {
                            EmptyOrErrorState(
                                title = "Couldn't load your feed",
                                subtitle = errorMessage ?: "Check your connection or play offline downloads in Your Library.",
                                icon = Icons.Rounded.WifiOff,
                                actionLabel = "Retry",
                                onAction = { loadHome() }
                            )
                        }
                    }
                    else -> {
                        itemsIndexed(filteredSections, key = { _, s -> s.title }) { secIdx, section ->
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .staggeredSpringEntrance(secIdx.coerceAtMost(5))
                                    .padding(bottom = 24.dp)
                            ) {
                                Text(
                                    text = section.title,
                                    fontSize = 22.sp,
                                    fontWeight = FontWeight.Black,
                                    color = SpotifyTextPrimary,
                                    modifier = Modifier.padding(horizontal = 18.dp, vertical = 8.dp)
                                )

                                if (section.isTrackList) {
                                    val tracks = remember(section.items) {
                                        section.items.mapNotNull { it.toTrackOrNull() }
                                    }
                                    tracks.take(5).forEach { track ->
                                        TrackRow(
                                            track = track,
                                            isPlaying = track.id == currentPlayingTrackId,
                                            isLiked = track.id in likedTrackIds,
                                            isDownloaded = track.id in downloadedTrackIds,
                                            downloadProgress = activeDownloads[track.id],
                                            onClick = { onPlayTrack(track, tracks, section.title) },
                                            onMoreClick = { onTrackMoreClick(track) }
                                        )
                                    }
                                } else {
                                    val rowState = rememberLazyListState()
                                    val sectionTracks = remember(section.items) {
                                        section.items.mapNotNull { it.toTrackOrNull() }
                                    }
                                    LazyRow(
                                        state = rowState,
                                        contentPadding = PaddingValues(horizontal = 16.dp),
                                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                                    ) {
                                        items(section.items, key = { "${section.title}_${it.id}_${it.title}" }) { item ->
                                            val key = "${section.title}_${item.id}_${item.title}"
                                            SquareMediaCard(
                                                item = item,
                                                cardSize = 148.dp,
                                                onClick = {
                                                    val asTrack = if (item.type == BrowseItemType.SONG) {
                                                        item.toTrackOrNull()
                                                    } else null
                                                    if (asTrack != null) {
                                                        onPlayTrack(asTrack, sectionTracks, section.title)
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
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SpotifyQuickAccessGrid(
    quickSpotifyPlaylists: List<BrowseItem>,
    savedCollections: List<SavedCollectionEntity>,
    localPlaylists: List<PlaylistSummary>,
    recentlyPlayed: List<Track>,
    downloadsCount: Int,
    onOpenLikedSongs: () -> Unit,
    onOpenDownloads: () -> Unit,
    onOpenLocalPlaylist: (Long) -> Unit,
    onOpenRemoteCollection: (String) -> Unit,
    onPlayRecentTrack: (Track) -> Unit
) {
    val tiles = remember(quickSpotifyPlaylists, savedCollections, localPlaylists, recentlyPlayed, downloadsCount) {
        val list = mutableListOf<HomeQuickTileSpec>()
        val seenKeys = mutableSetOf<String>()

        list.add(
            HomeQuickTileSpec(
                key = "liked",
                title = "Liked Songs",
                gradient = listOf(LikedGradientStart, LikedGradientEnd),
                icon = Icons.Rounded.Favorite,
                onClick = onOpenLikedSongs
            )
        )
        seenKeys.add("liked")

        quickSpotifyPlaylists.forEach { pl ->
            val id = pl.browseId ?: pl.id
            if (list.size < 8 && seenKeys.add(id)) {
                list.add(
                    HomeQuickTileSpec(
                        key = id,
                        title = pl.title,
                        thumb = pl.thumbnailUrl,
                        onClick = { onOpenRemoteCollection(id) }
                    )
                )
            }
        }

        savedCollections.filter { it.type != "ARTIST" }.forEach { col ->
            if (list.size < 8 && seenKeys.add(col.id)) {
                list.add(
                    HomeQuickTileSpec(
                        key = col.id,
                        title = col.title,
                        thumb = col.thumbnailUrl,
                        onClick = { onOpenRemoteCollection(col.id) }
                    )
                )
            }
        }

        localPlaylists.forEach { pl ->
            val k = "local_${pl.id}"
            if (list.size < 8 && seenKeys.add(k)) {
                list.add(
                    HomeQuickTileSpec(
                        key = k,
                        title = pl.name,
                        thumb = pl.coverUrls.firstOrNull(),
                        onClick = { onOpenLocalPlaylist(pl.id) }
                    )
                )
            }
        }

        if (list.size < 8 && (downloadsCount > 0 || list.size < 4)) {
            list.add(
                HomeQuickTileSpec(
                    key = "downloads",
                    title = "Downloaded",
                    gradient = listOf(DownloadsGradientStart, DownloadsGradientEnd),
                    icon = Icons.Rounded.DownloadDone,
                    onClick = onOpenDownloads
                )
            )
        }

        recentlyPlayed.forEach { t ->
            if (list.size < 8 && seenKeys.add(t.id)) {
                list.add(
                    HomeQuickTileSpec(
                        key = t.id,
                        title = t.title,
                        thumb = t.thumbnailUrl,
                        onClick = { onPlayRecentTrack(t) }
                    )
                )
            }
        }
        list.take(8)
    }

    Column(
        modifier = Modifier.padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(9.dp)
    ) {
        tiles.chunked(2).forEachIndexed { rowIdx, rowTiles ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .staggeredSpringEntrance(rowIdx),
                horizontalArrangement = Arrangement.spacedBy(9.dp)
            ) {
                rowTiles.forEach { tile ->
                    QuickAccessTile(
                        title = tile.title,
                        thumbnailUrl = tile.thumb,
                        gradientColors = tile.gradient,
                        icon = tile.icon,
                        onClick = tile.onClick,
                        modifier = Modifier.weight(1f)
                    )
                }
                if (rowTiles.size == 1) {
                    Spacer(Modifier.weight(1f))
                }
            }
        }
    }
}
