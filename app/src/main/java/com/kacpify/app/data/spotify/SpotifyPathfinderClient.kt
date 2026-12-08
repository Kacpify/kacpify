package com.kacpify.app.data.spotify

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.kacpify.app.data.model.CollectionDetail
import com.kacpify.app.data.model.Track
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException

enum class SpotifyWriteResult {
    SUCCESS,
    UNAUTHORIZED,
    RATE_LIMITED,
    FAILED
}

/**
 * Direct Spotify Web Player GraphQL (Pathfinder v2) client.
 * Uses the same persisted-query hashes as open.spotify.com, so it is NOT subject to the
 * api.spotify.com/v1 HTTP 429 rate limits that hit Web Player tokens.
 */
class SpotifyPathfinderClient(
    private val httpClient: OkHttpClient,
    private val sessionStore: SpotifySessionStore
) {
    companion object {
        const val ENDPOINT = "https://api-partner.spotify.com/pathfinder/v2/query"
        private const val UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/134.0.0.0 Safari/537.36"

        const val HASH_FETCH_LIBRARY_TRACKS = "087278b20b743578a6262c2b0b4bcd20d879c503cc359a2285baf083ef944240"
        const val HASH_LIBRARY_V3 = "83c39c86ce0bd2f045ba068154ef1bf7a75483951fa1c7f1bf28a77b9540f38c"
        const val HASH_LIBRARY_V3_ALT = "973e511ca44261fda7eebac8b653155e7caee3675abb4fb110cc1b8c78b091c3"
        const val HASH_PROFILE_ATTRIBUTES = "08ffb4730af3746e04a8301396f20875dbbce10c75243803091a9274eacc8ac0"
        const val HASH_FETCH_PLAYLIST = "9d10e82a075b6d371a5a8161fc8b1b802ca55971d52bb79d127a0251a432c57e"
        const val HASH_ADD_TO_LIBRARY = "7c5a69420e2bfae3da5cc4e14cbc8bb3f6090f80afc00ffc179177f19be3f33d"
        const val HASH_REMOVE_FROM_LIBRARY = "a3c1ff58e6a36fec5fe1e3a193dc95d9071d96b9ba53c5ba9c1494fb1ee73915"
        const val HASH_LIBRARY_MUTATION_LEGACY = "896ebcb47815681340860d121cb5d494e157e2a78d3950385cd54e0393c67148"
        const val HASH_SEARCH_DESKTOP = "75bbf6bfcfdf85b8fc828419f29e0415c0e8b25777438e733b56c69f61963c1d"

        private val JSON = "application/json; charset=utf-8".toMediaType()
    }

    private val _tokenRefreshNeeded = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val tokenRefreshNeeded: SharedFlow<Unit> = _tokenRefreshNeeded.asSharedFlow()

    private fun buildBody(operation: String, hash: String, variables: JsonObject): String {
        val root = JsonObject()
        root.add("variables", variables)
        root.addProperty("operationName", operation)
        val ext = JsonObject()
        val pq = JsonObject()
        pq.addProperty("version", 1)
        pq.addProperty("sha256Hash", hash)
        ext.add("persistedQuery", pq)
        root.add("extensions", ext)
        return root.toString()
    }

    private fun hasGraphQlErrors(raw: String): Boolean {
        if (raw.isBlank()) return true
        return runCatching {
            val obj = JsonParser.parseString(raw).asJsonObject
            val errors = obj.get("errors")
            errors != null && errors.isJsonArray && errors.asJsonArray.size() > 0
        }.getOrDefault(true)
    }

    suspend fun query(
        operation: String,
        hash: String,
        variables: JsonObject,
        accessToken: String? = null,
        clientToken: String? = null
    ): String = withContext(Dispatchers.IO) {
        val session = sessionStore.getCurrent()
        val token = accessToken ?: session.accessToken
        val ct = clientToken ?: session.clientToken
        if (token.isBlank()) {
            _tokenRefreshNeeded.tryEmit(Unit)
            throw SpotifyUnauthorizedException()
        }

        val req = Request.Builder()
            .url(ENDPOINT)
            .header("Authorization", "Bearer $token")
            .header("User-Agent", UA)
            .header("Origin", "https://open.spotify.com")
            .header("Referer", "https://open.spotify.com/")
            .header("Accept", "application/json")
            .header("App-Platform", "WebPlayer")
            .header("Spotify-App-Version", "1.2.60.0")
            .apply { if (ct.isNotBlank()) header("client-token", ct) }
            .post(buildBody(operation, hash, variables).toRequestBody(JSON))
            .build()

        httpClient.newCall(req).execute().use { resp ->
            val raw = resp.body?.string().orEmpty()
            if (resp.code == 401) {
                _tokenRefreshNeeded.tryEmit(Unit)
                throw SpotifyUnauthorizedException()
            }
            if (resp.code == 429) throw SpotifyRateLimitedException()
            if (!resp.isSuccessful) throw IOException("Pathfinder $operation HTTP ${resp.code}: ${raw.take(160)}")
            raw
        }
    }

    suspend fun fetchLibraryTracksPage(
        offset: Int,
        limit: Int = 50,
        accessToken: String? = null,
        clientToken: String? = null
    ): LibraryTracksPage? {
        val session = sessionStore.getCurrent()
        val hashes = listOfNotNull(
            session.hashFetchLibraryTracks.takeIf { it.length == 64 },
            HASH_FETCH_LIBRARY_TRACKS
        ).distinct()

        val vars = JsonObject().apply {
            addProperty("offset", offset)
            addProperty("limit", limit)
        }
        for (hash in hashes) {
            val raw = query("fetchLibraryTracks", hash, vars, accessToken, clientToken)
            if (!hasGraphQlErrors(raw)) {
                SpotifyPathfinderParser.parseLibraryTracksPage(raw)?.let { return it }
            }
        }
        return null
    }

    /** Fetches ALL of the user's real Liked Songs (paginated, 50 per page, with real per-track album art). */
    suspend fun fetchAllLikedTracks(
        maxTracks: Int = 5000,
        accessToken: String? = null,
        clientToken: String? = null,
        onProgress: (Int, Int) -> Unit = { _, _ -> }
    ): List<Track>? {
        val all = LinkedHashMap<String, Track>()
        var offset = 0
        var total = Int.MAX_VALUE
        var gotAtLeastOneValidPage = false
        while (offset < total && all.size < maxTracks) {
            val page = fetchLibraryTracksPage(offset, 50, accessToken, clientToken)
            if (page == null) {
                return if (gotAtLeastOneValidPage) all.values.toList() else null
            }
            gotAtLeastOneValidPage = true
            total = page.totalCount
            if (page.tracks.isEmpty()) break
            page.tracks.forEach { all.putIfAbsent(it.id, it) }
            onProgress(all.size, total)
            offset += 50
        }
        return if (gotAtLeastOneValidPage) all.values.toList() else null
    }

    suspend fun fetchLibraryV3(accessToken: String? = null, clientToken: String? = null): HarvestedSpotifyData {
        val session = sessionStore.getCurrent()
        val hashes = listOfNotNull(
            session.hashLibraryV3.takeIf { it.length == 64 },
            HASH_LIBRARY_V3,
            HASH_LIBRARY_V3_ALT
        ).distinct()

        val vars = JsonObject().apply {
            add("filters", JsonArray())
            add("order", null)
            addProperty("textFilter", "")
            add("features", JsonArray().apply { add("LIKED_SONGS"); add("YOUR_EPISODES_V2"); add("PRERELEASES"); add("EVENTS") })
            addProperty("limit", 200)
            addProperty("offset", 0)
            addProperty("flatten", true)
            add("expandedFolders", JsonArray())
            add("folderUri", null)
            addProperty("includeFoldersWhenFlattening", true)
        }
        for (hash in hashes) {
            val raw = query("libraryV3", hash, vars, accessToken, clientToken)
            if (!hasGraphQlErrors(raw)) {
                return SpotifyPathfinderParser.parseLibraryV3(raw)
            }
        }
        return HarvestedSpotifyData()
    }

    suspend fun fetchProfile(accessToken: String? = null, clientToken: String? = null): SpotifyProfile? {
        val raw = query("profileAttributes", HASH_PROFILE_ATTRIBUTES, JsonObject(), accessToken, clientToken)
        if (hasGraphQlErrors(raw)) return null
        return SpotifyPathfinderParser.parseProfileAttributes(raw)
    }

    suspend fun fetchPlaylist(spotifyPlaylistId: String, canonicalId: String): CollectionDetail? {
        val uri = "spotify:playlist:$spotifyPlaylistId"
        var detail: CollectionDetail? = null
        val tracks = ArrayList<Track>()
        var offset = 0
        while (offset < 1000) {
            val vars = JsonObject().apply {
                addProperty("uri", uri)
                addProperty("offset", offset)
                addProperty("limit", 100)
                addProperty("enableWatchFeedEntrypoint", false)
            }
            val raw = query("fetchPlaylist", HASH_FETCH_PLAYLIST, vars)
            if (hasGraphQlErrors(raw)) break
            val page = SpotifyPathfinderParser.parsePlaylistV2(raw, canonicalId) ?: break
            if (detail == null) detail = page
            if (page.tracks.isEmpty()) break
            tracks.addAll(page.tracks)
            if (page.tracks.size < 100) break
            offset += 100
        }
        return detail?.copy(tracks = tracks.distinctBy { it.id })
    }

    /**
     * Searches Spotify catalog via Pathfinder (zero api.spotify.com/v1 429 rate limits).
     */
    suspend fun searchTracks(searchTerm: String, limit: Int = 8): List<Track> = runCatching {
        val session = sessionStore.getCurrent()
        val hashes = listOfNotNull(
            session.hashSearchDesktop.takeIf { it.length == 64 },
            HASH_SEARCH_DESKTOP
        ).distinct()

        val vars = JsonObject().apply {
            addProperty("searchTerm", searchTerm)
            addProperty("offset", 0)
            addProperty("limit", limit)
            addProperty("numberOfTopResults", 5)
            addProperty("includeAudiobooks", false)
            addProperty("includeArtistHasConcertsField", false)
            addProperty("includePreReleases", false)
            addProperty("includeLocalConcertsField", false)
            addProperty("includeAuthors", false)
        }
        for (hash in hashes) {
            val raw = query("searchDesktop", hash, vars)
            if (!hasGraphQlErrors(raw)) {
                val parsed = SpotifyPathfinderParser.parseAnyPathfinderTracks(raw)
                if (parsed.isNotEmpty()) return@runCatching parsed.take(limit)
            }
        }
        emptyList()
    }.getOrDefault(emptyList())

    /**
     * Adds or removes track URIs from the user's real Spotify Liked Songs library.
     * Verifies zero GraphQL errors (never falsely reporting success on PersistedQueryNotFound!).
     */
    suspend fun setSavedResult(trackUris: List<String>, saved: Boolean): SpotifyWriteResult {
        if (trackUris.isEmpty()) return SpotifyWriteResult.SUCCESS
        val session = sessionStore.getCurrent()
        val operation = if (saved) "addToLibrary" else "removeFromLibrary"
        val primaryHash = if (saved) {
            session.hashAddToLibrary.takeIf { it.length == 64 }
        } else {
            session.hashRemoveFromLibrary.takeIf { it.length == 64 }
        }
        val defaultHash = if (saved) HASH_ADD_TO_LIBRARY else HASH_REMOVE_FROM_LIBRARY

        // Try (hash, variableKey) combinations in priority order: live harvested -> 2026 default -> legacy
        val attempts = linkedSetOf<Pair<String, String>>().apply {
            if (primaryHash != null) {
                add(primaryHash to "uris")
                add(primaryHash to "libraryItemUris")
            }
            add(defaultHash to "uris")
            add(defaultHash to "libraryItemUris")
            add(HASH_LIBRARY_MUTATION_LEGACY to "libraryItemUris")
            add(HASH_LIBRARY_MUTATION_LEGACY to "uris")
        }

        for ((hash, varKey) in attempts) {
            try {
                val vars = JsonObject().apply {
                    add(varKey, JsonArray().apply { trackUris.forEach { add(it) } })
                }
                val raw = query(operation, hash, vars)
                if (!hasGraphQlErrors(raw)) {
                    return SpotifyWriteResult.SUCCESS
                }
            } catch (_: SpotifyUnauthorizedException) {
                return SpotifyWriteResult.UNAUTHORIZED
            } catch (_: SpotifyRateLimitedException) {
                return SpotifyWriteResult.RATE_LIMITED
            } catch (_: Throwable) {
                // Try next hash / variable combination
            }
        }
        return SpotifyWriteResult.FAILED
    }

    suspend fun setSaved(trackUris: List<String>, saved: Boolean): Boolean =
        setSavedResult(trackUris, saved) == SpotifyWriteResult.SUCCESS
}
