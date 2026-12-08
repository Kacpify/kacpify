package com.kacpify.app.data.spotify

import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.kacpify.app.data.model.ArtistDetail
import com.kacpify.app.data.model.BrowseItem
import com.kacpify.app.data.model.BrowseItemType
import com.kacpify.app.data.model.CollectionDetail
import com.kacpify.app.data.model.HomeSection
import com.kacpify.app.data.model.SearchFilter
import com.kacpify.app.data.model.SearchResults
import com.kacpify.app.data.model.SearchSection
import com.kacpify.app.data.model.Track
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException

class SpotifyUnauthorizedException : IOException("Spotify access token expired (HTTP 401)")
class SpotifyRateLimitedException : IOException("Spotify API rate limited (HTTP 429)")

data class SpotifyProfile(
    val id: String,
    val displayName: String,
    val email: String,
    val avatarUrl: String,
    val country: String,
    val product: String
)

class SpotifyApiClient(
    private val httpClient: OkHttpClient,
    private val sessionStore: SpotifySessionStore
) {
    companion object {
        const val API_BASE = "https://api.spotify.com/v1"
        const val EMBED_BASE = "https://open.spotify.com/embed"
        const val SPOTIFY_TRACK_PREFIX = "sp:"
        const val SPOTIFY_ALBUM_PREFIX = "sp_alb:"
        const val SPOTIFY_PLAYLIST_PREFIX = "sp_pl:"
        const val SPOTIFY_ARTIST_PREFIX = "sp_art:"

        private const val WEB_PLAYER_UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/134.0.0.0 Safari/537.36"
    }

    private val _tokenRefreshNeeded = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val tokenRefreshNeeded: SharedFlow<Unit> = _tokenRefreshNeeded.asSharedFlow()

    // Circuit breaker: if api.spotify.com/v1 returns 429 for web-player tokens, don't keep hammering it
    @Volatile
    private var apiV1CooldownUntilMs: Long = 0L

    private val trackArtworkCache = java.util.concurrent.ConcurrentHashMap<String, String>()

    /**
     * Fetches the REAL individual album artwork for any Spotify track ID via Spotify's
     * zero-auth, zero-rate-limit public oEmbed endpoint!
     */
    suspend fun fetchTrackArtworkOEmbed(spotifyTrackId: String): String? = withContext(Dispatchers.IO) {
        val cleanId = spotifyTrackId.removePrefix(SPOTIFY_TRACK_PREFIX).trim()
        if (cleanId.isBlank()) return@withContext null
        trackArtworkCache[cleanId]?.let { return@withContext it }

        runCatching {
            val url = "https://open.spotify.com/oembed?url=https://open.spotify.com/track/$cleanId"
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", WEB_PLAYER_UA)
                .get()
                .build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@runCatching null
                val raw = resp.body?.string().orEmpty()
                val thumb = JsonParser.parseString(raw).asJsonObject.str("thumbnail_url")
                    ?.takeIf { it.isNotBlank() }
                if (thumb != null) trackArtworkCache[cleanId] = thumb
                thumb
            }
        }.getOrNull()
    }

    private fun isApiV1InCooldown(): Boolean = System.currentTimeMillis() < apiV1CooldownUntilMs

    suspend fun fetchProfileWithTokenOrNull(accessToken: String, clientToken: String? = null): SpotifyProfile? =
        withContext(Dispatchers.IO) {
            if (isApiV1InCooldown()) return@withContext null
            runCatching {
                val json = executeGet("$API_BASE/me", accessToken, clientToken)
                val id = json.str("id").orEmpty()
                val name = json.str("display_name")?.takeIf { it.isNotBlank() } ?: id.ifBlank { "Spotify User" }
                val email = json.str("email").orEmpty()
                val avatar = json.arr("images")?.bestSpotifyImage().orEmpty()
                val country = json.str("country").orEmpty().ifBlank { "US" }
                val product = json.str("product").orEmpty().ifBlank { "free" }
                SpotifyProfile(id, name, email, avatar, country, product)
            }.getOrNull()
        }

    suspend fun fetchUserPlaylists(limit: Int = 50): List<BrowseItem> = withContext(Dispatchers.IO) {
        if (isApiV1InCooldown()) return@withContext emptyList()
        val json = authedGet("$API_BASE/me/playlists?limit=$limit")
        val items = json.arr("items") ?: return@withContext emptyList()
        items.mapNotNull { el -> el.asObjOrNull()?.let(::parsePlaylistItem) }
    }

    suspend fun fetchLikedTracks(limit: Int = 50, offset: Int = 0): List<Track> = withContext(Dispatchers.IO) {
        if (isApiV1InCooldown()) return@withContext emptyList()
        val json = authedGet("$API_BASE/me/tracks?limit=$limit&offset=$offset")
        val items = json.arr("items") ?: return@withContext emptyList()
        items.mapNotNull { el -> el.asObjOrNull()?.obj("track")?.let(::parseTrackObject) }
    }

    suspend fun fetchAllLikedTracksFallback(maxTracks: Int = 1000): List<Track>? = withContext(Dispatchers.IO) {
        if (isApiV1InCooldown()) return@withContext null
        runCatching {
            val all = LinkedHashMap<String, Track>()
            var offset = 0
            var total = Int.MAX_VALUE
            while (offset < total && all.size < maxTracks) {
                val json = authedGet("$API_BASE/me/tracks?limit=50&offset=$offset")
                total = json.get("total")?.takeIf { !it.isJsonNull }?.asInt ?: 0
                val items = json.arr("items") ?: break
                if (items.size() == 0) break
                for (el in items) {
                    el.asObjOrNull()?.obj("track")?.let(::parseTrackObject)?.let { t ->
                        all.putIfAbsent(t.id, t)
                    }
                }
                offset += 50
            }
            all.values.toList()
        }.getOrNull()
    }

    suspend fun searchTracks(query: String, limit: Int = 6): List<Track> = withContext(Dispatchers.IO) {
        if (isApiV1InCooldown()) return@withContext emptyList()
        runCatching {
            val url = "$API_BASE/search".toHttpUrl().newBuilder()
                .addQueryParameter("q", query)
                .addQueryParameter("type", "track")
                .addQueryParameter("limit", limit.toString())
                .build()
                .toString()
            val json = authedGet(url)
            json.obj("tracks")?.arr("items")
                ?.mapNotNull { el -> el.asObjOrNull()?.let(::parseTrackObject) }
                .orEmpty()
        }.getOrDefault(emptyList())
    }

    suspend fun fetchSavedAlbums(limit: Int = 30): List<BrowseItem> = withContext(Dispatchers.IO) {
        if (isApiV1InCooldown()) return@withContext emptyList()
        val json = authedGet("$API_BASE/me/albums?limit=$limit")
        val items = json.arr("items") ?: return@withContext emptyList()
        items.mapNotNull { el -> el.asObjOrNull()?.obj("album")?.let(::parseAlbumItem) }
    }

    suspend fun fetchFollowedArtists(limit: Int = 30): List<BrowseItem> = withContext(Dispatchers.IO) {
        if (isApiV1InCooldown()) return@withContext emptyList()
        val json = authedGet("$API_BASE/me/following?type=artist&limit=$limit")
        val items = json.obj("artists")?.arr("items") ?: return@withContext emptyList()
        items.mapNotNull { el -> el.asObjOrNull()?.let(::parseArtistItem) }
    }

    suspend fun fetchRecentlyPlayed(limit: Int = 25): List<Track> = withContext(Dispatchers.IO) {
        if (isApiV1InCooldown()) return@withContext emptyList()
        val json = authedGet("$API_BASE/me/player/recently-played?limit=$limit")
        val items = json.arr("items") ?: return@withContext emptyList()
        val seen = HashSet<String>()
        items.mapNotNull { el ->
            val track = el.asObjOrNull()?.obj("track")?.let(::parseTrackObject) ?: return@mapNotNull null
            if (seen.add(track.id)) track else null
        }
    }

    suspend fun fetchTopTracks(limit: Int = 25, timeRange: String = "long_term"): List<Track> = withContext(Dispatchers.IO) {
        if (isApiV1InCooldown()) return@withContext emptyList()
        runCatching {
            val json = authedGet("$API_BASE/me/top/tracks?limit=$limit&time_range=$timeRange")
            val items = json.arr("items") ?: return@runCatching emptyList()
            items.mapNotNull { el -> el.asObjOrNull()?.let(::parseTrackObject) }
        }.getOrDefault(emptyList())
    }

    suspend fun fetchTopArtists(limit: Int = 15, timeRange: String = "long_term"): List<BrowseItem> = withContext(Dispatchers.IO) {
        if (isApiV1InCooldown()) return@withContext emptyList()
        runCatching {
            val json = authedGet("$API_BASE/me/top/artists?limit=$limit&time_range=$timeRange")
            val items = json.arr("items") ?: return@runCatching emptyList()
            items.mapNotNull { el -> el.asObjOrNull()?.let(::parseArtistItem) }
        }.getOrDefault(emptyList())
    }

    suspend fun fetchTopArtistsDetailed(limit: Int = 15, timeRange: String = "long_term"): List<SpotifyTopArtist> =
        withContext(Dispatchers.IO) {
            if (isApiV1InCooldown()) return@withContext emptyList()
            runCatching {
                val json = authedGet("$API_BASE/me/top/artists?limit=$limit&time_range=$timeRange")
                val items = json.arr("items") ?: return@runCatching emptyList()
                items.mapNotNull { el ->
                    val obj = el.asObjOrNull() ?: return@mapNotNull null
                    val id = obj.str("id")?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                    val name = obj.str("name")?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                    val avatar = obj.arr("images")?.bestSpotifyImage().orEmpty()
                    val genres = obj.arr("genres")?.mapNotNull { g ->
                        g.takeIf { it.isJsonPrimitive }?.asString?.takeIf { it.isNotBlank() }
                    }.orEmpty()
                    SpotifyTopArtist(
                        id = "$SPOTIFY_ARTIST_PREFIX$id",
                        spotifyId = id,
                        name = name,
                        avatarUrl = avatar,
                        genres = genres
                    )
                }
            }.getOrDefault(emptyList())
        }

    suspend fun fetchNewReleases(limit: Int = 20): List<BrowseItem> = withContext(Dispatchers.IO) {
        if (isApiV1InCooldown()) return@withContext emptyList()
        val json = authedGet("$API_BASE/browse/new-releases?limit=$limit")
        val items = json.obj("albums")?.arr("items") ?: return@withContext emptyList()
        items.mapNotNull { el -> el.asObjOrNull()?.let(::parseAlbumItem) }
    }

    suspend fun search(query: String, filter: SearchFilter): SearchResults? = withContext(Dispatchers.IO) {
        if (isApiV1InCooldown()) return@withContext null
        val typeParam = when (filter) {
            SearchFilter.TOP -> "track,artist,album,playlist"
            SearchFilter.SONGS -> "track"
            SearchFilter.ARTISTS -> "artist"
            SearchFilter.ALBUMS -> "album"
            SearchFilter.PLAYLISTS -> "playlist"
        }
        val limit = if (filter == SearchFilter.TOP) 10 else 25
        val url = "$API_BASE/search".toHttpUrl().newBuilder()
            .addQueryParameter("q", query)
            .addQueryParameter("type", typeParam)
            .addQueryParameter("limit", limit.toString())
            .build()
            .toString()

        val json = authedGet(url)
        val sections = mutableListOf<SearchSection>()

        val tracks = json.obj("tracks")?.arr("items")?.mapNotNull { el ->
            el.asObjOrNull()?.let(::parseTrackObject)?.toBrowseItem()
        }.orEmpty()
        val artists = json.obj("artists")?.arr("items")?.mapNotNull { el ->
            el.asObjOrNull()?.let(::parseArtistItem)
        }.orEmpty()
        val albums = json.obj("albums")?.arr("items")?.mapNotNull { el ->
            el.asObjOrNull()?.let(::parseAlbumItem)
        }.orEmpty()
        val playlists = json.obj("playlists")?.arr("items")?.mapNotNull { el ->
            el.asObjOrNull()?.let(::parsePlaylistItem)
        }.orEmpty()

        val topResult: BrowseItem? = if (filter == SearchFilter.TOP) {
            val qLower = query.trim().lowercase()
            artists.firstOrNull { it.title.lowercase() == qLower }
                ?: tracks.firstOrNull()
                ?: artists.firstOrNull()
                ?: albums.firstOrNull()
                ?: playlists.firstOrNull()
        } else null

        if (tracks.isNotEmpty()) sections.add(SearchSection("Songs", tracks))
        if (artists.isNotEmpty()) sections.add(SearchSection("Artists", artists))
        if (albums.isNotEmpty()) sections.add(SearchSection("Albums", albums))
        if (playlists.isNotEmpty()) sections.add(SearchSection("Playlists", playlists))

        SearchResults(query = query, filter = filter, topResult = topResult, sections = sections)
    }

    /**
     * Fetches Spotify Playlist details with ZERO-429 fallback via open.spotify.com/embed/playlist/{id}!
     */
    suspend fun fetchPlaylistDetail(rawPlaylistId: String): CollectionDetail = withContext(Dispatchers.IO) {
        val spId = rawPlaylistId.removePrefix(SPOTIFY_PLAYLIST_PREFIX)
        val canonicalId = "$SPOTIFY_PLAYLIST_PREFIX$spId"

        // 1. Try public zero-rate-limit Spotify embed endpoint first if v1 API is rate-limited
        if (!isApiV1InCooldown()) {
            val fromV1 = runCatching { fetchPlaylistDetailViaV1(spId, canonicalId) }.getOrNull()
            if (fromV1 != null && fromV1.tracks.isNotEmpty()) return@withContext fromV1
        }

        val embedHtml = fetchEmbedHtml("$EMBED_BASE/playlist/$spId")
        SpotifyPathfinderParser.parseEmbedCollectionHtml(embedHtml, canonicalId, isAlbum = false)
            ?: throw IOException("Could not load Spotify playlist $spId (may be private)")
    }

    /**
     * Fetches Spotify Album details with ZERO-429 fallback via open.spotify.com/embed/album/{id}!
     */
    suspend fun fetchAlbumDetail(rawAlbumId: String): CollectionDetail = withContext(Dispatchers.IO) {
        val spId = rawAlbumId.removePrefix(SPOTIFY_ALBUM_PREFIX)
        val canonicalId = "$SPOTIFY_ALBUM_PREFIX$spId"

        if (!isApiV1InCooldown()) {
            val fromV1 = runCatching { fetchAlbumDetailViaV1(spId, canonicalId) }.getOrNull()
            if (fromV1 != null && fromV1.tracks.isNotEmpty()) return@withContext fromV1
        }

        val embedHtml = fetchEmbedHtml("$EMBED_BASE/album/$spId")
        SpotifyPathfinderParser.parseEmbedCollectionHtml(embedHtml, canonicalId, isAlbum = true)
            ?: throw IOException("Could not load Spotify album $spId")
    }

    /**
     * Fetches Spotify Artist details with ZERO-429 fallback via open.spotify.com/embed/artist/{id}!
     */
    suspend fun fetchArtistDetail(rawArtistId: String): ArtistDetail = withContext(Dispatchers.IO) {
        val spId = rawArtistId.removePrefix(SPOTIFY_ARTIST_PREFIX)
        val canonicalId = "$SPOTIFY_ARTIST_PREFIX$spId"

        if (!isApiV1InCooldown()) {
            val fromV1 = runCatching { fetchArtistDetailViaV1(spId, canonicalId) }.getOrNull()
            if (fromV1 != null && fromV1.topSongs.isNotEmpty()) return@withContext fromV1
        }

        val embedHtml = fetchEmbedHtml("$EMBED_BASE/artist/$spId")
        SpotifyPathfinderParser.parseEmbedArtistHtml(embedHtml, canonicalId)
            ?: throw IOException("Could not load Spotify artist $spId")
    }

    private suspend fun fetchPlaylistDetailViaV1(spId: String, canonicalId: String): CollectionDetail {
        val json = authedGet("$API_BASE/playlists/$spId")
        val name = json.str("name").orEmpty().ifBlank { "Playlist" }
        val desc = json.str("description")?.replace(Regex("<[^>]*>"), "")?.takeIf { it.isNotBlank() }
        val ownerName = json.obj("owner")?.str("display_name") ?: "Spotify"
        val thumb = json.arr("images")?.bestSpotifyImage().orEmpty()
        val tracksObj = json.obj("tracks")
        val total = tracksObj?.get("total")?.asInt ?: 0
        val tracks = tracksObj?.arr("items")?.mapNotNull { el ->
            el.asObjOrNull()?.obj("track")?.let(::parseTrackObject)
        }.orEmpty()

        return CollectionDetail(
            id = canonicalId,
            title = name,
            subtitle = "Playlist • ${if (total > 0) total else tracks.size} songs",
            description = desc,
            artistName = ownerName,
            thumbnailUrl = thumb,
            isAlbum = false,
            tracks = tracks
        )
    }

    private suspend fun fetchAlbumDetailViaV1(spId: String, canonicalId: String): CollectionDetail {
        val json = authedGet("$API_BASE/albums/$spId")
        val name = json.str("name").orEmpty().ifBlank { "Album" }
        val thumb = json.arr("images")?.bestSpotifyImage().orEmpty()
        val year = json.str("release_date")?.take(4)?.takeIf { it.length == 4 }
        val albumType = json.str("album_type")?.replaceFirstChar { it.uppercase() } ?: "Album"
        val artistsArr = json.arr("artists")
        val artistName = artistsArr?.artistNames().orEmpty()
        val artistId = artistsArr?.firstObj()?.str("id")?.let { "$SPOTIFY_ARTIST_PREFIX$it" }

        val tracks = json.obj("tracks")?.arr("items")?.mapNotNull { el ->
            val obj = el.asObjOrNull() ?: return@mapNotNull null
            val tid = obj.str("id") ?: return@mapNotNull null
            val tName = obj.str("name") ?: return@mapNotNull null
            val tArtists = obj.arr("artists")
            val tArtistNames = tArtists?.artistNames()?.ifBlank { artistName } ?: artistName
            val tArtistId = tArtists?.firstObj()?.str("id")?.let { "$SPOTIFY_ARTIST_PREFIX$it" } ?: artistId
            val durMs = obj.get("duration_ms")?.asLong ?: 0L
            val explicit = obj.get("explicit")?.asBoolean ?: false
            Track(
                id = "$SPOTIFY_TRACK_PREFIX$tid",
                title = tName,
                artist = tArtistNames.ifBlank { "Unknown Artist" },
                artistId = tArtistId,
                album = name,
                albumId = canonicalId,
                durationMs = durMs,
                thumbnailUrl = thumb,
                isExplicit = explicit,
                spotifyId = tid
            )
        }.orEmpty()

        return CollectionDetail(
            id = canonicalId,
            title = name,
            subtitle = listOfNotNull(albumType, year, "${tracks.size} songs").joinToString(" • "),
            artistName = artistName.ifBlank { null },
            artistId = artistId,
            year = year,
            thumbnailUrl = thumb,
            isAlbum = true,
            tracks = tracks
        )
    }

    private suspend fun fetchArtistDetailViaV1(spId: String, canonicalId: String): ArtistDetail {
        val session = sessionStore.getCurrent()
        val market = session.country.ifBlank { "US" }
        val artistJson = authedGet("$API_BASE/artists/$spId")
        val name = artistJson.str("name").orEmpty().ifBlank { "Artist" }
        val thumb = artistJson.arr("images")?.bestSpotifyImage().orEmpty()
        val followers = artistJson.obj("followers")?.get("total")?.asLong ?: 0L

        val topTracks = runCatching {
            authedGet("$API_BASE/artists/$spId/top-tracks?market=$market")
                .arr("tracks")?.mapNotNull { el -> el.asObjOrNull()?.let(::parseTrackObject) }.orEmpty()
        }.getOrDefault(emptyList())

        val albumsList = runCatching {
            authedGet("$API_BASE/artists/$spId/albums?include_groups=album,single&limit=20&market=$market")
                .arr("items")?.mapNotNull { el -> el.asObjOrNull()?.let(::parseAlbumItem) }.orEmpty()
        }.getOrDefault(emptyList())

        val sections = mutableListOf<HomeSection>()
        val albumsOnly = albumsList.filter { it.subtitle.contains("Album", true) }
        val singlesOnly = albumsList.filter { !it.subtitle.contains("Album", true) }
        if (albumsOnly.isNotEmpty()) sections.add(HomeSection("Albums", items = albumsOnly))
        if (singlesOnly.isNotEmpty()) sections.add(HomeSection("Singles & EPs", items = singlesOnly))

        return ArtistDetail(
            browseId = canonicalId,
            name = name,
            subscriberCount = formatFollowerCount(followers),
            isVerified = true,
            thumbnailUrl = thumb,
            topSongs = topTracks,
            sections = sections
        )
    }

    private fun fetchEmbedHtml(url: String): String {
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", WEB_PLAYER_UA)
            .header("Accept", "text/html,application/xhtml+xml")
            .get()
            .build()
        httpClient.newCall(req).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) throw IOException("Spotify embed HTTP ${resp.code}")
            return body
        }
    }

    suspend fun setSpotifyTrackLikedResult(spotifyTrackId: String, liked: Boolean): SpotifyWriteResult =
        withContext(Dispatchers.IO) {
            if (isApiV1InCooldown()) return@withContext SpotifyWriteResult.RATE_LIMITED
            val session = sessionStore.getCurrent()
            if (session.accessToken.isBlank()) {
                _tokenRefreshNeeded.tryEmit(Unit)
                return@withContext SpotifyWriteResult.UNAUTHORIZED
            }

            val cleanId = spotifyTrackId.removePrefix(SPOTIFY_TRACK_PREFIX).trim()
            if (cleanId.isBlank()) return@withContext SpotifyWriteResult.FAILED

            // Try 2026 unified /v1/me/library first, then classic /v1/me/tracks
            val candidateUrls = listOf(
                "$API_BASE/me/library".toHttpUrl().newBuilder()
                    .addQueryParameter("uris", "spotify:track:$cleanId")
                    .build()
                    .toString(),
                "$API_BASE/me/tracks".toHttpUrl().newBuilder()
                    .addQueryParameter("ids", cleanId)
                    .build()
                    .toString()
            )

            for (url in candidateUrls) {
                val reqBuilder = Request.Builder()
                    .url(url)
                    .header("Authorization", "Bearer ${session.accessToken}")
                    .header("User-Agent", WEB_PLAYER_UA)
                    .header("Origin", "https://open.spotify.com")
                    .header("Referer", "https://open.spotify.com/")
                    .header("App-Platform", "WebPlayer")
                if (session.clientToken.isNotBlank()) {
                    reqBuilder.header("client-token", session.clientToken)
                }
                val req = if (liked) reqBuilder.put(ByteArray(0).toRequestBody(null)).build()
                else reqBuilder.delete().build()

                val res = runCatching {
                    httpClient.newCall(req).execute().use { resp ->
                        when {
                            resp.isSuccessful -> SpotifyWriteResult.SUCCESS
                            resp.code == 401 -> {
                                _tokenRefreshNeeded.tryEmit(Unit)
                                SpotifyWriteResult.UNAUTHORIZED
                            }
                            resp.code == 429 -> {
                                val retryAfterSec = resp.header("Retry-After")?.toLongOrNull() ?: 600L
                                apiV1CooldownUntilMs = System.currentTimeMillis() + retryAfterSec.coerceAtLeast(120L) * 1000L
                                SpotifyWriteResult.RATE_LIMITED
                            }
                            else -> SpotifyWriteResult.FAILED
                        }
                    }
                }.getOrDefault(SpotifyWriteResult.FAILED)

                if (res == SpotifyWriteResult.SUCCESS || res == SpotifyWriteResult.UNAUTHORIZED || res == SpotifyWriteResult.RATE_LIMITED) {
                    return@withContext res
                }
            }
            SpotifyWriteResult.FAILED
        }

    suspend fun setSpotifyTrackLiked(spotifyTrackId: String, liked: Boolean): Boolean =
        setSpotifyTrackLikedResult(spotifyTrackId, liked) == SpotifyWriteResult.SUCCESS

    /**
     * Generic Web API 2026 `/v1/me/library` fallback for saving/following any Spotify URI
     * (`spotify:artist:...`, `spotify:album:...`, `spotify:playlist:...`, `spotify:track:...`).
     */
    suspend fun setUriInLibraryResult(spotifyUri: String, saved: Boolean): SpotifyWriteResult =
        withContext(Dispatchers.IO) {
            if (isApiV1InCooldown()) return@withContext SpotifyWriteResult.RATE_LIMITED
            val session = sessionStore.getCurrent()
            if (session.accessToken.isBlank()) {
                _tokenRefreshNeeded.tryEmit(Unit)
                return@withContext SpotifyWriteResult.UNAUTHORIZED
            }
            val url = "$API_BASE/me/library".toHttpUrl().newBuilder()
                .addQueryParameter("uris", spotifyUri)
                .build()
                .toString()
            val reqBuilder = Request.Builder()
                .url(url)
                .header("Authorization", "Bearer ${session.accessToken}")
                .header("User-Agent", WEB_PLAYER_UA)
                .header("Origin", "https://open.spotify.com")
                .header("Referer", "https://open.spotify.com/")
                .header("App-Platform", "WebPlayer")
            if (session.clientToken.isNotBlank()) reqBuilder.header("client-token", session.clientToken)
            val req = if (saved) reqBuilder.put(ByteArray(0).toRequestBody(null)).build()
            else reqBuilder.delete().build()

            runCatching {
                httpClient.newCall(req).execute().use { resp ->
                    when {
                        resp.isSuccessful -> SpotifyWriteResult.SUCCESS
                        resp.code == 401 -> {
                            _tokenRefreshNeeded.tryEmit(Unit)
                            SpotifyWriteResult.UNAUTHORIZED
                        }
                        resp.code == 429 -> {
                            val retryAfterSec = resp.header("Retry-After")?.toLongOrNull() ?: 600L
                            apiV1CooldownUntilMs = System.currentTimeMillis() + retryAfterSec.coerceAtLeast(120L) * 1000L
                            SpotifyWriteResult.RATE_LIMITED
                        }
                        else -> SpotifyWriteResult.FAILED
                    }
                }
            }.getOrDefault(SpotifyWriteResult.FAILED)
        }

    suspend fun createPlaylistFallback(name: String, description: String = ""): String? = withContext(Dispatchers.IO) {
        if (isApiV1InCooldown()) return@withContext null
        val session = sessionStore.getCurrent()
        if (session.accessToken.isBlank()) return@withContext null
        val body = JsonObject().apply {
            addProperty("name", name.trim())
            if (description.isNotBlank()) addProperty("description", description.trim())
            addProperty("public", false)
        }
        val cleanUserId = session.userId.removePrefix("spotify:user:").trim()
        val candidateUrls = buildList {
            add("$API_BASE/me/playlists")
            if (cleanUserId.isNotBlank() && cleanUserId != "spotify_user") {
                add("$API_BASE/users/${java.net.URLEncoder.encode(cleanUserId, "UTF-8")}/playlists")
            }
        }
        for (url in candidateUrls) {
            val reqBuilder = Request.Builder()
                .url(url)
                .header("Authorization", "Bearer ${session.accessToken}")
                .header("User-Agent", WEB_PLAYER_UA)
                .header("Origin", "https://open.spotify.com")
                .header("Referer", "https://open.spotify.com/")
                .header("App-Platform", "WebPlayer")
                .header("Content-Type", "application/json")
            if (session.clientToken.isNotBlank()) reqBuilder.header("client-token", session.clientToken)
            val createdId = runCatching {
                httpClient.newCall(reqBuilder.post(body.toString().toRequestBody(null)).build()).execute().use { resp ->
                    if (resp.code == 401) {
                        _tokenRefreshNeeded.tryEmit(Unit)
                        return@runCatching null
                    }
                    if (!resp.isSuccessful) return@runCatching null
                    JsonParser.parseString(resp.body?.string().orEmpty()).asJsonObject.str("id")
                }
            }.getOrNull()
            if (!createdId.isNullOrBlank()) return@withContext createdId
        }
        null
    }

    suspend fun unfollowPlaylistFallback(spotifyPlaylistId: String): SpotifyWriteResult =
        withContext(Dispatchers.IO) {
            val libRes = setUriInLibraryResult("spotify:playlist:$spotifyPlaylistId", saved = false)
            if (libRes == SpotifyWriteResult.SUCCESS || libRes == SpotifyWriteResult.UNAUTHORIZED) return@withContext libRes
            if (isApiV1InCooldown()) return@withContext SpotifyWriteResult.RATE_LIMITED
            val session = sessionStore.getCurrent()
            if (session.accessToken.isBlank()) return@withContext SpotifyWriteResult.UNAUTHORIZED
            val reqBuilder = Request.Builder()
                .url("$API_BASE/playlists/$spotifyPlaylistId/followers")
                .header("Authorization", "Bearer ${session.accessToken}")
                .header("User-Agent", WEB_PLAYER_UA)
                .header("Origin", "https://open.spotify.com")
                .header("Referer", "https://open.spotify.com/")
                .header("App-Platform", "WebPlayer")
            if (session.clientToken.isNotBlank()) reqBuilder.header("client-token", session.clientToken)
            runCatching {
                httpClient.newCall(reqBuilder.delete().build()).execute().use { resp ->
                    when {
                        resp.isSuccessful -> SpotifyWriteResult.SUCCESS
                        resp.code == 401 -> SpotifyWriteResult.UNAUTHORIZED
                        resp.code == 429 -> SpotifyWriteResult.RATE_LIMITED
                        else -> SpotifyWriteResult.FAILED
                    }
                }
            }.getOrDefault(SpotifyWriteResult.FAILED)
        }

    suspend fun addTracksToPlaylistFallback(spotifyPlaylistId: String, trackUris: List<String>): SpotifyWriteResult =
        withContext(Dispatchers.IO) {
            if (isApiV1InCooldown()) return@withContext SpotifyWriteResult.RATE_LIMITED
            val session = sessionStore.getCurrent()
            if (session.accessToken.isBlank()) return@withContext SpotifyWriteResult.UNAUTHORIZED
            val body = JsonObject().apply {
                add("uris", JsonArray().apply { trackUris.forEach { add(it) } })
            }
            val reqBuilder = Request.Builder()
                .url("$API_BASE/playlists/$spotifyPlaylistId/tracks")
                .header("Authorization", "Bearer ${session.accessToken}")
                .header("User-Agent", WEB_PLAYER_UA)
                .header("Content-Type", "application/json")
            if (session.clientToken.isNotBlank()) reqBuilder.header("client-token", session.clientToken)
            runCatching {
                httpClient.newCall(reqBuilder.post(body.toString().toRequestBody(null)).build()).execute().use { resp ->
                    when {
                        resp.isSuccessful -> SpotifyWriteResult.SUCCESS
                        resp.code == 401 -> SpotifyWriteResult.UNAUTHORIZED
                        resp.code == 429 -> SpotifyWriteResult.RATE_LIMITED
                        else -> SpotifyWriteResult.FAILED
                    }
                }
            }.getOrDefault(SpotifyWriteResult.FAILED)
        }

    suspend fun removeTrackFromPlaylistFallback(spotifyPlaylistId: String, trackUri: String): SpotifyWriteResult =
        withContext(Dispatchers.IO) {
            if (isApiV1InCooldown()) return@withContext SpotifyWriteResult.RATE_LIMITED
            val session = sessionStore.getCurrent()
            if (session.accessToken.isBlank()) return@withContext SpotifyWriteResult.UNAUTHORIZED
            val body = JsonObject().apply {
                add("tracks", JsonArray().apply {
                    add(JsonObject().apply { addProperty("uri", trackUri) })
                })
            }
            val reqBuilder = Request.Builder()
                .url("$API_BASE/playlists/$spotifyPlaylistId/tracks")
                .header("Authorization", "Bearer ${session.accessToken}")
                .header("User-Agent", WEB_PLAYER_UA)
                .header("Content-Type", "application/json")
            if (session.clientToken.isNotBlank()) reqBuilder.header("client-token", session.clientToken)
            runCatching {
                httpClient.newCall(reqBuilder.delete(body.toString().toRequestBody(null)).build()).execute().use { resp ->
                    when {
                        resp.isSuccessful -> SpotifyWriteResult.SUCCESS
                        resp.code == 401 -> SpotifyWriteResult.UNAUTHORIZED
                        resp.code == 429 -> SpotifyWriteResult.RATE_LIMITED
                        else -> SpotifyWriteResult.FAILED
                    }
                }
            }.getOrDefault(SpotifyWriteResult.FAILED)
        }

    suspend fun updatePlaylistDetailsFallback(spotifyPlaylistId: String, name: String, description: String?): SpotifyWriteResult =
        withContext(Dispatchers.IO) {
            if (isApiV1InCooldown()) return@withContext SpotifyWriteResult.RATE_LIMITED
            val session = sessionStore.getCurrent()
            if (session.accessToken.isBlank()) return@withContext SpotifyWriteResult.UNAUTHORIZED
            val body = JsonObject().apply {
                addProperty("name", name.trim())
                if (description != null) addProperty("description", description.trim())
            }
            val reqBuilder = Request.Builder()
                .url("$API_BASE/playlists/$spotifyPlaylistId")
                .header("Authorization", "Bearer ${session.accessToken}")
                .header("User-Agent", WEB_PLAYER_UA)
                .header("Content-Type", "application/json")
            if (session.clientToken.isNotBlank()) reqBuilder.header("client-token", session.clientToken)
            runCatching {
                httpClient.newCall(reqBuilder.put(body.toString().toRequestBody(null)).build()).execute().use { resp ->
                    when {
                        resp.isSuccessful -> SpotifyWriteResult.SUCCESS
                        resp.code == 401 -> SpotifyWriteResult.UNAUTHORIZED
                        resp.code == 429 -> SpotifyWriteResult.RATE_LIMITED
                        else -> SpotifyWriteResult.FAILED
                    }
                }
            }.getOrDefault(SpotifyWriteResult.FAILED)
        }

    private suspend fun authedGet(url: String): JsonObject {
        val session = sessionStore.getCurrent()
        if (session.accessToken.isBlank()) {
            _tokenRefreshNeeded.tryEmit(Unit)
            throw SpotifyUnauthorizedException()
        }
        return executeGet(url, session.accessToken, session.clientToken.takeIf { it.isNotBlank() })
    }

    private fun executeGet(url: String, accessToken: String, clientToken: String?): JsonObject {
        val reqBuilder = Request.Builder()
            .url(url)
            .header("Authorization", "Bearer $accessToken")
            .header("User-Agent", WEB_PLAYER_UA)
            .header("Origin", "https://open.spotify.com")
            .header("Referer", "https://open.spotify.com/")
            .header("Accept", "application/json")
            .header("App-Platform", "WebPlayer")
        if (!clientToken.isNullOrBlank()) {
            reqBuilder.header("client-token", clientToken)
        }

        httpClient.newCall(reqBuilder.build()).execute().use { resp ->
            if (resp.code == 401) {
                _tokenRefreshNeeded.tryEmit(Unit)
                throw SpotifyUnauthorizedException()
            }
            if (resp.code == 429) {
                // Respect rate-limit backoff (at least 10 minutes for Web Player api.spotify.com blocks)
                val retryAfterSec = resp.header("Retry-After")?.toLongOrNull() ?: 600L
                apiV1CooldownUntilMs = System.currentTimeMillis() + retryAfterSec.coerceAtLeast(120L) * 1000L
                throw SpotifyRateLimitedException()
            }
            val raw = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                throw IOException("Spotify API HTTP ${resp.code}: ${raw.take(180)}")
            }
            return JsonParser.parseString(raw).asJsonObject
        }
    }

    // ======================== PARSERS ========================

    private fun parseTrackObject(obj: JsonObject): Track? {
        val tid = obj.str("id")?.takeIf { it.isNotBlank() } ?: return null
        val title = obj.str("name")?.takeIf { it.isNotBlank() } ?: return null
        val artists = obj.arr("artists")
        val artistName = artists?.artistNames().orEmpty().ifBlank { "Unknown Artist" }
        val artistId = artists?.firstObj()?.str("id")?.let { "$SPOTIFY_ARTIST_PREFIX$it" }
        val albumObj = obj.obj("album")
        val albumName = albumObj?.str("name")
        val albumId = albumObj?.str("id")?.let { "$SPOTIFY_ALBUM_PREFIX$it" }
        val thumb = albumObj?.arr("images")?.bestSpotifyImage().orEmpty()
        val durationMs = obj.get("duration_ms")?.asLong ?: 0L
        val explicit = obj.get("explicit")?.asBoolean ?: false
        val isrc = obj.obj("external_ids")?.str("isrc")

        return Track(
            id = "$SPOTIFY_TRACK_PREFIX$tid",
            title = title,
            artist = artistName,
            artistId = artistId,
            album = albumName,
            albumId = albumId,
            durationMs = durationMs,
            thumbnailUrl = thumb,
            isExplicit = explicit,
            spotifyId = tid,
            isrc = isrc
        )
    }

    private fun Track.toBrowseItem(): BrowseItem = BrowseItem(
        id = id,
        title = title,
        subtitle = artist,
        thumbnailUrl = thumbnailUrl,
        type = BrowseItemType.SONG,
        artistId = artistId,
        albumId = albumId,
        durationMs = durationMs,
        isExplicit = isExplicit,
        spotifyId = spotifyId,
        isrc = isrc
    )

    private fun parseAlbumItem(obj: JsonObject): BrowseItem? {
        val id = obj.str("id")?.takeIf { it.isNotBlank() } ?: return null
        val title = obj.str("name")?.takeIf { it.isNotBlank() } ?: return null
        val artist = obj.arr("artists")?.artistNames().orEmpty()
        val typeLabel = obj.str("album_type")?.replaceFirstChar { it.uppercase() } ?: "Album"
        val year = obj.str("release_date")?.take(4)
        val subtitle = listOfNotNull(typeLabel, artist.takeIf { it.isNotBlank() }, year).joinToString(" • ")
        val thumb = obj.arr("images")?.bestSpotifyImage().orEmpty()

        return BrowseItem(
            id = "$SPOTIFY_ALBUM_PREFIX$id",
            title = title,
            subtitle = subtitle,
            thumbnailUrl = thumb,
            type = BrowseItemType.ALBUM,
            browseId = "$SPOTIFY_ALBUM_PREFIX$id",
            albumId = "$SPOTIFY_ALBUM_PREFIX$id",
            spotifyId = id
        )
    }

    private fun parsePlaylistItem(obj: JsonObject): BrowseItem? {
        val id = obj.str("id")?.takeIf { it.isNotBlank() } ?: return null
        val title = obj.str("name")?.takeIf { it.isNotBlank() } ?: return null
        val owner = obj.obj("owner")?.str("display_name") ?: "Spotify"
        val total = obj.obj("tracks")?.get("total")?.asInt ?: 0
        val subtitle = if (total > 0) "Playlist • $owner • $total songs" else "Playlist • $owner"
        val thumb = obj.arr("images")?.bestSpotifyImage().orEmpty()

        return BrowseItem(
            id = "$SPOTIFY_PLAYLIST_PREFIX$id",
            title = title,
            subtitle = subtitle,
            thumbnailUrl = thumb,
            type = BrowseItemType.PLAYLIST,
            browseId = "$SPOTIFY_PLAYLIST_PREFIX$id",
            playlistId = "$SPOTIFY_PLAYLIST_PREFIX$id",
            spotifyId = id
        )
    }

    private fun parseArtistItem(obj: JsonObject): BrowseItem? {
        val id = obj.str("id")?.takeIf { it.isNotBlank() } ?: return null
        val name = obj.str("name")?.takeIf { it.isNotBlank() } ?: return null
        val thumb = obj.arr("images")?.bestSpotifyImage().orEmpty()
        return BrowseItem(
            id = "$SPOTIFY_ARTIST_PREFIX$id",
            title = name,
            subtitle = "Artist",
            thumbnailUrl = thumb,
            type = BrowseItemType.ARTIST,
            browseId = "$SPOTIFY_ARTIST_PREFIX$id",
            artistId = "$SPOTIFY_ARTIST_PREFIX$id",
            spotifyId = id
        )
    }

    private fun formatFollowerCount(n: Long): String? {
        if (n <= 0L) return null
        return when {
            n >= 1_000_000L -> "%.1fM".format(n / 1_000_000.0)
            n >= 1_000L -> "%.1fK".format(n / 1_000.0)
            else -> n.toString()
        }
    }

    private fun JsonObject.obj(key: String): JsonObject? =
        get(key)?.takeIf { it.isJsonObject }?.asJsonObject

    private fun JsonObject.arr(key: String): JsonArray? =
        get(key)?.takeIf { it.isJsonArray }?.asJsonArray

    private fun JsonObject.str(key: String): String? =
        get(key)?.takeIf { it.isJsonPrimitive }?.asString

    private fun JsonElement.asObjOrNull(): JsonObject? =
        if (isJsonObject) asJsonObject else null

    private fun JsonArray.firstObj(): JsonObject? =
        if (size() > 0) get(0).asObjOrNull() else null

    private fun JsonArray.artistNames(): String {
        val list = mutableListOf<String>()
        for (el in this) {
            el.asObjOrNull()?.str("name")?.takeIf { it.isNotBlank() }?.let(list::add)
        }
        return list.joinToString(", ")
    }

    private fun JsonArray.bestSpotifyImage(): String {
        var best = ""
        var bestW = -1
        for (el in this) {
            val img = el.asObjOrNull() ?: continue
            val url = img.str("url") ?: continue
            val w = img.get("width")?.takeIf { !it.isJsonNull }?.asInt ?: 300
            if (best.isEmpty() || (w in 280..700 && (bestW < 280 || w > bestW)) || (bestW < 280 && w > bestW)) {
                best = url
                bestW = w
            }
        }
        return best
    }
}
