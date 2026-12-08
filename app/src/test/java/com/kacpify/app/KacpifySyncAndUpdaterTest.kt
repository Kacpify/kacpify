package com.kacpify.app

import com.google.gson.JsonParser
import com.kacpify.app.data.live.LiveFullMusicProfileSnapshot
import com.kacpify.app.data.live.LiveLikedSongSnapshot
import com.kacpify.app.data.live.LivePlaylistTrackSnapshot
import com.kacpify.app.data.live.LivePlaylistWithTracksSnapshot
import com.kacpify.app.data.live.LivePresencePayloadBuilder
import com.kacpify.app.data.live.LiveReplayedTrackSnapshot
import com.kacpify.app.data.live.LiveTopArtistSnapshot
import com.kacpify.app.data.live.RecentPlayedSnapshot
import com.kacpify.app.data.local.AppAccentColor
import com.kacpify.app.data.local.SavedCollectionEntity
import com.kacpify.app.data.local.AppFontStyle
import com.kacpify.app.data.local.AppThemeMode
import com.kacpify.app.data.local.EqPreset
import com.kacpify.app.data.local.KacpifySettings
import com.kacpify.app.data.local.KacpifySettingsCodec
import com.kacpify.app.data.local.NowPlayingLayout
import com.kacpify.app.data.local.PerformanceMode
import com.kacpify.app.data.local.SeekbarStyle
import com.kacpify.app.data.local.TrackSwipeAction
import com.kacpify.app.data.model.Track
import com.kacpify.app.data.spotify.RealSpotifyWrappedBundle
import com.kacpify.app.data.spotify.SpclientPlaylistPayloads
import com.kacpify.app.data.spotify.SpotifyLikeSyncMerger
import com.kacpify.app.data.spotify.SpotifyPathfinderParser
import com.kacpify.app.data.spotify.SpotifySession
import com.kacpify.app.data.spotify.SpotifyTimeRange
import com.kacpify.app.data.spotify.SpotifyTopArtist
import com.kacpify.app.data.spotify.YtMusicToSpotifyMatcher
import com.kacpify.app.data.update.AppVersionComparator
import com.kacpify.app.ui.screens.buildWrappedStats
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

    // ======================== TWO-WAY COLLECTIONS (PLAYLISTS/ALBUMS/FOLLOWS) DIFF TESTS ========================

    @Test
    fun collectionRemovalDiff_removesUnfollowedSpotifyItemsAndKeepsLocalYtmCollections() {
        val localSaved = listOf(
            "sp_pl:plKept",
            "sp_pl:plDeletedOnSpotify",
            "sp_alb:albUnsavedOnSpotify",
            "sp_art:artUnfollowedOnSpotify",
            "sp_art:artStillFollowed",
            "VLytLocalPlaylist123",
            "UCytArtist456"
        )
        val remoteSpotify = setOf("sp_pl:plKept", "sp_art:artStillFollowed")

        val plan = SpotifyLikeSyncMerger.computeCollectionRemovalDiff(
            remoteSpotifyCollectionIds = remoteSpotify,
            localSavedCollectionIds = localSaved
        )
        assertFalse(plan.remoteFetchFailed)
        assertEquals(
            setOf("sp_pl:plDeletedOnSpotify", "sp_alb:albUnsavedOnSpotify", "sp_art:artUnfollowedOnSpotify"),
            plan.idsToRemoveLocally
        )

        // Network failure (null) must never wipe saved collections
        val failedPlan = SpotifyLikeSyncMerger.computeCollectionRemovalDiff(
            remoteSpotifyCollectionIds = null,
            localSavedCollectionIds = localSaved
        )
        assertTrue(failedPlan.remoteFetchFailed)
        assertTrue(failedPlan.idsToRemoveLocally.isEmpty())
    }

    // ======================== REAL SPOTIFY WRAPPED & ENTITY SEARCH PARSER TESTS ========================

    @Test
    fun pathfinderParser_parsesUserTopContentForRealSpotifyWrapped() {
        val rawTopContent = """
            {
              "data": {
                "me": {
                  "profile": {
                    "topTracks": {
                      "totalCount": 50,
                      "items": [
                        {
                          "data": {
                            "__typename": "Track",
                            "uri": "spotify:track:0VjIjW4GlUZAMYd2vXMi3b",
                            "name": "Blinding Lights",
                            "artists": { "items": [{ "uri": "spotify:artist:1Xyo4u8uXC1ZmMpatF05PJ", "profile": { "name": "The Weeknd" } }] },
                            "albumOfTrack": { "uri": "spotify:album:4yP0hdKOZPNshxUOjY0cZj", "name": "After Hours" },
                            "duration": { "totalMilliseconds": 200040 }
                          }
                        }
                      ]
                    },
                    "topArtists": {
                      "totalCount": 20,
                      "items": [
                        {
                          "data": {
                            "__typename": "Artist",
                            "uri": "spotify:artist:1Xyo4u8uXC1ZmMpatF05PJ",
                            "profile": { "name": "The Weeknd" },
                            "visuals": {
                              "avatarImage": {
                                "sources": [
                                  { "url": "https://i.scdn.co/image/weeknd-640", "width": 640, "height": 640 }
                                ]
                              }
                            }
                          }
                        }
                      ]
                    }
                  }
                }
              }
            }
        """.trimIndent()

        val result = SpotifyPathfinderParser.parseUserTopContent(rawTopContent)
        assertNotNull(result)
        assertEquals(1, result?.topTracks?.size)
        assertEquals("Blinding Lights", result?.topTracks?.first()?.title)
        assertEquals(1, result?.topArtists?.size)
        assertEquals("The Weeknd", result?.topArtists?.first()?.name)
        assertEquals("https://i.scdn.co/image/weeknd-640", result?.topArtists?.first()?.avatarUrl)
        assertEquals("sp_art:1Xyo4u8uXC1ZmMpatF05PJ", result?.topArtists?.first()?.id)
    }

    @Test
    fun pathfinderParser_resolvesArtistAndAlbumIdsFromLiveSearch() {
        val rawArtists = """
            {
              "data": {
                "searchV2": {
                  "artists": {
                    "items": [
                      { "data": { "__typename": "Artist", "uri": "spotify:artist:0Y5tJX1MQlPlqiwlOH1tJY", "profile": { "name": "Travis Scott" } } }
                    ]
                  }
                }
              }
            }
        """.trimIndent()
        val artistId = SpotifyPathfinderParser.parseFirstSearchEntityId(rawArtists, "Travis Scott", "artist")
        assertEquals("0Y5tJX1MQlPlqiwlOH1tJY", artistId)

        val rawAlbums = """
            {
              "data": {
                "searchV2": {
                  "albumsV2": {
                    "items": [
                      { "data": { "__typename": "Album", "uri": "spotify:album:18NOKLkZETa4sWwLMIm0UZ", "name": "UTOPIA" } }
                    ]
                  }
                }
              }
            }
        """.trimIndent()
        val albumId = SpotifyPathfinderParser.parseFirstSearchEntityId(rawAlbums, "UTOPIA", "album")
        assertEquals("18NOKLkZETa4sWwLMIm0UZ", albumId)
    }

    @Test
    fun wrappedStats_prioritizesRealSpotifyTopContentOverLocalFallback() {
        val session = SpotifySession(displayName = "Kacper", accessToken = "tok")
        val realBundle = RealSpotifyWrappedBundle(
            timeRange = SpotifyTimeRange.SHORT_TERM,
            topTracks = listOf(
                Track(id = "sp:real1", title = "Real Spotify Hit", artist = "Real Artist", spotifyId = "real1")
            ),
            topArtists = listOf(
                SpotifyTopArtist(
                    id = "sp_art:a1",
                    spotifyId = "a1",
                    name = "Real Artist",
                    avatarUrl = "https://i.scdn.co/image/real-avatar",
                    genres = listOf("synthwave", "electronic")
                )
            ),
            topGenres = listOf("Synthwave", "Electronic"),
            isFromRealSpotify = true
        )
        val localTrack = Track(id = "ytLocal", title = "Local Song", artist = "Local Artist")

        val stats = buildWrappedStats(
            session = session,
            mostPlayed = listOf(localTrack),
            likedTracks = emptyList(),
            recentlyPlayed = emptyList(),
            totalPlayCount = 12,
            totalListeningMs = 900_000L,
            realSpotify = realBundle
        )

        assertTrue(stats.isFromRealSpotify)
        assertEquals("4 Weeks", stats.timeRangeLabel)
        assertEquals("Real Spotify Hit", stats.topTracks.first().title)
        assertEquals("Real Artist", stats.topArtists.first().name)
        assertEquals("https://i.scdn.co/image/real-avatar", stats.topArtists.first().avatarUrl)
        assertEquals("Synthwave", stats.topGenre)
        assertEquals(15, stats.totalMinutes)
    }

    // ======================== KACPIFY 2.0 SPCLIENT PAYLOAD SCHEMA TESTS ========================

    @Test
    fun spclientPayloads_createPlaylistMatchesExactProtobufJsonWithoutTopLevelInfo() {
        val raw = SpclientPlaylistPayloads.createPlaylistBody("Night Drive", "Late synthwave")
        val json = JsonParser.parseString(raw).asJsonObject

        assertTrue(json.has("ops"))
        assertFalse("POST /playlist/v2/playlist must not include top-level info", json.has("info"))
        assertFalse(json.has("deltas"))

        val op = json.getAsJsonArray("ops").first().asJsonObject
        assertEquals("UPDATE_LIST_ATTRIBUTES", op.get("kind").asString)
        val newAttrs = op.getAsJsonObject("updateListAttributes").getAsJsonObject("newAttributes")
        assertFalse("Empty noValue array must be omitted", newAttrs.has("noValue"))
        assertFalse("Empty formatAttributes array must be omitted", newAttrs.has("formatAttributes"))
        val values = newAttrs.getAsJsonObject("values")
        assertEquals("Night Drive", values.get("name").asString)
        assertEquals("Late synthwave", values.get("description").asString)
    }

    @Test
    fun spclientPayloads_rootlistAndUpdateAttributesWrapDeltasProperly() {
        val addRaw = SpclientPlaylistPayloads.rootlistAddBody("spotify:playlist:abc123", timestampMs = 1700000000000L)
        val addJson = JsonParser.parseString(addRaw).asJsonObject
        val addDelta = addJson.getAsJsonArray("deltas").first().asJsonObject
        assertEquals("WEBPLAYER", addDelta.getAsJsonObject("info").getAsJsonObject("source").get("client").asString)
        val addOp = addDelta.getAsJsonArray("ops").first().asJsonObject
        assertEquals("ADD", addOp.get("kind").asString)
        assertTrue(addOp.getAsJsonObject("add").get("addFirst").asBoolean)

        val remRaw = SpclientPlaylistPayloads.rootlistRemoveBody("spotify:playlist:abc123")
        val remOp = JsonParser.parseString(remRaw).asJsonObject
            .getAsJsonArray("deltas").first().asJsonObject
            .getAsJsonArray("ops").first().asJsonObject
        assertEquals("REM", remOp.get("kind").asString)
        assertTrue(remOp.getAsJsonObject("rem").get("itemsAsKey").asBoolean)

        val clearDescRaw = SpclientPlaylistPayloads.updateListAttributesBody("Renamed", description = "")
        val clearAttrs = JsonParser.parseString(clearDescRaw).asJsonObject
            .getAsJsonArray("deltas").first().asJsonObject
            .getAsJsonArray("ops").first().asJsonObject
            .getAsJsonObject("updateListAttributes").getAsJsonObject("newAttributes")
        assertEquals("LIST_DESCRIPTION", clearAttrs.getAsJsonArray("noValue").first().asString)
    }

    // ======================== KACPIFY 2.0 PATHFINDER UID & USERNAME TESTS ========================

    @Test
    fun pathfinderParser_extractsOwnerUsernameAndPerTrackUidsInPlaylistV2() {
        val rawPlaylist = """
            {
              "data": {
                "playlistV2": {
                  "__typename": "Playlist",
                  "name": "Kacpify Mix",
                  "description": "<b>Pure</b> native",
                  "ownerV2": {
                    "data": {
                      "name": "Kacper",
                      "uri": "spotify:user:31kacpifyuser99"
                    }
                  },
                  "content": {
                    "totalCount": 1,
                    "items": [
                      {
                        "uid": "a1b2c3d4e5f60718",
                        "itemV2": {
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

        val detail = SpotifyPathfinderParser.parsePlaylistV2(rawPlaylist, "sp_pl:testPl1")
        assertNotNull(detail)
        assertEquals("31kacpifyuser99", detail?.ownerUsername)
        assertEquals("Pure native", detail?.description)
        assertEquals(1, detail?.tracks?.size)
        assertEquals("a1b2c3d4e5f60718", detail?.trackUids?.get("sp:6GyFP1nfCDB8lbD2bG0Hq9"))

        val rawProfile = """
            {
              "data": {
                "me": {
                  "profile": {
                    "name": "Kacper Display",
                    "uri": "spotify:user:31kacpifyuser99"
                  }
                }
              }
            }
        """.trimIndent()
        val profile = SpotifyPathfinderParser.parseProfileAttributes(rawProfile)
        assertNotNull(profile)
        assertEquals("31kacpifyuser99", profile?.id)
        assertEquals("Kacper Display", profile?.displayName)
    }

    // ======================== KACPIFY 2.0 SETTINGS CODEC & UPDATER FLAVOR TESTS ========================

    @Test
    fun settingsCodec_roundTripsAndClampsOutOfRangeValuesSafely() {
        val original = KacpifySettings(
            themeMode = AppThemeMode.AMOLED_BLACK,
            accentColor = AppAccentColor.CRIMSON_ROSE,
            customAccentHex = "#FF4D8D",
            nowPlayingLayout = NowPlayingLayout.VINYL_SPIN,
            seekbarStyle = SeekbarStyle.SEGMENTED,
            appFontStyle = AppFontStyle.MONO,
            eqEnabled = true,
            eqPreset = EqPreset.BASS_BOOST,
            eqBandLevelsMb = listOf(600, 400, 0, 100, 200),
            bassBoostStrength = 750,
            crossfadeSeconds = 6,
            playbackSpeed = 1.25f,
            playbackPitch = 0.9f,
            swipeRightAction = TrackSwipeAction.ADD_TO_QUEUE,
            lyricsOffsetMs = -300L
        )
        val encoded = KacpifySettingsCodec.encode(original)
        val restored = KacpifySettingsCodec.decodeOrNull(encoded)
        assertNotNull(restored)
        assertEquals(original.themeMode, restored?.themeMode)
        assertEquals(original.customAccentHex, restored?.customAccentHex)
        assertEquals(original.nowPlayingLayout, restored?.nowPlayingLayout)
        assertEquals(original.seekbarStyle, restored?.seekbarStyle)
        assertEquals(original.eqBandLevelsMb, restored?.eqBandLevelsMb)
        assertEquals(original.crossfadeSeconds, restored?.crossfadeSeconds)
        assertEquals(original.swipeRightAction, restored?.swipeRightAction)
        assertEquals(original.lyricsOffsetMs, restored?.lyricsOffsetMs)
        assertEquals(0xFFFF4D8DL, restored?.resolvedAccentHex)

        val clamped = KacpifySettings(
            playbackSpeed = 9.0f,
            playbackPitch = 0.1f,
            crossfadeSeconds = 99,
            bassBoostStrength = 5000,
            lyricsOffsetMs = 99_000L,
            glassOpacity = 4.0f,
            eqBandLevelsMb = listOf(9999)
        ).sanitized()
        assertEquals(2.0f, clamped.playbackSpeed, 0.001f)
        assertEquals(0.5f, clamped.playbackPitch, 0.001f)
        assertEquals(12, clamped.crossfadeSeconds)
        assertEquals(1000, clamped.bassBoostStrength)
        assertEquals(2000L, clamped.lyricsOffsetMs)
        assertEquals(1.0f, clamped.glassOpacity, 0.001f)
        assertEquals(5, clamped.eqBandLevelsMb.size)
        assertNull(KacpifySettings.parseCustomHexOrNull("not-a-hex"))
        assertNull(KacpifySettingsCodec.decodeOrNull("{broken"))
    }

    @Test
    fun updater_comparesV2SemverAndSelectsMatchingFlavorAsset() {
        assertTrue(AppVersionComparator.isNewer("v2.0.0", "1.1.5"))
        assertTrue(AppVersionComparator.isNewer("v2.0.1", "2.0.0"))
        assertFalse(AppVersionComparator.isNewer("v2.0.0", "2.0.0"))

        val assets = listOf(
            "checksums.txt" to "https://example.com/checksums.txt",
            "Kacpify-debug.apk" to "https://example.com/Kacpify-debug.apk",
            "Kacpify-release.apk" to "https://example.com/Kacpify-release.apk"
        )
        assertEquals(
            "Kacpify-release.apk",
            AppVersionComparator.selectBestApkAsset(assets, isDebugBuild = false)?.first
        )
        assertEquals(
            "Kacpify-debug.apk",
            AppVersionComparator.selectBestApkAsset(assets, isDebugBuild = true)?.first
        )
    }

    // ======================== KACPIFY 2.0.1 LIVE LISTENING PRESENCE TESTS ========================

    @Test
    fun livePresencePayloadBuilder_sanitizesFirebaseKeysAndBuildsValidPresenceJson() {
        val cleanKey = LivePresencePayloadBuilder.sanitizeListenerKey("user.name#1/test\$2[a]", "Fallback")
        assertFalse(cleanKey.contains('.'))
        assertFalse(cleanKey.contains('#'))
        assertFalse(cleanKey.contains('$'))
        assertFalse(cleanKey.contains('['))
        assertFalse(cleanKey.contains(']'))
        assertFalse(cleanKey.contains('/'))
        assertEquals("user_name_1_test_2_a", cleanKey)

        val track = Track(
            id = "sp:6GyFP1nfCDB8lbD2bG0Hq9",
            title = "Midnight City",
            artist = "M83",
            album = "Hurry Up, We're Dreaming",
            thumbnailUrl = "https://i.scdn.co/image/m83",
            durationMs = 243_960L,
            spotifyId = "6GyFP1nfCDB8lbD2bG0Hq9"
        )
        val recents1 = LivePresencePayloadBuilder.appendRecentTrack(emptyList(), track, nowMs = 1_700_000_000_000L)
        val recents2 = LivePresencePayloadBuilder.appendRecentTrack(recents1, track, nowMs = 1_700_000_010_000L)
        assertEquals(1, recents2.size)

        val heartbeatRaw = LivePresencePayloadBuilder.buildHeartbeatPatchJson(
            uid = cleanKey,
            displayName = "Kacper",
            avatarUrl = "https://i.scdn.co/image/avatar",
            isPlaying = true,
            track = track,
            positionMs = 42_000L,
            durationMs = 243_960L,
            contextTitle = "Liked Songs",
            recentTracks = recents2,
            appVersion = "2.0.3",
            deviceLabel = "Xiaomi Redmi Note 9",
            updatedAtMs = 1_700_000_010_000L
        )
        val hbJson = JsonParser.parseString(heartbeatRaw).asJsonObject
        assertEquals("Kacper", hbJson.get("displayName").asString)
        assertTrue(hbJson.get("isPlaying").asBoolean)
        assertEquals("playing", hbJson.get("status").asString)
        assertFalse("Lightweight heartbeat PATCH must not overwrite profile node", hbJson.has("profile"))

        val fullProfile = LiveFullMusicProfileSnapshot(
            totalListeningMs = 5_400_000L, // 90 min
            totalPlayCount = 42,
            uniqueTracksPlayed = 18,
            likedSongsCount = 128,
            playlistsCount = 1,
            followedArtistsCount = 1,
            savedAlbumsCount = 0,
            topGenres = listOf("Synthwave", "Electronic"),
            mostReplayed = listOf(
                LiveReplayedTrackSnapshot(
                    trackId = track.id,
                    spotifyId = track.spotifyId.orEmpty(),
                    title = track.title,
                    artist = track.artist,
                    playCount = 19,
                    minutesSpent = 77L
                )
            ),
            topArtists = listOf(
                LiveTopArtistSnapshot(
                    id = "sp_art:art99",
                    spotifyId = "art99",
                    name = "M83",
                    avatarUrl = "https://i.scdn.co/image/m83art",
                    playCount = 24,
                    minutesSpent = 96L,
                    genres = listOf("Synthwave"),
                    source = "spotify+kacpify"
                )
            ),
            spotifyTopTracks = listOf(track),
            playlists = listOf(
                LivePlaylistWithTracksSnapshot(
                    id = "sp_pl:pl123",
                    spotifyId = "pl123",
                    title = "Night Drive",
                    subtitle = "Playlist • Kacper",
                    thumbnailUrl = "https://i.scdn.co/image/pl123",
                    totalTrackCount = 1,
                    tracks = listOf(
                        LivePlaylistTrackSnapshot(
                            id = track.id,
                            spotifyId = track.spotifyId.orEmpty(),
                            title = track.title,
                            artist = track.artist,
                            durationMs = track.durationMs
                        )
                    )
                )
            ),
            likedSongs = listOf(
                LiveLikedSongSnapshot(
                    id = track.id,
                    spotifyId = track.spotifyId.orEmpty(),
                    title = track.title,
                    artist = track.artist,
                    durationMs = track.durationMs
                )
            ),
            followedArtists = listOf(
                SavedCollectionEntity(
                    id = "sp_art:art99",
                    title = "M83",
                    subtitle = "Artist",
                    thumbnailUrl = "https://i.scdn.co/image/m83art",
                    type = "ARTIST"
                )
            ),
            recentHistory = recents2
        )

        val profileRaw = LivePresencePayloadBuilder.buildFullProfilePatchJson(
            uid = cleanKey,
            displayName = "Kacper",
            avatarUrl = "https://i.scdn.co/image/avatar",
            appVersion = "2.0.3",
            deviceLabel = "Xiaomi Redmi Note 9",
            updatedAtMs = 1_700_000_020_000L,
            profile = fullProfile
        )
        val pJson = JsonParser.parseString(profileRaw).asJsonObject
        val profileNode = pJson.getAsJsonObject("profile")
        assertEquals(90L, profileNode.getAsJsonObject("stats").get("totalListeningMinutes").asLong)
        assertEquals("Midnight City", profileNode.getAsJsonObject("stats").get("mostReplayedTitle").asString)
        assertEquals(19, profileNode.getAsJsonArray("mostReplayed").first().asJsonObject.get("playCount").asInt)
        assertEquals("M83", profileNode.getAsJsonArray("topArtists").first().asJsonObject.get("name").asString)
        val plObj = profileNode.getAsJsonArray("playlists").first().asJsonObject
        assertEquals("Night Drive", plObj.get("title").asString)
        assertEquals(1, plObj.getAsJsonArray("tracks").size())
        assertEquals("Midnight City", plObj.getAsJsonArray("tracks").first().asJsonObject.get("title").asString)
        assertEquals(1, profileNode.getAsJsonArray("likedSongs").size())
    }
}
