// Search + Mix suggestions from the same-origin Pages Function (/api/*), with a small LRU cache.
import type { TrackInput } from './protocol';
import type { PlaylistData } from './playlists';

export type SearchFilter = 'songs' | 'videos';

const CACHE_MAX = 25;
const TTL_MS = 10 * 60 * 1000;
const cache = new Map<string, { at: number; tracks: TrackInput[] }>();

function cached(key: string): TrackInput[] | null {
  const hit = cache.get(key);
  if (!hit || Date.now() - hit.at > TTL_MS) return null;
  cache.delete(key);
  cache.set(key, hit); // refresh LRU position
  return hit.tracks;
}

function put(key: string, tracks: TrackInput[]): void {
  if (cache.size >= CACHE_MAX) cache.delete(cache.keys().next().value!);
  cache.set(key, { at: Date.now(), tracks });
}

async function getTracks(url: string, signal?: AbortSignal): Promise<TrackInput[]> {
  const res = await fetch(url, { signal });
  let body: { tracks?: TrackInput[]; error?: string } = {};
  try { body = await res.json(); } catch { /* non-JSON error page */ }
  if (!res.ok) throw new Error(body.error ? 'YouTube search failed' : `Search failed (HTTP ${res.status})`);
  return body.tracks ?? [];
}

export function getCachedSearch(q: string, filter: SearchFilter): TrackInput[] | null {
  return cached(`s:${filter}:${q.trim().toLowerCase()}`);
}

export async function searchTracks(q: string, filter: SearchFilter, signal?: AbortSignal): Promise<TrackInput[]> {
  const key = `s:${filter}:${q.trim().toLowerCase()}`;
  const hit = cached(key);
  if (hit) return hit;
  const tracks = await getTracks(`/api/search?q=${encodeURIComponent(q.trim())}&filter=${filter}`, signal);
  put(key, tracks);
  return tracks;
}

export async function fetchSuggestions(videoId: string, exclude: Set<string>, signal?: AbortSignal): Promise<TrackInput[]> {
  const key = `m:${videoId}`;
  let tracks = cached(key);
  if (!tracks) {
    tracks = await getTracks(`/api/suggestions/${encodeURIComponent(videoId)}`, signal);
    put(key, tracks);
  }
  return tracks.filter((t) => t.videoId !== videoId && !exclude.has(t.videoId));
}

/** A YouTube playlist, album or mix, read anonymously by the Pages Function (first 200 tracks). */
export async function fetchPlaylist(listId: string, videoId: string | undefined, signal?: AbortSignal): Promise<PlaylistData> {
  const qs = videoId ? `?v=${encodeURIComponent(videoId)}` : '';
  const res = await fetch(`/api/playlist/${encodeURIComponent(listId)}${qs}`, { signal });
  let body: { playlist?: PlaylistData; error?: string } = {};
  try { body = await res.json(); } catch { /* non-JSON error page */ }
  if (res.status === 404) throw new Error("Couldn't open this playlist. Private playlists can't be imported; set it to unlisted and try again.");
  if (!res.ok || !body.playlist) throw new Error("Couldn't load this playlist from YouTube, try again");
  return body.playlist;
}

export interface PlaylistSearchResult {
  id: string;
  title: string;
  author: string;
  thumbnailUrl: string;
  trackCount: number | null;
}

const playlistSearchCache = new Map<string, { at: number; list: PlaylistSearchResult[] }>();

/** YouTube Music playlist search (20 results), cached like song search. */
export async function searchPlaylists(q: string, signal?: AbortSignal): Promise<PlaylistSearchResult[]> {
  const key = q.trim().toLowerCase();
  const hit = playlistSearchCache.get(key);
  if (hit && Date.now() - hit.at < TTL_MS) return hit.list;
  const res = await fetch(`/api/search?q=${encodeURIComponent(q.trim())}&filter=playlists`, { signal });
  let body: { playlists?: PlaylistSearchResult[] } = {};
  try { body = await res.json(); } catch { /* non-JSON error page */ }
  if (!res.ok) throw new Error('YouTube playlist search failed');
  const list = body.playlists ?? [];
  if (playlistSearchCache.size >= CACHE_MAX) playlistSearchCache.delete(playlistSearchCache.keys().next().value!);
  playlistSearchCache.set(key, { at: Date.now(), list });
  return list;
}
