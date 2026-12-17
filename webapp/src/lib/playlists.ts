// Playlist links and "My playlists" saved on this device (no accounts). Mirrors the Android app.
import type { TrackInput } from './protocol';

export interface PlaylistLink {
  listId: string;
  /** Seed video for mixes (RD...), from `v=` in a watch link. */
  videoId?: string;
}

export interface PlaylistData {
  id: string;
  title: string;
  author: string;
  thumbnailUrl: string;
  total: number;
  truncated: boolean;
  tracks: TrackInput[];
}

export interface SavedPlaylist {
  id: string;
  name: string;
  tracks: TrackInput[];
  createdAt: number;
  updatedAt: number;
  sourceUrl: string | null;
}

export const MAX_SAVED_PLAYLISTS = 100;
export const MAX_SAVED_TRACKS = 500;
export const MAX_NAME_LENGTH = 60;
/** Tracks sent in one CMD_ADD_TRACKS (the server enforces the same cap). */
export const MAX_IMPORT_TRACKS = 200;
/** Budget for one CMD_ADD_TRACKS as UTF-8 JSON; the server drops messages over 64 KB. */
export const MAX_ADD_MESSAGE_BYTES = 60_000;

const utf8Length = (text: string) => new TextEncoder().encode(text).length;

/** The longest prefix of `tracks` whose message (from `build`) fits in maxBytes. */
export function fitTracksToMessage<T>(tracks: T[], build: (tracks: T[]) => unknown, maxBytes = MAX_ADD_MESSAGE_BYTES): T[] {
  let bytes = utf8Length(JSON.stringify(build([])));
  let n = 0;
  for (const t of tracks) {
    bytes += utf8Length(JSON.stringify(t)) + (n ? 1 : 0);
    if (bytes > maxBytes) break;
    n++;
  }
  return n === tracks.length ? tracks : tracks.slice(0, n);
}

const LIST_ID_RE = /^[A-Za-z0-9_-]{2,64}$/;
// Bare ids people paste: playlists, albums, mixes, channel uploads, favourites. The part after
// the prefix must look like an id (long, with a digit, - or _, or mixed case), so searches such
// as "PLAYBOICARTI" or "FLASHLIGHTS" stay searches. Short ids still work inside a link.
const BARE_ID_RE = /^(PL|OLAK5uy_|RD|UU|FL)([A-Za-z0-9_-]{16,62})$/;
function isBarePlaylistId(text: string): boolean {
  const m = BARE_ID_RE.exec(text);
  if (!m) return false;
  const body = m[2];
  return /[0-9_-]/.test(body) || (/[a-z]/.test(body) && /[A-Z]/.test(body));
}
const VIDEO_ID_RE = /^[A-Za-z0-9_-]{11}$/;
const YT_HOST_RE = /(^|\.)(youtube\.com|youtu\.be|youtube-nocookie\.com)$/i;

/** Recognises a YouTube / YouTube Music playlist link or a bare playlist id; null otherwise. */
export function parsePlaylistLink(input: string): PlaylistLink | null {
  const text = input.trim();
  if (!text) return null;
  if (isBarePlaylistId(text)) return { listId: text };
  let url: URL;
  try {
    url = new URL(/^[a-z]+:\/\//i.test(text) ? text : `https://${text}`);
  } catch {
    return null;
  }
  if (!YT_HOST_RE.test(url.hostname)) return null;
  let listId = url.searchParams.get('list') ?? '';
  if (listId.startsWith('VL')) listId = listId.slice(2);
  // LL (Liked videos) and WL (Watch later) are always private.
  if (!LIST_ID_RE.test(listId) || listId === 'LL' || listId === 'WL') return null;
  const v = url.searchParams.get('v') ?? (url.hostname.endsWith('youtu.be') ? url.pathname.slice(1) : '');
  return VIDEO_ID_RE.test(v) ? { listId, videoId: v } : { listId };
}

export function playlistSourceUrl(link: PlaylistLink): string {
  return `https://www.youtube.com/playlist?list=${link.listId}`;
}

/** Fisher-Yates; returns a new array. */
export function shuffled<T>(items: readonly T[], rand: () => number = Math.random): T[] {
  const a = [...items];
  for (let i = a.length - 1; i > 0; i--) {
    const j = Math.floor(rand() * (i + 1));
    [a[i], a[j]] = [a[j], a[i]];
  }
  return a;
}

function cleanTrack(t: TrackInput): TrackInput {
  const { videoId, title, artist, durationMs, thumbnailUrl } = t;
  return { videoId, title, artist, durationMs, thumbnailUrl };
}

export function cleanName(name: string): string {
  return name.trim().replace(/\s+/g, ' ').slice(0, MAX_NAME_LENGTH);
}

export interface KeyValueStore {
  getItem(key: string): string | null;
  setItem(key: string, value: string): void;
}

const STORAGE_KEY = 'jw.playlists';

/** Saved playlists, newest first. Pure apart from the injected storage, so it's unit-testable. */
export class PlaylistStore {
  constructor(private readonly storage: KeyValueStore | null, private readonly now: () => number = Date.now) {}

  list(): SavedPlaylist[] {
    try {
      const raw = this.storage?.getItem(STORAGE_KEY);
      const parsed = raw ? (JSON.parse(raw) as SavedPlaylist[]) : [];
      return Array.isArray(parsed) ? parsed.filter((p) => p && typeof p.id === 'string' && Array.isArray(p.tracks)) : [];
    } catch {
      return [];
    }
  }

  private write(list: SavedPlaylist[]): void {
    try {
      this.storage?.setItem(STORAGE_KEY, JSON.stringify(list));
    } catch {
      throw new Error('Could not save on this device (storage is full or blocked)');
    }
  }

  /**
   * Saves a playlist. With a sourceUrl that's already saved, updates that one instead of
   * duplicating it. Throws when the device already holds the maximum number of playlists.
   */
  save(name: string, tracks: TrackInput[], sourceUrl: string | null = null): SavedPlaylist {
    const list = this.list();
    const clean = tracks.slice(0, MAX_SAVED_TRACKS).map(cleanTrack);
    const at = this.now();
    const existing = sourceUrl ? list.find((p) => p.sourceUrl === sourceUrl) : undefined;
    if (existing) {
      const updated = { ...existing, name: cleanName(name) || existing.name, tracks: clean, updatedAt: at };
      this.write([updated, ...list.filter((p) => p.id !== existing.id)]);
      return updated;
    }
    if (list.length >= MAX_SAVED_PLAYLISTS) throw new Error(`You can keep up to ${MAX_SAVED_PLAYLISTS} playlists; delete one first`);
    const created: SavedPlaylist = {
      id: crypto.randomUUID(),
      name: cleanName(name) || 'Untitled playlist',
      tracks: clean,
      createdAt: at,
      updatedAt: at,
      sourceUrl,
    };
    this.write([created, ...list]);
    return created;
  }

  rename(id: string, name: string): void {
    const clean = cleanName(name);
    if (!clean) return;
    this.write(this.list().map((p) => (p.id === id ? { ...p, name: clean, updatedAt: this.now() } : p)));
  }

  remove(id: string): void {
    this.write(this.list().filter((p) => p.id !== id));
  }
}

const LIKED_STORAGE_KEY = 'jw.liked';

/** Locally saved "Liked Songs" (newest first). Uses the same KeyValueStore pattern as PlaylistStore. */
export class LikedSongsStore {
  constructor(private readonly storage: KeyValueStore | null) {}

  list(): TrackInput[] {
    try {
      const raw = this.storage?.getItem(LIKED_STORAGE_KEY);
      const parsed = raw ? (JSON.parse(raw) as TrackInput[]) : [];
      return Array.isArray(parsed) ? parsed.filter((t) => t && typeof t.videoId === 'string' && t.videoId) : [];
    } catch {
      return [];
    }
  }

  private write(list: TrackInput[]): void {
    try {
      this.storage?.setItem(LIKED_STORAGE_KEY, JSON.stringify(list));
    } catch {
      throw new Error('Could not save on this device (storage is full or blocked)');
    }
  }

  toggle(track: TrackInput): { liked: boolean; tracks: TrackInput[] } {
    const clean = cleanTrack(track);
    if (!clean.videoId) return { liked: false, tracks: this.list() };
    const current = this.list();
    const exists = current.some((t) => t.videoId === clean.videoId);
    const next = exists
      ? current.filter((t) => t.videoId !== clean.videoId)
      : [clean, ...current].slice(0, MAX_SAVED_TRACKS);
    this.write(next);
    return { liked: !exists, tracks: next };
  }
}
