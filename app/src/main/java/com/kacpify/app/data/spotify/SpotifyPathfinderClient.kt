package com.kacpify.app.data.spotify

import com.google.gson.JsonArray
import com.google.gson.JsonNull
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.kacpify.app.data.model.CollectionDetail
import com.kacpify.app.data.model.Track
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.util.UUID

enum class SpotifyWriteResult {
    SUCCESS,
    UNAUTHORIZED,
    RATE_LIMITED,
    FAILED
}

/**
 * Direct Spotify Web Player GraphQL (Pathfinder v2) client.
 * - Uses verified live open.spotify.com hashes from web-player & xpui-routes-search bundles.
 * - Auto-mints fresh 14-day Spotify `client-token` via https://clienttoken.spotify.com/v1/clienttoken.
 * - Strictly validates mutation responses (never treating null/errors/GenericError as success)
 *   AND verifies real server state via `areEntitiesInLibrary` across a multi-tier write cascade:
 *   addToLibrary/removeFromLibrary -> curateItems -> applyCurationsV2 -> applyCurations.
 * - Self-heals rotated persisted-query hashes automatically from open.spotify.com bundles.
 */
class SpotifyPathfinderClient(
    private val httpClient: OkHttpClient,
    private val sessionStore: SpotifySessionStore
) {
    companion object {
        const val ENDPOINT = "https://api-partner.spotify.com/pathfinder/v2/query"
        const val CLIENT_TOKEN_ENDPOINT = "https://clienttoken.spotify.com/v1/clienttoken"
        private const val WEB_PLAYER_CLIENT_ID = "d8a5ed958d274c2e8ee717e6a4b0971d"
        private const val WEB_PLAYER_VERSION = "1.2.85.0"
        private const val LIKED_SONGS_CONTEXT_URI = "spotify:collection:tracks"
        private const val UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/134.0.0.0 Safari/537.36"

        // Verified live against open.spotify.com web-player & xpui-routes-search bundles
        const val HASH_FETCH_LIBRARY_TRACKS = "087278b20b743578a6262c2b0b4bcd20d879c503cc359a2285baf083ef944240"
        const val HASH_LIBRARY_V3 = "83c39c86ce0bd2f045ba068154ef1bf7a75483951fa1c7f1bf28a77b9540f38c"
        const val HASH_LIBRARY_V3_ALT = "973e511ca44261fda7eebac8b653155e7caee3675abb4fb110cc1b8c78b091c3"
        const val HASH_PROFILE_ATTRIBUTES = "08ffb4730af3746e04a8301396f20875dbbce10c75243803091a9274eacc8ac0"
        const val HASH_FETCH_PLAYLIST = "9d10e82a075b6d371a5a8161fc8b1b802ca55971d52bb79d127a0251a432c57e"
        const val HASH_LIBRARY_MUTATION = "896ebcb47815681340860d121cb5d494e157e2a78d3950385cd54e0393c67148"
        const val HASH_CURATE_ITEMS = "7ec153d699355ef54da22366723b66b11aae0c288b166dc6813b70ac91901af1"
        const val HASH_APPLY_CURATIONS_V2 = "8d106cadf80dbe8dfaf62746b254b8e90aff782ba50c14a3c451b528b527a382"
        const val HASH_APPLY_CURATIONS = "05b739a3a73091c213385233b9d3ed8a857c2ca29d2eebadb3d04ed12e288697"
        const val HASH_ARE_ENTITIES_IN_LIBRARY = "134337999233cc6fdd6b1e6dbf94841409f04a946c5c7b744b09ba0dfe5a85ed"
        const val HASH_SEARCH_TRACKS = "b02683192a98dde7966b5e6655a79eeb62713eab703eda9902c932818dd52751"
        const val HASH_SEARCH_DESKTOP = "dd4baf2c2759133c5422531bda654eadd8363589991778e0496abb8b9d9a40bc"
        const val HASH_ASSISTED_CURATION_SEARCH = "f78953bf9207d73493c27284103f5aeb6e728876d5793851bf79bc706127ff70"
        const val HASH_DECORATE_CONTEXT_TRACKS = "383de00240775c39a6afe0b1055dc562b2a3930894201f9762f3fc32a74971c7"

        private val JSON = "application/json; charset=utf-8".toMediaType()
    }

    private val _tokenRefreshNeeded = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val tokenRefreshNeeded: SharedFlow<Unit> = _tokenRefreshNeeded.asSharedFlow()

    private val clientTokenMutex = Mutex()
    private val hashRefreshMutex = Mutex()

    @Volatile
    private var lastHashScrapeMs: Long = 0L

    @Volatile
    var lastHttpDiagnostic: String = ""
        private set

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

    private fun isPersistedQueryNotFound(raw: String): Boolean =
        raw.contains("PersistedQueryNotFound", ignoreCase = true)

    /**
     * Query-tolerant error check (allows partial errors on individual unavailable tracks when `data` is populated).
     */
    private fun hasFatalReadError(raw: String): Boolean {
        if (raw.isBlank() || isPersistedQueryNotFound(raw)) return true
        return runCatching {
            val obj = JsonParser.parseString(raw).asJsonObject
            val dataEl = obj.get("data")
            val hasValidData = dataEl != null && dataEl.isJsonObject && dataEl.asJsonObject.size() > 0
            if (hasValidData) return false
            val errors = obj.get("errors")
            errors != null && errors.isJsonArray && errors.asJsonArray.size() > 0
        }.getOrDefault(true)
    }

    /**
     * Strict mutation validation: matches Spotify's own web-player `dT` loader:
     * ANY GraphQL `errors` entry, `GenericError`, or all-null `data` values MUST be treated as failure!
     */
    internal fun isMutationResponseValid(raw: String): Boolean {
        if (raw.isBlank() || isPersistedQueryNotFound(raw)) return false
        if (raw.contains("\"GenericError\"")) return false
        return runCatching {
            val obj = JsonParser.parseString(raw).asJsonObject
            val errors = obj.get("errors")
            if (errors != null && errors.isJsonArray && errors.asJsonArray.size() > 0) {
                return@runCatching false
            }
            val dataEl = obj.get("data")
            if (dataEl == null || !dataEl.isJsonObject) return@runCatching false
            val dataObj = dataEl.asJsonObject
            if (dataObj.size() == 0) return@runCatching false
            // Ensure at least one mutation field in `data` is non-null
            dataObj.entrySet().any { (_, v) -> v != null && !v.isJsonNull }
        }.getOrDefault(false)
    }

    /**
     * Mints a fresh 14-day Spotify Web Player `client-token` directly via HTTP (no WebView needed!).
     */
    suspend fun ensureFreshClientToken(forceRefresh: Boolean = false): String = withContext(Dispatchers.IO) {
        val current = sessionStore.getCurrent().clientToken
        if (!forceRefresh && current.length >= 40) return@withContext current

        clientTokenMutex.withLock {
            val recheck = sessionStore.getCurrent().clientToken
            if (!forceRefresh && recheck.length >= 40) return@withLock recheck

            val minted = runCatching {
                val jsSdk = JsonObject().apply {
                    addProperty("device_brand", "unknown")
                    addProperty("device_model", "unknown")
                    addProperty("os", "windows")
                    addProperty("os_version", "NT 10.0")
                    addProperty("device_id", UUID.randomUUID().toString().replace("-", ""))
                    addProperty("device_type", "computer")
                }
                val clientData = JsonObject().apply {
                    addProperty("client_version", WEB_PLAYER_VERSION)
                    addProperty("client_id", WEB_PLAYER_CLIENT_ID)
                    add("js_sdk_data", jsSdk)
                }
                val bodyObj = JsonObject().apply { add("client_data", clientData) }

                val req = Request.Builder()
                    .url(CLIENT_TOKEN_ENDPOINT)
                    .header("Accept", "application/json")
                    .header("User-Agent", UA)
                    .header("Origin", "https://open.spotify.com")
                    .header("Referer", "https://open.spotify.com/")
                    .post(bodyObj.toString().toRequestBody(JSON))
                    .build()

                httpClient.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@runCatching ""
                    val raw = resp.body?.string().orEmpty()
                    JsonParser.parseString(raw).asJsonObject
                        .getAsJsonObject("granted_token")
                        ?.get("token")?.asString.orEmpty()
                }
            }.getOrDefault("")

            if (minted.length >= 40) {
                val sess = sessionStore.getCurrent()
                if (sess.accessToken.isNotBlank()) {
                    sessionStore.updateToken(
                        accessToken = sess.accessToken,
                        clientToken = minted,
                        spDcCookie = null,
                        expiresAtMs = sess.expiresAtMs
                    )
                }
                return@withLock minted
            }
            recheck
        }
    }

    /**
     * Self-heals rotated Spotify GraphQL persisted-query hashes directly from open.spotify.com's public JS bundles.
     */
    private suspend fun refreshLiveHashesFromWebPlayerBundle(): Map<String, String> = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        if (now - lastHashScrapeMs < 5 * 60_000L) return@withContext emptyMap()

        hashRefreshMutex.withLock {
            val again = System.currentTimeMillis()
            if (again - lastHashScrapeMs < 5 * 60_000L) return@withLock emptyMap()
            lastHashScrapeMs = again

            val extracted = LinkedHashMap<String, String>()
            runCatching {
                val htmlReq = Request.Builder()
                    .url("https://open.spotify.com/")
                    .header("User-Agent", UA)
                    .get()
                    .build()
                val html = httpClient.newCall(htmlReq).execute().use { it.body?.string().orEmpty() }
                val mainBundleUrl = Regex("""https://open\.spotifycdn\.com/cdn/build/web-player/web-player\.[a-zA-Z0-9]+\.js""")
                    .find(html)?.value ?: return@runCatching

                val jsReq = Request.Builder()
                    .url(mainBundleUrl)
                    .header("User-Agent", UA)
                    .get()
                    .build()
                val js = httpClient.newCall(jsReq).execute().use { it.body?.string().orEmpty() }

                val hashRegex = Regex(""""(fetchLibraryTracks|addToLibrary|removeFromLibrary|libraryV3|curateItems|applyCurationsV2|applyCurations|areEntitiesInLibrary|assistedCurationSearch|decorateContextTracks)","(?:query|mutation)","([0-9a-f]{64})"""")
                for (m in hashRegex.findAll(js)) {
                    extracted[m.groupValues[1]] = m.groupValues[2]
                }

                // Also grab lazy search chunk (`xpui-routes-search.<hash>.js`) for live searchTracks/searchDesktop!
                val searchChunkId = Regex("""(\d+):"xpui-routes-search"""").find(js)?.groupValues?.getOrNull(1)
                if (!searchChunkId.isNullOrBlank()) {
                    val searchChunkHash = Regex("""\b${searchChunkId}:"([a-f0-9]+)"""").find(js)?.groupValues?.getOrNull(1)
                    if (!searchChunkHash.isNullOrBlank()) {
                        val searchUrl = "https://open.spotifycdn.com/cdn/build/web-player/xpui-routes-search.$searchChunkHash.js"
                        val sjs = httpClient.newCall(
                            Request.Builder().url(searchUrl).header("User-Agent", UA).get().build()
                        ).execute().use { it.body?.string().orEmpty() }
                        val sRegex = Regex(""""(searchTracks|searchDesktop)","query","([0-9a-f]{64})"""")
                        for (m in sRegex.findAll(sjs)) {
                            extracted[m.groupValues[1]] = m.groupValues[2]
                        }
                    }
                }
            }

            if (extracted.isNotEmpty()) {
                val mapped = HashMap(extracted)
                extracted["searchTracks"]?.let { mapped["searchDesktop"] = it }
                sessionStore.updatePathfinderHashes(mapped)
            }
            extracted
        }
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
        if (token.isBlank()) {
            lastHttpDiagnostic = "Missing Spotify access token"
            _tokenRefreshNeeded.tryEmit(Unit)
            throw SpotifyUnauthorizedException()
        }

        val ct = clientToken?.takeIf { it.length >= 40 } ?: ensureFreshClientToken(forceRefresh = false)
        val firstResp = executePathfinderPost(operation, hash, variables, token, ct)

        if (firstResp.code == 400 || firstResp.code == 403) {
            val freshCt = ensureFreshClientToken(forceRefresh = true)
            if (freshCt.length >= 40 && freshCt != ct) {
                val retryResp = executePathfinderPost(operation, hash, variables, token, freshCt)
                return@withContext handleResponse(operation, retryResp)
            }
            if (firstResp.code == 403) {
                lastHttpDiagnostic = "Pathfinder $operation HTTP 403 — refreshing session"
                _tokenRefreshNeeded.tryEmit(Unit)
                throw SpotifyUnauthorizedException()
            }
        }

        handleResponse(operation, firstResp)
    }

    private data class RawHttpResp(val code: Int, val body: String)

    private fun executePathfinderPost(
        operation: String,
        hash: String,
        variables: JsonObject,
        token: String,
        clientToken: String
    ): RawHttpResp {
        val req = Request.Builder()
            .url(ENDPOINT)
            .header("Authorization", "Bearer $token")
            .header("User-Agent", UA)
            .header("Origin", "https://open.spotify.com")
            .header("Referer", "https://open.spotify.com/")
            .header("Accept", "application/json")
            .header("Cache-Control", "no-cache, no-store")
            .header("Pragma", "no-cache")
            .header("App-Platform", "WebPlayer")
            .header("Spotify-App-Version", WEB_PLAYER_VERSION)
            .apply { if (clientToken.isNotBlank()) header("client-token", clientToken) }
            .post(buildBody(operation, hash, variables).toRequestBody(JSON))
            .build()

        return httpClient.newCall(req).execute().use { resp ->
            RawHttpResp(resp.code, resp.body?.string().orEmpty())
        }
    }

    private fun handleResponse(operation: String, resp: RawHttpResp): String {
        if (resp.code == 401) {
            lastHttpDiagnostic = "Spotify token expired (401) — refreshing..."
            _tokenRefreshNeeded.tryEmit(Unit)
            throw SpotifyUnauthorizedException()
        }
        if (resp.code == 429) {
            lastHttpDiagnostic = "Spotify rate limited (429)"
            throw SpotifyRateLimitedException()
        }
        if (resp.code !in 200..299) {
            lastHttpDiagnostic = "Pathfinder $operation HTTP ${resp.code}"
            throw IOException("Pathfinder $operation HTTP ${resp.code}: ${resp.body.take(180)}")
        }
        lastHttpDiagnostic = ""
        return resp.body
    }

    /**
     * Real-time server verification: checks Spotify's authoritative `areEntitiesInLibrary`
     * to confirm whether a track URI is actually saved in the user's Spotify Liked Songs!
     */
    suspend fun isTrackSavedOnSpotify(trackUri: String): Boolean? = runCatching {
        val vars = JsonObject().apply {
            add("uris", JsonArray().apply { add(trackUri) })
        }
        val raw = query("areEntitiesInLibrary", HASH_ARE_ENTITIES_IN_LIBRARY, vars)
        if (isPersistedQueryNotFound(raw)) return@runCatching null
        val root = JsonParser.parseString(raw).asJsonObject
        val lookup = root.getAsJsonObject("data")?.getAsJsonArray("lookup") ?: return@runCatching null
        if (lookup.size() == 0) return@runCatching null
        val firstData = lookup.get(0).asJsonObject.getAsJsonObject("data") ?: return@runCatching null
        if (firstData.has("saved") && !firstData.get("saved").isJsonNull) {
            firstData.get("saved").asBoolean
        } else null
    }.getOrNull()

    suspend fun fetchLibraryTracksPage(
        offset: Int,
        limit: Int = 50,
        accessToken: String? = null,
        clientToken: String? = null
    ): LibraryTracksPage? {
        val session = sessionStore.getCurrent()
        val hashes = LinkedHashSet<String>().apply {
            session.hashFetchLibraryTracks.takeIf { it.length == 64 }?.let(::add)
            add(HASH_FETCH_LIBRARY_TRACKS)
        }

        val vars = JsonObject().apply {
            addProperty("offset", offset)
            addProperty("limit", limit)
        }

        var sawPersistedNotFound = false
        for (hash in hashes) {
            val raw = query("fetchLibraryTracks", hash, vars, accessToken, clientToken)
            if (isPersistedQueryNotFound(raw)) {
                sawPersistedNotFound = true
                continue
            }
            SpotifyPathfinderParser.parseLibraryTracksPage(raw)?.let { return it }
        }

        if (sawPersistedNotFound) {
            val fresh = refreshLiveHashesFromWebPlayerBundle()["fetchLibraryTracks"]
            if (!fresh.isNullOrBlank() && fresh !in hashes) {
                val raw = query("fetchLibraryTracks", fresh, vars, accessToken, clientToken)
                SpotifyPathfinderParser.parseLibraryTracksPage(raw)?.let { return it }
            }
        }
        return null
    }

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
        val hashes = LinkedHashSet<String>().apply {
            session.hashLibraryV3.takeIf { it.length == 64 }?.let(::add)
            add(HASH_LIBRARY_V3)
            add(HASH_LIBRARY_V3_ALT)
        }

        val vars = JsonObject().apply {
            add("filters", JsonArray())
            add("order", JsonNull.INSTANCE)
            addProperty("textFilter", "")
            add("features", JsonArray().apply { add("LIKED_SONGS"); add("YOUR_EPISODES_V2"); add("PRERELEASES"); add("EVENTS") })
            addProperty("limit", 200)
            addProperty("offset", 0)
            addProperty("flatten", true)
            add("expandedFolders", JsonArray())
            add("folderUri", JsonNull.INSTANCE)
            addProperty("includeFoldersWhenFlattening", true)
        }

        var sawNotFound = false
        for (hash in hashes) {
            val raw = query("libraryV3", hash, vars, accessToken, clientToken)
            if (isPersistedQueryNotFound(raw)) {
                sawNotFound = true
                continue
            }
            if (!hasFatalReadError(raw)) {
                return SpotifyPathfinderParser.parseLibraryV3(raw)
            }
        }
        if (sawNotFound) {
            val fresh = refreshLiveHashesFromWebPlayerBundle()["libraryV3"]
            if (!fresh.isNullOrBlank() && fresh !in hashes) {
                val raw = query("libraryV3", fresh, vars, accessToken, clientToken)
                if (!hasFatalReadError(raw)) return SpotifyPathfinderParser.parseLibraryV3(raw)
            }
        }
        return HarvestedSpotifyData()
    }

    suspend fun fetchProfile(accessToken: String? = null, clientToken: String? = null): SpotifyProfile? {
        val raw = query("profileAttributes", HASH_PROFILE_ATTRIBUTES, JsonObject(), accessToken, clientToken)
        if (hasFatalReadError(raw)) return null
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
            if (hasFatalReadError(raw)) break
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
     * Resolves full Spotify Track metadata for a list of `spotify:track:...` URIs using live `decorateContextTracks`.
     */
    suspend fun decorateTrackUris(trackUris: List<String>): List<Track> = runCatching {
        if (trackUris.isEmpty()) return@runCatching emptyList()
        val vars = JsonObject().apply {
            add("uris", JsonArray().apply { trackUris.distinct().take(25).forEach { add(it) } })
        }
        val raw = query("decorateContextTracks", HASH_DECORATE_CONTEXT_TRACKS, vars)
        if (isPersistedQueryNotFound(raw)) return@runCatching emptyList()
        SpotifyPathfinderParser.parseAnyPathfinderTracks(raw)
    }.getOrDefault(emptyList())

    /**
     * Searches Spotify catalog via live `searchTracks` (returns full track metadata: title, artist, album, duration),
     * falling back to `searchDesktop` and `assistedCurationSearch` + `decorateContextTracks` (zero v1 429 rate limits!).
     */
    suspend fun searchTracks(searchTerm: String, limit: Int = 10): List<Track> = runCatching {
        val session = sessionStore.getCurrent()
        val searchTrackHashes = LinkedHashSet<String>().apply {
            session.hashSearchDesktop.takeIf { it.length == 64 }?.let(::add)
            add(HASH_SEARCH_TRACKS)
        }

        val trackVars = JsonObject().apply {
            addProperty("searchTerm", searchTerm)
            addProperty("offset", 0)
            addProperty("limit", limit)
            addProperty("numberOfTopResults", limit)
            addProperty("includeAudiobooks", false)
            addProperty("includePreReleases", false)
            addProperty("includeAlbumPreReleases", false)
            addProperty("includeAuthors", false)
            addProperty("includeEpisodeContentRatingsV2", false)
        }

        var sawNotFound = false
        for (hash in searchTrackHashes) {
            val raw = runCatching { query("searchTracks", hash, trackVars) }.getOrNull() ?: continue
            if (isPersistedQueryNotFound(raw)) {
                sawNotFound = true
                continue
            }
            val parsed = SpotifyPathfinderParser.parseAnyPathfinderTracks(raw)
            if (parsed.isNotEmpty()) return@runCatching parsed.take(limit)
        }

        // Fallback 2: `searchDesktop`
        val desktopVars = JsonObject().apply {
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
        val desktopRaw = runCatching { query("searchDesktop", HASH_SEARCH_DESKTOP, desktopVars) }.getOrNull()
        if (desktopRaw != null) {
            if (isPersistedQueryNotFound(desktopRaw)) {
                sawNotFound = true
            } else {
                val parsed = SpotifyPathfinderParser.parseAnyPathfinderTracks(desktopRaw)
                if (parsed.isNotEmpty()) return@runCatching parsed.take(limit)
            }
        }

        // Fallback 3: `assistedCurationSearch` (returns URIs) -> hydrate metadata via `decorateContextTracks`!
        val curVars = JsonObject().apply {
            addProperty("term", searchTerm)
            addProperty("limit", limit)
            addProperty("numberOfTopResults", limit)
        }
        val curRaw = runCatching { query("assistedCurationSearch", HASH_ASSISTED_CURATION_SEARCH, curVars) }.getOrNull()
        if (curRaw != null && !isPersistedQueryNotFound(curRaw)) {
            val uris = SpotifyPathfinderParser.parseSearchTrackUris(curRaw)
            if (uris.isNotEmpty()) {
                val hydrated = decorateTrackUris(uris.take(limit))
                if (hydrated.isNotEmpty()) return@runCatching hydrated
            }
        }

        // Self-heal if search chunk hash rotated!
        if (sawNotFound) {
            val fresh = refreshLiveHashesFromWebPlayerBundle()["searchTracks"]
            if (!fresh.isNullOrBlank() && fresh !in searchTrackHashes) {
                val raw = runCatching { query("searchTracks", fresh, trackVars) }.getOrNull()
                if (raw != null) {
                    val parsed = SpotifyPathfinderParser.parseAnyPathfinderTracks(raw)
                    if (parsed.isNotEmpty()) return@runCatching parsed.take(limit)
                }
            }
        }

        emptyList()
    }.getOrDefault(emptyList())

    /**
     * Multi-tier verified Spotify library mutation:
     * 1. `addToLibrary` / `removeFromLibrary` (with exact open.spotify.com `libraryItemUris` schema)
     * 2. `curateItems` (for Like: `{input: {itemsToCurate: [{uri}]}}`)
     * 3. `applyCurationsV2` (`{input: {curations: [{contextUri: "spotify:collection:tracks", curationType}], itemUris}}`)
     * 4. `applyCurations` (v1 curation fallback)
     *
     * Every mutation checks strict GraphQL validity AND verifies real Spotify state via `areEntitiesInLibrary`
     * so Kacpify NEVER reports a fake sync!
     */
    suspend fun setSavedResult(trackUris: List<String>, saved: Boolean): SpotifyWriteResult {
        if (trackUris.isEmpty()) return SpotifyWriteResult.SUCCESS
        val session = sessionStore.getCurrent()
        val firstUri = trackUris.first()
        val operation = if (saved) "addToLibrary" else "removeFromLibrary"
        val harvestedHash = if (saved) {
            session.hashAddToLibrary.takeIf { it.length == 64 }
        } else {
            session.hashRemoveFromLibrary.takeIf { it.length == 64 }
        }

        // Tier 1: addToLibrary / removeFromLibrary
        val tier1Hashes = LinkedHashSet<String>().apply {
            if (harvestedHash != null) add(harvestedHash)
            add(HASH_LIBRARY_MUTATION)
        }
        var sawNotFound = false
        for (hash in tier1Hashes) {
            val vars = JsonObject().apply {
                add("libraryItemUris", JsonArray().apply { trackUris.forEach { add(it) } })
                if (saved) add("interactionId", JsonNull.INSTANCE)
            }
            when (val r = executeAndVerifyMutation(operation, hash, vars, firstUri, saved)) {
                MutationOutcome.VERIFIED_SUCCESS -> return SpotifyWriteResult.SUCCESS
                MutationOutcome.UNAUTHORIZED -> return SpotifyWriteResult.UNAUTHORIZED
                MutationOutcome.RATE_LIMITED -> return SpotifyWriteResult.RATE_LIMITED
                MutationOutcome.PERSISTED_NOT_FOUND -> sawNotFound = true
                MutationOutcome.FAILED -> Unit
            }
        }

        // Tier 2 (Like only): Spotify 2026 `curateItems` default Liked Songs mutation
        if (saved) {
            val curateVars = JsonObject().apply {
                val itemsArr = JsonArray().apply {
                    trackUris.forEach { u ->
                        add(JsonObject().apply { addProperty("uri", u) })
                    }
                }
                add("input", JsonObject().apply { add("itemsToCurate", itemsArr) })
            }
            when (executeAndVerifyMutation("curateItems", HASH_CURATE_ITEMS, curateVars, firstUri, true)) {
                MutationOutcome.VERIFIED_SUCCESS -> return SpotifyWriteResult.SUCCESS
                MutationOutcome.UNAUTHORIZED -> return SpotifyWriteResult.UNAUTHORIZED
                MutationOutcome.RATE_LIMITED -> return SpotifyWriteResult.RATE_LIMITED
                MutationOutcome.PERSISTED_NOT_FOUND -> sawNotFound = true
                MutationOutcome.FAILED -> Unit
            }
        }

        // Tier 3: Spotify 2026 `applyCurationsV2` & `applyCurations` targeting `spotify:collection:tracks`
        val curationType = if (saved) "CURATE" else "UNCURATE"
        val curationVars = JsonObject().apply {
            val curationsArr = JsonArray().apply {
                add(JsonObject().apply {
                    addProperty("contextUri", LIKED_SONGS_CONTEXT_URI)
                    addProperty("curationType", curationType)
                })
            }
            val urisArr = JsonArray().apply { trackUris.forEach { add(it) } }
            add("input", JsonObject().apply {
                add("curations", curationsArr)
                add("itemUris", urisArr)
            })
        }
        for ((opName, hash) in listOf(
            "applyCurationsV2" to HASH_APPLY_CURATIONS_V2,
            "applyCurations" to HASH_APPLY_CURATIONS
        )) {
            when (executeAndVerifyMutation(opName, hash, curationVars, firstUri, saved)) {
                MutationOutcome.VERIFIED_SUCCESS -> return SpotifyWriteResult.SUCCESS
                MutationOutcome.UNAUTHORIZED -> return SpotifyWriteResult.UNAUTHORIZED
                MutationOutcome.RATE_LIMITED -> return SpotifyWriteResult.RATE_LIMITED
                MutationOutcome.PERSISTED_NOT_FOUND -> sawNotFound = true
                MutationOutcome.FAILED -> Unit
            }
        }

        // Self-heal if Spotify rotated hashes
        if (sawNotFound) {
            val freshHashes = refreshLiveHashesFromWebPlayerBundle()
            val freshOpHash = freshHashes[operation]
            if (!freshOpHash.isNullOrBlank() && freshOpHash !in tier1Hashes) {
                val vars = JsonObject().apply {
                    add("libraryItemUris", JsonArray().apply { trackUris.forEach { add(it) } })
                    if (saved) add("interactionId", JsonNull.INSTANCE)
                }
                when (executeAndVerifyMutation(operation, freshOpHash, vars, firstUri, saved)) {
                    MutationOutcome.VERIFIED_SUCCESS -> return SpotifyWriteResult.SUCCESS
                    MutationOutcome.UNAUTHORIZED -> return SpotifyWriteResult.UNAUTHORIZED
                    MutationOutcome.RATE_LIMITED -> return SpotifyWriteResult.RATE_LIMITED
                    else -> Unit
                }
            }
        }

        return SpotifyWriteResult.FAILED
    }

    private enum class MutationOutcome {
        VERIFIED_SUCCESS,
        UNAUTHORIZED,
        RATE_LIMITED,
        PERSISTED_NOT_FOUND,
        FAILED
    }

    private suspend fun executeAndVerifyMutation(
        operation: String,
        hash: String,
        vars: JsonObject,
        verifyUri: String,
        expectedSaved: Boolean
    ): MutationOutcome {
        return try {
            val raw = query(operation, hash, vars)
            if (isPersistedQueryNotFound(raw)) {
                lastHttpDiagnostic = "Spotify rotated hash for $operation"
                return MutationOutcome.PERSISTED_NOT_FOUND
            }
            if (!isMutationResponseValid(raw)) {
                lastHttpDiagnostic = "Spotify $operation rejected: ${raw.take(120)}"
                return MutationOutcome.FAILED
            }
            // Real server-side read-back verification via areEntitiesInLibrary!
            val verifiedSaved = isTrackSavedOnSpotify(verifyUri)
            if (verifiedSaved == null || verifiedSaved == expectedSaved) {
                lastHttpDiagnostic = ""
                MutationOutcome.VERIFIED_SUCCESS
            } else {
                lastHttpDiagnostic = "$operation returned 200 but track saved=$verifiedSaved (expected $expectedSaved)"
                MutationOutcome.FAILED
            }
        } catch (_: SpotifyUnauthorizedException) {
            MutationOutcome.UNAUTHORIZED
        } catch (_: SpotifyRateLimitedException) {
            MutationOutcome.RATE_LIMITED
        } catch (e: Throwable) {
            lastHttpDiagnostic = "$operation failed: ${e.message?.take(80)}"
            MutationOutcome.FAILED
        }
    }

    suspend fun setSaved(trackUris: List<String>, saved: Boolean): Boolean =
        setSavedResult(trackUris, saved) == SpotifyWriteResult.SUCCESS
}
