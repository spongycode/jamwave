package com.spongycode.jamwave.data

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

val protocolJson = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
}

@Serializable
data class TrackDto(
    val queueItemId: String = "",
    val videoId: String,
    val title: String,
    val artist: String = "Unknown",
    val durationMs: Long = 0L,
    val thumbnailUrl: String = "",
    val addedBy: String = "",
)

@Serializable
data class MemberDto(
    val clientId: String,
    val name: String,
    val readyForItemId: String? = null,
    val rttMs: Int = 0,
)

@Serializable
data class RoomStateDto(
    val type: String = "ROOM_STATE",
    val roomCode: String,
    val stateVersion: Int,
    val trackIndex: Int,
    val queue: List<TrackDto> = emptyList(),
    val status: String = "IDLE",
    val anchorPositionMs: Long = 0L,
    val anchorServerTimeMs: Long = 0L,
    val serverNowMs: Long = 0L,
    val playbackSpeed: Float = 1.0f,
    val members: List<MemberDto> = emptyList(),
    val autoplay: Boolean = true,
    val isPublic: Boolean = false,
    val hostToken: String? = null,
    val suggestions: List<TrackDto> = emptyList(),
    val suggestionsSeedVideoId: String? = null,
    val suggestionsSupported: Boolean = false,
    val lastActionBy: String? = null,
    val lastActionClientId: String? = null,
    val lastActionLabel: String? = null,
    val reactionEmojis: List<String> = emptyList(),
) {
    val currentTrack: TrackDto?
        get() = queue.getOrNull(trackIndex)

    val hasNextInQueueOrAutoplay: Boolean
        get() = trackIndex + 1 < queue.size || (autoplay && suggestions.isNotEmpty())
}

@Serializable
data class PongDto(
    val type: String,
    val t1: Long,
    val t2: Long,
    val t3: Long,
)

@Serializable
data class SeekingStatusDto(
    val type: String,
    val clientId: String,
    val name: String,
    val isSeeking: Boolean,
)

@Serializable
data class ReactionDto(
    val type: String,
    val clientId: String,
    val name: String,
    val emoji: String,
)

@Serializable
data class OutgoingReact(
    val type: String = "CMD_REACT",
    val emoji: String,
)

@Serializable
data class OutgoingPing(
    val type: String = "PING",
    val t1: Long,
)

@Serializable
data class OutgoingClockReport(
    val type: String = "CLOCK_REPORT",
    val rttMs: Int,
)

@Serializable
data class OutgoingAddTrack(
    val type: String = "CMD_ADD_TRACK",
    val baseStateVersion: Int,
    val playNow: Boolean,
    val track: TrackDto,
    val insertIndex: Int? = null,
)

/** Track fields sent in a batch add; the server assigns queueItemId and addedBy. */
@Serializable
data class OutgoingTrackItem(
    val videoId: String,
    val title: String,
    val artist: String,
    val durationMs: Long,
    val thumbnailUrl: String,
)

fun TrackDto.toOutgoingItem(): OutgoingTrackItem = OutgoingTrackItem(
    videoId = videoId,
    title = title,
    artist = artist,
    durationMs = durationMs,
    thumbnailUrl = thumbnailUrl,
)

/** Playlist import: adds many tracks as one action. [position] is "end" or "next". */
@Serializable
data class OutgoingAddTracks(
    val type: String = "CMD_ADD_TRACKS",
    val tracks: List<OutgoingTrackItem>,
    val position: String = POSITION_END,
    val label: String,
) {
    companion object {
        const val POSITION_END = "end"
        const val POSITION_NEXT = "next"
        const val MAX_TRACKS = 200
    }
}

@Serializable
data class OutgoingSimpleCmd(
    val type: String,
    val baseStateVersion: Int,
)

@Serializable
data class OutgoingTrackCmd(
    val type: String,
    val baseStateVersion: Int,
    val queueItemId: String,
)

@Serializable
data class OutgoingMoveTrack(
    val type: String = "CMD_MOVE_TRACK",
    val baseStateVersion: Int,
    val queueItemId: String,
    val toIndex: Int,
)

@Serializable
data class OutgoingReady(
    val type: String = "CMD_CLIENT_READY",
    val queueItemId: String,
)

@Serializable
data class OutgoingPause(
    val type: String = "CMD_PAUSE",
    val baseStateVersion: Int,
    val positionMs: Long,
)

@Serializable
data class OutgoingSeek(
    val type: String = "CMD_SEEK",
    val baseStateVersion: Int,
    val positionMs: Long,
)

@Serializable
data class OutgoingSeeking(
    val type: String = "CMD_SEEKING",
    val isSeeking: Boolean,
)

@Serializable
data class OutgoingRename(
    val type: String = "CMD_RENAME",
    val name: String,
)

@Serializable
data class OutgoingSetSuggestions(
    val type: String = "CMD_SET_SUGGESTIONS",
    val seedVideoId: String,
    val tracks: List<TrackDto>,
    val replace: Boolean = false,
)

@Serializable
data class OutgoingSetAutoplay(
    val type: String = "CMD_SET_AUTOPLAY",
    val enabled: Boolean,
)

@Serializable
data class OutgoingSetPublic(
    val type: String = "CMD_SET_PUBLIC",
    val isPublic: Boolean,
    val hostToken: String,
)

@Serializable
data class RoomSummaryDto(
    val roomCode: String,
    val memberCount: Int = 0,
    val isPublic: Boolean = false,
    val isPlaying: Boolean = false,
    val trackTitle: String? = null,
    val trackArtist: String? = null,
    val videoId: String? = null,
    val thumbnailUrl: String? = null,
)

@Serializable
data class RoomListResponseDto(
    val rooms: List<RoomSummaryDto> = emptyList(),
)

@Serializable
data class MyRoomsRequestDto(
    val codes: List<String>,
)

@Serializable
data class OutgoingDismissSuggestion(
    val type: String = "CMD_DISMISS_SUGGESTION",
    val videoId: String,
)
