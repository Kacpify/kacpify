package com.kacpify.app.data.spotify

/**
 * Pure-Kotlin bidirectional Spotify <-> Kacpify Liked Songs diff/reconciliation engine.
 * Designed to be 100% deterministic and unit-testable:
 * - Never wipes local likes when a remote fetch fails (remoteLikedSpotifyIds == null).
 * - Properly removes local Spotify likes even when the user unlikes their last song on Spotify (emptySet()).
 * - Protects any local track/spotifyId that still has an unflushed mutation in pending_spotify_likes.
 * - Never removes pure local non-Spotify tracks (spotifyId == null && !id.startsWith("sp:")).
 */
object SpotifyLikeSyncMerger {

    data class LocalLikedSnapshot(
        val trackId: String,
        val spotifyId: String?
    ) {
        val canonicalSpotifyId: String?
            get() = spotifyId?.takeIf { it.isNotBlank() }
                ?: trackId.takeIf { it.startsWith("sp:") }?.removePrefix("sp:")?.takeIf { it.isNotBlank() }
    }

    data class PendingLikeSnapshot(
        val trackId: String,
        val spotifyId: String?,
        val targetLiked: Boolean
    ) {
        val canonicalSpotifyId: String?
            get() = spotifyId?.takeIf { it.isNotBlank() }
                ?: trackId.takeIf { it.startsWith("sp:") }?.removePrefix("sp:")?.takeIf { it.isNotBlank() }
    }

    data class SyncDiffPlan(
        val spotifyIdsToLikeLocally: Set<String>,
        val trackIdsToUnlikeLocally: Set<String>,
        val skippedDueToPending: Int,
        val remoteFetchFailed: Boolean
    )

    fun computeDiff(
        remoteLikedSpotifyIds: Set<String>?,
        localLikedTracks: List<LocalLikedSnapshot>,
        pendingActions: List<PendingLikeSnapshot>
    ): SyncDiffPlan {
        if (remoteLikedSpotifyIds == null) {
            return SyncDiffPlan(
                spotifyIdsToLikeLocally = emptySet(),
                trackIdsToUnlikeLocally = emptySet(),
                skippedDueToPending = 0,
                remoteFetchFailed = true
            )
        }

        val pendingUnlikeSpotifyIds = HashSet<String>()
        val pendingLikeSpotifyIds = HashSet<String>()
        val pendingLikeTrackIds = HashSet<String>()

        for (p in pendingActions) {
            val spId = p.canonicalSpotifyId
            if (p.targetLiked) {
                pendingLikeTrackIds.add(p.trackId)
                if (spId != null) pendingLikeSpotifyIds.add(spId)
            } else {
                if (spId != null) pendingUnlikeSpotifyIds.add(spId)
            }
        }

        val localLikedSpotifyIds = localLikedTracks.mapNotNull { it.canonicalSpotifyId }.toSet()

        val toLikeLocally = LinkedHashSet<String>()
        var skippedPending = 0

        for (remoteSpId in remoteLikedSpotifyIds) {
            if (remoteSpId in pendingUnlikeSpotifyIds) {
                skippedPending++
                continue
            }
            if (remoteSpId !in localLikedSpotifyIds) {
                toLikeLocally.add(remoteSpId)
            }
        }

        val toUnlikeLocally = LinkedHashSet<String>()
        for (local in localLikedTracks) {
            val spId = local.canonicalSpotifyId ?: continue // Pure local non-Spotify track — preserve!
            if (spId !in remoteLikedSpotifyIds) {
                if (spId in pendingLikeSpotifyIds || local.trackId in pendingLikeTrackIds) {
                    skippedPending++
                } else {
                    toUnlikeLocally.add(local.trackId)
                }
            }
        }

        return SyncDiffPlan(
            spotifyIdsToLikeLocally = toLikeLocally,
            trackIdsToUnlikeLocally = toUnlikeLocally,
            skippedDueToPending = skippedPending,
            remoteFetchFailed = false
        )
    }

    data class CollectionDiffPlan(
        val idsToRemoveLocally: Set<String>,
        val remoteFetchFailed: Boolean
    )

    fun isSpotifyCollectionId(id: String): Boolean =
        id.startsWith(SpotifyApiClient.SPOTIFY_PLAYLIST_PREFIX) ||
            id.startsWith(SpotifyApiClient.SPOTIFY_ALBUM_PREFIX) ||
            id.startsWith(SpotifyApiClient.SPOTIFY_ARTIST_PREFIX)

    /**
     * Computes two-way removals for saved Spotify playlists (`sp_pl:`), albums (`sp_alb:`),
     * and followed artists (`sp_art:`), preserving pure non-Spotify local/YTM collections
     * and never wiping on network failure (`remoteIds == null`).
     */
    fun computeCollectionRemovalDiff(
        remoteSpotifyCollectionIds: Set<String>?,
        localSavedCollectionIds: List<String>
    ): CollectionDiffPlan {
        if (remoteSpotifyCollectionIds == null) {
            return CollectionDiffPlan(emptySet(), remoteFetchFailed = true)
        }
        val toRemove = localSavedCollectionIds.filterTo(LinkedHashSet()) { id ->
            isSpotifyCollectionId(id) && id !in remoteSpotifyCollectionIds
        }
        return CollectionDiffPlan(idsToRemoveLocally = toRemove, remoteFetchFailed = false)
    }
}
