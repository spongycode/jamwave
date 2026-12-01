package com.spongycode.jamwave.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class YouTubeAudioRepositoryTest {

    @Test
    fun `filterSuggestedTracks removes seed, excluded ids, blanks, and duplicates`() {
        val raw = listOf(
            TrackDto(videoId = "seed", title = "Seed Song"),
            TrackDto(videoId = "queued", title = "Already Queued"),
            TrackDto(videoId = "s1", title = "Valid One"),
            TrackDto(videoId = "s1", title = "Valid One Dup"),
            TrackDto(videoId = "blank", title = ""),
            TrackDto(videoId = "", title = "Missing Id"),
            TrackDto(videoId = "s2", title = "Valid Two"),
        )

        val filtered = YouTubeAudioRepository.filterSuggestedTracks(
            tracks = raw,
            seedVideoId = "seed",
            excludeVideoIds = setOf("queued"),
        )

        assertEquals(listOf("s1", "s2"), filtered.map { it.videoId })
    }

    @Test
    fun `buildMixPlaylistUrls prioritizes music radio before general mix`() {
        val urls = YouTubeAudioRepository.buildMixPlaylistUrls("dQw4w9WgXcQ")
        assertEquals(2, urls.size)
        assertEquals("https://www.youtube.com/watch?v=dQw4w9WgXcQ&list=RDAMVMdQw4w9WgXcQ", urls[0])
        assertEquals("https://www.youtube.com/watch?v=dQw4w9WgXcQ&list=RDdQw4w9WgXcQ", urls[1])
    }

    @Test
    fun `extractVideoId parses watch and youtu be links reliably on JVM`() {
        assertEquals(
            "6d5SS0gS5bU",
            YouTubeAudioRepository.extractVideoId("https://www.youtube.com/watch?v=6d5SS0gS5bU&list=RDAMVM6d5SS0gS5bU"),
        )
        assertEquals(
            "6d5SS0gS5bU",
            YouTubeAudioRepository.extractVideoId("https://youtu.be/6d5SS0gS5bU"),
        )
        assertNull(YouTubeAudioRepository.extractVideoId("https://example.com/playlist?list=123"))
    }

    @Test
    fun `cleanArtistName strips Topic suffix`() {
        assertEquals("Arijit Singh", YouTubeAudioRepository.cleanArtistName("Arijit Singh - Topic"))
        assertEquals("Coldplay", YouTubeAudioRepository.cleanArtistName("Coldplay"))
        assertNull(YouTubeAudioRepository.cleanArtistName("  "))
        assertNull(YouTubeAudioRepository.cleanArtistName(null))
    }
}
