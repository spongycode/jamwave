package com.spongycode.jamwave.data

import android.content.Context
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import java.io.File
import java.util.UUID

@Serializable
data class SavedPlaylist(
    val id: String,
    val name: String,
    val tracks: List<TrackDto>,
    val createdAt: Long,
    val updatedAt: Long,
    val sourceUrl: String? = null,
)

/** Raw persistence for the saved-playlists JSON blob; swapped for an in-memory fake in tests. */
interface PlaylistStorage {
    fun read(): String?
    fun write(json: String)
}

/** Stores the JSON in `filesDir/<fileName>`, written atomically via a temp file. */
class FilePlaylistStorage(
    context: Context,
    private val fileName: String = DEFAULT_FILE_NAME,
) : PlaylistStorage {
    private val file = File(context.applicationContext.filesDir, fileName)

    override fun read(): String? = runCatching { if (file.isFile) file.readText() else null }.getOrNull()

    override fun write(json: String) {
        val tmp = File(file.parentFile, "$fileName.tmp")
        tmp.writeText(json)
        if (!tmp.renameTo(file)) {
            file.writeText(json)
            tmp.delete()
        }
    }

    private companion object {
        const val DEFAULT_FILE_NAME = "saved_playlists.json"
    }
}

/**
 * On-device "My playlists" (no accounts). Newest first; at most [MAX_PLAYLISTS] playlists,
 * [MAX_TRACKS] tracks each, names up to [MAX_NAME_LENGTH] chars.
 */
class SavedPlaylistStore(
    private val storage: PlaylistStorage,
    private val nowMs: () -> Long = { System.currentTimeMillis() },
    private val newId: () -> String = { UUID.randomUUID().toString() },
) {
    private val serializer = ListSerializer(SavedPlaylist.serializer())
    private var cache: List<SavedPlaylist>? = null

    @Synchronized
    fun getAll(): List<SavedPlaylist> {
        cache?.let { return it }
        val loaded = storage.read()
            ?.let { raw -> runCatching { protocolJson.decodeFromString(serializer, raw) }.getOrNull() }
            .orEmpty()
            .sortedByDescending { it.updatedAt }
        cache = loaded
        return loaded
    }

    @Synchronized
    fun get(id: String): SavedPlaylist? = getAll().firstOrNull { it.id == id }

    @Synchronized
    fun findBySourceUrl(sourceUrl: String): SavedPlaylist? =
        getAll().firstOrNull { it.sourceUrl != null && it.sourceUrl == sourceUrl }

    /**
     * Saves a playlist. If [sourceUrl] matches an existing playlist, that one is updated
     * (name and tracks replaced) instead of creating a duplicate. When the store is full, a new
     * playlist is refused with [PlaylistLimitException] rather than silently dropping an old one.
     */
    @Synchronized
    fun save(name: String, tracks: List<TrackDto>, sourceUrl: String? = null): SavedPlaylist {
        val now = nowMs()
        val cleanName = cleanName(name)
        val cleanTracks = cleanTracks(tracks)
        val all = getAll()
        val existing = sourceUrl?.let { url -> all.firstOrNull { it.sourceUrl == url } }
        if (existing == null && all.size >= MAX_PLAYLISTS) throw PlaylistLimitException(MAX_PLAYLISTS)
        val saved = existing?.copy(name = cleanName, tracks = cleanTracks, updatedAt = now)
            ?: SavedPlaylist(
                id = newId(),
                name = cleanName,
                tracks = cleanTracks,
                createdAt = now,
                updatedAt = now,
                sourceUrl = sourceUrl,
            )
        val others = all.filterNot { it.id == saved.id }
        persist(listOf(saved) + others)
        return saved
    }

    @Synchronized
    fun rename(id: String, newName: String): SavedPlaylist? {
        val all = getAll()
        val target = all.firstOrNull { it.id == id } ?: return null
        val renamed = target.copy(name = cleanName(newName), updatedAt = nowMs())
        persist(listOf(renamed) + all.filterNot { it.id == id })
        return renamed
    }

    @Synchronized
    fun delete(id: String): Boolean {
        val all = getAll()
        if (all.none { it.id == id }) return false
        persist(all.filterNot { it.id == id })
        return true
    }

    private fun persist(list: List<SavedPlaylist>) {
        val sorted = list.sortedByDescending { it.updatedAt }
        cache = sorted
        storage.write(protocolJson.encodeToString(serializer, sorted))
    }

    private fun cleanName(raw: String): String =
        raw.trim().replace(Regex("\\s+"), " ").take(MAX_NAME_LENGTH).trim().ifEmpty { "Untitled playlist" }

    private fun cleanTracks(tracks: List<TrackDto>): List<TrackDto> =
        tracks
            .filter { it.videoId.isNotBlank() }
            .take(MAX_TRACKS)
            .map { it.copy(queueItemId = "", addedBy = "") }

    companion object {
        const val MAX_PLAYLISTS = 100
        const val MAX_TRACKS = 500
        const val MAX_NAME_LENGTH = 60
    }
}

class PlaylistLimitException(max: Int) :
    IllegalStateException("You can keep up to $max playlists; delete one first")

/**
 * On-device "Liked Songs" (newest first). Uses [PlaylistStorage] so it's unit-testable.
 */
class LikedSongsStore(private val storage: PlaylistStorage) {
    private val serializer = ListSerializer(TrackDto.serializer())
    private var cache: List<TrackDto>? = null

    @Synchronized
    fun getAll(): List<TrackDto> {
        cache?.let { return it }
        val loaded = storage.read()
            ?.let { raw -> runCatching { protocolJson.decodeFromString(serializer, raw) }.getOrNull() }
            .orEmpty()
            .filter { it.videoId.isNotBlank() }
        cache = loaded
        return loaded
    }

    @Synchronized
    fun isLiked(videoId: String): Boolean = getAll().any { it.videoId == videoId }

    @Synchronized
    fun toggle(track: TrackDto): Pair<Boolean, List<TrackDto>> {
        if (track.videoId.isBlank()) return false to getAll()
        val current = getAll()
        val exists = current.any { it.videoId == track.videoId }
        val clean = track.copy(queueItemId = "", addedBy = "")
        val next = if (exists) {
            current.filterNot { it.videoId == track.videoId }
        } else {
            (listOf(clean) + current).take(SavedPlaylistStore.MAX_TRACKS)
        }
        cache = next
        storage.write(protocolJson.encodeToString(serializer, next))
        return (!exists) to next
    }
}
