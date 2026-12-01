"""Anonymous usage events for the hosted server, one JSON line per event in daily files.

Off unless JAMWAVE_EVENTS_DIR is set. Nothing personal is written: no IPs, no display names,
no song titles. Room codes and device ids are stored only as salted hashes (the salt is a
random file in the events directory), so a log line can't be traced back to a room or device,
but the same device counts once per day and can be seen returning. Files older than
JAMWAVE_EVENTS_KEEP_DAYS (default 90) are deleted. Summaries: stats.py.
"""

from __future__ import annotations

import hashlib
import json
import os
import secrets
import time
from collections import Counter
from dataclasses import dataclass, field
from datetime import datetime, timedelta, timezone
from pathlib import Path
from typing import Any


def client_kind(client_id: str, user_agent: str) -> str:
    """'bot', 'android', 'web' or 'other', from the clientId prefix and the WebSocket User-Agent."""
    if client_id.startswith("bot-"):
        return "bot"
    ua = user_agent.lower()
    if "okhttp" in ua:
        return "android"
    if "mozilla" in ua:
        return "web"
    return "other"


@dataclass
class _RoomStats:
    created_at: float
    peak_members: int = 0
    human_peak: int = 0
    kinds: set[str] = field(default_factory=set)
    commands: Counter[str] = field(default_factory=Counter)
    tracks_added: int = 0


class EventLog:
    def __init__(self, directory: str | None, keep_days: int = 90) -> None:
        self.dir = Path(directory) if directory else None
        self.keep_days = keep_days
        self._salt = b""
        self._day = ""
        self._rooms: dict[str, _RoomStats] = {}
        self._sessions: dict[tuple[str, str], tuple[float, str]] = {}
        if self.dir is not None:
            try:
                self.dir.mkdir(parents=True, exist_ok=True)
                salt_file = self.dir / ".salt"
                if not salt_file.exists():
                    salt_file.write_text(secrets.token_hex(32))
                    salt_file.chmod(0o600)
                self._salt = salt_file.read_text().strip().encode()
            except OSError:
                self.dir = None

    @property
    def enabled(self) -> bool:
        return self.dir is not None

    def _hash(self, kind: str, value: str) -> str:
        return hashlib.sha256(self._salt + kind.encode() + b":" + value.encode()).hexdigest()[:12]

    def _write(self, ev: str, **fields: Any) -> None:
        if self.dir is None:
            return
        now = datetime.now(timezone.utc)
        day = now.strftime("%Y-%m-%d")
        line = json.dumps({"t": now.strftime("%Y-%m-%dT%H:%M:%SZ"), "ev": ev, **fields}, ensure_ascii=False)
        try:
            with open(self.dir / f"events-{day}.jsonl", "a", encoding="utf-8") as f:
                f.write(line + "\n")
            if day != self._day:
                self._day = day
                self._prune(now)
        except OSError:
            pass

    def _prune(self, now: datetime) -> None:
        cutoff = (now - timedelta(days=self.keep_days)).strftime("%Y-%m-%d")
        for path in self.dir.glob("events-*.jsonl") if self.dir else []:
            if path.stem.removeprefix("events-") < cutoff:
                path.unlink(missing_ok=True)

    # --- hooks called by the server ---

    def room_created(self, code: str) -> None:
        if not self.enabled:
            return
        self._rooms[code] = _RoomStats(created_at=time.monotonic())
        self._write("room_created", room=self._hash("room", code))

    def joined(self, code: str, client_id: str, kind: str, members: int, humans: int) -> None:
        if not self.enabled:
            return
        key = (code, client_id)
        reconnect = key in self._sessions
        self._sessions[key] = (time.monotonic(), kind)
        stats = self._rooms.setdefault(code, _RoomStats(created_at=time.monotonic()))
        stats.peak_members = max(stats.peak_members, members)
        stats.human_peak = max(stats.human_peak, humans)
        stats.kinds.add(kind)
        self._write(
            "join", room=self._hash("room", code), device=self._hash("device", client_id),
            kind=kind, members=members, humans=humans, reconnect=reconnect,
        )

    def left(self, code: str, client_id: str, members: int) -> None:
        if not self.enabled:
            return
        started, kind = self._sessions.pop((code, client_id), (time.monotonic(), "other"))
        self._write(
            "leave", room=self._hash("room", code), device=self._hash("device", client_id),
            kind=kind, members=members, seconds=round(time.monotonic() - started),
        )

    def command(self, code: str, client_id: str, msg_type: str, tracks: int = 0) -> None:
        if not self.enabled:
            return
        stats = self._rooms.get(code)
        if stats is not None:
            stats.commands[msg_type] += 1
            stats.tracks_added += tracks
        kind = self._sessions.get((code, client_id), (0.0, "other"))[1]
        if kind == "bot":
            return
        fields: dict[str, Any] = {"room": self._hash("room", code), "kind": kind, "cmd": msg_type.removeprefix("CMD_").lower()}
        if tracks:
            fields["tracks"] = tracks
        self._write("cmd", **fields)

    def room_closed(self, code: str) -> None:
        if not self.enabled:
            return
        stats = self._rooms.pop(code, None)
        if stats is None:
            return
        self._write(
            "room_closed", room=self._hash("room", code),
            minutes=round((time.monotonic() - stats.created_at) / 60, 1),
            peak_members=stats.peak_members, human_peak=stats.human_peak,
            kinds=sorted(stats.kinds), tracks_added=stats.tracks_added,
            commands=dict(stats.commands),
        )

    def rejected(self, reason: str) -> None:
        self._write("rejected", reason=reason)

    def server_started(self) -> None:
        self._write("server_started")
