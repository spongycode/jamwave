package com.spongycode.jamwave.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.schabi.newpipe.extractor.InfoItem
import org.schabi.newpipe.extractor.MediaFormat
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.localization.Localization
import org.schabi.newpipe.extractor.playlist.PlaylistInfo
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
}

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
