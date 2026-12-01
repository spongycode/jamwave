# JamWave web player

A Preact + TypeScript client served at `https://jamwave.pages.dev/app/`. It joins the same `/ws/{roomCode}` rooms as the Android app and plays through the YouTube IFrame player.

```bash
npm install
npm run dev        # Vite on localhost:5174; proxies /api to 127.0.0.1:8788 (wrangler, below)
npm test           # vitest: sync math, clock, lyrics, links
npm run build      # typecheck, then vite -> ../web/app, then esbuild -> ../web/functions/api/[[path]].js
```

Open the app via `localhost`, not `127.0.0.1`: YouTube refuses embeds on a bare-IP origin (error 150).

`npm run build` writes into `../web/`, the Cloudflare Pages deploy folder (a separate repo, not part of this one). The Pages project has no build step, so the built files are committed there. `api/index.js` is the source of the Pages Function behind `GET /api/search?q=&filter=songs|videos|playlists`, `GET /api/suggestions/:videoId` and `GET /api/playlist/:listId[?v=videoId]` (youtubei.js, edge-cached). To run it locally, build once, then serve the deploy folder with `npx wrangler pages dev ../web --ip 127.0.0.1 --port 8788`; `npm run dev` proxies `/api` there.

Add `?debug=1` to the URL for a sync readout (drift, seek lead, playback rate, stalls) with a Copy report button; `?debug=0` turns it off.

## Layout

| Path | Ported from (Android) |
|---|---|
| `src/lib/clock.ts` | `ClockSyncTracker.kt` |
| `src/lib/syncMath.ts` | `SyncMath.kt`, with a seek-only drift policy (the embed has no fine playback rates) |
| `src/lib/socket.ts` | `RoomWebSocketClient.kt` |
| `src/lib/youtube.ts` | `JamWavePlaybackService.kt` (YouTube IFrame player) |
| `src/lib/lyrics.ts` | `LyricsRepository.kt` (LRCLIB only) |
| `src/lib/links.ts` | `DeepLinkParser.kt` |
| `src/store.ts` | `JamWaveCoordinator.kt` |
| `src/ui/*` | `JoinScreen.kt`, `RoomScreen.kt` |
