package com.kacpify.app.data.spotify

import android.content.Context
import androidx.compose.runtime.Immutable
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.spotifyDataStore: DataStore<Preferences> by preferencesDataStore(name = "kacpify_spotify_session")

@Immutable
data class SpotifySession(
    val accessToken: String = "",
    val clientToken: String = "",
    val spDcCookie: String = "",
    val expiresAtMs: Long = 0L,
    val userId: String = "",
    val displayName: String = "",
    val email: String = "",
    val avatarUrl: String = "",
    val country: String = "US",
    val product: String = "free",
    val hashAddToLibrary: String = "",
    val hashRemoveFromLibrary: String = "",
    val hashFetchLibraryTracks: String = "",
    val hashLibraryV3: String = "",
    val hashSearchDesktop: String = ""
) {
    val isLoggedIn: Boolean
        get() = accessToken.isNotBlank() && (userId.isNotBlank() || spDcCookie.isNotBlank())

    val isTokenExpiredOrNearExpiry: Boolean
        get() = accessToken.isBlank() || (expiresAtMs > 0L && System.currentTimeMillis() > expiresAtMs - 5 * 60_000L)

    val initialLetter: String
        get() = displayName.trim().firstOrNull()?.uppercase() ?: "K"
}

class SpotifySessionStore(private val context: Context) {

    private object Keys {
        val ACCESS_TOKEN = stringPreferencesKey("access_token")
        val CLIENT_TOKEN = stringPreferencesKey("client_token")
        val SP_DC_COOKIE = stringPreferencesKey("sp_dc_cookie")
        val EXPIRES_AT_MS = longPreferencesKey("expires_at_ms")
        val USER_ID = stringPreferencesKey("user_id")
        val DISPLAY_NAME = stringPreferencesKey("display_name")
        val EMAIL = stringPreferencesKey("email")
        val AVATAR_URL = stringPreferencesKey("avatar_url")
        val COUNTRY = stringPreferencesKey("country")
        val PRODUCT = stringPreferencesKey("product")
        val HASH_ADD_TO_LIBRARY = stringPreferencesKey("pf_hash_add_to_library")
        val HASH_REMOVE_FROM_LIBRARY = stringPreferencesKey("pf_hash_remove_from_library")
        val HASH_FETCH_LIBRARY_TRACKS = stringPreferencesKey("pf_hash_fetch_library_tracks")
        val HASH_LIBRARY_V3 = stringPreferencesKey("pf_hash_library_v3")
        val HASH_SEARCH_DESKTOP = stringPreferencesKey("pf_hash_search_desktop")
    }

    val sessionFlow: Flow<SpotifySession> = context.spotifyDataStore.data.map { p ->
        SpotifySession(
            accessToken = p[Keys.ACCESS_TOKEN].orEmpty(),
            clientToken = p[Keys.CLIENT_TOKEN].orEmpty(),
            spDcCookie = p[Keys.SP_DC_COOKIE].orEmpty(),
            expiresAtMs = p[Keys.EXPIRES_AT_MS] ?: 0L,
            userId = p[Keys.USER_ID].orEmpty(),
            displayName = p[Keys.DISPLAY_NAME].orEmpty(),
            email = p[Keys.EMAIL].orEmpty(),
            avatarUrl = p[Keys.AVATAR_URL].orEmpty(),
            country = p[Keys.COUNTRY].orEmpty().ifBlank { "US" },
            product = p[Keys.PRODUCT].orEmpty().ifBlank { "free" },
            hashAddToLibrary = p[Keys.HASH_ADD_TO_LIBRARY].orEmpty(),
            hashRemoveFromLibrary = p[Keys.HASH_REMOVE_FROM_LIBRARY].orEmpty(),
            hashFetchLibraryTracks = p[Keys.HASH_FETCH_LIBRARY_TRACKS].orEmpty(),
            hashLibraryV3 = p[Keys.HASH_LIBRARY_V3].orEmpty(),
            hashSearchDesktop = p[Keys.HASH_SEARCH_DESKTOP].orEmpty()
        )
    }

    suspend fun getCurrent(): SpotifySession = sessionFlow.first()

    suspend fun saveSession(session: SpotifySession) {
        context.spotifyDataStore.edit { p ->
            p[Keys.ACCESS_TOKEN] = session.accessToken
            p[Keys.CLIENT_TOKEN] = session.clientToken
            p[Keys.SP_DC_COOKIE] = session.spDcCookie
            p[Keys.EXPIRES_AT_MS] = session.expiresAtMs
            p[Keys.USER_ID] = session.userId
            p[Keys.DISPLAY_NAME] = session.displayName
            p[Keys.EMAIL] = session.email
            p[Keys.AVATAR_URL] = session.avatarUrl
            p[Keys.COUNTRY] = session.country
            p[Keys.PRODUCT] = session.product
        }
    }

    suspend fun updateToken(accessToken: String, clientToken: String?, spDcCookie: String?, expiresAtMs: Long) {
        context.spotifyDataStore.edit { p ->
            p[Keys.ACCESS_TOKEN] = accessToken
            if (!clientToken.isNullOrBlank()) p[Keys.CLIENT_TOKEN] = clientToken
            if (!spDcCookie.isNullOrBlank()) p[Keys.SP_DC_COOKIE] = spDcCookie
            p[Keys.EXPIRES_AT_MS] = expiresAtMs
        }
    }

    suspend fun updatePathfinderHashes(hashes: Map<String, String>) {
        if (hashes.isEmpty()) return
        context.spotifyDataStore.edit { p ->
            hashes["addToLibrary"]?.takeIf { it.length == 64 }?.let { p[Keys.HASH_ADD_TO_LIBRARY] = it }
            hashes["removeFromLibrary"]?.takeIf { it.length == 64 }?.let { p[Keys.HASH_REMOVE_FROM_LIBRARY] = it }
            hashes["fetchLibraryTracks"]?.takeIf { it.length == 64 }?.let { p[Keys.HASH_FETCH_LIBRARY_TRACKS] = it }
            hashes["libraryV3"]?.takeIf { it.length == 64 }?.let { p[Keys.HASH_LIBRARY_V3] = it }
            hashes["searchDesktop"]?.takeIf { it.length == 64 }?.let { p[Keys.HASH_SEARCH_DESKTOP] = it }
        }
    }

    suspend fun clearSession() {
        context.spotifyDataStore.edit { it.clear() }
    }
}
