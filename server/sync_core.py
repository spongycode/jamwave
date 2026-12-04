"""Authoritative room playback state and timeline synchronization core."""

from __future__ import annotations

import time
import uuid
from dataclasses import dataclass, field
from typing import Any, Literal

RoomStatus = Literal["IDLE", "BUFFERING", "PLAYING", "PAUSED"]

# Anchor monotonic clock to wall epoch once at process boot so server time
# advances smoothly without backward/forward jumps from OS NTP adjustments.
_BOOT_OFFSET_MS = int(time.time() * 1000) - (time.monotonic_ns() // 1_000_000)

MIN_START_LEAD_MS = 350
MAX_START_LEAD_MS = 1200
DEFAULT_FALLBACK_RTT_MS = 120


MAX_VIDEO_ID_LEN = 32
MAX_TITLE_LEN = 200
MAX_ARTIST_LEN = 200
MAX_THUMB_LEN = 500
REACTION_EMOJIS: tuple[str, ...] = ("🔥", "❤️", "🙌", "😭", "🎵", "👎")


def clean_track_input(raw: Any) -> dict[str, Any] | None:
    """Validates and length-caps a client-supplied track. Returns None if unusable.

    Every path that stores client tracks (add, bulk add, suggestions) goes through here, so one
    client can't bloat the room state that is broadcast to every member.
    """
    if not isinstance(raw, dict):
        return None
    video_id = str(raw.get("videoId") or "").strip()[:MAX_VIDEO_ID_LEN]
    title = str(raw.get("title") or "").strip()[:MAX_TITLE_LEN]
    if not video_id or not title:
        return None
    try:
        duration_ms = max(0, min(int(raw.get("durationMs") or 0), 24 * 3600 * 1000))
    except (TypeError, ValueError):
        duration_ms = 0
    return {
        "video_id": video_id,
        "title": title,
        "artist": str(raw.get("artist") or "").strip()[:MAX_ARTIST_LEN],
        "duration_ms": duration_ms,
        "thumbnail_url": str(raw.get("thumbnailUrl") or "").strip()[:MAX_THUMB_LEN],
    }


def monotonic_server_ms() -> int:
    """Return a monotonic Unix-epoch-aligned timestamp in milliseconds."""
    return _BOOT_OFFSET_MS + (time.monotonic_ns() // 1_000_000)


@dataclass
class Track:
    """One queued track. Clients resolve the audio themselves (Android: NewPipe; web: the YouTube embed)."""

    queue_item_id: str
    video_id: str
    title: str
    artist: str
    duration_ms: int
    thumbnail_url: str
    added_by: str

    def to_dict(self) -> dict[str, Any]:
        return {
            "queueItemId": self.queue_item_id,
            "videoId": self.video_id,
            "title": self.title,
            "artist": self.artist,
            "durationMs": self.duration_ms,
            "thumbnailUrl": self.thumbnail_url,
            "addedBy": self.added_by,
        }


@dataclass
class MemberState:
    """Connected listener inside a room."""

    client_id: str
    name: str
    ready_for_item_id: str | None = None
    rtt_ms: int = 0

    def to_dict(self) -> dict[str, Any]:
        return {
            "clientId": self.client_id,
            "name": self.name,
            "readyForItemId": self.ready_for_item_id,
            "rttMs": self.rtt_ms,
        }


MAX_SUGGESTIONS = 15
MAX_RECENT_HISTORY = 40


@dataclass
class RoomState:
    """Single source of truth for a synchronized listening room."""

    room_code: str
    state_version: int = 0
    track_index: int = -1
    queue: list[Track] = field(default_factory=list)
    status: RoomStatus = "IDLE"
    anchor_position_ms: int = 0
    anchor_server_time_ms: int = field(default_factory=monotonic_server_ms)
    playback_speed: float = 1.0
    members: dict[str, MemberState] = field(default_factory=dict)
    autoplay: bool = True
    is_public: bool = False
    host_token: str | None = None
    suggestions: list[Track] = field(default_factory=list)
    suggestions_seed_video_id: str | None = None
    recent_video_ids: list[str] = field(default_factory=list)
    last_action_by: str | None = None
    last_action_client_id: str | None = None
    last_action_label: str | None = None

    def current_track(self) -> Track | None:
        if 0 <= self.track_index < len(self.queue):
            return self.queue[self.track_index]
        return None

    def compute_position_ms(self, now_ms: int | None = None) -> int:
        """Evaluate the exact playback timestamp at `now_ms` from the anchor."""
        now = monotonic_server_ms() if now_ms is None else now_ms
        track = self.current_track()
        if track is None:
            return 0
        if self.status != "PLAYING":
            return self._clamp_position(self.anchor_position_ms, track)
        elapsed_ms = max(0, now - self.anchor_server_time_ms)
        projected = self.anchor_position_ms + int(elapsed_ms * self.playback_speed)
        return self._clamp_position(projected, track)

    def start_lead_ms(self) -> int:
        """Compute future start delay large enough to clear room max RTT."""
        max_rtt = max(
            (m.rtt_ms for m in self.members.values() if m.rtt_ms > 0),
            default=DEFAULT_FALLBACK_RTT_MS,
        )
        return max(MIN_START_LEAD_MS, min(MAX_START_LEAD_MS, max_rtt + 150))

    def all_members_ready_for_current(self) -> bool:
        track = self.current_track()
        if track is None or not self.members:
            return False
        return all(m.ready_for_item_id == track.queue_item_id for m in self.members.values())

    def add_member(self, client_id: str, name: str, now_ms: int | None = None) -> None:
        now = monotonic_server_ms() if now_ms is None else now_ms
        self.members[client_id] = MemberState(client_id=client_id, name=name)
        self.last_action_by = name
        self.last_action_client_id = client_id
        self.last_action_label = "joined the room"
        self.state_version += 1
        if self.status == "PLAYING":
            self.anchor_position_ms = self.compute_position_ms(now)
            self.anchor_server_time_ms = now

    def remove_member(self, client_id: str, now_ms: int | None = None) -> MemberState | None:
        now = monotonic_server_ms() if now_ms is None else now_ms
        removed = self.members.pop(client_id, None)
        if removed is not None:
            self.last_action_by = removed.name
            self.last_action_client_id = client_id
            self.last_action_label = "left the room"
            self.state_version += 1
            # If the departing client was the only one still holding up the barrier,
            # unblock playback immediately for everyone else.
            if self.status == "BUFFERING" and self.all_members_ready_for_current():
                self._start_playback_scheduled(now)
        return removed

    def rename_member(self, client_id: str, new_name: str) -> bool:
        clean = new_name.strip()[:32]
        member = self.members.get(client_id)
        if member is None or not clean or member.name == clean:
            return False
        old_name = member.name
        member.name = clean
        self.last_action_by = old_name
        self.last_action_client_id = client_id
        self.last_action_label = f"renamed to {clean}"
        self.state_version += 1
        return True

    def add_track(
        self,
        *,
        video_id: str,
        title: str,
        artist: str,
        duration_ms: int,
        thumbnail_url: str,
        added_by: str,
        play_now: bool = False,
        insert_index: int | None = None,
        now_ms: int | None = None,
    ) -> Track:
        now = monotonic_server_ms() if now_ms is None else now_ms
        track = Track(
            queue_item_id=str(uuid.uuid4()),
            video_id=video_id,
            title=title,
            artist=artist,
            duration_ms=max(0, duration_ms),
            thumbnail_url=thumbnail_url,
            added_by=added_by,
        )
        if insert_index is None:
            target_idx = len(self.queue)
            self.queue.append(track)
        else:
            target_idx = max(0, min(insert_index, len(self.queue)))
            self.queue.insert(target_idx, track)

        self._record_recent(video_id)
        self._drop_suggestion_by_video_id(video_id)

        should_activate = play_now or self.track_index == -1 or self.status == "IDLE"
        if should_activate:
            if play_now and added_by != "Autoplay":
                # Fresh Play Now picks switch radio mood cleanly to the new track.
                self.suggestions = []
                self.suggestions_seed_video_id = None
            self._enter_buffering(target_idx, now)
            self.last_action_label = f"playing {title}"
        else:
            if target_idx <= self.track_index:
                self.track_index += 1
            self.state_version += 1
            self.last_action_label = f"added {title}"
        self.last_action_by = added_by
        return track

    def add_tracks(
        self,
        tracks: list[dict[str, Any]],
        *,
        added_by: str,
        position: str = "end",
        label: str = "",
        now_ms: int | None = None,
    ) -> list[Track]:
        """Adds several tracks as one action (playlist import): one version bump, one toast.

        position "end" appends; "next" inserts right after the current track. If nothing is
        playing yet, the first added track starts.
        """
        now = monotonic_server_ms() if now_ms is None else now_ms
        new_tracks = [
            Track(
                queue_item_id=str(uuid.uuid4()),
                video_id=t["video_id"],
                title=t["title"],
                artist=t.get("artist") or "Unknown",
                duration_ms=max(0, int(t.get("duration_ms") or 0)),
                thumbnail_url=t.get("thumbnail_url") or "",
                added_by=added_by,
            )
            for t in tracks
        ]
        if not new_tracks:
            return []
        if position == "next" and 0 <= self.track_index < len(self.queue):
            start_idx = self.track_index + 1
        else:
            start_idx = len(self.queue)
        self.queue[start_idx:start_idx] = new_tracks
        for t in new_tracks:
            self._record_recent(t.video_id)
            self._drop_suggestion_by_video_id(t.video_id)

        count = len(new_tracks)
        noun = "track" if count == 1 else "tracks"
        what = f"{label} ({count} {noun})" if label else (new_tracks[0].title if count == 1 else f"{count} tracks")
        if self.track_index == -1 or self.status == "IDLE":
            self._enter_buffering(start_idx, now)
            self.last_action_label = f"playing {what}"
        else:
            self.state_version += 1
            self.last_action_label = f"added {what}"
        self.last_action_by = added_by
        return new_tracks

    def set_autoplay(self, enabled: bool, actor_name: str) -> bool:
        if self.autoplay == enabled:
            return False
        self.autoplay = enabled
        self.state_version += 1
        self.last_action_by = actor_name
        self.last_action_label = "turned on autoplay" if enabled else "turned off autoplay"
        return True

    def set_suggestions(
        self,
        seed_video_id: str,
        raw_tracks: list[dict[str, Any]],
        *,
        replace: bool = False,
    ) -> bool:
        seed = seed_video_id.strip()
        if not seed or not self.queue:
            return False

        # Reject stale mix responses for tracks no longer playing or at the tail of the queue.
        valid_seeds = {t.video_id for t in (self.current_track(), self.queue[-1]) if t is not None}
        if seed not in valid_seeds:
            return False

        if self.suggestions_seed_video_id == seed and self.suggestions and not replace:
            return False

        queued_ids = {t.video_id for t in self.queue}
        recent_ids = set(self.recent_video_ids)
        base_list: list[Track] = [] if replace or not self.suggestions else list(self.suggestions)
        seen_ids = queued_ids | {t.video_id for t in base_list}

        fresh_tracks: list[Track] = []
        fallback_tracks: list[Track] = []
        for raw in raw_tracks[:50]:
            clean = clean_track_input(raw)
            if clean is None or clean["video_id"] in seen_ids:
                continue
            vid = clean["video_id"]
            seen_ids.add(vid)
            candidate = Track(
                queue_item_id=vid,
                video_id=vid,
                title=clean["title"],
                artist=clean["artist"] or "YouTube Music",
                duration_ms=clean["duration_ms"],
                thumbnail_url=clean["thumbnail_url"],
                added_by="Autoplay",
            )
            if vid not in recent_ids:
                fresh_tracks.append(candidate)
            else:
                fallback_tracks.append(candidate)

        combined = (base_list + fresh_tracks)[:MAX_SUGGESTIONS]
        if len(combined) < 4 and fallback_tracks:
            needed = min(MAX_SUGGESTIONS, 6) - len(combined)
            if needed > 0:
                combined.extend(fallback_tracks[:needed])

        if not combined and not replace:
            return False

        if (
            self.suggestions_seed_video_id == seed
            and [t.video_id for t in combined] == [t.video_id for t in self.suggestions]
        ):
            return False

        self.suggestions = combined
        self.suggestions_seed_video_id = seed
        return True

    def dismiss_suggestion(self, video_id: str) -> bool:
        vid = video_id.strip()
        if not vid:
            return False
        self._record_recent(vid)
        before = len(self.suggestions)
        self._drop_suggestion_by_video_id(vid)
        return len(self.suggestions) != before

    def select_track(
        self,
        queue_item_id: str,
        base_version: int,
        actor_name: str,
        now_ms: int | None = None,
    ) -> bool:
        if base_version != self.state_version:
            return False
        idx = self._find_index(queue_item_id)
        if idx == -1:
            return False
        now = monotonic_server_ms() if now_ms is None else now_ms
        self._enter_buffering(idx, now)
        self.last_action_by = actor_name
        self.last_action_label = f"selected {self.queue[idx].title}"
        return True

    def remove_track(
        self,
        queue_item_id: str,
        base_version: int,
        actor_name: str,
        now_ms: int | None = None,
    ) -> bool:
        # No baseStateVersion check: removal is by queueItemId and idempotent, and checking the
        # version made a second quick swipe-delete get rejected and reappear.
        idx = self._find_index(queue_item_id)
        if idx == -1:
            return False
        now = monotonic_server_ms() if now_ms is None else now_ms
        removed = self.queue.pop(idx)

        if not self.queue:
            self.track_index = -1
            self.status = "IDLE"
            self.anchor_position_ms = 0
            self.anchor_server_time_ms = now
            self.suggestions = []
            self.suggestions_seed_video_id = None
            self.state_version += 1
        elif idx < self.track_index:
            self.track_index -= 1
            self.state_version += 1
        elif idx == self.track_index:
            if idx < len(self.queue):
                self._enter_buffering(idx, now)
            else:
                # Removed the last track while it played: stop at the end of the queue instead of
                # replaying the previous track.
                self.track_index = len(self.queue) - 1
                self.status = "PAUSED"
                self.anchor_position_ms = self.queue[-1].duration_ms
                self.anchor_server_time_ms = now
                self.state_version += 1
        else:
            self.state_version += 1

        self.last_action_by = actor_name
        self.last_action_label = f"removed {removed.title}"
        return True

    def move_track(
        self,
        queue_item_id: str,
        to_index: int,
        base_version: int,
        actor_name: str,
    ) -> bool:
        """Reorder a queued track without interrupting the currently playing item."""
        if base_version != self.state_version or not self.queue:
            return False
        from_index = self._find_index(queue_item_id)
        if from_index == -1:
            return False
        target_index = max(0, min(to_index, len(self.queue) - 1))
        if from_index == target_index:
            return False

        active_track = self.current_track()
        active_id = active_track.queue_item_id if active_track is not None else None

        moved = self.queue.pop(from_index)
        self.queue.insert(target_index, moved)
        if active_id is not None:
            self.track_index = self._find_index(active_id)

        self.state_version += 1
        self.last_action_by = actor_name
        self.last_action_label = f"moved {moved.title}"
        return True

    def mark_ready(
        self,
        client_id: str,
        queue_item_id: str,
        now_ms: int | None = None,
    ) -> bool:
        member = self.members.get(client_id)
        current = self.current_track()
        if member is None or current is None or current.queue_item_id != queue_item_id:
            return False
        member.ready_for_item_id = queue_item_id
        if self.status == "BUFFERING" and self.all_members_ready_for_current():
            now = monotonic_server_ms() if now_ms is None else now_ms
            self._start_playback_scheduled(now)
            self.last_action_by = member.name
            self.last_action_label = "everyone ready"
            return True
        return False

    def force_start_after_barrier(self, expected_version: int, now_ms: int | None = None) -> bool:
        """Start playback when the readiness barrier timeout fires."""
        if self.status != "BUFFERING" or self.state_version != expected_version:
            return False
        if self.current_track() is None:
            return False
        now = monotonic_server_ms() if now_ms is None else now_ms
        self._start_playback_scheduled(now)
        self.last_action_by = "Room"
        self.last_action_label = "started playback"
        return True

    def play(self, base_version: int, actor_name: str, now_ms: int | None = None) -> bool:
        if base_version != self.state_version or self.current_track() is None:
            return False
        if self.status == "PLAYING":
            return False
        now = monotonic_server_ms() if now_ms is None else now_ms
        self._start_playback_scheduled(now)
        self.last_action_by = actor_name
        self.last_action_label = "resumed playback"
        return True

    def pause(
        self,
        base_version: int,
        client_position_ms: int | None,
        actor_name: str,
        now_ms: int | None = None,
    ) -> bool:
        if base_version != self.state_version or self.current_track() is None:
            return False
        if self.status == "PAUSED":
            return False
        now = monotonic_server_ms() if now_ms is None else now_ms
        track = self.current_track()
        assert track is not None
        computed = self.compute_position_ms(now)
        # Prefer server-projected position unless client reports a small offset,
        # preventing stale client pause timestamps from jumping backwards.
        pos = computed
        if client_position_ms is not None and abs(client_position_ms - computed) <= 1000:
            pos = self._clamp_position(client_position_ms, track)
        self.status = "PAUSED"
        self.anchor_position_ms = pos
        self.anchor_server_time_ms = now
        self.state_version += 1
        self.last_action_by = actor_name
        self.last_action_label = "paused"
        return True

    def seek(
        self,
        position_ms: int,
        actor_name: str,
        now_ms: int | None = None,
    ) -> bool:
        track = self.current_track()
        if track is None:
            return False
        now = monotonic_server_ms() if now_ms is None else now_ms
        clamped = self._clamp_position(position_ms, track)
        self.anchor_position_ms = clamped
        if self.status == "PLAYING":
            self.anchor_server_time_ms = now + self.start_lead_ms()
        else:
            self.anchor_server_time_ms = now
        self.state_version += 1
        self.last_action_by = actor_name
        self.last_action_label = f"seeked to {clamped // 1000}s"
        return True

    def next_track(self, base_version: int, actor_name: str, now_ms: int | None = None) -> bool:
        """Advance to the next queued track (or top autoplay suggestion); rejects stale double-skips."""
        if base_version != self.state_version:
            return False
        now = monotonic_server_ms() if now_ms is None else now_ms
        if self.track_index + 1 < len(self.queue):
            self._enter_buffering(self.track_index + 1, now)
            self.last_action_by = actor_name
            self.last_action_label = f"skipped to {self.queue[self.track_index].title}"
            return True
        promoted = self._promote_first_suggestion(now)
        if promoted is not None:
            self.last_action_by = actor_name
            self.last_action_label = f"playing suggested {promoted.title}"
            return True
        return False

    def prev_track(self, base_version: int, actor_name: str, now_ms: int | None = None) -> bool:
        """Go to previous track, or restart current track from 0 on track 0."""
        if base_version != self.state_version or not self.queue:
            return False
        now = monotonic_server_ms() if now_ms is None else now_ms
        if self.track_index > 0:
            self._enter_buffering(self.track_index - 1, now)
            self.last_action_by = actor_name
            self.last_action_label = f"went back to {self.queue[self.track_index].title}"
        else:
            self.anchor_position_ms = 0
            if self.status == "PLAYING":
                self.anchor_server_time_ms = now + self.start_lead_ms()
            else:
                self.anchor_server_time_ms = now
            self.state_version += 1
            self.last_action_by = actor_name
            self.last_action_label = "restarted track"
        return True

    def track_ended(
        self,
        queue_item_id: str,
        base_version: int,
        actor_name: str,
        now_ms: int | None = None,
    ) -> bool:
        """Handle natural end-of-track once across all clients.

        Idempotent by queue_item_id; no baseStateVersion check, so an unrelated change in flight
        (a join, a rename, an added track) can't leave the room stuck at the end of a track.
        """
        current = self.current_track()
        if current is None or current.queue_item_id != queue_item_id:
            return False
        now = monotonic_server_ms() if now_ms is None else now_ms
        if self.track_index + 1 < len(self.queue):
            self._enter_buffering(self.track_index + 1, now)
            self.last_action_by = "Queue"
            self.last_action_label = f"up next: {self.queue[self.track_index].title}"
        else:
            promoted = self._promote_first_suggestion(now)
            if promoted is not None:
                self.last_action_by = "Autoplay"
                self.last_action_label = f"auto-playing {promoted.title}"
            else:
                self.status = "PAUSED"
                self.anchor_position_ms = current.duration_ms
                self.anchor_server_time_ms = now
                self.state_version += 1
                self.last_action_by = actor_name
                self.last_action_label = "finished queue"
        return True

    def set_public(self, is_public: bool, actor_name: str) -> bool:
        clean = bool(is_public)
        if self.is_public == clean:
            return False
        self.is_public = clean
        self.last_action_by = actor_name
        self.last_action_label = "made the room public" if clean else "made the room private"
        self.state_version += 1
        return True

    def to_summary(self) -> dict[str, Any]:
        track = self.current_track()
        return {
            "roomCode": self.room_code,
            "memberCount": len(self.members),
            "isPublic": self.is_public,
            "isPlaying": self.status == "PLAYING",
            "trackTitle": track.title if track is not None else None,
            "trackArtist": track.artist if track is not None else None,
            "videoId": track.video_id if track is not None else None,
            "thumbnailUrl": track.thumbnail_url if track is not None else None,
        }

    def to_payload(self, now_ms: int | None = None) -> dict[str, Any]:
        now = monotonic_server_ms() if now_ms is None else now_ms
        return {
            "type": "ROOM_STATE",
            "roomCode": self.room_code,
            "stateVersion": self.state_version,
            "trackIndex": self.track_index,
            "queue": [t.to_dict() for t in self.queue],
            "status": self.status,
            "anchorPositionMs": self.anchor_position_ms,
            "anchorServerTimeMs": self.anchor_server_time_ms,
            "serverNowMs": now,
            "playbackSpeed": self.playback_speed,
            "members": [m.to_dict() for m in self.members.values()],
            "autoplay": self.autoplay,
            "isPublic": self.is_public,
            "suggestions": [t.to_dict() for t in self.suggestions],
            "suggestionsSeedVideoId": self.suggestions_seed_video_id,
            "suggestionsSupported": True,
            "lastActionBy": self.last_action_by,
            "lastActionClientId": self.last_action_client_id,
            "lastActionLabel": self.last_action_label,
            "reactionEmojis": list(REACTION_EMOJIS),
        }

    def _enter_buffering(self, new_index: int, now_ms: int) -> None:
        self.track_index = new_index
        self.status = "BUFFERING"
        self.anchor_position_ms = 0
        self.anchor_server_time_ms = now_ms
        self.playback_speed = 1.0
        if 0 <= new_index < len(self.queue):
            self._record_recent(self.queue[new_index].video_id)
        for member in self.members.values():
            member.ready_for_item_id = None
        self.state_version += 1

    def _promote_first_suggestion(self, now_ms: int) -> Track | None:
        if not self.autoplay or not self.suggestions:
            return None
        chosen = self.suggestions.pop(0)
        promoted = Track(
            queue_item_id=str(uuid.uuid4()),
            video_id=chosen.video_id,
            title=chosen.title,
            artist=chosen.artist,
            duration_ms=chosen.duration_ms,
            thumbnail_url=chosen.thumbnail_url,
            added_by="Autoplay",
        )
        self.queue.append(promoted)
        self._enter_buffering(len(self.queue) - 1, now_ms)
        return promoted

    def _record_recent(self, video_id: str) -> None:
        if not video_id:
            return
        if video_id in self.recent_video_ids:
            self.recent_video_ids.remove(video_id)
        self.recent_video_ids.append(video_id)
        if len(self.recent_video_ids) > MAX_RECENT_HISTORY:
            del self.recent_video_ids[: len(self.recent_video_ids) - MAX_RECENT_HISTORY]

    def _drop_suggestion_by_video_id(self, video_id: str) -> None:
        if not video_id or not self.suggestions:
            return
        self.suggestions = [t for t in self.suggestions if t.video_id != video_id]

    def _start_playback_scheduled(self, now_ms: int) -> None:
        self.status = "PLAYING"
        self.anchor_server_time_ms = now_ms + self.start_lead_ms()

    def _find_index(self, queue_item_id: str) -> int:
        for i, item in enumerate(self.queue):
            if item.queue_item_id == queue_item_id:
                return i
        return -1

    @staticmethod
    def _clamp_position(pos_ms: int, track: Track) -> int:
        if track.duration_ms > 0:
            return max(0, min(pos_ms, track.duration_ms))
        return max(0, pos_ms)
