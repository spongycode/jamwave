package com.spongycode.jamwave.data

import com.spongycode.jamwave.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import okhttp3.Request
import org.schabi.newpipe.extractor.InfoItem
import org.schabi.newpipe.extractor.MediaFormat
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.Page
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.localization.Localization
import org.schabi.newpipe.extractor.playlist.PlaylistInfo
import org.schabi.newpipe.extractor.playlist.PlaylistInfoItem
import org.schabi.newpipe.extractor.search.SearchInfo
import org.schabi.newpipe.extractor.services.youtube.linkHandler.YoutubeSearchQueryHandlerFactory
import org.schabi.newpipe.extractor.stream.AudioStream
import org.schabi.newpipe.extractor.stream.DeliveryMethod
import org.schabi.newpipe.extractor.stream.StreamInfo
import org.schabi.newpipe.extractor.stream.StreamInfoItem
import org.schabi.newpipe.extractor.stream.SubtitlesStream
import java.net.URI
import java.util.concurrent.ConcurrentHashMap

enum class SearchFilter(val label: String) {
    SONGS("Songs"),
    VIDEOS("Videos"),

    /** YouTube playlist search: results are [PlaylistSearchResult]s, not tracks. */
    PLAYLISTS("Playlists"),
}

/** One playlist from a YouTube playlist search. [trackCount] is null when YouTube doesn't say. */
data class PlaylistSearchResult(
    val playlistId: String,
    val title: String,
    val uploader: String,
    val thumbnailUrl: String,
    val trackCount: Int?,
    val url: String,
)

@Serializable
private data class WebPlaylistResponse(val playlist: WebPlaylist? = null)

@Serializable
private data class WebPlaylist(
    val title: String = "",
    val author: String = "",
    val thumbnailUrl: String = "",
    val truncated: Boolean = false,
    val tracks: List<TrackDto> = emptyList(),
)

/** A playlist fetched from YouTube for previewing / importing into a room. */
data class ImportedPlaylist(
    val playlistId: String,
    val title: String,
    val uploader: String,
    val thumbnailUrl: String,
    val tracks: List<TrackDto>,
    /** True when the playlist has more playable items than [YouTubeAudioRepository.MAX_PLAYLIST_TRACKS]. */
    val truncated: Boolean,
    val sourceUrl: String,
)

data class ResolvedAudio(
    val videoId: String,
    val streamUrl: String,
    val itag: Int,
    val expiresAtMs: Long,
    val subtitleUrl: String? = null,
)

/**
 * Resolves YouTube searches, radio mix suggestions, and deterministic progressive audio streams
 * via NewPipeExtractor. Kept isolated from SyncEngine so alternative backends can plug in easily.
 */
object YouTubeAudioRepository {

    // Pin exact format priority so devices across countries decode the same audio container/frames.
    private val PREFERRED_ITAGS = listOf(140, 251, 250, 139, 249)
    private const val STREAM_CACHE_TTL_MS = 4 * 60 * 60 * 1000L
    private const val SUGGESTION_MIN_DURATION_SEC = 35L
    private const val SUGGESTION_MAX_DURATION_SEC = 900L

    private val streamCache = ConcurrentHashMap<String, ResolvedAudio>()
    private val searchCache = LruSearchCache<List<TrackDto>>(maxEntries = 25)
    private val suggestionsCache = LruSearchCache<List<TrackDto>>(maxEntries = 30)
    private val streamRelatedCache = LruSearchCache<List<TrackDto>>(maxEntries = 30)
    private val playlistCache = LruSearchCache<ImportedPlaylist>(maxEntries = 10)
    private val playlistSearchCache = LruSearchCache<List<PlaylistSearchResult>>(maxEntries = 25)

    const val MAX_PLAYLIST_TRACKS = 200
    const val MAX_PLAYLIST_SEARCH_RESULTS = 20
    private const val MAX_PLAYLIST_PAGES = 20

    @Volatile
    private var initialized = false

    fun init() {
        if (initialized) return
        synchronized(this) {
            if (!initialized) {
                NewPipe.init(OkHttpDownloader.instance, Localization("IN", "en"))
                initialized = true
            }
        }
    }

    fun getCachedSearch(query: String, filter: SearchFilter = SearchFilter.SONGS): List<TrackDto>? =
        searchCache.get("${filter.name}:$query")

    fun getCachedSuggestions(
        seedVideoId: String,
        excludeVideoIds: Set<String> = emptySet(),
    ): List<TrackDto>? {
        val raw = suggestionsCache.get(seedVideoId) ?: return null
        return filterSuggestedTracks(raw, seedVideoId, excludeVideoIds)
    }

    suspend fun searchTracks(
        query: String,
        filter: SearchFilter = SearchFilter.SONGS,
    ): List<TrackDto> = withContext(Dispatchers.IO) {
        init()
        val trimmed = query.trim()
        if (trimmed.length < 2) return@withContext emptyList()
        val cacheKey = "${filter.name}:$trimmed"
        searchCache.get(cacheKey)?.let { return@withContext it }

        val youtube = ServiceList.YouTube
        val queryHandler = when (filter) {
            SearchFilter.SONGS -> youtube.searchQHFactory.fromQuery(
                trimmed,
                listOf(YoutubeSearchQueryHandlerFactory.MUSIC_SONGS),
                "",
            )
            SearchFilter.VIDEOS -> youtube.searchQHFactory.fromQuery(trimmed)
            SearchFilter.PLAYLISTS -> throw IllegalArgumentException("Use searchPlaylists for playlist search")
        }
        val searchInfo = SearchInfo.getInfo(youtube, queryHandler)
        val defaultArtist = if (filter == SearchFilter.SONGS) "YouTube Music" else "YouTube"

        val tracks = searchInfo.relatedItems
            .filterIsInstance<StreamInfoItem>()
            .filter { it.duration > 0 }
            .take(20)
            .mapNotNull { item -> toTrackDto(item, defaultArtist = defaultArtist) }
        searchCache.put(cacheKey, tracks)
        tracks
    }

    fun getCachedPlaylistSearch(query: String): List<PlaylistSearchResult>? =
        playlistSearchCache.get(query.trim())

    /**
     * Searches YouTube for playlists. Tries YouTube Music's playlist filter first and falls back to
     * the regular YouTube playlist filter when that throws (e.g. music.youtube.com unreachable) or
     * finds nothing.
     */
    suspend fun searchPlaylists(query: String): List<PlaylistSearchResult> = withContext(Dispatchers.IO) {
        init()
        val trimmed = query.trim()
        if (trimmed.length < 2) return@withContext emptyList()
        playlistSearchCache.get(trimmed)?.let { return@withContext it }

        val music = runCatching {
            runPlaylistSearch(trimmed, YoutubeSearchQueryHandlerFactory.MUSIC_PLAYLISTS)
        }.getOrDefault(emptyList())
        val results = music.ifEmpty {
            runPlaylistSearch(trimmed, YoutubeSearchQueryHandlerFactory.PLAYLISTS)
        }
        playlistSearchCache.put(trimmed, results)
        results
    }

    private fun runPlaylistSearch(query: String, contentFilter: String): List<PlaylistSearchResult> {
        val youtube = ServiceList.YouTube
        val handler = youtube.searchQHFactory.fromQuery(query, listOf(contentFilter), "")
        return mapPlaylistSearchItems(SearchInfo.getInfo(youtube, handler).relatedItems)
    }

    /** Keeps playlist items with a parseable url, de-duplicated by id, capped at [MAX_PLAYLIST_SEARCH_RESULTS]. */
    internal fun mapPlaylistSearchItems(items: List<InfoItem>): List<PlaylistSearchResult> {
        val seen = HashSet<String>()
        return items.asSequence()
            .filterIsInstance<PlaylistInfoItem>()
            .mapNotNull { item ->
                toPlaylistSearchResult(
                    url = item.url,
                    name = item.name,
                    uploaderName = item.uploaderName,
                    thumbnailUrl = item.thumbnails.lastOrNull()?.url,
                    streamCount = item.streamCount,
                )
            }
            .filter { seen.add(it.playlistId) }
            .take(MAX_PLAYLIST_SEARCH_RESULTS)
            .toList()
    }

    internal fun toPlaylistSearchResult(
        url: String?,
        name: String?,
        uploaderName: String?,
        thumbnailUrl: String?,
        streamCount: Long,
    ): PlaylistSearchResult? {
        val link = PlaylistLinkParser.parse(url) ?: return null
        return PlaylistSearchResult(
            playlistId = link.playlistId,
            title = name?.takeIf { it.isNotBlank() } ?: "YouTube playlist",
            uploader = cleanArtistName(uploaderName).orEmpty(),
            thumbnailUrl = thumbnailUrl.orEmpty(),
            trackCount = normalizeStreamCount(streamCount),
            url = url.orEmpty().trim(),
        )
    }

    /** NewPipe uses negative stream counts for unknown / infinite / "more than 100". */
    internal fun normalizeStreamCount(streamCount: Long): Int? =
        if (streamCount < 0) null else streamCount.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()

    suspend fun fetchSuggestions(
        seedVideoId: String,
        excludeVideoIds: Set<String> = emptySet(),
    ): List<TrackDto> = withContext(Dispatchers.IO) {
        val cleanSeed = seedVideoId.trim()
        if (cleanSeed.isEmpty()) return@withContext emptyList()
        init()

        suggestionsCache.get(cleanSeed)?.let { cached ->
            return@withContext filterSuggestedTracks(cached, cleanSeed, excludeVideoIds)
        }

        // Try YouTube Music's song-radio Mix first for cohesive music-only recommendations,
        // falling back to standard auto-mix and watch-page related items.
        for (mixUrl in buildMixPlaylistUrls(cleanSeed)) {
            val mixTracks = runCatching {
                val mixInfo = PlaylistInfo.getInfo(ServiceList.YouTube, mixUrl)
                normalizeSuggestionItems(mixInfo.relatedItems, cleanSeed)
            }.getOrDefault(emptyList())
            if (mixTracks.size >= 3) {
                suggestionsCache.put(cleanSeed, mixTracks)
                return@withContext filterSuggestedTracks(mixTracks, cleanSeed, excludeVideoIds)
            }
        }

        val relatedTracks = streamRelatedCache.get(cleanSeed) ?: runCatching {
            val info = StreamInfo.getInfo("https://www.youtube.com/watch?v=$cleanSeed")
            normalizeSuggestionItems(info.relatedItems, cleanSeed)
        }.getOrDefault(emptyList())

        if (relatedTracks.isNotEmpty()) {
            suggestionsCache.put(cleanSeed, relatedTracks)
        }
        filterSuggestedTracks(relatedTracks, cleanSeed, excludeVideoIds)
    }

    fun getCachedPlaylist(link: PlaylistLink): ImportedPlaylist? = playlistCache.get(link.fetchUrl)

    /**
     * Fetches a playlist (or mix) on device, following continuation pages until
     * [MAX_PLAYLIST_TRACKS] playable tracks or the end of the list.
     */
    suspend fun fetchPlaylist(link: PlaylistLink): ImportedPlaylist = withContext(Dispatchers.IO) {
        init()
        playlistCache.get(link.fetchUrl)?.let { return@withContext it }

        // NewPipe can only open a mix around a seed video. Mixes without one (artist mixes like
        // RDEM..., or a bare RD id) come from the web player's playlist API instead.
        if (link.playlistId.startsWith("RD") && !link.fetchUrl.contains("v=")) {
            return@withContext fetchMixFromWebApi(link).also { playlistCache.put(link.fetchUrl, it) }
        }

        val youtube = ServiceList.YouTube
        val info = PlaylistInfo.getInfo(youtube, link.fetchUrl)
        val tracks = ArrayList<TrackDto>(MAX_PLAYLIST_TRACKS)
        val seen = HashSet<String>()
        var hasMore = appendPlaylistItems(info.relatedItems, tracks, seen)
        var nextPage = info.nextPage
        var pages = 0
        while (!hasMore && Page.isValid(nextPage) && pages < MAX_PLAYLIST_PAGES) {
            val page = PlaylistInfo.getMoreItems(youtube, link.fetchUrl, nextPage)
            hasMore = appendPlaylistItems(page.items, tracks, seen)
            nextPage = page.nextPage
            pages++
        }
        // Stopped at the track or page cap with more pages left: there may be more (mixes never end).
        val truncated = hasMore || Page.isValid(nextPage)
        // Mix extractors derive the cover from the list id, which breaks for RDCLAK.. albums.
        val playlistThumb = if (link.playlistId.startsWith("RD")) null else info.thumbnails.lastOrNull()?.url

        val playlist = ImportedPlaylist(
            playlistId = link.playlistId,
            title = info.name?.takeIf { it.isNotBlank() } ?: "YouTube playlist",
            uploader = cleanArtistName(info.uploaderName).orEmpty(),
            thumbnailUrl = playlistThumb
                ?: tracks.firstOrNull()?.thumbnailUrl
                ?: "",
            tracks = tracks,
            truncated = truncated,
            sourceUrl = PlaylistLinkParser.canonicalUrl(link.playlistId),
        )
        playlistCache.put(link.fetchUrl, playlist)
        playlist
    }

    private fun fetchMixFromWebApi(link: PlaylistLink): ImportedPlaylist {
        val url = "${BuildConfig.DEFAULT_WEB_URL.trimEnd('/')}/api/playlist/${link.playlistId}"
        val request = Request.Builder().url(url).get().build()
        val body = OkHttpDownloader.sharedHttpClient.newCall(request).execute().use { res ->
            if (!res.isSuccessful) throw IllegalStateException("Playlist API returned HTTP ${res.code}")
            res.body?.string().orEmpty()
        }
        val web = protocolJson.decodeFromString(WebPlaylistResponse.serializer(), body).playlist
            ?: throw IllegalStateException("Playlist API returned no playlist")
        val tracks = web.tracks
            .filter { it.videoId.isNotBlank() && it.title.isNotBlank() }
            .take(MAX_PLAYLIST_TRACKS)
        if (tracks.isEmpty()) throw IllegalStateException("Mix has no playable tracks")
        return ImportedPlaylist(
            playlistId = link.playlistId,
            title = web.title.ifBlank { "YouTube Mix" },
            uploader = web.author,
            thumbnailUrl = web.thumbnailUrl.ifBlank { tracks.first().thumbnailUrl },
            tracks = tracks,
            truncated = web.truncated,
            sourceUrl = PlaylistLinkParser.canonicalUrl(link.playlistId),
        )
    }

    /** Appends playable items; returns true once the cap is hit with items left over. */
    private fun appendPlaylistItems(
        items: List<InfoItem>,
        into: MutableList<TrackDto>,
        seen: MutableSet<String>,
    ): Boolean {
        for (item in items) {
            if (item !is StreamInfoItem || item.duration <= 0) continue
            val track = toTrackDto(item, defaultArtist = "YouTube")?.let {
                it.copy(artist = cleanArtistName(it.artist) ?: "YouTube")
            } ?: continue
            if (!seen.add(track.videoId)) continue
            if (into.size >= MAX_PLAYLIST_TRACKS) return true
            into.add(track)
        }
        return false
    }

    /** Strips YouTube's auto-generated " - Topic" channel suffix from artist names. */
    internal fun cleanArtistName(raw: String?): String? =
        raw?.replace(Regex("\\s*-\\s*Topic$", RegexOption.IGNORE_CASE), "")?.trim()?.takeIf { it.isNotEmpty() }

    fun getCachedSubtitleUrl(videoId: String): String? = streamCache[videoId]?.subtitleUrl

    suspend fun resolveAudioStream(videoId: String): ResolvedAudio = withContext(Dispatchers.IO) {
        init()
        val now = System.currentTimeMillis()
        streamCache[videoId]?.let { cached ->
            if (now < cached.expiresAtMs) return@withContext cached
        }

        val info = StreamInfo.getInfo("https://www.youtube.com/watch?v=$videoId")
        val selected = selectBestProgressiveAudio(info.audioStreams)
            ?: throw IllegalStateException("No progressive audio stream available for $videoId")

        val relatedFallback = normalizeSuggestionItems(info.relatedItems, videoId)
        if (relatedFallback.isNotEmpty()) {
            streamRelatedCache.put(videoId, relatedFallback)
        }

        val resolved = ResolvedAudio(
            videoId = videoId,
            streamUrl = selected.content,
            itag = selected.itagItem?.id ?: -1,
            expiresAtMs = now + STREAM_CACHE_TTL_MS,
            subtitleUrl = selectBestHumanSubtitleUrl(info.subtitles),
        )
        streamCache[videoId] = resolved
        resolved
    }

    internal fun buildMixPlaylistUrls(seedVideoId: String): List<String> = listOf(
        "https://www.youtube.com/watch?v=$seedVideoId&list=RDAMVM$seedVideoId",
        "https://www.youtube.com/watch?v=$seedVideoId&list=RD$seedVideoId",
    )

    internal fun filterSuggestedTracks(
        tracks: List<TrackDto>,
        seedVideoId: String,
        excludeVideoIds: Set<String> = emptySet(),
    ): List<TrackDto> {
        val seen = HashSet<String>(excludeVideoIds.size + 1).apply {
            addAll(excludeVideoIds)
            add(seedVideoId)
        }
        val filtered = ArrayList<TrackDto>(tracks.size)
        for (track in tracks) {
            if (track.videoId.isBlank() || track.title.isBlank()) continue
            if (!seen.add(track.videoId)) continue
            filtered.add(track)
        }
        return filtered
    }

    private fun normalizeSuggestionItems(
        items: List<InfoItem>,
        seedVideoId: String,
    ): List<TrackDto> {
        val raw = items
            .filterIsInstance<StreamInfoItem>()
            .filter { it.duration in SUGGESTION_MIN_DURATION_SEC..SUGGESTION_MAX_DURATION_SEC }
            .mapNotNull { item ->
                toTrackDto(item, defaultArtist = "YouTube Music", addedBy = "Autoplay")
            }
            .take(25)
        return filterSuggestedTracks(raw, seedVideoId)
    }

    private fun toTrackDto(
        item: StreamInfoItem,
        defaultArtist: String,
        addedBy: String = "",
    ): TrackDto? {
        val videoId = extractVideoId(item.url) ?: return null
        return TrackDto(
            videoId = videoId,
            title = item.name?.takeIf { it.isNotBlank() } ?: "Untitled",
            artist = item.uploaderName?.takeIf { it.isNotBlank() } ?: defaultArtist,
            durationMs = item.duration * 1000L,
            thumbnailUrl = item.thumbnails.lastOrNull()?.url
                ?: item.thumbnails.firstOrNull()?.url
                ?: "https://i.ytimg.com/vi/$videoId/hqdefault.jpg",
            addedBy = addedBy,
        )
    }

    private fun selectBestHumanSubtitleUrl(subtitles: List<SubtitlesStream>): String? {
        val candidates = subtitles.filter {
            !it.isAutoGenerated &&
                it.isUrl &&
                it.content.startsWith("http") &&
                (it.format == MediaFormat.VTT || it.format == MediaFormat.SRT)
        }
        if (candidates.isEmpty()) return null

        val preferredLangs = listOf("en", "hi", "pa")
        for (lang in preferredLangs) {
            val byLang = candidates.filter { it.languageTag.startsWith(lang, ignoreCase = true) }
            byLang.firstOrNull { it.format == MediaFormat.VTT }?.let { return it.content }
            byLang.firstOrNull()?.let { return it.content }
        }
        return (candidates.firstOrNull { it.format == MediaFormat.VTT } ?: candidates.first()).content
    }

    fun invalidate(videoId: String) {
        streamCache.remove(videoId)
    }

    private fun selectBestProgressiveAudio(streams: List<AudioStream>): AudioStream? {
        val progressive = streams.filter {
            it.deliveryMethod == DeliveryMethod.PROGRESSIVE_HTTP && it.content.startsWith("http")
        }
        if (progressive.isEmpty()) return null

        for (targetItag in PREFERRED_ITAGS) {
            progressive.firstOrNull { it.itagItem?.id == targetItag }?.let { return it }
        }
        return progressive.maxByOrNull { it.averageBitrate }
    }

    internal fun extractVideoId(url: String?): String? {
        if (url.isNullOrBlank()) return null
        val uri = runCatching { URI(url) }.getOrNull() ?: return null
        val query = uri.rawQuery
        if (!query.isNullOrBlank()) {
            for (pair in query.split('&')) {
                val eqIdx = pair.indexOf('=')
                if (eqIdx > 0 && pair.substring(0, eqIdx) == "v") {
                    val value = pair.substring(eqIdx + 1).trim()
                    if (value.isNotEmpty()) return value
                }
            }
        }
        val host = uri.host.orEmpty()
        val segments = uri.path.orEmpty().split('/').filter { it.isNotEmpty() }
        return if (host.contains("youtu.be") && segments.isNotEmpty()) {
            segments.last()
        } else {
            null
        }
    }
}
