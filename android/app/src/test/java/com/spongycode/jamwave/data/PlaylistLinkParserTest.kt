package com.spongycode.jamwave.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PlaylistLinkParserTest {

    private val plId = "PLx0sYbCqOb8TBPRdmBHs5Iftvv9TPboYG"

    @Test
    fun `parses youtube and youtube music playlist pages`() {
        val yt = PlaylistLinkParser.parse("https://www.youtube.com/playlist?list=$plId")
        assertEquals(plId, yt?.playlistId)
        assertEquals("https://www.youtube.com/playlist?list=$plId", yt?.fetchUrl)

        val music = PlaylistLinkParser.parse("https://music.youtube.com/playlist?list=OLAK5uy_kXyz123abcDEF&si=abc")
        assertEquals("OLAK5uy_kXyz123abcDEF", music?.playlistId)

        val mobile = PlaylistLinkParser.parse("m.youtube.com/playlist?list=$plId")
        assertEquals(plId, mobile?.playlistId)
    }

    @Test
    fun `parses watch links and short links carrying a list param`() {
        val watch = PlaylistLinkParser.parse("https://www.youtube.com/watch?v=dQw4w9WgXcQ&list=$plId&index=3")
        assertEquals(plId, watch?.playlistId)
        assertEquals("https://www.youtube.com/playlist?list=$plId", watch?.fetchUrl)

        val short = PlaylistLinkParser.parse("https://youtu.be/dQw4w9WgXcQ?list=$plId")
        assertEquals(plId, short?.playlistId)
    }

    @Test
    fun `mix links keep the seed video in the fetch url`() {
        val mix = PlaylistLinkParser.parse("https://www.youtube.com/watch?v=dQw4w9WgXcQ&list=RDdQw4w9WgXcQ")
        assertEquals("RDdQw4w9WgXcQ", mix?.playlistId)
        assertEquals("https://www.youtube.com/watch?v=dQw4w9WgXcQ&list=RDdQw4w9WgXcQ", mix?.fetchUrl)

        val shortMix = PlaylistLinkParser.parse("https://youtu.be/dQw4w9WgXcQ?list=RDdQw4w9WgXcQ")
        assertEquals("https://www.youtube.com/watch?v=dQw4w9WgXcQ&list=RDdQw4w9WgXcQ", shortMix?.fetchUrl)
    }

    @Test
    fun `parses bare playlist ids with known prefixes`() {
        assertEquals(plId, PlaylistLinkParser.parse("  $plId  ")?.playlistId)
        assertEquals("OLAK5uy_kXyz123abcDEF", PlaylistLinkParser.parse("OLAK5uy_kXyz123abcDEF")?.playlistId)
        assertEquals("UUabcdefghijklmnopqrstuv", PlaylistLinkParser.parse("UUabcdefghijklmnopqrstuv")?.playlistId)
        assertEquals("FLabcdefghijklmnopqrstuv", PlaylistLinkParser.parse("FLabcdefghijklmnopqrstuv")?.playlistId)
        assertEquals("RDdQw4w9WgXcQ", PlaylistLinkParser.parse("RDdQw4w9WgXcQ")?.playlistId)
        assertEquals(
            "https://www.youtube.com/playlist?list=$plId",
            PlaylistLinkParser.parse(plId)?.fetchUrl,
        )
    }

    @Test
    fun `ignores private lists, normal searches, and non playlist links`() {
        assertNull(PlaylistLinkParser.parse("https://www.youtube.com/playlist?list=LL"))
        assertNull(PlaylistLinkParser.parse("https://www.youtube.com/playlist?list=WL"))
        assertNull(PlaylistLinkParser.parse("LLabcdefghijklmnop"))
        assertNull(PlaylistLinkParser.parse("arijit singh"))
        assertNull(PlaylistLinkParser.parse("Playlist"))
        assertNull(PlaylistLinkParser.parse("PLAYLISTS"))
        assertNull(PlaylistLinkParser.parse("https://www.youtube.com/watch?v=dQw4w9WgXcQ"))
        assertNull(PlaylistLinkParser.parse("https://example.com/playlist?list=$plId"))
        assertNull(PlaylistLinkParser.parse("https://www.youtube.com/playlist?list="))
        assertNull(PlaylistLinkParser.parse(""))
        assertNull(PlaylistLinkParser.parse(null))
    }
}
