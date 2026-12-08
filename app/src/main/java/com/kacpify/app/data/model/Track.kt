package com.kacpify.app.data.model

import androidx.compose.runtime.Immutable

@Immutable
data class Track(
    val id: String,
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
    val musicVideoType: String? = null
) {
    val highResThumbnailUrl: String
        get() = upgradeThumbnailUrl(thumbnailUrl, size = 544)

    val cardThumbnailUrl: String
        get() = upgradeThumbnailUrl(thumbnailUrl, size = 320)

    val formattedDuration: String
        get() = formatDurationMs(durationMs)

    val isOfficialStudioAudio: Boolean
        get() = musicVideoType == "MUSIC_VIDEO_TYPE_ATV" || spotifyId != null
}

enum class AudioQuality(val label: String, val subtitle: String, val targetMaxBitrate: Int) {
    AUTO("Automatic", "Best balance of studio quality and fast start", 180_000),
    HIGH("Very High", "Highest available Opus / AAC stream (~160 kbps)", Int.MAX_VALUE),
    MEDIUM("Normal", "Standard ~128 kbps audio", 135_000),
    LOW("Data Saver", "Low bandwidth ~50–64 kbps", 72_000)
}

enum class ExtractorMode(val label: String, val subtitle: String) {
    AUTO("Smart Auto (Recommended)", "Fast VisionOS InnerTube with NewPipeExtractor fallback"),
    NEWPIPE_FIRST("NewPipeExtractor Primary", "Uses NewPipeExtractor v0.27.1 first, InnerTube fallback"),
    INNERTUBE_ONLY("InnerTube Direct", "VisionOS + Android VR InnerTube clients only")
}

data class AudioStreamInfo(
    val videoId: String,
    val url: String,
    val mimeType: String,
    val bitrate: Int,
    val codecLabel: String,
    val userAgent: String,
    val expiresAtMs: Long,
    val source: String
) {
    val qualityBadge: String
        get() {
            val kbps = if (bitrate > 0) "${bitrate / 1000} kbps" else ""
            return listOf(codecLabel, kbps).filter { it.isNotBlank() }.joinToString(" • ")
        }
}

fun upgradeThumbnailUrl(url: String, size: Int = 544): String {
    if (url.isBlank()) return ""
    var upgraded = url.trim()
    if (upgraded.startsWith("//")) {
        upgraded = "https:$upgraded"
    }
    // Spotify CDN (i.scdn.co, mosaic.scdn.co, image-cdn-ak.spotifycdn.com) is already crisp square art
    if (upgraded.contains("scdn.co") || upgraded.contains("spotifycdn.com")) {
        return upgraded
    }
    // Google / YouTube Music thumbnails: only adjust width/height numbers, preserving flags & signatures
    if (upgraded.contains("googleusercontent.com") || upgraded.contains("ggpht.com")) {
        if (upgraded.contains(Regex("=w\\d+-h\\d+"))) {
            upgraded = upgraded.replace(Regex("=w\\d+-h\\d+"), "=w$size-h$size")
        } else if (upgraded.contains(Regex("=s\\d+"))) {
            upgraded = upgraded.replace(Regex("=s\\d+"), "=s$size")
        }
        return upgraded
    }
    // YouTube video thumbnails: strictly match path segment with leading slash (never corrupt hqdefault/sddefault!)
    if (upgraded.contains("i.ytimg.com/vi/")) {
        upgraded = upgraded.replace("/default.jpg", "/hqdefault.jpg")
            .replace("/mqdefault.jpg", "/hqdefault.jpg")
    }
    return upgraded
}

fun formatDurationMs(durationMs: Long): String {
    if (durationMs <= 0L) return "0:00"
    val totalSeconds = durationMs / 1000L
    val hours = totalSeconds / 3600L
    val minutes = (totalSeconds % 3600L) / 60L
    val seconds = totalSeconds % 60L
    return if (hours > 0L) {
        "%d:%02d:%02d".format(hours, minutes, seconds)
    } else {
        "%d:%02d".format(minutes, seconds)
    }
}

fun formatRemainingMs(positionMs: Long, durationMs: Long): String {
    val rem = (durationMs - positionMs).coerceAtLeast(0L)
    return "-${formatDurationMs(rem)}"
}

fun parseDurationTextToMs(text: String?): Long {
    if (text.isNullOrBlank()) return 0L
    val clean = text.trim()
    val parts = clean.split(":").mapNotNull { it.trim().toLongOrNull() }
    return when (parts.size) {
        2 -> (parts[0] * 60L + parts[1]) * 1000L
        3 -> (parts[0] * 3600L + parts[1] * 60L + parts[2]) * 1000L
        else -> 0L
    }
}
