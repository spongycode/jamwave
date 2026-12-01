// Port of android data/LyricsRepository.kt (LRCLIB part). YouTube caption fallback is
// Android-only for now: the browser can't fetch caption tracks without the extractor.
import type { Track } from './protocol';

export interface LyricLine { timeMs: number; text: string }

export interface LyricsData {
  lines: LyricLine[];
  plainText: string | null;
  isSynced: boolean;
  hasDurationMismatch: boolean;
  mismatchSeconds: number;
  source: 'LRCLIB';
  matchedTitle: string;
}

export interface LrcCandidate {
  id?: number | null;
  trackName?: string | null;
  artistName?: string | null;
  duration?: number | null;
  syncedLyrics?: string | null;
  plainLyrics?: string | null;
}

const TIGHT_DURATION_TOLERANCE_SEC = 5;
const USABLE_SYNC_TOLERANCE_SEC = 25;
const NOISE = '(official|video|audio|lyric|lyrics|hd|4k|full|visualizer|mv|song)';
const GENERIC_CHANNELS = ['sony music', 't-series', 'zee music', 'tips official', 'yrf', 'speed records', 'white hill', 'saregama', 'youtube'];

export function cleanYouTubeTitle(raw: string): string {
  let title = raw.split('|')[0]
    .replace(new RegExp(`\\([^)]*${NOISE}[^)]*\\)`, 'gi'), ' ')
    .replace(new RegExp(`\\[[^\\]]*${NOISE}[^\\]]*\\]`, 'gi'), ' ')
    .replace(/【[^】]*】/g, ' ')
    .replace(/\b(ft\.|feat\.)(?=\s|$)/gi, ' ')
    .replace(/\s+-\s*$/, ' ')
    .replace(/\s+/g, ' ')
    .trim();
  if (!title) title = raw.split('|')[0].trim();
  return title;
}

export function cleanArtistHint(raw: string): string {
  const cleaned = raw.replace(/\s*-\s*Topic$/i, '').replace(/\bVEVO\b/gi, '').trim();
  const lower = cleaned.toLowerCase();
  return GENERIC_CHANNELS.some((c) => lower.includes(c)) ? '' : cleaned;
}

export function buildSearchQuery(rawTitle: string, rawArtist: string): string {
  const title = cleanYouTubeTitle(rawTitle);
  const artist = cleanArtistHint(rawArtist);
  const words = title.split(/\s+/).filter(Boolean);
  if (words.length <= 2 && artist && !title.toLowerCase().includes(artist.toLowerCase())) return `${title} ${artist}`;
  return title;
}

export function buildFallbackQuery(rawTitle: string, rawArtist: string): string {
  const bare = rawTitle.split('|')[0].replace(/\([^)]*\)/g, ' ').replace(/\[[^\]]*\]/g, ' ').replace(/\s+/g, ' ').trim();
  return [bare, cleanArtistHint(rawArtist)].filter(Boolean).join(' ').trim();
}

type Script = 'LATIN' | 'DEVANAGARI' | 'OTHER';
const SCRIPT_BONUS: Record<Script, number> = { LATIN: -2, DEVANAGARI: -1, OTHER: 0 };

export function detectDominantScript(text: string): Script {
  let latin = 0, deva = 0, other = 0;
  for (const ch of text) {
    if (!/\p{L}/u.test(ch)) continue;
    if (/\p{Script=Latin}/u.test(ch)) latin++;
    else if (/\p{Script=Devanagari}/u.test(ch)) deva++;
    else other++;
  }
  if (latin + deva + other === 0) return 'OTHER';
  if (latin >= deva && latin >= other) return 'LATIN';
  if (deva >= other) return 'DEVANAGARI';
  return 'OTHER';
}

function artistMatchBonus(candidateArtist: string, hint: string): number {
  if (!hint || !candidateArtist) return 0;
  const cand = candidateArtist.toLowerCase();
  if (cand.includes(hint.toLowerCase())) return -3;
  const parts = hint.split(/[,;/&]|\b(?:x|vs|feat\.?|ft\.?)\b/i).map((p) => p.trim()).filter((p) => p.length >= 2);
  if (!parts.length) return 0;
  const matched = parts.filter((p) => cand.includes(p.toLowerCase())).length;
  return matched === 0 ? 0 : -3 * (matched / parts.length);
}

export function parseLrc(raw: string): LyricLine[] {
  const offsetTag = /^\[offset:([+-]?\d+)\]$/i;
  const timeTag = /\[(\d{1,2}):(\d{2})(?:[.:](\d{1,3}))?\]/g;
  let offset = 0;
  const entries: LyricLine[] = [];
  for (const rawLine of raw.split(/\r?\n/)) {
    const line = rawLine.trim();
    if (!line) continue;
    const off = line.match(offsetTag);
    if (off) { offset = Number(off[1]) || 0; continue; }
    const matches = [...line.matchAll(timeTag)];
    if (!matches.length) continue;
    const text = line.replace(timeTag, '').trim();
    for (const m of matches) {
      const frac = m[3] ?? '';
      const fracMs = frac.length === 0 ? 0 : frac.length === 1 ? Number(frac) * 100 : frac.length === 2 ? Number(frac) * 10 : Number(frac.slice(0, 3));
      entries.push({ timeMs: Number(m[1]) * 60000 + Number(m[2]) * 1000 + fracMs, text });
    }
  }
  return entries
    .map((e) => ({ ...e, timeMs: Math.max(0, e.timeMs - offset) }))
    .sort((a, b) => a.timeMs - b.timeMs)
    .reduce<LyricLine[]>((acc, item) => {
      // Collapse runs of blank lines during instrumental gaps.
      if (!item.text.trim() && (!acc.length || !acc[acc.length - 1].text.trim())) return acc;
      acc.push(item);
      return acc;
    }, []);
}

const label = (c: LrcCandidate) => `${c.trackName ?? ''} — ${c.artistName ?? ''}`.replace(/^[\s—]+|[\s—]+$/g, '');

export function selectBestCandidate(candidates: LrcCandidate[], trackDurationMs: number, artistHint: string): LyricsData | null {
  if (!candidates.length) return null;
  const targetSec = Math.max(0, trackDurationMs / 1000);
  const score = (c: LrcCandidate, synced: boolean, text: string) => {
    const d = c.duration ?? 0;
    const durDiff = targetSec > 0 && d > 0 ? Math.abs(d - targetSec) : 12;
    return durDiff + artistMatchBonus(c.artistName ?? '', artistHint) + (synced ? -50 : 0) + SCRIPT_BONUS[detectDominantScript(text)];
  };

  const synced = candidates
    .map((c) => ({ c, lines: c.syncedLyrics ? parseLrc(c.syncedLyrics) : [] }))
    .filter((x) => x.lines.length > 0)
    .map((x) => ({ ...x, text: x.lines.map((l) => l.text).join('\n') }));

  if (synced.length) {
    const best = synced.reduce((a, b) => (score(b.c, true, b.text) < score(a.c, true, a.text) ? b : a));
    const d = best.c.duration ?? 0;
    const diffSec = targetSec > 0 && d > 0 ? Math.abs(d - targetSec) : 0;
    const plain = best.c.plainLyrics?.trim() || best.lines.map((l) => l.text).filter((t) => t.trim()).join('\n');
    if (diffSec <= USABLE_SYNC_TOLERANCE_SEC) {
      return { lines: best.lines, plainText: plain, isSynced: true, hasDurationMismatch: diffSec > TIGHT_DURATION_TOLERANCE_SEC, mismatchSeconds: Math.round(diffSec), source: 'LRCLIB', matchedTitle: label(best.c) };
    }
    // Huge duration gap (mashup / slowed / remix): show plain lyrics instead of mistimed ones.
    return { lines: best.lines, plainText: plain, isSynced: false, hasDurationMismatch: true, mismatchSeconds: Math.round(diffSec), source: 'LRCLIB', matchedTitle: label(best.c) };
  }

  const plainOnly = candidates.filter((c) => c.plainLyrics?.trim());
  if (!plainOnly.length) return null;
  const best = plainOnly.reduce((a, b) => (score(b, false, b.plainLyrics ?? '') < score(a, false, a.plainLyrics ?? '') ? b : a));
  return { lines: [], plainText: best.plainLyrics?.trim() ?? null, isSynced: false, hasDurationMismatch: false, mismatchSeconds: 0, source: 'LRCLIB', matchedTitle: label(best) };
}

export function findActiveLineIndex(lines: LyricLine[], positionMs: number): number {
  if (!lines.length || positionMs < lines[0].timeMs) return -1;
  let lo = 0, hi = lines.length - 1, ans = -1;
  while (lo <= hi) {
    const mid = (lo + hi) >>> 1;
    if (lines[mid].timeMs <= positionMs) { ans = mid; lo = mid + 1; } else hi = mid - 1;
  }
  return ans;
}

const cache = new Map<string, LyricsData | null>();

/** Candidates from LRCLIB; null when the request failed (network error or non-2xx). */
async function searchLrcLib(query: string, signal?: AbortSignal): Promise<LrcCandidate[] | null> {
  try {
    const res = await fetch(`https://lrclib.net/api/search?q=${encodeURIComponent(query)}`, { signal });
    if (!res.ok) return null;
    const body = await res.json();
    return Array.isArray(body) ? body : [];
  } catch {
    return null;
  }
}

export async function fetchLyrics(track: Pick<Track, 'videoId' | 'title' | 'artist' | 'durationMs'>, signal?: AbortSignal): Promise<LyricsData | null> {
  if (cache.has(track.videoId)) return cache.get(track.videoId) ?? null;
  let failed = false;
  const search = async (q: string) => {
    const found = await searchLrcLib(q, signal);
    if (found === null) failed = true;
    return found ?? [];
  };
  const primary = buildSearchQuery(track.title, track.artist);
  let candidates = primary ? await search(primary) : [];
  if (!candidates.length) {
    const fallback = buildFallbackQuery(track.title, track.artist);
    if (fallback && fallback !== primary) candidates = await search(fallback);
  }
  const result = selectBestCandidate(candidates, track.durationMs, cleanArtistHint(track.artist));
  // "No lyrics" is only remembered after LRCLIB actually answered; a failed request retries next time.
  if (!signal?.aborted && (result || !failed)) cache.set(track.videoId, result);
  return result;
}
