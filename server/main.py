"""FastAPI WebSocket server for JamWave room state and millisecond clock sync."""

from __future__ import annotations

import asyncio
import html
import ipaddress
import json
import os
import re
import time
from collections import deque
from contextlib import asynccontextmanager
from pathlib import Path
from typing import Any

from fastapi import FastAPI, Query, Request, WebSocket, WebSocketDisconnect
from fastapi.responses import FileResponse, HTMLResponse, JSONResponse

from sync_core import RoomState, clean_track_input, monotonic_server_ms

BARRIER_TIMEOUT_SECONDS = 5.0
EMPTY_ROOM_TTL_SECONDS = 120.0
RELEASES_DIR = Path(os.environ.get("JAMWAVE_RELEASES_DIR", "/home/ubuntu/jamwave-releases"))
SAFE_APK_FILENAME_RE = re.compile(r"^[A-Za-z0-9._-]+\.apk$")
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
                return None
            if len(self.rooms) >= MAX_ROOMS:
                await self.reject(ws, "SERVER_FULL", "The server is full right now, try again later")
                return None
            if not self._creates_allowed(ip):
                await self.reject(ws, "RATE_LIMITED", "Too many new rooms from this network, try again in a few minutes")
                return None
            room = RoomState(room_code=code)
            self.rooms[code] = room

        room_sockets = self.sockets.setdefault(code, {})
        if client_id not in room_sockets and len(room.members) >= MAX_MEMBERS_PER_ROOM:
            await self.reject(ws, "ROOM_FULL", f"Room {code} is full")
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
        self._reschedule_barrier_if_buffering(code, room)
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
        changed = self._apply_room_command(room, client_id, member.name, msg, t2)
        if changed:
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
    yield
    await hub.shutdown()


app = FastAPI(title="JamWave Sync Server", version="0.1.0", lifespan=lifespan)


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
    return {
        "exists": True,
        "roomCode": code,
        "memberCount": len(room.members),
    }


def _is_file(path: Path) -> bool:
    """is_file() that treats an unreadable path (e.g. another user's home) as missing."""
    try:
        return path.is_file()
    except OSError:
        return False


def _read_version_manifest() -> dict[str, Any]:
    manifest_path = RELEASES_DIR / "version.json"
    if _is_file(manifest_path):
        try:
            payload = json.loads(manifest_path.read_text(encoding="utf-8"))
            if isinstance(payload, dict):
                return payload
        except Exception:
            pass
    # No published release on this server: report "no update" rather than a made-up version.
    return {
        "latestVersionCode": 0,
        "latestVersionName": "",
        "minRequiredVersionCode": 0,
        "apkUrl": "/downloads/jamwave-latest.apk" if _is_file(RELEASES_DIR / "jamwave-latest.apk") else "",
        "sha256": "",
        "sizeBytes": 0,
        "notes": "",
    }


def _render_jamwave_page(title: str, body_html: str, extra_script: str = "") -> str:
    return f"""<!doctype html>
<html lang="en">
<head>
  <meta charset="utf-8" />
  <meta name="viewport" content="width=device-width,initial-scale=1" />
  <title>{html.escape(title)}</title>
  <style>
    body {{ margin:0; min-height:100vh; display:flex; align-items:center; justify-content:center;
            background:#0D0F1A; color:#F8FAFC; font-family:-apple-system,BlinkMacSystemFont,Segoe UI,Roboto,sans-serif; padding:24px; }}
    .card {{ max-width:380px; width:100%; background:#16192B; border:1px solid #2A2F4A; border-radius:22px;
             padding:28px 24px; text-align:center; box-sizing:border-box; }}
    .logo {{ width:54px; height:54px; margin:0 auto 14px; border-radius:15px; background:#1E2238;
             border:1px solid #2A2F4A; display:flex; align-items:center; justify-content:center; gap:5px; }}
    .bar {{ width:5px; border-radius:99px; background:linear-gradient(180deg,#A78BFA,#8B5CF6); }}
    .dot {{ width:7px; height:7px; border-radius:50%; background:#34D399; }}
    h1 {{ margin:0; font-size:22px; font-weight:700; letter-spacing:-0.3px; }}
    .tag {{ font-size:13px; color:#34D399; font-weight:600; margin-top:4px; }}
    .code {{ font-size:28px; font-weight:700; letter-spacing:4px; margin:12px 0 8px; color:#A78BFA; }}
    .sub {{ font-size:14px; color:#94A3B8; margin:12px 0 20px; line-height:1.45; }}
    .meta {{ display:inline-block; font-size:12px; color:#C4B5FD; background:rgba(139,92,246,0.16);
             border:1px solid rgba(139,92,246,0.35); border-radius:99px; padding:4px 12px; margin-top:14px; }}
    .btn {{ display:block; width:100%; padding:14px 18px; border-radius:14px; background:#8B5CF6;
            color:#FFFFFF; text-decoration:none; font-weight:600; font-size:15px; box-sizing:border-box; }}
    .btn-secondary {{ display:block; width:100%; padding:12px 16px; border-radius:14px; background:#1E2238;
                      border:1px solid #2A2F4A; color:#E2E8F0; text-decoration:none; font-weight:600;
                      font-size:14px; box-sizing:border-box; margin-top:10px; }}
    .hint {{ font-size:12px; color:#64748B; margin:16px 0 0; line-height:1.45; }}
  </style>
</head>
<body>
  <div class="card">
    <div class="logo" aria-hidden="true">
      <div class="bar" style="height:24px;"></div>
      <div class="bar" style="height:15px;"></div>
      <div class="dot"></div>
    </div>
    {body_html}
  </div>
  {extra_script}
</body>
</html>"""


@app.get("/", response_class=HTMLResponse)
async def download_landing_page() -> HTMLResponse:
    manifest = _read_version_manifest()
    version = html.escape(str(manifest.get("latestVersionName") or "0.2.0"))
    apk_url = str(manifest.get("apkUrl") or "").strip() or "/downloads/jamwave-latest.apk"
    size_bytes = int(manifest.get("sizeBytes") or 0)
    size_label = f" • {size_bytes / (1024 * 1024):.1f} MB" if size_bytes > 0 else ""

    apk_exists = _is_file(RELEASES_DIR / "jamwave-latest.apk") or bool(str(manifest.get("apkUrl") or "").strip())
    action_html = (
        f'<a class="btn" href="{html.escape(apk_url, quote=True)}" download="jamwave-v{version}.apk">Download Android APK</a>'
        if apk_exists
        else '<div class="btn-secondary">APK upload pending</div>'
    )
    body = f"""
    <h1>JamWave</h1>
    <div class="tag">Listen in sync, anywhere</div>
    <div class="meta">v{version}{size_label}</div>
    <p class="sub">Real-time synced playback, live lyrics, and shared queues with friends.</p>
    {action_html}
    <p class="hint">Open the downloaded APK on Android and allow Chrome to install apps if asked once. Future updates happen inside JamWave.</p>
    """
    return HTMLResponse(content=_render_jamwave_page(f"JamWave v{version} — Download", body))


@app.get("/version.json")
async def version_info() -> JSONResponse:
    return JSONResponse(
        content=_read_version_manifest(),
        headers={"Cache-Control": "no-store"},
    )


@app.api_route("/downloads/{filename}", methods=["GET", "HEAD"], response_model=None)
async def download_apk(filename: str) -> FileResponse | JSONResponse:
    if not SAFE_APK_FILENAME_RE.fullmatch(filename):
        return JSONResponse(content={"detail": "Not found"}, status_code=404)
    releases_root = RELEASES_DIR.resolve()
    target = (releases_root / filename).resolve()
    if target.parent != releases_root or not _is_file(target):
        return JSONResponse(content={"detail": "APK not found"}, status_code=404)
    return FileResponse(
        path=target,
        media_type="application/vnd.android.package-archive",
        filename=target.name,
        headers={"Cache-Control": "no-store"},
    )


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


@app.get("/join/{room_code}", response_class=HTMLResponse)
async def join_room_landing(room_code: str) -> HTMLResponse:
    """Browser fallback for http:// deep links: hands off to jamwave://join/<CODE>."""
    clean_code = re.sub(r"[^A-Z0-9]", "", room_code.upper())[:8]
    if not clean_code:
        return HTMLResponse(
            content="<html><body style='background:#0D0F1A;color:#F8FAFC;font-family:sans-serif;padding:32px;'>Invalid JamWave room link.</body></html>",
            status_code=400,
        )
    escaped = html.escape(clean_code)
    deep_link = f"jamwave://join/{escaped}"
    manifest = _read_version_manifest()
    version = html.escape(str(manifest.get("latestVersionName") or "0.2.0"))
    apk_url = str(manifest.get("apkUrl") or "").strip() or "/downloads/jamwave-latest.apk"
    body = f"""
    <div class="tag">JamWave Invite</div>
    <div class="code">{escaped}</div>
    <p class="sub">Opening JamWave to join this room...</p>
    <a class="btn" href="{deep_link}">Open in JamWave</a>
    <a class="btn-secondary" href="{html.escape(apk_url, quote=True)}" download="jamwave-v{version}.apk">Don't have JamWave? Download v{version}</a>
    """
    script = f"""<script>
    setTimeout(function() {{ window.location.href = "{deep_link}"; }}, 120);
  </script>"""
    return HTMLResponse(content=_render_jamwave_page(f"Join JamWave Room {escaped}", body, script))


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
        return
    try:
        room = await hub.connect(room_code, clientId, name.strip(), websocket, create=create, ip=ip)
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
