package com.kacpify.app.data.local

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import com.kacpify.app.data.model.Track

@Entity(tableName = "tracks")
data class TrackEntity(
    @PrimaryKey val id: String,
    val title: String,
    val artist: String,
    val artistId: String? = null,
    val album: String? = null,
    val albumId: String? = null,
    val durationMs: Long = 0L,
    val thumbnailUrl: String = "",
    val isExplicit: Boolean = false,
    val spotifyId: String? = null,
    val ytVideoId: String? = null,
    val isrc: String? = null,
    val isLiked: Boolean = false,
    val likedAt: Long? = null,
    val playCount: Int = 0,
    val lastPlayedAt: Long? = null,
    val localFilePath: String? = null,
    val downloadedAt: Long? = null,
    val audioCodec: String? = null,
    val audioBitrate: Int = 0
) {
    fun toTrack(): Track = Track(
        id = id,
        title = title,
        artist = artist,
        artistId = artistId,
        album = album,
        albumId = albumId,
        durationMs = durationMs,
        thumbnailUrl = thumbnailUrl,
        isExplicit = isExplicit,
        spotifyId = spotifyId,
        ytVideoId = ytVideoId,
        isrc = isrc
    )
}

fun Track.toEntity(
    isLiked: Boolean = false,
    likedAt: Long? = null,
    playCount: Int = 0,
    lastPlayedAt: Long? = null,
    localFilePath: String? = null,
    downloadedAt: Long? = null
): TrackEntity = TrackEntity(
    id = id,
    title = title,
    artist = artist,
    artistId = artistId,
    album = album,
    albumId = albumId,
    durationMs = durationMs,
    thumbnailUrl = thumbnailUrl,
    isExplicit = isExplicit,
    spotifyId = spotifyId,
    ytVideoId = ytVideoId,
    isrc = isrc,
    isLiked = isLiked,
    likedAt = likedAt,
    playCount = playCount,
    lastPlayedAt = lastPlayedAt,
    localFilePath = localFilePath,
    downloadedAt = downloadedAt
)

@Entity(tableName = "track_matches")
data class TrackMatchEntity(
    @PrimaryKey val trackId: String,
    val ytVideoId: String,
    val matchedTitle: String,
    val matchedAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "playlists")
data class PlaylistEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val name: String,
    val description: String = "",
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "playlist_tracks",
    primaryKeys = ["playlistId", "trackId"],
    foreignKeys = [
        ForeignKey(
            entity = PlaylistEntity::class,
            parentColumns = ["id"],
            childColumns = ["playlistId"],
            onDelete = ForeignKey.CASCADE
        ),
        ForeignKey(
            entity = TrackEntity::class,
            parentColumns = ["id"],
            childColumns = ["trackId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("playlistId"), Index("trackId")]
)
data class PlaylistTrackCrossRef(
    val playlistId: Long,
    val trackId: String,
    val position: Int,
    val addedAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "saved_collections")
data class SavedCollectionEntity(
    @PrimaryKey val id: String,
    val title: String,
    val subtitle: String,
    val thumbnailUrl: String,
    val type: String, // "ALBUM", "PLAYLIST", "ARTIST"
    val savedAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "search_history")
data class SearchHistoryEntity(
    @PrimaryKey val query: String,
    val timestamp: Long = System.currentTimeMillis()
)

@Entity(tableName = "pending_spotify_likes")
data class PendingSpotifyLikeEntity(
    @PrimaryKey val trackId: String,
    val spotifyId: String? = null,
    val targetLiked: Boolean,
    val title: String,
    val artist: String,
    val durationMs: Long = 0L,
    val updatedAt: Long = System.currentTimeMillis(),
    val retryCount: Int = 0
)

@Entity(tableName = "pending_spotify_mutations")
data class PendingSpotifyMutationEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val actionType: String, // CREATE_PLAYLIST, RENAME_PLAYLIST, ADD_TRACK, REMOVE_TRACK, MOVE_TRACK, FOLLOW_ENTITY, UNFOLLOW_ENTITY, DELETE_PLAYLIST
    val targetId: String,
    val payloadJson: String,
    val createdAt: Long = System.currentTimeMillis(),
    val retryCount: Int = 0
)

data class PlaylistSummary(
    val id: Long,
    val name: String,
    val description: String,
    val trackCount: Int,
    val coverUrls: List<String>
)
