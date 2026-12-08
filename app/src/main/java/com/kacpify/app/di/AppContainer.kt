package com.kacpify.app.di

import android.content.Context
import com.kacpify.app.data.live.LivePresenceReporter
import com.kacpify.app.data.local.KacpifyDatabase
import com.kacpify.app.data.local.SettingsStore
import com.kacpify.app.data.repository.DownloadManager
import com.kacpify.app.data.repository.MusicRepository
import com.kacpify.app.data.spotify.SpotifyApiClient
import com.kacpify.app.data.spotify.SpotifySessionStore
import com.kacpify.app.data.spotify.SpotifySyncEngine
import com.kacpify.app.data.spotify.YtMusicToSpotifyMatcher
import com.kacpify.app.data.update.AppUpdater
import com.kacpify.app.data.ytmusic.InnerTubeClient
import com.kacpify.app.data.ytmusic.KacpifyNewPipeDownloader
import com.kacpify.app.data.ytmusic.LyricsRepository
import com.kacpify.app.data.ytmusic.SpotifyToYtMusicMatcher
import com.kacpify.app.data.ytmusic.StreamResolver
import com.kacpify.app.player.KacpifyDataSourceFactory
import com.kacpify.app.player.PlayerController
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

class AppContainer(context: Context) {

    private val appContext = context.applicationContext

    val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(20, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    val newPipeDownloader = KacpifyNewPipeDownloader(httpClient)

    val database: KacpifyDatabase = KacpifyDatabase.getInstance(appContext)
    val dao = database.dao()

    val settingsStore = SettingsStore(appContext)
    val appUpdater = AppUpdater(appContext, httpClient)
    val livePresenceReporter = LivePresenceReporter(httpClient)
    val spotifySessionStore = SpotifySessionStore(appContext)
    val spotifyApiClient = SpotifyApiClient(httpClient, spotifySessionStore)
    val pathfinderClient = com.kacpify.app.data.spotify.SpotifyPathfinderClient(httpClient, spotifySessionStore)
    val ytToSpotifyMatcher = YtMusicToSpotifyMatcher(pathfinderClient, spotifyApiClient, dao)
    val spotifySyncEngine = SpotifySyncEngine(
        pathfinder = pathfinderClient,
        spotifyApi = spotifyApiClient,
        sessionStore = spotifySessionStore,
        reverseMatcher = ytToSpotifyMatcher,
        dao = dao
    )

    val innerTubeClient = InnerTubeClient(httpClient)
    val studioMatcher = SpotifyToYtMusicMatcher(innerTubeClient, dao)
    val streamResolver = StreamResolver(innerTubeClient)
    val lyricsRepository = LyricsRepository(httpClient, innerTubeClient, studioMatcher)

    val musicRepository = MusicRepository(
        innerTube = innerTubeClient,
        spotifyApi = spotifyApiClient,
        pathfinder = pathfinderClient,
        spotifySessionStore = spotifySessionStore,
        spotifySyncEngine = spotifySyncEngine,
        matcher = studioMatcher,
        dao = dao,
        lyricsRepository = lyricsRepository,
        settingsStore = settingsStore
    )

    val downloadManager = DownloadManager(
        context = appContext,
        httpClient = httpClient,
        streamResolver = streamResolver,
        matcher = studioMatcher,
        dao = dao,
        settingsStore = settingsStore
    )

    val dataSourceFactory = KacpifyDataSourceFactory(
        context = appContext,
        httpClient = httpClient,
        streamResolver = streamResolver,
        matcher = studioMatcher,
        dao = dao,
        settingsStore = settingsStore
    )

    val playerController = PlayerController(
        context = appContext,
        repository = musicRepository,
        streamResolver = streamResolver,
        dataSourceFactory = dataSourceFactory,
        settingsStore = settingsStore
    )
}
