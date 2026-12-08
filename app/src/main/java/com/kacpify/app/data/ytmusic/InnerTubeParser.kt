package com.kacpify.app.data.ytmusic

import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.kacpify.app.data.model.ArtistDetail
import com.kacpify.app.data.model.BrowseItem
import com.kacpify.app.data.model.BrowseItemType
import com.kacpify.app.data.model.CollectionDetail
import com.kacpify.app.data.model.HomeSection
import com.kacpify.app.data.model.SearchFilter
import com.kacpify.app.data.model.SearchResults
import com.kacpify.app.data.model.SearchSection
import com.kacpify.app.data.model.Track
import com.kacpify.app.data.model.parseDurationTextToMs

object InnerTubeParser {

    private val VIDEO_SHELF_TITLES = setOf(
        "new music videos",
        "music videos",
        "videos",
        "live performances",
        "recommended music videos",
        "trending music videos"
    )

    // ======================== HOME & EXPLORE ========================

    fun parseHomeSections(root: JsonObject, excludeVideoShelves: Boolean = true): List<HomeSection> {
        val sections = mutableListOf<HomeSection>()
        val sectionContents = root.obj("contents")
            ?.obj("singleColumnBrowseResultsRenderer")
            ?.arr("tabs")
            ?.firstObj()
            ?.obj("tabRenderer")
            ?.obj("content")
            ?.obj("sectionListRenderer")
            ?.arr("contents")
            ?: return emptyList()

        for (el in sectionContents) {
            val secObj = el.asObjOrNull() ?: continue
            secObj.obj("musicCarouselShelfRenderer")?.let { carousel ->
                val header = carousel.obj("header")?.obj("musicCarouselShelfBasicHeaderRenderer")
                val title = header?.obj("title")?.runsText().orEmpty()
                val subtitle = header?.obj("strapline")?.runsText()
                if (excludeVideoShelves && title.lowercase() in VIDEO_SHELF_TITLES) return@let

                val rawItems = parseCarouselItems(carousel.arr("contents"))
                val items = if (excludeVideoShelves) {
                    rawItems.filter { it.type != BrowseItemType.VIDEO && it.musicVideoType != "MUSIC_VIDEO_TYPE_OMV" }
                } else rawItems

                if (title.isNotBlank() && items.isNotEmpty()) {
                    val isSongs = items.all { it.type == BrowseItemType.SONG }
                    sections.add(HomeSection(title = title, subtitle = subtitle, items = items, isTrackList = isSongs))
                }
            }
            secObj.obj("musicShelfRenderer")?.let { shelf ->
                val title = shelf.obj("title")?.runsText().orEmpty().ifBlank { "Quick Picks" }
                if (excludeVideoShelves && title.lowercase() in VIDEO_SHELF_TITLES) return@let
                val items = parseShelfListItems(shelf.arr("contents"))
                    .filter { !excludeVideoShelves || (it.type != BrowseItemType.VIDEO && it.musicVideoType != "MUSIC_VIDEO_TYPE_OMV") }
                if (items.isNotEmpty()) {
                    sections.add(HomeSection(title = title, items = items, isTrackList = true))
                }
            }
        }
        return sections
    }

    // ======================== SEARCH ========================

    fun parseSearchSuggestions(root: JsonObject): List<String> {
        val out = mutableListOf<String>()
        val contents = root.arr("contents") ?: return emptyList()
        for (sec in contents) {
            val items = sec.asObjOrNull()
                ?.obj("searchSuggestionsSectionRenderer")
                ?.arr("contents") ?: continue
            for (item in items) {
                val obj = item.asObjOrNull() ?: continue
                obj.obj("searchSuggestionRenderer")?.obj("suggestion")?.runsText()
                    ?.takeIf { it.isNotBlank() }?.let(out::add)
                obj.obj("historySuggestionRenderer")?.obj("suggestion")?.runsText()
                    ?.takeIf { it.isNotBlank() }?.let(out::add)
            }
        }
        return out.distinct()
    }

    fun parseSearchResults(
        root: JsonObject,
        query: String,
        filter: SearchFilter,
        excludeVideos: Boolean = true
    ): SearchResults {
        val tabContents = root.obj("contents")
            ?.obj("tabbedSearchResultsRenderer")
            ?.arr("tabs")
            ?.firstObj()
            ?.obj("tabRenderer")
            ?.obj("content")
            ?.obj("sectionListRenderer")
            ?.arr("contents")
            ?: return SearchResults(query = query, filter = filter)

        var topResult: BrowseItem? = null
        val sections = mutableListOf<SearchSection>()

        for (el in tabContents) {
            val secObj = el.asObjOrNull() ?: continue

            secObj.obj("musicCardShelfRenderer")?.let { card ->
                parseTopResultCard(card)?.let {
                    if (!excludeVideos || it.type != BrowseItemType.VIDEO) topResult = it
                }
                val subItems = parseShelfListItems(card.arr("contents"))
                    .filter { !excludeVideos || it.type != BrowseItemType.VIDEO }
                if (subItems.isNotEmpty()) {
                    sections.add(SearchSection(title = "Songs", items = subItems))
                }
            }

            secObj.obj("musicShelfRenderer")?.let { shelf ->
                val title = shelf.obj("title")?.runsText().orEmpty()
                    .ifBlank { if (filter == SearchFilter.TOP) "Songs" else filter.label }
                if (excludeVideos && title.lowercase() in VIDEO_SHELF_TITLES) return@let

                val items = parseShelfListItems(shelf.arr("contents"), defaultFilter = filter)
                    .filter { !excludeVideos || it.type != BrowseItemType.VIDEO }
                if (items.isNotEmpty()) {
                    sections.add(SearchSection(title = title, items = items))
                }
            }
        }

        return SearchResults(
            query = query,
            filter = filter,
            topResult = topResult,
            sections = sections
        )
    }

    private fun parseTopResultCard(card: JsonObject): BrowseItem? {
        val titleRuns = card.obj("title")?.arr("runs")
        val title = card.obj("title")?.runsText().orEmpty()
        if (title.isBlank()) return null

        val subtitle = card.obj("subtitle")?.runsText().orEmpty()
        val thumb = card.obj("thumbnail")
            ?.obj("musicThumbnailRenderer")
            ?.obj("thumbnail")
            ?.bestThumbnailUrl()
            .orEmpty()

        val navEndpoint = titleRuns?.firstObj()?.obj("navigationEndpoint")
            ?: card.obj("onTap")
            ?: card.arr("buttons")?.firstObj()?.obj("buttonRenderer")?.obj("command")

        val watchEndpoint = navEndpoint?.obj("watchEndpoint")
        val videoId = watchEndpoint?.str("videoId")
        val musicVideoType = watchEndpoint?.extractMusicVideoType()
        val browseEndpoint = navEndpoint?.obj("browseEndpoint")
        val browseId = browseEndpoint?.str("browseId")
        val pageType = browseEndpoint
            ?.obj("browseEndpointContextSupportedConfigs")
            ?.obj("browseEndpointContextMusicConfig")
            ?.str("pageType")

        val type = resolveItemType(pageType, videoId, browseId, subtitle, musicVideoType)
        val artistId = extractBrowseIdFromRuns(card.obj("subtitle")?.arr("runs"), "MUSIC_PAGE_TYPE_ARTIST")
        val durationMs = extractDurationFromSubtitle(subtitle)

        return BrowseItem(
            id = videoId ?: browseId ?: title,
            title = title,
            subtitle = subtitle,
            thumbnailUrl = thumb,
            type = type,
            videoId = videoId,
            browseId = browseId,
            artistId = artistId,
            durationMs = durationMs,
            musicVideoType = musicVideoType
        )
    }

    // ======================== ALBUM / PLAYLIST DETAIL ========================

    fun parseCollectionDetail(root: JsonObject, requestedId: String): CollectionDetail {
        val twoCol = root.obj("contents")?.obj("twoColumnBrowseResultsRenderer")
        val headerObj = twoCol?.arr("tabs")?.firstObj()
            ?.obj("tabRenderer")?.obj("content")
            ?.obj("sectionListRenderer")?.arr("contents")?.firstObj()
            ?.obj("musicResponsiveHeaderRenderer")
            ?: root.obj("header")?.obj("musicDetailHeaderRenderer")
            ?: root.obj("header")?.obj("musicEditablePlaylistDetailHeaderRenderer")
                ?.obj("header")?.obj("musicResponsiveHeaderRenderer")

        val title = headerObj?.obj("title")?.runsText().orEmpty().ifBlank { "Playlist" }
        val subtitle = headerObj?.obj("subtitle")?.runsText().orEmpty()
        val secondSubtitle = headerObj?.obj("secondSubtitle")?.runsText().orEmpty()
        val description = headerObj?.obj("description")
            ?.obj("musicDescriptionShelfRenderer")
            ?.obj("description")?.runsText()
            ?: headerObj?.obj("description")?.runsText()

        val straplineRuns = headerObj?.obj("straplineTextOne")?.arr("runs")
        val artistName = straplineRuns?.runsText()?.takeIf { it.isNotBlank() }
            ?: headerObj?.obj("subtitle")?.arr("runs")
                ?.firstOrNull {
                    it.asObjOrNull()?.obj("navigationEndpoint")?.obj("browseEndpoint")
                        ?.obj("browseEndpointContextSupportedConfigs")
                        ?.obj("browseEndpointContextMusicConfig")
                        ?.str("pageType") == "MUSIC_PAGE_TYPE_ARTIST"
                }?.asObjOrNull()?.str("text")

        val artistId = extractBrowseIdFromRuns(straplineRuns, "MUSIC_PAGE_TYPE_ARTIST")
            ?: extractBrowseIdFromRuns(headerObj?.obj("subtitle")?.arr("runs"), "MUSIC_PAGE_TYPE_ARTIST")

        val thumb = headerObj?.obj("thumbnail")
            ?.obj("musicThumbnailRenderer")
            ?.obj("thumbnail")
            ?.bestThumbnailUrl()
            ?: headerObj?.obj("thumbnail")
                ?.obj("croppedSquareThumbnailRenderer")
                ?.obj("thumbnail")
                ?.bestThumbnailUrl()
            ?: ""

        val isAlbum = requestedId.startsWith("MPREb_") ||
            subtitle.contains("Album", ignoreCase = true) ||
            subtitle.contains("Single", ignoreCase = true) ||
            subtitle.contains("EP", ignoreCase = true)

        val year = Regex("""\b(19|20)\d{2}\b""").find(subtitle)?.value

        val secondarySections = twoCol?.obj("secondaryContents")
            ?.obj("sectionListRenderer")?.arr("contents")
            ?: root.obj("contents")?.obj("singleColumnBrowseResultsRenderer")
                ?.arr("tabs")?.firstObj()?.obj("tabRenderer")
                ?.obj("content")?.obj("sectionListRenderer")?.arr("contents")

        val tracks = mutableListOf<Track>()
        if (secondarySections != null) {
            for (sec in secondarySections) {
                val secObj = sec.asObjOrNull() ?: continue
                val shelfContents = secObj.obj("musicShelfRenderer")?.arr("contents")
                    ?: secObj.obj("musicPlaylistShelfRenderer")?.arr("contents")
                    ?: continue
                for (itemEl in shelfContents) {
                    val renderer = itemEl.asObjOrNull()?.obj("musicResponsiveListItemRenderer") ?: continue
                    val parsed = parseListItemAsTrack(
                        renderer = renderer,
                        fallbackArtist = artistName ?: "Unknown Artist",
                        fallbackArtistId = artistId,
                        fallbackAlbum = if (isAlbum) title else null,
                        fallbackAlbumId = if (isAlbum) requestedId else null,
                        fallbackThumb = if (isAlbum) thumb else ""
                    )
                    if (parsed != null) tracks.add(parsed)
                }
            }
        }

        val combinedSub = listOf(subtitle, secondSubtitle).filter { it.isNotBlank() }.joinToString(" • ")

        return CollectionDetail(
            id = requestedId,
            title = title,
            subtitle = combinedSub,
            description = description,
            artistName = artistName,
            artistId = artistId,
            year = year,
            thumbnailUrl = thumb,
            isAlbum = isAlbum,
            tracks = tracks
        )
    }

    // ======================== ARTIST DETAIL ========================

    fun parseArtistDetail(root: JsonObject, browseId: String): ArtistDetail {
        val header = root.obj("header")?.obj("musicImmersiveHeaderRenderer")
            ?: root.obj("header")?.obj("musicVisualHeaderRenderer")

        val name = header?.obj("title")?.runsText().orEmpty().ifBlank { "Artist" }
        val description = header?.obj("description")?.runsText()
        val subscriberCount = header?.obj("subscriptionButton")
            ?.obj("subscribeButtonRenderer")
            ?.obj("subscriberCountText")?.runsText()
            ?: header?.obj("monthlyListenerCount")?.runsText()

        val thumb = header?.obj("thumbnail")
            ?.obj("musicThumbnailRenderer")
            ?.obj("thumbnail")
            ?.bestThumbnailUrl()
            .orEmpty()

        val sectionContents = root.obj("contents")
            ?.obj("singleColumnBrowseResultsRenderer")
            ?.arr("tabs")?.firstObj()
            ?.obj("tabRenderer")?.obj("content")
            ?.obj("sectionListRenderer")?.arr("contents")

        val topSongs = mutableListOf<Track>()
        val sections = mutableListOf<HomeSection>()

        if (sectionContents != null) {
            for (el in sectionContents) {
                val secObj = el.asObjOrNull() ?: continue
                secObj.obj("musicShelfRenderer")?.let { shelf ->
                    val items = shelf.arr("contents") ?: return@let
                    for (itemEl in items) {
                        val renderer = itemEl.asObjOrNull()?.obj("musicResponsiveListItemRenderer") ?: continue
                        parseListItemAsTrack(
                            renderer = renderer,
                            fallbackArtist = name,
                            fallbackArtistId = browseId
                        )?.let(topSongs::add)
                    }
                }
                secObj.obj("musicCarouselShelfRenderer")?.let { carousel ->
                    val title = carousel.obj("header")
                        ?.obj("musicCarouselShelfBasicHeaderRenderer")
                        ?.obj("title")?.runsText().orEmpty()
                    if (title.lowercase() in VIDEO_SHELF_TITLES) return@let
                    val items = parseCarouselItems(carousel.arr("contents"))
                        .filter { it.type != BrowseItemType.VIDEO }
                    if (title.isNotBlank() && items.isNotEmpty()) {
                        sections.add(HomeSection(title = title, items = items))
                    }
                }
            }
        }

        return ArtistDetail(
            browseId = browseId,
            name = name,
            description = description,
            subscriberCount = subscriberCount,
            thumbnailUrl = thumb,
            topSongs = topSongs,
            sections = sections
        )
    }

    // ======================== WATCH NEXT / RADIO / LYRICS ========================

    fun parseWatchNextRadio(root: JsonObject): List<Track> {
        val tabs = root.obj("contents")
            ?.obj("singleColumnMusicWatchNextResultsRenderer")
            ?.obj("tabbedRenderer")
            ?.obj("watchNextTabbedResultsRenderer")
            ?.arr("tabs")
            ?: return emptyList()

        val queueContents = tabs.firstObj()
            ?.obj("tabRenderer")?.obj("content")
            ?.obj("musicQueueRenderer")?.obj("content")
            ?.obj("playlistPanelRenderer")?.arr("contents")
            ?: return emptyList()

        val tracks = mutableListOf<Track>()
        for (el in queueContents) {
            val obj = el.asObjOrNull() ?: continue
            val renderer = obj.obj("playlistPanelVideoRenderer")
                ?: obj.obj("playlistPanelVideoWrapperRenderer")
                    ?.obj("primaryRenderer")
                    ?.obj("playlistPanelVideoRenderer")
                ?: continue

            val videoId = renderer.str("videoId") ?: continue
            val title = renderer.obj("title")?.runsText().orEmpty()
            if (title.isBlank()) continue

            val watchEp = renderer.obj("navigationEndpoint")?.obj("watchEndpoint")
            val mvt = watchEp?.extractMusicVideoType()

            val bylineRuns = renderer.obj("longBylineText")?.arr("runs")
                ?: renderer.obj("shortBylineText")?.arr("runs")

            val artist = extractArtistsFromRuns(bylineRuns)
                .ifBlank { renderer.obj("shortBylineText")?.runsText().orEmpty() }
                .ifBlank { "Unknown Artist" }
            val artistId = extractBrowseIdFromRuns(bylineRuns, "MUSIC_PAGE_TYPE_ARTIST")
            val albumRun = bylineRuns?.firstOrNull {
                it.asObjOrNull()?.obj("navigationEndpoint")?.obj("browseEndpoint")
                    ?.obj("browseEndpointContextSupportedConfigs")
                    ?.obj("browseEndpointContextMusicConfig")
                    ?.str("pageType") == "MUSIC_PAGE_TYPE_ALBUM"
            }?.asObjOrNull()
            val album = albumRun?.str("text")
            val albumId = albumRun?.obj("navigationEndpoint")?.obj("browseEndpoint")?.str("browseId")
            val durationMs = parseDurationTextToMs(renderer.obj("lengthText")?.runsText())
            val thumb = renderer.obj("thumbnail")?.bestThumbnailUrl().orEmpty()

            tracks.add(
                Track(
                    id = videoId,
                    title = title,
                    artist = artist,
                    artistId = artistId,
                    album = album,
                    albumId = albumId,
                    durationMs = durationMs,
                    thumbnailUrl = thumb,
                    ytVideoId = videoId,
                    musicVideoType = mvt
                )
            )
        }
        return tracks
    }

    fun parseLyricsBrowseId(nextResponse: JsonObject): String? {
        val tabs = nextResponse.obj("contents")
            ?.obj("singleColumnMusicWatchNextResultsRenderer")
            ?.obj("tabbedRenderer")
            ?.obj("watchNextTabbedResultsRenderer")
            ?.arr("tabs")
            ?: return null

        for (tabEl in tabs) {
            val tab = tabEl.asObjOrNull()?.obj("tabRenderer") ?: continue
            val browseId = tab.obj("endpoint")?.obj("browseEndpoint")?.str("browseId") ?: continue
            if (browseId.startsWith("MPLYt") || tab.str("title").equals("Lyrics", ignoreCase = true)) {
                return browseId
            }
        }
        return null
    }

    fun parseYtMusicLyrics(browseResponse: JsonObject): String? {
        val sections = browseResponse.obj("contents")
            ?.obj("sectionListRenderer")
            ?.arr("contents")
            ?: return null

        for (el in sections) {
            val desc = el.asObjOrNull()
                ?.obj("musicDescriptionShelfRenderer")
                ?.obj("description")?.runsText()
            if (!desc.isNullOrBlank()) return desc.trim()
        }
        return null
    }

    // ======================== ITEM PARSERS ========================

    private fun parseCarouselItems(contents: JsonArray?): List<BrowseItem> {
        if (contents == null) return emptyList()
        val out = mutableListOf<BrowseItem>()
        for (el in contents) {
            val obj = el.asObjOrNull() ?: continue
            obj.obj("musicTwoRowItemRenderer")?.let { twoRow ->
                parseTwoRowItem(twoRow)?.let(out::add)
            }
            obj.obj("musicResponsiveListItemRenderer")?.let { listItem ->
                parseResponsiveListItem(listItem)?.let(out::add)
            }
        }
        return out
    }

    private fun parseShelfListItems(
        contents: JsonArray?,
        defaultFilter: SearchFilter? = null
    ): List<BrowseItem> {
        if (contents == null) return emptyList()
        val out = mutableListOf<BrowseItem>()
        for (el in contents) {
            val obj = el.asObjOrNull() ?: continue
            obj.obj("musicResponsiveListItemRenderer")?.let { listItem ->
                parseResponsiveListItem(listItem, defaultFilter)?.let(out::add)
            }
        }
        return out
    }

    private fun parseTwoRowItem(renderer: JsonObject): BrowseItem? {
        val title = renderer.obj("title")?.runsText().orEmpty()
        if (title.isBlank()) return null

        val subtitle = renderer.obj("subtitle")?.runsText().orEmpty()
        val thumb = renderer.obj("thumbnailRenderer")
            ?.obj("musicThumbnailRenderer")
            ?.obj("thumbnail")
            ?.bestThumbnailUrl()
            .orEmpty()

        val nav = renderer.obj("navigationEndpoint")
        val watchEndpoint = nav?.obj("watchEndpoint")
        val browseEndpoint = nav?.obj("browseEndpoint")

        val videoId = watchEndpoint?.str("videoId")
        val musicVideoType = watchEndpoint?.extractMusicVideoType()
        val playlistId = watchEndpoint?.str("playlistId")
        val browseId = browseEndpoint?.str("browseId")
        val pageType = browseEndpoint
            ?.obj("browseEndpointContextSupportedConfigs")
            ?.obj("browseEndpointContextMusicConfig")
            ?.str("pageType")

        val type = resolveItemType(pageType, videoId, browseId, subtitle, musicVideoType)
        val artistId = extractBrowseIdFromRuns(renderer.obj("subtitle")?.arr("runs"), "MUSIC_PAGE_TYPE_ARTIST")
        val albumId = if (type == BrowseItemType.ALBUM) browseId else null

        return BrowseItem(
            id = videoId ?: browseId ?: playlistId ?: title,
            title = title,
            subtitle = subtitle,
            thumbnailUrl = thumb,
            type = type,
            videoId = videoId,
            browseId = browseId,
            playlistId = playlistId,
            artistId = artistId,
            albumId = albumId,
            isExplicit = hasExplicitBadge(renderer.arr("subtitleBadges")),
            musicVideoType = musicVideoType
        )
    }

    private fun parseResponsiveListItem(
        renderer: JsonObject,
        defaultFilter: SearchFilter? = null
    ): BrowseItem? {
        val flexCols = renderer.arr("flexColumns") ?: return null
        val col0Runs = flexCols.getOrNull(0)?.asObjOrNull()
            ?.obj("musicResponsiveListItemFlexColumnRenderer")
            ?.obj("text")?.arr("runs")
        val title = col0Runs?.runsText().orEmpty()
        if (title.isBlank()) return null

        val col1Runs = flexCols.getOrNull(1)?.asObjOrNull()
            ?.obj("musicResponsiveListItemFlexColumnRenderer")
            ?.obj("text")?.arr("runs")
        val subtitle = col1Runs?.runsText().orEmpty()

        val fixedDuration = renderer.arr("fixedColumns")?.firstObj()
            ?.obj("musicResponsiveListItemFixedColumnRenderer")
            ?.obj("text")?.runsText()

        val thumb = renderer.obj("thumbnail")
            ?.obj("musicThumbnailRenderer")
            ?.obj("thumbnail")
            ?.bestThumbnailUrl()
            .orEmpty()

        val col0Watch = col0Runs?.firstObj()?.obj("navigationEndpoint")?.obj("watchEndpoint")
        val overlayWatch = renderer.obj("overlay")?.obj("musicItemThumbnailOverlayRenderer")
            ?.obj("content")?.obj("musicPlayButtonRenderer")
            ?.obj("playNavigationEndpoint")?.obj("watchEndpoint")

        val videoId = renderer.obj("playlistItemData")?.str("videoId")
            ?: col0Watch?.str("videoId")
            ?: overlayWatch?.str("videoId")

        val musicVideoType = col0Watch?.extractMusicVideoType()
            ?: overlayWatch?.extractMusicVideoType()

        val browseEndpoint = renderer.obj("navigationEndpoint")?.obj("browseEndpoint")
            ?: col0Runs?.firstObj()?.obj("navigationEndpoint")?.obj("browseEndpoint")
        val browseId = browseEndpoint?.str("browseId")
        val pageType = browseEndpoint
            ?.obj("browseEndpointContextSupportedConfigs")
            ?.obj("browseEndpointContextMusicConfig")
            ?.str("pageType")

        val type = when {
            defaultFilter == SearchFilter.SONGS && videoId != null -> BrowseItemType.SONG
            defaultFilter == SearchFilter.ALBUMS && browseId != null -> BrowseItemType.ALBUM
            defaultFilter == SearchFilter.ARTISTS && browseId != null -> BrowseItemType.ARTIST
            defaultFilter == SearchFilter.PLAYLISTS && browseId != null -> BrowseItemType.PLAYLIST
            else -> resolveItemType(pageType, videoId, browseId, subtitle, musicVideoType)
        }

        val artistId = if (type == BrowseItemType.ARTIST) {
            browseId
        } else {
            extractBrowseIdFromRuns(col1Runs, "MUSIC_PAGE_TYPE_ARTIST")
        }
        val albumId = if (type == BrowseItemType.ALBUM) {
            browseId
        } else {
            extractBrowseIdFromRuns(col1Runs, "MUSIC_PAGE_TYPE_ALBUM")
        }

        val durationMs = parseDurationTextToMs(fixedDuration).takeIf { it > 0L }
            ?: extractDurationFromSubtitle(subtitle)

        return BrowseItem(
            id = videoId ?: browseId ?: title,
            title = title,
            subtitle = subtitle,
            thumbnailUrl = thumb,
            type = type,
            videoId = videoId,
            browseId = browseId,
            artistId = artistId,
            albumId = albumId,
            durationMs = durationMs,
            isExplicit = hasExplicitBadge(renderer.arr("badges")),
            musicVideoType = musicVideoType
        )
    }

    private fun parseListItemAsTrack(
        renderer: JsonObject,
        fallbackArtist: String,
        fallbackArtistId: String? = null,
        fallbackAlbum: String? = null,
        fallbackAlbumId: String? = null,
        fallbackThumb: String = ""
    ): Track? {
        val flexCols = renderer.arr("flexColumns") ?: return null
        val col0Runs = flexCols.getOrNull(0)?.asObjOrNull()
            ?.obj("musicResponsiveListItemFlexColumnRenderer")
            ?.obj("text")?.arr("runs")
        val title = col0Runs?.runsText().orEmpty()
        if (title.isBlank()) return null

        val col0Watch = col0Runs?.firstObj()?.obj("navigationEndpoint")?.obj("watchEndpoint")
        val overlayWatch = renderer.obj("overlay")?.obj("musicItemThumbnailOverlayRenderer")
            ?.obj("content")?.obj("musicPlayButtonRenderer")
            ?.obj("playNavigationEndpoint")?.obj("watchEndpoint")

        val videoId = renderer.obj("playlistItemData")?.str("videoId")
            ?: col0Watch?.str("videoId")
            ?: overlayWatch?.str("videoId")
            ?: return null

        val musicVideoType = col0Watch?.extractMusicVideoType()
            ?: overlayWatch?.extractMusicVideoType()

        val col1Runs = flexCols.getOrNull(1)?.asObjOrNull()
            ?.obj("musicResponsiveListItemFlexColumnRenderer")
            ?.obj("text")?.arr("runs")
        val col2Runs = flexCols.getOrNull(2)?.asObjOrNull()
            ?.obj("musicResponsiveListItemFlexColumnRenderer")
            ?.obj("text")?.arr("runs")

        val parsedArtist = extractArtistsFromRuns(col1Runs)
            .ifBlank {
                col1Runs?.runsText()?.split("•")
                    ?.map { it.trim() }
                    ?.firstOrNull { it.isNotBlank() && !it.endsWith("plays", true) && !it.matches(Regex("\\d+:\\d+")) }
                    .orEmpty()
            }
            .ifBlank { fallbackArtist }

        val artistId = extractBrowseIdFromRuns(col1Runs, "MUSIC_PAGE_TYPE_ARTIST") ?: fallbackArtistId

        val albumFromRuns = (col2Runs ?: col1Runs)?.firstOrNull {
            it.asObjOrNull()?.obj("navigationEndpoint")?.obj("browseEndpoint")
                ?.obj("browseEndpointContextSupportedConfigs")
                ?.obj("browseEndpointContextMusicConfig")
                ?.str("pageType") == "MUSIC_PAGE_TYPE_ALBUM"
        }?.asObjOrNull()

        val album = albumFromRuns?.str("text") ?: fallbackAlbum
        val albumId = albumFromRuns?.obj("navigationEndpoint")?.obj("browseEndpoint")?.str("browseId")
            ?: fallbackAlbumId

        val fixedDuration = renderer.arr("fixedColumns")?.firstObj()
            ?.obj("musicResponsiveListItemFixedColumnRenderer")
            ?.obj("text")?.runsText()
        val durationMs = parseDurationTextToMs(fixedDuration).takeIf { it > 0L }
            ?: extractDurationFromSubtitle(col1Runs?.runsText().orEmpty())

        val thumb = renderer.obj("thumbnail")
            ?.obj("musicThumbnailRenderer")
            ?.obj("thumbnail")
            ?.bestThumbnailUrl()
            ?.takeIf { it.isNotBlank() }
            ?: fallbackThumb

        return Track(
            id = videoId,
            title = title,
            artist = parsedArtist,
            artistId = artistId,
            album = album,
            albumId = albumId,
            durationMs = durationMs,
            thumbnailUrl = thumb,
            isExplicit = hasExplicitBadge(renderer.arr("badges")),
            ytVideoId = videoId,
            musicVideoType = musicVideoType
        )
    }

    // ======================== HELPERS ========================

    private fun JsonObject.extractMusicVideoType(): String? =
        obj("watchEndpointMusicSupportedConfigs")
            ?.obj("watchEndpointMusicConfig")
            ?.str("musicVideoType")

    private fun resolveItemType(
        pageType: String?,
        videoId: String?,
        browseId: String?,
        subtitle: String,
        musicVideoType: String?
    ): BrowseItemType {
        return when {
            pageType == "MUSIC_PAGE_TYPE_ARTIST" || pageType == "MUSIC_PAGE_TYPE_USER_CHANNEL" ->
                BrowseItemType.ARTIST
            pageType == "MUSIC_PAGE_TYPE_ALBUM" || browseId?.startsWith("MPREb_") == true ->
                BrowseItemType.ALBUM
            pageType == "MUSIC_PAGE_TYPE_PLAYLIST" || browseId?.startsWith("VL") == true || browseId?.startsWith("RDCLAK") == true ->
                BrowseItemType.PLAYLIST
            musicVideoType == "MUSIC_VIDEO_TYPE_OMV" || musicVideoType == "MUSIC_VIDEO_TYPE_UGC" ->
                BrowseItemType.VIDEO
            videoId != null && subtitle.startsWith("Video", ignoreCase = true) ->
                BrowseItemType.VIDEO
            videoId != null ->
                BrowseItemType.SONG
            browseId?.startsWith("UC") == true ->
                BrowseItemType.ARTIST
            else ->
                BrowseItemType.PLAYLIST
        }
    }

    private fun extractArtistsFromRuns(runs: JsonArray?): String {
        if (runs == null) return ""
        val artists = mutableListOf<String>()
        for (el in runs) {
            val obj = el.asObjOrNull() ?: continue
            val pageType = obj.obj("navigationEndpoint")
                ?.obj("browseEndpoint")
                ?.obj("browseEndpointContextSupportedConfigs")
                ?.obj("browseEndpointContextMusicConfig")
                ?.str("pageType")
            if (pageType == "MUSIC_PAGE_TYPE_ARTIST" || pageType == "MUSIC_PAGE_TYPE_USER_CHANNEL") {
                obj.str("text")?.takeIf { it.isNotBlank() }?.let(artists::add)
            }
        }
        return artists.joinToString(", ")
    }

    private fun extractBrowseIdFromRuns(runs: JsonArray?, targetPageType: String): String? {
        if (runs == null) return null
        for (el in runs) {
            val obj = el.asObjOrNull() ?: continue
            val browse = obj.obj("navigationEndpoint")?.obj("browseEndpoint") ?: continue
            val pt = browse.obj("browseEndpointContextSupportedConfigs")
                ?.obj("browseEndpointContextMusicConfig")
                ?.str("pageType")
            if (pt == targetPageType) {
                return browse.str("browseId")
            }
        }
        return null
    }

    private fun extractDurationFromSubtitle(subtitle: String): Long {
        val match = Regex("""\b(\d{1,2}:\d{2}(?::\d{2})?)\b""").findAll(subtitle).lastOrNull()
        return parseDurationTextToMs(match?.groupValues?.getOrNull(1))
    }

    private fun hasExplicitBadge(badges: JsonArray?): Boolean {
        if (badges == null) return false
        for (el in badges) {
            val iconType = el.asObjOrNull()
                ?.obj("musicInlineBadgeRenderer")
                ?.obj("icon")
                ?.str("iconType")
            if (iconType == "MUSIC_EXPLICIT_BADGE") return true
        }
        return false
    }

    private fun JsonObject.obj(key: String): JsonObject? =
        get(key)?.takeIf { it.isJsonObject }?.asJsonObject

    private fun JsonObject.arr(key: String): JsonArray? =
        get(key)?.takeIf { it.isJsonArray }?.asJsonArray

    private fun JsonObject.str(key: String): String? =
        get(key)?.takeIf { it.isJsonPrimitive }?.asString

    private fun JsonElement.asObjOrNull(): JsonObject? =
        if (isJsonObject) asJsonObject else null

    private fun JsonArray.firstObj(): JsonObject? =
        if (size() > 0) get(0).asObjOrNull() else null

    private fun JsonArray.getOrNull(index: Int): JsonElement? =
        if (index in 0 until size()) get(index) else null

    private fun JsonArray.runsText(): String {
        val sb = StringBuilder()
        for (el in this) {
            el.asObjOrNull()?.str("text")?.let(sb::append)
        }
        return sb.toString().trim()
    }

    private fun JsonObject.runsText(): String =
        arr("runs")?.runsText() ?: str("simpleText").orEmpty()

    private fun JsonObject.bestThumbnailUrl(): String {
        val thumbs = arr("thumbnails") ?: return ""
        var bestUrl = ""
        var bestWidth = -1
        for (el in thumbs) {
            val t = el.asObjOrNull() ?: continue
            val url = t.str("url") ?: continue
            val w = t.get("width")?.asInt ?: 0
            if (w >= bestWidth) {
                bestWidth = w
                bestUrl = url
            }
        }
        return bestUrl
    }
}
