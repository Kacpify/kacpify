package com.kacpify.app.data.spotify

import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.kacpify.app.data.model.ArtistDetail
import com.kacpify.app.data.model.BrowseItem
import com.kacpify.app.data.model.BrowseItemType
import com.kacpify.app.data.model.CollectionDetail
import com.kacpify.app.data.model.Track
import com.kacpify.app.data.model.parseDurationTextToMs

data class HarvestedSpotifyData(
    val profile: SpotifyProfile? = null,
    val playlists: List<BrowseItem> = emptyList(),
    val albums: List<BrowseItem> = emptyList(),
    val artists: List<BrowseItem> = emptyList(),
    val likedTracks: List<Track> = emptyList()
)

data class LibraryTracksPage(
    val tracks: List<Track>,
    val totalCount: Int,
    val offset: Int,
    val limit: Int
)

data class SpotifyTopArtist(
    val id: String,
    val spotifyId: String,
    val name: String,
    val avatarUrl: String,
    val genres: List<String> = emptyList()
)

data class SpotifyTopContentResult(
    val topTracks: List<Track> = emptyList(),
    val topArtists: List<SpotifyTopArtist> = emptyList(),
    val totalTopTracks: Int = 0,
    val totalTopArtists: Int = 0
)

object SpotifyPathfinderParser {

    fun parseProfileAttributes(rawJson: String): SpotifyProfile? {
        return runCatching {
            val root = JsonParser.parseString(rawJson).asJsonObject
            val profile = root.obj("data")?.obj("me")?.obj("profile")
                ?: root.obj("data")?.obj("currentUser")
                ?: return null

            val username = profile.str("username")?.takeIf { it.isNotBlank() }
                ?: profile.str("uri")?.substringAfter("spotify:user:", "")?.takeIf { it.isNotBlank() }
                ?: ""
            val name = profile.str("name")?.takeIf { it.isNotBlank() }
                ?: username.ifBlank { return null }
            val avatar = profile.obj("avatar")?.arr("sources")?.bestSourceUrl()
                ?: profile.obj("avatarImage")?.arr("sources")?.bestSourceUrl()
                ?: ""

            SpotifyProfile(
                id = username.ifBlank { name },
                displayName = name,
                email = "",
                avatarUrl = avatar,
                country = "US",
                product = "spotify"
            )
        }.getOrNull()
    }

    fun parseLibraryV3(rawJson: String): HarvestedSpotifyData {
        return runCatching {
            val root = JsonParser.parseString(rawJson).asJsonObject
            val items = root.obj("data")?.obj("me")?.obj("libraryV3")?.arr("items")
                ?: root.obj("data")?.obj("me")?.obj("library")?.arr("items")
                ?: return HarvestedSpotifyData()

            val playlists = mutableListOf<BrowseItem>()
            val albums = mutableListOf<BrowseItem>()
            val artists = mutableListOf<BrowseItem>()

            for (el in items) {
                val entry = el.asObjOrNull() ?: continue
                val itemObj = entry.obj("item") ?: continue
                val uri = itemObj.str("_uri") ?: itemObj.str("uri") ?: ""
                val data = itemObj.obj("data") ?: continue
                val typename = data.str("__typename").orEmpty()

                when {
                    typename.contains("Playlist", true) || uri.startsWith("spotify:playlist:") -> {
                        val spId = uri.substringAfter("spotify:playlist:").takeIf { it.isNotBlank() }
                            ?: data.str("uri")?.substringAfter("spotify:playlist:") ?: continue
                        val name = data.str("name")?.takeIf { it.isNotBlank() } ?: continue
                        val owner = data.obj("ownerV2")?.obj("data")?.str("name") ?: "Spotify"
                        val thumb = data.obj("images")?.arr("items")?.firstObj()?.arr("sources")?.bestSourceUrl()
                            ?: data.obj("coverArt")?.arr("sources")?.bestSourceUrl()
                            ?: ""
                        playlists.add(
                            BrowseItem(
                                id = "${SpotifyApiClient.SPOTIFY_PLAYLIST_PREFIX}$spId",
                                title = name,
                                subtitle = "Playlist • $owner",
                                thumbnailUrl = thumb,
                                type = BrowseItemType.PLAYLIST,
                                browseId = "${SpotifyApiClient.SPOTIFY_PLAYLIST_PREFIX}$spId",
                                playlistId = "${SpotifyApiClient.SPOTIFY_PLAYLIST_PREFIX}$spId",
                                spotifyId = spId
                            )
                        )
                    }
                    typename.contains("Album", true) || uri.startsWith("spotify:album:") -> {
                        val spId = uri.substringAfter("spotify:album:").takeIf { it.isNotBlank() }
                            ?: data.str("uri")?.substringAfter("spotify:album:") ?: continue
                        val name = data.str("name")?.takeIf { it.isNotBlank() } ?: continue
                        val artist = data.obj("artists")?.arr("items")
                            ?.mapNotNull { it.asObjOrNull()?.obj("profile")?.str("name") ?: it.asObjOrNull()?.str("name") }
                            ?.joinToString(", ")
                            .orEmpty()
                        val thumb = data.obj("coverArt")?.arr("sources")?.bestSourceUrl().orEmpty()
                        albums.add(
                            BrowseItem(
                                id = "${SpotifyApiClient.SPOTIFY_ALBUM_PREFIX}$spId",
                                title = name,
                                subtitle = if (artist.isNotBlank()) "Album • $artist" else "Album",
                                thumbnailUrl = thumb,
                                type = BrowseItemType.ALBUM,
                                browseId = "${SpotifyApiClient.SPOTIFY_ALBUM_PREFIX}$spId",
                                albumId = "${SpotifyApiClient.SPOTIFY_ALBUM_PREFIX}$spId",
                                spotifyId = spId
                            )
                        )
                    }
                    typename.contains("Artist", true) || uri.startsWith("spotify:artist:") -> {
                        val spId = uri.substringAfter("spotify:artist:").takeIf { it.isNotBlank() }
                            ?: data.str("uri")?.substringAfter("spotify:artist:") ?: continue
                        val name = data.obj("profile")?.str("name")
                            ?: data.str("name") ?: continue
                        val thumb = data.obj("visuals")?.obj("avatarImage")?.arr("sources")?.bestSourceUrl().orEmpty()
                        artists.add(
                            BrowseItem(
                                id = "${SpotifyApiClient.SPOTIFY_ARTIST_PREFIX}$spId",
                                title = name,
                                subtitle = "Artist",
                                thumbnailUrl = thumb,
                                type = BrowseItemType.ARTIST,
                                browseId = "${SpotifyApiClient.SPOTIFY_ARTIST_PREFIX}$spId",
                                artistId = "${SpotifyApiClient.SPOTIFY_ARTIST_PREFIX}$spId",
                                spotifyId = spId
                            )
                        )
                    }
                }
            }

            HarvestedSpotifyData(playlists = playlists, albums = albums, artists = artists)
        }.getOrDefault(HarvestedSpotifyData())
    }

    /**
     * Exact parser for Pathfinder v2 `fetchLibraryTracks` (`data.me.library.tracks`),
     * matching Spotify's 2026 `UserLibraryTrackPage` schema (`track._uri` + `track.data`).
     */
    fun parseLibraryTracksPage(rawJson: String): LibraryTracksPage? {
        return runCatching {
            val root = JsonParser.parseString(rawJson).asJsonObject
            val tracksNode = root.obj("data")?.obj("me")?.obj("library")?.obj("tracks")
                ?: return null

            val totalCount = tracksNode.numInt("totalCount") ?: 0
            val paging = tracksNode.obj("pagingInfo")
            val offset = paging?.numInt("offset") ?: 0
            val limit = paging?.numInt("limit") ?: 50
            val items = tracksNode.arr("items") ?: JsonArray()

            val parsed = ArrayList<Track>(items.size())
            val seen = HashSet<String>()

            for (el in items) {
                val entry = el.asObjOrNull() ?: continue
                val trackWrapper = entry.obj("track") ?: entry
                val uri = trackWrapper.str("_uri")
                    ?: trackWrapper.str("uri")
                    ?: trackWrapper.obj("data")?.str("uri")
                    ?: continue
                val data = trackWrapper.obj("data") ?: trackWrapper
                val track = parsePathfinderTrackNode(uri, data) ?: continue
                if (seen.add(track.id)) {
                    parsed.add(track)
                }
            }

            if (parsed.isEmpty() && items.size() > 0) {
                val fallback = LinkedHashMap<String, Track>()
                walkForTracks(tracksNode, fallback)
                parsed.addAll(fallback.values)
            }

            LibraryTracksPage(
                tracks = parsed,
                totalCount = maxOf(totalCount, parsed.size),
                offset = offset,
                limit = limit
            )
        }.getOrNull()
    }

    /**
     * Parses Pathfinder v2 `fetchPlaylist` (`data.playlistV2`) — includes per-track `albumOfTrack.coverArt`
     * for 100+ songs in a single request AND works for private playlists!
     */
    fun parsePlaylistV2(rawJson: String, canonicalId: String): CollectionDetail? {
        return runCatching {
            val root = JsonParser.parseString(rawJson).asJsonObject
            val pl = root.obj("data")?.obj("playlistV2") ?: return null
            val typename = pl.str("__typename").orEmpty()
            if (typename == "NotFound" || typename == "GenericError") return null

            val name = pl.str("name")?.takeIf { it.isNotBlank() } ?: "Playlist"
            val desc = pl.str("description")
                ?.replace(Regex("<[^>]*>"), "")
                ?.trim()
                ?.takeIf { it.isNotBlank() }
            val ownerObj = pl.obj("ownerV2")?.obj("data")
            val owner = ownerObj?.str("name") ?: "Spotify"
            val ownerUsername = ownerObj?.str("username")?.takeIf { it.isNotBlank() }
                ?: ownerObj?.str("uri")?.substringAfter("spotify:user:", "")?.takeIf { it.isNotBlank() }
            val cover = pl.obj("images")?.arr("items")?.firstObj()?.arr("sources")?.bestSourceUrl()
                ?: pl.obj("coverArt")?.arr("sources")?.bestSourceUrl()
                ?: ""

            val content = pl.obj("content")
            val totalCount = content?.numInt("totalCount") ?: 0
            val contentItems = content?.arr("items") ?: JsonArray()

            val tracks = ArrayList<Track>(contentItems.size())
            val trackUids = LinkedHashMap<String, String>()
            val seen = HashSet<String>()

            for (el in contentItems) {
                val row = el.asObjOrNull() ?: continue
                val rowUid = row.str("uid")?.takeIf { it.isNotBlank() }
                val itemV2 = row.obj("itemV2") ?: row.obj("item") ?: continue
                val data = itemV2.obj("data") ?: itemV2
                val uri = data.str("uri") ?: itemV2.str("_uri") ?: itemV2.str("uri") ?: ""
                val parsedTrack = parsePathfinderTrackNode(uri, data)
                if (parsedTrack != null && seen.add(parsedTrack.id)) {
                    tracks.add(parsedTrack)
                    if (rowUid != null) trackUids[parsedTrack.id] = rowUid
                }
            }

            if (tracks.isEmpty() && content != null) {
                val walked = LinkedHashMap<String, Track>()
                walkForTracks(content, walked)
                tracks.addAll(walked.values)
            }

            if (tracks.isEmpty() && totalCount > 0) return null

            val displayCount = if (totalCount > tracks.size) totalCount else tracks.size
            CollectionDetail(
                id = canonicalId,
                title = name,
                subtitle = "Playlist • $owner • $displayCount songs",
                description = desc,
                artistName = owner,
                ownerUsername = ownerUsername,
                thumbnailUrl = cover,
                isAlbum = false,
                trackUids = trackUids,
                tracks = tracks
            )
        }.getOrNull()
    }

    private fun parsePathfinderTrackNode(rawUri: String, dataObj: JsonObject): Track? {
        val uri = rawUri.ifBlank { dataObj.str("uri").orEmpty() }
        val spId = uri.substringAfter("spotify:track:", "")
            .substringBefore("?")
            .trim()
            .takeIf { it.length >= 15 } ?: return null

        val title = dataObj.str("name")?.takeIf { it.isNotBlank() }
            ?: dataObj.obj("identityTrait")?.str("name")?.takeIf { it.isNotBlank() }
            ?: return null

        val artistsArr = dataObj.obj("artists")?.arr("items")
        val artistNames = artistsArr
            ?.mapNotNull {
                val a = it.asObjOrNull()
                a?.obj("profile")?.str("name") ?: a?.str("name")
            }
            ?.filter { it.isNotBlank() }
            ?.joinToString(", ")
            .orEmpty()
            .ifBlank { "Unknown Artist" }

        val firstArtistId = artistsArr?.firstObj()?.let { a ->
            (a.str("uri") ?: a.str("_uri"))
                ?.substringAfter("spotify:artist:", "")
                ?.takeIf { it.isNotBlank() }
                ?.let { "${SpotifyApiClient.SPOTIFY_ARTIST_PREFIX}$it" }
        }

        val albumObj = dataObj.obj("albumOfTrack")
        val albumName = albumObj?.str("name")
        val albumId = (albumObj?.str("uri") ?: albumObj?.str("_uri"))
            ?.substringAfter("spotify:album:", "")
            ?.takeIf { it.isNotBlank() }
            ?.let { "${SpotifyApiClient.SPOTIFY_ALBUM_PREFIX}$it" }

        val thumb = albumObj?.obj("coverArt")?.arr("sources")?.bestSourceUrl()
            ?: dataObj.obj("visualIdentityTrait")
                ?.obj("squareCoverImage")
                ?.obj("image")
                ?.obj("data")
                ?.arr("sources")
                ?.bestEmbedImage()
            ?: ""

        val durationMs = dataObj.obj("duration")?.numLong("totalMilliseconds")
            ?: dataObj.obj("trackDuration")?.numLong("totalMilliseconds")
            ?: dataObj.obj("consumptionExperienceTrait")?.obj("duration")?.let { d ->
                (d.numLong("seconds") ?: 0L) * 1000L
            }
            ?: 0L

        val isExplicit = dataObj.obj("contentRating")?.str("label") == "EXPLICIT"

        return Track(
            id = "${SpotifyApiClient.SPOTIFY_TRACK_PREFIX}$spId",
            title = title,
            artist = artistNames,
            artistId = firstArtistId,
            album = albumName,
            albumId = albumId,
            durationMs = durationMs,
            thumbnailUrl = thumb,
            isExplicit = isExplicit,
            spotifyId = spId
        )
    }

    fun parseSearchTrackUris(rawJson: String): List<String> {
        return runCatching {
            val out = LinkedHashSet<String>()
            val regex = Regex("""spotify:track:[A-Za-z0-9]{15,30}""")
            for (m in regex.findAll(rawJson)) {
                out.add(m.value)
            }
            out.toList()
        }.getOrDefault(emptyList())
    }

    fun parseUserTopContent(rawJson: String): SpotifyTopContentResult? {
        return runCatching {
            val root = JsonParser.parseString(rawJson).asJsonObject
            val profile = root.obj("data")?.obj("me")?.obj("profile") ?: return null

            val tracksNode = profile.obj("topTracks")
            val artistsNode = profile.obj("topArtists")

            val tracks = ArrayList<Track>()
            val seenTracks = HashSet<String>()
            tracksNode?.arr("items")?.forEach { el ->
                val wrapper = el.asObjOrNull() ?: return@forEach
                val data = wrapper.obj("data") ?: wrapper
                val uri = data.str("uri") ?: wrapper.str("uri") ?: wrapper.str("_uri") ?: ""
                parsePathfinderTrackNode(uri, data)?.let { t ->
                    if (seenTracks.add(t.id)) tracks.add(t)
                }
            }

            val artists = ArrayList<SpotifyTopArtist>()
            val seenArtists = HashSet<String>()
            artistsNode?.arr("items")?.forEach { el ->
                val wrapper = el.asObjOrNull() ?: return@forEach
                val data = wrapper.obj("data") ?: wrapper
                val uri = data.str("uri") ?: wrapper.str("uri") ?: wrapper.str("_uri") ?: ""
                val spId = uri.substringAfter("spotify:artist:", "").takeIf { it.length >= 15 } ?: return@forEach
                if (!seenArtists.add(spId)) return@forEach
                val name = data.obj("profile")?.str("name")
                    ?: data.str("name")
                    ?: return@forEach
                val avatar = data.obj("visuals")?.obj("avatarImage")?.arr("sources")?.bestSourceUrl()
                    ?: data.obj("visualIdentityTrait")?.obj("squareCoverImage")?.obj("image")?.obj("data")?.arr("sources")?.bestEmbedImage()
                    ?: ""
                artists.add(
                    SpotifyTopArtist(
                        id = "${SpotifyApiClient.SPOTIFY_ARTIST_PREFIX}$spId",
                        spotifyId = spId,
                        name = name,
                        avatarUrl = avatar
                    )
                )
            }

            if (tracks.isEmpty() && artists.isEmpty()) return null
            SpotifyTopContentResult(
                topTracks = tracks,
                topArtists = artists,
                totalTopTracks = tracksNode?.numInt("totalCount") ?: tracks.size,
                totalTopArtists = artistsNode?.numInt("totalCount") ?: artists.size
            )
        }.getOrNull()
    }

    fun parseFirstSearchEntityId(rawJson: String, targetName: String, entityType: String): String? {
        return runCatching {
            val root = JsonParser.parseString(rawJson).asJsonObject
            val searchV2 = root.obj("data")?.obj("searchV2") ?: return null
            val items = when (entityType) {
                "artist" -> searchV2.obj("artists")?.arr("items")
                "album" -> searchV2.obj("albumsV2")?.arr("items")
                else -> null
            } ?: return null

            val targetNorm = targetName.lowercase().replace(Regex("""[^\p{L}\p{N}\s]"""), " ").trim()
            var fallbackId: String? = null
            for (el in items) {
                val obj = el.asObjOrNull() ?: continue
                val data = obj.obj("data") ?: obj.obj("item")?.obj("data") ?: obj
                val uri = data.str("uri") ?: obj.str("uri") ?: ""
                val spId = uri.substringAfter("spotify:$entityType:", "").takeIf { it.length >= 15 } ?: continue
                val name = data.obj("profile")?.str("name") ?: data.str("name") ?: ""
                val nameNorm = name.lowercase().replace(Regex("""[^\p{L}\p{N}\s]"""), " ").trim()
                if (fallbackId == null) fallbackId = spId
                if (nameNorm == targetNorm || (targetNorm.length >= 3 && (nameNorm.contains(targetNorm) || targetNorm.contains(nameNorm)))) {
                    return spId
                }
            }
            fallbackId
        }.getOrNull()
    }

    fun parseAnyPathfinderTracks(rawJson: String): List<Track> {
        parseLibraryTracksPage(rawJson)?.tracks?.takeIf { it.isNotEmpty() }?.let { return it }
        return runCatching {
            val root = JsonParser.parseString(rawJson)
            val found = LinkedHashMap<String, Track>()
            val rootObj = root.asJsonObject
            // Fast path 1: Spotify's live `searchTracks` / `searchDesktop` (`data.searchV2.tracksV2.items[].item.data`)
            val searchTracks = rootObj.obj("data")?.obj("searchV2")?.obj("tracksV2")?.arr("items")
            if (searchTracks != null) {
                for (el in searchTracks) {
                    val item = el.asObjOrNull()?.obj("item") ?: continue
                    val data = item.obj("data") ?: item
                    val uri = data.str("uri") ?: item.str("uri") ?: item.str("_uri") ?: ""
                    parsePathfinderTrackNode(uri, data)?.let { t ->
                        found.putIfAbsent(t.spotifyId ?: t.id, t)
                    }
                }
            }
            // Fast path 2: `decorateContextTracks` (`data.tracks[]`)
            val decorated = rootObj.obj("data")?.arr("tracks")
            if (found.isEmpty() && decorated != null) {
                for (el in decorated) {
                    val obj = el.asObjOrNull() ?: continue
                    val data = obj.obj("data") ?: obj
                    val uri = data.str("uri") ?: obj.str("uri") ?: obj.str("_uri") ?: ""
                    parsePathfinderTrackNode(uri, data)?.let { t ->
                        found.putIfAbsent(t.spotifyId ?: t.id, t)
                    }
                }
            }
            if (found.isEmpty()) {
                walkForTracks(root, found)
            }
            found.values.toList()
        }.getOrDefault(emptyList())
    }

    private fun walkForTracks(el: JsonElement, out: LinkedHashMap<String, Track>) {
        when {
            el.isJsonArray -> {
                for (child in el.asJsonArray) walkForTracks(child, out)
            }
            el.isJsonObject -> {
                val obj = el.asJsonObject
                val directUri = obj.str("_uri") ?: obj.str("uri") ?: ""
                val dataObj = obj.obj("data") ?: obj
                val dataUri = dataObj.str("uri") ?: directUri
                val typename = dataObj.str("__typename").orEmpty()

                if ((typename == "Track" || dataUri.startsWith("spotify:track:")) &&
                    (dataObj.has("name") || dataObj.has("identityTrait")) &&
                    (dataObj.has("artists") || dataObj.has("albumOfTrack") || dataObj.has("visualIdentityTrait"))
                ) {
                    val parsed = parsePathfinderTrackNode(dataUri, dataObj)
                    if (parsed != null) {
                        val spId = parsed.spotifyId ?: parsed.id
                        if (!out.containsKey(spId)) {
                            out[spId] = parsed
                            return
                        }
                    }
                }

                for ((_, value) in obj.entrySet()) {
                    walkForTracks(value, out)
                }
            }
        }
    }

    fun parseDomLikedTracksJson(rawJson: String): List<Track> {
        return runCatching {
            val arr = JsonParser.parseString(rawJson).asJsonArray
            val out = mutableListOf<Track>()
            val seen = HashSet<String>()
            for (el in arr) {
                val obj = el.asObjOrNull() ?: continue
                val spId = obj.str("id")?.takeIf { it.length >= 15 } ?: continue
                if (!seen.add(spId)) continue
                val title = obj.str("title")?.takeIf { it.isNotBlank() } ?: continue
                val artist = obj.str("artist")?.takeIf { it.isNotBlank() } ?: "Unknown Artist"
                val artistId = obj.str("artistId")?.takeIf { it.isNotBlank() }
                    ?.let { "${SpotifyApiClient.SPOTIFY_ARTIST_PREFIX}$it" }
                val album = obj.str("album")?.takeIf { it.isNotBlank() }
                val albumId = obj.str("albumId")?.takeIf { it.isNotBlank() }
                    ?.let { "${SpotifyApiClient.SPOTIFY_ALBUM_PREFIX}$it" }
                val thumb = obj.str("thumb").orEmpty()
                val durMs = parseDurationTextToMs(obj.str("duration"))

                out.add(
                    Track(
                        id = "${SpotifyApiClient.SPOTIFY_TRACK_PREFIX}$spId",
                        title = title,
                        artist = artist,
                        artistId = artistId,
                        album = album,
                        albumId = albumId,
                        durationMs = durMs,
                        thumbnailUrl = thumb,
                        spotifyId = spId
                    )
                )
            }
            out
        }.getOrDefault(emptyList())
    }

    fun parseEmbedCollectionHtml(html: String, canonicalId: String, isAlbum: Boolean): CollectionDetail? {
        val nextDataMatch = Regex("""<script id="__NEXT_DATA__"[^>]*>(.*?)</script>""", RegexOption.DOT_MATCHES_ALL)
            .find(html) ?: return null
        val root = JsonParser.parseString(nextDataMatch.groupValues[1]).asJsonObject
        val entity = root.obj("props")?.obj("pageProps")?.obj("state")?.obj("data")?.obj("entity")
            ?: return null

        val name = entity.str("name") ?: entity.str("title") ?: "Playlist"
        val subtitleRaw = entity.str("subtitle").orEmpty()
        val collectionThumb = entity.obj("visualIdentity")?.arr("image")?.bestEmbedImage()
            ?: entity.obj("coverArt")?.arr("sources")?.bestSourceUrl()
            ?: ""
        val releaseYear = entity.obj("releaseDate")?.str("isoString")?.take(4)

        val tracks = mutableListOf<Track>()
        entity.arr("trackList")?.forEach { el ->
            val t = el.asObjOrNull() ?: return@forEach
            val uri = t.str("uri").orEmpty()
            val spId = uri.substringAfter("spotify:track:").takeIf { it.isNotBlank() } ?: return@forEach
            val title = t.str("title")?.takeIf { it.isNotBlank() } ?: return@forEach
            val artist = t.str("subtitle")?.replace("\u00A0", " ")?.ifBlank { subtitleRaw } ?: "Unknown Artist"
            val durMs = t.numLong("duration") ?: 0L
            val explicit = t.get("isExplicit")?.takeIf { it.isJsonPrimitive }?.asBoolean ?: false

            tracks.add(
                Track(
                    id = "${SpotifyApiClient.SPOTIFY_TRACK_PREFIX}$spId",
                    title = title,
                    artist = artist,
                    album = if (isAlbum) name else null,
                    albumId = if (isAlbum) canonicalId else null,
                    durationMs = durMs,
                    thumbnailUrl = if (isAlbum) collectionThumb else "",
                    isExplicit = explicit,
                    spotifyId = spId
                )
            )
        }

        val sub = if (isAlbum) {
            listOfNotNull("Album", releaseYear, "${tracks.size} songs").joinToString(" • ")
        } else {
            listOfNotNull("Playlist", subtitleRaw.takeIf { it.isNotBlank() }, "${tracks.size} songs").joinToString(" • ")
        }

        return CollectionDetail(
            id = canonicalId,
            title = name,
            subtitle = sub,
            artistName = subtitleRaw.takeIf { it.isNotBlank() },
            year = releaseYear,
            thumbnailUrl = collectionThumb,
            isAlbum = isAlbum,
            tracks = tracks
        )
    }

    fun parseEmbedArtistHtml(html: String, canonicalId: String): ArtistDetail? {
        val nextDataMatch = Regex("""<script id="__NEXT_DATA__"[^>]*>(.*?)</script>""", RegexOption.DOT_MATCHES_ALL)
            .find(html) ?: return null
        val root = JsonParser.parseString(nextDataMatch.groupValues[1]).asJsonObject
        val entity = root.obj("props")?.obj("pageProps")?.obj("state")?.obj("data")?.obj("entity")
            ?: return null

        val name = entity.str("name") ?: entity.str("title") ?: "Artist"
        val artistThumb = entity.obj("visualIdentity")?.arr("image")?.bestEmbedImage().orEmpty()

        val topSongs = mutableListOf<Track>()
        entity.arr("trackList")?.forEach { el ->
            val t = el.asObjOrNull() ?: return@forEach
            val uri = t.str("uri").orEmpty()
            val spId = uri.substringAfter("spotify:track:").takeIf { it.isNotBlank() } ?: return@forEach
            val title = t.str("title")?.takeIf { it.isNotBlank() } ?: return@forEach
            val artist = t.str("subtitle")?.replace("\u00A0", " ")?.ifBlank { name } ?: name
            val durMs = t.numLong("duration") ?: 0L
            val explicit = t.get("isExplicit")?.takeIf { it.isJsonPrimitive }?.asBoolean ?: false

            topSongs.add(
                Track(
                    id = "${SpotifyApiClient.SPOTIFY_TRACK_PREFIX}$spId",
                    title = title,
                    artist = artist,
                    artistId = canonicalId,
                    durationMs = durMs,
                    thumbnailUrl = "",
                    isExplicit = explicit,
                    spotifyId = spId
                )
            )
        }

        return ArtistDetail(
            browseId = canonicalId,
            name = name,
            isVerified = true,
            thumbnailUrl = artistThumb,
            topSongs = topSongs
        )
    }

    private fun JsonObject.obj(key: String): JsonObject? =
        get(key)?.takeIf { it.isJsonObject }?.asJsonObject

    private fun JsonObject.arr(key: String): JsonArray? =
        get(key)?.takeIf { it.isJsonArray }?.asJsonArray

    private fun JsonObject.str(key: String): String? =
        get(key)?.takeIf { it.isJsonPrimitive }?.asString

    private fun JsonObject.numInt(key: String): Int? =
        get(key)?.takeIf { it.isJsonPrimitive }?.let { runCatching { it.asInt }.getOrNull() }

    private fun JsonObject.numLong(key: String): Long? =
        get(key)?.takeIf { it.isJsonPrimitive }?.let { runCatching { it.asLong }.getOrNull() }

    private fun JsonElement.asObjOrNull(): JsonObject? =
        if (isJsonObject) asJsonObject else null

    private fun JsonArray.firstObj(): JsonObject? =
        if (size() > 0) get(0).asObjOrNull() else null

    private fun JsonArray.bestSourceUrl(): String {
        var best = ""
        var bestW = -1
        for (el in this) {
            val s = el.asObjOrNull() ?: continue
            val url = s.str("url") ?: continue
            val w = s.get("width")?.takeIf { !it.isJsonNull }?.let { runCatching { it.asInt }.getOrNull() } ?: 300
            if (best.isEmpty() || w >= bestW) {
                best = url
                bestW = w
            }
        }
        return best
    }

    private fun JsonArray.bestEmbedImage(): String {
        var best = ""
        var bestW = -1
        for (el in this) {
            val img = el.asObjOrNull() ?: continue
            val url = img.str("url") ?: continue
            val w = img.get("maxWidth")?.takeIf { !it.isJsonNull }?.let { runCatching { it.asInt }.getOrNull() } ?: 300
            if (best.isEmpty() || w >= bestW) {
                best = url
                bestW = w
            }
        }
        return best
    }
}
