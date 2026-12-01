# JamWave

Listen to music with friends in sync, wherever they are. Create a room, share the code, and everyone hears the same moment of the same song, on Android or in the browser.

![Two devices playing the same song in sync](docs/demo.gif)

**Try it:** [jamwave.pages.dev/app](https://jamwave.pages.dev/app/) in your browser, or get the Android app at [jamwave.pages.dev](https://jamwave.pages.dev).

- **Android app**: background playback, lock-screen controls, fine-grained sync by nudging playback speed.
- **Web player** ([jamwave.pages.dev/app](https://jamwave.pages.dev/app/)): no install; joins the same rooms through the YouTube embedded player.
- Shared queue with drag-to-reorder and swipe-to-delete (with undo), autoplay suggestions, synced lyrics, invite links.
- Import YouTube / YouTube Music playlists by pasting a link, and keep your own playlists on the device. No accounts anywhere.

Typical sync between listeners is under 100 ms, including a slow phone on a 0.8 Mb/s connection.

## How it works

A small server keeps the authoritative room timeline: "track X started at position P at server time T". Every client estimates the server clock with SNTP-style ping bursts (keeping the lowest round trips), projects where the song should be right now, and corrects its own player toward that.

- **Readiness barrier**: a new track starts only when every listener has buffered it (or after 5 s), at a scheduled server time, so everyone starts on the same millisecond.
- **Conflict checks**: every command carries the room version it was based on, so two people pressing Next at once skip one track, not two.
- **Android**: drift is corrected by playing at 0.985x or 1.015x until caught up, with a hard seek above 1.5 s.
- **Web**: the YouTube embed can only change speed in 0.25 steps, so every correction is a seek. It learns each device's seek cost (on one slow phone, about 1.5 s) and seeks ahead by that much, only judges drift once playback is back to 1.00x, and backs off when corrections don't hold.

**Room bots** (`server/bots.py`): four listeners (olivia, आरव, ليلى, дима) that keep a private test room busy with Hollywood, Bollywood, Arabic and Russian songs, seeking, skipping and reordering every 35–75 s. Handy for testing sync and conflict handling without a crowd of friends.

More detail: [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md).

## Repository layout

| Path | What |
|---|---|
| `android/` | Kotlin, Jetpack Compose, Media3 ExoPlayer, NewPipeExtractor |
| `server/` | Python FastAPI WebSocket server: room state, clock sync, readiness barrier |
| `webapp/` | Preact + TypeScript web player, plus the search API (youtubei.js on Cloudflare Pages Functions) |
| `site/` | Landing page and `/join/:code` invite pages on Cloudflare Pages |
| `promo/` | Source of the promo video (animated in HTML, rendered frame by frame) |
| `docs/` | Architecture notes |

## Running it locally

**Server**
```bash
cd server
uv run --with-requirements requirements.txt --with pytest --with httpx pytest -q
uv run --with-requirements requirements.txt uvicorn main:app --host 127.0.0.1 --port 8000
```

**Web player**
```bash
cd webapp
npm install
npm test
npm run dev   # http://localhost:5174/app/ (use localhost, not 127.0.0.1: YouTube blocks bare-IP embeds)
```
Served from localhost (or `npm run dev`), the home screen shows a "Sync server" setting; set it to `http://127.0.0.1:8000`. Search needs the Pages Function; see [webapp/README.md](webapp/README.md).

**Android**
```bash
cd android
./gradlew testDebugUnitTest assembleDebug
```
Release builds read signing details from `android/keystore.properties` (not in the repo). Releases are cut by pushing a tag; see [docs/RELEASING.md](docs/RELEASING.md).

## Limitations

- **No background play in mobile browsers.** The web player uses YouTube's embedded player, which mobile browsers pause when the screen locks. Use the Android app for that.
- Rooms live in server memory; a server restart ends them.
- The public server has per-network limits on connections and new rooms.
- The apps find the sync server through `site/config.json` on the website, so the server can move without an app update (Android 0.3.5+).

## Disclaimer

JamWave is an unofficial, non-commercial project and is not affiliated with YouTube or Google. The Android app fetches audio with NewPipeExtractor, as NewPipe does; the web player uses YouTube's official embedded player. Lyrics come from [LRCLIB](https://lrclib.net). Respect the terms of the services you use and the rights of artists.

## Contributing

See [CONTRIBUTING.md](CONTRIBUTING.md). Security issues: [SECURITY.md](SECURITY.md).

Running your own server: [docs/SELF_HOSTING.md](docs/SELF_HOSTING.md). Operating the hosted service and handing it over: [docs/OPERATIONS.md](docs/OPERATIONS.md). Releases: [docs/RELEASING.md](docs/RELEASING.md).

## License

[GPL-3.0](LICENSE). The Android app depends on NewPipeExtractor (GPL-3.0).

Promo music: Janji – Heroes Tonight (feat. Johnning) [NCS Release].
