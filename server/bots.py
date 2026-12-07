"""JamWave room bots: four genre DJs that keep a private room busy, for testing.

Each bot joins the room like a normal listener and, every 35-75 s (random), does one thing:
adds a song from its own genre pool or from the room's Suggested list, seeks, skips, reorders
or removes a track. Bots never pause, resume or "play now"; their songs only join the queue.
Bots don't play audio. They tell the server they are ready for each new track (so the readiness
barrier doesn't wait), report the end of a track when nobody else does, and keep the room's
Suggested list topped up.

Song pools are built from artist names (never hard-coded video ids): on start, each artist is
looked up with the web player's search API (top 4 songs) and the result is cached in a JSON file
for a week.

Usage:
    python bots.py --room TEST01                                          # local server
    python bots.py --room K7QX2M9P --server https://sync.example.com      # another server
"""

from __future__ import annotations

import argparse
import asyncio
import json
import logging
import os
import random
import time
import urllib.parse
import urllib.request
from dataclasses import dataclass, field
from pathlib import Path
from typing import Any

import websockets

log = logging.getLogger("jamwave-bots")

POOL_TTL_SECONDS = 7 * 24 * 3600
SONGS_PER_ARTIST = 4
QUEUE_MIN = 5  # below this, bots only add
QUEUE_MAX = 35  # above this, bots don't add


@dataclass
class Persona:
    key: str
    name: str
    artists: list[str]


PERSONAS: list[Persona] = [
    Persona("hollywood", "olivia", [
        "Taylor Swift", "The Weeknd", "Ed Sheeran", "Dua Lipa", "Billie Eilish", "Bruno Mars",
        "Adele", "Coldplay", "Imagine Dragons", "Ariana Grande", "Post Malone", "Justin Bieber",
        "Rihanna", "Drake", "Eminem", "Katy Perry", "Lady Gaga", "Maroon 5", "Shawn Mendes",
        "Harry Styles", "Olivia Rodrigo", "Sabrina Carpenter", "Doja Cat", "SZA", "Kendrick Lamar",
        "Miley Cyrus", "Sia", "Calvin Harris", "Avicii", "OneRepublic", "Lana Del Rey",
        "Arctic Monkeys", "Queen", "Michael Jackson", "Beyoncé", "Selena Gomez", "Charlie Puth",
        "Lewis Capaldi", "Hozier", "Linkin Park",
    ]),
    Persona("bollywood", "आरव", [
        "Arijit Singh", "Shreya Ghoshal", "Atif Aslam", "Sonu Nigam", "Kishore Kumar",
        "Lata Mangeshkar", "A. R. Rahman", "Pritam", "Vishal-Shekhar", "Shankar Ehsaan Loy",
        "Badshah", "Neha Kakkar", "Jubin Nautiyal", "Armaan Malik", "Sunidhi Chauhan", "KK",
        "Mohit Chauhan", "Udit Narayan", "Alka Yagnik", "Kumar Sanu", "Darshan Raval", "B Praak",
        "Diljit Dosanjh", "Guru Randhawa", "Yo Yo Honey Singh", "Sachet Tandon", "Amit Trivedi",
        "Shaan", "Javed Ali", "Vishal Mishra", "Asees Kaur", "Mithoon", "Ankit Tiwari", "Papon",
        "Rahat Fateh Ali Khan", "Salim-Sulaiman", "Monali Thakur", "Benny Dayal", "Anuv Jain",
        "Shilpa Rao",
    ]),
    Persona("arabic", "ليلى", [
        "Amr Diab", "Nancy Ajram", "Elissa", "Fairuz", "Umm Kulthum", "Mohamed Mounir",
        "Tamer Hosny", "Kadim Al Sahir", "Wael Kfoury", "Haifa Wehbe", "Ragheb Alama", "Assala",
        "Sherine", "Mohammed Assaf", "Balqees", "Hussain Al Jassmi", "Majid Al Mohandis",
        "Rashed Al Majed", "Abdel Halim Hafez", "Warda", "Saad Lamjarred", "Myriam Fares", "Ahlam",
        "Nawal El Zoghbi", "Cairokee", "Mashrou' Leila", "Marwan Pablo", "Wegz", "Mohamed Hamaki",
        "Najwa Karam", "Melhem Zein", "Nassif Zeytoun", "Elyanna", "Ahmed Saad", "Diana Haddad",
        "Latifa", "Carole Samaha", "Ruby", "Mohamed Ramadan", "Hamza Namira",
    ]),
    Persona("russian", "дима", [
        "Zivert", "Monetochka", "Kino", "Mumiy Troll", "Zemfira", "Alla Pugacheva",
        "Philipp Kirkorov", "Dima Bilan", "t.A.T.u.", "Little Big", "Tima Belorusskih", "Jah Khalib",
        "Miyagi & Andy Panda", "Macan", "Egor Kreed", "Polina Gagarina", "Leningrad", "Splean",
        "Lyube", "DDT", "Agata Kristi", "Kasta", "Basta", "Scriptonite", "Max Korzh",
        "HammAli & Navai", "Valery Meladze", "Grigory Leps", "Irina Allegrova", "Ruki Vverh",
        "Mot", "Nyusha", "Anna Asti", "Artik & Asti", "Dabro", "Klava Koka", "Bi-2",
        "Nautilus Pompilius", "Aria", "Valeriya",
    ]),
]

EXTRA_POOLS: list[Persona] = [
    Persona("lofi", "lofi", [
        "Lofi Girl", "Nujabes", "Jinsang", "Idealism", "Kupla", "eevee", "Joji", "keshi",
    ]),
    Persona("rock", "rock", [
        "Queen", "Coldplay", "Arctic Monkeys", "Linkin Park", "Nirvana", "Foo Fighters",
        "The Killers", "Muse", "Green Day", "Red Hot Chili Peppers",
    ]),
    Persona("hiphop", "hiphop", [
        "Drake", "Kendrick Lamar", "Travis Scott", "J. Cole", "Kanye West", "SZA",
        "Post Malone", "The Weeknd", "21 Savage", "Metro Boomin",
    ]),
]

# Additional permanent public mock rooms (room_code, pool_key, bot_names).
MOCK_ROOMS: list[tuple[str, str, list[str]]] = [
    ("F3W9C7", "hiphop", ["jay", "aria", "troy", "kehl", "omar", "tara", "cole", "zayn", "nina", "reid", "sana", "kobe"]),
    ("R4T8P3W", "bollywood", ["kabir", "ananya", "rohan", "meera", "isha", "dev", "riya", "arjun", "tanya", "vikram", "simran"]),
    ("K7M9X2", "hollywood", ["maya", "liam", "zoe", "noah", "chloe", "ethan", "sofia", "lucas", "emma", "oliver"]),
]


# ---------- song pools ----------

def _http_json(url: str, timeout: float = 15.0) -> Any:
    req = urllib.request.Request(url, headers={"User-Agent": "jamwave-bots/1.0"})
    with urllib.request.urlopen(req, timeout=timeout) as res:
        return json.loads(res.read().decode("utf-8"))


def _track(t: dict[str, Any]) -> dict[str, Any] | None:
    vid, title = str(t.get("videoId") or ""), str(t.get("title") or "")
    if not vid or not title:
        return None
    return {
        "videoId": vid,
        "title": title,
        "artist": str(t.get("artist") or "Unknown"),
        "durationMs": int(t.get("durationMs") or 0),
        "thumbnailUrl": str(t.get("thumbnailUrl") or ""),
    }


def build_pools(
    api_base: str,
    cache_path: Path,
    specs: list[Persona] | None = None,
) -> dict[str, list[dict[str, Any]]]:
    """Returns {persona key: [track]}; reuses the cache when it's fresh and complete."""
    target_specs = specs or PERSONAS
    cache: dict[str, Any] = {}
    if cache_path.exists():
        try:
            cache = json.loads(cache_path.read_text())
        except (OSError, json.JSONDecodeError):
            cache = {}
    fresh = time.time() - float(cache.get("builtAt", 0)) < POOL_TTL_SECONDS
    old = cache.get("pools", {}) if isinstance(cache.get("pools"), dict) else {}
    pools: dict[str, list[dict[str, Any]]] = dict(old) if fresh else {}
    missing = [p for p in target_specs if not (fresh and len(pools.get(p.key, [])) >= 20)]
    if not missing:
        return pools

    log.info("building %d song pool(s) from %s (one search per artist)", len(missing), api_base)
    for p in missing:
        seen: set[str] = set()
        songs: list[dict[str, Any]] = []
        for artist in p.artists:
            url = f"{api_base}/api/search?filter=songs&q={urllib.parse.quote(artist)}"
            try:
                found = _http_json(url).get("tracks", [])
            except Exception as err:  # network / 5xx: keep going with the others
                log.warning("search failed for %r: %s", artist, err)
                continue
            for raw in found[:SONGS_PER_ARTIST]:
                t = _track(raw)
                if t and t["videoId"] not in seen:
                    seen.add(t["videoId"])
                    songs.append(t)
            time.sleep(0.3)  # be gentle with the search API
        # A failed rebuild keeps the previous pool rather than leaving a bot with nothing.
        pools[p.key] = songs if len(songs) >= 20 else old.get(p.key, songs)
        log.info("%s: %d songs", p.name, len(pools[p.key]))
    try:
        cache_path.write_text(json.dumps({"builtAt": time.time(), "pools": pools}))
    except OSError as err:
        log.warning("could not write pool cache: %s", err)
    return pools


# ---------- bots ----------

@dataclass
class Bot:
    persona: Persona
    pool: list[dict[str, Any]]
    ws_url: str
    api_base: str
    is_host: bool  # tops up Suggested and reports track ends
    min_wait: float
    max_wait: float
    client_key: str = ""
    state: dict[str, Any] | None = None
    state_at: float = 0.0  # time.monotonic() when `state` arrived
    ready_for: str | None = None
    ended_for: str | None = None
    suggested_for: str | None = None
    host_token: str | None = None
    intentional_leave: bool = False
    ws: Any = None
    tasks: list[asyncio.Task[Any]] = field(default_factory=list)
    background: set[asyncio.Task[Any]] = field(default_factory=set)

    @property
    def client_id(self) -> str:
        return f"bot-{self.client_key or self.persona.key}"

    # --- room state helpers ---
    def current(self) -> dict[str, Any] | None:
        s = self.state
        if not s:
            return None
        q, i = s.get("queue") or [], s.get("trackIndex", -1)
        return q[i] if 0 <= i < len(q) else None

    def position_ms(self) -> int:
        """Where the room's timeline is now (server clock projected from the last state)."""
        s = self.state or {}
        pos = int(s.get("anchorPositionMs") or 0)
        if s.get("status") == "PLAYING":
            server_now = int(s.get("serverNowMs") or 0) + (time.monotonic() - self.state_at) * 1000
            pos += max(0, server_now - int(s.get("anchorServerTimeMs") or 0)) * float(s.get("playbackSpeed") or 1)
        return int(pos)

    async def send(self, msg: dict[str, Any]) -> None:
        if self.ws is not None:
            await self.ws.send(json.dumps(msg))

    def version(self) -> int:
        return int((self.state or {}).get("stateVersion") or 0)

    # --- connection ---
    async def run(self) -> None:
        backoff = 1.0
        while True:
            url = f"{self.ws_url}?" + urllib.parse.urlencode(
                {"clientId": self.client_id, "name": self.persona.name, "create": "true"}
            )
            try:
                async with websockets.connect(url, ping_interval=20, ping_timeout=20) as ws:
                    self.ws = ws
                    backoff = 1.0
                    # The server forgets our readiness on reconnect, so forget what we reported too.
                    self.ready_for = self.ended_for = self.suggested_for = None
                    log.info("%s joined", self.persona.name)
                    self.tasks = [
                        asyncio.create_task(self.act_loop()),
                        asyncio.create_task(self.react_loop()),
                        asyncio.create_task(self.watch_loop()),
                    ]
                    async for raw in ws:
                        await self.on_message(json.loads(raw))
            except Exception as err:
                log.warning("%s disconnected: %s", self.persona.name, err)
            finally:
                self.ws = None
                for t in self.tasks:
                    t.cancel()
                self.tasks = []
            if self.intentional_leave:
                self.intentional_leave = False
                await asyncio.sleep(random.uniform(60, 180))
                continue
            await asyncio.sleep(backoff + random.random())
            backoff = min(backoff * 2, 30.0)

    async def on_message(self, msg: dict[str, Any]) -> None:
        if msg.get("type") == "ROOM_ERROR":
            log.warning("%s: room error %s", self.persona.name, msg.get("message"))
            return
        if msg.get("type") != "ROOM_STATE":
            return
        self.state, self.state_at = msg, time.monotonic()
        if msg.get("hostToken"):
            self.host_token = str(msg["hostToken"])
        if self.host_token and not msg.get("isPublic"):
            await self.send({"type": "CMD_SET_PUBLIC", "isPublic": True, "hostToken": self.host_token})
        cur = self.current()
        if cur and msg.get("status") == "BUFFERING" and self.ready_for != cur["queueItemId"]:
            # Bots have nothing to buffer: report ready at once so the barrier never waits on us.
            self.ready_for = cur["queueItemId"]
            await self.send({"type": "CMD_CLIENT_READY", "queueItemId": cur["queueItemId"]})
        if self.is_host and cur and self.suggested_for != cur["videoId"]:
            self.suggested_for = cur["videoId"]
            self._spawn(self.top_up_suggestions(cur["videoId"]))

    def _spawn(self, coro: Any) -> None:
        """Keep a reference to fire-and-forget tasks (the event loop only holds weak ones)."""
        task = asyncio.create_task(coro)
        self.background.add(task)
        task.add_done_callback(self.background.discard)

    async def top_up_suggestions(self, video_id: str) -> None:
        url = f"{self.api_base}/api/suggestions/{urllib.parse.quote(video_id)}"
        try:
            found = await asyncio.to_thread(_http_json, url)
        except Exception as err:
            log.warning("suggestions failed for %s: %s", video_id, err)
            return
        tracks = [t for t in (_track(x) for x in found.get("tracks", [])[:15]) if t]
        if tracks:
            await self.send({"type": "CMD_SET_SUGGESTIONS", "seedVideoId": video_id, "tracks": tracks})

    async def watch_loop(self) -> None:
        """Host only: report a finished track when no real player is around to do it."""
        while True:
            await asyncio.sleep(1)
            if not self.is_host:
                continue
            cur, s = self.current(), self.state or {}
            if not cur or s.get("status") != "PLAYING" or not cur.get("durationMs"):
                continue
            # Real players report the end first; this is the fallback, 3 s after the end.
            if self.position_ms() >= cur["durationMs"] + 3000 and self.ended_for != cur["queueItemId"]:
                self.ended_for = cur["queueItemId"]
                await self.send({"type": "CMD_TRACK_ENDED", "baseStateVersion": self.version(), "queueItemId": cur["queueItemId"]})

    # --- actions ---
    async def act_loop(self) -> None:
        await asyncio.sleep(random.uniform(3, 10))
        while True:
            try:
                await self.act()
            except Exception as err:
                log.warning("%s action failed: %s", self.persona.name, err)
            await asyncio.sleep(random.uniform(self.min_wait, self.max_wait))

    async def react_loop(self) -> None:
        await asyncio.sleep(random.uniform(10, 40))
        while True:
            await asyncio.sleep(random.uniform(45, 150))
            s = self.state
            emojis = (s or {}).get("reactionEmojis") or []
            if s and s.get("status") == "PLAYING" and emojis:
                try:
                    await self.send({"type": "CMD_REACT", "emoji": random.choice(emojis)})
                except Exception as err:
                    log.warning("%s reaction failed: %s", self.persona.name, err)

    async def act(self) -> None:
        s = self.state
        if not s:
            return
        queue = s.get("queue") or []
        n = len(queue)
        track_idx = int(s.get("trackIndex", -1))
        if self.is_host and track_idx > 8 and queue:
            await self.send({"type": "CMD_REMOVE_TRACK", "baseStateVersion": self.version(), "queueItemId": queue[0]["queueItemId"]})
            return
        if n < QUEUE_MIN:
            return await self.add_own()
        if s.get("status") == "PAUSED":
            return await self.play()
        if not self.is_host and self.ws is not None and random.random() < 0.25:
            self.intentional_leave = True
            log.info("%s leaves for a bit", self.persona.name)
            await self.ws.close()
            return
        weights = {
            "add_own": 30 if n < QUEUE_MAX else 0,
            "add_suggested": 15 if n < QUEUE_MAX and s.get("suggestions") else 0,
            "seek": 15,
            "next": 10,
            "prev": 4,
            "move": 9,
            "remove": 10,
        }
        action = random.choices(list(weights), weights=list(weights.values()))[0]
        await getattr(self, action)()

    async def play(self) -> None:
        await self.send({"type": "CMD_PLAY", "baseStateVersion": self.version()})
        log.info("%s resumes playback", self.persona.name)

    async def add_own(self) -> None:
        if not self.pool:
            return
        queued = {t["videoId"] for t in (self.state or {}).get("queue") or []}
        choices = [t for t in self.pool if t["videoId"] not in queued] or self.pool
        track = random.choice(choices)
        # Never "play now": an empty room starts the first queued track by itself.
        await self.send({"type": "CMD_ADD_TRACK", "baseStateVersion": self.version(), "playNow": False, "track": track})
        log.info("%s adds %s", self.persona.name, track["title"])

    async def add_suggested(self) -> None:
        sugg = (self.state or {}).get("suggestions") or []
        if not sugg:
            return await self.add_own()
        t = random.choice(sugg[:8])
        track = {k: t.get(k) for k in ("videoId", "title", "artist", "durationMs", "thumbnailUrl")}
        await self.send({"type": "CMD_ADD_TRACK", "baseStateVersion": self.version(), "playNow": False, "track": track})
        log.info("%s adds suggested %s", self.persona.name, track["title"])

    async def seek(self) -> None:
        cur = self.current()
        if not cur or not cur.get("durationMs"):
            return
        to = int(cur["durationMs"] * random.uniform(0.1, 0.8))
        await self.send({"type": "CMD_SEEK", "baseStateVersion": self.version(), "positionMs": to})
        log.info("%s seeks to %d:%02d", self.persona.name, to // 60000, to // 1000 % 60)

    async def next(self) -> None:
        await self.send({"type": "CMD_NEXT", "baseStateVersion": self.version()})
        log.info("%s skips", self.persona.name)

    async def prev(self) -> None:
        await self.send({"type": "CMD_PREV", "baseStateVersion": self.version()})
        log.info("%s goes back", self.persona.name)

    def _upcoming(self) -> list[tuple[int, dict[str, Any]]]:
        s = self.state or {}
        i = s.get("trackIndex", -1)
        return [(j, t) for j, t in enumerate(s.get("queue") or []) if j > i]

    async def move(self) -> None:
        up = self._upcoming()
        if len(up) < 2:
            return
        (j, t), (k, _) = random.sample(up, 2)
        await self.send({"type": "CMD_MOVE_TRACK", "baseStateVersion": self.version(), "queueItemId": t["queueItemId"], "toIndex": k})
        log.info("%s moves %s", self.persona.name, t["title"])

    async def remove(self) -> None:
        up = self._upcoming()
        if not up:
            return
        _, t = random.choice(up)
        await self.send({"type": "CMD_REMOVE_TRACK", "baseStateVersion": self.version(), "queueItemId": t["queueItemId"]})
        log.info("%s removes %s", self.persona.name, t["title"])


async def main() -> None:
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--room", default=os.environ.get("JAMWAVE_BOT_ROOM"),
                    help="room code (3-8 letters/digits); created if missing. Default: $JAMWAVE_BOT_ROOM")
    ap.add_argument("--server", default="http://127.0.0.1:8000", help="sync server base URL (default: a local server)")
    ap.add_argument("--api", default="https://jamwave.pages.dev", help="web player base URL (search API)")
    ap.add_argument("--cache", default=str(Path(__file__).with_name("bot_pools.json")), help="song pool cache file")
    ap.add_argument("--min-wait", type=float, default=90.0, help="seconds between a bot's actions (min)")
    ap.add_argument("--max-wait", type=float, default=420.0, help="seconds between a bot's actions (max)")
    ap.add_argument("--mock-rooms", action="store_true", help="also run the extra public mock rooms")
    args = ap.parse_args()
    if not args.room:
        ap.error("pass --room or set JAMWAVE_BOT_ROOM")

    logging.basicConfig(level=logging.INFO, format="%(asctime)s %(message)s", datefmt="%H:%M:%S")
    room = "".join(ch for ch in args.room.upper() if ch.isalnum())[:8]
    base = args.server.rstrip("/")
    ws_base = "wss://" + base[8:] if base.startswith("https://") else "ws://" + base.removeprefix("http://")
    specs = PERSONAS + (EXTRA_POOLS if args.mock_rooms else [])
    pools = await asyncio.to_thread(build_pools, args.api.rstrip("/"), Path(args.cache), specs)
    bots = [
        Bot(p, pools.get(p.key, []), f"{ws_base}/ws/{room}", args.api.rstrip("/"), is_host=(i == 0),
            min_wait=args.min_wait, max_wait=args.max_wait)
        for i, p in enumerate(PERSONAS)
    ]
    if args.mock_rooms:
        for mock_code, pool_key, names in MOCK_ROOMS:
            if mock_code == room:
                continue
            pool = pools.get(pool_key, [])
            for i, bot_name in enumerate(names):
                bots.append(
                    Bot(
                        Persona(pool_key, bot_name, []),
                        pool,
                        f"{ws_base}/ws/{mock_code}",
                        args.api.rstrip("/"),
                        is_host=(i == 0),
                        min_wait=args.min_wait,
                        max_wait=args.max_wait,
                        client_key=f"{mock_code.lower()}-{i}",
                    )
                )
    log.info("room %s on %s (%d bots total)", room, base, len(bots))
    runners = []
    for i, b in enumerate(bots):
        if i:
            await asyncio.sleep(0.6)  # stagger joins so each room's first bot creates it cleanly
        runners.append(asyncio.create_task(b.run()))
    await asyncio.gather(*runners)


if __name__ == "__main__":
    try:
        asyncio.run(main())
    except KeyboardInterrupt:
        pass
