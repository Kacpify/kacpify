package com.kacpify.app.data.ytmusic

import com.kacpify.app.data.local.KacpifyDao
import com.kacpify.app.data.local.TrackMatchEntity
import com.kacpify.app.data.model.BrowseItem
import com.kacpify.app.data.model.SearchFilter
import com.kacpify.app.data.model.Track
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException
import kotlin.math.abs

/**
 * Matches any Spotify studio track (or raw Track) to the EXACT official studio
 * Audio Track Video (MUSIC_VIDEO_TYPE_ATV) on YouTube Music — avoiding music videos,
 * live recordings, covers, slowed/sped-up edits, and fan uploads.
 */
class SpotifyToYtMusicMatcher(
    private val innerTubeClient: InnerTubeClient,
    private val dao: KacpifyDao
) {
    companion object {
        private val UNWANTED_KEYWORDS = listOf(
            "official video",
            "music video",
            "official music video",
            "lyric video",
            "lyrics",
            "live",
            "concert",
            "acoustic",
            "cover",
            "karaoke",
            "instrumental",
            "remix",
            "sped up",
            "slowed",
            "reverb",
            "8d",
            "nightcore",
            "reaction",
            "teaser",
            "trailer",
            "behind the scenes"
        )
    }

    suspend fun resolveYtVideoId(track: Track, strictStudioOnly: Boolean = true): String =
        withContext(Dispatchers.IO) {
            // 1. If already a direct YT Music ATV videoId (not a Spotify track)
            if (!track.ytVideoId.isNullOrBlank() && track.spotifyId == null) {
                return@withContext track.ytVideoId
            }
            if (!track.id.startsWith("sp:") && track.spotifyId == null && track.id.length == 11) {
                return@withContext track.id
            }

            // 2. Check cached permanent match in Room DB
            dao.getTrackMatch(track.id)?.ytVideoId?.takeIf { it.isNotBlank() }?.let {
                return@withContext it
            }

            // 3. Pass 1: Exact ISRC search on YT Music SONGS shelf (highest accuracy for studio masters!)
            val isrc = track.isrc?.trim()?.takeIf { it.length >= 10 }
            if (isrc != null) {
                val isrcCandidates = searchSongCandidates(isrc)
                val bestIsrc = pickBestStudioCandidate(track, isrcCandidates, strictStudioOnly)
                if (bestIsrc != null && bestIsrc.score >= 850) {
                    val vid = bestIsrc.item.videoId?.takeIf { it.isNotBlank() }
                        ?: throw IOException("YouTube Music returned a song without a playable video ID")
                    dao.saveTrackMatch(TrackMatchEntity(track.id, vid, bestIsrc.item.title))
                    return@withContext vid
                }
            }

            // 4. Pass 2: Strict Songs-only search using clean title + primary artist
            val cleanTitle = cleanQueryTitle(track.title)
            val primaryArtist = track.artist.split(",", "&").first().trim()
            val query = "$cleanTitle $primaryArtist".trim()
            val candidates = searchSongCandidates(query)
            val best = pickBestStudioCandidate(track, candidates, strictStudioOnly)
                ?: candidates.firstOrNull { !it.videoId.isNullOrBlank() }?.let { ScoredCandidate(it, 0) }
                ?: throw IOException("No official YouTube Music audio track found for \"${track.title}\" by ${track.artist}")

            val vid = best.item.videoId?.takeIf { it.isNotBlank() }
                ?: throw IOException("YouTube Music returned a song without a playable video ID")
            dao.saveTrackMatch(TrackMatchEntity(track.id, vid, best.item.title))
            vid
        }

    private suspend fun searchSongCandidates(query: String): List<BrowseItem> {
        return runCatching {
            val json = innerTubeClient.search(query = query, params = SearchFilter.SONGS.params)
            val results = InnerTubeParser.parseSearchResults(json, query, SearchFilter.SONGS)
            results.sections.flatMap { it.items }.filter { !it.videoId.isNullOrBlank() }
        }.getOrDefault(emptyList())
    }

    internal fun pickBestStudioCandidate(
        target: Track,
        candidates: List<BrowseItem>,
        strictStudioOnly: Boolean
    ): ScoredCandidate? {
        if (candidates.isEmpty()) return null
        val targetTitleNorm = normalize(target.title)
        val targetArtistNorm = normalize(target.artist)
        val targetArtistsTokens = target.artist.split(",", "&", "feat.", "ft.")
            .map { normalize(it) }
            .filter { it.length >= 2 }

        return candidates.map { item ->
            var score = 0
            val candTitleNorm = normalize(item.title)
            val candSubNorm = normalize(item.subtitle)

            // 1. Official Studio Audio Track Video (ATV) vs Music Video (OMV) vs User Upload (UGC)
            when (item.musicVideoType) {
                "MUSIC_VIDEO_TYPE_ATV" -> score += 1000
                "MUSIC_VIDEO_TYPE_OMV" -> score += if (strictStudioOnly) -700 else -150
                "MUSIC_VIDEO_TYPE_UGC" -> score += if (strictStudioOnly) -950 else -300
                else -> {
                    // Songs shelf items without explicit OMV/UGC are usually ATV studio songs
                    score += 450
                }
            }

            // 2. Duration accuracy (Studio masters match Spotify duration within seconds; music videos have intros/outros!)
            if (target.durationMs > 0L && item.durationMs > 0L) {
                val deltaSec = abs(target.durationMs - item.durationMs) / 1000L
                score += when {
                    deltaSec <= 3L -> 350
                    deltaSec <= 7L -> 220
                    deltaSec <= 15L -> 70
                    deltaSec <= 25L -> -120
                    else -> -450
                }
            }

            // 3. Title similarity
            if (candTitleNorm == targetTitleNorm) {
                score += 320
            } else if (candTitleNorm.contains(targetTitleNorm) || targetTitleNorm.contains(candTitleNorm)) {
                score += 200
            } else {
                val targetWords = targetTitleNorm.split(" ").filter { it.length >= 2 }.toSet()
                val candWords = candTitleNorm.split(" ").filter { it.length >= 2 }.toSet()
                val overlap = targetWords.intersect(candWords).size
                if (targetWords.isNotEmpty()) {
                    score += ((overlap.toFloat() / targetWords.size) * 180f).toInt()
                }
            }

            // 4. Artist match
            val artistMatched = targetArtistsTokens.any { token ->
                candSubNorm.contains(token) || candTitleNorm.contains(token)
            } || (targetArtistNorm.isNotBlank() && candSubNorm.contains(targetArtistNorm))
            score += if (artistMatched) 250 else -250

            // 5. Penalize music videos, live versions, covers, remixes, slowed/sped-up unless target title has that keyword
            for (kw in UNWANTED_KEYWORDS) {
                val targetWantsIt = targetTitleNorm.contains(kw)
                val candHasIt = candTitleNorm.contains(kw) || candSubNorm.contains(kw)
                if (candHasIt && !targetWantsIt) {
                    score -= 360
                }
            }

            ScoredCandidate(item, score)
        }.maxByOrNull { it.score }
    }

    private fun cleanQueryTitle(title: String): String {
        return title
            .replace(Regex("""\s*-\s*(?:Remaster(?:ed)?|Single Version|Album Version|Radio Edit).*$""", RegexOption.IGNORE_CASE), "")
            .trim()
            .ifBlank { title }
    }

    private fun normalize(input: String): String {
        return input.lowercase()
            .replace(Regex("""[^\p{L}\p{N}\s]"""), " ")
            .replace(Regex("""\s+"""), " ")
            .trim()
    }

    data class ScoredCandidate(
        val item: BrowseItem,
        val score: Int
    )
}
