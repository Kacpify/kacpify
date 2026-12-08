package com.kacpify.app.data.repository

import com.kacpify.app.data.local.KacpifyDao
import com.kacpify.app.data.local.PlaylistEntity
import com.kacpify.app.data.local.PlaylistSummary
import com.kacpify.app.data.local.PlaylistTrackCrossRef
import com.kacpify.app.data.local.SavedCollectionEntity
import com.kacpify.app.data.local.SearchHistoryEntity
import com.kacpify.app.data.local.SettingsStore
import com.kacpify.app.data.local.toEntity
import com.kacpify.app.data.model.ArtistDetail
import com.kacpify.app.data.model.BrowseItem
import com.kacpify.app.data.model.BrowseItemType
import com.kacpify.app.data.model.CollectionDetail
import com.kacpify.app.data.model.HomeSection
import com.kacpify.app.data.model.LyricsResult
import com.kacpify.app.data.model.SearchFilter
import com.kacpify.app.data.model.SearchResults
import com.kacpify.app.data.model.Track
import com.kacpify.app.data.spotify.CollectionSyncOutcome
import com.kacpify.app.data.spotify.FastSyncOutcome
import com.kacpify.app.data.spotify.HarvestedSpotifyData
import com.kacpify.app.data.spotify.RealSpotifyWrappedBundle
import com.kacpify.app.data.spotify.SpotifyApiClient
import com.kacpify.app.data.spotify.SpotifySessionStore
import com.kacpify.app.data.spotify.SpotifySyncEngine
import com.kacpify.app.data.spotify.SpotifySyncState
import com.kacpify.app.data.spotify.SpotifyTimeRange
import com.kacpify.app.data.spotify.ToggleLikeOutcome
import com.kacpify.app.data.ytmusic.InnerTubeClient
import com.kacpify.app.data.ytmusic.InnerTubeParser
import com.kacpify.app.data.ytmusic.LyricsRepository
import com.kacpify.app.data.ytmusic.SpotifyToYtMusicMatcher
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

data class SpotifySyncSummary(
    val playlistsSynced: Int,
    val likedSongsSynced: Int,
    val albumsSynced: Int,
    val artistsSynced: Int
)

data class HomeFeedBundle(
    val quickAccessPlaylists: List<BrowseItem> = emptyList(),
    val sections: List<HomeSection> = emptyList()
)

class MusicRepository(
    private val innerTube: InnerTubeClient,
    private val spotifyApi: SpotifyApiClient,
    private val pathfinder: com.kacpify.app.data.spotify.SpotifyPathfinderClient,
    private val spotifySessionStore: SpotifySessionStore,
    private val spotifySyncEngine: SpotifySyncEngine,
    private val matcher: SpotifyToYtMusicMatcher,
    private val dao: KacpifyDao,
    private val lyricsRepository: LyricsRepository,
    private val settingsStore: SettingsStore
) {
    // ======================== SPOTIFY ACCOUNT SYNC ========================

    private fun isPlaylistCoverUrl(url: String, playlistCover: String? = null): Boolean {
        if (url.isBlank()) return true
        if (!playlistCover.isNullOrBlank() && url == playlistCover) return true
        return url.contains("mosaic.scdn.co") ||
            url.contains("ab67706f") ||
            url.contains("wrapped-images")
    }

    /**
     * Resolves the real individual album artwork for any track missing its own cover
     * (never reusing a playlist's cover!). Uses Spotify's zero-429 oEmbed endpoint.
     */
    suspend fun resolveTrackArtworkUrl(track: Track): String {
        if (!isPlaylistCoverUrl(track.thumbnailUrl)) return track.thumbnailUrl
        val spId = track.spotifyId ?: track.id.takeIf { it.startsWith("sp:") }?.removePrefix("sp:")
        if (!spId.isNullOrBlank()) {
            val fetched = spotifyApi.fetchTrackArtworkOEmbed(spId)
            if (!fetched.isNullOrBlank()) {
                dao.upsertTrackMetadata(track.copy(thumbnailUrl = fetched).toEntity())
                return fetched
            }
        }
        val ytId = track.ytVideoId ?: track.id.takeIf { !it.startsWith("sp:") && it.length == 11 }
        return if (!ytId.isNullOrBlank()) "https://i.ytimg.com/vi/$ytId/hqdefault.jpg" else ""
    }

    suspend fun enrichTracksWithRealCovers(
        tracks: List<Track>,
        playlistCoverUrl: String? = null,
        maxImmediate: Int = 35
    ): List<Track> = coroutineScope {
        if (tracks.isEmpty()) return@coroutineScope tracks
        val semaphore = Semaphore(8)
        tracks.mapIndexed { idx, track ->
            val needsArt = isPlaylistCoverUrl(track.thumbnailUrl, playlistCoverUrl)
            if (!needsArt || idx >= maxImmediate) {
                async { if (needsArt) track.copy(thumbnailUrl = "") else track }
            } else {
                async {
                    semaphore.withPermit {
                        val spId = track.spotifyId ?: track.id.takeIf { it.startsWith("sp:") }?.removePrefix("sp:")
                        val resolved = if (!spId.isNullOrBlank()) {
                            spotifyApi.fetchTrackArtworkOEmbed(spId)
                        } else null
                        if (!resolved.isNullOrBlank()) {
                            val updated = track.copy(thumbnailUrl = resolved)
                            dao.upsertTrackMetadata(updated.toEntity())
                            updated
                        } else {
                            val ytId = track.ytVideoId ?: track.id.takeIf { !it.startsWith("sp:") && it.length == 11 }
                            if (!ytId.isNullOrBlank() && track.thumbnailUrl.isBlank()) {
                                track.copy(thumbnailUrl = "https://i.ytimg.com/vi/$ytId/hqdefault.jpg")
                            } else track.copy(thumbnailUrl = "")
                        }
                    }
                }
            }
        }.awaitAll()
    }

    suspend fun saveHarvestedSpotifyData(data: HarvestedSpotifyData): SpotifySyncSummary {
        val now = System.currentTimeMillis()
        val enrichedLiked = enrichTracksWithRealCovers(data.likedTracks, maxImmediate = 30)
        enrichedLiked.forEachIndexed { idx, track ->
            dao.upsertTrackMetadata(track.toEntity())
            dao.setTrackLiked(track.id, liked = true, likedAt = now - idx * 1000L)
        }
        data.playlists.forEachIndexed { idx, pl ->
            dao.saveCollection(
                SavedCollectionEntity(
                    id = pl.browseId ?: pl.id,
                    title = pl.title,
                    subtitle = pl.subtitle,
                    thumbnailUrl = pl.thumbnailUrl,
                    type = "PLAYLIST",
                    savedAt = now - idx * 1000L
                )
            )
        }
        data.albums.forEachIndexed { idx, alb ->
            dao.saveCollection(
                SavedCollectionEntity(
                    id = alb.browseId ?: alb.id,
                    title = alb.title,
                    subtitle = alb.subtitle,
                    thumbnailUrl = alb.thumbnailUrl,
                    type = "ALBUM",
                    savedAt = now - idx * 1000L
                )
            )
        }
        data.artists.forEachIndexed { idx, art ->
            dao.saveCollection(
                SavedCollectionEntity(
                    id = art.browseId ?: art.id,
                    title = art.title,
                    subtitle = "Artist",
                    thumbnailUrl = art.thumbnailUrl,
                    type = "ARTIST",
                    savedAt = now - idx * 1000L
                )
            )
        }
        return SpotifySyncSummary(
            playlistsSynced = data.playlists.size,
            likedSongsSynced = data.likedTracks.size,
            albumsSynced = data.albums.size,
            artistsSynced = data.artists.size
        )
    }

    suspend fun syncSpotifyLibrary(): SpotifySyncSummary =
        spotifySyncEngine.syncFullLibrary()

    suspend fun syncSpotifyLikesFast(force: Boolean = false, minIntervalMs: Long = 1_500L): FastSyncOutcome? =
        spotifySyncEngine.syncLikedTracksFast(force = force, minIntervalMs = minIntervalMs)

    fun observeSpotifySyncState(): kotlinx.coroutines.flow.StateFlow<SpotifySyncState> =
        spotifySyncEngine.state

    suspend fun flushPendingSpotifyLikes(): Int =
        spotifySyncEngine.flushPendingLikes()

    fun observePendingSpotifyLikeCount(): Flow<Int> =
        dao.observePendingSpotifyLikeCount()

    // ======================== HOME FEED (REAL SPOTIFY + STUDIO YTM) ========================

    suspend fun fetchHomeFeed(): HomeFeedBundle = coroutineScope {
        val session = spotifySessionStore.getCurrent()
        val sections = mutableListOf<HomeSection>()
        val quickPlaylists = mutableListOf<BrowseItem>()

        if (session.isLoggedIn) {
            val saved = dao.getSavedCollectionsOnce()
            val userPlaylists = saved.filter { it.type == "PLAYLIST" }.map {
                BrowseItem(id = it.id, title = it.title, subtitle = it.subtitle, thumbnailUrl = it.thumbnailUrl,
                    type = BrowseItemType.PLAYLIST, browseId = it.id, playlistId = it.id)
            }
            val topArtists = saved.filter { it.type == "ARTIST" }.map {
                BrowseItem(id = it.id, title = it.title, subtitle = "Artist", thumbnailUrl = it.thumbnailUrl,
                    type = BrowseItemType.ARTIST, browseId = it.id, artistId = it.id)
            }
            val newReleases = saved.filter { it.type == "ALBUM" }.map {
                BrowseItem(id = it.id, title = it.title, subtitle = it.subtitle, thumbnailUrl = it.thumbnailUrl,
                    type = BrowseItemType.ALBUM, browseId = it.id, albumId = it.id)
            }
            val recent = emptyList<Track>()
            val topTracks = dao.getLikedTracksOnce(16).map { it.toTrack() }

            quickPlaylists.addAll(userPlaylists.take(6))

            if (recent.isNotEmpty()) {
                sections.add(
                    HomeSection(
                        title = "Jump back in",
                        items = recent.map { it.toBrowseSongItem() },
                        isTrackList = false
                    )
                )
            }
            if (userPlaylists.isNotEmpty()) {
                sections.add(
                    HomeSection(
                        title = "Your playlists",
                        items = userPlaylists,
                        isTrackList = false
                    )
                )
            }
            if (topTracks.isNotEmpty()) {
                sections.add(
                    HomeSection(
                        title = "From your Liked Songs",
                        items = topTracks.map { it.toBrowseSongItem() },
                        isTrackList = true
                    )
                )
            }
            if (topArtists.isNotEmpty()) {
                sections.add(
                    HomeSection(
                        title = "Your favorite artists",
                        items = topArtists,
                        isTrackList = false
                    )
                )
            }
            if (newReleases.isNotEmpty()) {
                sections.add(
                    HomeSection(
                        title = "Your albums",
                        items = newReleases,
                        isTrackList = false
                    )
                )
            }
        }

        // Supplement with clean official YouTube Music albums/playlists/songs (NO music videos!)
        val ytmHomeDef = async {
            runCatching {
                InnerTubeParser.parseHomeSections(innerTube.browse("FEmusic_home"), excludeVideoShelves = true)
            }.getOrDefault(emptyList())
        }
        val ytmExploreDef = async {
            runCatching {
                InnerTubeParser.parseHomeSections(innerTube.browse("FEmusic_explore"), excludeVideoShelves = true)
            }.getOrDefault(emptyList())
        }

        val seenTitles = sections.map { it.title.lowercase() }.toMutableSet()
        for (sec in ytmHomeDef.await() + ytmExploreDef.await()) {
            val key = sec.title.lowercase()
            if (seenTitles.add(key) && sec.items.isNotEmpty()) {
                sections.add(sec)
            }
        }

        HomeFeedBundle(
            quickAccessPlaylists = quickPlaylists,
            sections = sections
        )
    }

    // ======================== SEARCH (REAL SPOTIFY FIRST -> YTM SONGS FALLBACK) ========================

    suspend fun search(query: String, filter: SearchFilter = SearchFilter.TOP): SearchResults {
        val clean = query.trim()
        if (clean.isEmpty()) return SearchResults(query = "", filter = filter)
        dao.saveSearchQuery(SearchHistoryEntity(query = clean, timestamp = System.currentTimeMillis()))

        // Fallback to YouTube Music (strictly excluding music videos!)
        val effectiveFilter = if (filter == SearchFilter.TOP) SearchFilter.SONGS else filter
        val json = innerTube.search(query = clean, params = effectiveFilter.params)
        return InnerTubeParser.parseSearchResults(json, clean, filter, excludeVideos = true)
    }

    suspend fun getSearchSuggestions(input: String): List<String> {
        val clean = input.trim()
        if (clean.isEmpty()) return emptyList()
        return runCatching {
            InnerTubeParser.parseSearchSuggestions(innerTube.getSearchSuggestions(clean))
        }.getOrDefault(emptyList())
    }

    // ======================== ALBUM / PLAYLIST / ARTIST DETAIL ========================

    suspend fun fetchCollectionDetail(browseId: String): CollectionDetail {
        val raw = when {
            browseId.startsWith(SpotifyApiClient.SPOTIFY_PLAYLIST_PREFIX) -> {
                val spId = browseId.removePrefix(SpotifyApiClient.SPOTIFY_PLAYLIST_PREFIX)
                runCatching { pathfinder.fetchPlaylist(spId, browseId) }.getOrNull()
                    ?.takeIf { it.tracks.isNotEmpty() }
                    ?: spotifyApi.fetchPlaylistDetail(browseId)
            }
            browseId.startsWith(SpotifyApiClient.SPOTIFY_ALBUM_PREFIX) -> {
                spotifyApi.fetchAlbumDetail(browseId)
            }
            else -> {
                val normalizedId = if (
                    !browseId.startsWith("MPREb_") &&
                    !browseId.startsWith("VL") &&
                    (browseId.startsWith("PL") || browseId.startsWith("RDCLAK") || browseId.startsWith("OLAK"))
                ) {
                    "VL$browseId"
                } else {
                    browseId
                }
                val json = innerTube.browse(browseId = normalizedId)
                InnerTubeParser.parseCollectionDetail(json, normalizedId)
            }
        }
        return if (!raw.isAlbum && raw.tracks.isNotEmpty()) {
            val enriched = enrichTracksWithRealCovers(
                tracks = raw.tracks,
                playlistCoverUrl = raw.thumbnailUrl,
                maxImmediate = 12
            )
            raw.copy(tracks = enriched)
        } else raw
    }

    suspend fun fetchArtistDetail(browseId: String): ArtistDetail {
        val raw = if (browseId.startsWith(SpotifyApiClient.SPOTIFY_ARTIST_PREFIX)) {
            spotifyApi.fetchArtistDetail(browseId)
        } else {
            val json = innerTube.browse(browseId = browseId)
            InnerTubeParser.parseArtistDetail(json, browseId)
        }
        return if (raw.topSongs.isNotEmpty()) {
            val enriched = enrichTracksWithRealCovers(raw.topSongs, maxImmediate = 20)
            raw.copy(topSongs = enriched)
        } else raw
    }

    suspend fun fetchRadioTracks(seedTrack: Track): List<Track> {
        return runCatching {
            val settings = settingsStore.getCurrent()
            val ytId = matcher.resolveYtVideoId(seedTrack, strictStudioOnly = settings.strictOfficialSongs)
            val json = innerTube.next(videoId = ytId, playlistId = "RDAMVM$ytId")
            val tracks = InnerTubeParser.parseWatchNextRadio(json)
            if (settings.strictOfficialSongs) {
                val atvOnly = tracks.filter {
                    it.musicVideoType == null || it.musicVideoType == "MUSIC_VIDEO_TYPE_ATV"
                }
                atvOnly.ifEmpty { tracks }
            } else tracks
        }.getOrDefault(emptyList())
    }

    suspend fun fetchSingleTrackInfo(videoId: String): Track? {
        return runCatching {
            val json = innerTube.next(videoId = videoId, playlistId = "RDAMVM$videoId")
            val radio = InnerTubeParser.parseWatchNextRadio(json)
            radio.firstOrNull { it.id == videoId } ?: radio.firstOrNull()
        }.getOrNull()
    }

    suspend fun fetchLyrics(track: Track): LyricsResult = lyricsRepository.getLyrics(track)

    // ======================== LOCAL LIBRARY & ROOM ========================

    fun observeLikedTracks(): Flow<List<Track>> =
        dao.observeLikedTracks().map { list -> list.map { it.toTrack() } }

    fun observeLikedTrackIds(): Flow<Set<String>> =
        dao.observeLikedTrackKeys().map { rows ->
            val set = HashSet<String>(rows.size * 2)
            for (r in rows) {
                set.add(r.id)
                r.ytVideoId?.takeIf { it.isNotBlank() }?.let { set.add(it) }
                r.spotifyId?.takeIf { it.isNotBlank() }?.let { set.add("${SpotifyApiClient.SPOTIFY_TRACK_PREFIX}$it") }
            }
            set
        }

    fun observeRecentlyPlayed(limit: Int = 30): Flow<List<Track>> =
        dao.observeRecentlyPlayed(limit).map { list -> list.map { it.toTrack() } }

    fun observeMostPlayedTracks(limit: Int = 25): Flow<List<Track>> =
        dao.observeMostPlayedTracks(limit).map { list -> list.map { it.toTrack() } }

    fun observeTotalPlayCount(): Flow<Int> = dao.observeTotalPlayCount()

    fun observeTotalListeningMs(): Flow<Long> = dao.observeTotalListeningMs()

    suspend fun repairBrokenArtworkCache() {
        dao.repairPlaylistArtworkUrls()
    }

    suspend fun createWrappedPlaylist(tracks: List<Track>): Long {
        val plId = createPlaylist("Your Top Songs 2026", "Generated by Kacpify 2026 Wrapped")
        tracks.forEach { addTrackToPlaylist(plId, it) }
        return plId
    }

    /**
     * Creates a real Spotify Wrapped playlist synced straight to the user's Spotify account
     * (returns `sp_pl:<id>`), falling back to a local playlist ID if offline.
     */
    suspend fun createWrappedSpotifyPlaylist(tracks: List<Track>, title: String = "Your Top Songs 2026"): String? =
        spotifySyncEngine.createSpotifyPlaylist(
            name = title,
            description = "Generated from your real Spotify top tracks via Kacpify",
            initialTracks = tracks
        )

    suspend fun createSpotifyPlaylist(
        name: String,
        description: String = "",
        initialTracks: List<Track> = emptyList(),
        queueIfOffline: Boolean = true
    ): String? = spotifySyncEngine.createSpotifyPlaylist(name, description, initialTracks, queueIfOffline)

    suspend fun addTrackToSpotifyPlaylist(spotifyPlaylistId: String, track: Track): Boolean =
        spotifySyncEngine.addTrackToSpotifyPlaylist(spotifyPlaylistId, track)

    suspend fun removeTrackFromSpotifyPlaylist(
        spotifyPlaylistId: String,
        track: Track,
        itemUid: String? = null
    ): Boolean = spotifySyncEngine.removeTrackFromSpotifyPlaylist(spotifyPlaylistId, track, itemUid)

    suspend fun renameSpotifyPlaylist(spotifyPlaylistId: String, name: String, description: String? = null): Boolean =
        spotifySyncEngine.renameSpotifyPlaylist(spotifyPlaylistId, name, description)

    suspend fun reorderSpotifyPlaylistTrack(
        spotifyPlaylistId: String,
        itemUid: String,
        beforeUid: String? = null,
        afterUid: String? = null
    ): Boolean = spotifySyncEngine.reorderSpotifyPlaylistTrack(spotifyPlaylistId, itemUid, beforeUid, afterUid)

    suspend fun deleteOrUnfollowSpotifyPlaylist(spotifyPlaylistId: String): Boolean =
        spotifySyncEngine.deleteOrUnfollowSpotifyPlaylist(spotifyPlaylistId)

    suspend fun removeDuplicateTracksFromSpotifyPlaylist(spotifyPlaylistId: String): Int =
        spotifySyncEngine.removeDuplicateTracksFromSpotifyPlaylist(spotifyPlaylistId)

    suspend fun duplicateCollectionToSpotify(title: String, tracks: List<Track>): String? =
        spotifySyncEngine.createSpotifyPlaylist(
            name = "$title (Copy)",
            description = "Copied via Kacpify 2.0",
            initialTracks = tracks
        )

    suspend fun migrateLegacyLocalPlaylistToSpotify(localPlaylistId: Long): String? =
        spotifySyncEngine.migrateLegacyLocalPlaylistToSpotify(localPlaylistId)

    suspend fun migrateAllLegacyLocalPlaylistsToSpotify(): Int =
        spotifySyncEngine.migrateAllLegacyLocalPlaylistsToSpotify()

    suspend fun flushAllPendingSpotifySync(): Int =
        spotifySyncEngine.flushPendingLikes() + spotifySyncEngine.flushPendingMutations()

    fun observePendingSpotifyMutationCount(): Flow<Int> =
        dao.observePendingMutationCount()

    val activeSpclientHost: String
        get() = spotifySyncEngine.activeSpclientHost

    suspend fun fetchRealSpotifyWrapped(timeRange: SpotifyTimeRange = SpotifyTimeRange.LONG_TERM): RealSpotifyWrappedBundle =
        spotifySyncEngine.fetchRealSpotifyWrapped(timeRange)

    fun observeDownloadedTracks(): Flow<List<Track>> =
        dao.observeDownloadedTracks().map { list -> list.map { it.toTrack() } }

    fun observeDownloadedTrackIds(): Flow<Set<String>> =
        dao.observeDownloadedTrackIds().map { it.toSet() }

    fun observeSearchHistory(): Flow<List<String>> =
        dao.observeSearchHistory().map { list -> list.map { it.query } }

    fun observeSavedCollections(): Flow<List<SavedCollectionEntity>> =
        dao.observeSavedCollections()

    fun observeIsCollectionSaved(id: String): Flow<Boolean> =
        dao.observeIsCollectionSaved(id)

    fun observePlaylists(): Flow<List<PlaylistSummary>> =
        dao.observePlaylists().map { playlists ->
            playlists.map { pl ->
                PlaylistSummary(
                    id = pl.id,
                    name = pl.name,
                    description = pl.description,
                    trackCount = dao.getPlaylistTrackCount(pl.id),
                    coverUrls = dao.getPlaylistThumbnails(pl.id)
                )
            }
        }

    fun observeLocalPlaylist(playlistId: Long): Flow<PlaylistEntity?> =
        dao.observePlaylist(playlistId)

    fun observeLocalPlaylistTracks(playlistId: Long): Flow<List<Track>> =
        dao.observePlaylistTracks(playlistId).map { list -> list.map { it.toTrack() } }

    suspend fun upsertTracks(tracks: List<Track>) {
        tracks.forEach { dao.upsertTrackMetadata(it.toEntity()) }
    }

    suspend fun getTracksByIds(ids: List<String>): List<Track> =
        ids.mapNotNull { id -> dao.getTrackById(id)?.toTrack() }

    suspend fun toggleLikeWithSync(track: Track): ToggleLikeOutcome =
        spotifySyncEngine.toggleLikeAndSync(track)

    suspend fun toggleLike(track: Track): Boolean =
        spotifySyncEngine.toggleLikeAndSync(track).isLiked

    suspend fun recordTrackPlayed(track: Track) {
        dao.upsertTrackMetadata(track.toEntity())
        dao.recordPlay(track.id, System.currentTimeMillis())
    }

    suspend fun createPlaylist(name: String, description: String = ""): Long {
        return dao.createPlaylist(
            PlaylistEntity(name = name.trim(), description = description.trim())
        )
    }

    suspend fun deletePlaylist(playlistId: Long) = dao.deletePlaylist(playlistId)

    suspend fun renamePlaylist(playlistId: Long, name: String, description: String = "") =
        dao.renamePlaylist(playlistId, name.trim(), description.trim())

    suspend fun addTrackToPlaylist(playlistId: Long, track: Track) {
        dao.upsertTrackMetadata(track.toEntity())
        val nextPos = dao.getMaxPlaylistPosition(playlistId) + 1
        dao.addTrackToPlaylist(
            PlaylistTrackCrossRef(
                playlistId = playlistId,
                trackId = track.id,
                position = nextPos
            )
        )
    }

    suspend fun removeTrackFromPlaylist(playlistId: Long, trackId: String) {
        dao.removeTrackFromPlaylist(playlistId, trackId)
    }

    suspend fun toggleSaveCollection(
        id: String,
        title: String,
        subtitle: String,
        thumbnailUrl: String,
        type: String,
        currentlySaved: Boolean
    ): CollectionSyncOutcome = spotifySyncEngine.toggleSaveCollectionAndSync(
        id = id,
        title = title,
        subtitle = subtitle,
        thumbnailUrl = thumbnailUrl,
        type = type,
        currentlySaved = currentlySaved
    )

    suspend fun importPlaylistByUrl(urlOrId: String): CollectionDetail {
        val trimmed = urlOrId.trim()
        // Support Spotify playlist URLs (https://open.spotify.com/playlist/...) AND YouTube Music URLs!
        val spPlaylistMatch = Regex("""open\.spotify\.com/playlist/([A-Za-z0-9]+)""").find(trimmed)
        val spAlbumMatch = Regex("""open\.spotify\.com/album/([A-Za-z0-9]+)""").find(trimmed)
        val browseId = when {
            spPlaylistMatch != null -> "${SpotifyApiClient.SPOTIFY_PLAYLIST_PREFIX}${spPlaylistMatch.groupValues[1]}"
            spAlbumMatch != null -> "${SpotifyApiClient.SPOTIFY_ALBUM_PREFIX}${spAlbumMatch.groupValues[1]}"
            else -> {
                val listParam = Regex("""[?&]list=([A-Za-z0-9_-]+)""").find(trimmed)?.groupValues?.get(1)
                when {
                    listParam != null -> if (listParam.startsWith("VL")) listParam else "VL$listParam"
                    trimmed.startsWith("VL") || trimmed.startsWith("MPREb_") -> trimmed
                    else -> "VL$trimmed"
                }
            }
        }
        val detail = fetchCollectionDetail(browseId)
        toggleSaveCollection(
            id = detail.id,
            title = detail.title,
            subtitle = detail.subtitle.ifBlank { "${detail.tracks.size} songs" },
            thumbnailUrl = detail.thumbnailUrl,
            type = if (detail.isAlbum) "ALBUM" else "PLAYLIST",
            currentlySaved = false
        )
        return detail
    }

    suspend fun deleteSearchQuery(query: String) = dao.deleteSearchQuery(query)
    suspend fun clearSearchHistory() = dao.clearSearchHistory()
    suspend fun clearPlayHistory() = dao.clearPlayHistory()
    suspend fun clearStudioMatchCache() = dao.clearTrackMatches()

    private fun Track.toBrowseSongItem(): BrowseItem = BrowseItem(
        id = id,
        title = title,
        subtitle = artist,
        thumbnailUrl = thumbnailUrl,
        type = BrowseItemType.SONG,
        videoId = ytVideoId,
        artistId = artistId,
        albumId = albumId,
        durationMs = durationMs,
        isExplicit = isExplicit,
        spotifyId = spotifyId,
        isrc = isrc,
        musicVideoType = musicVideoType
    )
}
