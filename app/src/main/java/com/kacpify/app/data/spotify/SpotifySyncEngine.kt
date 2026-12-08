package com.kacpify.app.data.spotify

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.kacpify.app.data.local.KacpifyDao
import com.kacpify.app.data.local.PendingSpotifyLikeEntity
import com.kacpify.app.data.local.PendingSpotifyMutationEntity
import com.kacpify.app.data.local.SavedCollectionEntity
import com.kacpify.app.data.local.TrackMatchEntity
import com.kacpify.app.data.local.toEntity
import com.kacpify.app.data.model.Track
import com.kacpify.app.data.repository.SpotifySyncSummary
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

enum class LikeSyncStatus {
    SYNCED_WITH_SPOTIFY,
    QUEUED_PENDING_SYNC,
    LOCAL_ONLY_NO_SPOTIFY_MATCH,
    LOCAL_ONLY_LOGGED_OUT
}

data class ToggleLikeOutcome(
    val isLiked: Boolean,
    val status: LikeSyncStatus
) {
    fun toastMessage(trackTitle: String): String = when (status) {
        LikeSyncStatus.SYNCED_WITH_SPOTIFY ->
            if (isLiked) "Liked \"$trackTitle\" on Kacpify & Spotify"
            else "Removed \"$trackTitle\" from Kacpify & Spotify"
        LikeSyncStatus.QUEUED_PENDING_SYNC ->
            if (isLiked) "Liked locally — syncing \"$trackTitle\" to Spotify..."
            else "Removed locally — syncing to Spotify..."
        LikeSyncStatus.LOCAL_ONLY_NO_SPOTIFY_MATCH ->
            if (isLiked) "Liked locally (no Spotify match for \"$trackTitle\")"
            else "Removed \"$trackTitle\" from local Liked Songs"
        LikeSyncStatus.LOCAL_ONLY_LOGGED_OUT ->
            if (isLiked) "Added \"$trackTitle\" to Liked Songs"
            else "Removed \"$trackTitle\" from Liked Songs"
    }
}

data class SpotifySyncState(
    val isSyncing: Boolean = false,
    val lastSyncedAtMs: Long = 0L,
    val lastAddedFromSpotify: Int = 0,
    val lastRemovedFromSpotify: Int = 0,
    val lastError: String? = null,
    val lastDiagnostic: String = ""
)

data class FastSyncOutcome(
    val totalLiked: Int,
    val addedFromSpotify: Int,
    val removedFromSpotify: Int,
    val collectionsChanged: Int = 0
)

data class CollectionSyncOutcome(
    val isSaved: Boolean,
    val syncedWithSpotify: Boolean
)

enum class SpotifyTimeRange(val label: String, val pathfinderKey: String, val v1Key: String) {
    LONG_TERM("All Time", "LONG_TERM", "long_term"),
    MID_TERM("6 Months", "MID_TERM", "medium_term"),
    SHORT_TERM("4 Weeks", "SHORT_TERM", "short_term")
}

data class RealSpotifyWrappedBundle(
    val timeRange: SpotifyTimeRange,
    val topTracks: List<Track> = emptyList(),
    val topArtists: List<SpotifyTopArtist> = emptyList(),
    val recentTracks: List<Track> = emptyList(),
    val topGenres: List<String> = emptyList(),
    val isFromRealSpotify: Boolean = false
)

/**
 * Authoritative two-way Spotify <-> Kacpify synchronization engine:
 * 1. Kacpify -> Spotify: Optimistic local Room update + durable pending_spotify_likes outbox +
 *    4-tier write cascade (Pathfinder dynamic/2026 hashes -> /v1/me/library -> /v1/me/tracks ->
 *    automatic token refresh + retry). Resolves Spotify IDs for YouTube Music tracks automatically.
 * 2. Spotify -> Kacpify: Fast-path change detection (1 tiny request on ON_RESUME / 45s poll) +
 *    full paginated two-way diff that ALWAYS flushes pending local mutations first and protects
 *    unflushed mutations from stale remote overwrites.
 */
class SpotifySyncEngine(
    private val pathfinder: SpotifyPathfinderClient,
    private val spotifyApi: SpotifyApiClient,
    private val sessionStore: SpotifySessionStore,
    private val reverseMatcher: YtMusicToSpotifyMatcher,
    private val dao: KacpifyDao
) {
    private val syncMutex = Mutex()

    private val _state = MutableStateFlow(SpotifySyncState())
    val state: StateFlow<SpotifySyncState> = _state.asStateFlow()

    @Volatile
    private var lastRemoteFingerprint: String = ""

    @Volatile
    private var lastFastSyncAttemptMs: Long = 0L

    @Volatile
    private var lastLibraryV3SyncMs: Long = 0L

    /**
     * Immediately toggles like locally (0ms UI latency), enqueues durable sync outbox entry,
     * and pushes to Spotify immediately (resolving Spotify ID for YT Music songs if needed).
     */
    suspend fun toggleLikeAndSync(track: Track): ToggleLikeOutcome = withContext(Dispatchers.IO) {
        dao.upsertTrackMetadata(track.toEntity())

        val directSpId = extractSpotifyId(track)
        val ytCandidateId = track.ytVideoId ?: track.id.takeIf { !it.startsWith("sp:") && it.length == 11 }

        // Check whether this track (or its canonical Spotify/YT twin) is currently liked
        val existingRow = dao.getTrackById(track.id)
        val linkedBySp = if (!directSpId.isNullOrBlank()) dao.getTracksBySpotifyId(directSpId) else emptyList()
        val linkedByYt = if (!ytCandidateId.isNullOrBlank()) dao.getLikedTrackByYtVideoId(ytCandidateId) else null

        val resolvedSpId = directSpId
            ?: existingRow?.spotifyId?.takeIf { it.isNotBlank() }
            ?: linkedByYt?.spotifyId?.takeIf { it.isNotBlank() }
            ?: linkedBySp.firstOrNull { !it.spotifyId.isNullOrBlank() }?.spotifyId

        val currentlyLiked = (existingRow?.isLiked == true) ||
            linkedBySp.any { it.isLiked } ||
            (linkedByYt?.isLiked == true)

        val newLiked = !currentlyLiked
        val now = System.currentTimeMillis()

        // 1. Optimistic local DB update (keeping canonical sp:<id> row singular with zero duplicates!)
        val canonicalTrackId = if (!resolvedSpId.isNullOrBlank()) {
            "${SpotifyApiClient.SPOTIFY_TRACK_PREFIX}$resolvedSpId"
        } else {
            track.id
        }

        if (!resolvedSpId.isNullOrBlank()) {
            // Ensure canonical sp:<id> row exists & carries ytVideoId if we have one
            val canonicalTrack = track.copy(
                id = canonicalTrackId,
                spotifyId = resolvedSpId,
                ytVideoId = track.ytVideoId ?: ytCandidateId
            )
            dao.upsertTrackMetadata(canonicalTrack.toEntity())
            if (track.id != canonicalTrackId) {
                dao.setTrackSpotifyId(track.id, resolvedSpId)
                // Avoid duplicate row in Liked Songs list: keep only canonical sp:<id> liked
                dao.setTrackLiked(track.id, liked = false, likedAt = null)
            }
            // Clear any sibling rows with same spotifyId first, then set canonical
            dao.setLikedBySpotifyId(resolvedSpId, liked = false, likedAt = null)
            if (newLiked) {
                dao.setTrackLiked(canonicalTrackId, liked = true, likedAt = now)
            }
        } else {
            dao.setTrackLiked(track.id, liked = newLiked, likedAt = if (newLiked) now else null)
            if (!newLiked && linkedByYt != null && linkedByYt.id != track.id) {
                dao.setTrackLiked(linkedByYt.id, liked = false, likedAt = null)
            }
        }

        val session = sessionStore.getCurrent()
        if (!session.isLoggedIn) {
            return@withContext ToggleLikeOutcome(newLiked, LikeSyncStatus.LOCAL_ONLY_LOGGED_OUT)
        }

        // 2. Durable outbox enqueue so offline / 401 never drops the user's like/unlike
        val pending = PendingSpotifyLikeEntity(
            trackId = canonicalTrackId,
            spotifyId = resolvedSpId,
            targetLiked = newLiked,
            title = track.title,
            artist = track.artist,
            durationMs = track.durationMs,
            updatedAt = now,
            retryCount = 0
        )
        dao.upsertPendingSpotifyLike(pending)

        // 3. Push immediately to Spotify under syncMutex so concurrent Sync taps NEVER race!
        val pushStatus = syncMutex.withLock {
            pushSinglePendingItem(pending, originalTrack = track)
        }
        ToggleLikeOutcome(isLiked = newLiked, status = pushStatus)
    }

    /**
     * Flushes every pending like/unlike in the outbox to Spotify.
     * Safe to call from app resume, after silent token refresh, or before any remote pull.
     */
    suspend fun flushPendingLikes(): Int = withContext(Dispatchers.IO) {
        val session = sessionStore.getCurrent()
        if (!session.isLoggedIn) return@withContext 0

        val pendingItems = dao.getAllPendingSpotifyLikes()
        if (pendingItems.isEmpty()) return@withContext 0

        var syncedCount = 0
        for (item in pendingItems) {
            val status = pushSinglePendingItem(item, originalTrack = null)
            if (status == LikeSyncStatus.SYNCED_WITH_SPOTIFY) {
                syncedCount++
            } else if (status == LikeSyncStatus.QUEUED_PENDING_SYNC) {
                // If token expired / offline, stop hammering until refresh completes
                val currentSession = sessionStore.getCurrent()
                if (currentSession.isTokenExpiredOrNearExpiry) break
            }
        }
        syncedCount
    }

    private suspend fun pushSinglePendingItem(
        item: PendingSpotifyLikeEntity,
        originalTrack: Track?
    ): LikeSyncStatus {
        var spId = item.spotifyId?.takeIf { it.isNotBlank() }
            ?: item.trackId.takeIf { it.startsWith("sp:") }?.removePrefix("sp:")

        // Resolve Spotify Track ID for YouTube Music / Search / Radio tracks!
        if (spId.isNullOrBlank()) {
            val sourceTrack = originalTrack ?: dao.getTrackById(item.trackId)?.toTrack() ?: Track(
                id = item.trackId,
                title = item.title,
                artist = item.artist,
                durationMs = item.durationMs
            )
            val matchedSpotifyTrack = runCatching { reverseMatcher.resolveSpotifyTrack(sourceTrack) }.getOrNull()
            spId = matchedSpotifyTrack?.spotifyId?.takeIf { it.isNotBlank() }

            if (spId.isNullOrBlank()) {
                // Only drop from queue if we are online with a valid token and Spotify genuinely has no match;
                // if token was expired, keep queued so we retry after token refresh!
                val session = sessionStore.getCurrent()
                return if (session.isTokenExpiredOrNearExpiry) {
                    LikeSyncStatus.QUEUED_PENDING_SYNC
                } else {
                    if (item.retryCount >= 1) {
                        dao.deletePendingSpotifyLike(item.trackId)
                    } else {
                        dao.markPendingSpotifyLikeRetried(item.trackId, System.currentTimeMillis())
                    }
                    _state.value = _state.value.copy(
                        lastDiagnostic = "No Spotify track match for \"${item.title}\" (${item.artist})"
                    )
                    LikeSyncStatus.LOCAL_ONLY_NO_SPOTIFY_MATCH
                }
            }

            // Upgrade local DB row seamlessly to canonical sp:<id> (preventing duplicate Liked Songs!)
            val canonicalId = "${SpotifyApiClient.SPOTIFY_TRACK_PREFIX}$spId"
            val ytId = sourceTrack.ytVideoId ?: sourceTrack.id.takeIf { !it.startsWith("sp:") && it.length == 11 }
            val canonicalTrack = (matchedSpotifyTrack ?: sourceTrack).copy(
                id = canonicalId,
                spotifyId = spId,
                ytVideoId = ytId
            )
            dao.upsertTrackMetadata(canonicalTrack.toEntity())
            if (ytId != null) {
                dao.saveTrackMatch(TrackMatchEntity(canonicalId, ytId, sourceTrack.title))
            }
            if (item.trackId != canonicalId) {
                dao.setTrackSpotifyId(item.trackId, spId)
                dao.setTrackLiked(item.trackId, liked = false, likedAt = null)
                dao.setTrackLiked(canonicalId, liked = item.targetLiked, likedAt = if (item.targetLiked) item.updatedAt else null)
                dao.deletePendingSpotifyLike(item.trackId)
                dao.upsertPendingSpotifyLike(item.copy(trackId = canonicalId, spotifyId = spId))
            }
        }

        val writeResult = writeLikeToSpotifyCascade(spId, item.targetLiked)
        return when (writeResult) {
            SpotifyWriteResult.SUCCESS -> {
                dao.deletePendingSpotifyLike(item.trackId)
                dao.deletePendingSpotifyLikeBySpotifyId(spId)
                // Force fingerprint refresh next poll since remote state changed
                lastRemoteFingerprint = ""
                _state.value = _state.value.copy(
                    lastDiagnostic = if (item.targetLiked) "Synced like \"${item.title}\" to Spotify" else "Removed \"${item.title}\" from Spotify"
                )
                LikeSyncStatus.SYNCED_WITH_SPOTIFY
            }
            SpotifyWriteResult.UNAUTHORIZED,
            SpotifyWriteResult.RATE_LIMITED,
            SpotifyWriteResult.FAILED -> {
                dao.markPendingSpotifyLikeRetried(item.trackId, System.currentTimeMillis())
                val diag = pathfinder.lastHttpDiagnostic.ifBlank { "Write failed ($writeResult)" }
                _state.value = _state.value.copy(lastError = diag, lastDiagnostic = "Pending sync: $diag")
                LikeSyncStatus.QUEUED_PENDING_SYNC
            }
        }
    }

    /**
     * 4-tier bulletproof Spotify write cascade:
     * 1. Pathfinder v2 GraphQL (`addToLibrary` / `removeFromLibrary` with error verification)
     * 2. Spotify Web API 2026 `/v1/me/library?uris=spotify:track:<id>`
     * 3. Spotify Web API classic `/v1/me/tracks?ids=<id>`
     * (4. Any 401 automatically emits tokenRefreshNeeded on Pathfinder/Api clients so KacpifyApp
     *     silently refreshes the Bearer token and flushes pending_spotify_likes!)
     */
    private suspend fun writeLikeToSpotifyCascade(spotifyTrackId: String, liked: Boolean): SpotifyWriteResult {
        val uri = "spotify:track:$spotifyTrackId"
        val pfResult = pathfinder.setSavedResult(listOf(uri), liked)
        if (pfResult == SpotifyWriteResult.SUCCESS) return SpotifyWriteResult.SUCCESS
        if (pfResult == SpotifyWriteResult.UNAUTHORIZED) return SpotifyWriteResult.UNAUTHORIZED

        val v1Result = spotifyApi.setSpotifyTrackLikedResult(spotifyTrackId, liked)
        if (v1Result == SpotifyWriteResult.SUCCESS) return SpotifyWriteResult.SUCCESS
        if (v1Result == SpotifyWriteResult.UNAUTHORIZED) return SpotifyWriteResult.UNAUTHORIZED

        return if (pfResult == SpotifyWriteResult.RATE_LIMITED || v1Result == SpotifyWriteResult.RATE_LIMITED) {
            SpotifyWriteResult.RATE_LIMITED
        } else {
            SpotifyWriteResult.FAILED
        }
    }

    /**
     * Fast, battery-friendly two-way sync triggered on ON_RESUME and periodic foreground poll.
     * Flushes any pending local likes first, then fetches page 0 (1 tiny ~4KB HTTP call):
     * - If totalCount <= 50, applies full two-way diff immediately in 1 single call!
     * - If totalCount > 50 and fingerprint changed, fetches remaining pages & applies diff.
     * - If unchanged, performs ZERO extra network calls and ZERO DB writes!
     */
    suspend fun syncLikedTracksFast(force: Boolean = false, minIntervalMs: Long = 1_500L): FastSyncOutcome? =
        withContext(Dispatchers.IO) {
            val session = sessionStore.getCurrent()
            if (!session.isLoggedIn) return@withContext null

            val now = System.currentTimeMillis()
            if (!force && (now - lastFastSyncAttemptMs) < minIntervalMs) return@withContext null
            lastFastSyncAttemptMs = now

            syncMutex.withLock {
                _state.value = _state.value.copy(isSyncing = true, lastError = null)
                try {
                    // Step 1: ALWAYS push local pending mutations BEFORE pulling from Spotify!
                    flushPendingLikes()
                    flushPendingMutations()

                    // Step 2: Check first page (50 tracks)
                    var authExpired = false
                    val firstPage = try {
                        pathfinder.fetchLibraryTracksPage(offset = 0, limit = 50)
                    } catch (_: SpotifyUnauthorizedException) {
                        authExpired = true
                        null
                    } catch (_: Throwable) {
                        null
                    }

                    if (authExpired) {
                        // Reset throttle so the instant SilentSpotifyTokenRefresher finishes, sync runs immediately!
                        lastFastSyncAttemptMs = 0L
                        _state.value = _state.value.copy(
                            isSyncing = false,
                            lastError = "Refreshing Spotify session...",
                            lastDiagnostic = "Token expired — refreshing session..."
                        )
                        return@withLock null
                    }

                    if (firstPage == null) {
                        // Fallback to Web API if Pathfinder failed
                        val fallbackLiked = spotifyApi.fetchAllLikedTracksFallback()
                        if (fallbackLiked == null) {
                            val diag = pathfinder.lastHttpDiagnostic.ifBlank { "Spotify unreachable" }
                            _state.value = _state.value.copy(
                                isSyncing = false,
                                lastError = diag,
                                lastDiagnostic = diag
                            )
                            return@withLock null
                        }
                        val diff = applyRemoteLikedDiff(fallbackLiked)
                        _state.value = _state.value.copy(
                            isSyncing = false,
                            lastSyncedAtMs = System.currentTimeMillis(),
                            lastAddedFromSpotify = diff.first,
                            lastRemovedFromSpotify = diff.second,
                            lastDiagnostic = "Synced ${fallbackLiked.size} likes via Spotify Web API"
                        )
                        return@withLock FastSyncOutcome(fallbackLiked.size, diff.first, diff.second)
                    }

                    val fp = buildFingerprint(firstPage.totalCount, firstPage.tracks)
                    if (!force && fp == lastRemoteFingerprint && lastRemoteFingerprint.isNotBlank()) {
                        // Even when likes didn't change, check libraryV3 (playlists/albums/follows) every 25s!
                        var colChanged = 0
                        val nowLib = System.currentTimeMillis()
                        if ((nowLib - lastLibraryV3SyncMs) >= 25_000L) {
                            val libV3 = runCatching { pathfinder.fetchLibraryV3() }.getOrNull()
                            if (libV3 != null && (libV3.playlists.isNotEmpty() || libV3.albums.isNotEmpty() || libV3.artists.isNotEmpty())) {
                                lastLibraryV3SyncMs = nowLib
                                colChanged = applyRemoteCollectionsDiff(libV3)
                            }
                        }
                        _state.value = _state.value.copy(
                            isSyncing = false,
                            lastSyncedAtMs = System.currentTimeMillis(),
                            lastDiagnostic = "Up to date (${firstPage.totalCount} Spotify likes)"
                        )
                        return@withLock FastSyncOutcome(firstPage.totalCount, 0, 0, colChanged)
                    }

                    val allTracks: List<Track> = if (firstPage.totalCount <= firstPage.tracks.size || firstPage.tracks.isEmpty()) {
                        firstPage.tracks
                    } else {
                        val combined = LinkedHashMap<String, Track>()
                        firstPage.tracks.forEach { combined.putIfAbsent(it.id, it) }
                        var offset = firstPage.tracks.size
                        val total = firstPage.totalCount.coerceAtMost(5000)
                        while (offset < total) {
                            val page = runCatching { pathfinder.fetchLibraryTracksPage(offset, 50) }.getOrNull() ?: break
                            if (page.tracks.isEmpty()) break
                            page.tracks.forEach { combined.putIfAbsent(it.id, it) }
                            offset += page.tracks.size
                        }
                        combined.values.toList()
                    }

                    val diff = applyRemoteLikedDiff(allTracks)
                    lastRemoteFingerprint = fp

                    // Also reconcile Playlists, Albums & Followed Artists (two-way!) at most once every 25s or on force
                    var collectionsChanged = 0
                    val nowLib = System.currentTimeMillis()
                    if (force || (nowLib - lastLibraryV3SyncMs) >= 25_000L) {
                        val libV3 = runCatching { pathfinder.fetchLibraryV3() }.getOrNull()
                        if (libV3 != null && (libV3.playlists.isNotEmpty() || libV3.albums.isNotEmpty() || libV3.artists.isNotEmpty())) {
                            lastLibraryV3SyncMs = nowLib
                            collectionsChanged = applyRemoteCollectionsDiff(libV3)
                        }
                    }

                    _state.value = _state.value.copy(
                        isSyncing = false,
                        lastSyncedAtMs = System.currentTimeMillis(),
                        lastAddedFromSpotify = diff.first,
                        lastRemovedFromSpotify = diff.second,
                        lastDiagnostic = "Synced ${allTracks.size} likes (+${diff.first} / -${diff.second})"
                    )
                    FastSyncOutcome(allTracks.size, diff.first, diff.second, collectionsChanged)
                } catch (e: Throwable) {
                    val diag = pathfinder.lastHttpDiagnostic.ifBlank { e.message ?: "Sync error" }
                    _state.value = _state.value.copy(isSyncing = false, lastError = diag, lastDiagnostic = diag)
                    null
                }
            }
        }

    /**
     * Full two-way sync (Liked Songs + Playlists + Albums + Artists) directly over OkHttp —
     * ZERO hidden WebView instantiation unless token is genuinely expired (401).
     */
    suspend fun syncFullLibrary(): SpotifySyncSummary = withContext(Dispatchers.IO) {
        val session = sessionStore.getCurrent()
        if (!session.isLoggedIn) return@withContext SpotifySyncSummary(0, 0, 0, 0)

        syncMutex.withLock {
            _state.value = _state.value.copy(isSyncing = true, lastError = null)
            try {
                // Step 1: Flush local outbox first so local likes/unlikes win over stale remote data
                flushPendingLikes()
                flushPendingMutations()

                val (library, remoteLiked, remoteRecents) = coroutineScope {
                    val libDef = async { runCatching { pathfinder.fetchLibraryV3() }.getOrNull() }
                    val likedDef = async {
                        runCatching { pathfinder.fetchAllLikedTracks() }.getOrNull()
                            ?: spotifyApi.fetchAllLikedTracksFallback()
                    }
                    val recentsDef = async {
                        runCatching { pathfinder.fetchRecentsTracks(30) }.getOrDefault(emptyList()).ifEmpty {
                            runCatching { spotifyApi.fetchRecentlyPlayed(30) }.getOrDefault(emptyList())
                        }
                    }
                    Triple(libDef.await(), likedDef.await(), recentsDef.await())
                }

                var addedCount = 0
                var removedCount = 0

                if (remoteLiked != null) {
                    val diff = applyRemoteLikedDiff(remoteLiked)
                    addedCount = diff.first
                    removedCount = diff.second
                    lastRemoteFingerprint = buildFingerprint(remoteLiked.size, remoteLiked.take(50))
                }

                if (remoteRecents.isNotEmpty()) {
                    val baseTs = System.currentTimeMillis() - 60_000L
                    remoteRecents.forEachIndexed { idx, track ->
                        dao.upsertTrackMetadata(track.toEntity())
                        dao.seedLastPlayedAtIfMissing(track.id, baseTs - idx * 30_000L)
                    }
                }

                val safeLib = library ?: HarvestedSpotifyData()
                if (library != null && (library.playlists.isNotEmpty() || library.albums.isNotEmpty() || library.artists.isNotEmpty())) {
                    lastLibraryV3SyncMs = System.currentTimeMillis()
                    applyRemoteCollectionsDiff(library)
                }

                _state.value = _state.value.copy(
                    isSyncing = false,
                    lastSyncedAtMs = System.currentTimeMillis(),
                    lastAddedFromSpotify = addedCount,
                    lastRemovedFromSpotify = removedCount,
                    lastDiagnostic = if (remoteLiked != null) {
                        "Synced ${remoteLiked.size} likes, ${safeLib.playlists.size} playlists, ${safeLib.artists.size} artists"
                    } else {
                        pathfinder.lastHttpDiagnostic.ifBlank { "Liked songs fetch failed" }
                    }
                )

                SpotifySyncSummary(
                    playlistsSynced = safeLib.playlists.size,
                    likedSongsSynced = remoteLiked?.size ?: 0,
                    albumsSynced = safeLib.albums.size,
                    artistsSynced = safeLib.artists.size
                )
            } catch (e: Throwable) {
                _state.value = _state.value.copy(isSyncing = false, lastError = e.message)
                SpotifySyncSummary(0, 0, 0, 0)
            }
        }
    }

    private suspend fun applyRemoteLikedDiff(remoteLiked: List<Track>): Pair<Int, Int> {
        val pendingSnapshots = dao.getAllPendingSpotifyLikes().map {
            SpotifyLikeSyncMerger.PendingLikeSnapshot(
                trackId = it.trackId,
                spotifyId = it.spotifyId,
                targetLiked = it.targetLiked
            )
        }
        val localSnapshots = dao.getAllLikedTracksOnce().map {
            SpotifyLikeSyncMerger.LocalLikedSnapshot(
                trackId = it.id,
                spotifyId = it.spotifyId
            )
        }

        val remoteBySpId = LinkedHashMap<String, Pair<Int, Track>>()
        remoteLiked.forEachIndexed { idx, track ->
            val spId = extractSpotifyId(track)
            if (!spId.isNullOrBlank()) {
                remoteBySpId.putIfAbsent(spId, idx to track)
            }
        }

        val diff = SpotifyLikeSyncMerger.computeDiff(
            remoteLikedSpotifyIds = remoteBySpId.keys,
            localLikedTracks = localSnapshots,
            pendingActions = pendingSnapshots
        )

        val now = System.currentTimeMillis()
        // 1. Remove tracks that were unliked on Spotify (respecting pending local likes!)
        for (trackIdToUnlike in diff.trackIdsToUnlikeLocally) {
            dao.setTrackLiked(trackIdToUnlike, liked = false, likedAt = null)
        }

        // 2. Upsert metadata & ensure all remote Spotify likes are liked locally in exact Spotify order
        val pendingUnlikeSpIds = pendingSnapshots
            .filter { !it.targetLiked }
            .mapNotNull { it.canonicalSpotifyId }
            .toSet()

        remoteBySpId.forEach { (spId, pair) ->
            if (spId in pendingUnlikeSpIds) return@forEach
            val (idx, track) = pair
            dao.upsertTrackMetadata(track.toEntity())
            dao.setTrackLiked(track.id, liked = true, likedAt = now - idx * 1000L)
        }

        return diff.spotifyIdsToLikeLocally.size to diff.trackIdsToUnlikeLocally.size
    }

    private fun extractSpotifyId(track: Track): String? =
        track.spotifyId?.takeIf { it.isNotBlank() }
            ?: track.id.takeIf { it.startsWith(SpotifyApiClient.SPOTIFY_TRACK_PREFIX) }
                ?.removePrefix(SpotifyApiClient.SPOTIFY_TRACK_PREFIX)
                ?.takeIf { it.isNotBlank() }

    private fun buildFingerprint(totalCount: Int, firstPageTracks: List<Track>): String =
        "$totalCount:${firstPageTracks.joinToString(",") { it.id }}"

    /**
     * True two-way diff for Spotify Playlists, Saved Albums, and Followed Artists:
     * adds new remote items AND removes local `sp_pl:`/`sp_alb:`/`sp_art:` items that were
     * unfollowed/unsaved/deleted on Spotify. Returns total number of added + removed items.
     */
    private suspend fun applyRemoteCollectionsDiff(library: HarvestedSpotifyData): Int {
        val now = System.currentTimeMillis()
        val existingList = dao.getSavedCollectionsOnce()
        val existingIds = existingList.map { it.id }.toSet()

        val remoteItems = buildList {
            library.playlists.forEachIndexed { idx, pl ->
                add(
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
            library.albums.forEachIndexed { idx, alb ->
                add(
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
            library.artists.forEachIndexed { idx, art ->
                add(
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
        }

        val remoteIds = remoteItems.map { it.id }.toSet()
        val removalPlan = SpotifyLikeSyncMerger.computeCollectionRemovalDiff(
            remoteSpotifyCollectionIds = remoteIds,
            localSavedCollectionIds = existingList.map { it.id }
        )

        var changed = 0
        val existingById = existingList.associateBy { it.id }
        for (idToRemove in removalPlan.idsToRemoveLocally) {
            dao.removeSavedCollection(idToRemove)
            // Also clean up any non-Spotify local twin (e.g. YTM artist/album matched by title & type)
            val removedEntity = existingById[idToRemove]
            if (removedEntity != null) {
                val removedTitle = removedEntity.title.trim().lowercase()
                existingList
                    .filter {
                        it.id != idToRemove &&
                            it.type == removedEntity.type &&
                            it.title.trim().lowercase() == removedTitle &&
                            !SpotifyLikeSyncMerger.isSpotifyCollectionId(it.id)
                    }
                    .forEach { twin -> dao.removeSavedCollection(twin.id) }
            }
            changed++
        }
        for (entity in remoteItems) {
            if (entity.id !in existingIds) changed++
            dao.saveCollection(entity)
        }
        return changed
    }

    // ======================== TWO-WAY FOLLOW ARTIST / SAVE ALBUM / FOLLOW PLAYLIST ========================

    suspend fun toggleSaveCollectionAndSync(
        id: String,
        title: String,
        subtitle: String,
        thumbnailUrl: String,
        type: String,
        currentlySaved: Boolean
    ): CollectionSyncOutcome = withContext(Dispatchers.IO) {
        val newSaved = !currentlySaved
        val session = sessionStore.getCurrent()

        // Resolve canonical Spotify ID if already Spotify OR via live Pathfinder search for YTM artists/albums
        val resolvedSpotifyId: String? = when {
            id.startsWith(SpotifyApiClient.SPOTIFY_ARTIST_PREFIX) -> id.removePrefix(SpotifyApiClient.SPOTIFY_ARTIST_PREFIX)
            id.startsWith(SpotifyApiClient.SPOTIFY_ALBUM_PREFIX) -> id.removePrefix(SpotifyApiClient.SPOTIFY_ALBUM_PREFIX)
            id.startsWith(SpotifyApiClient.SPOTIFY_PLAYLIST_PREFIX) -> id.removePrefix(SpotifyApiClient.SPOTIFY_PLAYLIST_PREFIX)
            session.isLoggedIn && type == "ARTIST" -> pathfinder.searchArtistId(title)
            session.isLoggedIn && type == "ALBUM" -> pathfinder.searchAlbumId(title, subtitle)
            else -> null
        }

        val canonicalId = when {
            resolvedSpotifyId.isNullOrBlank() -> id
            type == "ARTIST" -> "${SpotifyApiClient.SPOTIFY_ARTIST_PREFIX}$resolvedSpotifyId"
            type == "ALBUM" -> "${SpotifyApiClient.SPOTIFY_ALBUM_PREFIX}$resolvedSpotifyId"
            type == "PLAYLIST" -> "${SpotifyApiClient.SPOTIFY_PLAYLIST_PREFIX}$resolvedSpotifyId"
            else -> id
        }

        // Optimistic local Room update (both requested id and canonical Spotify id so UI updates immediately!)
        if (newSaved) {
            dao.saveCollection(
                SavedCollectionEntity(
                    id = canonicalId,
                    title = title,
                    subtitle = subtitle,
                    thumbnailUrl = thumbnailUrl,
                    type = type
                )
            )
            if (canonicalId != id) {
                dao.saveCollection(
                    SavedCollectionEntity(
                        id = id,
                        title = title,
                        subtitle = subtitle,
                        thumbnailUrl = thumbnailUrl,
                        type = type
                    )
                )
            }
        } else {
            dao.removeSavedCollection(id)
            if (canonicalId != id) dao.removeSavedCollection(canonicalId)
        }

        if (!session.isLoggedIn || resolvedSpotifyId.isNullOrBlank()) {
            return@withContext CollectionSyncOutcome(isSaved = newSaved, syncedWithSpotify = false)
        }

        val synced = syncMutex.withLock {
            val uri = when (type) {
                "ARTIST" -> "spotify:artist:$resolvedSpotifyId"
                "ALBUM" -> "spotify:album:$resolvedSpotifyId"
                "PLAYLIST" -> "spotify:playlist:$resolvedSpotifyId"
                else -> return@withLock false
            }

            val result = if (type == "PLAYLIST") {
                val rootRes = pathfinder.setPlaylistInRootlist(resolvedSpotifyId, add = newSaved)
                if (rootRes == SpotifyWriteResult.SUCCESS) rootRes
                else if (!newSaved) spotifyApi.unfollowPlaylistFallback(resolvedSpotifyId)
                else spotifyApi.setUriInLibraryResult(uri, true)
            } else {
                val pfRes = pathfinder.setEntityInLibrary(uri, newSaved)
                if (pfRes == SpotifyWriteResult.SUCCESS) pfRes
                else spotifyApi.setUriInLibraryResult(uri, newSaved)
            }
            if (result == SpotifyWriteResult.SUCCESS) {
                lastLibraryV3SyncMs = 0L
                _state.value = _state.value.copy(
                    lastDiagnostic = if (newSaved) "Synced $title to Spotify library" else "Removed $title from Spotify library"
                )
                true
            } else {
                // Queue into durable outbox so temporary offline/401 STILL syncs to Spotify automatically!
                val payload = JsonObject().apply {
                    addProperty("uri", uri)
                    addProperty("type", type)
                    addProperty("title", title)
                }.toString()
                dao.insertPendingMutation(
                    PendingSpotifyMutationEntity(
                        actionType = if (newSaved) "FOLLOW_ENTITY" else "UNFOLLOW_ENTITY",
                        targetId = resolvedSpotifyId,
                        payloadJson = payload
                    )
                )
                false
            }
        }

        CollectionSyncOutcome(isSaved = newSaved, syncedWithSpotify = synced)
    }

    // ======================== REAL SPOTIFY PLAYLIST CREATION / EDITING / TRACKS ========================

    /**
     * Flushes every queued playlist/follow/album mutation from `pending_spotify_mutations` to Spotify.
     */
    suspend fun flushPendingMutations(): Int = withContext(Dispatchers.IO) {
        val session = sessionStore.getCurrent()
        if (!session.isLoggedIn) return@withContext 0
        val pending = dao.getAllPendingMutations()
        if (pending.isEmpty()) return@withContext 0

        var flushed = 0
        for (item in pending) {
            val payload = runCatching { JsonParser.parseString(item.payloadJson).asJsonObject }.getOrNull()
            val ok = when (item.actionType) {
                "CREATE_PLAYLIST" -> {
                    val name = payload?.get("name")?.asString.orEmpty()
                    val desc = payload?.get("description")?.asString.orEmpty()
                    val uris = payload?.getAsJsonArray("trackUris")?.mapNotNull { it.asString }.orEmpty()
                    val created = pathfinder.createPlaylist(name, desc) ?: spotifyApi.createPlaylistFallback(name, desc)
                    if (!created.isNullOrBlank()) {
                        if (uris.isNotEmpty()) {
                            val r = pathfinder.addTracksToPlaylist(created, uris)
                            if (r != SpotifyWriteResult.SUCCESS) spotifyApi.addTracksToPlaylistFallback(created, uris)
                        }
                        dao.saveCollection(
                            SavedCollectionEntity(
                                id = "${SpotifyApiClient.SPOTIFY_PLAYLIST_PREFIX}$created",
                                title = name,
                                subtitle = "Playlist • ${session.displayName.ifBlank { "You" }}",
                                thumbnailUrl = "",
                                type = "PLAYLIST",
                                savedAt = System.currentTimeMillis()
                            )
                        )
                        true
                    } else false
                }
                "RENAME_PLAYLIST" -> {
                    val name = payload?.get("name")?.asString.orEmpty()
                    val desc = payload?.get("description")?.takeIf { !it.isJsonNull }?.asString
                    pathfinder.updatePlaylistDetails(item.targetId, name, desc) == SpotifyWriteResult.SUCCESS ||
                        spotifyApi.updatePlaylistDetailsFallback(item.targetId, name, desc) == SpotifyWriteResult.SUCCESS
                }
                "ADD_TRACK" -> {
                    val uri = payload?.get("trackUri")?.asString.orEmpty()
                    uri.isNotBlank() && (
                        pathfinder.addTracksToPlaylist(item.targetId, listOf(uri)) == SpotifyWriteResult.SUCCESS ||
                            spotifyApi.addTracksToPlaylistFallback(item.targetId, listOf(uri)) == SpotifyWriteResult.SUCCESS
                        )
                }
                "REMOVE_TRACK" -> {
                    val uri = payload?.get("trackUri")?.asString.orEmpty()
                    val uid = payload?.get("itemUid")?.takeIf { !it.isJsonNull }?.asString
                    uri.isNotBlank() && (
                        pathfinder.removeTrackFromPlaylist(item.targetId, uri, uid) == SpotifyWriteResult.SUCCESS ||
                            spotifyApi.removeTrackFromPlaylistFallback(item.targetId, uri) == SpotifyWriteResult.SUCCESS
                        )
                }
                "FOLLOW_ENTITY", "UNFOLLOW_ENTITY" -> {
                    val saved = item.actionType == "FOLLOW_ENTITY"
                    val uri = payload?.get("uri")?.asString.orEmpty()
                    val type = payload?.get("type")?.asString.orEmpty()
                    if (type == "PLAYLIST") {
                        pathfinder.setPlaylistInRootlist(item.targetId, add = saved) == SpotifyWriteResult.SUCCESS ||
                            (if (!saved) spotifyApi.unfollowPlaylistFallback(item.targetId) else spotifyApi.setUriInLibraryResult(uri, true)) == SpotifyWriteResult.SUCCESS
                    } else {
                        pathfinder.setEntityInLibrary(uri, saved) == SpotifyWriteResult.SUCCESS ||
                            spotifyApi.setUriInLibraryResult(uri, saved) == SpotifyWriteResult.SUCCESS
                    }
                }
                "DELETE_PLAYLIST" -> {
                    pathfinder.setPlaylistInRootlist(item.targetId, add = false) == SpotifyWriteResult.SUCCESS ||
                        spotifyApi.unfollowPlaylistFallback(item.targetId) == SpotifyWriteResult.SUCCESS
                }
                else -> true
            }
            if (ok) {
                dao.deletePendingMutation(item.id)
                lastLibraryV3SyncMs = 0L
                flushed++
            } else if (item.retryCount >= 6) {
                dao.deletePendingMutation(item.id)
            } else {
                dao.markPendingMutationRetried(item.id)
                if (sessionStore.getCurrent().isTokenExpiredOrNearExpiry) break
            }
        }
        flushed
    }

    /**
     * Creates a real playlist on Spotify (with initial tracks if provided) and saves it to Kacpify Library.
     * If temporarily offline / token refreshing, queues into `pending_spotify_mutations` instead of
     * creating a disconnected local-only playlist!
     * Returns canonical `sp_pl:<id>` if created immediately on Spotify, or null if queued offline.
     */
    suspend fun createSpotifyPlaylist(
        name: String,
        description: String = "",
        initialTracks: List<Track> = emptyList(),
        queueIfOffline: Boolean = true
    ): String? = withContext(Dispatchers.IO) {
        val session = sessionStore.getCurrent()
        if (!session.isLoggedIn) return@withContext null

        val uris = mutableListOf<String>()
        for (t in initialTracks) {
            val spId = extractSpotifyId(t)
                ?: runCatching { reverseMatcher.resolveSpotifyTrack(t)?.spotifyId }.getOrNull()
            if (!spId.isNullOrBlank()) uris.add("spotify:track:$spId")
        }

        val spPlaylistId = syncMutex.withLock {
            pathfinder.createPlaylist(name, description)
                ?: spotifyApi.createPlaylistFallback(name, description)
        }

        if (spPlaylistId.isNullOrBlank()) {
            if (queueIfOffline) {
                val payload = JsonObject().apply {
                    addProperty("name", name.trim())
                    addProperty("description", description.trim())
                    add("trackUris", JsonArray().apply { uris.forEach { add(it) } })
                }.toString()
                dao.insertPendingMutation(
                    PendingSpotifyMutationEntity(
                        actionType = "CREATE_PLAYLIST",
                        targetId = name.trim(),
                        payloadJson = payload
                    )
                )
            }
            _state.value = _state.value.copy(
                lastDiagnostic = pathfinder.lastHttpDiagnostic.ifBlank { "Queued playlist \"$name\" for Spotify sync" }
            )
            return@withContext null
        }

        val canonicalId = "${SpotifyApiClient.SPOTIFY_PLAYLIST_PREFIX}$spPlaylistId"
        if (uris.isNotEmpty()) {
            uris.chunked(50).forEach { batch ->
                val res = pathfinder.addTracksToPlaylist(spPlaylistId, batch)
                if (res != SpotifyWriteResult.SUCCESS) {
                    spotifyApi.addTracksToPlaylistFallback(spPlaylistId, batch)
                }
            }
        }

        dao.saveCollection(
            SavedCollectionEntity(
                id = canonicalId,
                title = name.trim(),
                subtitle = "Playlist • ${session.displayName.ifBlank { "You" }}",
                thumbnailUrl = initialTracks.firstOrNull()?.thumbnailUrl.orEmpty(),
                type = "PLAYLIST",
                savedAt = System.currentTimeMillis()
            )
        )
        lastLibraryV3SyncMs = 0L
        _state.value = _state.value.copy(lastDiagnostic = "Created \"$name\" on Spotify")
        canonicalId
    }

    suspend fun addTrackToSpotifyPlaylist(spotifyPlaylistId: String, track: Track): Boolean =
        withContext(Dispatchers.IO) {
            val cleanPlId = spotifyPlaylistId.removePrefix(SpotifyApiClient.SPOTIFY_PLAYLIST_PREFIX)
            val spId = extractSpotifyId(track)
                ?: runCatching { reverseMatcher.resolveSpotifyTrack(track)?.spotifyId }.getOrNull()
                ?: return@withContext false

            val uri = "spotify:track:$spId"
            syncMutex.withLock {
                val res = pathfinder.addTracksToPlaylist(cleanPlId, listOf(uri))
                val ok = res == SpotifyWriteResult.SUCCESS ||
                    spotifyApi.addTracksToPlaylistFallback(cleanPlId, listOf(uri)) == SpotifyWriteResult.SUCCESS
                if (ok) {
                    _state.value = _state.value.copy(lastDiagnostic = "Added \"${track.title}\" to Spotify playlist")
                } else {
                    dao.insertPendingMutation(
                        PendingSpotifyMutationEntity(
                            actionType = "ADD_TRACK",
                            targetId = cleanPlId,
                            payloadJson = JsonObject().apply { addProperty("trackUri", uri) }.toString()
                        )
                    )
                }
                ok
            }
        }

    suspend fun removeTrackFromSpotifyPlaylist(
        spotifyPlaylistId: String,
        track: Track,
        itemUid: String? = null
    ): Boolean =
        withContext(Dispatchers.IO) {
            val cleanPlId = spotifyPlaylistId.removePrefix(SpotifyApiClient.SPOTIFY_PLAYLIST_PREFIX)
            val spId = extractSpotifyId(track)
                ?: runCatching { reverseMatcher.resolveSpotifyTrack(track)?.spotifyId }.getOrNull()
                ?: return@withContext false

            val uri = "spotify:track:$spId"
            syncMutex.withLock {
                val res = pathfinder.removeTrackFromPlaylist(cleanPlId, uri, itemUid)
                val ok = res == SpotifyWriteResult.SUCCESS ||
                    spotifyApi.removeTrackFromPlaylistFallback(cleanPlId, uri) == SpotifyWriteResult.SUCCESS
                if (ok) {
                    _state.value = _state.value.copy(lastDiagnostic = "Removed \"${track.title}\" from Spotify playlist")
                }
                ok
            }
        }

    suspend fun renameSpotifyPlaylist(spotifyPlaylistId: String, newName: String, description: String? = null): Boolean =
        withContext(Dispatchers.IO) {
            val cleanPlId = spotifyPlaylistId.removePrefix(SpotifyApiClient.SPOTIFY_PLAYLIST_PREFIX)
            val canonicalId = "${SpotifyApiClient.SPOTIFY_PLAYLIST_PREFIX}$cleanPlId"
            val ok = syncMutex.withLock {
                val res = pathfinder.updatePlaylistDetails(cleanPlId, newName, description)
                res == SpotifyWriteResult.SUCCESS ||
                    spotifyApi.updatePlaylistDetailsFallback(cleanPlId, newName, description) == SpotifyWriteResult.SUCCESS
            }
            if (ok) {
                val existing = dao.getSavedCollectionsOnce().firstOrNull { it.id == canonicalId }
                if (existing != null) {
                    dao.saveCollection(existing.copy(title = newName.trim()))
                }
                lastLibraryV3SyncMs = 0L
                _state.value = _state.value.copy(lastDiagnostic = "Updated \"$newName\" on Spotify")
            }
            ok
        }

    suspend fun reorderSpotifyPlaylistTrack(
        spotifyPlaylistId: String,
        itemUid: String,
        beforeUid: String? = null,
        afterUid: String? = null
    ): Boolean = withContext(Dispatchers.IO) {
        val cleanPlId = spotifyPlaylistId.removePrefix(SpotifyApiClient.SPOTIFY_PLAYLIST_PREFIX)
        syncMutex.withLock {
            pathfinder.moveTrackInPlaylist(cleanPlId, itemUid, beforeUid, afterUid) == SpotifyWriteResult.SUCCESS
        }
    }

    suspend fun deleteOrUnfollowSpotifyPlaylist(spotifyPlaylistId: String): Boolean =
        withContext(Dispatchers.IO) {
            val cleanPlId = spotifyPlaylistId.removePrefix(SpotifyApiClient.SPOTIFY_PLAYLIST_PREFIX)
            val canonicalId = "${SpotifyApiClient.SPOTIFY_PLAYLIST_PREFIX}$cleanPlId"
            dao.removeSavedCollection(canonicalId)
            val ok = syncMutex.withLock {
                pathfinder.setPlaylistInRootlist(cleanPlId, add = false) == SpotifyWriteResult.SUCCESS ||
                    spotifyApi.unfollowPlaylistFallback(cleanPlId) == SpotifyWriteResult.SUCCESS
            }
            if (!ok) {
                dao.insertPendingMutation(
                    PendingSpotifyMutationEntity(
                        actionType = "DELETE_PLAYLIST",
                        targetId = cleanPlId,
                        payloadJson = "{}"
                    )
                )
            } else {
                lastLibraryV3SyncMs = 0L
                _state.value = _state.value.copy(lastDiagnostic = "Removed playlist from Spotify")
            }
            ok
        }

    /**
     * Scans a real Spotify playlist and deletes duplicate track entries by exact UID directly on Spotify.
     * Returns number of duplicates removed (0 if none or failed).
     */
    suspend fun removeDuplicateTracksFromSpotifyPlaylist(spotifyPlaylistId: String): Int =
        withContext(Dispatchers.IO) {
            val cleanPlId = spotifyPlaylistId.removePrefix(SpotifyApiClient.SPOTIFY_PLAYLIST_PREFIX)
            val entries = pathfinder.fetchAllPlaylistItemEntries(cleanPlId)
            val seenUris = HashSet<String>()
            val dupUids = ArrayList<String>()
            for ((uri, uid) in entries) {
                if (!seenUris.add(uri) && uid.isNotBlank()) {
                    dupUids.add(uid)
                }
            }
            if (dupUids.isEmpty()) return@withContext 0
            var removed = 0
            syncMutex.withLock {
                dupUids.chunked(50).forEach { batch ->
                    if (pathfinder.removeUidsFromPlaylist(cleanPlId, batch) == SpotifyWriteResult.SUCCESS) {
                        removed += batch.size
                    }
                }
            }
            if (removed > 0) {
                _state.value = _state.value.copy(lastDiagnostic = "Removed $removed duplicate track(s) on Spotify")
            }
            removed
        }

    /**
     * Migrates a legacy v1.x local Room playlist straight to the user's real Spotify account
     * and deletes the old local copy once Spotify confirms creation!
     */
    suspend fun migrateLegacyLocalPlaylistToSpotify(localPlaylistId: Long): String? =
        withContext(Dispatchers.IO) {
            val playlists = dao.getPlaylistsOnce()
            val pl = playlists.firstOrNull { it.id == localPlaylistId } ?: return@withContext null
            val tracks = dao.getLocalPlaylistTracksOnce(localPlaylistId).map { it.toTrack() }
            val spPlId = createSpotifyPlaylist(
                name = pl.name,
                description = pl.description,
                initialTracks = tracks,
                queueIfOffline = false
            ) ?: return@withContext null
            dao.deletePlaylist(localPlaylistId)
            spPlId
        }

    suspend fun migrateAllLegacyLocalPlaylistsToSpotify(): Int = withContext(Dispatchers.IO) {
        var migrated = 0
        for (pl in dao.getPlaylistsOnce()) {
            if (migrateLegacyLocalPlaylistToSpotify(pl.id) != null) migrated++
        }
        migrated
    }

    val activeSpclientHost: String
        get() = pathfinder.activeSpclientBaseUrl

    // ======================== REAL SPOTIFY WRAPPED DATA ========================

    /**
     * Fetches authentic Wrapped data straight from the user's real Spotify account:
     * Pathfinder `userTopContent` (zero v1 rate limits!) + `recents` + Web API artist genres fallback.
     */
    suspend fun fetchRealSpotifyWrapped(timeRange: SpotifyTimeRange = SpotifyTimeRange.LONG_TERM): RealSpotifyWrappedBundle =
        withContext(Dispatchers.IO) {
            val session = sessionStore.getCurrent()
            if (!session.isLoggedIn) {
                return@withContext RealSpotifyWrappedBundle(timeRange = timeRange, isFromRealSpotify = false)
            }

            coroutineScope {
                val pfTopDef = async {
                    runCatching { pathfinder.fetchUserTopContent(timeRange.pathfinderKey, 25, 15) }.getOrNull()
                }
                val v1ArtistsDef = async {
                    runCatching { spotifyApi.fetchTopArtistsDetailed(15, timeRange.v1Key) }.getOrDefault(emptyList())
                }
                val v1TracksDef = async {
                    runCatching { spotifyApi.fetchTopTracks(25, timeRange.v1Key) }.getOrDefault(emptyList())
                }
                val recentsDef = async {
                    runCatching { pathfinder.fetchRecentsTracks(30) }.getOrDefault(emptyList()).ifEmpty {
                        runCatching { spotifyApi.fetchRecentlyPlayed(30) }.getOrDefault(emptyList())
                    }
                }

                val pfTop = pfTopDef.await()
                val v1Artists = v1ArtistsDef.await()
                val v1Tracks = v1TracksDef.await()
                val recents = recentsDef.await()

                // Merge Pathfinder top artists with Web API genres/avatars where available
                val genresByArtistId = v1Artists.associate { it.spotifyId to it.genres }
                val mergedArtists = if (!pfTop?.topArtists.isNullOrEmpty()) {
                    pfTop!!.topArtists.map { a ->
                        val g = genresByArtistId[a.spotifyId].orEmpty()
                        if (g.isNotEmpty()) a.copy(genres = g) else a
                    }
                } else {
                    v1Artists
                }

                val mergedTracks = if (!pfTop?.topTracks.isNullOrEmpty()) {
                    pfTop!!.topTracks
                } else {
                    v1Tracks
                }

                val genreCounts = LinkedHashMap<String, Int>()
                mergedArtists.forEach { artist ->
                    artist.genres.forEach { g ->
                        val clean = g.trim()
                        if (clean.isNotBlank()) genreCounts[clean] = (genreCounts[clean] ?: 0) + 1
                    }
                }
                val topGenres = genreCounts.entries
                    .sortedByDescending { it.value }
                    .take(5)
                    .map { entry ->
                        entry.key.split(" ").joinToString(" ") { w ->
                            w.replaceFirstChar { c -> c.uppercase() }
                        }
                    }

                val hasRealData = mergedTracks.isNotEmpty() || mergedArtists.isNotEmpty() || recents.isNotEmpty()
                RealSpotifyWrappedBundle(
                    timeRange = timeRange,
                    topTracks = mergedTracks,
                    topArtists = mergedArtists,
                    recentTracks = recents,
                    topGenres = topGenres,
                    isFromRealSpotify = hasRealData
                )
            }
        }
}
