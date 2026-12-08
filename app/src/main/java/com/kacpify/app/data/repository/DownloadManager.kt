package com.kacpify.app.data.repository

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import com.kacpify.app.data.local.KacpifyDao
import com.kacpify.app.data.local.SettingsStore
import com.kacpify.app.data.local.toEntity
import com.kacpify.app.data.model.Track
import com.kacpify.app.data.ytmusic.SpotifyToYtMusicMatcher
import com.kacpify.app.data.ytmusic.StreamResolver
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream

class DownloadManager(
    private val context: Context,
    private val httpClient: OkHttpClient,
    private val streamResolver: StreamResolver,
    private val matcher: SpotifyToYtMusicMatcher,
    private val dao: KacpifyDao,
    private val settingsStore: SettingsStore
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _activeDownloads = MutableStateFlow<Map<String, Float>>(emptyMap())
    val activeDownloads: StateFlow<Map<String, Float>> = _activeDownloads.asStateFlow()

    private val downloadsDir: File
        get() = File(context.filesDir, "downloads").apply { if (!exists()) mkdirs() }

    private fun safeFileName(trackId: String): String =
        trackId.replace(Regex("[^A-Za-z0-9_-]"), "_")

    fun isOnWifi(): Boolean = runCatching {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return@runCatching true
        val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return@runCatching false
        caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
    }.getOrDefault(true)

    fun downloadTrack(track: Track, bypassWifiCheck: Boolean = false) {
        if (_activeDownloads.value.containsKey(track.id)) return
        scope.launch {
            val settings = settingsStore.getCurrent()
            if (settings.offlineMode) return@launch
            if (!bypassWifiCheck && settings.wifiOnlyDownloads && !isOnWifi()) return@launch
            _activeDownloads.update { it + (track.id to 0f) }
            val safeId = safeFileName(track.id)
            try {
                dao.upsertTrackMetadata(track.toEntity())
                val ytVideoId = matcher.resolveYtVideoId(track, strictStudioOnly = settings.strictOfficialSongs)
                val stream = streamResolver.resolveAudioStream(
                    videoId = ytVideoId,
                    quality = settings.audioQuality,
                    mode = settings.extractorMode
                )

                val ext = if (stream.mimeType.contains("webm", true)) "webm" else "m4a"
                val tmpFile = File(downloadsDir, "$safeId.$ext.part")
                val outFile = File(downloadsDir, "$safeId.$ext")

                val req = Request.Builder()
                    .url(stream.url)
                    .header("User-Agent", stream.userAgent)
                    .get()
                    .build()

                httpClient.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) throw IllegalStateException("HTTP ${resp.code}")
                    val body = resp.body ?: throw IllegalStateException("Empty body")
                    val totalBytes = body.contentLength()
                    body.byteStream().use { input ->
                        FileOutputStream(tmpFile).use { output ->
                            val buffer = ByteArray(16 * 1024)
                            var downloaded = 0L
                            var read: Int
                            while (input.read(buffer).also { read = it } != -1) {
                                output.write(buffer, 0, read)
                                downloaded += read
                                if (totalBytes > 0) {
                                    val progress = (downloaded.toFloat() / totalBytes).coerceIn(0f, 1f)
                                    _activeDownloads.update { it + (track.id to progress) }
                                }
                            }
                        }
                    }
                }

                if (outFile.exists()) outFile.delete()
                tmpFile.renameTo(outFile)

                dao.setDownloadInfo(
                    trackId = track.id,
                    path = outFile.absolutePath,
                    downloadedAt = System.currentTimeMillis(),
                    codec = stream.codecLabel,
                    bitrate = stream.bitrate
                )
            } catch (_: Exception) {
                File(downloadsDir, "$safeId.m4a.part").delete()
                File(downloadsDir, "$safeId.webm.part").delete()
            } finally {
                _activeDownloads.update { it - track.id }
            }
        }
    }

    fun downloadTracks(tracks: List<Track>) {
        tracks.forEach { downloadTrack(it) }
    }

    suspend fun removeDownload(trackId: String) {
        val path = dao.getLocalFilePath(trackId)
        if (!path.isNullOrBlank()) {
            runCatching { File(path).delete() }
        }
        dao.setDownloadInfo(trackId, null, null, null, 0)
    }

    fun getDownloadsSizeBytes(): Long {
        return downloadsDir.listFiles()?.sumOf { it.length() } ?: 0L
    }
}
