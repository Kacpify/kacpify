package com.kacpify.app.player

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.datasource.okhttp.OkHttpDataSource
import com.kacpify.app.data.local.KacpifyDao
import com.kacpify.app.data.local.SettingsStore
import com.kacpify.app.data.model.AudioStreamInfo
import com.kacpify.app.data.model.Track
import com.kacpify.app.data.ytmusic.SpotifyToYtMusicMatcher
import com.kacpify.app.data.ytmusic.StreamResolver
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import java.io.File
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap

const val KACPIFY_URI_SCHEME = "kacpify"

fun buildKacpifyTrackUri(trackId: String): Uri =
    Uri.Builder()
        .scheme(KACPIFY_URI_SCHEME)
        .authority("track")
        .appendPath(trackId)
        .build()

@OptIn(UnstableApi::class)
class KacpifyDataSourceFactory(
    private val context: Context,
    private val httpClient: OkHttpClient,
    private val streamResolver: StreamResolver,
    private val matcher: SpotifyToYtMusicMatcher,
    private val dao: KacpifyDao,
    private val settingsStore: SettingsStore
) : DataSource.Factory {

    private val _activeStreamBadge = MutableStateFlow("")
    val activeStreamBadge: StateFlow<String> = _activeStreamBadge.asStateFlow()

    // Shared thread-safe registry of active queued Tracks so Spotify IDs resolve immediately
    private val liveTrackRegistry = ConcurrentHashMap<String, Track>()

    fun registerTracks(tracks: Collection<Track>) {
        tracks.forEach { liveTrackRegistry[it.id] = it }
    }

    fun isOnWifi(): Boolean = runCatching {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return@runCatching true
        val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return@runCatching false
        caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
    }.getOrDefault(true)

    val mediaCache: SimpleCache by lazy {
        val cacheDir = File(context.cacheDir, "audio_stream_cache")
        val limitMb = runBlocking { runCatching { settingsStore.getCurrent().audioCacheLimitMb }.getOrDefault(500) }
            .coerceIn(100, 2048)
        SimpleCache(
            cacheDir,
            LeastRecentlyUsedCacheEvictor(limitMb.toLong() * 1024L * 1024L),
            StandaloneDatabaseProvider(context)
        )
    }

    private val upstreamFactory: DataSource.Factory by lazy {
        val okHttpFactory = OkHttpDataSource.Factory(httpClient)
        val defaultFactory = DefaultDataSource.Factory(context, okHttpFactory)
        CacheDataSource.Factory()
            .setCache(mediaCache)
            .setUpstreamDataSourceFactory(defaultFactory)
            .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
    }

    override fun createDataSource(): DataSource {
        return ResolvingDataSource(
            upstreamFactory.createDataSource(),
            object : ResolvingDataSource.Resolver {
                override fun resolveDataSpec(dataSpec: DataSpec): DataSpec {
                    val uri = dataSpec.uri
                    if (uri.scheme != KACPIFY_URI_SCHEME) {
                        return dataSpec
                    }
                    val trackId = uri.lastPathSegment
                        ?.takeIf { it.isNotBlank() }
                        ?: throw IOException("Invalid Kacpify track URI: $uri")

                    // 1. Check offline downloaded file first
                    val localPath = runBlocking { dao.getLocalFilePath(trackId) }
                    if (!localPath.isNullOrBlank()) {
                        val file = File(localPath)
                        if (file.exists() && file.length() > 0L) {
                            _activeStreamBadge.value = "OFFLINE"
                            return dataSpec.buildUpon()
                                .setUri(Uri.fromFile(file))
                                .setKey(null)
                                .build()
                        }
                    }

                    // 2. Match Spotify track -> exact YT Music official ATV studio song videoId
                    val stream: AudioStreamInfo = runBlocking {
                        val settings = settingsStore.getCurrent()
                        if (settings.offlineMode) {
                            throw IOException("Offline Mode is enabled — download this song to play offline")
                        }
                        val track = liveTrackRegistry[trackId]
                            ?: dao.getTrackById(trackId)?.toTrack()
                            ?: Track(id = trackId, title = "", artist = "", ytVideoId = trackId)

                        val ytVideoId = matcher.resolveYtVideoId(
                            track = track,
                            strictStudioOnly = settings.strictOfficialSongs
                        )

                        val effectiveQuality = if (isOnWifi()) settings.audioQuality else settings.cellularAudioQuality

                        streamResolver.resolveAudioStream(
                            videoId = ytVideoId,
                            quality = effectiveQuality,
                            mode = settings.extractorMode
                        )
                    }

                    _activeStreamBadge.value = stream.qualityBadge.ifBlank { stream.source }

                    val headers = HashMap(dataSpec.httpRequestHeaders)
                    headers["User-Agent"] = stream.userAgent

                    return dataSpec.buildUpon()
                        .setUri(Uri.parse(stream.url))
                        .setKey("ytm_audio_${stream.videoId}")
                        .setHttpRequestHeaders(headers)
                        .build()
                }
            }
        )
    }

    /**
     * Pre-resolves the next song's YouTube Music match + audio URL silently in the background
     * so track skips feel instantaneous.
     */
    suspend fun prebufferTrack(track: Track) {
        runCatching {
            val settings = settingsStore.getCurrent()
            if (!settings.prebufferNextTrack || settings.offlineMode) return
            val localPath = dao.getLocalFilePath(track.id)
            if (!localPath.isNullOrBlank() && File(localPath).exists()) return
            val ytVideoId = matcher.resolveYtVideoId(track, strictStudioOnly = settings.strictOfficialSongs)
            val quality = if (isOnWifi()) settings.audioQuality else settings.cellularAudioQuality
            streamResolver.resolveAudioStream(ytVideoId, quality, settings.extractorMode)
        }
    }

    fun getCacheSizeBytes(): Long = runCatching { mediaCache.cacheSpace }.getOrDefault(0L)

    fun clearCache() {
        runCatching {
            val keys = mediaCache.keys.toList()
            for (k in keys) {
                mediaCache.removeResource(k)
            }
        }
    }
}
