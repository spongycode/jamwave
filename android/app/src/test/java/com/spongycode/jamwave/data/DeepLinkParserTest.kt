package com.spongycode.jamwave.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DeepLinkParserTest {

    @Test
    fun `parses custom scheme and http room invite links`() {
        val custom = DeepLinkParser.parseRoomInviteUri("jamwave://join/jam42x")
        assertEquals(DeepLinkInvite(roomCode = "JAM42X", serverUrl = null), custom)

        val customQuery = DeepLinkParser.parseRoomInviteUri("jamwave://join?code=abc999")
        assertEquals(DeepLinkInvite(roomCode = "ABC999", serverUrl = null), customQuery)

        val httpsLink = DeepLinkParser.parseRoomInviteUri("https://140-238-245-51.sslip.io/join/k9m2p4")
        assertEquals(
            DeepLinkInvite(roomCode = "K9M2P4", serverUrl = "https://140-238-245-51.sslip.io"),
            httpsLink,
        )

        val pagesLink = DeepLinkParser.parseRoomInviteUri("https://jamwave.pages.dev/join/ab12cd")
        assertEquals(DeepLinkInvite(roomCode = "AB12CD", serverUrl = null), pagesLink)

        val customServerPagesLink = DeepLinkParser.parseRoomInviteUri(
            "https://jamwave.pages.dev/join/ab12cd?server=https%3A%2F%2Fcustom.example.com",
        )
        assertEquals(
            DeepLinkInvite(roomCode = "AB12CD", serverUrl = "https://custom.example.com"),
            customServerPagesLink,
        )

        val customSchemeWithServer = DeepLinkParser.parseRoomInviteUri(
            "jamwave://join/ab12cd?server=https%3A%2F%2Fcustom.example.com",
        )
        assertEquals(
            DeepLinkInvite(roomCode = "AB12CD", serverUrl = "https://custom.example.com"),
            customSchemeWithServer,
        )

        assertNull(DeepLinkParser.parseRoomInviteUri("https://140-238-245-51.sslip.io/health"))
        assertNull(DeepLinkParser.parseRoomInviteUri("jamwave://join/x"))
    }

    @Test
    fun `rejects invite links whose server is not https`() {
        assertNull(
            DeepLinkParser.parseRoomInviteUri(
                "https://jamwave.pages.dev/join/ab12cd?server=http%3A%2F%2Fcustom.example.com",
            ),
        )
        assertNull(
            DeepLinkParser.parseRoomInviteUri("jamwave://join/ab12cd?server=ws%3A%2F%2Fcustom.example.com"),
        )
        assertNull(DeepLinkParser.parseRoomInviteUri("jamwave://join/ab12cd?server=custom.example.com"))
        assertNull(
            DeepLinkParser.parseRoomInviteUri(
                "jamwave://join/ab12cd?server=https%3A%2F%2Fuser%40custom.example.com",
            ),
        )
        assertNull(DeepLinkParser.parseRoomInviteUri("http://140.238.245.51:8000/join/ab12cd"))

        assertEquals(
            DeepLinkInvite(roomCode = "AB12CD", serverUrl = "https://custom.example.com"),
            DeepLinkParser.parseRoomInviteUri("jamwave://join/ab12cd?server=wss%3A%2F%2Fcustom.example.com"),
        )
    }

    @Test
    fun `builds http invite url from ws, http, or decoupled web host`() {
        assertEquals(
            "https://140-238-245-51.sslip.io/join/JAM42X",
            DeepLinkParser.buildShareInviteUrl("https://140-238-245-51.sslip.io/", "jam42x"),
        )
        assertEquals(
            "https://jam.example.com/join/ABC123",
            DeepLinkParser.buildShareInviteUrl("wss://jam.example.com", "abc123"),
        )
        assertEquals(
            "https://jamwave.pages.dev/join/ABC123",
            DeepLinkParser.buildShareInviteUrl(
                serverUrl = "https://140-238-245-51.sslip.io",
                roomCode = "abc123",
                webBaseUrl = "https://jamwave.pages.dev",
                defaultServerUrl = "https://140-238-245-51.sslip.io",
            ),
        )
        assertEquals(
            "https://jamwave.pages.dev/join/ABC123?server=https%3A%2F%2Fcustom.example.com",
            DeepLinkParser.buildShareInviteUrl(
                serverUrl = "wss://custom.example.com",
                roomCode = "abc123",
                webBaseUrl = "https://jamwave.pages.dev",
                defaultServerUrl = "https://140-238-245-51.sslip.io",
            ),
        )
    }
}
