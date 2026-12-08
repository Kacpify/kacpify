package com.kacpify.app.data.live

import android.os.Build
import com.google.gson.JsonArray
import com.google.gson.JsonNull
import com.google.gson.JsonObject
import com.kacpify.app.BuildConfig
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
    val title: String,
    val artist: String,
    val thumbnailUrl: String,
    val playedAtMs: Long
)

/**
 * Pure, unit-testable builder for Firebase Realtime Database presence records.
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
        maxItems: Int = 10
    ): List<RecentPlayedSnapshot> {
        if (track == null || track.title.isBlank()) return existing.take(maxItems)
        val top = existing.firstOrNull()
        if (top != null && top.trackId == track.id) {
            return existing.take(maxItems)
        }
        val entry = RecentPlayedSnapshot(
            trackId = track.id,
            title = track.title,
            artist = track.artist,
            thumbnailUrl = track.thumbnailUrl,
            playedAtMs = nowMs
        )
        return (listOf(entry) + existing.filterNot { it.trackId == track.id && (nowMs - it.playedAtMs) < 60_000L })
            .take(maxItems)
    }

    fun buildPayloadJson(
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

            add("recentTracks", JsonArray().apply {
                recentTracks.take(10).forEach { r ->
                    add(JsonObject().apply {
                        addProperty("id", r.trackId)
                        addProperty("title", r.title)
                        addProperty("artist", r.artist)
                        addProperty("thumbnailUrl", r.thumbnailUrl)
                        addProperty("playedAtMs", r.playedAtMs)
                    })
                }
            })
        }
        return root.toString()
    }

    private fun sha256Hex(input: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }
}

/**
 * Opt-in real-time listening activity reporter backed by Firebase Realtime Database.
 * Only writes when the user has explicitly enabled `shareLiveListening`.
 * Supports instant deletion via `clearPresence()`.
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

    suspend fun reportState(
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
                recentCache = recentHistorySeed.take(10).mapIndexed { idx, t ->
                    RecentPlayedSnapshot(
                        trackId = t.id,
                        title = t.title,
                        artist = t.artist,
                        thumbnailUrl = t.thumbnailUrl,
                        playedAtMs = nowMs - (idx + 1) * 180_000L
                    )
                }
            }
            if (track != null) {
                recentCache = LivePresencePayloadBuilder.appendRecentTrack(recentCache, track, nowMs)
            }
            recentCache
        }

        val bodyJson = LivePresencePayloadBuilder.buildPayloadJson(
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

        runCatching {
            val req = Request.Builder()
                .url("$dbBaseUrl/listeners/$uid.json")
                .put(bodyJson.toRequestBody(jsonMediaType))
                .header("Accept", "application/json")
                .build()
            httpClient.newCall(req).execute().use { resp -> resp.isSuccessful }
        }.getOrDefault(false)
    }

    suspend fun clearPresence(session: SpotifySession): Boolean = withContext(Dispatchers.IO) {
        if (!isConfigured() || !session.isLoggedIn) return@withContext false
        val uid = LivePresencePayloadBuilder.sanitizeListenerKey(session.userId, session.displayName)
        mutex.withLock { recentCache = emptyList() }
        runCatching {
            val req = Request.Builder()
                .url("$dbBaseUrl/listeners/$uid.json")
                .delete()
                .build()
            httpClient.newCall(req).execute().use { resp -> resp.isSuccessful }
        }.getOrDefault(false)
    }
}
