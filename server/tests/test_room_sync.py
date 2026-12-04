"""Unit and WebSocket integration tests for JamWave room sync server."""

from __future__ import annotations

import sys
from pathlib import Path

from fastapi.testclient import TestClient

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))

import main as server_main
from sync_core import RoomState


def test_simultaneous_next_ignores_stale_double_skip() -> None:
    room = RoomState(room_code="JAM123")
    room.add_member("c1", "Alex", now_ms=1000)
    room.add_member("c2", "Sam", now_ms=1000)
    room.add_track(
        video_id="vid1",
        title="Track 1",
        artist="A",
        duration_ms=180_000,
        thumbnail_url="",
        added_by="Alex",
        now_ms=1100,
    )
    room.add_track(
        video_id="vid2",
        title="Track 2",
        artist="B",
        duration_ms=180_000,
        thumbnail_url="",
        added_by="Sam",
        now_ms=1200,
    )
    room.add_track(
        video_id="vid3",
        title="Track 3",
        artist="C",
        duration_ms=180_000,
        thumbnail_url="",
        added_by="Sam",
        now_ms=1300,
    )

    version_before_skip = room.state_version
    assert room.track_index == 0
    assert room.next_track(version_before_skip, "Alex", now_ms=2000) is True
    assert room.track_index == 1
    # Second user's concurrent skip carrying stale version must be rejected.
    assert room.next_track(version_before_skip, "Sam", now_ms=2050) is False
    assert room.track_index == 1


def test_readiness_barrier_and_scheduled_start() -> None:
    room = RoomState(room_code="JAM123")
    room.add_member("c1", "Alex", now_ms=1000)
    room.add_member("c2", "Sam", now_ms=1000)
    room.members["c1"].rtt_ms = 50
    room.members["c2"].rtt_ms = 240  # max RTT -> lead = min(1200, max(350, 240 + 150)) = 390ms

    track = room.add_track(
        video_id="vid1",
        title="Track 1",
        artist="A",
        duration_ms=120_000,
        thumbnail_url="",
        added_by="Alex",
        now_ms=1100,
    )
    assert room.status == "BUFFERING"

    # First client ready shouldn't start playback yet.
    assert room.mark_ready("c1", track.queue_item_id, now_ms=1500) is False
    assert room.status == "BUFFERING"

    # Second client ready starts playback with dynamic RTT lead time.
    assert room.mark_ready("c2", track.queue_item_id, now_ms=1800) is True
    assert room.status == "PLAYING"
    assert room.anchor_position_ms == 0
    assert room.anchor_server_time_ms == 1800 + 390
    assert room.compute_position_ms(now_ms=1800 + 390 + 5000) == 5000


def test_seek_while_playing_and_paused() -> None:
    room = RoomState(room_code="JAM123")
    room.add_member("c1", "Alex", now_ms=1000)
    track = room.add_track(
        video_id="vid1",
        title="Track 1",
        artist="A",
        duration_ms=100_000,
        thumbnail_url="",
        added_by="Alex",
        now_ms=1100,
    )
    room.mark_ready("c1", track.queue_item_id, now_ms=1200)
    assert room.status == "PLAYING"

    assert room.seek(45_000, "Alex", now_ms=2000) is True
    assert room.anchor_position_ms == 45_000
    assert room.anchor_server_time_ms > 2000

    assert room.pause(room.state_version, 46_000, "Alex", now_ms=3000) is True
    assert room.status == "PAUSED"
    assert room.seek(12_000, "Alex", now_ms=4000) is True
    assert room.status == "PAUSED"
    assert room.anchor_position_ms == 12_000
    assert room.anchor_server_time_ms == 4000


def test_websocket_ping_pong_and_barrier_flow() -> None:
    server_main.hub.rooms.clear()
    server_main.hub.sockets.clear()

    client = TestClient(server_main.app)
    health = client.get("/health")
    assert health.status_code == 200
    assert health.json()["ok"] is True

    with client.websocket_connect("/ws/TEST99?clientId=u1&name=Alex&create=true") as ws1:
        state1 = ws1.receive_json()
        assert state1["type"] == "ROOM_STATE"
        assert state1["roomCode"] == "TEST99"

        ws1.send_json({"type": "PING", "t1": 123456})
        pong = ws1.receive_json()
        assert pong["type"] == "PONG"
        assert pong["t1"] == 123456
        assert pong["t3"] >= pong["t2"]

        with client.websocket_connect("/ws/TEST99?clientId=u2&name=Sam") as ws2:
            # Drain join updates
            _ = ws1.receive_json()
            _ = ws2.receive_json()

            ws1.send_json(
                {
                    "type": "CMD_ADD_TRACK",
                    "baseStateVersion": 2,
                    "playNow": True,
                    "track": {
                        "videoId": "abc123",
                        "title": "Kesariya",
                        "artist": "Arijit",
                        "durationMs": 268000,
                        "thumbnailUrl": "https://img",
                    },
                }
            )
            buf1 = ws1.receive_json()
            buf2 = ws2.receive_json()
            assert buf1["status"] == "BUFFERING"
            assert buf2["status"] == "BUFFERING"
            item_id = buf1["queue"][0]["queueItemId"]

            ws1.send_json({"type": "CMD_CLIENT_READY", "queueItemId": item_id})
            # First ready should broadcast partial readiness to peers immediately.
            partial1 = ws1.receive_json()
            partial2 = ws2.receive_json()
            assert partial1["status"] == "BUFFERING"
            assert partial1["members"][0]["readyForItemId"] == item_id

            ws2.send_json({"type": "CMD_CLIENT_READY", "queueItemId": item_id})

            play1 = ws1.receive_json()
            play2 = ws2.receive_json()
            assert play1["status"] == "PLAYING"
            assert play2["status"] == "PLAYING"
            # The start is scheduled MIN_START_LEAD_MS ahead; serverNowMs is stamped a little later,
            # when the state is serialized, so allow for that gap on a slow machine.
            from sync_core import MIN_START_LEAD_MS
            assert play1["anchorServerTimeMs"] >= play1["serverNowMs"] + MIN_START_LEAD_MS - 100


def test_move_track_preserves_currently_playing_index() -> None:
    room = RoomState(room_code="JAM123")
    room.add_member("c1", "Alex", now_ms=1000)
    t1 = room.add_track(
        video_id="v1", title="One", artist="A", duration_ms=100_000,
        thumbnail_url="", added_by="Alex", now_ms=1100,
    )
    t2 = room.add_track(
        video_id="v2", title="Two", artist="B", duration_ms=100_000,
        thumbnail_url="", added_by="Alex", now_ms=1200,
    )
    t3 = room.add_track(
        video_id="v3", title="Three", artist="C", duration_ms=100_000,
        thumbnail_url="", added_by="Alex", now_ms=1300,
    )
    room.mark_ready("c1", t1.queue_item_id, now_ms=1400)
    assert room.status == "PLAYING"
    assert room.track_index == 0

    # Move Track 3 before Track 1 -> Track 1 remains active at index 1.
    assert room.move_track(t3.queue_item_id, 0, room.state_version, "Alex") is True
    assert [t.queue_item_id for t in room.queue] == [t3.queue_item_id, t1.queue_item_id, t2.queue_item_id]
    assert room.track_index == 1
    assert room.current_track().queue_item_id == t1.queue_item_id
    assert room.status == "PLAYING"

    # Move currently playing Track 1 to index 2 -> trackIndex follows it cleanly.
    assert room.move_track(t1.queue_item_id, 2, room.state_version, "Alex") is True
    assert [t.queue_item_id for t in room.queue] == [t3.queue_item_id, t2.queue_item_id, t1.queue_item_id]
    assert room.track_index == 2


def test_insert_at_index_restores_removed_track_without_interrupting() -> None:
    room = RoomState(room_code="JAM123")
    room.add_member("c1", "Alex", now_ms=1000)
    t1 = room.add_track(
        video_id="v1", title="One", artist="A", duration_ms=100_000,
        thumbnail_url="", added_by="Alex", now_ms=1100,
    )
    t2 = room.add_track(
        video_id="v2", title="Two", artist="B", duration_ms=100_000,
        thumbnail_url="", added_by="Alex", now_ms=1200,
    )
    t3 = room.add_track(
        video_id="v3", title="Three", artist="C", duration_ms=100_000,
        thumbnail_url="", added_by="Alex", now_ms=1300,
    )
    room.mark_ready("c1", t1.queue_item_id, now_ms=1400)
    assert room.remove_track(t2.queue_item_id, room.state_version, "Alex", now_ms=1500) is True
    assert [t.video_id for t in room.queue] == ["v1", "v3"]

    # Undo restores "Two" back to index 1 while "One" stays playing at index 0.
    room.add_track(
        video_id="v2", title="Two", artist="B", duration_ms=100_000,
        thumbnail_url="", added_by="Alex", play_now=False, insert_index=1, now_ms=1600,
    )
    assert [t.video_id for t in room.queue] == ["v1", "v2", "v3"]
    assert room.track_index == 0
    assert room.status == "PLAYING"


def test_rename_member_updates_live_member_and_version() -> None:
    room = RoomState(room_code="JAM123")
    room.add_member("c1", "OldName", now_ms=1000)
    prev_ver = room.state_version

    assert room.rename_member("c1", "NewName") is True
    assert room.members["c1"].name == "NewName"
    assert room.state_version == prev_ver + 1
    assert room.last_action_label == "renamed to NewName"


def test_join_and_root_redirect_to_the_website() -> None:
    with TestClient(server_main.app, follow_redirects=False) as client:
        res = client.get("/join/jam-42x")
        assert res.status_code == 302
        assert res.headers["location"] == f"{server_main.WEB_URL}/join/JAM42X"
        assert client.get("/join/---").status_code == 400
        assert client.get("/").headers["location"] == f"{server_main.WEB_URL}/"
        # Releases are no longer served by the sync server.
        assert client.get("/version.json").status_code == 404
        assert client.get("/downloads/jamwave-latest.apk").status_code == 404


def test_assetlinks_serves_android_app_links_manifest() -> None:
    with TestClient(server_main.app) as client:
        res = client.get("/.well-known/assetlinks.json")
        assert res.status_code == 200
        payload = res.json()
        assert len(payload) == 1
        assert payload[0]["target"]["package_name"] == "com.spongycode.jamwave"
        assert server_main.RELEASE_ANDROID_SHA256 in payload[0]["target"]["sha256_cert_fingerprints"]
        assert server_main.DEBUG_ANDROID_SHA256 in payload[0]["target"]["sha256_cert_fingerprints"]


def test_cannot_join_nonexistent_room_without_create() -> None:
    server_main.hub.rooms.clear()
    server_main.hub.sockets.clear()

    with TestClient(server_main.app) as client:
        missing = client.get("/rooms/FAKE99")
        assert missing.status_code == 404
        assert missing.json()["exists"] is False

        with client.websocket_connect("/ws/FAKE99?clientId=u1&name=Intruder") as ws:
            err = ws.receive_json()
            assert err["type"] == "ROOM_ERROR"
            assert err["code"] == "ROOM_NOT_FOUND"
        assert "FAKE99" not in server_main.hub.rooms

        with client.websocket_connect("/ws/REAL99?clientId=host&name=Alex&create=true") as host_ws:
            state = host_ws.receive_json()
            assert state["roomCode"] == "REAL99"
            check = client.get("/rooms/REAL99")
            assert check.status_code == 200
            assert check.json()["exists"] is True
            assert check.json()["memberCount"] == 1

            with client.websocket_connect("/ws/REAL99?clientId=guest&name=Sam") as guest_ws:
                guest_state = guest_ws.receive_json()
                assert guest_state["roomCode"] == "REAL99"
                assert len(guest_state["members"]) == 2


def test_autoplay_promotes_suggestion_once_when_queue_ends() -> None:
    room = RoomState(room_code="AUTO99")
    room.add_member("c1", "Alex", now_ms=1000)
    room.add_member("c2", "Sam", now_ms=1000)
    t1 = room.add_track(
        video_id="v1",
        title="First Song",
        artist="Artist 1",
        duration_ms=180_000,
        thumbnail_url="",
        added_by="Alex",
        now_ms=1100,
    )
    assert room.set_suggestions(
        "v1",
        [
            {"videoId": "v1", "title": "Duplicate", "artist": "Artist 1", "durationMs": 180_000},
            {"videoId": "sug1", "title": "Radio One", "artist": "Artist 2", "durationMs": 200_000},
            {"videoId": "sug2", "title": "Radio Two", "artist": "Artist 3", "durationMs": 210_000},
        ],
    ) is True
    assert [t.video_id for t in room.suggestions] == ["sug1", "sug2"]

    room.mark_ready("c1", t1.queue_item_id, now_ms=1200)
    room.mark_ready("c2", t1.queue_item_id, now_ms=1200)
    assert room.status == "PLAYING"

    ver_at_end = room.state_version
    assert room.track_ended(t1.queue_item_id, ver_at_end, "Alex", now_ms=5000) is True
    # Concurrent peer reporting track_ended with stale version must be ignored.
    assert room.track_ended(t1.queue_item_id, ver_at_end, "Sam", now_ms=5010) is False

    assert room.status == "BUFFERING"
    assert [t.video_id for t in room.queue] == ["v1", "sug1"]
    assert room.current_track().video_id == "sug1"
    assert room.current_track().added_by == "Autoplay"
    assert [t.video_id for t in room.suggestions] == ["sug2"]


def test_next_track_uses_suggestion_when_autoplay_on_and_respects_toggle() -> None:
    room = RoomState(room_code="AUTO88")
    room.add_member("c1", "Alex", now_ms=1000)
    t1 = room.add_track(
        video_id="v1",
        title="One",
        artist="A",
        duration_ms=100_000,
        thumbnail_url="",
        added_by="Alex",
        now_ms=1100,
    )
    room.set_suggestions(
        "v1",
        [
            {"videoId": "sug1", "title": "Next Vibe", "artist": "B", "durationMs": 120_000},
            {"videoId": "sug2", "title": "Later Vibe", "artist": "C", "durationMs": 140_000},
        ],
    )

    assert room.next_track(room.state_version, "Alex", now_ms=2000) is True
    assert room.current_track().video_id == "sug1"
    assert [t.video_id for t in room.suggestions] == ["sug2"]

    assert room.set_autoplay(False, "Alex") is True
    assert room.next_track(room.state_version, "Alex", now_ms=3000) is False
    assert room.track_ended(room.current_track().queue_item_id, room.state_version, "Alex", now_ms=4000) is True
    assert room.status == "PAUSED"
    assert room.last_action_label == "finished queue"
    assert t1.queue_item_id != room.current_track().queue_item_id


def test_websocket_syncs_suggestions_and_autoplay_across_clients() -> None:
    server_main.hub.rooms.clear()
    server_main.hub.sockets.clear()

    with TestClient(server_main.app) as client:
        with client.websocket_connect("/ws/SUG99?clientId=u1&name=Alex&create=true") as ws1:
            _ = ws1.receive_json()
            with client.websocket_connect("/ws/SUG99?clientId=u2&name=Sam") as ws2:
                _ = ws1.receive_json()
                _ = ws2.receive_json()

                ws1.send_json(
                    {
                        "type": "CMD_ADD_TRACK",
                        "baseStateVersion": 2,
                        "playNow": True,
                        "track": {
                            "videoId": "seed1",
                            "title": "Seed Song",
                            "artist": "Arijit",
                            "durationMs": 200_000,
                            "thumbnailUrl": "",
                        },
                    }
                )
                s1 = ws1.receive_json()
                _ = ws2.receive_json()
                assert s1["suggestionsSupported"] is True
                assert s1["autoplay"] is True

                ws1.send_json(
                    {
                        "type": "CMD_SET_SUGGESTIONS",
                        "seedVideoId": "seed1",
                        "tracks": [
                            {"videoId": "sugA", "title": "Auto A", "artist": "Artist A", "durationMs": 190_000},
                            {"videoId": "sugB", "title": "Auto B", "artist": "Artist B", "durationMs": 210_000},
                        ],
                    }
                )
                b1 = ws1.receive_json()
                b2 = ws2.receive_json()
                assert [t["videoId"] for t in b1["suggestions"]] == ["sugA", "sugB"]
                assert [t["videoId"] for t in b2["suggestions"]] == ["sugA", "sugB"]
                # Updating suggestions must not advance playback stateVersion.
                assert b1["stateVersion"] == s1["stateVersion"]

                ws2.send_json({"type": "CMD_SET_AUTOPLAY", "enabled": False})
                t1 = ws1.receive_json()
                t2 = ws2.receive_json()
                assert t1["autoplay"] is False
                assert t2["autoplay"] is False

                ws1.send_json({"type": "CMD_DISMISS_SUGGESTION", "videoId": "sugA"})
                d1 = ws1.receive_json()
                d2 = ws2.receive_json()
                assert [t["videoId"] for t in d1["suggestions"]] == ["sugB"]
                assert [t["videoId"] for t in d2["suggestions"]] == ["sugB"]


def test_limits_reject_room_floods_and_full_rooms(monkeypatch) -> None:
    monkeypatch.setattr(server_main, "MAX_ROOM_CREATES_PER_IP", 2)
    monkeypatch.setattr(server_main, "MAX_MEMBERS_PER_ROOM", 1)
    server_main.hub.room_creates.clear()
    with TestClient(server_main.app) as client:
        for i in range(2):
            with client.websocket_connect(f"/ws/LIMIT{i}?clientId=c{i}&name=A&create=true") as ws:
                assert ws.receive_json()["type"] == "ROOM_STATE"
        with client.websocket_connect("/ws/LIMIT9?clientId=c9&name=A&create=true") as ws:
            msg = ws.receive_json()
            assert msg["type"] == "ROOM_ERROR" and msg["code"] == "RATE_LIMITED"
        server_main.hub.room_creates.clear()
        with client.websocket_connect("/ws/FULL1?clientId=a&name=A&create=true") as first:
            assert first.receive_json()["type"] == "ROOM_STATE"
            with client.websocket_connect("/ws/FULL1?clientId=b&name=B") as second:
                msg = second.receive_json()
                assert msg["type"] == "ROOM_ERROR" and msg["code"] == "ROOM_FULL"
    server_main.hub.room_creates.clear()


def test_token_bucket_refills() -> None:
    bucket = server_main.TokenBucket(2, 1000.0)
    assert bucket.take() and bucket.take()
    bucket.updated -= 0.01  # 10 ms at 1000/s refills the bucket
    assert bucket.take()


def _bulk(n: int, prefix: str = "p") -> list[dict]:
    return [{"video_id": f"{prefix}{i}", "title": f"Song {i}", "artist": "X", "duration_ms": 200_000} for i in range(n)]


def test_add_tracks_appends_or_inserts_next_as_one_action() -> None:
    room = RoomState(room_code="PLAY01")
    room.add_member("c1", "Alex", now_ms=1000)
    # Empty room: the first imported track starts.
    room.add_tracks(_bulk(3), added_by="Alex", label="Road Trip", now_ms=1100)
    assert [t.video_id for t in room.queue] == ["p0", "p1", "p2"]
    assert room.track_index == 0 and room.status == "BUFFERING"
    assert room.last_action_label == "playing Road Trip (3 tracks)"
    version = room.state_version
    # "next" lands right after the current track, in order, with a single version bump.
    room.add_tracks(_bulk(2, "n"), added_by="Sam", position="next", label="Chill", now_ms=1200)
    assert [t.video_id for t in room.queue] == ["p0", "n0", "n1", "p1", "p2"]
    assert room.track_index == 0
    assert room.state_version == version + 1
    assert room.last_action_by == "Sam" and room.last_action_label == "added Chill (2 tracks)"
    room.add_tracks(_bulk(1, "s"), added_by="Sam", label="Single", now_ms=1300)
    assert room.last_action_label == "added Single (1 track)"


def test_websocket_add_tracks_caps_and_validates() -> None:
    with TestClient(server_main.app) as client:
        with client.websocket_connect("/ws/BULK01?clientId=b1&name=Bo&create=true") as ws:
            ws.receive_json()
            tracks = [{"videoId": f"v{i}", "title": f"T{i}"} for i in range(250)] + [{"videoId": "", "title": "bad"}]
            ws.send_json({"type": "CMD_ADD_TRACKS", "tracks": tracks, "label": "Big"})
            state = ws.receive_json()
            while state.get("type") != "ROOM_STATE" or not state.get("queue"):
                state = ws.receive_json()
            assert len(state["queue"]) == server_main.MAX_TRACKS_PER_ADD
            assert state["lastActionLabel"] == f"playing Big ({server_main.MAX_TRACKS_PER_ADD} tracks)"


def test_unnormalized_room_code_member_leaves_cleanly() -> None:
    # Regression: "/ws/abc-12" joined room ABC12 but disconnect looked up "ABC-12", leaving a ghost.
    import time as _time

    server_main.hub.room_creates.clear()
    with TestClient(server_main.app) as client:
        with client.websocket_connect("/ws/abc-12?clientId=g1&name=Ghost&create=true") as ws:
            assert ws.receive_json()["roomCode"] == "ABC12"
            ws.send_json({"type": "CMD_RENAME", "name": "Renamed"})
            assert ws.receive_json()["members"][0]["name"] == "Renamed"
        deadline = _time.monotonic() + 1.0
        room = server_main.hub.rooms.get("ABC12")
        while _time.monotonic() < deadline and (
            room is None or "g1" in room.members or "ABC12" not in server_main.hub.cleanup_tasks
        ):
            _time.sleep(0.01)
            room = server_main.hub.rooms.get("ABC12")
        assert room is not None and "g1" not in room.members
        assert "ABC12" in server_main.hub.cleanup_tasks


def test_barrier_still_times_out_after_a_join_during_buffering(monkeypatch) -> None:
    # Regression: a join bumped state_version and turned the pending barrier timeout into a no-op.
    import time as _time

    monkeypatch.setattr(server_main, "BARRIER_TIMEOUT_SECONDS", 0.2)
    server_main.hub.room_creates.clear()
    with TestClient(server_main.app) as client:
        with client.websocket_connect("/ws/BARR01?clientId=a&name=A&create=true") as a:
            a.receive_json()
            a.send_json({"type": "CMD_ADD_TRACK", "track": {"videoId": "v1", "title": "T", "durationMs": 100000}})
            assert a.receive_json()["status"] == "BUFFERING"
            with client.websocket_connect("/ws/BARR01?clientId=b&name=B") as b:
                b.receive_json()
                # Poll rather than sleep a fixed time: CI runners can be slow.
                deadline = _time.monotonic() + 3.0
                while server_main.hub.rooms["BARR01"].status != "PLAYING" and _time.monotonic() < deadline:
                    _time.sleep(0.05)
                assert server_main.hub.rooms["BARR01"].status == "PLAYING"


def test_single_track_fields_are_length_capped() -> None:
    from sync_core import MAX_TITLE_LEN, clean_track_input

    clean = clean_track_input({"videoId": "v" * 100, "title": "t" * 5000, "artist": "a" * 5000, "thumbnailUrl": "u" * 5000})
    assert clean is not None
    assert len(clean["video_id"]) == 32 and len(clean["title"]) == MAX_TITLE_LEN
    assert len(clean["artist"]) == 200 and len(clean["thumbnail_url"]) == 500
    assert clean_track_input({"videoId": "", "title": "x"}) is None
    assert clean_track_input("not a dict") is None


def test_track_ended_ignores_unrelated_version_changes() -> None:
    room = RoomState(room_code="END001")
    room.add_member("a", "A", now_ms=0)
    first = room.add_track(video_id="v1", title="One", artist="", duration_ms=1000, thumbnail_url="", added_by="A", now_ms=0)
    room.add_track(video_id="v2", title="Two", artist="", duration_ms=1000, thumbnail_url="", added_by="A", now_ms=0)
    stale = room.state_version
    room.rename_member("a", "Alex")  # an unrelated change in flight
    assert room.track_ended(first.queue_item_id, stale, "Alex", now_ms=2000) is True
    assert room.current_track().video_id == "v2"
    assert room.track_ended(first.queue_item_id, room.state_version, "Alex", now_ms=2100) is False


def test_removing_the_playing_last_track_stops_instead_of_replaying() -> None:
    room = RoomState(room_code="REM001")
    room.add_member("a", "A", now_ms=0)
    room.add_track(video_id="v1", title="One", artist="", duration_ms=1000, thumbnail_url="", added_by="A", now_ms=0)
    last = room.add_track(video_id="v2", title="Two", artist="", duration_ms=5000, thumbnail_url="", added_by="A", now_ms=0)
    room.next_track(room.state_version, "A", now_ms=10)
    assert room.current_track().queue_item_id == last.queue_item_id
    assert room.remove_track(last.queue_item_id, 0, "A", now_ms=20) is True  # stale version is fine
    assert room.status == "PAUSED" and room.track_index == 0
    assert room.anchor_position_ms == room.queue[0].duration_ms


def test_usage_events_are_anonymous_and_summarize(monkeypatch, tmp_path) -> None:
    import json as _json
    import time as _time

    import analytics
    import stats

    log = analytics.EventLog(str(tmp_path))
    monkeypatch.setattr(server_main, "events", log)
    monkeypatch.setattr(server_main, "EMPTY_ROOM_TTL_SECONDS", 0.1)
    server_main.hub.room_creates.clear()
    web_ua = {"user-agent": "Mozilla/5.0 (iPhone) Safari"}
    android_ua = {"user-agent": "okhttp/4.12.0"}
    with TestClient(server_main.app) as client:
        with client.websocket_connect("/ws/EVT01?clientId=webdev&name=Secret%20Name&create=true", headers=web_ua) as a:
            a.receive_json()
            with client.websocket_connect("/ws/EVT01?clientId=phone7&name=Other", headers=android_ua) as b:
                b.receive_json()
                a.receive_json()
                b.send_json({"type": "CMD_ADD_TRACKS", "tracks": [{"videoId": "v1", "title": "Hidden Song"}, {"videoId": "v2", "title": "T2"}]})
                b.receive_json()
            with client.websocket_connect("/ws/EVT01?clientId=bot-x&name=bot") as c:
                c.receive_json()
        with client.websocket_connect("/ws/NOPE1?clientId=z&name=Z") as d:
            d.receive_json()
        deadline = _time.monotonic() + 3.0
        while "EVT01" in server_main.hub.rooms and _time.monotonic() < deadline:
            _time.sleep(0.05)

    text = "".join(p.read_text() for p in tmp_path.glob("events-*.jsonl"))
    for private in ("EVT01", "webdev", "phone7", "Secret", "Hidden Song", "testclient", "127.0.0.1"):
        assert private not in text
    evs = [_json.loads(line) for line in text.splitlines()]
    kinds = {e["kind"] for e in evs if e["ev"] == "join"}
    assert kinds == {"web", "android", "bot"}
    assert any(e["ev"] == "cmd" and e["cmd"] == "add_tracks" and e["tracks"] == 2 for e in evs)
    assert any(e["ev"] == "rejected" and e["reason"] == "room_not_found" for e in evs)
    closed = [e for e in evs if e["ev"] == "room_closed"]
    assert closed and closed[0]["human_peak"] == 2

    rows = stats.summarize(evs, bots=False, bucket=10, seen=stats.first_seen(tmp_path))
    assert len(rows) == 1
    row = rows[0]
    assert (row["devices"], row["web"], row["android"], row["new"]) == (2, 1, 1, 2)
    assert (row["rooms"], row["together"], row["tracks"], row["playlists"]) == (1, 1, 2, 1)
    assert row["peak"] == 2


def test_usage_events_off_without_a_directory(tmp_path) -> None:
    import analytics

    log = analytics.EventLog(None)
    log.room_created("ABC")
    log.joined("ABC", "c", "web", 1, 1)
    assert not log.enabled
    assert analytics.client_kind("bot-a", "Mozilla") == "bot"
    assert analytics.client_kind("x", "okhttp/4") == "android"
    assert analytics.client_kind("x", "Mozilla/5.0") == "web"


def test_public_room_host_token_and_visibility() -> None:
    server_main.hub.room_creates.clear()
    with TestClient(server_main.app) as client:
        with client.websocket_connect("/ws/PUB001?clientId=h1&name=Host&create=true") as host_ws:
            host_state = host_ws.receive_json()
            assert host_state["isPublic"] is False
            host_token = host_state.get("hostToken")
            assert isinstance(host_token, str) and len(host_token) >= 16

            with client.websocket_connect("/ws/PUB001?clientId=g2&name=Guest") as guest_ws:
                guest_state = guest_ws.receive_json()
                host_ws.receive_json()
                assert "hostToken" not in guest_state
                assert guest_state["isPublic"] is False

                # Guest cannot toggle room visibility without the hostToken.
                guest_ws.send_json({"type": "CMD_SET_PUBLIC", "isPublic": True, "hostToken": "fake"})
                host_ws.send_json({"type": "CMD_SET_PUBLIC", "isPublic": True, "hostToken": host_token})
                updated = host_ws.receive_json()
                guest_updated = guest_ws.receive_json()
                assert updated["isPublic"] is True
                assert guest_updated["isPublic"] is True
                assert "hostToken" not in updated

                res = client.get("/public-rooms")
                assert res.status_code == 200
                codes = [r["roomCode"] for r in res.json()["rooms"]]
                assert "PUB001" in codes

                host_ws.send_json({"type": "CMD_SET_PUBLIC", "isPublic": False, "hostToken": host_token})
                assert host_ws.receive_json()["isPublic"] is False
                res_after = client.get("/public-rooms")
                assert res_after.status_code == 200
                assert "PUB001" not in [r["roomCode"] for r in res_after.json()["rooms"]]


def test_my_rooms_status_endpoint() -> None:
    server_main.hub.room_creates.clear()
    with TestClient(server_main.app) as client:
        with client.websocket_connect("/ws/MYR001?clientId=m1&name=Alice&create=true") as ws:
            ws.receive_json()
            res = client.post("/my-rooms", json={"codes": ["myr-001", "NOPE99", "MYR001"]})
            assert res.status_code == 200
            rooms = res.json()["rooms"]
            assert len(rooms) == 1
            assert rooms[0]["roomCode"] == "MYR001"
            assert rooms[0]["isPublic"] is False
            assert rooms[0]["memberCount"] == 1


def test_reaction_broadcast_and_allowlist() -> None:
    server_main.hub.room_creates.clear()
    with TestClient(server_main.app) as client:
        with client.websocket_connect("/ws/REACT1?clientId=r1&name=One&create=true") as ws1:
            initial = ws1.receive_json()
            assert "👎" in initial["reactionEmojis"]
            with client.websocket_connect("/ws/REACT1?clientId=r2&name=Two") as ws2:
                ws2.receive_json()
                ws1.receive_json()
                ws1.send_json({"type": "CMD_REACT", "emoji": "bad-text"})
                ws1.send_json({"type": "CMD_REACT", "emoji": "👎"})
                ev = ws2.receive_json()
                assert ev == {"type": "REACTION", "clientId": "r1", "name": "One", "emoji": "👎"}
