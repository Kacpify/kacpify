package com.kacpify.app

import com.google.gson.JsonParser
import com.kacpify.app.data.model.BrowseItem
import com.kacpify.app.data.model.BrowseItemType
import com.kacpify.app.data.model.LrcParser
import com.kacpify.app.data.model.SearchFilter
import com.kacpify.app.data.model.Track
import com.kacpify.app.data.model.formatDurationMs
import com.kacpify.app.data.model.formatRemainingMs
import com.kacpify.app.data.model.parseDurationTextToMs
import com.kacpify.app.data.model.upgradeThumbnailUrl
import com.kacpify.app.data.ytmusic.InnerTubeClient
import com.kacpify.app.data.ytmusic.InnerTubeParser
import com.kacpify.app.data.ytmusic.SpotifyToYtMusicMatcher
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class KacpifyCoreTest {

    @Test
    fun lrcParser_parsesSyncedTimestampsCorrectly() {
        val raw = """
            [00:26.32] I didn't want to be the one to forget
            [00:30.77] I thought of everything I'd never regret
            [01:05.125] Third line with milliseconds
        """.trimIndent()

        val parsed = LrcParser.parse(raw)
        assertEquals(3, parsed.size)
        assertEquals(26_320L, parsed[0].timeMs)
        assertEquals("I didn't want to be the one to forget", parsed[0].text)
        assertEquals(30_770L, parsed[1].timeMs)
        assertEquals(65_125L, parsed[2].timeMs)
    }

    @Test
    fun durationFormattingAndParsing_roundTrips() {
        assertEquals(338_000L, parseDurationTextToMs("5:38"))
        assertEquals(3_665_000L, parseDurationTextToMs("1:01:05"))
        assertEquals("5:38", formatDurationMs(338_000L))
        assertEquals("1:01:05", formatDurationMs(3_665_000L))
        assertEquals("-2:00", formatRemainingMs(60_000L, 180_000L))
    }

    @Test
    fun thumbnailUrlUpgrade_preservesHqDefaultAndSpotifyCdn() {
        // Must NEVER corrupt hqdefault.jpg into hqhqdefault.jpg!
        assertEquals(
            "https://i.ytimg.com/vi/abc12345678/hqdefault.jpg",
            upgradeThumbnailUrl("https://i.ytimg.com/vi/abc12345678/hqdefault.jpg", 544)
        )
        assertEquals(
            "https://i.ytimg.com/vi/abc12345678/sddefault.jpg",
            upgradeThumbnailUrl("https://i.ytimg.com/vi/abc12345678/sddefault.jpg", 544)
        )
        assertEquals(
            "https://i.ytimg.com/vi/abc12345678/hqdefault.jpg",
            upgradeThumbnailUrl("https://i.ytimg.com/vi/abc12345678/default.jpg", 544)
        )
        assertEquals(
            "https://i.scdn.co/image/ab67616d0000b2738863bc11d2aa12b54f5aeb36",
            upgradeThumbnailUrl("https://i.scdn.co/image/ab67616d0000b2738863bc11d2aa12b54f5aeb36", 544)
        )
        assertEquals(
            "https://yt3.googleusercontent.com/abc123=w544-h544-l90-rj",
            upgradeThumbnailUrl("https://yt3.googleusercontent.com/abc123=w120-h120-l90-rj", 544)
        )
    }

    @Test
    fun studioMatcher_prefersAtvStudioAudioOverMusicVideo() {
        val target = Track(
            id = "sp:0VjIjW4GlUZAMYd2vXMi3b",
            title = "Blinding Lights",
            artist = "The Weeknd",
            durationMs = 200_040L,
            spotifyId = "0VjIjW4GlUZAMYd2vXMi3b"
        )
        val musicVideo = BrowseItem(
            id = "4NRXx6U8ABQ",
            title = "Blinding Lights (Official Video)",
            subtitle = "The Weeknd • 4:23",
            thumbnailUrl = "",
            type = BrowseItemType.VIDEO,
            videoId = "4NRXx6U8ABQ",
            durationMs = 263_000L,
            musicVideoType = "MUSIC_VIDEO_TYPE_OMV"
        )
        val slowedEdit = BrowseItem(
            id = "slowed12345",
            title = "Blinding Lights (Slowed + Reverb)",
            subtitle = "Fan Channel • 3:55",
            thumbnailUrl = "",
            type = BrowseItemType.SONG,
            videoId = "slowed12345",
            durationMs = 235_000L,
            musicVideoType = "MUSIC_VIDEO_TYPE_UGC"
        )
        val officialAtv = BrowseItem(
            id = "J7p4bzqLvCw",
            title = "Blinding Lights",
            subtitle = "The Weeknd • After Hours • 3:21",
            thumbnailUrl = "",
            type = BrowseItemType.SONG,
            videoId = "J7p4bzqLvCw",
            durationMs = 201_000L,
            musicVideoType = "MUSIC_VIDEO_TYPE_ATV"
        )

        // Test scoring directly without hitting DB/network
        val stubDao = java.lang.reflect.Proxy.newProxyInstance(
            com.kacpify.app.data.local.KacpifyDao::class.java.classLoader,
            arrayOf(com.kacpify.app.data.local.KacpifyDao::class.java)
        ) { _, _, _ -> null } as com.kacpify.app.data.local.KacpifyDao

        val matcher = SpotifyToYtMusicMatcher(InnerTubeClient(OkHttpClient()), stubDao)
        val best = matcher.pickBestStudioCandidate(target, listOf(musicVideo, slowedEdit, officialAtv), strictStudioOnly = true)
        assertEquals("J7p4bzqLvCw", best?.item?.videoId)
    }

    @Test
    fun innerTubeParser_parsesSearchSongShelfAndMusicVideoType() {
        val sample = """
            {
              "contents": {
                "tabbedSearchResultsRenderer": {
                  "tabs": [{
                    "tabRenderer": {
                      "content": {
                        "sectionListRenderer": {
                          "contents": [{
                            "musicShelfRenderer": {
                              "title": { "runs": [{ "text": "Songs" }] },
                              "contents": [{
                                "musicResponsiveListItemRenderer": {
                                  "playlistItemData": { "videoId": "khnokW3Mw24" },
                                  "thumbnail": {
                                    "musicThumbnailRenderer": {
                                      "thumbnail": {
                                        "thumbnails": [{ "url": "https://lh3.googleusercontent.com/test=w120-h120-l90-rj", "width": 120 }]
                                      }
                                    }
                                  },
                                  "flexColumns": [
                                    {
                                      "musicResponsiveListItemFlexColumnRenderer": {
                                        "text": {
                                          "runs": [{
                                            "text": "Instant Crush",
                                            "navigationEndpoint": {
                                              "watchEndpoint": {
                                                "videoId": "khnokW3Mw24",
                                                "watchEndpointMusicSupportedConfigs": {
                                                  "watchEndpointMusicConfig": {
                                                    "musicVideoType": "MUSIC_VIDEO_TYPE_ATV"
                                                  }
                                                }
                                              }
                                            }
                                          }]
                                        }
                                      }
                                    },
                                    {
                                      "musicResponsiveListItemFlexColumnRenderer": {
                                        "text": { "runs": [{ "text": "Daft Punk" }, { "text": " • " }, { "text": "5:38" }] }
                                      }
                                    }
                                  ]
                                }
                              }]
                            }
                          }]
                        }
                      }
                    }
                  }]
                }
              }
            }
        """.trimIndent()

        val json = JsonParser.parseString(sample).asJsonObject
        val results = InnerTubeParser.parseSearchResults(json, "instant crush", SearchFilter.SONGS)
        assertEquals(1, results.sections.size)
        val item = results.sections[0].items.first()
        assertEquals("khnokW3Mw24", item.videoId)
        assertEquals("MUSIC_VIDEO_TYPE_ATV", item.musicVideoType)
        assertTrue(item.toTrackOrNull()?.isOfficialStudioAudio == true)
    }

    @Test
    fun spotifyPathfinderParser_parsesProfileAndEmbedCollection() {
        val profJson = """
            {"data":{"me":{"profile":{"username":"kacper123","name":"Kacper","avatar":{"sources":[{"url":"https://i.scdn.co/image/avatar300","width":300}]}}}}}
        """.trimIndent()
        val prof = com.kacpify.app.data.spotify.SpotifyPathfinderParser.parseProfileAttributes(profJson)
        assertEquals("Kacper", prof?.displayName)
        assertEquals("https://i.scdn.co/image/avatar300", prof?.avatarUrl)

        val embedHtml = """
            <html><script id="__NEXT_DATA__" type="application/json">{"props":{"pageProps":{"state":{"data":{"entity":{"name":"Random Access Memories","subtitle":"Daft Punk","visualIdentity":{"image":[{"url":"https://image-cdn-fa.spotifycdn.com/image/abc","maxWidth":640}]},"trackList":[{"uri":"spotify:track:0dEIca2nhcxDUV8C5QkPYb","title":"Give Life Back to Music","subtitle":"Daft Punk","isExplicit":false,"duration":275386}]}}}}}}</script></html>
        """.trimIndent()
        val col = com.kacpify.app.data.spotify.SpotifyPathfinderParser.parseEmbedCollectionHtml(embedHtml, "sp_alb:4m2880jivSbbyEGAKfITCa", true)
        assertEquals("Random Access Memories", col?.title)
        assertEquals(1, col?.tracks?.size)
        assertEquals("sp:0dEIca2nhcxDUV8C5QkPYb", col?.tracks?.first()?.id)
        assertEquals("https://image-cdn-fa.spotifycdn.com/image/abc", col?.thumbnailUrl)

        // Playlist embed must NOT copy playlist cover art onto individual tracks!
        val plCol = com.kacpify.app.data.spotify.SpotifyPathfinderParser.parseEmbedCollectionHtml(embedHtml, "sp_pl:37i9dQZF1DXcBWIGoYBM5M", false)
        assertEquals("", plCol?.tracks?.first()?.thumbnailUrl)
        assertEquals("https://image-cdn-fa.spotifycdn.com/image/abc", plCol?.thumbnailUrl)
    }

    @Test
    fun pathfinderAndDomTrackParsers_extractLikedTracks() {
        val pathfinderJson = """
            {"data":{"me":{"library":{"tracks":{"items":[{"track":{"_uri":"spotify:track:7qiZfU4dY1lWllzX7mPBI3","data":{"__typename":"Track","name":"Shape of You","duration":{"totalMilliseconds":233712},"artists":{"items":[{"uri":"spotify:artist:6eUKZXaKkcviH0Ku9w2n3V","profile":{"name":"Ed Sheeran"}}]},"albumOfTrack":{"uri":"spotify:album:3T4tUhGYeRNVUGevb0wThu","name":"Divide","coverArt":{"sources":[{"url":"https://i.scdn.co/image/ab67616d0000b273ba5db46f4b838ef6027e6f96","width":640}]}}}}}]}}}}}
        """.trimIndent()
        val pfTracks = com.kacpify.app.data.spotify.SpotifyPathfinderParser.parseAnyPathfinderTracks(pathfinderJson)
        assertEquals(1, pfTracks.size)
        assertEquals("Shape of You", pfTracks.first().title)
        assertEquals("Ed Sheeran", pfTracks.first().artist)

        val domJson = """
            [{"id":"0VjIjW4GlUZAMYd2vXMi3b","title":"Blinding Lights","artist":"The Weeknd","artistId":"1Xyo4u8uXC1ZmMpatF05PJ","album":"After Hours","albumId":"4yP0hdKOZPNshxUOjY0cZj","thumb":"https://i.scdn.co/image/ab67616d000048518863bc11d2aa12b54f5aeb36","duration":"3:20"}]
        """.trimIndent()
        val domTracks = com.kacpify.app.data.spotify.SpotifyPathfinderParser.parseDomLikedTracksJson(domJson)
        assertEquals(1, domTracks.size)
        assertEquals("sp:0VjIjW4GlUZAMYd2vXMi3b", domTracks.first().id)
        assertEquals(200_000L, domTracks.first().durationMs)
    }

    @Test
    fun wrappedStats_aggregatesTopArtistsAndMinutes() {
        val session = com.kacpify.app.data.spotify.SpotifySession(displayName = "Kacper")
        val t1 = Track(id = "sp:1", title = "Song A", artist = "Daft Punk", durationMs = 240_000L)
        val t2 = Track(id = "sp:2", title = "Song B", artist = "The Weeknd", durationMs = 200_000L)
        val stats = com.kacpify.app.ui.screens.buildWrappedStats(
            session = session,
            mostPlayed = listOf(t1, t2),
            likedTracks = emptyList(),
            recentlyPlayed = emptyList(),
            totalPlayCount = 15,
            totalListeningMs = 3_600_000L
        )
        assertEquals("Kacper", stats.userName)
        assertEquals(60, stats.totalMinutes)
        assertEquals(15, stats.totalStreams)
        assertEquals("Daft Punk", stats.topArtists.first().first)
    }

    @Test
    fun liquidGlassMath_computesOverscanAndTierBlur() {
        val chromeOverscan = com.kacpify.app.ui.glass.LiquidGlassMath.computeOverscanPx(
            blurPx = 18f,
            refractPx = 14f,
            tier = com.kacpify.app.ui.glass.LiquidGlassTier.CHROME
        )
        val surfaceOverscan = com.kacpify.app.ui.glass.LiquidGlassMath.computeOverscanPx(
            blurPx = 18f,
            refractPx = 14f,
            tier = com.kacpify.app.ui.glass.LiquidGlassTier.SURFACE
        )
        assertTrue(chromeOverscan in 24..72)
        assertTrue(surfaceOverscan in 8..chromeOverscan)
        assertEquals(
            0f,
            com.kacpify.app.ui.glass.LiquidGlassMath.effectiveBlurPx(24f, com.kacpify.app.ui.glass.LiquidGlassTier.SURFACE),
            0.001f
        )
        assertEquals(
            24f,
            com.kacpify.app.ui.glass.LiquidGlassMath.effectiveBlurPx(24f, com.kacpify.app.ui.glass.LiquidGlassTier.CHROME),
            0.001f
        )
    }

    @Test
    fun settingsPresets_andLibrarySorting_behaveDeterministically() {
        val defaults = com.kacpify.app.data.local.KacpifySettings()
        assertTrue(defaults.isLiquidGlassEnabled)
        assertEquals(com.kacpify.app.data.local.MotionIntensity.FLUID, defaults.motionIntensity)
        assertEquals(com.kacpify.app.data.local.PerformanceMode.AUTO, defaults.performanceMode)
        assertTrue(com.kacpify.app.data.local.AppAccentColor.entries.any { it == com.kacpify.app.data.local.AppAccentColor.APPLE_CORAL })

        val items = listOf(
            com.kacpify.app.ui.screens.LibraryDisplayItem(key = "pin", title = "Liked Songs", subtitle = "Playlist", isPinned = true, onClick = {}),
            com.kacpify.app.ui.screens.LibraryDisplayItem(key = "z", title = "Zeta Mix", subtitle = "Playlist", onClick = {}),
            com.kacpify.app.ui.screens.LibraryDisplayItem(key = "a", title = "Alpha Album", subtitle = "Album", onClick = {})
        )
        val alphaSorted = com.kacpify.app.ui.screens.sortLibraryItems(items, com.kacpify.app.ui.screens.LibrarySortMode.ALPHABETICAL)
        assertEquals("pin", alphaSorted[0].key)
        assertEquals("a", alphaSorted[1].key)
        assertEquals("z", alphaSorted[2].key)
    }
}
