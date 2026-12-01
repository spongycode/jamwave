package com.spongycode.jamwave.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ThumbnailsTest {

    @Test
    fun `allows only YouTube image hosts over https`() {
        assertTrue(Thumbnails.isAllowedUrl("https://i.ytimg.com/vi/abc/hqdefault.jpg"))
        assertTrue(Thumbnails.isAllowedUrl("https://yt3.ggpht.com/photo.jpg"))
        assertTrue(Thumbnails.isAllowedUrl("https://lh3.googleusercontent.com/photo"))

        assertFalse(Thumbnails.isAllowedUrl("http://i.ytimg.com/vi/abc/hqdefault.jpg"))
        assertFalse(Thumbnails.isAllowedUrl("https://ytimg.com.evil.example/x.jpg"))
        assertFalse(Thumbnails.isAllowedUrl("https://evil.example/i.ytimg.com/x.jpg"))
        assertFalse(Thumbnails.isAllowedUrl("https://evilggpht.com/x.jpg"))
        assertFalse(Thumbnails.isAllowedUrl("https://192.168.1.1/x.jpg"))
        assertFalse(Thumbnails.isAllowedUrl("file:///sdcard/x.jpg"))
        assertFalse(Thumbnails.isAllowedUrl(""))
    }

    @Test
    fun `safeUrl falls back to the video's mqdefault thumbnail`() {
        assertEquals(
            "https://i.ytimg.com/vi/abc/hqdefault.jpg",
            Thumbnails.safeUrl("https://i.ytimg.com/vi/abc/hqdefault.jpg", "abc"),
        )
        assertEquals(
            "https://i.ytimg.com/vi/abc/mqdefault.jpg",
            Thumbnails.safeUrl("https://tracker.example/pixel.gif", "abc"),
        )
        assertEquals("https://i.ytimg.com/vi/abc/mqdefault.jpg", Thumbnails.safeUrl("", "abc"))
        assertEquals("https://i.ytimg.com/vi/abc/mqdefault.jpg", Thumbnails.safeUrl(null, "abc"))
    }
}
