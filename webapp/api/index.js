// Cloudflare Pages Function source for /api/* (search + Mix suggestions via youtubei.js).
// Bundled by `npm run build:api` into ../functions/api/[[path]].js so Pages needs no build step.
//   GET /api/search?q=...&filter=songs|videos  -> { tracks: TrackDto[] }
//   GET /api/suggestions/:videoId               -> { tracks: TrackDto[] }
import { Innertube, Log } from 'youtubei.js/cf-worker';

Log.setLevel(Log.Level.NONE);

const MIN_SEC = 35;
const MAX_SEC = 900;
const CACHE_TTL_MS = 10 * 60 * 1000;
const CACHE_MAX = 200;
const EDGE_CACHE_SECONDS = 600;

// Innertube.create() fetches, so it can't run at module load; memoize per isolate.
let ytPromise = null;
function getYt() {
  if (!ytPromise) {
    ytPromise = Innertube.create({ retrieve_player: false }).catch((err) => {
      ytPromise = null;
      throw err;
    });
  }
  return ytPromise;
}

const memo = new Map();
function memoGet(key) {
  const hit = memo.get(key);
  if (!hit || Date.now() - hit.at > CACHE_TTL_MS) {
    memo.delete(key);
    return null;
  }
  return hit.value;
}
function memoPut(key, value) {
  if (memo.size >= CACHE_MAX) memo.delete(memo.keys().next().value);
  memo.set(key, { at: Date.now(), value });
}

const inRange = (sec) => typeof sec === 'number' && sec >= MIN_SEC && sec <= MAX_SEC;
// YT Music thumbnails come as w60-h60; ask for a larger square.
const bigThumb = (url) => (url ? url.replace(/=w\d+-h\d+/, '=w544-h544') : '');

function fromMusicItem(item) {
  const id = item.id ?? item.video_id;
  const sec = item.duration?.seconds;
  if (!id || !inRange(sec)) return null;
  return {
    videoId: id,
    title: item.title?.toString() ?? '',
    artist: item.artists?.map((a) => a.name).join(', ') || item.author?.name || 'Unknown',
    durationMs: sec * 1000,
    thumbnailUrl: bigThumb(item.thumbnail?.contents?.at(-1)?.url ?? item.thumbnail?.at?.(-1)?.url ?? item.thumbnail?.[0]?.url),
  };
}

function fromVideo(v) {
  const sec = v.duration?.seconds;
  if (!v.video_id || v.is_live || v.upcoming || !inRange(sec)) return null;
  return {
    videoId: v.video_id,
    title: v.title?.toString() ?? '',
    artist: v.author?.name ?? 'Unknown',
    durationMs: sec * 1000,
    thumbnailUrl: v.thumbnails?.[0]?.url ?? `https://i.ytimg.com/vi/${v.video_id}/hqdefault.jpg`,
  };
}

async function search(q, filter) {
  const yt = await getYt();
  if (filter === 'videos') {
    const res = await yt.search(q, { type: 'video' });
    return res.videos.filter((v) => v.type === 'Video').map(fromVideo).filter(Boolean);
  }
  const res = await yt.music.search(q, { type: 'song' });
  return (res.songs?.contents ?? []).map(fromMusicItem).filter(Boolean);
}

async function suggestions(videoId) {
  const yt = await getYt();
  const panel = await yt.music.getUpNext(videoId, true);
  return panel.contents
    .filter((c) => c.type === 'PlaylistPanelVideo')
    .map(fromMusicItem)
    .filter((t) => t && t.videoId !== videoId);
}

function json(body, status, extra = {}) {
  return new Response(JSON.stringify(body), {
    status,
    headers: { 'Content-Type': 'application/json; charset=utf-8', ...extra },
  });
}

/** Serves from Cloudflare's edge cache when possible; fills it on a miss. */
async function cached(request, ctx, compute) {
  const cache = globalThis.caches?.default;
  const key = new Request(new URL(request.url).toString(), { method: 'GET' });
  if (cache) {
    const hit = await cache.match(key);
    if (hit) return hit;
  }
  const res = json({ tracks: await compute() }, 200, { 'Cache-Control': `public, max-age=${EDGE_CACHE_SECONDS}` });
  if (cache) ctx.waitUntil(cache.put(key, res.clone()));
  return res;
}

export async function onRequestGet(ctx) {
  const url = new URL(ctx.request.url);
  try {
    if (url.pathname === '/api/search') {
      const q = (url.searchParams.get('q') ?? '').trim().slice(0, 120);
      const filter = url.searchParams.get('filter') === 'videos' ? 'videos' : 'songs';
      if (q.length < 2) return json({ tracks: [] }, 200);
      return await cached(ctx.request, ctx, async () => {
        const key = `s:${filter}:${q.toLowerCase()}`;
        let tracks = memoGet(key);
        if (!tracks) {
          tracks = await search(q, filter);
          memoPut(key, tracks);
        }
        return tracks;
      });
    }
    const m = url.pathname.match(/^\/api\/suggestions\/([A-Za-z0-9_-]{11})$/);
    if (m) {
      return await cached(ctx.request, ctx, async () => {
        const key = `m:${m[1]}`;
        let tracks = memoGet(key);
        if (!tracks) {
          tracks = await suggestions(m[1]);
          memoPut(key, tracks);
        }
        return tracks;
      });
    }
    return json({ error: 'not found' }, 404);
  } catch (err) {
    // Don't leak upstream detail to clients; keep a short reason for logs/debugging.
    console.error('youtube api error', String(err?.message ?? err).slice(0, 300));
    return json({ error: 'upstream' }, 502, { 'Cache-Control': 'no-store' });
  }
}
