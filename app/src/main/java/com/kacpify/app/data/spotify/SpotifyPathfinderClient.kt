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
 * - Uses verified live open.spotify.com persisted-query hashes & variable schemas.
 * - Automatically mints fresh Spotify `client-token` via https://clienttoken.spotify.com/v1/clienttoken
 *   whenever missing or rejected (HTTP 400/403), with zero WebView overhead.
 * - Self-heals rotated GraphQL persisted-query hashes directly from open.spotify.com's public JS bundle
 *   if Spotify ever returns PersistedQueryNotFound.
 * - Tolerates GraphQL partial errors on individual unavailable/local tracks when `data` is valid!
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
        private const val UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/134.0.0.0 Safari/537.36"

        // Verified live against open.spotify.com web-player bundle
        const val HASH_FETCH_LIBRARY_TRACKS = "087278b20b743578a6262c2b0b4bcd20d879c503cc359a2285baf083ef944240"
        const val HASH_LIBRARY_V3 = "83c39c86ce0bd2f045ba068154ef1bf7a75483951fa1c7f1bf28a77b9540f38c"
        const val HASH_LIBRARY_V3_ALT = "973e511ca44261fda7eebac8b653155e7caee3675abb4fb110cc1b8c78b091c3"
        const val HASH_PROFILE_ATTRIBUTES = "08ffb4730af3746e04a8301396f20875dbbce10c75243803091a9274eacc8ac0"
        const val HASH_FETCH_PLAYLIST = "9d10e82a075b6d371a5a8161fc8b1b802ca55971d52bb79d127a0251a432c57e"
        const val HASH_LIBRARY_MUTATION = "896ebcb47815681340860d121cb5d494e157e2a78d3950385cd54e0393c67148"
        const val HASH_ADD_TO_LIBRARY_ALT = "7c5a69420e2bfae3da5cc4e14cbc8bb3f6090f80afc00ffc179177f19be3f33d"
        const val HASH_ASSISTED_CURATION_SEARCH = "f78953bf9207d73493c27284103f5aeb6e728876d5793851bf79bc706127ff70"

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

    private fun hasFatalGraphQlError(raw: String): Boolean {
        if (raw.isBlank()) return true
        if (isPersistedQueryNotFound(raw)) return true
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
     * Self-heals rotated Spotify GraphQL persisted-query hashes directly from open.spotify.com's public JS bundle.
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

                val wanted = setOf(
                    "fetchLibraryTracks",
                    "addToLibrary",
                    "removeFromLibrary",
                    "libraryV3",
                    "assistedCurationSearch"
                )
                val regex = Regex(""""(fetchLibraryTracks|addToLibrary|removeFromLibrary|libraryV3|assistedCurationSearch)","(?:query|mutation)","([0-9a-f]{64})"""")
                for (m in regex.findAll(js)) {
                    val op = m.groupValues[1]
                    val h = m.groupValues[2]
                    if (op in wanted && h.length == 64) {
                        extracted[op] = h
                    }
                }
            }

            if (extracted.isNotEmpty()) {
                val mapped = HashMap(extracted)
                extracted["assistedCurationSearch"]?.let { mapped["searchDesktop"] = it }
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

        // If Spotify rejected our client-token (HTTP 400 or 403), mint a fresh client-token and retry once!
        if (firstResp.code == 400 || firstResp.code == 403) {
            val freshCt = ensureFreshClientToken(forceRefresh = true)
            if (freshCt.length >= 40 && freshCt != ct) {
                val retryResp = executePathfinderPost(operation, hash, variables, token, freshCt)
                return@withContext handleResponse(operation, retryResp)
            }
            // If 403 persists even with a brand-new client-token, Bearer token likely needs refresh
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
            // IMPORTANT: Do NOT discard valid data if Spotify returned partial GraphQL errors
            // for an individual unavailable/local track!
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
            if (!hasFatalGraphQlError(raw)) {
                return SpotifyPathfinderParser.parseLibraryV3(raw)
            }
        }
        if (sawNotFound) {
            val fresh = refreshLiveHashesFromWebPlayerBundle()["libraryV3"]
            if (!fresh.isNullOrBlank() && fresh !in hashes) {
                val raw = query("libraryV3", fresh, vars, accessToken, clientToken)
                if (!hasFatalGraphQlError(raw)) return SpotifyPathfinderParser.parseLibraryV3(raw)
            }
        }
        return HarvestedSpotifyData()
    }

    suspend fun fetchProfile(accessToken: String? = null, clientToken: String? = null): SpotifyProfile? {
        val raw = query("profileAttributes", HASH_PROFILE_ATTRIBUTES, JsonObject(), accessToken, clientToken)
        if (hasFatalGraphQlError(raw)) return null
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
            if (hasFatalGraphQlError(raw)) break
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
     * Searches Spotify catalog via Spotify's real live `assistedCurationSearch` Pathfinder query
     * (zero api.spotify.com/v1 HTTP 429 rate limits!).
     */
    suspend fun searchTracks(searchTerm: String, limit: Int = 8): List<Track> = runCatching {
        val session = sessionStore.getCurrent()
        val hashes = LinkedHashSet<String>().apply {
            session.hashSearchDesktop.takeIf { it.length == 64 }?.let(::add)
            add(HASH_ASSISTED_CURATION_SEARCH)
        }

        val vars = JsonObject().apply {
            addProperty("term", searchTerm)
            addProperty("limit", limit)
            addProperty("numberOfTopResults", limit)
        }

        var sawNotFound = false
        for (hash in hashes) {
            val raw = query("assistedCurationSearch", hash, vars)
            if (isPersistedQueryNotFound(raw)) {
                sawNotFound = true
                continue
            }
            val parsed = SpotifyPathfinderParser.parseAnyPathfinderTracks(raw)
            if (parsed.isNotEmpty()) return@runCatching parsed.take(limit)
        }
        if (sawNotFound) {
            val fresh = refreshLiveHashesFromWebPlayerBundle()["assistedCurationSearch"]
            if (!fresh.isNullOrBlank() && fresh !in hashes) {
                val raw = query("assistedCurationSearch", fresh, vars)
                val parsed = SpotifyPathfinderParser.parseAnyPathfinderTracks(raw)
                if (parsed.isNotEmpty()) return@runCatching parsed.take(limit)
            }
        }
        emptyList()
    }.getOrDefault(emptyList())

    /**
     * Adds or removes track URIs from the user's real Spotify Liked Songs library.
     * Matches live open.spotify.com mutation payload (`libraryItemUris` + `interactionId: null` for addToLibrary),
     * self-heals rotated hashes automatically, and verifies zero fatal GraphQL errors.
     */
    suspend fun setSavedResult(trackUris: List<String>, saved: Boolean): SpotifyWriteResult {
        if (trackUris.isEmpty()) return SpotifyWriteResult.SUCCESS
        val session = sessionStore.getCurrent()
        val operation = if (saved) "addToLibrary" else "removeFromLibrary"
        val harvestedHash = if (saved) {
            session.hashAddToLibrary.takeIf { it.length == 64 }
        } else {
            session.hashRemoveFromLibrary.takeIf { it.length == 64 }
        }

        // Priority 1: Live verified hash (`896ebcb478...`) with exact open.spotify.com variables
        val attempts = linkedSetOf<Pair<String, Boolean>>().apply {
            // Pair(sha256Hash, useLibraryItemUrisSchema)
            if (harvestedHash != null) add(harvestedHash to true)
            add(HASH_LIBRARY_MUTATION to true)
            if (harvestedHash != null) add(harvestedHash to false)
            add(HASH_ADD_TO_LIBRARY_ALT to false)
        }

        var sawNotFound = false
        for ((hash, useLibraryItemUris) in attempts) {
            val res = attemptMutation(operation, hash, trackUris, saved, useLibraryItemUris)
            when (res) {
                MutationAttempt.SUCCESS -> return SpotifyWriteResult.SUCCESS
                MutationAttempt.UNAUTHORIZED -> return SpotifyWriteResult.UNAUTHORIZED
                MutationAttempt.RATE_LIMITED -> return SpotifyWriteResult.RATE_LIMITED
                MutationAttempt.PERSISTED_NOT_FOUND -> sawNotFound = true
                MutationAttempt.FAILED -> Unit
            }
        }

        if (sawNotFound) {
            val fresh = refreshLiveHashesFromWebPlayerBundle()[operation]
            if (!fresh.isNullOrBlank()) {
                val retry = attemptMutation(operation, fresh, trackUris, saved, useLibraryItemUris = true)
                if (retry == MutationAttempt.SUCCESS) return SpotifyWriteResult.SUCCESS
                if (retry == MutationAttempt.UNAUTHORIZED) return SpotifyWriteResult.UNAUTHORIZED
                if (retry == MutationAttempt.RATE_LIMITED) return SpotifyWriteResult.RATE_LIMITED
            }
        }
        return SpotifyWriteResult.FAILED
    }

    private enum class MutationAttempt { SUCCESS, UNAUTHORIZED, RATE_LIMITED, PERSISTED_NOT_FOUND, FAILED }

    private suspend fun attemptMutation(
        operation: String,
        hash: String,
        trackUris: List<String>,
        saved: Boolean,
        useLibraryItemUris: Boolean
    ): MutationAttempt {
        return try {
            val vars = JsonObject().apply {
                val arr = JsonArray().apply { trackUris.forEach { add(it) } }
                if (useLibraryItemUris) {
                    add("libraryItemUris", arr)
                    if (saved) add("interactionId", JsonNull.INSTANCE)
                } else {
                    add("uris", arr)
                }
            }
            val raw = query(operation, hash, vars)
            when {
                isPersistedQueryNotFound(raw) -> MutationAttempt.PERSISTED_NOT_FOUND
                !hasFatalGraphQlError(raw) -> MutationAttempt.SUCCESS
                else -> MutationAttempt.FAILED
            }
        } catch (_: SpotifyUnauthorizedException) {
            MutationAttempt.UNAUTHORIZED
        } catch (_: SpotifyRateLimitedException) {
            MutationAttempt.RATE_LIMITED
        } catch (_: Throwable) {
            MutationAttempt.FAILED
        }
    }

    suspend fun setSaved(trackUris: List<String>, saved: Boolean): Boolean =
        setSavedResult(trackUris, saved) == SpotifyWriteResult.SUCCESS
}
