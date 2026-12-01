package com.spongycode.jamwave.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class PlaylistLabelsTest {

    @Test
    fun `playlist result subtitle joins uploader and count`() {
        assertEquals("Lofi Girl • 42 tracks", playlistResultSubtitle("Lofi Girl", 42))
        assertEquals("Lofi Girl • 1 track", playlistResultSubtitle("Lofi Girl", 1))
    }

    @Test
    fun `playlist result subtitle omits unknown parts`() {
        assertEquals("Lofi Girl", playlistResultSubtitle("Lofi Girl", null))
        assertEquals("7 tracks", playlistResultSubtitle("  ", 7))
        assertEquals("YouTube playlist", playlistResultSubtitle("", null))
    }

    @Test
    fun `up next count drops swipe hint when compact or empty`() {
        assertEquals("3 tracks • swipe left to delete", upNextCountLabel(3, compact = false))
        assertEquals("1 track • swipe left to delete", upNextCountLabel(1, compact = false))
        assertEquals("3 tracks", upNextCountLabel(3, compact = true))
        assertEquals("0 tracks", upNextCountLabel(0, compact = false))
    }
}
