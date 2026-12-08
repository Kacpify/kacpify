package com.kacpify.app.data.ytmusic

import com.google.gson.JsonParser
import com.kacpify.app.data.model.LrcParser
import com.kacpify.app.data.model.LyricsResult
import com.kacpify.app.data.model.Track
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.ConcurrentHashMap

class LyricsRepository(
    private val httpClient: OkHttpClient,
    private val innerTubeClient: InnerTubeClient,
    private val matcher: SpotifyToYtMusicMatcher
) {
    private val cache = ConcurrentHashMap<String, LyricsResult>()

    suspend fun getLyrics(track: Track): LyricsResult = withContext(Dispatchers.IO) {
        cache[track.id]?.let { return@withContext it }

        // 1. Try LRCLIB first for Spotify-style synced timestamped lyrics
        val lrclib = fetchFromLrclib(track)
        if (lrclib != null && lrclib.hasSynced) {
            cache[track.id] = lrclib
            return@withContext lrclib
        }

        // 2. Fallback to YouTube Music official lyrics using the matched YT Music studio videoId
        val ytVideoId = runCatching { matcher.resolveYtVideoId(track, strictStudioOnly = true) }.getOrNull()
        val ytmPlain = if (!ytVideoId.isNullOrBlank()) fetchFromYtMusic(ytVideoId) else null
        val result = when {
            !ytmPlain.isNullOrBlank() -> LyricsResult(
                plainLyrics = ytmPlain,
                source = "YouTube Music"
            )
            lrclib != null && lrclib.hasAny -> lrclib
            else -> LyricsResult()
        }

        if (result.hasAny) {
            cache[track.id] = result
        }
        result
    }

    private fun fetchFromLrclib(track: Track): LyricsResult? {
        return try {
            val cleanTitle = track.title
                .replace(Regex("""\s*[\(\[](?:official|feat\.|ft\.|lyric|audio|video|remaster).*?[\)\]]""", RegexOption.IGNORE_CASE), "")
                .trim()
                .ifBlank { track.title }
            val primaryArtist = track.artist.split(",", "&", "feat.", "ft.").first().trim()

            val url = "https://lrclib.net/api/search".toHttpUrl().newBuilder()
                .addQueryParameter("track_name", cleanTitle)
                .addQueryParameter("artist_name", primaryArtist)
                .build()

            val request = Request.Builder()
                .url(url)
                .header("User-Agent", "Kacpify/1.0.0 (Android)")
                .get()
                .build()

            httpClient.newCall(request).execute().use { resp ->
                if (!resp.isSuccessful) return null
                val raw = resp.body?.string() ?: return null
                val arr = JsonParser.parseString(raw).asJsonArray
                if (arr.size() == 0) return null

                val durationSec = track.durationMs / 1000.0
                var bestSynced: String? = null
                var bestPlain: String? = null
                var bestDiff = Double.MAX_VALUE

                for (el in arr) {
                    if (!el.isJsonObject) continue
                    val obj = el.asJsonObject
                    val synced = obj.get("syncedLyrics")?.takeIf { !it.isJsonNull }?.asString
                    val plain = obj.get("plainLyrics")?.takeIf { !it.isJsonNull }?.asString
                    val itemDur = obj.get("duration")?.takeIf { !it.isJsonNull }?.asDouble ?: 0.0
                    val diff = if (durationSec > 0 && itemDur > 0) kotlin.math.abs(durationSec - itemDur) else 5.0

                    if (!synced.isNullOrBlank() && diff < bestDiff) {
                        bestDiff = diff
                        bestSynced = synced
                        bestPlain = plain
                    } else if (bestPlain.isNullOrBlank() && !plain.isNullOrBlank()) {
                        bestPlain = plain
                    }
                }

                val parsedLines = LrcParser.parse(bestSynced)
                if (parsedLines.isNotEmpty() || !bestPlain.isNullOrBlank()) {
                    LyricsResult(
                        syncedLines = parsedLines,
                        plainLyrics = bestPlain,
                        source = "LRCLIB"
                    )
                } else null
            }
        } catch (_: Exception) {
            null
        }
    }

    private suspend fun fetchFromYtMusic(videoId: String): String? {
        return try {
            val nextJson = innerTubeClient.next(videoId = videoId)
            val lyricsId = InnerTubeParser.parseLyricsBrowseId(nextJson) ?: return null
            val browseJson = innerTubeClient.browse(browseId = lyricsId)
            InnerTubeParser.parseYtMusicLyrics(browseJson)
        } catch (_: Exception) {
            null
        }
    }
}
