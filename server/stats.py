"""Summarize the anonymous usage events written by analytics.py.

On the VM:
    ~/venv/bin/python ~/jamwave-server/stats.py                # last 14 days, bots left out
    ~/venv/bin/python ~/jamwave-server/stats.py --days 60 --bots
    ~/venv/bin/python ~/jamwave-server/stats.py --today        # hour by hour, for launch day
Anywhere (APK download counts come from the public GitHub API):
    python3 server/stats.py --github-only
"""

from __future__ import annotations

import argparse
import json
import os
import statistics
import urllib.request
from collections import Counter, defaultdict
from datetime import datetime, timedelta, timezone
from pathlib import Path

DEFAULT_DIR = os.environ.get("JAMWAVE_EVENTS_DIR", str(Path.home() / "jamwave-events"))
REPO = "spongycode/jamwave"


def load(directory: Path, since: str) -> list[dict]:
    events = []
    for path in sorted(directory.glob("events-*.jsonl")):
        if path.stem.removeprefix("events-") < since:
            continue
        for line in path.read_text(encoding="utf-8").splitlines():
            try:
                events.append(json.loads(line))
            except json.JSONDecodeError:
                pass
    return events


def first_seen(directory: Path) -> dict[str, str]:
    """Day each device first appears in the whole log, to tell new devices from returning ones."""
    seen: dict[str, str] = {}
    for e in load(directory, "0000"):
        if e.get("ev") == "join" and e.get("kind") != "bot":
            seen.setdefault(e["device"], e["t"][:10])
    return seen


def summarize(events: list[dict], bots: bool, bucket: int, seen: dict[str, str]) -> list[dict]:
    """bucket: characters of the timestamp to group by (10 = day, 13 = hour)."""
    human_rooms = {e["room"] for e in events if e.get("ev") == "join" and e.get("kind") != "bot"}
    rows: dict[str, dict] = defaultdict(lambda: {
        "devices": set(), "kinds": defaultdict(set), "new": set(), "rooms": 0, "together": set(),
        "listen_s": 0, "sessions": [], "tracks": 0, "playlists": 0, "cmds": Counter(),
        "rejected": Counter(), "peak": 0, "restarts": 0,
    })
    live: set[tuple[str, str]] = set()
    for e in events:
        key = e["t"][:bucket]
        r = rows[key]
        ev = e.get("ev")
        is_bot = e.get("kind") == "bot"
        if ev == "server_started":
            r["restarts"] += 1
            live.clear()
        elif ev == "room_created":
            if bots or e["room"] in human_rooms:
                r["rooms"] += 1
        elif ev == "join":
            if is_bot and not bots:
                continue
            live.add((e["room"], e["device"]))
            r["peak"] = max(r["peak"], len(live))
            r["devices"].add(e["device"])
            r["kinds"][e["kind"]].add(e["device"])
            if seen.get(e["device"]) == e["t"][:10]:
                r["new"].add(e["device"])
            if e.get("humans", 0) >= 2:
                r["together"].add(e["room"])
        elif ev == "leave":
            if is_bot and not bots:
                continue
            live.discard((e["room"], e["device"]))
            r["listen_s"] += e.get("seconds", 0)
            r["sessions"].append(e.get("seconds", 0))
        elif ev == "cmd":
            r["cmds"][e["cmd"]] += 1
            if e["cmd"] in ("add_track", "add_tracks"):
                r["tracks"] += e.get("tracks", 0)
            if e["cmd"] == "add_tracks":
                r["playlists"] += 1
        elif ev == "rejected":
            r["rejected"][e["reason"]] += 1
    out = []
    for key in sorted(rows):
        r = rows[key]
        out.append({
            "when": key,
            "devices": len(r["devices"]),
            "web": len(r["kinds"]["web"]),
            "android": len(r["kinds"]["android"]),
            "new": len(r["new"]),
            "rooms": r["rooms"],
            "together": len(r["together"]),
            "peak": r["peak"],
            "listen_h": round(r["listen_s"] / 3600, 1),
            "median_min": round(statistics.median(r["sessions"]) / 60, 1) if r["sessions"] else 0,
            "tracks": r["tracks"],
            "playlists": r["playlists"],
            "cmds": r["cmds"],
            "rejected": r["rejected"],
            "restarts": r["restarts"],
        })
    return out


def print_table(rows: list[dict]) -> None:
    cols = [
        ("when", "when"), ("devices", "devices"), ("web", "web"), ("android", "android"),
        ("new", "new"), ("rooms", "rooms"), ("together", "2+ ppl"), ("peak", "peak"),
        ("listen_h", "listen h"), ("median_min", "med min"), ("tracks", "tracks"),
        ("playlists", "playlists"),
    ]
    widths = [max(len(title), *(len(str(r[k])) for r in rows)) for k, title in cols]
    print("  ".join(title.rjust(w) for (_, title), w in zip(cols, widths)))
    for r in rows:
        print("  ".join(str(r[k]).rjust(w) for (k, _), w in zip(cols, widths)))
    cmds = sum((r["cmds"] for r in rows), Counter())
    rejected = sum((r["rejected"] for r in rows), Counter())
    restarts = sum(r["restarts"] for r in rows)
    if cmds:
        print("\nactions:", ", ".join(f"{k} {v}" for k, v in cmds.most_common()))
    if rejected:
        print("turned away:", ", ".join(f"{k} {v}" for k, v in rejected.most_common()))
    if restarts:
        print("server restarts:", restarts)
    print(
        "\ndevices = distinct devices that joined a room; new = first time ever seen; "
        "2+ ppl = rooms where at least two people (not bots) were in at once; "
        "peak = most people connected at the same time; med min = median time in a room per visit."
    )


def github_downloads() -> None:
    req = urllib.request.Request(
        f"https://api.github.com/repos/{REPO}/releases?per_page=30",
        headers={"Accept": "application/vnd.github+json", "User-Agent": "jamwave-stats"},
    )
    with urllib.request.urlopen(req, timeout=15) as resp:
        releases = json.load(resp)
    print("APK downloads from GitHub releases (jamwave.apk + versioned copy):")
    total = 0
    for rel in releases:
        n = sum(a.get("download_count", 0) for a in rel.get("assets", []) if a.get("name", "").endswith(".apk"))
        total += n
        print(f"  {rel.get('tag_name', '?'):>10}  {n:>6}  {rel.get('published_at', '')[:10]}")
    print(f"  {'total':>10}  {total:>6}")


def main() -> None:
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--dir", default=DEFAULT_DIR, help=f"events directory (default {DEFAULT_DIR})")
    ap.add_argument("--days", type=int, default=14)
    ap.add_argument("--today", action="store_true", help="today only, hour by hour (UTC)")
    ap.add_argument("--bots", action="store_true", help="include the room bots")
    ap.add_argument("--json", action="store_true", help="print rows as JSON")
    ap.add_argument("--github", action="store_true", help="also show APK downloads per release")
    ap.add_argument("--github-only", action="store_true")
    args = ap.parse_args()

    if not args.github_only:
        directory = Path(args.dir)
        if not directory.is_dir():
            raise SystemExit(f"No events directory at {directory} (is JAMWAVE_EVENTS_DIR set for the server?)")
        now = datetime.now(timezone.utc)
        since = now.strftime("%Y-%m-%d") if args.today else (now - timedelta(days=args.days - 1)).strftime("%Y-%m-%d")
        rows = summarize(load(directory, since), args.bots, 13 if args.today else 10, first_seen(directory))
        if args.json:
            print(json.dumps(rows, default=dict, indent=2))
        elif rows:
            print_table(rows)
        else:
            print("No events yet.")
    if args.github or args.github_only:
        print()
        github_downloads()


if __name__ == "__main__":
    main()
