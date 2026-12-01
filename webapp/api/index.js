// Cloudflare Pages Function source for /api/* (search + Mix suggestions via youtubei.js).
// Bundled by `npm run build:api` into ../web/functions/api/[[path]].js so Pages needs no build step.
//   GET /api/search?q=...&filter=songs|videos  -> { tracks: TrackDto[] }
//   GET /api/search?q=...&filter=playlists     -> { playlists: { id, title, author, thumbnailUrl, trackCount }[] }
//   GET /api/suggestions/:videoId               -> { tracks: TrackDto[] }
//   GET /api/playlist/:listId[?v=videoId]       -> { playlist: { id, title, author, thumbnailUrl, total, truncated, tracks } }
import { Innertube, Log, YTNodes } from 'youtubei.js/cf-worker';

Log.setLevel(Log.Level.NONE);

const MIN_SEC = 35;
const MAX_SEC = 900;
const CACHE_TTL_MS = 10 * 60 * 1000;
const CACHE_MAX = 200;
const EDGE_CACHE_SECONDS = 600;
const PLAYLIST_MAX_TRACKS = 200;
// Playlists hold full songs and albums, so allow longer tracks than search does.
const PLAYLIST_MAX_SEC = 3600;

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

const inRange = (sec, max = MAX_SEC) => typeof sec === 'number' && sec >= MIN_SEC && sec <= max;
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

async function searchPlaylists(q) {
  const yt = await getYt();
  const res = await yt.music.search(q, { type: 'playlist' });
  const seen = new Set();
  const out = [];
  for (const i of res.playlists?.contents ?? []) {
    let id = String(i.id ?? '');
    if (id.startsWith('VL')) id = id.slice(2);
    if (!/^[A-Za-z0-9_-]{2,64}$/.test(id) || seen.has(id)) continue;
    seen.add(id);
    const count = Number(String(i.item_count ?? '').replace(/[^0-9]/g, ''));
    out.push({
      id,
      title: i.title?.toString?.() ?? String(i.title ?? 'Playlist'),
      author: (i.author?.name ?? '').replace(/ - Topic$/, ''),
      thumbnailUrl: i.thumbnail?.contents?.[0]?.url ?? '',
      trackCount: count > 0 ? count : null,
    });
    if (out.length >= 20) break;
  }
  return out;
}

async function suggestions(videoId) {
  const yt = await getYt();
  const panel = await yt.music.getUpNext(videoId, true);
  return panel.contents
    .filter((c) => c.type === 'PlaylistPanelVideo')
    .map(fromMusicItem)
    .filter((t) => t && t.videoId !== videoId);
}

// Playlist pages return LockupView items (content_id, metadata rows) or, on older layouts,
// PlaylistVideo items (id, author, duration).
function fromPlaylistVideo(v) {
  const id = v.content_id ?? v.id ?? v.video_id;
  if (v.content_type && v.content_type !== 'VIDEO') return null;
  const sec = v.duration?.seconds;
  if (!id || v.is_live || v.is_upcoming || v.is_playable === false || !inRange(sec, PLAYLIST_MAX_SEC)) return null;
  const rowAuthor = v.metadata?.metadata?.metadata_rows?.[0]?.metadata_parts?.[0]?.text?.toString();
  const title = (v.metadata?.title ?? v.title)?.toString() ?? '';
  return {
    videoId: id,
    title,
    artist: (rowAuthor ?? v.author?.name ?? 'Unknown').replace(/ - Topic$/, ''),
    durationMs: sec * 1000,
    thumbnailUrl: `https://i.ytimg.com/vi/${id}/hqdefault.jpg`,
  };
}

async function playlist(listId, seedVideoId) {
  const yt = await getYt();
  // Mixes (RD...: song radios, artist mixes like RDEM..., album radios RDCLAK...) aren't browsable
  // playlists ("This playlist type is unviewable"). YouTube Music's Up Next for the list returns
  // its tracks, with or without a seed video.
  if (listId.startsWith('RD')) {
    const seed = seedVideoId || (listId.length === 13 ? listId.slice(2) : '');
    const r = await yt.actions.execute('/next', { playlistId: listId, ...(seed ? { videoId: seed } : {}), client: 'YTMUSIC', parse: true });
    const seen = new Set();
    const tracks = (r.contents_memo?.getType(YTNodes.PlaylistPanelVideo) ?? [])
      .map(fromMusicItem)
      .filter((t) => t && !seen.has(t.videoId) && seen.add(t.videoId))
      .slice(0, PLAYLIST_MAX_TRACKS);
    if (!tracks.length) {
      const e = new Error('empty mix');
      e.status = 404;
      throw e;
    }
    const artist = tracks[0].artist.split(/,| & /)[0].trim();
    const title = listId.startsWith('RDEM') && artist ? `${artist} Mix` : listId.startsWith('RDCLAK') ? 'Album radio' : 'YouTube Mix';
    return { id: listId, title, author: 'YouTube', thumbnailUrl: tracks[0].thumbnailUrl, total: tracks.length, truncated: false, tracks };
  }
  let page;
  try {
    page = await yt.getPlaylist(listId);
  } catch (err) {
    // Private, deleted and mistyped playlists all come back as "does not exist".
    if (/does not exist|private|unavailable|status code (400|404)/i.test(String(err?.message))) {
      const e = new Error('playlist unavailable');
      e.status = 404;
      throw e;
    }
    throw err;
  }
  const info = page.info ?? {};
  const tracks = [];
  const seen = new Set();
  let more = false;
  for (let pages = 0; pages < 10; pages++) {
    for (const v of page.videos ?? page.items ?? []) {
      const t = fromPlaylistVideo(v);
      if (t && !seen.has(t.videoId)) { seen.add(t.videoId); tracks.push(t); }
    }
    more = !!page.has_continuation;
    if (tracks.length >= PLAYLIST_MAX_TRACKS || !more) break;
    page = await page.getContinuation();
  }
  const total = Number(String(info.total_items ?? '').replace(/[^0-9]/g, '')) || tracks.length;
  return {
    id: listId,
    title: (info.title?.toString() || 'Playlist').replace(/^Album - /, ''),
    author: info.author?.name ?? '',
    // Playlist covers come back as letterboxed 16:9 maxres images; the first track's art reads better.
    thumbnailUrl: tracks[0]?.thumbnailUrl ?? info.thumbnails?.[0]?.url ?? '',
    total,
    truncated: tracks.length > PLAYLIST_MAX_TRACKS || (tracks.length >= PLAYLIST_MAX_TRACKS && more),
    tracks: tracks.slice(0, PLAYLIST_MAX_TRACKS),
  };
}

function json(body, status, extra = {}) {
  return new Response(JSON.stringify(body), {
    status,
    headers: { 'Content-Type': 'application/json; charset=utf-8', ...extra },
  });
}

/** Serves from Cloudflare's edge cache when possible; fills it on a miss. */
async function cached(request, ctx, compute, wrap = (tracks) => ({ tracks })) {
  const cache = globalThis.caches?.default;
  const key = new Request(new URL(request.url).toString(), { method: 'GET' });
  if (cache) {
    const hit = await cache.match(key);
    if (hit) return hit;
  }
  const res = json(wrap(await compute()), 200, { 'Cache-Control': `public, max-age=${EDGE_CACHE_SECONDS}` });
  if (cache) ctx.waitUntil(cache.put(key, res.clone()));
  return res;
}

export async function onRequestGet(ctx) {
  const url = new URL(ctx.request.url);
  try {
    if (url.pathname === '/api/search') {
      const q = (url.searchParams.get('q') ?? '').trim().slice(0, 120);
      const rawFilter = url.searchParams.get('filter');
      if (rawFilter === 'playlists') {
        if (q.length < 2) return json({ playlists: [] }, 200);
        return await cached(ctx.request, ctx, async () => {
          const key = `sp:${q.toLowerCase()}`;
          let list = memoGet(key);
          if (!list) {
            list = await searchPlaylists(q);
            memoPut(key, list);
          }
          return list;
        }, (playlists) => ({ playlists }));
      }
      const filter = rawFilter === 'videos' ? 'videos' : 'songs';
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
    const pl = url.pathname.match(/^\/api\/playlist\/([A-Za-z0-9_-]{2,64})$/);
    if (pl) {
      const v = url.searchParams.get('v');
      const seed = v && /^[A-Za-z0-9_-]{11}$/.test(v) ? v : '';
      return await cached(ctx.request, ctx, async () => {
        const key = `p:${pl[1]}:${seed}`;
        let result = memoGet(key);
        if (!result) {
          result = await playlist(pl[1], seed);
          memoPut(key, result);
        }
        return result;
      }, (p) => ({ playlist: p }));
    }
    return json({ error: 'not found' }, 404);
  } catch (err) {
    if (err?.status === 404) return json({ error: 'unavailable' }, 404, { 'Cache-Control': 'public, max-age=60' });
    // Don't leak upstream detail to clients; keep a short reason for logs/debugging.
    console.error('youtube api error', String(err?.message ?? err).slice(0, 300));
    return json({ error: 'upstream' }, 502, { 'Cache-Control': 'no-store' });
  }
}
