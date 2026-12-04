"""FastAPI WebSocket server for JamWave room state and millisecond clock sync."""

from __future__ import annotations

import asyncio
import ipaddress
import json
import os
import re
import secrets
import time
from collections import deque
from contextlib import asynccontextmanager
from typing import Any

from fastapi import Body, FastAPI, Query, Request, WebSocket, WebSocketDisconnect
from fastapi.middleware.cors import CORSMiddleware
from fastapi.responses import JSONResponse, RedirectResponse

from analytics import EventLog, client_kind
from sync_core import REACTION_EMOJIS, RoomState, clean_track_input, monotonic_server_ms

BARRIER_TIMEOUT_SECONDS = 5.0
EMPTY_ROOM_TTL_SECONDS = 120.0
# The website (landing page, web player, invite pages, app downloads). This server only hands
# browsers over to it; releases are published on GitHub and served through the website.
WEB_URL = os.environ.get("JAMWAVE_WEB_URL", "https://jamwave.pages.dev").rstrip("/")
RELEASE_ANDROID_SHA256 = (
    "35:28:73:DC:C7:A6:06:B0:3B:26:D3:15:91:9E:2C:D1:"
    "42:DB:22:1E:8B:FB:5E:7C:2C:1A:0A:E4:F1:5D:8B:77"
)
DEBUG_ANDROID_SHA256 = (
    "50:74:9B:C1:15:79:E0:9C:1D:CB:FE:7F:93:EB:24:AB:"
    "FA:FD:C4:95:D8:9B:C9:08:D6:C9:9C:11:02:C0:8D:FA"
)
DEFAULT_ANDROID_SHA256 = f"{RELEASE_ANDROID_SHA256},{DEBUG_ANDROID_SHA256}"


def _env_int(name: str, default: int) -> int:
    try:
        return int(os.environ.get(name, default))
    except ValueError:
        return default


# Abuse limits for a public server. Client IPs come from X-Forwarded-For when uvicorn runs with
# --proxy-headers behind Caddy (see deploy/jamwave.service). Tunable via environment variables.
MAX_ROOMS = _env_int("JAMWAVE_MAX_ROOMS", 1000)
MAX_MEMBERS_PER_ROOM = _env_int("JAMWAVE_MAX_MEMBERS_PER_ROOM", 50)
# Generous per network: mobile carriers (CGNAT) and campus Wi-Fi put many people behind one IP.
MAX_SOCKETS_PER_IP = _env_int("JAMWAVE_MAX_SOCKETS_PER_IP", 200)
MAX_ROOM_CREATES_PER_IP = _env_int("JAMWAVE_MAX_ROOM_CREATES_PER_IP", 60)
MAX_ROOM_LOOKUPS_PER_MINUTE = _env_int("JAMWAVE_MAX_ROOM_LOOKUPS_PER_MINUTE", 30)
ROOM_CREATE_WINDOW_SECONDS = 600.0
MAX_QUEUE_LENGTH = _env_int("JAMWAVE_MAX_QUEUE_LENGTH", 500)
MAX_TRACKS_PER_ADD = 200  # one CMD_ADD_TRACKS (playlist import)
MAX_MESSAGE_BYTES = 64 * 1024
# Per-socket token bucket: clock-sync bursts are 6 pings, so a burst of 60 is generous.
MESSAGE_BURST = 60
MESSAGE_REFILL_PER_SECOND = 20.0
CLOSE_LIMITED = 4429

# Anonymous usage events (see analytics.py). Off unless JAMWAVE_EVENTS_DIR is set.
events = EventLog(os.environ.get("JAMWAVE_EVENTS_DIR"), _env_int("JAMWAVE_EVENTS_KEEP_DAYS", 90))


def normalize_room_code(raw: str) -> str:
    """The one place room codes are cleaned; every hub method receives the normalized code."""
    return re.sub(r"[^A-Z0-9]", "", raw.strip().upper())[:8]


def ip_key(ip: str) -> str:
    """Per-network key for limits: IPv4 as is, IPv6 by its /64 (one subscriber's prefix)."""
    try:
        addr = ipaddress.ip_address(ip.split("%")[0])
    except ValueError:
        return ip
    if addr.version == 6:
        if addr.ipv4_mapped is not None:
            return str(addr.ipv4_mapped)
        return str(ipaddress.ip_network(f"{addr}/64", strict=False))
    return str(addr)


class TokenBucket:
    def __init__(self, capacity: float, refill_per_second: float) -> None:
        self.capacity = capacity
        self.tokens = capacity
        self.refill = refill_per_second
        self.updated = time.monotonic()

    def take(self) -> bool:
        now = time.monotonic()
        self.tokens = min(self.capacity, self.tokens + (now - self.updated) * self.refill)
        self.updated = now
        if self.tokens < 1:
            return False
        self.tokens -= 1
        return True


class RoomHub:
    """Manages active rooms, WebSocket connections, and barrier timers."""

    def __init__(self) -> None:
        self.rooms: dict[str, RoomState] = {}
        self.sockets: dict[str, dict[str, WebSocket]] = {}
        self.barrier_tasks: dict[str, asyncio.Task[None]] = {}
        self.cleanup_tasks: dict[str, asyncio.Task[None]] = {}
        self.sockets_per_ip: dict[str, int] = {}
        self.room_creates: dict[str, deque[float]] = {}

    def _creates_allowed(self, ip: str) -> bool:
        now = time.monotonic()
        recent = self.room_creates.setdefault(ip, deque())
        self._prune_creates(recent, now)
        if len(recent) >= MAX_ROOM_CREATES_PER_IP:
            return False
        recent.append(now)
        return True

    @staticmethod
    def _prune_creates(recent: deque[float], now: float) -> None:
        while recent and now - recent[0] > ROOM_CREATE_WINDOW_SECONDS:
            recent.popleft()

    def acquire_ip(self, ip: str) -> bool:
        count = self.sockets_per_ip.get(ip, 0)
        if count >= MAX_SOCKETS_PER_IP:
            return False
        self.sockets_per_ip[ip] = count + 1
        return True

    def release_ip(self, ip: str) -> None:
        count = self.sockets_per_ip.get(ip, 0) - 1
        if count > 0:
            self.sockets_per_ip[ip] = count
        else:
            self.sockets_per_ip.pop(ip, None)
            recent = self.room_creates.get(ip)
            if recent is not None:
                self._prune_creates(recent, time.monotonic())
                if not recent:
                    self.room_creates.pop(ip, None)

    async def reject(self, ws: WebSocket, code: str, message: str, close_code: int = CLOSE_LIMITED) -> None:
        await self._safe_send(ws, {"type": "ROOM_ERROR", "code": code, "message": message})
        await ws.close(code=close_code, reason=message)

    async def shutdown(self) -> None:
        for task in [*self.barrier_tasks.values(), *self.cleanup_tasks.values()]:
            task.cancel()
        self.barrier_tasks.clear()
        self.cleanup_tasks.clear()

    async def connect(
        self,
        room_code: str,
        client_id: str,
        name: str,
        ws: WebSocket,
        *,
        create: bool = False,
        ip: str = "",
        kind: str = "other",
    ) -> RoomState | None:
        await ws.accept()
        code = room_code  # already normalized by room_websocket
        if len(code) < 3:
            await self._safe_send(
                ws,
                {
                    "type": "ROOM_ERROR",
                    "code": "INVALID_ROOM",
                    "message": "Invalid room code",
                },
            )
            await ws.close(code=4400, reason="Invalid room code")
            return None

        if code in self.cleanup_tasks:
            self.cleanup_tasks.pop(code).cancel()

        room = self.rooms.get(code)
        created_now = False
        if room is None:
            if not create:
                await self._safe_send(
                    ws,
                    {
                        "type": "ROOM_ERROR",
                        "code": "ROOM_NOT_FOUND",
                        "message": f"Room {code} does not exist or has expired",
                    },
                )
                await ws.close(code=4404, reason="Room not found")
                events.rejected("room_not_found")
                return None
            if len(self.rooms) >= MAX_ROOMS:
                await self.reject(ws, "SERVER_FULL", "The server is full right now, try again later")
                events.rejected("server_full")
                return None
            if not self._creates_allowed(ip):
                await self.reject(ws, "RATE_LIMITED", "Too many new rooms from this network, try again in a few minutes")
                events.rejected("too_many_rooms")
                return None
            room = RoomState(room_code=code, host_token=secrets.token_urlsafe(16))
            self.rooms[code] = room
            created_now = True
            events.room_created(code)

        room_sockets = self.sockets.setdefault(code, {})
        if client_id not in room_sockets and len(room.members) >= MAX_MEMBERS_PER_ROOM:
            await self.reject(ws, "ROOM_FULL", f"Room {code} is full")
            events.rejected("room_full")
            return None

        # Replace any stale socket for the same clientId on reconnect.
        old_ws = room_sockets.get(client_id)
        if old_ws is not None and old_ws is not ws:
            try:
                await old_ws.close()
            except Exception:
                pass

        room_sockets[client_id] = ws
        room.add_member(client_id=client_id, name=name)
        humans = sum(1 for cid in room_sockets if not cid.startswith("bot-"))
        events.joined(code, client_id, kind, len(room.members), humans)
        self._reschedule_barrier_if_buffering(code, room)
        if created_now and room.host_token:
            payload = room.to_payload()
            payload["hostToken"] = room.host_token
            await self._safe_send(ws, payload)
        else:
            await self.broadcast_state(code)
        return room

    async def disconnect(self, room_code: str, client_id: str, ws: WebSocket) -> None:
        code = room_code
        room = self.rooms.get(code)
        room_sockets = self.sockets.get(code)
        if room is None or room_sockets is None:
            return
        # Only remove if this exact socket is still the active one for client_id.
        if room_sockets.get(client_id) is not ws:
            return

        room_sockets.pop(client_id, None)
        room.remove_member(client_id)
        events.left(code, client_id, len(room.members))
        if room.members:
            self._reschedule_barrier_if_buffering(code, room)
            await self.broadcast_state(code)
        else:
            self._cancel_barrier(code)
            self.cleanup_tasks[code] = asyncio.create_task(self._expire_empty_room(code))

    async def handle_message(self, room_code: str, client_id: str, raw_text: str) -> None:
        code = room_code
        room = self.rooms.get(code)
        room_sockets = self.sockets.get(code, {})
        ws = room_sockets.get(client_id)
        if room is None or ws is None:
            return

        # Stamp arrival immediately before JSON parsing for lowest-jitter SNTP math.
        t2 = monotonic_server_ms()
        try:
            msg: dict[str, Any] = json.loads(raw_text)
        except json.JSONDecodeError:
            return

        msg_type = msg.get("type")
        if msg_type == "PING":
            t1 = msg.get("t1")
            if isinstance(t1, int):
                t3 = monotonic_server_ms()
                await self._safe_send(ws, {"type": "PONG", "t1": t1, "t2": t2, "t3": t3})
            return

        member = room.members.get(client_id)
        if member is None:
            return

        if msg_type == "CLOCK_REPORT":
            rtt = msg.get("rttMs")
            if isinstance(rtt, int) and 0 < rtt < 10_000:
                member.rtt_ms = rtt
            return

        if msg_type == "CMD_SEEKING":
            is_seeking = bool(msg.get("isSeeking", False))
            await self.broadcast_json(
                code,
                {
                    "type": "SEEKING_STATUS",
                    "clientId": client_id,
                    "name": member.name,
                    "isSeeking": is_seeking,
                },
                exclude_client_id=client_id,
            )
            return

        if msg_type == "CMD_REACT":
            emoji = str(msg.get("emoji") or "").strip()
            if emoji in REACTION_EMOJIS:
                await self.broadcast_json(
                    code,
                    {
                        "type": "REACTION",
                        "clientId": client_id,
                        "name": member.name,
                        "emoji": emoji,
                    },
                    exclude_client_id=client_id,
                )
            return

        if msg_type == "CMD_SET_SUGGESTIONS":
            seed = str(msg.get("seedVideoId") or "")
            raw_tracks = msg.get("tracks") or []
            if isinstance(raw_tracks, list) and room.set_suggestions(
                seed,
                raw_tracks,
                replace=bool(msg.get("replace", False)),
            ):
                room.last_action_by = None
                room.last_action_client_id = None
                room.last_action_label = None
                await self.broadcast_state(code)
            return

        if msg_type == "CMD_DISMISS_SUGGESTION":
            vid = str(msg.get("videoId") or "")
            if room.dismiss_suggestion(vid):
                room.last_action_by = None
                room.last_action_client_id = None
                room.last_action_label = None
                await self.broadcast_state(code)
            return

        prev_ready = member.ready_for_item_id
        queue_before = len(room.queue)
        changed = self._apply_room_command(room, client_id, member.name, msg, t2)
        if changed:
            if msg_type not in ("CMD_CLIENT_READY", "CMD_TRACK_ENDED"):
                events.command(code, client_id, str(msg_type), tracks=max(0, len(room.queue) - queue_before))
            if msg_type not in ("CMD_CLIENT_READY", "CMD_TRACK_ENDED"):
                room.last_action_client_id = client_id
            else:
                room.last_action_client_id = None
            if room.status == "BUFFERING":
                self._schedule_barrier(code, room.state_version)
            else:
                self._cancel_barrier(code)
            await self.broadcast_state(code)
        elif msg_type == "CMD_CLIENT_READY" and member.ready_for_item_id != prev_ready:
            # Broadcast partial readiness / late-joiner readiness so other members'
            # live status dots turn green immediately without resetting the barrier timer.
            room.last_action_client_id = None
            await self.broadcast_state(code)

    def _apply_room_command(
        self,
        room: RoomState,
        client_id: str,
        actor_name: str,
        msg: dict[str, Any],
        now_ms: int,
    ) -> bool:
        msg_type = msg.get("type")
        base_ver = msg.get("baseStateVersion")
        if not isinstance(base_ver, int):
            base_ver = -1

        if msg_type == "CMD_ADD_TRACK":
            clean = clean_track_input(msg.get("track"))
            if clean is None or len(room.queue) >= MAX_QUEUE_LENGTH:
                return False
            raw_insert_idx = msg.get("insertIndex")
            insert_idx = raw_insert_idx if isinstance(raw_insert_idx, int) else None
            room.add_track(
                video_id=clean["video_id"],
                title=clean["title"],
                artist=clean["artist"] or "Unknown",
                duration_ms=clean["duration_ms"],
                thumbnail_url=clean["thumbnail_url"],
                added_by=actor_name,
                play_now=bool(msg.get("playNow", False)),
                insert_index=insert_idx,
                now_ms=now_ms,
            )
            return True

        if msg_type == "CMD_ADD_TRACKS":
            raw = msg.get("tracks")
            if not isinstance(raw, list):
                return False
            room_left = MAX_QUEUE_LENGTH - len(room.queue)
            cleaned = [c for c in (clean_track_input(t) for t in raw[: min(MAX_TRACKS_PER_ADD, max(0, room_left))]) if c]
            for c in cleaned:
                c["artist"] = c["artist"] or "Unknown"
            if not cleaned:
                return False
            position = "next" if msg.get("position") == "next" else "end"
            label = str(msg.get("label") or "").strip()[:80]
            room.add_tracks(cleaned, added_by=actor_name, position=position, label=label, now_ms=now_ms)
            return True

        if msg_type == "CMD_SELECT_TRACK":
            return room.select_track(str(msg.get("queueItemId") or ""), base_ver, actor_name, now_ms)

        if msg_type == "CMD_REMOVE_TRACK":
            return room.remove_track(str(msg.get("queueItemId") or ""), base_ver, actor_name, now_ms)

        if msg_type == "CMD_MOVE_TRACK":
            to_idx = msg.get("toIndex")
            if not isinstance(to_idx, int):
                return False
            return room.move_track(str(msg.get("queueItemId") or ""), to_idx, base_ver, actor_name)

        if msg_type == "CMD_CLIENT_READY":
            return room.mark_ready(client_id, str(msg.get("queueItemId") or ""), now_ms)

        if msg_type == "CMD_PLAY":
            return room.play(base_ver, actor_name, now_ms)

        if msg_type == "CMD_PAUSE":
            pos = msg.get("positionMs")
            pos_int = int(pos) if isinstance(pos, (int, float)) else None
            return room.pause(base_ver, pos_int, actor_name, now_ms)

        if msg_type == "CMD_SEEK":
            pos = msg.get("positionMs")
            if not isinstance(pos, (int, float)):
                return False
            return room.seek(int(pos), actor_name, now_ms)

        if msg_type == "CMD_NEXT":
            return room.next_track(base_ver, actor_name, now_ms)

        if msg_type == "CMD_PREV":
            return room.prev_track(base_ver, actor_name, now_ms)

        if msg_type == "CMD_RENAME":
            return room.rename_member(client_id, str(msg.get("name") or ""))

        if msg_type == "CMD_SET_AUTOPLAY":
            return room.set_autoplay(bool(msg.get("enabled", True)), actor_name)

        if msg_type == "CMD_SET_PUBLIC":
            provided = str(msg.get("hostToken") or "")
            if not room.host_token or not provided or not secrets.compare_digest(provided, room.host_token):
                return False
            return room.set_public(bool(msg.get("isPublic", False)), actor_name)

        if msg_type == "CMD_TRACK_ENDED":
            return room.track_ended(str(msg.get("queueItemId") or ""), base_ver, actor_name, now_ms)

        return False

    def _reschedule_barrier_if_buffering(self, code: str, room: RoomState) -> None:
        # Joins and leaves bump state_version, which would turn a pending barrier timeout into a
        # no-op and leave the room buffering until every member reports ready.
        if room.status == "BUFFERING":
            self._schedule_barrier(code, room.state_version)

    def _schedule_barrier(self, code: str, expected_version: int) -> None:
        self._cancel_barrier(code)
        self.barrier_tasks[code] = asyncio.create_task(
            self._barrier_timeout(code, expected_version)
        )

    def _cancel_barrier(self, code: str) -> None:
        task = self.barrier_tasks.pop(code, None)
        if task is not None:
            task.cancel()

    async def _barrier_timeout(self, code: str, expected_version: int) -> None:
        try:
            await asyncio.sleep(BARRIER_TIMEOUT_SECONDS)
            room = self.rooms.get(code)
            if room is not None and room.force_start_after_barrier(expected_version):
                await self.broadcast_state(code)
        except asyncio.CancelledError:
            return

    async def _expire_empty_room(self, code: str) -> None:
        try:
            await asyncio.sleep(EMPTY_ROOM_TTL_SECONDS)
            room = self.rooms.get(code)
            if room is not None and not room.members:
                self.rooms.pop(code, None)
                self.sockets.pop(code, None)
                events.room_closed(code)
        except asyncio.CancelledError:
            return
        finally:
            if self.cleanup_tasks.get(code) is asyncio.current_task():
                self.cleanup_tasks.pop(code, None)

    async def broadcast_state(self, code: str) -> None:
        room = self.rooms.get(code)
        if room is not None:
            await self.broadcast_json(code, room.to_payload())

    async def broadcast_json(
        self,
        code: str,
        payload: dict[str, Any],
        exclude_client_id: str | None = None,
    ) -> None:
        targets = list(self.sockets.get(code, {}).items())
        if not targets:
            return
        encoded = json.dumps(payload)
        await asyncio.gather(
            *[
                self._safe_send_text(ws, encoded)
                for cid, ws in targets
                if cid != exclude_client_id
            ]
        )

    @staticmethod
    async def _safe_send(ws: WebSocket, payload: dict[str, Any]) -> None:
        await RoomHub._safe_send_text(ws, json.dumps(payload))

    @staticmethod
    async def _safe_send_text(ws: WebSocket, encoded: str) -> None:
        try:
            await ws.send_text(encoded)
        except Exception:
            pass


hub = RoomHub()


@asynccontextmanager
async def lifespan(_: FastAPI):
    events.server_started()
    yield
    await hub.shutdown()


app = FastAPI(title="JamWave Sync Server", version="0.1.0", lifespan=lifespan)
app.add_middleware(
    CORSMiddleware,
    allow_origins=["*"],
    allow_methods=["GET", "POST", "OPTIONS"],
    allow_headers=["Content-Type"],
)


@app.get("/health")
async def health() -> dict[str, Any]:
    return {
        "ok": True,
        "rooms": len(hub.rooms),
        "serverNowMs": monotonic_server_ms(),
    }


_room_lookups: dict[str, deque[float]] = {}


def _lookup_allowed(ip: str) -> bool:
    """Room codes are the only access control, so existence checks are rate-limited per network."""
    now = time.monotonic()
    if len(_room_lookups) > 10_000:
        _room_lookups.clear()
    recent = _room_lookups.setdefault(ip, deque())
    while recent and now - recent[0] > 60:
        recent.popleft()
    if len(recent) >= MAX_ROOM_LOOKUPS_PER_MINUTE:
        return False
    recent.append(now)
    return True


@app.get("/public-rooms", response_model=None)
async def list_public_rooms(request: Request) -> dict[str, Any] | JSONResponse:
    if not _lookup_allowed(ip_key(request.client.host if request.client else "")):
        return JSONResponse(content={"detail": "Too many requests"}, status_code=429)
    public_rooms = [
        room for room in hub.rooms.values()
        if room.is_public and room.members
    ]
    public_rooms.sort(key=lambda r: (-len(r.members), r.room_code))
    return {
        "rooms": [room.to_summary() for room in public_rooms[:50]],
    }


@app.post("/my-rooms", response_model=None)
async def list_my_rooms(
    request: Request,
    payload: dict[str, Any] = Body(default_factory=dict),
) -> dict[str, Any] | JSONResponse:
    if not _lookup_allowed(ip_key(request.client.host if request.client else "")):
        return JSONResponse(content={"detail": "Too many requests"}, status_code=429)
    raw_codes = payload.get("codes")
    if not isinstance(raw_codes, list):
        return {"rooms": []}
    seen: set[str] = set()
    rooms: list[dict[str, Any]] = []
    for raw in raw_codes[:15]:
        code = normalize_room_code(str(raw or ""))
        if len(code) < 3 or code in seen:
            continue
        seen.add(code)
        room = hub.rooms.get(code)
        if room is not None and room.members:
            rooms.append(room.to_summary())
    return {"rooms": rooms}


@app.get("/rooms/{room_code}", response_model=None)
async def check_room(room_code: str, request: Request) -> dict[str, Any] | JSONResponse:
    if not _lookup_allowed(ip_key(request.client.host if request.client else "")):
        return JSONResponse(content={"detail": "Too many requests"}, status_code=429)
    code = normalize_room_code(room_code)
    room = hub.rooms.get(code) if len(code) >= 3 else None
    if room is None:
        return JSONResponse(
            content={"exists": False, "detail": "Room not found"},
            status_code=404,
        )
    payload: dict[str, Any] = {
        "exists": True,
        "roomCode": code,
        "memberCount": len(room.members),
        "isPublic": room.is_public,
    }
    if room.is_public:
        track = room.current_track()
        if track is not None:
            payload["trackTitle"] = track.title
            payload["trackArtist"] = track.artist
            payload["videoId"] = track.video_id
    return payload


@app.get("/", response_model=None)
async def root() -> RedirectResponse:
    return RedirectResponse(f"{WEB_URL}/", status_code=302)


@app.get("/.well-known/assetlinks.json")
async def android_assetlinks() -> list[dict[str, Any]]:
    raw = os.environ.get("JAMWAVE_SHA256_FINGERPRINTS", DEFAULT_ANDROID_SHA256)
    fingerprints = [fp.strip() for fp in raw.split(",") if fp.strip()]
    return [
        {
            "relation": ["delegate_permission/common.handle_all_urls"],
            "target": {
                "namespace": "android_app",
                "package_name": "com.spongycode.jamwave",
                "sha256_cert_fingerprints": fingerprints,
            },
        }
    ]


@app.get("/join/{room_code}", response_model=None)
async def join_room_landing(room_code: str) -> RedirectResponse | JSONResponse:
    """Invite links on this host (handled by the Android app when installed) fall back to the
    website's invite page, which offers the web player or the app."""
    code = normalize_room_code(room_code)
    if len(code) < 3:
        return JSONResponse(content={"detail": "Invalid room code"}, status_code=400)
    return RedirectResponse(f"{WEB_URL}/join/{code}", status_code=302)


@app.websocket("/ws/{room_code}")
async def room_websocket(
    websocket: WebSocket,
    room_code: str,
    clientId: str = Query(..., min_length=1, max_length=64),
    name: str = Query(..., min_length=1, max_length=32),
    create: bool = Query(default=False),
) -> None:
    ip = ip_key(websocket.client.host if websocket.client else "")
    room_code = normalize_room_code(room_code)
    if not hub.acquire_ip(ip):
        await websocket.accept()
        await hub.reject(websocket, "RATE_LIMITED", "Too many connections from this network")
        events.rejected("too_many_sockets")
        return
    kind = client_kind(clientId, websocket.headers.get("user-agent", ""))
    try:
        room = await hub.connect(room_code, clientId, name.strip(), websocket, create=create, ip=ip, kind=kind)
        if room is None:
            return
        bucket = TokenBucket(MESSAGE_BURST, MESSAGE_REFILL_PER_SECOND)
        try:
            while True:
                text = await websocket.receive_text()
                # Oversized or too-frequent messages are dropped, not answered.
                if len(text.encode("utf-8")) > MAX_MESSAGE_BYTES or not bucket.take():
                    continue
                await hub.handle_message(room_code, clientId, text)
        except WebSocketDisconnect:
            await hub.disconnect(room_code, clientId, websocket)
        except Exception:
            await hub.disconnect(room_code, clientId, websocket)
    finally:
        hub.release_ip(ip)
