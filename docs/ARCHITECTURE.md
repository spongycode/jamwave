# JamWave architecture

```mermaid
flowchart LR
    subgraph Android["Android app"]
        A_UI["Compose UI"] --> A_COORD["JamWaveCoordinator"]
        A_COORD --> A_SVC["JamWavePlaybackService\nExoPlayer + ClockSyncTracker + SyncMath"]
        A_COORD --> A_YT["NewPipeExtractor\nsearch + audio streams"]
    end
    subgraph Web["Web player (Cloudflare Pages)"]
        W_UI["Preact UI"] --> W_STORE["store.ts"]
        W_STORE --> W_ENG["YouTubeEngine\nIFrame player + seek-only drift control"]
        W_STORE --> W_API["/api/search, /api/suggestions\nPages Function (youtubei.js)"]
    end
    subgraph Server["Sync server (FastAPI)"]
        HUB["RoomHub: rooms, sockets, barrier timers, limits"] --> CORE["RoomState (sync_core.py)"]
    end
    A_COORD <-->|"WSS /ws/{room}"| HUB
    W_STORE <-->|"WSS /ws/{room}"| HUB
    A_COORD --> LRC["LRCLIB"]
    W_STORE --> LRC
```

Android and web clients speak the same JSON protocol and share rooms.

## Server (`server/`)

`sync_core.py` is a pure, in-memory state machine per room: queue, current track, members, suggestions and the timeline anchor (`status`, `anchorPositionMs`, `anchorServerTimeMs`, `playbackSpeed`). Every state change bumps `stateVersion`; commands carry `baseStateVersion` and are ignored when stale, which makes simultaneous actions (two people pressing Next) safe.

`main.py` is the FastAPI WebSocket hub.

`analytics.py` writes anonymous usage events (joins, leaves, commands, rejections) as daily JSON-lines files when `JAMWAVE_EVENTS_DIR` is set; it is off by default. The device type (web, Android, bot) comes from the WebSocket User-Agent; room codes and device ids are stored only as salted hashes, and no IPs, names or titles are written. `stats.py` turns the files into daily or hourly tables.

**WebSocket** `GET /ws/{roomCode}?clientId=&name=&create=true|false`
- Clock: `PING {t1}` -> `PONG {t1, t2, t3}`; clients report their best RTT with `CLOCK_REPORT`.
- Queue: `CMD_ADD_TRACK`, `CMD_ADD_TRACKS` (a whole playlist as one action: `tracks`, `position` `end`|`next`, `label`; max 200), `CMD_SELECT_TRACK`, `CMD_REMOVE_TRACK`, `CMD_MOVE_TRACK`, `CMD_SET_SUGGESTIONS`, `CMD_DISMISS_SUGGESTION`, `CMD_SET_AUTOPLAY`.
- Playback: `CMD_PLAY`, `CMD_PAUSE`, `CMD_SEEK`, `CMD_SEEKING`, `CMD_NEXT`, `CMD_PREV`, `CMD_TRACK_ENDED`, `CMD_CLIENT_READY`, `CMD_RENAME`.
- The server broadcasts `ROOM_STATE` after every change.
- Close codes: `4400` invalid room code, `4404` room not found, `4429` limited (server or room full, too many rooms or connections from one network).

**Readiness barrier**: a new track enters `BUFFERING`; each client loads it and sends `CMD_CLIENT_READY`. When all are ready (or after 5 s), the server schedules the start slightly in the future, based on the slowest member's round trip, and every client starts at that server time.

**Limits** (env-configurable): 1000 rooms, 50 members per room, 500 queued tracks; per network (an IPv4 address or an IPv6 /64) 200 sockets, 60 new rooms per 10 minutes and 30 room lookups (`GET /rooms/:code`) per minute; 64 KB messages (also enforced as uvicorn's `--ws-max-size`); a per-socket rate limit of 20 messages per second (burst 60). Track fields are length-capped on every path that stores them. The per-network limits are generous on purpose, because mobile carriers and campus Wi-Fi put many people behind one address. Behind a reverse proxy, run uvicorn with `--proxy-headers` so limits see real client IPs (see `deploy/jamwave.service`).

Room codes are normalized once (A-Z and 0-9, at most 8 characters) when a socket connects, and every later lookup uses that code. Removing a track and reporting a track's end are idempotent by `queueItemId`, so they don't need a matching `baseStateVersion`.

Empty rooms are kept for 120 s so a reconnecting listener finds them again.

## Clock sync (both clients)

Each client sends a burst of 6 pings 140 ms apart on connect, then one every 15 s (and a new burst when a background tab becomes visible). From each `PONG`, RTT = `(t4 - t1) - (t3 - t2)` and offset = `((t2 - t1) + (t3 - t4)) / 2`. It keeps up to 32 samples, averages the offset of the 3 lowest-RTT samples, and only moves the estimate by more than 10 ms (hysteresis). Local clocks are monotonic (`SystemClock.elapsedRealtime()`, `performance.now()`).

Target position while playing: `anchorPositionMs + (serverNow - anchorServerTimeMs) * playbackSpeed`.

## Android playback

`JamWavePlaybackService` is a Media3 `MediaSessionService` with ExoPlayer and a 250 MB `SimpleCache`, so seeks and the next track are instant. A 250 ms loop compares the player position with the target:
- within the deadband (enter 120 ms, exit 45 ms): play at 1.0x;
- otherwise: play at 0.985x or 1.015x until caught up;
- above 1.5 s: hard seek.

Audio comes from NewPipeExtractor (progressive itags 140/251 preferred); search and YouTube Mix suggestions run on the device.

## Web playback

The web player uses the YouTube IFrame player, which allows only 0.25-step playback rates. So drift can only be fixed by seeking, and each seek has a cost that varies a lot by device. `src/lib/syncMath.ts` (`SeekDriftController`) handles this:

- **Learned seek lead**: seeks land ahead of the target by the measured cost. Measured on a slow Android phone: after each seek it played at ~0.8x for 5-15 s, then at 1.00x about 1.5 s behind. The lead is learned from drift measured after playback is back to 1.00x (a 5 s window, at least 6 s after the seek; 20 s fallback), the first time in full and then halfway per measurement.
- **Costly seeks**: when the median time from seek to playing is over 500 ms, small corrections need 250 ms of drift instead of 120 ms.
- **Backoff**: when a correction is needed again soon after the last one, the cooldown doubles (3 s up to 30 s) and the threshold rises to 300 ms; a minute without corrections resets it.
- Anything over 5 s off is fixed immediately.

Other behaviour in `src/lib/youtube.ts`:
- each track is pre-loaded muted, parked at 0, and reported ready, then started at the scheduled time;
- playback stops 600 ms before the real end and reports the track as ended, so YouTube's end screen of suggestions never appears;
- captions are unloaded, and the embed ignores pointer input (the room controls are the only way to control it);
- if the room is playing but the local player is paused (and the tab is visible), it resumes in sync.

`/app/?debug=1` shows a live readout (drift, seek lead, playback rate, stalls split by cause) and can copy a JSON report of the last 300 player events. These reports are how the phone behaviour above was found.

**Search and playlists** run as a Cloudflare Pages Function (`webapp/api/index.js`, youtubei.js): `/api/search` (songs, videos, or `filter=playlists` for YouTube Music playlist search), `/api/suggestions/:videoId`, and `/api/playlist/:listId` (public and unlisted playlists, albums and mixes, first 200 tracks, read anonymously) with an in-memory cache plus the Cloudflare edge cache, so it runs from Cloudflare's network rather than a single server IP.

**Known limits**: mobile browsers pause the embedded player when the screen locks or the tab is in the background; there is no way around that with the embed.

## Playlists

No accounts. Pasting a YouTube or YouTube Music playlist, album or mix link into search shows a preview with **Add all**, **Shuffle in** and **Play next**; each sends one `CMD_ADD_TRACKS`, so the import is a single action and a single toast for everyone ("added Road Trip (42 tracks)"). Shuffling happens on the client. Private playlists can't be read without a Google login, so they aren't supported.

**My playlists** are saved on the device (web: `localStorage`; Android: app storage): save a pasted playlist, or save the current queue from Up Next. Up to 100 playlists of 500 tracks each. Search has four chips: Songs, Videos, **Playlists** (YouTube playlist search; a result opens the same preview card) and **Saved** (playlists on this device). An empty room offers "Load a saved playlist", and Up Next has a "My playlists" shortcut, both opening Saved.

## Lyrics

Both clients search [LRCLIB](https://lrclib.net) and score candidates: synced lyrics first, then duration match, artist match, and script preference (Latin, then Devanagari, then others). Android also falls back to YouTube captions.

## Hosting (reference deployment)

- Sync server: an Ubuntu VM running uvicorn on `127.0.0.1:8000` behind Caddy, which terminates TLS. It only hosts rooms; `/` and `/join/:code` on it redirect to the website.
- Web: Cloudflare Pages serves the landing page, `/join/:code` invite pages, the web player at `/app/`, the API at `/api/*`, and `version.json` for in-app updates.
- Releases: pushing a `vX.Y.Z` tag builds, signs and publishes everything (see [RELEASING.md](RELEASING.md)). APKs are GitHub release assets; `jamwave.pages.dev/downloads/jamwave-latest.apk` redirects to the latest one.
- The Android app checks `version.json`, downloads the APK, verifies its SHA-256, size, package name, version and signing certificate, and installs it through a `FileProvider`.
- The apps read `jamwave.pages.dev/config.json` (`syncServerUrl`, https only) at start, cache it, and use it as the default server for the next room; the built-in address is the fallback. This lets the server move without an app release.
- Choosing a different sync server is a developer setting (debug builds, or the web player served from localhost). Elsewhere other servers are only reachable through https invite links, after confirming.
