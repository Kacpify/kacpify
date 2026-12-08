package com.kacpify.app.data.live

import android.os.Build
import com.google.gson.JsonArray
import com.google.gson.JsonNull
import com.google.gson.JsonObject
import com.kacpify.app.BuildConfig
import com.kacpify.app.data.local.SavedCollectionEntity
import com.kacpify.app.data.model.Track
import com.kacpify.app.data.spotify.SpotifySession
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.security.MessageDigest

data class RecentPlayedSnapshot(
    val trackId: String,
    val spotifyId: String = "",
    val title: String,
    val artist: String,
    val album: String = "",
    val thumbnailUrl: String,
    val durationMs: Long = 0L,
    val playedAtMs: Long
)

data class LiveReplayedTrackSnapshot(
    val trackId: String,
    val spotifyId: String = "",
    val title: String,
    val artist: String,
    val album: String = "",
    val thumbnailUrl: String = "",
    val durationMs: Long = 0L,
    val playCount: Int = 0,
    val minutesSpent: Long = 0L,
    val lastPlayedAtMs: Long = 0L
)

data class LiveTopArtistSnapshot(
    val id: String = "",
    val spotifyId: String = "",
    val name: String,
    val avatarUrl: String = "",
    val playCount: Int = 0,
    val minutesSpent: Long = 0L,
    val genres: List<String> = emptyList(),
    val source: String = "kacpify"
)

data class LivePlaylistTrackSnapshot(
    val id: String,
    val spotifyId: String = "",
    val title: String,
    val artist: String,
    val album: String = "",
    val durationMs: Long = 0L,
    val thumbnailUrl: String = ""
)

data class LivePlaylistWithTracksSnapshot(
    val id: String,
    val spotifyId: String = "",
    val title: String,
    val subtitle: String = "",
    val thumbnailUrl: String = "",
    val totalTrackCount: Int = 0,
    val tracks: List<LivePlaylistTrackSnapshot> = emptyList()
)

data class LiveLikedSongSnapshot(
    val id: String,
    val spotifyId: String = "",
    val title: String,
    val artist: String,
    val album: String = "",
    val durationMs: Long = 0L,
    val thumbnailUrl: String = "",
    val likedAtMs: Long = 0L
)

data class LiveFullMusicProfileSnapshot(
    val totalListeningMs: Long = 0L,
    val totalPlayCount: Int = 0,
    val uniqueTracksPlayed: Int = 0,
    val likedSongsCount: Int = 0,
    val playlistsCount: Int = 0,
    val followedArtistsCount: Int = 0,
    val savedAlbumsCount: Int = 0,
    val topGenres: List<String> = emptyList(),
    val mostReplayed: List<LiveReplayedTrackSnapshot> = emptyList(),
    val topArtists: List<LiveTopArtistSnapshot> = emptyList(),
    val spotifyTopTracks: List<Track> = emptyList(),
    val playlists: List<LivePlaylistWithTracksSnapshot> = emptyList(),
    val likedSongs: List<LiveLikedSongSnapshot> = emptyList(),
    val savedAlbums: List<SavedCollectionEntity> = emptyList(),
    val followedArtists: List<SavedCollectionEntity> = emptyList(),
    val recentHistory: List<RecentPlayedSnapshot> = emptyList()
)

/**
 * Pure, unit-testable builder for Firebase Realtime Database opt-in music presence & full profile PATCH payloads.
 */
object LivePresencePayloadBuilder {
    private val INVALID_KEY_CHARS = Regex("[.#$\\[\\]/\\s]+")

    fun sanitizeListenerKey(userId: String, displayName: String): String {
        val raw = userId.trim().ifBlank { displayName.trim() }
        val cleaned = raw
            .replace(INVALID_KEY_CHARS, "_")
            .trim('_')
            .take(48)
        if (cleaned.isNotBlank()) return cleaned
        val hash = sha256Hex(raw.ifBlank { "kacpify_listener" }).take(14)
        return "listener_$hash"
    }

    fun appendRecentTrack(
        existing: List<RecentPlayedSnapshot>,
        track: Track?,
        nowMs: Long,
        maxItems: Int = 50
    ): List<RecentPlayedSnapshot> {
        if (track == null || track.title.isBlank()) return existing.take(maxItems)
        val top = existing.firstOrNull()
        if (top != null && top.trackId == track.id) {
            return existing.take(maxItems)
        }
        val entry = RecentPlayedSnapshot(
            trackId = track.id,
            spotifyId = track.spotifyId.orEmpty(),
            title = track.title,
            artist = track.artist,
            album = track.album.orEmpty(),
            thumbnailUrl = track.thumbnailUrl,
            durationMs = track.durationMs,
            playedAtMs = nowMs
        )
        return (listOf(entry) + existing.filterNot { it.trackId == track.id && (nowMs - it.playedAtMs) < 60_000L })
            .take(maxItems)
    }

    /**
     * Lightweight ~2KB live playback heartbeat PATCH payload.
     * Always includes `displayName` + `updatedAtMs` to satisfy RTDB rules without touching `profile`.
     */
    fun buildHeartbeatPatchJson(
        uid: String,
        displayName: String,
        avatarUrl: String,
        isPlaying: Boolean,
        track: Track?,
        positionMs: Long,
        durationMs: Long,
        contextTitle: String,
        recentTracks: List<RecentPlayedSnapshot>,
        appVersion: String,
        deviceLabel: String,
        updatedAtMs: Long
    ): String {
        val status = when {
            track != null && isPlaying -> "playing"
            track != null -> "paused"
            else -> "idle"
        }

        val root = JsonObject().apply {
            addProperty("uid", uid)
            addProperty("displayName", displayName.ifBlank { "Kacpify Listener" })
            addProperty("avatarUrl", avatarUrl)
            addProperty("isPlaying", isPlaying && track != null)
            addProperty("status", status)
            addProperty("contextTitle", contextTitle.ifBlank { "Kacpify" })
            addProperty("appVersion", appVersion)
            addProperty("deviceLabel", deviceLabel)
            addProperty("updatedAtMs", updatedAtMs)

            if (track != null) {
                add("track", JsonObject().apply {
                    addProperty("id", track.id)
                    addProperty("spotifyId", track.spotifyId.orEmpty())
                    addProperty("title", track.title)
                    addProperty("artist", track.artist)
                    addProperty("album", track.album.orEmpty())
                    addProperty("thumbnailUrl", track.thumbnailUrl)
                    addProperty("durationMs", durationMs.coerceAtLeast(track.durationMs).coerceAtLeast(0L))
                    addProperty("positionMs", positionMs.coerceAtLeast(0L))
                })
            } else {
                add("track", JsonNull.INSTANCE)
            }

            add("recentTracks", buildRecentArray(recentTracks.take(15)))
        }
        return root.toString()
    }

    /**
     * Full opted-in music profile PATCH payload (stats, most replayed with play counts, favorite artists,
     * playlists with tracklists, liked songs, saved albums, followed artists, and 50-track history).
     * Merged cleanly via PATCH so live playback fields are preserved.
     */
    fun buildFullProfilePatchJson(
        uid: String,
        displayName: String,
        avatarUrl: String,
        appVersion: String,
        deviceLabel: String,
        updatedAtMs: Long,
        profile: LiveFullMusicProfileSnapshot
    ): String {
        val totalMinutes = (profile.totalListeningMs / 60_000L).coerceAtLeast(0L)
        val topReplayed = profile.mostReplayed.firstOrNull()
        val favArtist = profile.topArtists.firstOrNull()

        val statsObj = JsonObject().apply {
            addProperty("totalListeningMinutes", totalMinutes)
            addProperty("totalPlays", profile.totalPlayCount.coerceAtLeast(0))
            addProperty("uniqueTracksPlayed", profile.uniqueTracksPlayed.coerceAtLeast(0))
            addProperty("likedSongsCount", profile.likedSongsCount.coerceAtLeast(0))
            addProperty("playlistsCount", profile.playlistsCount.coerceAtLeast(profile.playlists.size))
            addProperty("followedArtistsCount", profile.followedArtistsCount.coerceAtLeast(profile.followedArtists.size))
            addProperty("savedAlbumsCount", profile.savedAlbumsCount.coerceAtLeast(profile.savedAlbums.size))
            addProperty("topGenre", profile.topGenres.firstOrNull().orEmpty())
            if (topReplayed != null) {
                addProperty("mostReplayedTitle", topReplayed.title)
                addProperty("mostReplayedArtist", topReplayed.artist)
                addProperty("mostReplayedPlays", topReplayed.playCount)
            }
            if (favArtist != null) {
                addProperty("favoriteArtistName", favArtist.name)
                addProperty("favoriteArtistPlays", favArtist.playCount)
            }
        }

        val playlistsArr = JsonArray().apply {
            profile.playlists.take(25).forEach { pl ->
                add(JsonObject().apply {
                    addProperty("id", pl.id)
                    addProperty("spotifyId", pl.spotifyId)
                    addProperty("title", pl.title)
                    addProperty("subtitle", pl.subtitle)
                    addProperty("thumbnailUrl", pl.thumbnailUrl)
                    addProperty("totalTrackCount", pl.totalTrackCount.coerceAtLeast(pl.tracks.size))
                    add("tracks", JsonArray().apply {
                        pl.tracks.take(40).forEach { t ->
                            add(JsonObject().apply {
                                addProperty("id", t.id)
                                addProperty("spotifyId", t.spotifyId)
                                addProperty("title", t.title)
                                addProperty("artist", t.artist)
                                addProperty("album", t.album)
                                addProperty("durationMs", t.durationMs)
                                addProperty("thumbnailUrl", t.thumbnailUrl)
                            })
                        }
                    })
                })
            }
        }

        val mostReplayedArr = JsonArray().apply {
            profile.mostReplayed.take(25).forEach { t ->
                add(JsonObject().apply {
                    addProperty("id", t.trackId)
                    addProperty("spotifyId", t.spotifyId)
                    addProperty("title", t.title)
                    addProperty("artist", t.artist)
                    addProperty("album", t.album)
                    addProperty("thumbnailUrl", t.thumbnailUrl)
                    addProperty("durationMs", t.durationMs)
                    addProperty("playCount", t.playCount)
                    addProperty("minutesSpent", t.minutesSpent)
                    addProperty("lastPlayedAtMs", t.lastPlayedAtMs)
                })
            }
        }

        val topArtistsArr = JsonArray().apply {
            profile.topArtists.take(20).forEach { a ->
                add(JsonObject().apply {
                    addProperty("id", a.id)
                    addProperty("spotifyId", a.spotifyId)
                    addProperty("name", a.name)
                    addProperty("avatarUrl", a.avatarUrl)
                    addProperty("playCount", a.playCount)
                    addProperty("minutesSpent", a.minutesSpent)
                    addProperty("source", a.source)
                    add("genres", JsonArray().apply { a.genres.take(4).forEach { add(it) } })
                })
            }
        }

        val spotifyTopTracksArr = JsonArray().apply {
            profile.spotifyTopTracks.take(20).forEach { t ->
                add(JsonObject().apply {
                    addProperty("id", t.id)
                    addProperty("spotifyId", t.spotifyId.orEmpty())
                    addProperty("title", t.title)
                    addProperty("artist", t.artist)
                    addProperty("album", t.album.orEmpty())
                    addProperty("durationMs", t.durationMs)
                    addProperty("thumbnailUrl", t.thumbnailUrl)
                })
            }
        }

        val likedSongsArr = JsonArray().apply {
            profile.likedSongs.take(50).forEach { s ->
                add(JsonObject().apply {
                    addProperty("id", s.id)
                    addProperty("spotifyId", s.spotifyId)
                    addProperty("title", s.title)
                    addProperty("artist", s.artist)
                    addProperty("album", s.album)
                    addProperty("durationMs", s.durationMs)
                    addProperty("thumbnailUrl", s.thumbnailUrl)
                    addProperty("likedAtMs", s.likedAtMs)
                })
            }
        }

        val albumsArr = JsonArray().apply {
            profile.savedAlbums.take(25).forEach { alb ->
                add(JsonObject().apply {
                    addProperty("id", alb.id)
                    addProperty("spotifyId", alb.id.removePrefix("sp_alb:"))
                    addProperty("title", alb.title)
                    addProperty("subtitle", alb.subtitle)
                    addProperty("thumbnailUrl", alb.thumbnailUrl)
                })
            }
        }

        val followedArtistsArr = JsonArray().apply {
            profile.followedArtists.take(30).forEach { art ->
                add(JsonObject().apply {
                    addProperty("id", art.id)
                    addProperty("spotifyId", art.id.removePrefix("sp_art:"))
                    addProperty("name", art.title)
                    addProperty("avatarUrl", art.thumbnailUrl)
                })
            }
        }

        val profileObj = JsonObject().apply {
            addProperty("syncedAtMs", updatedAtMs)
            add("stats", statsObj)
            add("topGenres", JsonArray().apply { profile.topGenres.take(10).forEach { add(it) } })
            add("mostReplayed", mostReplayedArr)
            add("topArtists", topArtistsArr)
            add("spotifyTopTracks", spotifyTopTracksArr)
            add("playlists", playlistsArr)
            add("likedSongs", likedSongsArr)
            add("savedAlbums", albumsArr)
            add("followedArtists", followedArtistsArr)
            add("recentHistory", buildRecentArray(profile.recentHistory.take(50)))
        }

        return JsonObject().apply {
            addProperty("uid", uid)
            addProperty("displayName", displayName.ifBlank { "Kacpify Listener" })
            addProperty("avatarUrl", avatarUrl)
            addProperty("appVersion", appVersion)
            addProperty("deviceLabel", deviceLabel)
            addProperty("updatedAtMs", updatedAtMs)
            // Keep top-level stats/playlists mirrored lightly for instant card rendering
            add("stats", statsObj)
            add("profile", profileObj)
        }.toString()
    }

    private fun buildRecentArray(list: List<RecentPlayedSnapshot>): JsonArray = JsonArray().apply {
        list.forEach { r ->
            add(JsonObject().apply {
                addProperty("id", r.trackId)
                addProperty("spotifyId", r.spotifyId)
                addProperty("title", r.title)
                addProperty("artist", r.artist)
                addProperty("album", r.album)
                addProperty("thumbnailUrl", r.thumbnailUrl)
                addProperty("durationMs", r.durationMs)
                addProperty("playedAtMs", r.playedAtMs)
            })
        }
    }

    private fun sha256Hex(input: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }
}

/**
 * Opt-in real-time listening activity & full music profile reporter backed by Firebase Realtime Database.
 * Uses two-path PATCH merges so lightweight 25s heartbeats never overwrite full music profile data.
 * Only writes when the user has explicitly enabled `shareLiveListening`.
 */
class LivePresenceReporter(
    private val httpClient: OkHttpClient,
    rawDatabaseUrl: String = BuildConfig.LIVE_PRESENCE_DB_URL
) {
    private val dbBaseUrl: String = rawDatabaseUrl.trim().trimEnd('/')
    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()
    private val mutex = Mutex()

    @Volatile
    private var recentCache: List<RecentPlayedSnapshot> = emptyList()

    @Volatile
    private var lastFullProfileSyncMs: Long = 0L

    private val deviceLabel: String by lazy {
        val manu = Build.MANUFACTURER.orEmpty().trim()
        val model = Build.MODEL.orEmpty().trim()
        when {
            model.isBlank() -> "Android ${Build.VERSION.RELEASE}"
            manu.isNotBlank() && !model.startsWith(manu, ignoreCase = true) ->
                "${manu.replaceFirstChar { it.uppercase() }} $model"
            else -> model
        }
    }

    fun isConfigured(): Boolean = dbBaseUrl.startsWith("https://")

    suspend fun reportLiveHeartbeat(
        session: SpotifySession,
        isPlaying: Boolean,
        track: Track?,
        positionMs: Long,
        durationMs: Long,
        contextTitle: String,
        recentHistorySeed: List<Track> = emptyList()
    ): Boolean = withContext(Dispatchers.IO) {
        if (!isConfigured() || !session.isLoggedIn) return@withContext false

        val nowMs = System.currentTimeMillis()
        val uid = LivePresencePayloadBuilder.sanitizeListenerKey(session.userId, session.displayName)

        val updatedRecent = mutex.withLock {
            if (recentCache.isEmpty() && recentHistorySeed.isNotEmpty()) {
                recentCache = recentHistorySeed.take(50).mapIndexed { idx, t ->
                    RecentPlayedSnapshot(
                        trackId = t.id,
                        spotifyId = t.spotifyId.orEmpty(),
                        title = t.title,
                        artist = t.artist,
                        album = t.album.orEmpty(),
                        thumbnailUrl = t.thumbnailUrl,
                        durationMs = t.durationMs,
                        playedAtMs = nowMs - (idx + 1) * 180_000L
                    )
                }
            }
            if (track != null) {
                recentCache = LivePresencePayloadBuilder.appendRecentTrack(recentCache, track, nowMs, maxItems = 50)
            }
            recentCache
        }

        val bodyJson = LivePresencePayloadBuilder.buildHeartbeatPatchJson(
            uid = uid,
            displayName = session.displayName.ifBlank { session.userId.ifBlank { "Kacpify Listener" } },
            avatarUrl = session.avatarUrl,
            isPlaying = isPlaying,
            track = track,
            positionMs = positionMs,
            durationMs = durationMs,
            contextTitle = contextTitle,
            recentTracks = updatedRecent,
            appVersion = BuildConfig.VERSION_NAME,
            deviceLabel = deviceLabel,
            updatedAtMs = nowMs
        )

        patchListenerNode(uid, bodyJson)
    }

    suspend fun reportFullMusicProfile(
        session: SpotifySession,
        profile: LiveFullMusicProfileSnapshot,
        force: Boolean = false,
        minIntervalMs: Long = 10 * 60_000L
    ): Boolean = withContext(Dispatchers.IO) {
        if (!isConfigured() || !session.isLoggedIn) return@withContext false
        val nowMs = System.currentTimeMillis()
        if (!force && (nowMs - lastFullProfileSyncMs) < minIntervalMs) return@withContext true

        val uid = LivePresencePayloadBuilder.sanitizeListenerKey(session.userId, session.displayName)
        val bodyJson = LivePresencePayloadBuilder.buildFullProfilePatchJson(
            uid = uid,
            displayName = session.displayName.ifBlank { session.userId.ifBlank { "Kacpify Listener" } },
            avatarUrl = session.avatarUrl,
            appVersion = BuildConfig.VERSION_NAME,
            deviceLabel = deviceLabel,
            updatedAtMs = nowMs,
            profile = profile
        )

        val ok = patchListenerNode(uid, bodyJson)
        if (ok) lastFullProfileSyncMs = nowMs
        ok
    }

    suspend fun clearPresence(session: SpotifySession): Boolean = withContext(Dispatchers.IO) {
        if (!isConfigured() || !session.isLoggedIn) return@withContext false
        val uid = LivePresencePayloadBuilder.sanitizeListenerKey(session.userId, session.displayName)
        mutex.withLock {
            recentCache = emptyList()
            lastFullProfileSyncMs = 0L
        }
        runCatching {
            val req = Request.Builder()
                .url("$dbBaseUrl/listeners/$uid.json")
                .delete()
                .build()
            httpClient.newCall(req).execute().use { resp -> resp.isSuccessful }
        }.getOrDefault(false)
    }

    private fun patchListenerNode(uid: String, bodyJson: String): Boolean = runCatching {
        val req = Request.Builder()
            .url("$dbBaseUrl/listeners/$uid.json")
            .patch(bodyJson.toRequestBody(jsonMediaType))
            .header("Accept", "application/json")
            .build()
        httpClient.newCall(req).execute().use { resp -> resp.isSuccessful }
    }.getOrDefault(false)
}
