// Room codes and invite links (mirrors android data/DeepLinkParser.kt + generateRoomCode()).

export const DEFAULT_SERVER_URL = 'https://140-238-245-51.sslip.io';
export const WEB_BASE_URL = 'https://jamwave.pages.dev';

const CODE_ALPHABET = 'ABCDEFGHJKLMNPQRSTUVWXYZ23456789';

export function generateRoomCode(random: () => number = Math.random): string {
  let code = '';
  for (let i = 0; i < 6; i++) code += CODE_ALPHABET[Math.floor(random() * CODE_ALPHABET.length)];
  return code;
}

export function sanitizeRoomCode(raw: string | null | undefined): string | null {
  const cleaned = (raw ?? '').trim().toUpperCase().replace(/[^A-Z0-9]/g, '');
  return cleaned.length >= 3 && cleaned.length <= 8 ? cleaned : null;
}

export function normalizeHttpBaseUrl(serverUrl: string, fallback = DEFAULT_SERVER_URL): string {
  const base = (serverUrl.trim() || fallback).replace(/\/+$/, '');
  if (/^wss:\/\//i.test(base)) return `https://${base.slice(6)}`;
  if (/^ws:\/\//i.test(base)) return `http://${base.slice(5)}`;
  if (/^https?:\/\//i.test(base)) return base;
  return `http://${base}`;
}

export function wsUrl(serverUrl: string, roomCode: string, clientId: string, name: string, create: boolean): string {
  const http = normalizeHttpBaseUrl(serverUrl);
  const ws = http.replace(/^http/i, 'ws');
  const q = new URLSearchParams({ clientId, name, create: String(create) });
  return `${ws}/ws/${encodeURIComponent(roomCode)}?${q}`;
}

/** Same format Android shares, so links open the app on Android and the web player elsewhere. */
export function buildShareInviteUrl(serverUrl: string, roomCode: string, webBase = WEB_BASE_URL): string {
  const code = sanitizeRoomCode(roomCode) ?? roomCode.trim().toUpperCase();
  const sync = normalizeHttpBaseUrl(serverUrl);
  const base = `${webBase.replace(/\/+$/, '')}/join/${code}`;
  return sync.toLowerCase() !== normalizeHttpBaseUrl(DEFAULT_SERVER_URL).toLowerCase() ? `${base}?server=${encodeURIComponent(sync)}` : base;
}

/**
 * Reads ?join=CODE&server=... from the /app/ URL (set by the /join/:code landing page).
 * An invite's server must be https (or wss); anything else is ignored and the current server kept.
 */
export function parseAppInvite(search: string): { roomCode: string; serverUrl: string | null } | null {
  const q = new URLSearchParams(search);
  const code = sanitizeRoomCode(q.get('join'));
  if (!code) return null;
  const server = q.get('server')?.trim();
  const http = server ? normalizeHttpBaseUrl(server) : null;
  let valid: string | null = null;
  if (http && /^https:\/\//i.test(http)) {
    try { valid = new URL(http).host ? http : null; } catch { valid = null; }
  }
  return { roomCode: code, serverUrl: valid };
}

/**
 * Validates the sync server named in the site's /config.json: https only, a bare origin (no user
 * info, port other than 443, path, query or fragment). Returns "https://host", or null if invalid.
 */
export function parseConfigServer(raw: unknown): string | null {
  if (typeof raw !== 'string') return null;
  let u: URL;
  try {
    u = new URL(raw.trim());
  } catch {
    return null;
  }
  if (u.protocol !== 'https:' || !u.hostname || u.username || u.password) return null;
  if (u.port && u.port !== '443') return null;
  if ((u.pathname && u.pathname !== '/') || u.search || u.hash) return null;
  return `https://${u.hostname}`;
}

/** Host shown to people for a server URL ("on <host>"). */
export function serverHost(serverUrl: string): string {
  try { return new URL(normalizeHttpBaseUrl(serverUrl)).host; } catch { return serverUrl.replace(/^\w+:\/\//, ''); }
}

export function sameServer(a: string, b: string): boolean {
  return normalizeHttpBaseUrl(a).toLowerCase() === normalizeHttpBaseUrl(b).toLowerCase();
}

const THUMB_HOST_RE = /^(i\.ytimg\.com|[a-z0-9-]+(\.[a-z0-9-]+)*\.(ggpht|googleusercontent)\.com)$/i;

/**
 * Artwork URL safe to load: https from YouTube's image hosts only (room state is shared by
 * everyone, so it can't point browsers at arbitrary hosts). Otherwise the video's own thumbnail,
 * or '' without a video id.
 */
export function safeThumbnailUrl(src: string | null | undefined, videoId?: string): string {
  if (src) {
    try {
      const u = new URL(src);
      if (u.protocol === 'https:' && !u.port && !u.username && !u.password && THUMB_HOST_RE.test(u.hostname)) return u.href;
    } catch { /* not a URL */ }
  }
  return videoId && /^[A-Za-z0-9_-]{6,20}$/.test(videoId) ? `https://i.ytimg.com/vi/${videoId}/mqdefault.jpg` : '';
}
