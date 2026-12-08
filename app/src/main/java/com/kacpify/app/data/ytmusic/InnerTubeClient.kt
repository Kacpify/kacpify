package com.kacpify.app.data.ytmusic

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.security.SecureRandom
import java.util.Locale

class InnerTubeClient(
    private val httpClient: OkHttpClient
) {
    companion object {
        const val WEB_REMIX_BASE = "https://music.youtube.com/youtubei/v1"
        const val YOUTUBE_BASE = "https://www.youtube.com/youtubei/v1"
        const val YOUTUBE_GAPIS_BASE = "https://youtubei.googleapis.com/youtubei/v1"

        const val WEB_REMIX_VERSION = "1.20261118.01.00"
        const val WEB_USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"

        // Verified live against YouTube InnerTube (matching NewPipeExtractor v0.27.1 VisionOS client)
        const val VISIONOS_CLIENT_NAME = "VISIONOS"
        const val VISIONOS_CLIENT_VERSION = "1.04"
        const val VISIONOS_DEVICE_MODEL = "RealityDevice17,1"
        const val VISIONOS_OS_VERSION = "26.6.0.23O770"
        const val VISIONOS_USER_AGENT =
            "com.google.ios.youtube/1.04 (RealityDevice17,1; U; CPU OS 26_6_0 like Mac OS X; en_US)"

        const val ANDROID_VR_CLIENT_NAME = "ANDROID_VR"
        const val ANDROID_VR_CLIENT_VERSION = "1.65.10"
        const val ANDROID_VR_USER_AGENT =
            "com.google.android.apps.youtube.vr.oculus/1.65.10 (Linux; U; Android 12L; eureka-user Build/SQ3A.220605.009.A1) gzip"

        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
        private const val CPN_ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_"
        private val random = SecureRandom()
    }

    @Volatile
    private var webRemixVisitorData: String? = null

    @Volatile
    private var visionOsVisitorData: String? = null

    @Volatile
    private var visionOsVisitorFetchedAt: Long = 0L

    @Volatile
    private var androidVrVisitorData: String? = null

    @Volatile
    private var androidVrVisitorFetchedAt: Long = 0L

    private fun currentLang(): String = Locale.getDefault().language.ifBlank { "en" }
    private fun currentCountry(): String = Locale.getDefault().country.ifBlank { "US" }

    private fun buildWebRemixContext(): JsonObject {
        val client = JsonObject().apply {
            addProperty("clientName", "WEB_REMIX")
            addProperty("clientVersion", WEB_REMIX_VERSION)
            addProperty("hl", currentLang())
            addProperty("gl", currentCountry())
            webRemixVisitorData?.let { addProperty("visitorData", it) }
        }
        return JsonObject().apply { add("client", client) }
    }

    suspend fun browse(
        browseId: String,
        params: String? = null,
        continuation: String? = null
    ): JsonObject = withContext(Dispatchers.IO) {
        val body = JsonObject().apply {
            add("context", buildWebRemixContext())
            if (continuation != null) {
                addProperty("continuation", continuation)
            } else {
                addProperty("browseId", browseId)
                if (!params.isNullOrBlank()) addProperty("params", params)
            }
        }
        postWebRemix("browse", body)
    }

    suspend fun search(
        query: String,
        params: String? = null,
        continuation: String? = null
    ): JsonObject = withContext(Dispatchers.IO) {
        val body = JsonObject().apply {
            add("context", buildWebRemixContext())
            if (continuation != null) {
                addProperty("continuation", continuation)
            } else {
                addProperty("query", query)
                if (!params.isNullOrBlank()) addProperty("params", params)
            }
        }
        postWebRemix("search", body)
    }

    suspend fun getSearchSuggestions(input: String): JsonObject = withContext(Dispatchers.IO) {
        val body = JsonObject().apply {
            add("context", buildWebRemixContext())
            addProperty("input", input)
        }
        postWebRemix("music/get_search_suggestions", body)
    }

    suspend fun next(
        videoId: String,
        playlistId: String? = null,
        params: String? = null
    ): JsonObject = withContext(Dispatchers.IO) {
        val body = JsonObject().apply {
            add("context", buildWebRemixContext())
            addProperty("videoId", videoId)
            addProperty("isAudioOnly", true)
            addProperty("enablePersistentPlaylistPanel", true)
            if (!playlistId.isNullOrBlank()) addProperty("playlistId", playlistId)
            if (!params.isNullOrBlank()) addProperty("params", params)
        }
        postWebRemix("next", body)
    }

    private fun postWebRemix(endpoint: String, body: JsonObject): JsonObject {
        val url = "$WEB_REMIX_BASE/$endpoint?prettyPrint=false"
        val reqBuilder = Request.Builder()
            .url(url)
            .header("User-Agent", WEB_USER_AGENT)
            .header("Origin", "https://music.youtube.com")
            .header("Referer", "https://music.youtube.com/")
            .header("X-YouTube-Client-Name", "67")
            .header("X-YouTube-Client-Version", WEB_REMIX_VERSION)
            .header("Accept-Language", "${currentLang()}-${currentCountry()},${currentLang()};q=0.9")
            .post(body.toString().toRequestBody(JSON_MEDIA_TYPE))

        webRemixVisitorData?.let { reqBuilder.header("X-Goog-Visitor-Id", it) }

        httpClient.newCall(reqBuilder.build()).execute().use { response ->
            val raw = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                throw IOException("InnerTube $endpoint failed: HTTP ${response.code}")
            }
            val parsed = JsonParser.parseString(raw).asJsonObject
            // Capture visitorData returned by YouTube Music for subsequent calls
            parsed.getAsJsonObject("responseContext")
                ?.get("visitorData")?.asString
                ?.takeIf { it.isNotBlank() }
                ?.let { webRemixVisitorData = it }
            return parsed
        }
    }

    /**
     * Fetches player streamingData via the VISIONOS InnerTube client.
     * Obtains a matching client-bound visitorData via /visitor_id first, then queries /player.
     */
    suspend fun fetchVisionOsPlayer(videoId: String, forceRefreshVisitor: Boolean = false): JsonObject =
        withContext(Dispatchers.IO) {
            val now = System.currentTimeMillis()
            val vd = if (!forceRefreshVisitor && visionOsVisitorData != null && now - visionOsVisitorFetchedAt < 25 * 60_000L) {
                visionOsVisitorData!!
            } else {
                fetchClientVisitorId(buildVisionOsClientJson(null), VISIONOS_USER_AGENT).also {
                    visionOsVisitorData = it
                    visionOsVisitorFetchedAt = now
                }
            }

            val context = JsonObject().apply {
                add("client", buildVisionOsClientJson(vd))
            }
            val payload = JsonObject().apply {
                add("context", context)
                addProperty("videoId", videoId)
                addProperty("cpn", randomNonce(16))
                addProperty("contentCheckOk", true)
                addProperty("racyCheckOk", true)
            }

            val url = "$YOUTUBE_GAPIS_BASE/player?prettyPrint=false&t=${randomNonce(12)}&id=$videoId"
            val request = Request.Builder()
                .url(url)
                .header("User-Agent", VISIONOS_USER_AGENT)
                .header("X-Goog-Api-Format-Version", "2")
                .header("X-Goog-Visitor-Id", vd)
                .post(payload.toString().toRequestBody(JSON_MEDIA_TYPE))
                .build()

            httpClient.newCall(request).execute().use { resp ->
                val raw = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    throw IOException("VISIONOS player HTTP ${resp.code}")
                }
                JsonParser.parseString(raw).asJsonObject
            }
        }

    /**
     * Secondary direct InnerTube player fallback using ANDROID_VR with its own client-bound visitorData.
     */
    suspend fun fetchAndroidVrPlayer(videoId: String, forceRefreshVisitor: Boolean = false): JsonObject =
        withContext(Dispatchers.IO) {
            val now = System.currentTimeMillis()
            val vd = if (!forceRefreshVisitor && androidVrVisitorData != null && now - androidVrVisitorFetchedAt < 25 * 60_000L) {
                androidVrVisitorData!!
            } else {
                fetchClientVisitorId(buildAndroidVrClientJson(null), ANDROID_VR_USER_AGENT).also {
                    androidVrVisitorData = it
                    androidVrVisitorFetchedAt = now
                }
            }

            val context = JsonObject().apply {
                add("client", buildAndroidVrClientJson(vd))
            }
            val payload = JsonObject().apply {
                add("context", context)
                addProperty("videoId", videoId)
                addProperty("cpn", randomNonce(16))
                addProperty("contentCheckOk", true)
                addProperty("racyCheckOk", true)
            }

            val url = "$YOUTUBE_GAPIS_BASE/player?prettyPrint=false&t=${randomNonce(12)}&id=$videoId"
            val request = Request.Builder()
                .url(url)
                .header("User-Agent", ANDROID_VR_USER_AGENT)
                .header("X-Goog-Api-Format-Version", "2")
                .header("X-Goog-Visitor-Id", vd)
                .post(payload.toString().toRequestBody(JSON_MEDIA_TYPE))
                .build()

            httpClient.newCall(request).execute().use { resp ->
                val raw = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    throw IOException("ANDROID_VR player HTTP ${resp.code}")
                }
                JsonParser.parseString(raw).asJsonObject
            }
        }

    private fun fetchClientVisitorId(clientJson: JsonObject, userAgent: String): String {
        val body = JsonObject().apply {
            add("context", JsonObject().apply { add("client", clientJson) })
        }
        val req = Request.Builder()
            .url("$YOUTUBE_BASE/visitor_id?prettyPrint=false")
            .header("User-Agent", userAgent)
            .header("X-Goog-Api-Format-Version", "2")
            .post(body.toString().toRequestBody(JSON_MEDIA_TYPE))
            .build()

        httpClient.newCall(req).execute().use { resp ->
            val raw = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                throw IOException("visitor_id HTTP ${resp.code}")
            }
            val parsed = JsonParser.parseString(raw).asJsonObject
            return parsed.getAsJsonObject("responseContext")
                ?.get("visitorData")?.asString
                ?.takeIf { it.isNotBlank() }
                ?: throw IOException("No visitorData in response")
        }
    }

    private fun buildVisionOsClientJson(visitorData: String?): JsonObject = JsonObject().apply {
        addProperty("clientName", VISIONOS_CLIENT_NAME)
        addProperty("clientVersion", VISIONOS_CLIENT_VERSION)
        addProperty("clientScreen", "WATCH")
        addProperty("platform", "MOBILE")
        addProperty("deviceMake", "Apple")
        addProperty("deviceModel", VISIONOS_DEVICE_MODEL)
        addProperty("osName", "visionOS")
        addProperty("osVersion", VISIONOS_OS_VERSION)
        addProperty("hl", "en")
        addProperty("gl", currentCountry())
        if (!visitorData.isNullOrBlank()) addProperty("visitorData", visitorData)
    }

    private fun buildAndroidVrClientJson(visitorData: String?): JsonObject = JsonObject().apply {
        addProperty("clientName", ANDROID_VR_CLIENT_NAME)
        addProperty("clientVersion", ANDROID_VR_CLIENT_VERSION)
        addProperty("clientScreen", "WATCH")
        addProperty("deviceMake", "Oculus")
        addProperty("deviceModel", "Quest 3")
        addProperty("osName", "Android")
        addProperty("osVersion", "12L")
        addProperty("androidSdkVersion", 32)
        addProperty("hl", "en")
        addProperty("gl", currentCountry())
        if (!visitorData.isNullOrBlank()) addProperty("visitorData", visitorData)
    }

    private fun randomNonce(length: Int): String {
        val sb = StringBuilder(length)
        repeat(length) {
            sb.append(CPN_ALPHABET[random.nextInt(CPN_ALPHABET.length)])
        }
        return sb.toString()
    }
}
