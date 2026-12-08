package com.kacpify.app.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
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
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.NorthWest
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SearchOff
import androidx.compose.material.icons.rounded.Verified
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kacpify.app.data.model.BrowseItem
import com.kacpify.app.data.model.BrowseItemType
import com.kacpify.app.data.model.DefaultGenres
import com.kacpify.app.data.model.SearchFilter
import com.kacpify.app.data.model.SearchResults
import com.kacpify.app.data.model.Track
import com.kacpify.app.data.repository.MusicRepository
import com.kacpify.app.data.spotify.SpotifySession
import com.kacpify.app.ui.components.EmptyOrErrorState
import com.kacpify.app.ui.components.KacpifyArtwork
import com.kacpify.app.ui.components.SpotifyUserAvatar
import com.kacpify.app.ui.components.TrackListShimmer
import com.kacpify.app.ui.components.TrackRow
import com.kacpify.app.ui.components.spotifyBounceClick
import com.kacpify.app.ui.components.staggeredSpringEntrance
import com.kacpify.app.ui.glass.appleGlassSurface
import com.kacpify.app.ui.theme.LocalGlassEnabled
import com.kacpify.app.ui.theme.LocalKacpifyAccent
import com.kacpify.app.ui.theme.LocalKacpifyBackground
import com.kacpify.app.ui.theme.SpotifyPillUnselected
import com.kacpify.app.ui.theme.SpotifyPureBlack
import com.kacpify.app.ui.theme.SpotifySurfaceElevated
import com.kacpify.app.ui.theme.SpotifyTextMuted
import com.kacpify.app.ui.theme.SpotifyTextPrimary
import com.kacpify.app.ui.theme.SpotifyTextSecondary
import com.kacpify.app.ui.theme.rememberKacpifyGlassStyle
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun SearchScreen(
    repository: MusicRepository,
    session: SpotifySession,
    searchHistory: List<String>,
    currentPlayingTrackId: String?,
    likedTrackIds: Set<String>,
    downloadedTrackIds: Set<String>,
    activeDownloads: Map<String, Float>,
    bottomContentPadding: Dp,
    onPlayTrack: (Track, List<Track>, String) -> Unit,
    onOpenBrowseItem: (BrowseItem) -> Unit,
    onOpenProfileDrawer: () -> Unit,
    onTrackMoreClick: (Track) -> Unit
) {
    val scope = rememberCoroutineScope()
    val keyboard = LocalSoftwareKeyboardController.current
    val accent = LocalKacpifyAccent.current
    val bgColor = LocalKacpifyBackground.current
    val glassOn = LocalGlassEnabled.current

    var query by rememberSaveable { mutableStateOf("") }
    var submittedQuery by rememberSaveable { mutableStateOf("") }
    var selectedFilter by rememberSaveable { mutableStateOf(SearchFilter.TOP) }
    var suggestions by remember { mutableStateOf<List<String>>(emptyList()) }
    var results by remember { mutableStateOf<SearchResults?>(null) }
    var isSearching by remember { mutableStateOf(false) }
    var searchError by remember { mutableStateOf<String?>(null) }
    var activeSearchJob by remember { mutableStateOf<Job?>(null) }

    fun executeSearch(q: String, filter: SearchFilter = selectedFilter) {
        val clean = q.trim()
        if (clean.isEmpty()) return
        keyboard?.hide()
        query = clean
        submittedQuery = clean
        selectedFilter = filter
        suggestions = emptyList()
        activeSearchJob?.cancel()
        activeSearchJob = scope.launch {
            isSearching = true
            searchError = null
            try {
                results = repository.search(clean, filter)
            } catch (e: Exception) {
                if (e !is kotlinx.coroutines.CancellationException) {
                    searchError = e.message ?: "Search failed"
                }
            } finally {
                isSearching = false
            }
        }
    }

    LaunchedEffect(query) {
        val clean = query.trim()
        if (clean.isEmpty()) {
            activeSearchJob?.cancel()
            suggestions = emptyList()
            submittedQuery = ""
            results = null
            isSearching = false
            return@LaunchedEffect
        }
        if (clean == submittedQuery) return@LaunchedEffect
        delay(260L)
        suggestions = repository.getSearchSuggestions(clean)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .then(if (glassOn) Modifier else Modifier.background(bgColor))
            .statusBarsPadding()
    ) {
        // Header: User Avatar + Bold Search Title
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            SpotifyUserAvatar(session = session, size = 34.dp, onClick = onOpenProfileDrawer)
            Spacer(Modifier.width(12.dp))
            Text(
                text = "Search",
                fontSize = 27.sp,
                fontWeight = FontWeight.Black,
                color = SpotifyTextPrimary
            )
        }

        // Apple Music Clean Translucent Search Pill
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .height(48.dp)
                .then(
                    if (glassOn) Modifier.appleGlassSurface(cornerRadius = 15.dp, fillAlpha = 0.11f, borderAlpha = 0.22f)
                    else Modifier.clip(RoundedCornerShape(8.dp)).background(Color.White)
                )
                .padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Rounded.Search,
                contentDescription = "Search",
                tint = if (glassOn) accent else Color(0xFF121212),
                modifier = Modifier.size(23.dp)
            )
            Spacer(Modifier.width(10.dp))
            Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                if (query.isEmpty()) {
                    Text(
                        text = "Songs, artists, albums, playlists...",
                        color = if (glassOn) Color.White.copy(alpha = 0.58f) else Color(0xFF535353),
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
                BasicTextField(
                    value = query,
                    onValueChange = { query = it },
                    singleLine = true,
                    textStyle = TextStyle(
                        color = if (glassOn) SpotifyTextPrimary else SpotifyPureBlack,
                        fontSize = 15.5.sp,
                        fontWeight = FontWeight.SemiBold
                    ),
                    cursorBrush = SolidColor(accent),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { executeSearch(query) }),
                    modifier = Modifier.fillMaxWidth()
                )
            }
            AnimatedVisibility(
                visible = query.isNotEmpty(),
                enter = fadeIn() + scaleIn(spring(dampingRatio = 0.55f)),
                exit = fadeOut() + scaleOut()
            ) {
                IconButton(
                    onClick = {
                        query = ""
                        submittedQuery = ""
                        results = null
                        suggestions = emptyList()
                    },
                    modifier = Modifier.size(32.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "Clear",
                        tint = if (glassOn) SpotifyTextPrimary else SpotifyPureBlack,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }

        Spacer(Modifier.height(10.dp))

        // Liquid Glass Filter Chips
        if (submittedQuery.isNotEmpty()) {
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(SearchFilter.entries) { filter ->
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
                            .spotifyBounceClick(scaleDown = 0.94f) {
                                executeSearch(submittedQuery, filter)
                            }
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
            Spacer(Modifier.height(6.dp))
        }

        when {
            query.isNotBlank() && query.trim() != submittedQuery -> {
                LazyColumn(
                    contentPadding = PaddingValues(bottom = bottomContentPadding + 20.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    item {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { executeSearch(query) }
                                .padding(horizontal = 18.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Rounded.Search, contentDescription = null, tint = accent)
                            Spacer(Modifier.width(14.dp))
                            Text(
                                text = "Search \"$query\"",
                                style = MaterialTheme.typography.bodyLarge,
                                color = accent,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                    items(suggestions) { sug ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { executeSearch(sug) }
                                .padding(horizontal = 18.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Rounded.Search, contentDescription = null, tint = SpotifyTextSecondary)
                            Spacer(Modifier.width(14.dp))
                            Text(
                                text = sug,
                                style = MaterialTheme.typography.bodyLarge,
                                color = SpotifyTextPrimary,
                                modifier = Modifier.weight(1f)
                            )
                            Icon(
                                imageVector = Icons.Rounded.NorthWest,
                                contentDescription = null,
                                tint = SpotifyTextMuted,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }

            isSearching -> TrackListShimmer(count = 10)

            searchError != null -> {
                EmptyOrErrorState(
                    title = "Search error",
                    subtitle = searchError ?: "Could not load search results",
                    icon = Icons.Rounded.SearchOff,
                    actionLabel = "Try again",
                    onAction = { executeSearch(submittedQuery, selectedFilter) }
                )
            }

            results != null -> {
                val res = results!!
                if (res.topResult == null && res.sections.isEmpty()) {
                    EmptyOrErrorState(
                        title = "Couldn't find \"${res.query}\"",
                        subtitle = "Try searching again using a different spelling or artist.",
                        icon = Icons.Rounded.SearchOff
                    )
                } else {
                    val allSongTracks = remember(res) {
                        res.sections.flatMap { it.items }.mapNotNull { it.toTrackOrNull() }
                    }
                    LazyColumn(
                        contentPadding = PaddingValues(bottom = bottomContentPadding + 24.dp),
                        modifier = Modifier.fillMaxSize()
                    ) {
                        res.topResult?.let { top ->
                            item(key = "top_result") {
                                TopResultHeroCard(
                                    item = top,
                                    onClick = {
                                        val asTrack = top.toTrackOrNull()
                                        if (asTrack != null && top.type == BrowseItemType.SONG) {
                                            onPlayTrack(asTrack, listOf(asTrack) + allSongTracks, "Search: ${res.query}")
                                        } else {
                                            onOpenBrowseItem(top)
                                        }
                                    }
                                )
                            }
                        }

                        res.sections.forEach { section ->
                            val sectionTracks = section.items.mapNotNull { it.toTrackOrNull() }
                            item(key = "header_${section.title}") {
                                Text(
                                    text = section.title,
                                    fontSize = 19.sp,
                                    fontWeight = FontWeight.Black,
                                    color = SpotifyTextPrimary,
                                    modifier = Modifier.padding(start = 18.dp, end = 18.dp, top = 16.dp, bottom = 6.dp)
                                )
                            }
                            items(section.items, key = { "${section.title}_${it.id}_${it.title}" }) { item ->
                                if (item.type == BrowseItemType.SONG) {
                                    val track = item.toTrackOrNull()
                                    if (track != null) {
                                        TrackRow(
                                            track = track,
                                            isPlaying = track.id == currentPlayingTrackId,
                                            isLiked = track.id in likedTrackIds,
                                            isDownloaded = track.id in downloadedTrackIds,
                                            downloadProgress = activeDownloads[track.id],
                                            onClick = { onPlayTrack(track, sectionTracks, "Search: ${res.query}") },
                                            onMoreClick = { onTrackMoreClick(track) }
                                        )
                                    }
                                } else {
                                    BrowseResultRow(
                                        item = item,
                                        onClick = { onOpenBrowseItem(item) }
                                    )
                                }
                            }
                        }
                    }
                }
            }

            else -> {
                LazyColumn(
                    contentPadding = PaddingValues(bottom = bottomContentPadding + 24.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    if (searchHistory.isNotEmpty()) {
                        item(key = "hist_header") {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 18.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = "Recent searches",
                                    fontSize = 17.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    color = SpotifyTextPrimary
                                )
                                TextButton(onClick = { scope.launch { repository.clearSearchHistory() } }) {
                                    Text("Clear", color = SpotifyTextSecondary)
                                }
                            }
                        }
                        items(searchHistory.take(5), key = { "hist_$it" }) { h ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .animateItem()
                                    .clickable { executeSearch(h) }
                                    .padding(start = 18.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.History,
                                    contentDescription = null,
                                    tint = SpotifyTextSecondary,
                                    modifier = Modifier.size(20.dp)
                                )
                                Spacer(Modifier.width(12.dp))
                                Text(
                                    text = h,
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = SpotifyTextPrimary,
                                    modifier = Modifier.weight(1f)
                                )
                                IconButton(
                                    onClick = { scope.launch { repository.deleteSearchQuery(h) } },
                                    modifier = Modifier.size(32.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Close,
                                        contentDescription = "Delete",
                                        tint = SpotifyTextMuted,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            }
                        }
                        item { Spacer(Modifier.height(10.dp)) }
                    }

                    item(key = "browse_all_hdr") {
                        Text(
                            text = "Browse all",
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Black,
                            color = SpotifyTextPrimary,
                            modifier = Modifier.padding(horizontal = 18.dp, vertical = 10.dp)
                        )
                    }

                    // Liquid Glass Tinted Genre Cards with Tilted Floating Mini-Art & 3D Touch Tilt
                    val genrePairs = DefaultGenres.list.chunked(2)
                    itemsIndexed(genrePairs, key = { idx, _ -> "genre_row_$idx" }) { rowIdx, pair ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .staggeredSpringEntrance(rowIdx.coerceAtMost(6))
                                .padding(horizontal = 16.dp, vertical = 6.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            pair.forEach { genre ->
                                val base = Color(genre.colorHex)
                                val gAccent = Color(genre.accentHex)
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(94.dp)
                                        .clip(RoundedCornerShape(14.dp))
                                        .background(Brush.linearGradient(listOf(base, gAccent)))
                                        .appleGlassSurface(cornerRadius = 14.dp, fillAlpha = 0.04f, borderAlpha = 0.22f, enabled = glassOn)
                                        .spotifyBounceClick(scaleDown = 0.95f) {
                                            executeSearch(genre.searchQuery, SearchFilter.TOP)
                                        }
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .align(Alignment.BottomEnd)
                                            .offset(x = 12.dp, y = 8.dp)
                                            .rotate(24f)
                                            .size(64.dp)
                                            .clip(RoundedCornerShape(10.dp))
                                            .background(gAccent.copy(alpha = 0.85f)),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.MusicNote,
                                            contentDescription = null,
                                            tint = Color.White.copy(alpha = 0.90f),
                                            modifier = Modifier.size(28.dp)
                                        )
                                    }

                                    Text(
                                        text = genre.title,
                                        fontSize = 16.sp,
                                        fontWeight = FontWeight.Black,
                                        color = Color.White,
                                        maxLines = 2,
                                        modifier = Modifier.padding(start = 14.dp, top = 13.dp, end = 48.dp)
                                    )
                                }
                            }
                            if (pair.size == 1) Spacer(Modifier.weight(1f))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TopResultHeroCard(
    item: BrowseItem,
    onClick: () -> Unit
) {
    val glassOn = LocalGlassEnabled.current
    val accent = LocalKacpifyAccent.current

    Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
        Text(
            text = "Top result",
            fontSize = 19.sp,
            fontWeight = FontWeight.Black,
            color = SpotifyTextPrimary,
            modifier = Modifier.padding(bottom = 10.dp)
        )
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .then(
                    if (glassOn) Modifier.appleGlassSurface(cornerRadius = 18.dp, fillAlpha = 0.09f, borderAlpha = 0.22f)
                    else Modifier.clip(RoundedCornerShape(14.dp)).background(SpotifySurfaceElevated)
                )
                .spotifyBounceClick(scaleDown = 0.97f, onClick = onClick)
                .padding(16.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                KacpifyArtwork(
                    url = item.highResThumbnailUrl,
                    fallbackUrl = item.thumbnailUrl,
                    contentDescription = item.title,
                    shape = if (item.type == BrowseItemType.ARTIST) CircleShape else RoundedCornerShape(12.dp),
                    modifier = Modifier.size(84.dp)
                )
                Spacer(Modifier.width(14.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = item.title,
                            fontSize = 20.sp,
                            fontWeight = FontWeight.Black,
                            color = SpotifyTextPrimary,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        if (item.type == BrowseItemType.ARTIST) {
                            Spacer(Modifier.width(5.dp))
                            Icon(
                                imageVector = Icons.Rounded.Verified,
                                contentDescription = "Verified",
                                tint = Color(0xFF3D91F4),
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = item.subtitle.ifBlank { item.type.name.lowercase().replaceFirstChar { it.uppercase() } },
                        style = MaterialTheme.typography.bodyMedium,
                        color = SpotifyTextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(Modifier.width(10.dp))
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .shadow(12.dp, CircleShape, ambientColor = accent, spotColor = accent)
                        .clip(CircleShape)
                        .background(accent),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.PlayArrow,
                        contentDescription = "Play",
                        tint = SpotifyPureBlack,
                        modifier = Modifier.size(28.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun BrowseResultRow(
    item: BrowseItem,
    onClick: () -> Unit
) {
    val isArtist = item.type == BrowseItemType.ARTIST
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .spotifyBounceClick(scaleDown = 0.975f, enable3DTilt = false, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        KacpifyArtwork(
            url = item.highResThumbnailUrl,
            fallbackUrl = item.thumbnailUrl,
            contentDescription = item.title,
            shape = if (isArtist) CircleShape else RoundedCornerShape(8.dp),
            modifier = Modifier.size(52.dp)
        )
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = item.title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = SpotifyTextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                if (isArtist) {
                    Spacer(Modifier.width(4.dp))
                    Icon(
                        imageVector = Icons.Rounded.Verified,
                        contentDescription = "Verified Artist",
                        tint = Color(0xFF3D91F4),
                        modifier = Modifier.size(15.dp)
                    )
                }
            }
            Spacer(Modifier.height(2.dp))
            Text(
                text = item.subtitle.ifBlank { item.type.name.lowercase().replaceFirstChar { it.uppercase() } },
                style = MaterialTheme.typography.bodySmall,
                color = SpotifyTextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
