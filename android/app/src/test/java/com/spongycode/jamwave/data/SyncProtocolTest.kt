package com.spongycode.jamwave.data

import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Test

class SyncProtocolTest {

    @Test
    fun `outgoing messages always encode default type discriminator`() {
        val pingJson = protocolJson.parseToJsonElement(
            protocolJson.encodeToString(OutgoingPing(t1 = 100L)),
        ).jsonObject
        assertEquals("PING", pingJson["type"]?.jsonPrimitive?.content)

        val addJson = protocolJson.parseToJsonElement(
            protocolJson.encodeToString(
                OutgoingAddTrack(
                    baseStateVersion = 1,
                    playNow = true,
                    track = TrackDto(videoId = "abc", title = "Song"),
                    insertIndex = 2,
                ),
            ),
        ).jsonObject
        assertEquals("CMD_ADD_TRACK", addJson["type"]?.jsonPrimitive?.content)
        assertEquals("2", addJson["insertIndex"]?.jsonPrimitive?.content)

        val readyJson = protocolJson.parseToJsonElement(
            protocolJson.encodeToString(OutgoingReady(queueItemId = "q1")),
        ).jsonObject
        assertEquals("CMD_CLIENT_READY", readyJson["type"]?.jsonPrimitive?.content)

        val moveJson = protocolJson.parseToJsonElement(
            protocolJson.encodeToString(OutgoingMoveTrack(baseStateVersion = 2, queueItemId = "q1", toIndex = 0)),
        ).jsonObject
        assertEquals("CMD_MOVE_TRACK", moveJson["type"]?.jsonPrimitive?.content)

        val renameJson = protocolJson.parseToJsonElement(
            protocolJson.encodeToString(OutgoingRename(name = "Alex")),
        ).jsonObject
        assertEquals("CMD_RENAME", renameJson["type"]?.jsonPrimitive?.content)
        assertEquals("Alex", renameJson["name"]?.jsonPrimitive?.content)

        val setSugJson = protocolJson.parseToJsonElement(
            protocolJson.encodeToString(
                OutgoingSetSuggestions(
                    seedVideoId = "seed1",
                    tracks = listOf(TrackDto(videoId = "s1", title = "Next")),
                    replace = true,
                ),
            ),
        ).jsonObject
        assertEquals("CMD_SET_SUGGESTIONS", setSugJson["type"]?.jsonPrimitive?.content)
        assertEquals("seed1", setSugJson["seedVideoId"]?.jsonPrimitive?.content)

        val setAutoJson = protocolJson.parseToJsonElement(
            protocolJson.encodeToString(OutgoingSetAutoplay(enabled = false)),
        ).jsonObject
        assertEquals("CMD_SET_AUTOPLAY", setAutoJson["type"]?.jsonPrimitive?.content)
        assertEquals("false", setAutoJson["enabled"]?.jsonPrimitive?.content)

        val dismissJson = protocolJson.parseToJsonElement(
            protocolJson.encodeToString(OutgoingDismissSuggestion(videoId = "sug99")),
        ).jsonObject
        assertEquals("CMD_DISMISS_SUGGESTION", dismissJson["type"]?.jsonPrimitive?.content)
        assertEquals("sug99", dismissJson["videoId"]?.jsonPrimitive?.content)
    }

    @Test
    fun `room state hasNextInQueueOrAutoplay respects queue, autoplay flag, and suggestions`() {
        val sug = TrackDto(videoId = "sug1", title = "Suggested")
        val atEndAutoOn = RoomStateDto(
            roomCode = "ABC",
            stateVersion = 1,
            trackIndex = 0,
            queue = listOf(TrackDto(videoId = "v1", title = "Cur")),
            autoplay = true,
            suggestions = listOf(sug),
            suggestionsSupported = true,
        )
        assertEquals(true, atEndAutoOn.hasNextInQueueOrAutoplay)
        assertEquals(false, atEndAutoOn.copy(autoplay = false).hasNextInQueueOrAutoplay)
        assertEquals(false, atEndAutoOn.copy(suggestions = emptyList()).hasNextInQueueOrAutoplay)
    }

    @Test
    fun `add tracks command encodes the playlist import shape`() {
        val track = TrackDto(
            queueItemId = "ignored",
            videoId = "v1",
            title = "Song",
            artist = "Artist",
            durationMs = 123_000L,
            thumbnailUrl = "https://i.ytimg.com/vi/v1/hqdefault.jpg",
            addedBy = "ignored",
        )
        val json = protocolJson.parseToJsonElement(
            protocolJson.encodeToString(
                OutgoingAddTracks(
                    tracks = listOf(track.toOutgoingItem()),
                    position = OutgoingAddTracks.POSITION_NEXT,
                    label = "Road Trip",
                ),
            ),
        ).jsonObject
        assertEquals(setOf("type", "tracks", "position", "label"), json.keys)
        assertEquals("CMD_ADD_TRACKS", json["type"]?.jsonPrimitive?.content)
        assertEquals("next", json["position"]?.jsonPrimitive?.content)
        assertEquals("Road Trip", json["label"]?.jsonPrimitive?.content)
        val item = json["tracks"]!!.jsonArray.single().jsonObject
        assertEquals(setOf("videoId", "title", "artist", "durationMs", "thumbnailUrl"), item.keys)
        assertEquals("123000", item["durationMs"]?.jsonPrimitive?.content)
    }
}
