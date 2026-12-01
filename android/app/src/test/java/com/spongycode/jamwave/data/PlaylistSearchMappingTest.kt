package com.spongycode.jamwave.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.schabi.newpipe.extractor.Image
import org.schabi.newpipe.extractor.InfoItem
import org.schabi.newpipe.extractor.playlist.PlaylistInfoItem
import org.schabi.newpipe.extractor.stream.StreamInfoItem
import org.schabi.newpipe.extractor.stream.StreamType

class PlaylistSearchMappingTest {

    private fun playlistItem(
        url: String,
        name: String = "Mix",
        uploader: String? = "Artist - Topic",
        count: Long = 12,
        thumbs: List<String> = listOf("https://i.ytimg.com/small.jpg", "https://i.ytimg.com/large.jpg"),
    ): PlaylistInfoItem = PlaylistInfoItem(0, url, name).apply {
        uploaderName = uploader
        streamCount = count
        thumbnails = thumbs.map { Image(it, Image.HEIGHT_UNKNOWN, Image.WIDTH_UNKNOWN, Image.ResolutionLevel.UNKNOWN) }
    }

    @Test
    fun `maps fields, strips Topic suffix, takes last thumbnail`() {
        val result = YouTubeAudioRepository.mapPlaylistSearchItems(
            listOf(playlistItem("https://www.youtube.com/playlist?list=PLabcdefghijkl", name = "Road trip")),
        ).single()

        assertEquals("PLabcdefghijkl", result.playlistId)
        assertEquals("Road trip", result.title)
        assertEquals("Artist", result.uploader)
        assertEquals("https://i.ytimg.com/large.jpg", result.thumbnailUrl)
        assertEquals(12, result.trackCount)
        assertEquals("https://www.youtube.com/playlist?list=PLabcdefghijkl", result.url)
    }

    @Test
    fun `skips non-playlist items, unparseable urls, and duplicates`() {
        val stream = StreamInfoItem(0, "https://www.youtube.com/watch?v=abc", "Song", StreamType.VIDEO_STREAM)
        val items: List<InfoItem> = listOf(
            stream,
            playlistItem("https://example.com/not-youtube"),
            playlistItem("https://www.youtube.com/channel/UC123"),
            playlistItem("https://www.youtube.com/playlist?list=PLone1234567"),
            playlistItem("https://music.youtube.com/playlist?list=PLone1234567"),
            playlistItem("https://www.youtube.com/playlist?list=OLAK5uy_two"),
        )

        val ids = YouTubeAudioRepository.mapPlaylistSearchItems(items).map { it.playlistId }
        assertEquals(listOf("PLone1234567", "OLAK5uy_two"), ids)
    }

    @Test
    fun `caps results at 20`() {
        val items = (1..30).map { playlistItem("https://www.youtube.com/playlist?list=PLitem$it") }
        assertEquals(20, YouTubeAudioRepository.mapPlaylistSearchItems(items).size)
    }

    @Test
    fun `blank title, missing uploader and thumbnails get defaults`() {
        val result = YouTubeAudioRepository.mapPlaylistSearchItems(
            listOf(playlistItem("https://www.youtube.com/playlist?list=PLx", name = " ", uploader = null, thumbs = emptyList())),
        ).single()
        assertEquals("YouTube playlist", result.title)
        assertEquals("", result.uploader)
        assertEquals("", result.thumbnailUrl)
    }

    @Test
    fun `negative stream counts are unknown`() {
        assertNull(YouTubeAudioRepository.normalizeStreamCount(-1))
        assertNull(YouTubeAudioRepository.normalizeStreamCount(-2))
        assertNull(YouTubeAudioRepository.normalizeStreamCount(-3))
        assertEquals(0, YouTubeAudioRepository.normalizeStreamCount(0))
        assertEquals(57, YouTubeAudioRepository.normalizeStreamCount(57))
    }

    @Test
    fun `toPlaylistSearchResult returns null for null url`() {
        assertNull(YouTubeAudioRepository.toPlaylistSearchResult(null, "x", null, null, 3))
    }
}
