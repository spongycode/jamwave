package com.spongycode.jamwave.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.Json
import okhttp3.Request
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs
import kotlin.math.roundToInt

data class LyricLine(
    val timeMs: Long,
    val text: String,
)

enum class LyricsSource(val label: String) {
    LRCLIB("LRCLIB"),
    YOUTUBE_CAPTIONS("YouTube"),
}

data class LyricsData(
    val lines: List<LyricLine> = emptyList(),
    val plainText: String? = null,
    val isSynced: Boolean = false,
    val hasDurationMismatch: Boolean = false,
    val mismatchSeconds: Int = 0,
    val source: LyricsSource = LyricsSource.LRCLIB,
    val matchedTitle: String = "",
)

@Serializable
internal data class LrcLibCandidateDto(
    val id: Long? = null,
    val trackName: String? = null,
    val artistName: String? = null,
    val duration: Double? = null,
    val syncedLyrics: String? = null,
    val plainLyrics: String? = null,
)

/**
 * Fetches and parses time-synced lyrics from LRCLIB with duration-aware matching,
 * falling back to creator-authored YouTube captions when music video intros differ.
 */
object LyricsRepository {

    private const val TIGHT_DURATION_TOLERANCE_SEC = 5.0
    private const val USABLE_SYNC_TOLERANCE_SEC = 25.0

    private val lyricsJson = Json {
        ignoreUnknownKeys = true
        coerceInputValues = true
        isLenient = true
    }

    private val lyricsCache = ConcurrentHashMap<String, LyricsData>()

    fun getCached(videoId: String): LyricsData? = lyricsCache[videoId]

    suspend fun fetchLyrics(
        track: TrackDto,
        subtitleUrlProvider: () -> String? = { null },
    ): LyricsData? =
        withContext(Dispatchers.IO) {
            lyricsCache[track.videoId]?.let { return@withContext it }

            val primaryQuery = buildSearchQuery(track.title, track.artist)
            var candidates = if (primaryQuery.isNotBlank()) searchLrcLib(primaryQuery) else emptyList()
            if (candidates.isEmpty()) {
                val fallbackQuery = buildFallbackQuery(track.title, track.artist)
                if (fallbackQuery.isNotBlank() && fallbackQuery != primaryQuery) {
                    candidates = searchLrcLib(fallbackQuery)
                }
            }
            val lrcMatch = selectBestCandidate(
                candidates = candidates,
                trackDurationMs = track.durationMs,
                artistHint = cleanArtistHint(track.artist),
            )

            // Prefer exact-duration LRCLIB lyrics first; if the video has an intro/cut mismatch,
            // check creator-authored YouTube captions anchored directly to this videoId.
            val resolved = if (lrcMatch != null && lrcMatch.isSynced && !lrcMatch.hasDurationMismatch) {
                lrcMatch
            } else {
                val ytCaptions = subtitleUrlProvider()?.let { fetchAndParseCaptions(it, track.title) }
                ytCaptions ?: lrcMatch
            }

            if (resolved != null) {
                lyricsCache[track.videoId] = resolved
            }
            resolved
        }

    fun computeEffectivePositionMs(playerPositionMs: Long, lyricsOffsetMs: Long): Long =
        (playerPositionMs - lyricsOffsetMs).coerceAtLeast(0L)

    fun computeLineSeekPositionMs(lineTimeMs: Long, lyricsOffsetMs: Long): Long =
        (lineTimeMs + lyricsOffsetMs).coerceAtLeast(0L)

    internal fun buildSearchQuery(rawTitle: String, rawArtist: String): String {
        val cleanTitle = cleanYouTubeTitle(rawTitle)
        val cleanArtist = cleanArtistHint(rawArtist)
        val words = cleanTitle.split(Regex("\\s+")).filter { it.isNotBlank() }
        return if (words.size <= 2 && cleanArtist.isNotBlank() &&
            !cleanTitle.contains(cleanArtist, ignoreCase = true)
        ) {
            "$cleanTitle $cleanArtist"
        } else {
            cleanTitle
        }
    }

    internal fun buildFallbackQuery(rawTitle: String, rawArtist: String): String {
        val bareTitle = rawTitle
            .substringBefore("|")
            .replace(Regex("\\([^)]*\\)"), " ")
            .replace(Regex("\\[[^\\]]*\\]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
        val cleanArtist = cleanArtistHint(rawArtist)
        return listOf(bareTitle, cleanArtist)
            .filter { it.isNotBlank() }
            .joinToString(" ")
            .trim()
    }

    internal fun cleanYouTubeTitle(rawTitle: String): String {
        var title = rawTitle
            .substringBefore("|")
            .replace(Regex("\\([^)]*(official|video|audio|lyric|lyrics|hd|4k|full|visualizer|mv|song)[^)]*\\)", RegexOption.IGNORE_CASE), " ")
            .replace(Regex("\\[[^\\]]*(official|video|audio|lyric|lyrics|hd|4k|full|visualizer|mv|song)[^\\]]*\\]", RegexOption.IGNORE_CASE), " ")
            .replace(Regex("【[^】]*】"), " ")
            .replace(Regex("\\b(ft\\.|feat\\.)\\b", RegexOption.IGNORE_CASE), " ")
            .replace(Regex("\\s+-\\s*$"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
        // If stripping noise left an empty string, keep original trimmed before '|'.
        if (title.isBlank()) {
            title = rawTitle.substringBefore("|").trim()
        }
        return title
    }

    internal fun cleanArtistHint(rawArtist: String): String {
        val cleaned = rawArtist
            .replace(Regex("\\s*-\\s*Topic$", RegexOption.IGNORE_CASE), "")
            .replace(Regex("\\bVEVO\\b", RegexOption.IGNORE_CASE), "")
            .trim()
        val genericChannels = listOf(
            "sony music", "t-series", "zee music", "tips official", "yrf",
            "speed records", "white hill", "saregama", "youtube",
        )
        return if (genericChannels.any { cleaned.contains(it, ignoreCase = true) }) {
            ""
        } else {
            cleaned
        }
    }

    internal enum class LyricScript(val scoreBonus: Double) {
        LATIN(-2.0),
        DEVANAGARI(-1.0),
        OTHER(0.0),
    }

    internal fun detectDominantScript(text: String): LyricScript {
        var latinCount = 0
        var devanagariCount = 0
        var otherCount = 0
        var index = 0
        while (index < text.length) {
            val codePoint = text.codePointAt(index)
            index += Character.charCount(codePoint)
            if (!Character.isLetter(codePoint)) continue
            when (Character.UnicodeScript.of(codePoint)) {
                Character.UnicodeScript.LATIN -> latinCount++
                Character.UnicodeScript.DEVANAGARI -> devanagariCount++
                else -> otherCount++
            }
        }
        val total = latinCount + devanagariCount + otherCount
        if (total == 0) return LyricScript.OTHER
        return when {
            latinCount >= devanagariCount && latinCount >= otherCount -> LyricScript.LATIN
            devanagariCount >= otherCount -> LyricScript.DEVANAGARI
            else -> LyricScript.OTHER
        }
    }

    private fun artistMatchBonus(candidateArtist: String, artistHint: String): Double {
        if (artistHint.isBlank() || candidateArtist.isBlank()) return 0.0
        if (candidateArtist.contains(artistHint, ignoreCase = true)) return -3.0
        val hintParts = artistHint
            .split(Regex("[,;/&]|\\b(?:x|vs|feat\\.?|ft\\.?)\\b", RegexOption.IGNORE_CASE))
            .map { it.trim() }
            .filter { it.length >= 2 }
        if (hintParts.isEmpty()) return 0.0
        val matched = hintParts.count { candidateArtist.contains(it, ignoreCase = true) }
        return if (matched == 0) 0.0 else -3.0 * (matched.toDouble() / hintParts.size)
    }

    internal fun selectBestCandidate(
        candidates: List<LrcLibCandidateDto>,
        trackDurationMs: Long,
        artistHint: String,
    ): LyricsData? {
        if (candidates.isEmpty()) return null
        val targetSec = (trackDurationMs / 1000.0).coerceAtLeast(0.0)

        fun scoreCandidate(
            candidate: LrcLibCandidateDto,
            hasSynced: Boolean,
            lyricText: String,
        ): Double {
            val candDuration = candidate.duration ?: 0.0
            val durDiff = if (targetSec > 0 && candDuration > 0) {
                abs(candDuration - targetSec)
            } else {
                12.0
            }
            val artistBonus = artistMatchBonus(candidate.artistName.orEmpty(), artistHint)
            val syncedBonus = if (hasSynced) -50.0 else 0.0
            val scriptBonus = detectDominantScript(lyricText).scoreBonus
            return durDiff + artistBonus + syncedBonus + scriptBonus
        }

        val syncedCandidates = candidates.mapNotNull { c ->
            val parsed = c.syncedLyrics?.let(::parseLrc).orEmpty()
            if (parsed.isEmpty()) null else Triple(c, parsed, parsed.joinToString("\n") { it.text })
        }

        if (syncedCandidates.isNotEmpty()) {
            val (best, parsedLines, _) = syncedCandidates.minBy { (c, _, lyricText) ->
                scoreCandidate(c, hasSynced = true, lyricText = lyricText)
            }
            val bestDuration = best.duration ?: 0.0
            val diffSec = if (targetSec > 0 && bestDuration > 0) abs(bestDuration - targetSec) else 0.0
            val roundedDiff = diffSec.roundToInt()
            val titleLabel = "${best.trackName.orEmpty()} — ${best.artistName.orEmpty()}".trim(' ', '—')
            if (diffSec <= USABLE_SYNC_TOLERANCE_SEC) {
                return LyricsData(
                    lines = parsedLines,
                    plainText = best.plainLyrics?.trim()?.takeIf { it.isNotEmpty() }
                        ?: parsedLines.map { it.text }.filter { it.isNotBlank() }.joinToString("\n"),
                    isSynced = true,
                    hasDurationMismatch = diffSec > TIGHT_DURATION_TOLERANCE_SEC,
                    mismatchSeconds = roundedDiff,
                    source = LyricsSource.LRCLIB,
                    matchedTitle = titleLabel,
                )
            }
            // Huge duration gap (e.g. mashup / slowed / remix) -> show plain lyrics cleanly.
            val plain = best.plainLyrics?.trim()?.takeIf { it.isNotEmpty() }
                ?: parsedLines.map { it.text }.filter { it.isNotBlank() }.joinToString("\n")
            return LyricsData(
                lines = parsedLines,
                plainText = plain,
                isSynced = false,
                hasDurationMismatch = true,
                mismatchSeconds = roundedDiff,
                source = LyricsSource.LRCLIB,
                matchedTitle = titleLabel,
            )
        }

        val plainBest = candidates
            .filter { !it.plainLyrics.isNullOrBlank() }
            .minByOrNull { scoreCandidate(it, hasSynced = false, lyricText = it.plainLyrics.orEmpty()) }
            ?: return null

        return LyricsData(
            lines = emptyList(),
            plainText = plainBest.plainLyrics?.trim(),
            isSynced = false,
            hasDurationMismatch = false,
            source = LyricsSource.LRCLIB,
            matchedTitle = "${plainBest.trackName.orEmpty()} — ${plainBest.artistName.orEmpty()}".trim(' ', '—'),
        )
    }

    internal fun parseLrc(rawLrc: String): List<LyricLine> {
        val offsetTag = Regex("^\\[offset:([+-]?\\d+)\\]$", RegexOption.IGNORE_CASE)
        val timeTagRegex = Regex("\\[(\\d{1,2}):(\\d{2})(?:[.:](\\d{1,3}))?\\]")
        var lrcOffsetMs = 0L
        val rawEntries = mutableListOf<LyricLine>()

        for (rawLine in rawLrc.lines()) {
            val trimmed = rawLine.trim()
            if (trimmed.isEmpty()) continue
            offsetTag.matchEntire(trimmed)?.let {
                lrcOffsetMs = it.groupValues[1].toLongOrNull() ?: 0L
                continue
            }
            val matches = timeTagRegex.findAll(trimmed).toList()
            if (matches.isEmpty()) continue
            val text = timeTagRegex.replace(trimmed, "").trim()
            for (match in matches) {
                val min = match.groupValues[1].toLongOrNull() ?: continue
                val sec = match.groupValues[2].toLongOrNull() ?: continue
                val fracRaw = match.groupValues[3]
                val fracMs = when (fracRaw.length) {
                    0 -> 0L
                    1 -> fracRaw.toLong() * 100L
                    2 -> fracRaw.toLong() * 10L
                    else -> fracRaw.take(3).toLong()
                }
                val baseMs = min * 60_000L + sec * 1_000L + fracMs
                rawEntries.add(LyricLine(timeMs = baseMs, text = text))
            }
        }

        if (rawEntries.isEmpty()) return emptyList()
        return rawEntries
            .map { it.copy(timeMs = (it.timeMs - lrcOffsetMs).coerceAtLeast(0L)) }
            .sortedBy { it.timeMs }
            .fold(mutableListOf()) { acc, item ->
                // Collapse redundant adjacent blank lines during instrumental gaps.
                if (item.text.isBlank() && (acc.isEmpty() || acc.last().text.isBlank())) {
                    acc
                } else {
                    acc.apply { add(item) }
                }
            }
    }

    internal fun parseSubtitlesVttOrSrt(rawSubtitles: String): List<LyricLine> {
        val cueTimeRegex = Regex(
            "(?:(\\d{1,2}):)?(\\d{2}):(\\d{2})[.,](\\d{3})\\s*-->\\s*(?:(\\d{1,2}):)?(\\d{2}):(\\d{2})[.,](\\d{3})",
        )
        val htmlTagRegex = Regex("<[^>]+>")
        val lines = rawSubtitles.lines()
        val parsed = mutableListOf<LyricLine>()
        var i = 0
        while (i < lines.size) {
            val match = cueTimeRegex.find(lines[i])
            if (match == null) {
                i++
                continue
            }
            val hrs = match.groupValues[1].toLongOrNull() ?: 0L
            val min = match.groupValues[2].toLongOrNull() ?: 0L
            val sec = match.groupValues[3].toLongOrNull() ?: 0L
            val ms = match.groupValues[4].toLongOrNull() ?: 0L
            val startMs = hrs * 3_600_000L + min * 60_000L + sec * 1_000L + ms

            i++
            val textParts = mutableListOf<String>()
            while (i < lines.size && lines[i].isNotBlank() && cueTimeRegex.find(lines[i]) == null) {
                val cleaned = htmlTagRegex.replace(lines[i], "").trim()
                if (cleaned.isNotEmpty() && cleaned.toIntOrNull() == null) {
                    textParts.add(cleaned)
                }
                i++
            }
            val combined = textParts.joinToString(" ").replace(Regex("\\s+"), " ").trim()
            if (combined.isNotEmpty() && parsed.lastOrNull()?.text != combined) {
                parsed.add(LyricLine(timeMs = startMs, text = combined))
            }
        }
        return parsed
    }

    fun findActiveLineIndex(lines: List<LyricLine>, effectivePositionMs: Long): Int {
        if (lines.isEmpty() || effectivePositionMs < lines.first().timeMs) return -1
        var low = 0
        var high = lines.lastIndex
        var ans = -1
        while (low <= high) {
            val mid = (low + high) ushr 1
            if (lines[mid].timeMs <= effectivePositionMs) {
                ans = mid
                low = mid + 1
            } else {
                high = mid - 1
            }
        }
        return ans
    }

    internal fun decodeSearchResponse(body: String): List<LrcLibCandidateDto> {
        if (body.isBlank()) return emptyList()
        return lyricsJson.decodeFromString<List<LrcLibCandidateDto>>(body)
    }

    private fun searchLrcLib(query: String): List<LrcLibCandidateDto> {
        val encoded = URLEncoder.encode(query, "UTF-8")
        val request = Request.Builder()
            .url("https://lrclib.net/api/search?q=$encoded")
            .header("User-Agent", "JamWave/1.0 (https://github.com/spongycode)")
            .get()
            .build()
        return try {
            OkHttpDownloader.sharedHttpClient.newCall(request).execute().use { res ->
                if (!res.isSuccessful) return emptyList()
                decodeSearchResponse(res.body?.string().orEmpty())
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun fetchAndParseCaptions(url: String, title: String): LyricsData? {
        val request = Request.Builder().url(url).get().build()
        return try {
            OkHttpDownloader.sharedHttpClient.newCall(request).execute().use { res ->
                if (!res.isSuccessful) return null
                val raw = res.body?.string().orEmpty()
                val lines = parseSubtitlesVttOrSrt(raw)
                if (lines.isEmpty()) return null
                LyricsData(
                    lines = lines,
                    plainText = lines.joinToString("\n") { it.text },
                    isSynced = true,
                    hasDurationMismatch = false,
                    source = LyricsSource.YOUTUBE_CAPTIONS,
                    matchedTitle = cleanYouTubeTitle(title),
                )
            }
        } catch (_: Exception) {
            null
        }
    }
}
