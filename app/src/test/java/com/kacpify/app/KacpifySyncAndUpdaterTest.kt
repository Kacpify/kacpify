package com.kacpify.app

import com.kacpify.app.data.local.PerformanceMode
import com.kacpify.app.data.model.Track
import com.kacpify.app.data.spotify.SpotifyLikeSyncMerger
import com.kacpify.app.data.spotify.YtMusicToSpotifyMatcher
import com.kacpify.app.data.update.AppVersionComparator
import com.kacpify.app.ui.theme.DevicePerformanceClassifier
import com.kacpify.app.ui.theme.PerformanceTier
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class KacpifySyncAndUpdaterTest {

    // ======================== TWO-WAY SPOTIFY SYNC DIFF TESTS ========================

    @Test
    fun syncDiff_addsNewRemoteLikesAndRemovesRemoteUnlikes() {
        val local = listOf(
            SpotifyLikeSyncMerger.LocalLikedSnapshot("sp:trackA", "trackA"),
            SpotifyLikeSyncMerger.LocalLikedSnapshot("sp:trackB", "trackB"), // unliked on Spotify
            SpotifyLikeSyncMerger.LocalLikedSnapshot("ytLocalOnly1", null)   // pure local track
        )
        val remote = setOf("trackA", "trackC") // trackC newly liked on Spotify

        val plan = SpotifyLikeSyncMerger.computeDiff(
            remoteLikedSpotifyIds = remote,
            localLikedTracks = local,
            pendingActions = emptyList()
        )

        assertFalse(plan.remoteFetchFailed)
        assertEquals(setOf("trackC"), plan.spotifyIdsToLikeLocally)
        assertEquals(setOf("sp:trackB"), plan.trackIdsToUnlikeLocally)
        assertFalse(plan.trackIdsToUnlikeLocally.contains("ytLocalOnly1"))
    }

    @Test
    fun syncDiff_protectsUnflushedPendingLocalMutationsFromStaleRemoteSnapshot() {
        val local = listOf(
            SpotifyLikeSyncMerger.LocalLikedSnapshot("sp:justLiked", "justLiked"),
            SpotifyLikeSyncMerger.LocalLikedSnapshot("sp:stillThere", "stillThere")
        )
        // Remote snapshot doesn't have justLiked yet, and still has justUnliked
        val remote = setOf("stillThere", "justUnliked")
        val pending = listOf(
            SpotifyLikeSyncMerger.PendingLikeSnapshot("sp:justLiked", "justLiked", targetLiked = true),
            SpotifyLikeSyncMerger.PendingLikeSnapshot("sp:justUnliked", "justUnliked", targetLiked = false)
        )

        val plan = SpotifyLikeSyncMerger.computeDiff(
            remoteLikedSpotifyIds = remote,
            localLikedTracks = local,
            pendingActions = pending
        )

        assertTrue(plan.spotifyIdsToLikeLocally.isEmpty())
        assertTrue(plan.trackIdsToUnlikeLocally.isEmpty())
        assertEquals(2, plan.skippedDueToPending)
    }

    @Test
    fun syncDiff_handlesRemoteEmptyVsRemoteErrorSafely() {
        val local = listOf(
            SpotifyLikeSyncMerger.LocalLikedSnapshot("sp:lastSong", "lastSong")
        )

        // 1. Network error (null) -> MUST NOT wipe local likes
        val errPlan = SpotifyLikeSyncMerger.computeDiff(
            remoteLikedSpotifyIds = null,
            localLikedTracks = local,
            pendingActions = emptyList()
        )
        assertTrue(errPlan.remoteFetchFailed)
        assertTrue(errPlan.trackIdsToUnlikeLocally.isEmpty())

        // 2. Clean empty Spotify library (user unliked their very last song on Spotify) -> MUST remove
        val emptyPlan = SpotifyLikeSyncMerger.computeDiff(
            remoteLikedSpotifyIds = emptySet(),
            localLikedTracks = local,
            pendingActions = emptyList()
        )
        assertFalse(emptyPlan.remoteFetchFailed)
        assertEquals(setOf("sp:lastSong"), emptyPlan.trackIdsToUnlikeLocally)
    }

    // ======================== REVERSE YT -> SPOTIFY MATCHER TESTS ========================

    @Test
    fun reverseMatcher_picksExactStudioTrackAndRejectsSlowedKaraokeVariants() {
        val ytTrack = Track(
            id = "dX3k_QDnzHE",
            title = "Midnight City (Official Audio)",
            artist = "M83",
            durationMs = 243_000L,
            ytVideoId = "dX3k_QDnzHE"
        )
        val candidates = listOf(
            Track(
                id = "sp:slowed1",
                title = "Midnight City (Slowed + Reverb)",
                artist = "M83",
                durationMs = 285_000L,
                spotifyId = "slowed1"
            ),
            Track(
                id = "sp:karaoke2",
                title = "Midnight City - Karaoke Version",
                artist = "Karaoke Band",
                durationMs = 243_000L,
                spotifyId = "karaoke2"
            ),
            Track(
                id = "sp:realStudio",
                title = "Midnight City",
                artist = "M83",
                album = "Hurry Up, We're Dreaming",
                durationMs = 243_960L,
                spotifyId = "realStudio"
            )
        )

        val matched = YtMusicToSpotifyMatcher.pickBestSpotifyCandidate(ytTrack, candidates)
        assertNotNull(matched)
        assertEquals("realStudio", matched?.spotifyId)
    }

    @Test
    fun reverseMatcher_returnsNullForUnrelatedCandidates() {
        val ytTrack = Track(
            id = "abc12345678",
            title = "Unreleased Freestyle Demo",
            artist = "Unknown Bedroom Artist",
            durationMs = 150_000L
        )
        val candidates = listOf(
            Track(
                id = "sp:unrelated",
                title = "Bohemian Rhapsody",
                artist = "Queen",
                durationMs = 354_000L,
                spotifyId = "unrelated"
            )
        )
        assertNull(YtMusicToSpotifyMatcher.pickBestSpotifyCandidate(ytTrack, candidates))
    }

    // ======================== AUTO-UPDATER SEMVER TESTS ========================

    @Test
    fun versionComparator_handlesMultiDigitTagsAndDebugSuffixes() {
        assertTrue(AppVersionComparator.isNewer("v1.2.0", "1.1.0"))
        assertTrue(AppVersionComparator.isNewer("v1.10.0", "1.2.9"))
        assertTrue(AppVersionComparator.isNewer("1.1.1", "1.1.0-debug"))
        assertFalse(AppVersionComparator.isNewer("v1.1.0", "1.1.0"))
        assertFalse(AppVersionComparator.isNewer("v1.0.9", "1.1.0"))
        assertFalse(AppVersionComparator.isNewer("", "1.1.0"))
    }

    // ======================== BUDGET 2020 XIAOMI PERFORMANCE TIER TESTS ========================

    @Test
    fun performanceClassifier_detectsBudget2020XiaomiAsLiteAndFlagshipAsUltra() {
        // 2020 Redmi 9: 3GB RAM, Android 10 (API 29), 8 cores
        val redmi9 = DevicePerformanceClassifier.classify(
            mode = PerformanceMode.AUTO,
            isLowRamDevice = false,
            totalRamBytes = 3_000_000_000L,
            apiLevel = 29,
            cpuCores = 8
        )
        assertEquals(PerformanceTier.LITE, redmi9)

        // 2020 Redmi Note 9: 4GB RAM, Android 11 (API 30), 8 cores
        val note9 = DevicePerformanceClassifier.classify(
            mode = PerformanceMode.AUTO,
            isLowRamDevice = false,
            totalRamBytes = 4_000_000_000L,
            apiLevel = 30,
            cpuCores = 8
        )
        assertEquals(PerformanceTier.LITE, note9)

        // Modern flagship: 12GB RAM, Android 15 (API 35), 8 cores
        val flagship = DevicePerformanceClassifier.classify(
            mode = PerformanceMode.AUTO,
            isLowRamDevice = false,
            totalRamBytes = 12_000_000_000L,
            apiLevel = 35,
            cpuCores = 8
        )
        assertEquals(PerformanceTier.ULTRA, flagship)

        // Explicit user override to Ultra Fast forces LITE even on flagship
        val forcedFast = DevicePerformanceClassifier.classify(
            mode = PerformanceMode.ULTRA_FAST,
            isLowRamDevice = false,
            totalRamBytes = 12_000_000_000L,
            apiLevel = 35,
            cpuCores = 8
        )
        assertEquals(PerformanceTier.LITE, forcedFast)
    }

    // ======================== PATHFINDER PARTIAL ERRORS & LIVE SEARCH PARSER TESTS ========================

    @Test
    fun pathfinderParser_parsesLibraryTracksEvenWithPartialGraphQlErrors() {
        val rawWithPartialError = """
            {
              "data": {
                "me": {
                  "library": {
                    "tracks": {
                      "totalCount": 2,
                      "pagingInfo": { "offset": 0, "limit": 50 },
                      "items": [
                        {
                          "track": {
                            "_uri": "spotify:track:4PTG3Z6ehGkBFwjybzWkR8",
                            "data": {
                              "__typename": "Track",
                              "name": "Never Gonna Give You Up",
                              "artists": { "items": [{ "uri": "spotify:artist:0gxyHStUsqpMadRV0Di1Qt", "profile": { "name": "Rick Astley" } }] },
                              "albumOfTrack": { "uri": "spotify:album:5Z9iiGl2FcIfa3BMiv6OIw", "name": "Whenever You Need Somebody" },
                              "duration": { "totalMilliseconds": 213573 }
                            }
                          }
                        },
                        {
                          "track": {
                            "_uri": "spotify:track:0000000000000000000000",
                            "data": { "__typename": "RestrictedContent" }
                          }
                        }
                      ]
                    }
                  }
                }
              },
              "errors": [
                { "message": "Track unavailable in region", "path": ["me", "library", "tracks", "items", 1] }
              ]
            }
        """.trimIndent()

        val page = com.kacpify.app.data.spotify.SpotifyPathfinderParser.parseLibraryTracksPage(rawWithPartialError)
        assertNotNull(page)
        assertEquals(2, page?.totalCount)
        assertEquals(1, page?.tracks?.size)
        assertEquals("4PTG3Z6ehGkBFwjybzWkR8", page?.tracks?.first()?.spotifyId)
    }

    @Test
    fun pathfinderParser_parsesAssistedCurationSearchTracks() {
        val rawSearch = """
            {
              "data": {
                "searchV2": {
                  "tracksV2": {
                    "items": [
                      {
                        "item": {
                          "data": {
                            "__typename": "Track",
                            "uri": "spotify:track:6GyFP1nfCDB8lbD2bG0Hq9",
                            "name": "Midnight City",
                            "artists": { "items": [{ "uri": "spotify:artist:63MQldklfxkjYDoUE4Tppz", "profile": { "name": "M83" } }] },
                            "albumOfTrack": { "uri": "spotify:album:6R0ynY7RF20ofs9GJR5TXR", "name": "Hurry Up, We're Dreaming" },
                            "duration": { "totalMilliseconds": 243960 }
                          }
                        }
                      }
                    ]
                  }
                }
              }
            }
        """.trimIndent()

        val tracks = com.kacpify.app.data.spotify.SpotifyPathfinderParser.parseAnyPathfinderTracks(rawSearch)
        assertEquals(1, tracks.size)
        assertEquals("6GyFP1nfCDB8lbD2bG0Hq9", tracks.first().spotifyId)
        assertEquals("Midnight City", tracks.first().title)
        assertEquals("M83", tracks.first().artist)
    }

    @Test
    fun reverseMatcher_stripsYtTopicAndVevoArtistSuffixes() {
        val ytTrack = Track(
            id = "ytTopicId01",
            title = "FE!N (feat. Playboi Carti) [Official Audio]",
            artist = "Travis Scott - Topic",
            durationMs = 191_000L
        )
        val candidates = listOf(
            Track(
                id = "sp:42VsgItocQwOQC3XWZ8JNA",
                title = "FE!N (feat. Playboi Carti)",
                artist = "Travis Scott, Playboi Carti",
                durationMs = 191_700L,
                spotifyId = "42VsgItocQwOQC3XWZ8JNA"
            )
        )
        val matched = YtMusicToSpotifyMatcher.pickBestSpotifyCandidate(ytTrack, candidates)
        assertNotNull(matched)
        assertEquals("42VsgItocQwOQC3XWZ8JNA", matched?.spotifyId)
    }

    @Test
    fun pathfinderParser_extractsUrisAndDecoratedTracksCleanly() {
        val bareUris = """{"data":{"searchV2":{"tracksV2":{"items":[{"item":{"data":{"uri":"spotify:track:42VsgItocQwOQC3XWZ8JNA"}}}]}}}}"""
        val uris = com.kacpify.app.data.spotify.SpotifyPathfinderParser.parseSearchTrackUris(bareUris)
        assertEquals(listOf("spotify:track:42VsgItocQwOQC3XWZ8JNA"), uris)

        val decorated = """
            {
              "data": {
                "tracks": [
                  {
                    "__typename": "Track",
                    "uri": "spotify:track:42VsgItocQwOQC3XWZ8JNA",
                    "name": "FE!N",
                    "artists": { "items": [{ "uri": "spotify:artist:0Y5tJX1MQlPlqiwlOH1tJY", "profile": { "name": "Travis Scott" } }] },
                    "albumOfTrack": { "uri": "spotify:album:18NOKLkZETa4sWwLMIm0UZ", "name": "UTOPIA" },
                    "duration": { "totalMilliseconds": 191700 }
                  }
                ]
              }
            }
        """.trimIndent()
        val tracks = com.kacpify.app.data.spotify.SpotifyPathfinderParser.parseAnyPathfinderTracks(decorated)
        assertEquals(1, tracks.size)
        assertEquals("42VsgItocQwOQC3XWZ8JNA", tracks.first().spotifyId)
    }
}
