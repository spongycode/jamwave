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

/** Reads ?join=CODE&server=... from the /app/ URL (set by the /join/:code landing page). */
export function parseAppInvite(search: string): { roomCode: string; serverUrl: string | null } | null {
  const q = new URLSearchParams(search);
  const code = sanitizeRoomCode(q.get('join'));
  if (!code) return null;
  const server = q.get('server');
  return { roomCode: code, serverUrl: server ? normalizeHttpBaseUrl(server) : null };
}
