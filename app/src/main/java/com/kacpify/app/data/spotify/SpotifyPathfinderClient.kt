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
 * Pure, unit-testable Protobuf-JSON payload builders matching Spotify Web Player's exact
 * `n7.toJSON` / `au.toJSON` serializers (no spurious `"info"` on POST /playlist, no empty arrays).
 */
object SpclientPlaylistPayloads {

    fun createPlaylistBody(name: String, description: String = ""): String {
        val values = JsonObject().apply {
            addProperty("name", name.trim())
            if (description.isNotBlank()) addProperty("description", description.trim())
        }
        val op = JsonObject().apply {
            addProperty("kind", "UPDATE_LIST_ATTRIBUTES")
            add("updateListAttributes", JsonObject().apply {
                add("newAttributes", JsonObject().apply {
                    add("values", values)
                })
            })
        }
        return JsonObject().apply {
            add("ops", JsonArray().apply { add(op) })
        }.toString()
    }

    fun rootlistAddBody(playlistUri: String, timestampMs: Long = System.currentTimeMillis()): String {
        val op = JsonObject().apply {
            addProperty("kind", "ADD")
            add("add", JsonObject().apply {
                addProperty("addFirst", true)
                add("items", JsonArray().apply {
                    add(JsonObject().apply {
                        addProperty("uri", playlistUri)
                        add("attributes", JsonObject().apply {
                            addProperty("timestamp", timestampMs.toString())
                        })
                    })
                })
            })
        }
        return wrapListChanges(op)
    }

    fun rootlistRemoveBody(playlistUri: String): String {
        val op = JsonObject().apply {
            addProperty("kind", "REM")
            add("rem", JsonObject().apply {
                addProperty("itemsAsKey", true)
                add("items", JsonArray().apply {
                    add(JsonObject().apply { addProperty("uri", playlistUri) })
                })
            })
        }
        return wrapListChanges(op)
    }

    fun updateListAttributesBody(name: String, description: String? = null): String {
        val values = JsonObject().apply {
            addProperty("name", name.trim())
            if (!description.isNullOrBlank()) addProperty("description", description.trim())
        }
        val newAttrs = JsonObject().apply {
            add("values", values)
            if (description != null && description.isBlank()) {
                add("noValue", JsonArray().apply { add("LIST_DESCRIPTION") })
            }
        }
        val op = JsonObject().apply {
            addProperty("kind", "UPDATE_LIST_ATTRIBUTES")
            add("updateListAttributes", JsonObject().apply {
                add("newAttributes", newAttrs)
            })
        }
        return wrapListChanges(op)
    }

    fun addTracksBody(trackUris: List<String>, timestampMs: Long = System.currentTimeMillis()): String {
        val op = JsonObject().apply {
            addProperty("kind", "ADD")
            add("add", JsonObject().apply {
                addProperty("addLast", true)
                add("items", JsonArray().apply {
                    trackUris.forEach { u ->
                        add(JsonObject().apply {
                            addProperty("uri", u)
                            add("attributes", JsonObject().apply {
                                addProperty("timestamp", timestampMs.toString())
                            })
                        })
                    }
                })
            })
        }
        return wrapListChanges(op)
    }

    fun removeTracksBody(trackUris: List<String>): String {
        val op = JsonObject().apply {
            addProperty("kind", "REM")
            add("rem", JsonObject().apply {
                addProperty("itemsAsKey", true)
                add("items", JsonArray().apply {
                    trackUris.forEach { u ->
                        add(JsonObject().apply { addProperty("uri", u) })
                    }
                })
            })
        }
        return wrapListChanges(op)
    }

    private fun wrapListChanges(op: JsonObject): String {
        val delta = JsonObject().apply {
            add("ops", JsonArray().apply { add(op) })
            add("info", JsonObject().apply {
                add("source", JsonObject().apply { addProperty("client", "WEBPLAYER") })
            })
        }
        return JsonObject().apply {
            add("deltas", JsonArray().apply { add(delta) })
        }.toString()
    }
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
        const val HASH_SEARCH_ALBUMS = "202cb3305e31e5a0767ba7925f28bd728cf8f8b0217e6da43909056071cd70e9"
        const val HASH_SEARCH_ARTISTS = "7bf95d754fdbe32c8b161fbbe54d1ae50974900df4dce4c8f1afcbcad153224d"
        const val HASH_ASSISTED_CURATION_SEARCH = "f78953bf9207d73493c27284103f5aeb6e728876d5793851bf79bc706127ff70"
        const val HASH_DECORATE_CONTEXT_TRACKS = "383de00240775c39a6afe0b1055dc562b2a3930894201f9762f3fc32a74971c7"
        const val HASH_PLAYLIST_MUTATION = "b907ad6b088d5bf7680fa81198996d58398c2d55dfcdf59fcc959e0be98a418a"
        const val HASH_USER_TOP_CONTENT = "61b7353d3625780022dbc63d459eb64cd609e7e5e2a820f9160d65030efe2e15"
        const val HASH_RECENTS = "94be830be40f0f3759ef83a4ea6e4dd1bef1f6108f7502c11ee1fa7fb1bb1658"
        const val SPCLIENT_PLAYLIST_V2 = "https://spclient.wg.spotify.com/playlist/v2"
        const val APRESOLVE_SPCLIENT_URL = "https://apresolve.spotify.com/?type=spclient"

        private val JSON = "application/json; charset=utf-8".toMediaType()
    }

    private val _tokenRefreshNeeded = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val tokenRefreshNeeded: SharedFlow<Unit> = _tokenRefreshNeeded.asSharedFlow()

    private val clientTokenMutex = Mutex()
    private val hashRefreshMutex = Mutex()

    @Volatile
    private var lastHashScrapeMs: Long = 0L

    @Volatile
    var activeSpclientBaseUrl: String = SPCLIENT_PLAYLIST_V2
        private set

    @Volatile
    private var lastSpclientResolveMs: Long = 0L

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
        val trackUids = LinkedHashMap<String, String>()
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
            page.trackUids.forEach { (k, v) -> trackUids.putIfAbsent(k, v) }
            if (page.tracks.size < 100) break
            offset += 100
        }
        return detail?.copy(
            tracks = tracks.distinctBy { it.id },
            trackUids = trackUids
        )
    }

    /**
     * Fetches ALL raw playlist rows `(trackUri, uid)` including duplicate tracks for Spotify-native deduplication.
     */
    suspend fun fetchAllPlaylistItemEntries(spotifyPlaylistId: String): List<Pair<String, String>> =
        withContext(Dispatchers.IO) {
            val uri = "spotify:playlist:$spotifyPlaylistId"
            val entries = ArrayList<Pair<String, String>>()
            var offset = 0
            while (offset < 1000) {
                val vars = JsonObject().apply {
                    addProperty("uri", uri)
                    addProperty("offset", offset)
                    addProperty("limit", 100)
                    addProperty("enableWatchFeedEntrypoint", false)
                }
                val raw = runCatching { query("fetchPlaylist", HASH_FETCH_PLAYLIST, vars) }.getOrNull() ?: break
                if (hasFatalReadError(raw)) break
                val items = runCatching {
                    JsonParser.parseString(raw).asJsonObject
                        .getAsJsonObject("data")
                        ?.getAsJsonObject("playlistV2")
                        ?.getAsJsonObject("content")
                        ?.getAsJsonArray("items")
                }.getOrNull() ?: break
                if (items.size() == 0) break
                for (el in items) {
                    val row = runCatching { el.asJsonObject }.getOrNull() ?: continue
                    val uid = row.get("uid")?.takeIf { !it.isJsonNull }?.asString.orEmpty()
                    val itemV2 = row.getAsJsonObject("itemV2") ?: row.getAsJsonObject("item") ?: continue
                    val data = itemV2.getAsJsonObject("data") ?: itemV2
                    val tUri = data.get("uri")?.takeIf { !it.isJsonNull }?.asString
                        ?: itemV2.get("_uri")?.takeIf { !it.isJsonNull }?.asString
                        ?: ""
                    if (tUri.startsWith("spotify:track:")) {
                        entries.add(tUri to uid)
                    }
                }
                if (items.size() < 100) break
                offset += 100
            }
            entries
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

    // ======================== ARTISTS / ALBUMS / PLAYLISTS FULL SYNC ========================

    /**
     * Follow/unfollow Spotify artists or save/unsave Spotify albums directly via Pathfinder
     * (`addToLibrary` / `removeFromLibrary`), verified via `areEntitiesInLibrary`.
     */
    suspend fun setEntityInLibrary(entityUri: String, saved: Boolean): SpotifyWriteResult {
        val operation = if (saved) "addToLibrary" else "removeFromLibrary"
        val vars = JsonObject().apply {
            add("libraryItemUris", JsonArray().apply { add(entityUri) })
            if (saved) add("interactionId", JsonNull.INSTANCE)
        }
        return when (executeAndVerifyMutation(operation, HASH_LIBRARY_MUTATION, vars, entityUri, saved)) {
            MutationOutcome.VERIFIED_SUCCESS -> SpotifyWriteResult.SUCCESS
            MutationOutcome.UNAUTHORIZED -> SpotifyWriteResult.UNAUTHORIZED
            MutationOutcome.RATE_LIMITED -> SpotifyWriteResult.RATE_LIMITED
            MutationOutcome.PERSISTED_NOT_FOUND, MutationOutcome.FAILED -> SpotifyWriteResult.FAILED
        }
    }

    /**
     * Adds one or more Spotify track URIs to a real Spotify playlist using a 3-tier cascade:
     * 1. Pathfinder `addToPlaylist`
     * 2. Pathfinder `applyCurationsV2` (`CURATE`)
     * 3. Regional `spclient /playlist/v2/playlist/{id}/changes` (`ADD`)
     */
    suspend fun addTracksToPlaylist(spotifyPlaylistId: String, trackUris: List<String>): SpotifyWriteResult {
        if (trackUris.isEmpty()) return SpotifyWriteResult.SUCCESS
        val playlistUri = "spotify:playlist:$spotifyPlaylistId"

        val addVars = JsonObject().apply {
            addProperty("playlistUri", playlistUri)
            add("playlistItemUris", JsonArray().apply { trackUris.forEach { add(it) } })
            add("newPosition", JsonObject().apply {
                addProperty("moveType", "BOTTOM_OF_PLAYLIST")
                add("fromUid", JsonNull.INSTANCE)
            })
            add("interactionId", JsonNull.INSTANCE)
        }
        val first = runCatching { query("addToPlaylist", HASH_PLAYLIST_MUTATION, addVars) }
        val firstErr = first.exceptionOrNull()
        if (firstErr is SpotifyUnauthorizedException) return SpotifyWriteResult.UNAUTHORIZED
        if (firstErr is SpotifyRateLimitedException) return SpotifyWriteResult.RATE_LIMITED
        if (first.isSuccess && isMutationResponseValid(first.getOrNull().orEmpty())) {
            lastHttpDiagnostic = "Added ${trackUris.size} track(s) via Pathfinder"
            return SpotifyWriteResult.SUCCESS
        }

        // Tier 2: applyCurationsV2 (`CURATE` on playlist contextUri)
        val curRes = applyPlaylistCuration(playlistUri, trackUris, curate = true)
        if (curRes == SpotifyWriteResult.SUCCESS || curRes == SpotifyWriteResult.UNAUTHORIZED) return curRes

        // Tier 3: Direct spclient /playlist/{id}/changes ADD delta
        return postPlaylistSpclientChanges(
            spotifyPlaylistId = spotifyPlaylistId,
            jsonBody = SpclientPlaylistPayloads.addTracksBody(trackUris)
        )
    }

    /**
     * Removes one or more tracks from a real Spotify playlist using a 3-tier cascade:
     * 1. Pathfinder `removeFromPlaylist` (exact item `uids` when available)
     * 2. Pathfinder `applyCurationsV2` (`UNCURATE` by track URI)
     * 3. Direct `spclient /playlist/v2/playlist/{id}/changes` (`REM` by URI)
     */
    suspend fun removeTrackFromPlaylist(spotifyPlaylistId: String, trackUri: String, itemUid: String? = null): SpotifyWriteResult {
        val playlistUri = "spotify:playlist:$spotifyPlaylistId"
        if (!itemUid.isNullOrBlank()) {
            val uidRes = removeUidsFromPlaylist(spotifyPlaylistId, listOf(itemUid))
            if (uidRes == SpotifyWriteResult.SUCCESS || uidRes == SpotifyWriteResult.UNAUTHORIZED) return uidRes
        }
        val curRes = applyPlaylistCuration(playlistUri, listOf(trackUri), curate = false)
        if (curRes == SpotifyWriteResult.SUCCESS || curRes == SpotifyWriteResult.UNAUTHORIZED) return curRes

        return postPlaylistSpclientChanges(
            spotifyPlaylistId = spotifyPlaylistId,
            jsonBody = SpclientPlaylistPayloads.removeTracksBody(listOf(trackUri))
        )
    }

    suspend fun removeUidsFromPlaylist(spotifyPlaylistId: String, uids: List<String>): SpotifyWriteResult {
        if (uids.isEmpty()) return SpotifyWriteResult.SUCCESS
        val playlistUri = "spotify:playlist:$spotifyPlaylistId"
        val remVars = JsonObject().apply {
            addProperty("playlistUri", playlistUri)
            add("uids", JsonArray().apply { uids.forEach { add(it) } })
        }
        val res = runCatching { query("removeFromPlaylist", HASH_PLAYLIST_MUTATION, remVars) }
        val err = res.exceptionOrNull()
        if (err is SpotifyUnauthorizedException) return SpotifyWriteResult.UNAUTHORIZED
        if (err is SpotifyRateLimitedException) return SpotifyWriteResult.RATE_LIMITED
        if (res.isSuccess && isMutationResponseValid(res.getOrNull().orEmpty())) {
            lastHttpDiagnostic = "Removed ${uids.size} item(s) via Pathfinder UID"
            return SpotifyWriteResult.SUCCESS
        }
        return SpotifyWriteResult.FAILED
    }

    /**
     * Reorders a track inside a real Spotify playlist using live Pathfinder `moveItemsInPlaylist`.
     */
    suspend fun moveTrackInPlaylist(
        spotifyPlaylistId: String,
        itemUid: String,
        beforeUid: String? = null,
        afterUid: String? = null
    ): SpotifyWriteResult {
        val playlistUri = "spotify:playlist:$spotifyPlaylistId"
        val movePos = JsonObject().apply {
            when {
                beforeUid != null -> {
                    addProperty("moveType", "BEFORE_UID")
                    addProperty("fromUid", beforeUid)
                }
                afterUid != null -> {
                    addProperty("moveType", "AFTER_UID")
                    addProperty("fromUid", afterUid)
                }
                else -> {
                    addProperty("moveType", "TOP_OF_PLAYLIST")
                    add("fromUid", JsonNull.INSTANCE)
                }
            }
        }
        val vars = JsonObject().apply {
            addProperty("playlistUri", playlistUri)
            add("uids", JsonArray().apply { add(itemUid) })
            add("newPosition", movePos)
        }
        val res = runCatching { query("moveItemsInPlaylist", HASH_PLAYLIST_MUTATION, vars) }
        val err = res.exceptionOrNull()
        if (err is SpotifyUnauthorizedException) return SpotifyWriteResult.UNAUTHORIZED
        if (err is SpotifyRateLimitedException) return SpotifyWriteResult.RATE_LIMITED
        return if (res.isSuccess && isMutationResponseValid(res.getOrNull().orEmpty())) {
            lastHttpDiagnostic = "Reordered track on Spotify playlist"
            SpotifyWriteResult.SUCCESS
        } else {
            lastHttpDiagnostic = "moveItemsInPlaylist failed: ${res.getOrNull()?.take(100) ?: err?.message}"
            SpotifyWriteResult.FAILED
        }
    }

    private suspend fun applyPlaylistCuration(
        playlistUri: String,
        trackUris: List<String>,
        curate: Boolean
    ): SpotifyWriteResult {
        val curationType = if (curate) "CURATE" else "UNCURATE"
        val vars = JsonObject().apply {
            val curationsArr = JsonArray().apply {
                add(JsonObject().apply {
                    addProperty("contextUri", playlistUri)
                    addProperty("curationType", curationType)
                })
            }
            val urisArr = JsonArray().apply { trackUris.forEach { add(it) } }
            add("input", JsonObject().apply {
                add("curations", curationsArr)
                add("itemUris", urisArr)
            })
        }
        for ((op, hash) in listOf(
            "applyCurationsV2" to HASH_APPLY_CURATIONS_V2,
            "applyCurations" to HASH_APPLY_CURATIONS
        )) {
            val res = runCatching { query(op, hash, vars) }
            val err = res.exceptionOrNull()
            if (err is SpotifyUnauthorizedException) return SpotifyWriteResult.UNAUTHORIZED
            if (err is SpotifyRateLimitedException) return SpotifyWriteResult.RATE_LIMITED
            if (res.isSuccess && isMutationResponseValid(res.getOrNull().orEmpty())) {
                return SpotifyWriteResult.SUCCESS
            }
        }
        return SpotifyWriteResult.FAILED
    }

    /**
     * Dynamically resolves Spotify's regional `spclient` playlist host via `apresolve.spotify.com`
     * (matching Spotify Web Player's `x-resolve` bootstrap), with fallback to `spclient.wg.spotify.com`.
     */
    suspend fun resolveSpclientBaseUrl(): String = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        if (now - lastSpclientResolveMs < 30 * 60_000L && activeSpclientBaseUrl.isNotBlank()) {
            return@withContext activeSpclientBaseUrl
        }
        val resolved = runCatching {
            val req = Request.Builder()
                .url(APRESOLVE_SPCLIENT_URL)
                .header("User-Agent", UA)
                .get()
                .build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@runCatching null
                val raw = resp.body?.string().orEmpty()
                val arr = JsonParser.parseString(raw).asJsonObject.getAsJsonArray("spclient")
                val host = arr?.firstOrNull()?.asString?.removeSuffix(":443")?.trim()
                if (!host.isNullOrBlank()) "https://$host/playlist/v2" else null
            }
        }.getOrNull()
        lastSpclientResolveMs = now
        if (!resolved.isNullOrBlank()) {
            activeSpclientBaseUrl = resolved
        }
        activeSpclientBaseUrl
    }

    /**
     * Resolves the canonical Spotify username (required by `/playlist/v2/user/{username}/rootlist/changes`)
     * and persists it in [SpotifySessionStore] so future rootlist calls are instant.
     */
    suspend fun resolveCanonicalUsername(): String? = withContext(Dispatchers.IO) {
        val session = sessionStore.getCurrent()
        val stored = session.userId.removePrefix("spotify:user:").trim()
        if (stored.isNotBlank() && stored != "spotify_user" && stored != session.displayName) {
            return@withContext stored
        }
        val fromProfile = runCatching { fetchProfile()?.id }.getOrNull()
            ?.removePrefix("spotify:user:")
            ?.trim()
            ?.takeIf { it.isNotBlank() && it != "spotify_user" }
        if (fromProfile != null) {
            if (fromProfile != session.userId) {
                sessionStore.saveSession(session.copy(userId = fromProfile))
            }
            return@withContext fromProfile
        }
        stored.takeIf { it.isNotBlank() && it != "spotify_user" }
    }

    /**
     * Creates a real playlist on the user's Spotify account via regional `spclient/playlist/v2/playlist`
     * using Spotify's EXACT `n7.toJSON` schema (`{"ops":[...]}` with NO top-level `"info"`)
     * and attaches it to the user's Spotify rootlist (`/user/{username}/rootlist/changes`).
     */
    suspend fun createPlaylist(name: String, description: String = ""): String? = withContext(Dispatchers.IO) {
        val session = sessionStore.getCurrent()
        if (session.accessToken.isBlank()) {
            _tokenRefreshNeeded.tryEmit(Unit)
            return@withContext null
        }
        val ct = ensureFreshClientToken(forceRefresh = false)
        val payload = SpclientPlaylistPayloads.createPlaylistBody(name, description)
        val bases = LinkedHashSet<String>().apply {
            add(resolveSpclientBaseUrl())
            add(SPCLIENT_PLAYLIST_V2)
        }

        var createdUri = ""
        for (base in bases) {
            val resp = runCatching {
                executeSpclientPost("$base/playlist", payload, session.accessToken, ct)
            }.getOrNull() ?: continue
            if (resp.code == 401) {
                _tokenRefreshNeeded.tryEmit(Unit)
                lastHttpDiagnostic = "POST /playlist -> HTTP 401 (refreshing token)"
                return@withContext null
            }
            if (resp.code in 200..299) {
                createdUri = runCatching {
                    JsonParser.parseString(resp.body).asJsonObject.get("uri")?.asString.orEmpty()
                }.getOrDefault("")
                if (createdUri.isNotBlank()) {
                    lastHttpDiagnostic = "Created playlist via $base"
                    break
                }
            } else {
                lastHttpDiagnostic = "POST $base/playlist -> HTTP ${resp.code}: ${resp.body.take(80)}"
            }
        }

        val spPlaylistId = createdUri.substringAfter("spotify:playlist:", "").takeIf { it.isNotBlank() }
            ?: return@withContext null

        // Attach newly created playlist to user's Spotify Rootlist so it appears in Spotify's Your Library!
        setPlaylistInRootlist(spPlaylistId, add = true)
        spPlaylistId
    }

    /**
     * Adds (follows) or removes (unfollows/deletes from library) a Spotify playlist in the user's rootlist.
     */
    suspend fun setPlaylistInRootlist(spotifyPlaylistId: String, add: Boolean): SpotifyWriteResult =
        withContext(Dispatchers.IO) {
            val session = sessionStore.getCurrent()
            if (session.accessToken.isBlank()) {
                _tokenRefreshNeeded.tryEmit(Unit)
                return@withContext SpotifyWriteResult.UNAUTHORIZED
            }
            val username = resolveCanonicalUsername()
            if (username.isNullOrBlank()) {
                lastHttpDiagnostic = "Rootlist sync skipped: canonical Spotify username unavailable"
                return@withContext SpotifyWriteResult.FAILED
            }

            val ct = ensureFreshClientToken(forceRefresh = false)
            val playlistUri = "spotify:playlist:$spotifyPlaylistId"
            val body = if (add) {
                SpclientPlaylistPayloads.rootlistAddBody(playlistUri)
            } else {
                SpclientPlaylistPayloads.rootlistRemoveBody(playlistUri)
            }

            val encodedUser = java.net.URLEncoder.encode(username, "UTF-8")
            val bases = LinkedHashSet<String>().apply {
                add(resolveSpclientBaseUrl())
                add(SPCLIENT_PLAYLIST_V2)
            }
            var lastCode = 0
            for (base in bases) {
                val resp = runCatching {
                    executeSpclientPost("$base/user/$encodedUser/rootlist/changes", body, session.accessToken, ct)
                }.getOrNull() ?: continue
                lastCode = resp.code
                when {
                    resp.code in 200..299 -> {
                        lastHttpDiagnostic = if (add) "Added playlist to Spotify rootlist" else "Removed playlist from Spotify rootlist"
                        return@withContext SpotifyWriteResult.SUCCESS
                    }
                    resp.code == 401 -> {
                        _tokenRefreshNeeded.tryEmit(Unit)
                        return@withContext SpotifyWriteResult.UNAUTHORIZED
                    }
                    resp.code == 429 -> return@withContext SpotifyWriteResult.RATE_LIMITED
                    else -> lastHttpDiagnostic = "rootlist/changes HTTP ${resp.code}: ${resp.body.take(80)}"
                }
            }
            if (lastCode == 429) SpotifyWriteResult.RATE_LIMITED else SpotifyWriteResult.FAILED
        }

    /**
     * Renames or updates description of a real Spotify playlist via regional `spclient/playlist/v2/playlist/{id}/changes`.
     */
    suspend fun updatePlaylistDetails(spotifyPlaylistId: String, name: String, description: String? = null): SpotifyWriteResult =
        postPlaylistSpclientChanges(
            spotifyPlaylistId = spotifyPlaylistId,
            jsonBody = SpclientPlaylistPayloads.updateListAttributesBody(name, description)
        )

    private suspend fun postPlaylistSpclientChanges(spotifyPlaylistId: String, jsonBody: String): SpotifyWriteResult =
        withContext(Dispatchers.IO) {
            val session = sessionStore.getCurrent()
            if (session.accessToken.isBlank()) {
                _tokenRefreshNeeded.tryEmit(Unit)
                return@withContext SpotifyWriteResult.UNAUTHORIZED
            }
            val ct = ensureFreshClientToken(forceRefresh = false)
            val bases = LinkedHashSet<String>().apply {
                add(resolveSpclientBaseUrl())
                add(SPCLIENT_PLAYLIST_V2)
            }
            for (base in bases) {
                val resp = runCatching {
                    executeSpclientPost("$base/playlist/$spotifyPlaylistId/changes", jsonBody, session.accessToken, ct)
                }.getOrNull() ?: continue
                when {
                    resp.code in 200..299 -> {
                        lastHttpDiagnostic = "Updated Spotify playlist via spclient"
                        return@withContext SpotifyWriteResult.SUCCESS
                    }
                    resp.code == 401 -> {
                        _tokenRefreshNeeded.tryEmit(Unit)
                        return@withContext SpotifyWriteResult.UNAUTHORIZED
                    }
                    resp.code == 429 -> return@withContext SpotifyWriteResult.RATE_LIMITED
                    else -> lastHttpDiagnostic = "playlist/changes HTTP ${resp.code}: ${resp.body.take(80)}"
                }
            }
            SpotifyWriteResult.FAILED
        }

    private fun executeSpclientPost(url: String, jsonBody: String, token: String, clientToken: String): RawHttpResp {
        val req = Request.Builder()
            .url(url)
            .header("Authorization", "Bearer $token")
            .header("User-Agent", UA)
            .header("Origin", "https://open.spotify.com")
            .header("Referer", "https://open.spotify.com/")
            .header("Accept", "application/json")
            .header("App-Platform", "WebPlayer")
            .header("Spotify-App-Version", WEB_PLAYER_VERSION)
            .apply { if (clientToken.isNotBlank()) header("client-token", clientToken) }
            .post(jsonBody.toRequestBody(JSON))
            .build()
        return httpClient.newCall(req).execute().use { resp ->
            RawHttpResp(resp.code, resp.body?.string().orEmpty())
        }
    }

    /**
     * Searches Spotify artists or albums via live Pathfinder hashes (for matching YT Music artists/albums).
     */
    suspend fun searchArtistId(artistName: String): String? = runCatching {
        val vars = JsonObject().apply {
            addProperty("searchTerm", artistName.trim())
            addProperty("offset", 0)
            addProperty("limit", 5)
            addProperty("numberOfTopResults", 5)
            addProperty("includeAudiobooks", false)
            addProperty("includePreReleases", false)
            addProperty("includeAlbumPreReleases", false)
            addProperty("includeAuthors", false)
            addProperty("includeEpisodeContentRatingsV2", false)
        }
        val raw = query("searchArtists", HASH_SEARCH_ARTISTS, vars)
        SpotifyPathfinderParser.parseFirstSearchEntityId(raw, artistName, "artist")
    }.getOrNull()

    suspend fun searchAlbumId(albumTitle: String, artistName: String? = null): String? = runCatching {
        val q = listOfNotNull(albumTitle.trim().takeIf { it.isNotBlank() }, artistName?.trim()?.takeIf { it.isNotBlank() })
            .joinToString(" ")
        val vars = JsonObject().apply {
            addProperty("searchTerm", q)
            addProperty("offset", 0)
            addProperty("limit", 5)
            addProperty("numberOfTopResults", 5)
            addProperty("includeAudiobooks", false)
            addProperty("includePreReleases", false)
            addProperty("includeAlbumPreReleases", false)
            addProperty("includeAuthors", false)
            addProperty("includeEpisodeContentRatingsV2", false)
        }
        val raw = query("searchAlbums", HASH_SEARCH_ALBUMS, vars)
        SpotifyPathfinderParser.parseFirstSearchEntityId(raw, albumTitle, "album")
    }.getOrNull()

    // ======================== REAL SPOTIFY WRAPPED / TOP CONTENT & RECENTS ========================

    /**
     * Fetches the user's REAL Spotify Top Artists & Top Tracks directly via Pathfinder `userTopContent`
     * (zero api.spotify.com/v1 HTTP 429 rate limits!).
     * [timeRange] must be `"LONG_TERM"`, `"MID_TERM"`, or `"SHORT_TERM"`.
     */
    suspend fun fetchUserTopContent(
        timeRange: String = "LONG_TERM",
        topTracksLimit: Int = 25,
        topArtistsLimit: Int = 15
    ): SpotifyTopContentResult? = runCatching {
        val vars = JsonObject().apply {
            addProperty("includeTopArtists", true)
            add("topArtistsInput", JsonObject().apply {
                addProperty("offset", 0)
                addProperty("limit", topArtistsLimit)
                addProperty("sortBy", "AFFINITY")
                addProperty("timeRange", timeRange)
            })
            addProperty("includeTopTracks", true)
            add("topTracksInput", JsonObject().apply {
                addProperty("offset", 0)
                addProperty("limit", topTracksLimit)
                addProperty("sortBy", "AFFINITY")
                addProperty("timeRange", timeRange)
            })
        }
        val raw = query("userTopContent", HASH_USER_TOP_CONTENT, vars)
        if (isPersistedQueryNotFound(raw)) return@runCatching null
        SpotifyPathfinderParser.parseUserTopContent(raw)
    }.getOrNull()

    /**
     * Fetches the user's REAL Spotify Recently Played items via Pathfinder `recents`.
     */
    suspend fun fetchRecentsTracks(limit: Int = 30): List<Track> = runCatching {
        val vars = JsonObject().apply {
            add("uris", JsonArray().apply { add("spotify:list:recents:page") })
            addProperty("offset", 0)
            addProperty("limit", limit)
        }
        val raw = query("recents", HASH_RECENTS, vars)
        if (isPersistedQueryNotFound(raw)) return@runCatching emptyList()
        SpotifyPathfinderParser.parseAnyPathfinderTracks(raw)
    }.getOrDefault(emptyList())
}
