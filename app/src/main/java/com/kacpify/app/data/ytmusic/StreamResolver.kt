package com.kacpify.app.data.ytmusic

import android.net.Uri
import com.google.gson.JsonObject
import com.kacpify.app.data.model.AudioQuality
import com.kacpify.app.data.model.AudioStreamInfo
import com.kacpify.app.data.model.ExtractorMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.schabi.newpipe.extractor.ServiceList
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap

class StreamResolver(
    private val innerTubeClient: InnerTubeClient
) {
    private val cache = ConcurrentHashMap<String, AudioStreamInfo>()

    fun invalidate(videoId: String) {
        cache.remove(videoId)
    }

    fun getCached(videoId: String): AudioStreamInfo? {
        val info = cache[videoId] ?: return null
        val now = System.currentTimeMillis()
        // Keep a 10-minute safety window before GoogleVideo link expiration
        return if (info.expiresAtMs - now > 10 * 60_000L) info else {
            cache.remove(videoId)
            null
        }
    }

    suspend fun resolveAudioStream(
        videoId: String,
        quality: AudioQuality = AudioQuality.AUTO,
        mode: ExtractorMode = ExtractorMode.AUTO,
        forceRefresh: Boolean = false
    ): AudioStreamInfo = withContext(Dispatchers.IO) {
        if (!forceRefresh) {
            getCached(videoId)?.let { return@withContext it }
        } else {
            cache.remove(videoId)
        }

        val errors = mutableListOf<String>()

        val tiers: List<Pair<String, suspend () -> AudioStreamInfo>> = when (mode) {
            ExtractorMode.AUTO -> listOf(
                "VisionOS" to { resolveViaVisionOs(videoId, quality, forceRefresh) },
                "NewPipeExtractor" to { resolveViaNewPipe(videoId, quality) },
                "AndroidVR" to { resolveViaAndroidVr(videoId, quality, forceRefresh) }
            )
            ExtractorMode.NEWPIPE_FIRST -> listOf(
                "NewPipeExtractor" to { resolveViaNewPipe(videoId, quality) },
                "VisionOS" to { resolveViaVisionOs(videoId, quality, forceRefresh) },
                "AndroidVR" to { resolveViaAndroidVr(videoId, quality, forceRefresh) }
            )
            ExtractorMode.INNERTUBE_ONLY -> listOf(
                "VisionOS" to { resolveViaVisionOs(videoId, quality, forceRefresh) },
                "AndroidVR" to { resolveViaAndroidVr(videoId, quality, forceRefresh) }
            )
        }

        for ((name, resolver) in tiers) {
            try {
                val stream = resolver()
                cache[videoId] = stream
                return@withContext stream
            } catch (e: Exception) {
                errors.add("$name: ${e.message}")
            }
        }

        throw IOException("Failed to extract audio for $videoId (${errors.joinToString("; ")})")
    }

    private suspend fun resolveViaVisionOs(
        videoId: String,
        quality: AudioQuality,
        forceRefreshVisitor: Boolean
    ): AudioStreamInfo {
        var json = innerTubeClient.fetchVisionOsPlayer(videoId, forceRefreshVisitor = forceRefreshVisitor)
        val status = json.getAsJsonObject("playabilityStatus")?.get("status")?.asString
        if (status != "OK" && !forceRefreshVisitor) {
            // Retry once with a fresh client-bound visitorData
            json = innerTubeClient.fetchVisionOsPlayer(videoId, forceRefreshVisitor = true)
        }
        return pickBestAudioFromPlayerJson(
            videoId = videoId,
            json = json,
            quality = quality,
            userAgent = InnerTubeClient.VISIONOS_USER_AGENT,
            source = "VisionOS"
        )
    }

    private suspend fun resolveViaAndroidVr(
        videoId: String,
        quality: AudioQuality,
        forceRefreshVisitor: Boolean
    ): AudioStreamInfo {
        var json = innerTubeClient.fetchAndroidVrPlayer(videoId, forceRefreshVisitor = forceRefreshVisitor)
        val status = json.getAsJsonObject("playabilityStatus")?.get("status")?.asString
        if (status != "OK" && !forceRefreshVisitor) {
            json = innerTubeClient.fetchAndroidVrPlayer(videoId, forceRefreshVisitor = true)
        }
        return pickBestAudioFromPlayerJson(
            videoId = videoId,
            json = json,
            quality = quality,
            userAgent = InnerTubeClient.ANDROID_VR_USER_AGENT,
            source = "AndroidVR"
        )
    }

    private fun resolveViaNewPipe(
        videoId: String,
        quality: AudioQuality
    ): AudioStreamInfo {
        val extractor = ServiceList.YouTube.getStreamExtractor("https://www.youtube.com/watch?v=$videoId")
        extractor.fetchPage()
        val streams = extractor.audioStreams
            .filter { !it.content.isNullOrBlank() }

        if (streams.isEmpty()) {
            throw IOException("NewPipeExtractor returned no audio streams")
        }

        val candidates = streams.map { s ->
            val bitrateBps = if (s.averageBitrate > 0) s.averageBitrate * 1000 else 128_000
            val mime = s.format?.mimeType ?: "audio/mp4"
            val codec = when {
                mime.contains("webm", true) || s.codec?.contains("opus", true) == true -> "OPUS"
                else -> "AAC"
            }
            CandidateFormat(
                url = s.content,
                mimeType = mime,
                bitrate = bitrateBps,
                codecLabel = codec
            )
        }

        val best = selectCandidate(candidates, quality)
        return AudioStreamInfo(
            videoId = videoId,
            url = best.url,
            mimeType = best.mimeType,
            bitrate = best.bitrate,
            codecLabel = best.codecLabel,
            userAgent = InnerTubeClient.VISIONOS_USER_AGENT,
            expiresAtMs = parseExpireMs(best.url),
            source = "NewPipe"
        )
    }

    private fun pickBestAudioFromPlayerJson(
        videoId: String,
        json: JsonObject,
        quality: AudioQuality,
        userAgent: String,
        source: String
    ): AudioStreamInfo {
        val playability = json.getAsJsonObject("playabilityStatus")
        val status = playability?.get("status")?.asString ?: "UNKNOWN"
        if (status != "OK") {
            val reason = playability?.get("reason")?.asString ?: status
            throw IOException("Unplayable ($status): $reason")
        }

        val adaptive = json.getAsJsonObject("streamingData")
            ?.getAsJsonArray("adaptiveFormats")
            ?: throw IOException("No adaptiveFormats in player response")

        val candidates = mutableListOf<CandidateFormat>()
        for (el in adaptive) {
            if (!el.isJsonObject) continue
            val obj = el.asJsonObject
            val mime = obj.get("mimeType")?.asString ?: continue
            if (!mime.startsWith("audio/")) continue
            val url = obj.get("url")?.asString?.takeIf { it.isNotBlank() } ?: continue
            val bitrate = obj.get("bitrate")?.asInt ?: obj.get("averageBitrate")?.asInt ?: 128_000
            val codecLabel = when {
                mime.contains("opus", ignoreCase = true) -> "OPUS"
                mime.contains("mp4a", ignoreCase = true) -> "AAC"
                mime.contains("webm", ignoreCase = true) -> "WEBM"
                else -> "M4A"
            }
            candidates.add(
                CandidateFormat(
                    url = url,
                    mimeType = mime.substringBefore(";").trim(),
                    bitrate = bitrate,
                    codecLabel = codecLabel
                )
            )
        }

        if (candidates.isEmpty()) {
            throw IOException("No direct audio stream URLs found")
        }

        val best = selectCandidate(candidates, quality)
        return AudioStreamInfo(
            videoId = videoId,
            url = best.url,
            mimeType = best.mimeType,
            bitrate = best.bitrate,
            codecLabel = best.codecLabel,
            userAgent = userAgent,
            expiresAtMs = parseExpireMs(best.url),
            source = source
        )
    }

    private fun selectCandidate(
        candidates: List<CandidateFormat>,
        quality: AudioQuality
    ): CandidateFormat {
        val sortedByBitrate = candidates.sortedByDescending { it.bitrate }
        return when (quality) {
            AudioQuality.HIGH -> {
                // Highest bitrate overall (preferring Opus 160k / AAC 128k+)
                sortedByBitrate.first()
            }
            AudioQuality.AUTO -> {
                // Prefer AAC ~128k or Opus ~160k for ultra-smooth hardware decode & great quality
                sortedByBitrate.firstOrNull { it.bitrate <= quality.targetMaxBitrate }
                    ?: sortedByBitrate.first()
            }
            AudioQuality.MEDIUM -> {
                sortedByBitrate.firstOrNull { it.bitrate <= quality.targetMaxBitrate }
                    ?: sortedByBitrate.last()
            }
            AudioQuality.LOW -> {
                sortedByBitrate.lastOrNull { it.bitrate <= quality.targetMaxBitrate }
                    ?: sortedByBitrate.last()
            }
        }
    }

    private fun parseExpireMs(url: String): Long {
        return try {
            val expireSec = Uri.parse(url).getQueryParameter("expire")?.toLongOrNull()
            if (expireSec != null) expireSec * 1000L else System.currentTimeMillis() + 5 * 3600_000L
        } catch (_: Exception) {
            // Fallback for pure JVM unit tests where android.net.Uri is mocked/unavailable
            val match = Regex("""[?&]expire=(\d+)""").find(url)
            val sec = match?.groupValues?.getOrNull(1)?.toLongOrNull()
            if (sec != null) sec * 1000L else System.currentTimeMillis() + 5 * 3600_000L
        }
    }

    private data class CandidateFormat(
        val url: String,
        val mimeType: String,
        val bitrate: Int,
        val codecLabel: String
    )
}
