package com.kacpify.app.data.spotify

import com.kacpify.app.data.local.KacpifyDao
import com.kacpify.app.data.model.Track
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.abs

/**
 * Reverse matcher: resolves the canonical Spotify Track for any YouTube Music track
 * (from Search, Explore, or Radio) so liking/unliking ANY track in Kacpify
 * syncs accurately back to the user's real Spotify Liked Songs.
 */
class YtMusicToSpotifyMatcher(
    private val pathfinder: SpotifyPathfinderClient,
    private val spotifyApi: SpotifyApiClient,
    private val dao: KacpifyDao
) {
    companion object {
        private val UNWANTED_KEYWORDS = listOf(
            "karaoke",
            "tribute",
            "cover",
            "sped up",
            "slowed",
            "reverb",
            "nightcore",
            "8d",
            "instrumental",
            "lofi",
            "lo-fi",
            "live",
            "acoustic",
            "remix",
            "ringtone",
            "piano version"
        )

        private const val MIN_ACCEPT_SCORE = 320

        fun pickBestSpotifyCandidate(target: Track, candidates: List<Track>): Track? {
            if (candidates.isEmpty()) return null

            val targetTitleClean = cleanTitle(target.title)
            val targetTitleNorm = normalize(targetTitleClean)
            val cleanedArtist = cleanArtist(target.artist)
            val targetArtistNorm = normalize(cleanedArtist)
            val targetArtistTokens = cleanedArtist
                .split(",", "&", "feat.", "ft.", "x", "•")
                .map { normalize(it) }
                .filter { it.length >= 2 }

            var bestTrack: Track? = null
            var bestScore = Int.MIN_VALUE

            for (cand in candidates) {
                val candSpId = cand.spotifyId ?: cand.id.takeIf { it.startsWith("sp:") }?.removePrefix("sp:")
                if (candSpId.isNullOrBlank()) continue

                var score = 0
                val candTitleNorm = normalize(cleanTitle(cand.title))
                val candArtistNorm = normalize(cand.artist)

                // 1. Title similarity
                if (candTitleNorm == targetTitleNorm && targetTitleNorm.isNotBlank()) {
                    score += 420
                } else if (
                    targetTitleNorm.length >= 3 &&
                    (candTitleNorm.contains(targetTitleNorm) || targetTitleNorm.contains(candTitleNorm))
                ) {
                    score += 260
                } else {
                    val tWords = targetTitleNorm.split(" ").filter { it.length >= 2 }.toSet()
                    val cWords = candTitleNorm.split(" ").filter { it.length >= 2 }.toSet()
                    if (tWords.isNotEmpty()) {
                        val overlap = tWords.intersect(cWords).size.toFloat() / tWords.size.toFloat()
                        score += (overlap * 220f).toInt()
                        if (overlap < 0.45f) score -= 240
                    }
                }

                // 2. Artist similarity
                val artistMatched = (targetArtistNorm.isNotBlank() && (
                    candArtistNorm == targetArtistNorm ||
                        candArtistNorm.contains(targetArtistNorm) ||
                        targetArtistNorm.contains(candArtistNorm)
                    )) || targetArtistTokens.any { tok ->
                    candArtistNorm.contains(tok)
                }
                score += if (artistMatched) 300 else -320

                // 3. Duration accuracy
                if (target.durationMs > 0L && cand.durationMs > 0L) {
                    val deltaSec = abs(target.durationMs - cand.durationMs) / 1000L
                    score += when {
                        deltaSec <= 3L -> 220
                        deltaSec <= 8L -> 130
                        deltaSec <= 16L -> 30
                        deltaSec <= 28L -> -140
                        else -> -420
                    }
                }

                // 4. Reject unwanted variants (karaoke, slowed, nightcore, live, covers) unless target asked for them
                val targetRawLower = "${target.title} ${target.artist}".lowercase()
                val candRawLower = "${cand.title} ${cand.artist} ${cand.album.orEmpty()}".lowercase()
                for (kw in UNWANTED_KEYWORDS) {
                    if (candRawLower.contains(kw) && !targetRawLower.contains(kw)) {
                        score -= 420
                    }
                }

                if (score > bestScore) {
                    bestScore = score
                    bestTrack = cand.copy(spotifyId = candSpId)
                }
            }

            return if (bestScore >= MIN_ACCEPT_SCORE) bestTrack else null
        }

        private fun cleanTitle(title: String): String {
            return title
                .replace(Regex("""\s*[\(\[]\s*(?:Official\s+)?(?:Audio|Video|Music Video|Lyric Video|Lyrics|Explicit|Clean|HD|4K)\s*[\)\]]""", RegexOption.IGNORE_CASE), "")
                .replace(Regex("""\s*[\(\[]\s*(?:feat\.?|ft\.?|with)\s+[^\)\]]+[\)\]]""", RegexOption.IGNORE_CASE), "")
                .replace(Regex("""\s*-\s*(?:Remaster(?:ed)?(?:\s+\d{4})?|Single Version|Album Version|Radio Edit).*$""", RegexOption.IGNORE_CASE), "")
                .trim()
                .ifBlank { title }
        }

        private fun cleanArtist(artist: String): String {
            return artist
                .replace(Regex("""\s*-\s*Topic\b""", RegexOption.IGNORE_CASE), "")
                .replace(Regex("""VEVO\b""", RegexOption.IGNORE_CASE), "")
                .replace(Regex("""\s+Official\b""", RegexOption.IGNORE_CASE), "")
                .trim()
                .ifBlank { artist }
        }

        private fun normalize(input: String): String {
            return input.lowercase()
                .replace(Regex("""[^\p{L}\p{N}\s]"""), " ")
                .replace(Regex("""\s+"""), " ")
                .trim()
        }
    }

    suspend fun resolveSpotifyTrack(track: Track): Track? = withContext(Dispatchers.IO) {
        val existingSpId = track.spotifyId ?: track.id.takeIf { it.startsWith("sp:") }?.removePrefix("sp:")
        if (!existingSpId.isNullOrBlank()) {
            return@withContext track.copy(
                id = "${SpotifyApiClient.SPOTIFY_TRACK_PREFIX}$existingSpId",
                spotifyId = existingSpId
            )
        }

        // 1. Check Room cache first (zero network!)
        dao.getTrackById(track.id)?.spotifyId?.takeIf { it.isNotBlank() }?.let { cachedSpId ->
            val spRow = dao.getTrackById("${SpotifyApiClient.SPOTIFY_TRACK_PREFIX}$cachedSpId")
            return@withContext spRow?.toTrack() ?: track.copy(
                id = "${SpotifyApiClient.SPOTIFY_TRACK_PREFIX}$cachedSpId",
                spotifyId = cachedSpId
            )
        }
        dao.findSpotifyTrackByTitleArtist(track.title, track.artist)?.let { match ->
            val spId = match.spotifyId
            if (!spId.isNullOrBlank()) return@withContext match.toTrack()
        }

        // 2. Search Spotify via live Pathfinder `searchTracks` (zero v1 rate limit) then Web API fallback
        val cleanedTitle = cleanTitle(track.title)
        val primaryArtist = cleanArtist(track.artist).split(",", "&", "feat.", "ft.", "•").firstOrNull()?.trim().orEmpty()
        val queries = listOfNotNull(
            "$cleanedTitle $primaryArtist".trim().takeIf { it.isNotBlank() },
            cleanedTitle.takeIf { it.isNotBlank() && it != "$cleanedTitle $primaryArtist".trim() }
        ).distinct()

        for (query in queries) {
            val pathfinderCandidates = pathfinder.searchTracks(query, limit = 10)
            pickBestSpotifyCandidate(track, pathfinderCandidates)?.let { return@withContext it }

            val v1Candidates = spotifyApi.searchTracks(query, limit = 6)
            pickBestSpotifyCandidate(track, v1Candidates)?.let { return@withContext it }
        }
        null
    }
}
