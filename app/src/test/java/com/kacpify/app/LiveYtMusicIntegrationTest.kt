package com.kacpify.app

import com.kacpify.app.data.local.KacpifyDao
import com.kacpify.app.data.model.AudioQuality
import com.kacpify.app.data.model.ExtractorMode
import com.kacpify.app.data.model.SearchFilter
import com.kacpify.app.data.model.Track
import com.kacpify.app.data.spotify.SpotifyApiClient
import com.kacpify.app.data.spotify.SpotifyPathfinderParser
import com.kacpify.app.data.spotify.SpotifySession
import com.kacpify.app.data.ytmusic.InnerTubeClient
import com.kacpify.app.data.ytmusic.InnerTubeParser
import com.kacpify.app.data.ytmusic.KacpifyNewPipeDownloader
import com.kacpify.app.data.ytmusic.LyricsRepository
import com.kacpify.app.data.ytmusic.SpotifyToYtMusicMatcher
import com.kacpify.app.data.ytmusic.StreamResolver
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Request
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.localization.ContentCountry
import org.schabi.newpipe.extractor.localization.Localization
import java.lang.reflect.Proxy
import java.util.concurrent.TimeUnit

class LiveYtMusicIntegrationTest {

    @Test
    fun endToEnd_studioMatcherImagesStreamAndLyrics() = runBlocking {
        assumeTrue(
            "Pass -Dkacpify.liveTests=true to run live network tests",
            System.getProperty("kacpify.liveTests") == "true"
        )

        val okHttp = OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .build()

        NewPipe.init(KacpifyNewPipeDownloader(okHttp), Localization("en", "US"), ContentCountry("US"))

        val stubDao = Proxy.newProxyInstance(
            KacpifyDao::class.java.classLoader,
            arrayOf(KacpifyDao::class.java)
        ) { _, _, _ -> null } as KacpifyDao

        val client = InnerTubeClient(okHttp)
        val matcher = SpotifyToYtMusicMatcher(client, stubDao)
        val resolver = StreamResolver(client)
        val lyricsRepo = LyricsRepository(okHttp, client, matcher)

        // 1. Live Home Feed (verify music videos are excluded & thumbnails load HTTP 200!)
        val homeSections = InnerTubeParser.parseHomeSections(client.browse("FEmusic_home"), excludeVideoShelves = true)
        assertTrue("Expected Home sections from YT Music", homeSections.isNotEmpty())
        val sampleThumb = homeSections.first().items.first().highResThumbnailUrl
        okHttp.newCall(Request.Builder().url(sampleThumb).head().build()).execute().use { resp ->
            assertEquals("Expected upgraded artwork URL to return HTTP 200: $sampleThumb", 200, resp.code)
            println("LIVE IMAGE OK: HTTP ${resp.code} | $sampleThumb")
        }

        // 2. Live Spotify -> YT Music Official Studio Audio Match (via ISRC!)
        val spotifyTrack = Track(
            id = "sp:0VjIjW4GlUZAMYd2vXMi3b",
            title = "Blinding Lights",
            artist = "The Weeknd",
            durationMs = 200_040L,
            spotifyId = "0VjIjW4GlUZAMYd2vXMi3b",
            isrc = "USUG11904206"
        )
        val matchedYtId = matcher.resolveYtVideoId(spotifyTrack, strictStudioOnly = true)
        assertTrue("Expected 11-char YT studio videoId", matchedYtId.length == 11)
        println("LIVE STUDIO ATV MATCH (ISRC) OK: ${spotifyTrack.title} -> $matchedYtId")

        // 3. Live Audio Stream Extraction (VisionOS + NewPipeExtractor v0.27.1)
        val stream = resolver.resolveAudioStream(matchedYtId, AudioQuality.HIGH, ExtractorMode.INNERTUBE_ONLY, forceRefresh = true)
        okHttp.newCall(Request.Builder().url(stream.url).header("User-Agent", stream.userAgent).head().build()).execute().use { resp ->
            assertEquals("Expected HTTP 200 on audio CDN stream", 200, resp.code)
            println("LIVE STUDIO STREAM OK: ${stream.qualityBadge} | HTTP ${resp.code} | ${resp.header("Content-Type")}")
        }

        // 4. Live Synced Lyrics for Spotify track
        val lyrics = lyricsRepo.getLyrics(spotifyTrack)
        assertTrue("Expected synced lyrics", lyrics.hasSynced)
        println("LIVE LYRICS OK: ${lyrics.syncedLines.size} synced lines from ${lyrics.source}")

        // 5. Live Spotify Playlist Embed + Per-Track Individual Album Art (oEmbed)!
        val embedHtml = okHttp.newCall(
            Request.Builder()
                .url("https://open.spotify.com/embed/playlist/37i9dQZF1DXcBWIGoYBM5M")
                .header("User-Agent", "Mozilla/5.0")
                .get()
                .build()
        ).execute().use { it.body?.string().orEmpty() }
        val pl = SpotifyPathfinderParser.parseEmbedCollectionHtml(embedHtml, "sp_pl:37i9dQZF1DXcBWIGoYBM5M", isAlbum = false)!!
        assertTrue("Expected playlist tracks", pl.tracks.size >= 10)
        assertEquals("Playlist tracks must NOT reuse playlist cover art", "", pl.tracks[0].thumbnailUrl)

        val t0CoverUrl = okHttp.newCall(
            Request.Builder()
                .url("https://open.spotify.com/oembed?url=https://open.spotify.com/track/${pl.tracks[0].spotifyId}")
                .header("User-Agent", "Mozilla/5.0")
                .get()
                .build()
        ).execute().use { it.body?.string().orEmpty() }
        val parsedArt0 = com.google.gson.JsonParser.parseString(t0CoverUrl).asJsonObject.get("thumbnail_url").asString
        assertTrue("Expected per-track oEmbed cover", parsedArt0.startsWith("https://"))
        assertNotEquals("Per-track cover must differ from playlist cover!", pl.thumbnailUrl, parsedArt0)
        println("LIVE PLAYLIST PER-TRACK ART OK: playlist=${pl.thumbnailUrl} | track0=${pl.tracks[0].title} -> $parsedArt0")
    }
}
