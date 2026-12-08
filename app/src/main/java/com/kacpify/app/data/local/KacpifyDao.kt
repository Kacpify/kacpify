package com.kacpify.app.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

@Dao
interface KacpifyDao {

    // --- Tracks ---

    @Query("SELECT * FROM tracks WHERE id = :id LIMIT 1")
    suspend fun getTrackById(id: String): TrackEntity?

    @Query("SELECT * FROM tracks WHERE ytVideoId = :ytId AND isLiked = 1 LIMIT 1")
    suspend fun getLikedTrackByYtVideoId(ytId: String): TrackEntity?

    @Query("SELECT * FROM tracks WHERE spotifyId = :spotifyId OR id = 'sp:' || :spotifyId")
    suspend fun getTracksBySpotifyId(spotifyId: String): List<TrackEntity>

    @Query("SELECT * FROM tracks WHERE spotifyId IS NOT NULL AND LOWER(title) = LOWER(:title) AND LOWER(artist) = LOWER(:artist) LIMIT 1")
    suspend fun findSpotifyTrackByTitleArtist(title: String, artist: String): TrackEntity?

    @Query("UPDATE tracks SET spotifyId = :spotifyId WHERE id = :trackId")
    suspend fun setTrackSpotifyId(trackId: String, spotifyId: String)

    @Query("UPDATE tracks SET isLiked = :liked, likedAt = :likedAt WHERE spotifyId = :spotifyId OR id = 'sp:' || :spotifyId")
    suspend fun setLikedBySpotifyId(spotifyId: String, liked: Boolean, likedAt: Long?)

    @Query("SELECT * FROM tracks WHERE isLiked = 1")
    suspend fun getAllLikedTracksOnce(): List<TrackEntity>

    @Query("SELECT id, spotifyId, ytVideoId FROM tracks WHERE isLiked = 1")
    fun observeLikedTrackKeys(): Flow<List<LikedTrackKeys>>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertTrackIgnore(track: TrackEntity): Long

    @Query(
        """
        UPDATE tracks SET
            title = :title,
            artist = :artist,
            artistId = COALESCE(:artistId, artistId),
            album = COALESCE(:album, album),
            albumId = COALESCE(:albumId, albumId),
            durationMs = CASE WHEN :durationMs > 0 THEN :durationMs ELSE durationMs END,
            thumbnailUrl = CASE WHEN :thumbnailUrl != '' THEN :thumbnailUrl ELSE thumbnailUrl END,
            isExplicit = :isExplicit,
            spotifyId = COALESCE(:spotifyId, spotifyId),
            ytVideoId = COALESCE(:ytVideoId, ytVideoId),
            isrc = COALESCE(:isrc, isrc)
        WHERE id = :id
        """
    )
    suspend fun updateTrackMetadata(
        id: String,
        title: String,
        artist: String,
        artistId: String?,
        album: String?,
        albumId: String?,
        durationMs: Long,
        thumbnailUrl: String,
        isExplicit: Boolean,
        spotifyId: String?,
        ytVideoId: String?,
        isrc: String?
    )

    @Transaction
    suspend fun upsertTrackMetadata(track: TrackEntity) {
        val rowId = insertTrackIgnore(track)
        if (rowId == -1L) {
            updateTrackMetadata(
                id = track.id,
                title = track.title,
                artist = track.artist,
                artistId = track.artistId,
                album = track.album,
                albumId = track.albumId,
                durationMs = track.durationMs,
                thumbnailUrl = track.thumbnailUrl,
                isExplicit = track.isExplicit,
                spotifyId = track.spotifyId,
                ytVideoId = track.ytVideoId,
                isrc = track.isrc
            )
        }
    }

    @Query("UPDATE tracks SET isLiked = :liked, likedAt = :likedAt WHERE id = :trackId")
    suspend fun setTrackLiked(trackId: String, liked: Boolean, likedAt: Long?)

    @Query("UPDATE tracks SET playCount = playCount + 1, lastPlayedAt = :playedAt WHERE id = :trackId")
    suspend fun recordPlay(trackId: String, playedAt: Long)

    @Query("UPDATE tracks SET lastPlayedAt = COALESCE(lastPlayedAt, :playedAt) WHERE id = :trackId")
    suspend fun seedLastPlayedAtIfMissing(trackId: String, playedAt: Long)

    @Query("UPDATE tracks SET localFilePath = :path, downloadedAt = :downloadedAt, audioCodec = :codec, audioBitrate = :bitrate WHERE id = :trackId")
    suspend fun setDownloadInfo(
        trackId: String,
        path: String?,
        downloadedAt: Long?,
        codec: String?,
        bitrate: Int
    )

    @Query("SELECT * FROM tracks WHERE isLiked = 1 ORDER BY likedAt DESC")
    fun observeLikedTracks(): Flow<List<TrackEntity>>

    @Query("SELECT id FROM tracks WHERE isLiked = 1")
    suspend fun getLikedTrackIdsOnce(): List<String>

    @Query("SELECT * FROM tracks WHERE isLiked = 1 ORDER BY likedAt DESC LIMIT :limit")
    suspend fun getLikedTracksOnce(limit: Int): List<TrackEntity>

    @Query("SELECT * FROM saved_collections ORDER BY savedAt DESC")
    suspend fun getSavedCollectionsOnce(): List<SavedCollectionEntity>

    @Query("SELECT id FROM tracks WHERE isLiked = 1")
    fun observeLikedTrackIds(): Flow<List<String>>

    @Query("SELECT * FROM tracks WHERE lastPlayedAt IS NOT NULL ORDER BY lastPlayedAt DESC LIMIT :limit")
    fun observeRecentlyPlayed(limit: Int = 30): Flow<List<TrackEntity>>

    @Query("SELECT * FROM tracks WHERE playCount > 0 ORDER BY playCount DESC, lastPlayedAt DESC LIMIT :limit")
    fun observeMostPlayedTracks(limit: Int = 25): Flow<List<TrackEntity>>

    @Query("SELECT COALESCE(SUM(playCount), 0) FROM tracks")
    fun observeTotalPlayCount(): Flow<Int>

    @Query("SELECT COALESCE(SUM(playCount * CASE WHEN durationMs > 0 THEN durationMs ELSE 195000 END), 0) FROM tracks WHERE playCount > 0")
    fun observeTotalListeningMs(): Flow<Long>

    @Query("SELECT * FROM tracks WHERE playCount > 0 ORDER BY playCount DESC, lastPlayedAt DESC LIMIT :limit")
    suspend fun getMostPlayedTrackEntitiesOnce(limit: Int = 40): List<TrackEntity>

    @Query("SELECT * FROM tracks WHERE lastPlayedAt IS NOT NULL ORDER BY lastPlayedAt DESC LIMIT :limit")
    suspend fun getRecentlyPlayedTrackEntitiesOnce(limit: Int = 50): List<TrackEntity>

    @Query("SELECT COALESCE(SUM(playCount), 0) FROM tracks")
    suspend fun getTotalPlayCountOnce(): Int

    @Query("SELECT COALESCE(SUM(playCount * CASE WHEN durationMs > 0 THEN durationMs ELSE 195000 END), 0) FROM tracks WHERE playCount > 0")
    suspend fun getTotalListeningMsOnce(): Long

    @Query("SELECT COUNT(*) FROM tracks WHERE playCount > 0")
    suspend fun getUniquePlayedTrackCountOnce(): Int

    @Query("SELECT * FROM tracks WHERE localFilePath IS NOT NULL ORDER BY downloadedAt DESC")
    fun observeDownloadedTracks(): Flow<List<TrackEntity>>

    @Query("SELECT id FROM tracks WHERE localFilePath IS NOT NULL")
    fun observeDownloadedTrackIds(): Flow<List<String>>

    @Query("SELECT localFilePath FROM tracks WHERE id = :trackId LIMIT 1")
    suspend fun getLocalFilePath(trackId: String): String?

    @Query("UPDATE tracks SET lastPlayedAt = NULL, playCount = 0")
    suspend fun clearPlayHistory()

    @Query("UPDATE tracks SET thumbnailUrl = '' WHERE thumbnailUrl LIKE '%mosaic.scdn.co%' OR thumbnailUrl LIKE '%ab67706f%' OR thumbnailUrl LIKE '%wrapped-images%'")
    suspend fun repairPlaylistArtworkUrls()

    // --- Spotify -> YT Music Studio Audio Match Cache ---

    @Query("SELECT * FROM track_matches WHERE trackId = :trackId LIMIT 1")
    suspend fun getTrackMatch(trackId: String): TrackMatchEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun saveTrackMatch(match: TrackMatchEntity)

    @Query("DELETE FROM track_matches")
    suspend fun clearTrackMatches()

    // --- Playlists ---

    @Insert
    suspend fun createPlaylist(playlist: PlaylistEntity): Long

    @Query("DELETE FROM playlists WHERE id = :playlistId")
    suspend fun deletePlaylist(playlistId: Long)

    @Query("UPDATE playlists SET name = :name, description = :description WHERE id = :playlistId")
    suspend fun renamePlaylist(playlistId: Long, name: String, description: String)

    @Query("SELECT * FROM playlists ORDER BY createdAt DESC")
    fun observePlaylists(): Flow<List<PlaylistEntity>>

    @Query("SELECT * FROM playlists WHERE id = :playlistId LIMIT 1")
    fun observePlaylist(playlistId: Long): Flow<PlaylistEntity?>

    @Query("SELECT COALESCE(MAX(position), -1) FROM playlist_tracks WHERE playlistId = :playlistId")
    suspend fun getMaxPlaylistPosition(playlistId: Long): Int

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun addTrackToPlaylist(ref: PlaylistTrackCrossRef)

    @Query("DELETE FROM playlist_tracks WHERE playlistId = :playlistId AND trackId = :trackId")
    suspend fun removeTrackFromPlaylist(playlistId: Long, trackId: String)

    @Query(
        """
        SELECT t.* FROM tracks t
        INNER JOIN playlist_tracks pt ON t.id = pt.trackId
        WHERE pt.playlistId = :playlistId
        ORDER BY pt.position ASC, pt.addedAt ASC
        """
    )
    fun observePlaylistTracks(playlistId: Long): Flow<List<TrackEntity>>

    @Query(
        """
        SELECT t.thumbnailUrl FROM tracks t
        INNER JOIN playlist_tracks pt ON t.id = pt.trackId
        WHERE pt.playlistId = :playlistId AND t.thumbnailUrl != ''
        ORDER BY pt.position ASC LIMIT 4
        """
    )
    suspend fun getPlaylistThumbnails(playlistId: Long): List<String>

    @Query("SELECT COUNT(*) FROM playlist_tracks WHERE playlistId = :playlistId")
    suspend fun getPlaylistTrackCount(playlistId: Long): Int

    // --- Saved Albums / Playlists / Followed Artists ---

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun saveCollection(collection: SavedCollectionEntity)

    @Query("DELETE FROM saved_collections WHERE id = :id")
    suspend fun removeSavedCollection(id: String)

    @Query("SELECT EXISTS(SELECT 1 FROM saved_collections WHERE id = :id)")
    fun observeIsCollectionSaved(id: String): Flow<Boolean>

    @Query("SELECT * FROM saved_collections ORDER BY savedAt DESC")
    fun observeSavedCollections(): Flow<List<SavedCollectionEntity>>

    // --- Search History ---

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun saveSearchQuery(entry: SearchHistoryEntity)

    @Query("DELETE FROM search_history WHERE `query` = :query")
    suspend fun deleteSearchQuery(query: String)

    @Query("DELETE FROM search_history")
    suspend fun clearSearchHistory()

    @Query("SELECT * FROM search_history ORDER BY timestamp DESC LIMIT 15")
    fun observeSearchHistory(): Flow<List<SearchHistoryEntity>>

    // --- Pending Two-Way Spotify Like Sync Outbox ---

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertPendingSpotifyLike(item: PendingSpotifyLikeEntity)

    @Query("SELECT * FROM pending_spotify_likes ORDER BY updatedAt ASC")
    suspend fun getAllPendingSpotifyLikes(): List<PendingSpotifyLikeEntity>

    @Query("SELECT COUNT(*) FROM pending_spotify_likes")
    fun observePendingSpotifyLikeCount(): Flow<Int>

    @Query("DELETE FROM pending_spotify_likes WHERE trackId = :trackId")
    suspend fun deletePendingSpotifyLike(trackId: String)

    @Query("DELETE FROM pending_spotify_likes WHERE spotifyId = :spotifyId OR trackId = 'sp:' || :spotifyId")
    suspend fun deletePendingSpotifyLikeBySpotifyId(spotifyId: String)

    @Query("UPDATE pending_spotify_likes SET retryCount = retryCount + 1, updatedAt = :updatedAt WHERE trackId = :trackId")
    suspend fun markPendingSpotifyLikeRetried(trackId: String, updatedAt: Long)

    // --- Pending Two-Way Spotify Library & Playlist Mutations Outbox (v4) ---

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPendingMutation(item: PendingSpotifyMutationEntity): Long

    @Query("SELECT * FROM pending_spotify_mutations ORDER BY createdAt ASC")
    suspend fun getAllPendingMutations(): List<PendingSpotifyMutationEntity>

    @Query("SELECT COUNT(*) FROM pending_spotify_mutations")
    fun observePendingMutationCount(): Flow<Int>

    @Query("DELETE FROM pending_spotify_mutations WHERE id = :id")
    suspend fun deletePendingMutation(id: Long)

    @Query("UPDATE pending_spotify_mutations SET retryCount = retryCount + 1 WHERE id = :id")
    suspend fun markPendingMutationRetried(id: Long)

    @Query("SELECT * FROM playlists ORDER BY createdAt DESC")
    suspend fun getPlaylistsOnce(): List<PlaylistEntity>

    @Query(
        """
        SELECT t.* FROM tracks t
        INNER JOIN playlist_tracks pt ON t.id = pt.trackId
        WHERE pt.playlistId = :playlistId
        ORDER BY pt.position ASC, pt.addedAt ASC
        """
    )
    suspend fun getLocalPlaylistTracksOnce(playlistId: Long): List<TrackEntity>
}

data class LikedTrackKeys(
    val id: String,
    val spotifyId: String?,
    val ytVideoId: String?
)
