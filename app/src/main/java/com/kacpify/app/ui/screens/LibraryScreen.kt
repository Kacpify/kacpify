package com.kacpify.app.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ViewList
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kacpify.app.data.local.PlaylistSummary
import com.kacpify.app.data.local.SavedCollectionEntity
import com.kacpify.app.data.model.Track
import com.kacpify.app.data.model.upgradeThumbnailUrl
import com.kacpify.app.data.repository.MusicRepository
import com.kacpify.app.data.spotify.SpotifySession
import com.kacpify.app.ui.components.CreatePlaylistDialog
import com.kacpify.app.ui.components.EmptyOrErrorState
import com.kacpify.app.ui.components.KacpifyArtwork
import com.kacpify.app.ui.components.PlaylistMosaicArt
import com.kacpify.app.ui.components.SpotifyUserAvatar
import com.kacpify.app.ui.components.TrackRow
import com.kacpify.app.ui.components.rememberKacpifyHaptics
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
import com.kacpify.app.ui.theme.SpotifyPillUnselected
import com.kacpify.app.ui.theme.SpotifyPureBlack
import com.kacpify.app.ui.theme.SpotifyTextMuted
import com.kacpify.app.ui.theme.SpotifyTextPrimary
import com.kacpify.app.ui.theme.SpotifyTextSecondary
import com.kacpify.app.ui.theme.rememberKacpifyGlassStyle
import kotlinx.coroutines.launch

private enum class LibraryFilter(val label: String) {
    ALL("All"),
    PLAYLISTS("Playlists"),
    ARTISTS("Artists"),
    ALBUMS("Albums"),
    HISTORY("History")
}

enum class LibrarySortMode(val label: String) {
    RECENTS("Recents"),
    ALPHABETICAL("A–Z"),
    CREATOR("Type")
}

internal data class LibraryDisplayItem(
    val key: String,
    val title: String,
    val subtitle: String,
    val thumbUrl: String = "",
    val mosaicUrls: List<String>? = null,
    val gradient: List<Color>? = null,
    val icon: ImageVector? = null,
    val isPinned: Boolean = false,
    val isArtist: Boolean = false,
    val onClick: () -> Unit
)

internal fun sortLibraryItems(items: List<LibraryDisplayItem>, mode: LibrarySortMode): List<LibraryDisplayItem> {
    val pinned = items.filter { it.isPinned }
    val unpinned = items.filterNot { it.isPinned }
    val sorted = when (mode) {
        LibrarySortMode.RECENTS -> unpinned
        LibrarySortMode.ALPHABETICAL -> unpinned.sortedBy { it.title.lowercase() }
        LibrarySortMode.CREATOR -> unpinned.sortedWith(compareBy({ it.subtitle.lowercase() }, { it.title.lowercase() }))
    }
    return pinned + sorted
}

@Composable
fun LibraryScreen(
    repository: MusicRepository,
    session: SpotifySession,
    likedCount: Int,
    downloadsCount: Int,
    playlists: List<PlaylistSummary>,
    savedCollections: List<SavedCollectionEntity>,
    recentlyPlayed: List<Track>,
    currentPlayingTrackId: String?,
    likedTrackIds: Set<String>,
    downloadedTrackIds: Set<String>,
    activeDownloads: Map<String, Float>,
    bottomContentPadding: Dp,
    onOpenLikedSongs: () -> Unit,
    onOpenDownloads: () -> Unit,
    onOpenLocalPlaylist: (Long) -> Unit,
    onOpenRemoteCollection: (String) -> Unit,
    onOpenArtist: (String) -> Unit,
    onOpenProfileDrawer: () -> Unit,
    onPlayTrack: (Track, List<Track>, String) -> Unit,
    onShowToast: (String) -> Unit = {},
    onTrackMoreClick: (Track) -> Unit
) {
    val scope = rememberCoroutineScope()
    val accent = LocalKacpifyAccent.current
    val bgColor = LocalKacpifyBackground.current
    val glassOn = LocalGlassEnabled.current
    val haptics = rememberKacpifyHaptics()

    var selectedFilter by remember { mutableStateOf(LibraryFilter.ALL) }
    var sortMode by remember { mutableStateOf(LibrarySortMode.RECENTS) }
    var sortClicks by remember { mutableIntStateOf(0) }
    var isGridView by remember { mutableStateOf(false) }
    var showCreateDialog by remember { mutableStateOf(false) }
    var showImportDialog by remember { mutableStateOf(false) }

    val sortSpin by animateFloatAsState(
        targetValue = sortClicks * 180f,
        animationSpec = spring(dampingRatio = 0.6f, stiffness = Spring.StiffnessMedium),
        label = "sortSpin"
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .then(if (glassOn) Modifier else Modifier.background(bgColor))
            .statusBarsPadding()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 18.dp, end = 14.dp, top = 12.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            SpotifyUserAvatar(session = session, size = 34.dp, onClick = onOpenProfileDrawer)
            Spacer(Modifier.width(12.dp))
            Text(
                text = "Your Library",
                fontSize = 25.sp,
                fontWeight = FontWeight.Black,
                color = SpotifyTextPrimary,
                modifier = Modifier.weight(1f)
            )
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .appleGlassSurface(cornerRadius = 20.dp, enabled = glassOn)
                    .spotifyBounceClick(scaleDown = 0.90f) { showImportDialog = true },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.Link,
                    contentDescription = "Import Playlist URL",
                    tint = SpotifyTextPrimary,
                    modifier = Modifier.size(20.dp)
                )
            }
            Spacer(Modifier.width(8.dp))
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .appleGlassSurface(cornerRadius = 20.dp, enabled = glassOn)
                    .spotifyBounceClick(scaleDown = 0.90f) { showCreateDialog = true },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.Add,
                    contentDescription = "Create playlist",
                    tint = accent,
                    modifier = Modifier.size(23.dp)
                )
            }
        }

        // Filter Pills
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(LibraryFilter.entries) { filter ->
                val active = filter == selectedFilter
                Box(
                    modifier = Modifier
                        .then(
                            if (glassOn) Modifier.appleGlassSurface(
                                cornerRadius = 20.dp,
                                tint = if (active) accent.copy(alpha = 0.24f) else Color.Transparent,
                                fillAlpha = if (active) 0.14f else 0.08f,
                                borderAlpha = if (active) 0.32f else 0.18f
                            )
                            else Modifier.clip(RoundedCornerShape(50)).background(if (active) accent else SpotifyPillUnselected)
                        )
                        .spotifyBounceClick(scaleDown = 0.94f) { selectedFilter = filter }
                        .padding(horizontal = 16.dp, vertical = 8.dp)
                ) {
                    Text(
                        text = filter.label,
                        fontSize = 13.sp,
                        fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                        color = if (active && !glassOn) SpotifyPureBlack else SpotifyTextPrimary
                    )
                }
            }
        }

        // Working Sort Pill & Animated Grid/List Toggle Row
        if (selectedFilter != LibraryFilter.HISTORY) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    modifier = Modifier
                        .appleGlassSurface(cornerRadius = 18.dp, enabled = glassOn)
                        .spotifyBounceClick(scaleDown = 0.94f) {
                            haptics.snap()
                            sortClicks++
                            val entries = LibrarySortMode.entries
                            sortMode = entries[(sortMode.ordinal + 1) % entries.size]
                        }
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Rounded.SwapVert,
                        contentDescription = null,
                        tint = accent,
                        modifier = Modifier
                            .size(17.dp)
                            .graphicsLayer { rotationZ = sortSpin }
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = sortMode.label,
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.Bold,
                        color = SpotifyTextPrimary
                    )
                }

                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .appleGlassSurface(cornerRadius = 18.dp, enabled = glassOn)
                        .spotifyBounceClick(scaleDown = 0.90f) {
                            haptics.tap()
                            isGridView = !isGridView
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = if (isGridView) Icons.AutoMirrored.Rounded.ViewList else Icons.Rounded.GridView,
                        contentDescription = "Switch layout",
                        tint = SpotifyTextPrimary,
                        modifier = Modifier.size(19.dp)
                    )
                }
            }
        }

        if (selectedFilter == LibraryFilter.HISTORY) {
            if (recentlyPlayed.isEmpty()) {
                EmptyOrErrorState(
                    title = "No listening history yet",
                    subtitle = "Songs you play will appear here.",
                    icon = Icons.Rounded.History
                )
            } else {
                LazyColumn(
                    contentPadding = PaddingValues(bottom = bottomContentPadding + 24.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    items(recentlyPlayed, key = { "lib_hist_${it.id}" }) { track ->
                        TrackRow(
                            track = track,
                            isPlaying = track.id == currentPlayingTrackId,
                            isLiked = track.id in likedTrackIds,
                            isDownloaded = track.id in downloadedTrackIds,
                            downloadProgress = activeDownloads[track.id],
                            onClick = { onPlayTrack(track, recentlyPlayed, "Listening History") },
                            onMoreClick = { onTrackMoreClick(track) },
                            modifier = Modifier.animateItem()
                        )
                    }
                }
            }
        } else {
            val displayItems = remember(
                selectedFilter,
                sortMode,
                likedCount,
                downloadsCount,
                playlists,
                savedCollections
            ) {
                val savedPlaylists = savedCollections.filter { it.type == "PLAYLIST" }
                val savedAlbums = savedCollections
                    .filter { it.type == "ALBUM" }
                    .sortedByDescending { it.id.startsWith("sp_alb:") }
                    .distinctBy { it.title.trim().lowercase() }
                val savedArtists = savedCollections
                    .filter { it.type == "ARTIST" }
                    .sortedByDescending { it.id.startsWith("sp_art:") }
                    .distinctBy { it.title.trim().lowercase() }

                val list = mutableListOf<LibraryDisplayItem>()
                if (selectedFilter == LibraryFilter.ALL || selectedFilter == LibraryFilter.PLAYLISTS) {
                    list.add(
                        LibraryDisplayItem(
                            key = "pinned_liked",
                            title = "Liked Songs",
                            subtitle = "Playlist • $likedCount songs",
                            gradient = listOf(LikedGradientStart, LikedGradientEnd),
                            icon = Icons.Rounded.Favorite,
                            isPinned = true,
                            onClick = onOpenLikedSongs
                        )
                    )
                    list.add(
                        LibraryDisplayItem(
                            key = "pinned_downloads",
                            title = "Downloaded",
                            subtitle = "Offline • $downloadsCount songs",
                            gradient = listOf(DownloadsGradientStart, DownloadsGradientEnd),
                            icon = Icons.Rounded.DownloadDone,
                            isPinned = true,
                            onClick = onOpenDownloads
                        )
                    )
                    playlists.forEach { pl ->
                        list.add(
                            LibraryDisplayItem(
                                key = "local_pl_${pl.id}",
                                title = pl.name,
                                subtitle = "Local (v1) • ${pl.trackCount} songs • Tap to move to Spotify",
                                mosaicUrls = pl.coverUrls,
                                onClick = { onOpenLocalPlaylist(pl.id) }
                            )
                        )
                    }
                    savedPlaylists.forEach { col ->
                        list.add(
                            LibraryDisplayItem(
                                key = "sp_pl_${col.id}",
                                title = col.title,
                                subtitle = col.subtitle.ifBlank { "Playlist" },
                                thumbUrl = col.thumbnailUrl,
                                onClick = { onOpenRemoteCollection(col.id) }
                            )
                        )
                    }
                }
                if (selectedFilter == LibraryFilter.ALL || selectedFilter == LibraryFilter.ALBUMS) {
                    savedAlbums.forEach { col ->
                        list.add(
                            LibraryDisplayItem(
                                key = "sp_alb_${col.id}",
                                title = col.title,
                                subtitle = col.subtitle.ifBlank { "Album" },
                                thumbUrl = col.thumbnailUrl,
                                onClick = { onOpenRemoteCollection(col.id) }
                            )
                        )
                    }
                }
                if (selectedFilter == LibraryFilter.ALL || selectedFilter == LibraryFilter.ARTISTS) {
                    savedArtists.forEach { col ->
                        list.add(
                            LibraryDisplayItem(
                                key = "sp_art_${col.id}",
                                title = col.title,
                                subtitle = "Artist",
                                thumbUrl = col.thumbnailUrl,
                                isArtist = true,
                                onClick = { onOpenArtist(col.id) }
                            )
                        )
                    }
                }
                sortLibraryItems(list, sortMode)
            }

            AnimatedContent(
                targetState = isGridView,
                transitionSpec = {
                    (fadeIn(tween(220)) + scaleIn(spring(dampingRatio = 0.72f), initialScale = 0.96f)) togetherWith
                        fadeOut(tween(150))
                },
                label = "libraryLayoutMorph",
                modifier = Modifier.fillMaxSize()
            ) { gridMode ->
                LazyColumn(
                    contentPadding = PaddingValues(bottom = bottomContentPadding + 24.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    if (gridMode) {
                        items(displayItems.chunked(2), key = { it.joinToString("_") { d -> d.key } }) { pair ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .animateItem()
                                    .padding(horizontal = 16.dp, vertical = 7.dp),
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                pair.forEach { item ->
                                    LibraryGridTile(item = item, modifier = Modifier.weight(1f))
                                }
                                if (pair.size == 1) Spacer(Modifier.weight(1f))
                            }
                        }
                    } else {
                        items(displayItems, key = { it.key }) { item ->
                            LibraryListRow(item = item, modifier = Modifier.animateItem())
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
                scope.launch {
                    onShowToast("Creating \"$name\" on Spotify...")
                    val spPlId = repository.createSpotifyPlaylist(name)
                    if (spPlId != null) {
                        onShowToast("Created \"$name\" on Spotify")
                        onOpenRemoteCollection(spPlId)
                    } else {
                        onShowToast("Queued \"$name\" — will create on Spotify as soon as connection is ready")
                    }
                }
            }
        )
    }

    if (showImportDialog) {
        ImportPlaylistGlassDialog(
            repository = repository,
            onDismiss = { showImportDialog = false },
            onImported = { browseId ->
                showImportDialog = false
                onOpenRemoteCollection(browseId)
            }
        )
    }
}

@Composable
private fun LibraryListRow(
    item: LibraryDisplayItem,
    modifier: Modifier = Modifier
) {
    val accent = LocalKacpifyAccent.current

    Row(
        modifier = modifier
            .fillMaxWidth()
            .spotifyBounceClick(scaleDown = 0.98f, onClick = item.onClick)
            .padding(horizontal = 16.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        LibraryItemArt(item = item, modifier = Modifier.size(62.dp))
        Spacer(Modifier.width(13.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = item.title,
                fontSize = 15.5.sp,
                fontWeight = FontWeight.SemiBold,
                color = SpotifyTextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(3.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (item.isPinned) {
                    Icon(
                        imageVector = Icons.Rounded.PushPin,
                        contentDescription = null,
                        tint = accent,
                        modifier = Modifier.size(13.dp)
                    )
                    Spacer(Modifier.width(4.dp))
                }
                Text(
                    text = item.subtitle,
                    fontSize = 12.5.sp,
                    color = SpotifyTextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun LibraryGridTile(item: LibraryDisplayItem, modifier: Modifier = Modifier) {
    val accent = LocalKacpifyAccent.current

    Column(
        modifier = modifier
            .spotifyBounceClick(scaleDown = 0.95f, onClick = item.onClick),
        horizontalAlignment = if (item.isArtist) Alignment.CenterHorizontally else Alignment.Start
    ) {
        LibraryItemArt(
            item = item,
            modifier = Modifier.fillMaxWidth().aspectRatio(1f)
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = item.title,
            fontSize = 14.sp,
            fontWeight = FontWeight.Bold,
            color = SpotifyTextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Spacer(Modifier.height(2.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (item.isPinned) {
                Icon(
                    imageVector = Icons.Rounded.PushPin,
                    contentDescription = null,
                    tint = accent,
                    modifier = Modifier.size(12.dp)
                )
                Spacer(Modifier.width(4.dp))
            }
            Text(
                text = item.subtitle,
                fontSize = 12.sp,
                color = SpotifyTextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun LibraryItemArt(item: LibraryDisplayItem, modifier: Modifier) {
    val shape = if (item.isArtist) CircleShape else RoundedCornerShape(12.dp)
    when {
        item.gradient != null && item.icon != null -> {
            Box(
                modifier = modifier
                    .clip(shape)
                    .background(Brush.linearGradient(item.gradient)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = item.icon,
                    contentDescription = item.title,
                    tint = Color.White,
                    modifier = Modifier.size(30.dp)
                )
            }
        }
        item.mosaicUrls != null -> {
            PlaylistMosaicArt(
                urls = item.mosaicUrls,
                shape = shape,
                modifier = modifier
            )
        }
        else -> {
            val upgraded = remember(item.thumbUrl) { upgradeThumbnailUrl(item.thumbUrl, 320) }
            KacpifyArtwork(
                url = upgraded,
                fallbackUrl = item.thumbUrl,
                contentDescription = item.title,
                shape = shape,
                modifier = modifier
            )
        }
    }
}

@Composable
private fun ImportPlaylistGlassDialog(
    repository: MusicRepository,
    onDismiss: () -> Unit,
    onImported: (String) -> Unit
) {
    val accent = LocalKacpifyAccent.current
    val scope = rememberCoroutineScope()
    var urlInput by remember { mutableStateOf("") }
    var isImporting by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    LiquidGlassDialog(onDismiss = { if (!isImporting) onDismiss() }) {
        Text("Import Playlist", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.ExtraBold, color = SpotifyTextPrimary)
        Spacer(Modifier.height(6.dp))
        Text(
            text = "Paste a Spotify or YouTube Music playlist / album link:",
            style = MaterialTheme.typography.bodySmall,
            color = SpotifyTextSecondary
        )
        Spacer(Modifier.height(12.dp))
        OutlinedTextField(
            value = urlInput,
            onValueChange = { urlInput = it; error = null },
            singleLine = true,
            enabled = !isImporting,
            shape = RoundedCornerShape(16.dp),
            placeholder = { Text("https://open.spotify.com/playlist/...", color = SpotifyTextMuted) },
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = accent,
                unfocusedBorderColor = Color.White.copy(alpha = 0.24f),
                focusedTextColor = SpotifyTextPrimary,
                unfocusedTextColor = SpotifyTextPrimary,
                cursorColor = accent
            ),
            modifier = Modifier.fillMaxWidth()
        )
        if (error != null) {
            Spacer(Modifier.height(8.dp))
            Text(error!!, color = SpotifyError, style = MaterialTheme.typography.bodySmall)
        }
        Spacer(Modifier.height(16.dp))
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            TextButton(onClick = onDismiss, enabled = !isImporting) {
                Text("Cancel", color = SpotifyTextSecondary)
            }
            Spacer(Modifier.width(6.dp))
            TextButton(
                enabled = urlInput.isNotBlank() && !isImporting,
                onClick = {
                    scope.launch {
                        isImporting = true
                        error = null
                        try {
                            val imported = repository.importPlaylistByUrl(urlInput)
                            onImported(imported.id)
                        } catch (e: Exception) {
                            error = "Could not load link: ${e.message}"
                        } finally {
                            isImporting = false
                        }
                    }
                }
            ) {
                if (isImporting) {
                    CircularProgressIndicator(color = accent, strokeWidth = 2.dp, modifier = Modifier.size(18.dp))
                } else {
                    Text("Import", color = accent, fontWeight = FontWeight.ExtraBold)
                }
            }
        }
    }
}
