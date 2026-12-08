package com.kacpify.app.data.spotify

import com.kacpify.app.data.local.KacpifyDao
import com.kacpify.app.data.local.PendingSpotifyLikeEntity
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
    val removedFromSpotify: Int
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
                        _state.value = _state.value.copy(
                            isSyncing = false,
                            lastSyncedAtMs = System.currentTimeMillis(),
                            lastDiagnostic = "Up to date (${firstPage.totalCount} Spotify likes)"
                        )
                        return@withLock FastSyncOutcome(firstPage.totalCount, 0, 0)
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
                    _state.value = _state.value.copy(
                        isSyncing = false,
                        lastSyncedAtMs = System.currentTimeMillis(),
                        lastAddedFromSpotify = diff.first,
                        lastRemovedFromSpotify = diff.second,
                        lastDiagnostic = "Synced ${allTracks.size} likes (+${diff.first} / -${diff.second})"
                    )
                    FastSyncOutcome(allTracks.size, diff.first, diff.second)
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

                val (library, remoteLiked) = coroutineScope {
                    val libDef = async { runCatching { pathfinder.fetchLibraryV3() }.getOrNull() }
                    val likedDef = async {
                        runCatching { pathfinder.fetchAllLikedTracks() }.getOrNull()
                            ?: spotifyApi.fetchAllLikedTracksFallback()
                    }
                    Pair(libDef.await() ?: HarvestedSpotifyData(), likedDef.await())
                }

                val now = System.currentTimeMillis()
                var addedCount = 0
                var removedCount = 0

                if (remoteLiked != null) {
                    val diff = applyRemoteLikedDiff(remoteLiked)
                    addedCount = diff.first
                    removedCount = diff.second
                    lastRemoteFingerprint = buildFingerprint(remoteLiked.size, remoteLiked.take(50))
                }

                library.playlists.forEachIndexed { idx, pl ->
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
                library.albums.forEachIndexed { idx, alb ->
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
                library.artists.forEachIndexed { idx, art ->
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

                _state.value = _state.value.copy(
                    isSyncing = false,
                    lastSyncedAtMs = System.currentTimeMillis(),
                    lastAddedFromSpotify = addedCount,
                    lastRemovedFromSpotify = removedCount,
                    lastDiagnostic = if (remoteLiked != null) {
                        "Synced ${remoteLiked.size} likes (+$addedCount / -$removedCount) & ${library.playlists.size} playlists"
                    } else {
                        pathfinder.lastHttpDiagnostic.ifBlank { "Liked songs fetch failed" }
                    }
                )

                SpotifySyncSummary(
                    playlistsSynced = library.playlists.size,
                    likedSongsSynced = remoteLiked?.size ?: 0,
                    albumsSynced = library.albums.size,
                    artistsSynced = library.artists.size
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
}
