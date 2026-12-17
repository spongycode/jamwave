package com.spongycode.jamwave.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.assertThrows
import org.junit.Test

class SavedPlaylistStoreTest {

    private class MemoryStorage(var json: String? = null) : PlaylistStorage {
        var writes = 0
        override fun read(): String? = json
        override fun write(json: String) {
            this.json = json
            writes++
        }
    }

    private var clock = 1_000L
    private var idCounter = 0

    private fun store(storage: PlaylistStorage) = SavedPlaylistStore(
        storage = storage,
        nowMs = { clock },
        newId = { "id-${++idCounter}" },
    )

    private fun tracks(n: Int, prefix: String = "v") = (1..n).map {
        TrackDto(
            queueItemId = "q$it",
            videoId = "$prefix$it",
            title = "Song $it",
            artist = "Artist",
            durationMs = 180_000L,
            thumbnailUrl = "https://i.ytimg.com/vi/$prefix$it/hqdefault.jpg",
            addedBy = "Someone",
        )
    }

    @Test
    fun `save stores tracks in order newest first and strips queue fields`() {
        val s = store(MemoryStorage())
        s.save("First", tracks(3))
        clock += 10
        val second = s.save("Second", tracks(2, prefix = "w"))

        val all = s.getAll()
        assertEquals(listOf("Second", "First"), all.map { it.name })
        assertEquals(listOf("w1", "w2"), second.tracks.map { it.videoId })
        assertTrue(second.tracks.all { it.queueItemId.isEmpty() && it.addedBy.isEmpty() })
        assertEquals(clock, second.createdAt)
    }

    @Test
    fun `save with same sourceUrl updates instead of duplicating`() {
        val s = store(MemoryStorage())
        val url = "https://www.youtube.com/playlist?list=PLabc"
        val first = s.save("Road Trip", tracks(3), sourceUrl = url)
        s.save("Other", tracks(1, prefix = "o"))
        clock += 50
        val updated = s.save("Road Trip v2", tracks(5), sourceUrl = url)

        assertEquals(first.id, updated.id)
        assertEquals(first.createdAt, updated.createdAt)
        assertEquals(clock, updated.updatedAt)
        assertEquals(2, s.getAll().size)
        assertEquals("Road Trip v2", s.getAll().first().name)
        assertEquals(5, s.getAll().first().tracks.size)
        assertEquals(updated.id, s.findBySourceUrl(url)?.id)
    }

    @Test
    fun `rename and delete`() {
        val s = store(MemoryStorage())
        val a = s.save("A", tracks(1))
        clock += 1
        s.save("B", tracks(1))
        clock += 1

        assertEquals("Renamed", s.rename(a.id, "  Renamed  ")?.name)
        assertEquals("Renamed", s.getAll().first().name)
        assertNull(s.rename("missing", "x"))

        assertTrue(s.delete(a.id))
        assertFalse(s.delete(a.id))
        assertEquals(listOf("B"), s.getAll().map { it.name })
        assertNull(s.get(a.id))
    }

    @Test
    fun `enforces name, track, and playlist limits`() {
        val s = store(MemoryStorage())
        val longName = "x".repeat(100)
        val big = s.save(longName, tracks(SavedPlaylistStore.MAX_TRACKS + 40))
        assertEquals(SavedPlaylistStore.MAX_NAME_LENGTH, big.name.length)
        assertEquals(SavedPlaylistStore.MAX_TRACKS, big.tracks.size)
        assertEquals("Untitled playlist", s.save("   ", tracks(1)).name)

        // Already 2 saved above; fill up to the limit.
        repeat(SavedPlaylistStore.MAX_PLAYLISTS - 2) { i ->
            clock += 1
            s.save("P$i", tracks(1))
        }
        assertEquals(SavedPlaylistStore.MAX_PLAYLISTS, s.getAll().size)
        // Full: a new playlist is refused and nothing old is lost...
        assertThrows(PlaylistLimitException::class.java) { s.save("One too many", tracks(1)) }
        val all = s.getAll()
        assertEquals(SavedPlaylistStore.MAX_PLAYLISTS, all.size)
        assertTrue(all.any { it.name == longName.take(60) })
    }

    @Test
    fun `round trips through JSON storage`() {
        val storage = MemoryStorage()
        val s1 = store(storage)
        val saved = s1.save("Chill", tracks(4), sourceUrl = "https://www.youtube.com/playlist?list=PLx")
        clock += 1
        s1.save("Local", tracks(2, prefix = "l"))
        assertNotNull(storage.json)

        val s2 = store(storage)
        val reloaded = s2.getAll()
        assertEquals(listOf("Local", "Chill"), reloaded.map { it.name })
        assertEquals(saved, s2.get(saved.id))
        assertNull(reloaded.first().sourceUrl)
    }

    @Test
    fun `corrupt storage is treated as empty`() {
        val s = store(MemoryStorage(json = "{not json"))
        assertTrue(s.getAll().isEmpty())
        s.save("Fresh", tracks(1))
        assertEquals(1, s.getAll().size)
    }

    @Test
    fun `liked songs store toggles newest first and persists`() {
        val storage = MemoryStorage()
        val liked = LikedSongsStore(storage)
        val t = tracks(2)

        val (added1, list1) = liked.toggle(t[0])
        assertTrue(added1)
        assertEquals(listOf(t[0].videoId), list1.map { it.videoId })

        val (added2, list2) = liked.toggle(t[1])
        assertTrue(added2)
        assertEquals(listOf(t[1].videoId, t[0].videoId), list2.map { it.videoId })
        assertTrue(liked.isLiked(t[0].videoId))

        val (removed1, list3) = liked.toggle(t[0])
        assertFalse(removed1)
        assertEquals(listOf(t[1].videoId), list3.map { it.videoId })

        val reloaded = LikedSongsStore(storage)
        assertEquals(listOf(t[1].videoId), reloaded.getAll().map { it.videoId })
    }
}
