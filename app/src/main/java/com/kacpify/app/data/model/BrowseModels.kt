package com.kacpify.app.data.model

import androidx.compose.runtime.Immutable

enum class BrowseItemType {
    SONG,
    VIDEO,
    ALBUM,
    PLAYLIST,
    ARTIST
}

@Immutable
data class BrowseItem(
    val id: String,
    val title: String,
    val subtitle: String,
    val thumbnailUrl: String,
    val type: BrowseItemType,
    val videoId: String? = null,
    val browseId: String? = null,
    val playlistId: String? = null,
    val artistId: String? = null,
    val albumId: String? = null,
    val durationMs: Long = 0L,
    val isExplicit: Boolean = false,
    val spotifyId: String? = null,
    val isrc: String? = null,
    val musicVideoType: String? = null
) {
    val highResThumbnailUrl: String
        get() = upgradeThumbnailUrl(thumbnailUrl, size = 544)

    fun toTrackOrNull(): Track? {
        val canonicalId = spotifyId?.let { "sp:$it" } ?: videoId?.takeIf { it.isNotBlank() } ?: return null
        val artistPart = subtitle.split("•")
            .map { it.trim() }
            .firstOrNull { it.isNotBlank() && !it.equals("Song", true) && !it.equals("Video", true) }
            ?: subtitle.ifBlank { "Unknown Artist" }
        return Track(
            id = canonicalId,
            title = title,
            artist = artistPart,
            artistId = artistId,
            album = null,
            albumId = albumId,
            durationMs = durationMs,
            thumbnailUrl = thumbnailUrl,
            isExplicit = isExplicit,
            spotifyId = spotifyId,
            ytVideoId = videoId,
            isrc = isrc,
            musicVideoType = musicVideoType
        )
    }
}

@Immutable
data class HomeSection(
    val title: String,
    val subtitle: String? = null,
    val items: List<BrowseItem>,
    val isTrackList: Boolean = false
)

enum class SearchFilter(val label: String, val params: String?) {
    TOP("Top", null),
    SONGS("Songs", "EgWKAQIIAWoSEAoQBBADEAUQDhAJEBUQEBAR"),
    ARTISTS("Artists", "EgWKAQIgAWoSEAoQBBADEAUQDhAJEBUQEBAR"),
    ALBUMS("Albums", "EgWKAQIYAWoSEAoQBBADEAUQDhAJEBUQEBAR"),
    PLAYLISTS("Playlists", "EgeKAQQoAEABahIQChAEEAMQBRAOEAkQFRAQEBE%3D")
}

@Immutable
data class SearchSection(
    val title: String,
    val items: List<BrowseItem>
)

@Immutable
data class SearchResults(
    val query: String,
    val filter: SearchFilter,
    val topResult: BrowseItem? = null,
    val sections: List<SearchSection> = emptyList()
)

@Immutable
data class CollectionDetail(
    val id: String,
    val title: String,
    val subtitle: String,
    val description: String? = null,
    val artistName: String? = null,
    val artistId: String? = null,
    val ownerAvatarUrl: String? = null,
    val year: String? = null,
    val thumbnailUrl: String = "",
    val isAlbum: Boolean = false,
    val isLocalPlaylist: Boolean = false,
    val localPlaylistId: Long? = null,
    val ownerUsername: String? = null,
    val trackUids: Map<String, String> = emptyMap(),
    val tracks: List<Track> = emptyList()
) {
    val highResThumbnailUrl: String
        get() = upgradeThumbnailUrl(thumbnailUrl, size = 544)
}

@Immutable
data class ArtistDetail(
    val browseId: String,
    val name: String,
    val description: String? = null,
    val subscriberCount: String? = null,
    val isVerified: Boolean = true,
    val thumbnailUrl: String = "",
    val topSongs: List<Track> = emptyList(),
    val sections: List<HomeSection> = emptyList()
) {
    val highResThumbnailUrl: String
        get() = upgradeThumbnailUrl(thumbnailUrl, size = 1080)
}

@Immutable
data class GenreCategory(
    val title: String,
    val searchQuery: String,
    val colorHex: Long,
    val accentHex: Long
)

object DefaultGenres {
    val list = listOf(
        GenreCategory("Pop", "top pop hits", 0xFF8D67AB, 0xFF5D3F78),
        GenreCategory("Hip-Hop", "hip hop rap hits", 0xFFBA5D07, 0xFF844104),
        GenreCategory("Electronic", "electronic dance edm", 0xFF006450, 0xFF004538),
        GenreCategory("Rock", "rock essentials", 0xFFE8115B, 0xFFA40C40),
        GenreCategory("Lo-Fi & Chill", "lofi chill beats", 0xFF1E3264, 0xFF132044),
        GenreCategory("Workout", "workout gym hype", 0xFF777777, 0xFF4F4F4F),
        GenreCategory("Phonk", "phonk drift phonk", 0xFF503750, 0xFF332133),
        GenreCategory("Indie", "indie alternative", 0xFFE91429, 0xFFA60D1D),
        GenreCategory("R&B", "r&b soul hits", 0xFFDC148C, 0xFF9C0E63),
        GenreCategory("Gaming", "gaming synthwave", 0xFF27856A, 0xFF1A5A48),
        GenreCategory("Focus", "deep focus study", 0xFF509BF5, 0xFF2D6BB8),
        GenreCategory("Metal", "heavy metal essentials", 0xFF477D95, 0xFF2D5567),
        GenreCategory("Latin", "latin reggaeton hits", 0xFFE13300, 0xFFA32400),
        GenreCategory("Jazz", "jazz classics", 0xFF8C67AC, 0xFF5F4278),
        GenreCategory("Throwback", "2000s 2010s hits", 0xFFAF2896, 0xFF7A1B68),
        GenreCategory("Party", "party dance hits", 0xFF148A08, 0xFF0E6005)
    )
}
