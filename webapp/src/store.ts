// App-wide state and actions: the web counterpart of android playback/JamWaveCoordinator.kt.
import { computed, signal } from '@preact/signals';
import { fetchPlaylist, fetchSuggestions, getCachedSearch, searchPlaylists, searchTracks, type PlaylistSearchResult, type SearchFilter } from './lib/api';
import { LikedSongsStore, MAX_IMPORT_TRACKS, PlaylistStore, fitTracksToMessage, parsePlaylistLink, playlistSourceUrl, shuffled, type PlaylistData, type PlaylistLink, type SavedPlaylist } from './lib/playlists';
import { DEFAULT_SERVER_URL, generateRoomCode, parseConfigServer, safeThumbnailUrl, sanitizeRoomCode } from './lib/links';
import { fetchLyrics, type LyricLine, type LyricsData } from './lib/lyrics';
import { currentTrack, type ClientMessage, type RoomState, type RoomSummary, type Track, type TrackInput } from './lib/protocol';
import { RoomSocket, type ConnectionState } from './lib/socket';
import { YouTubeEngine } from './lib/youtube';

// ---------- persistence (per-browser conveniences only) ----------
const KEY = { name: 'jw.name', server: 'jw.server', client: 'jw.clientId', room: 'jw.room', remoteServer: 'jw.remoteServer', hostTokens: 'jw.hostTokens', myRooms: 'jw.myRooms' };
function load(k: string): string | null { try { return localStorage.getItem(k); } catch { return null; } }
function save(k: string, v: string | null): void {
  try { if (v === null) localStorage.removeItem(k); else localStorage.setItem(k, v); } catch { /* storage blocked */ }
}
function loadJson<T>(k: string, fallback: T): T {
  try { const raw = load(k); return raw ? (JSON.parse(raw) as T) : fallback; } catch { return fallback; }
}

// Per tab, not per browser: the server replaces any socket with the same clientId, so two tabs
// sharing one id would keep kicking each other. sessionStorage survives reloads of the same tab.
export const clientId = (() => {
  try {
    let id = sessionStorage.getItem(KEY.client);
    if (!id) { id = crypto.randomUUID(); sessionStorage.setItem(KEY.client, id); }
    return id;
  } catch {
    return crypto.randomUUID();
  }
})();

// ---------- state ----------
export const displayName = signal(load(KEY.name) ?? '');
/** The default server (typed on the join screen, saved as jw.server). */
/**
 * Choosing a sync server is a developer tool: only in dev mode or when the page itself is served
 * from localhost. Everywhere else the default server is used (a server saved earlier is ignored),
 * and other servers are reachable only through confirmed https invite links, for that room only.
 */
export const serverConfigurable = import.meta.env.DEV || ['localhost', '127.0.0.1'].includes(location.hostname);
/** The default server: the site's /config.json value (cached from the last visit), else the built-in one. */
function defaultServer(): string {
  return parseConfigServer(load(KEY.remoteServer)) ?? DEFAULT_SERVER_URL;
}
export const serverUrl = signal((serverConfigurable && load(KEY.server)) || defaultServer());

/**
 * Reads /config.json from this site so the sync server can move (e.g. a new VM address) without a
 * release. The last good value is cached; failures keep the current one. A new value applies to the
 * next room, never to the room you're in.
 */
export async function loadRemoteConfig(): Promise<void> {
  try {
    const res = await fetch('/config.json', { cache: 'no-store' });
    if (!res.ok) return;
    const server = parseConfigServer((await res.json())?.syncServerUrl);
    if (!server) return;
    save(KEY.remoteServer, server);
    const userChosen = serverConfigurable && load(KEY.server);
    if (!userChosen && !inRoom.value) serverUrl.value = server;
  } catch {
    /* offline or no config: keep the current server */
  }
}
/** The server of the room we're in; an invite's server is used for its room only. */
export const roomServer = signal('');
export const inRoom = signal(false);
export const roomCode = signal('');
export const connection = signal<ConnectionState>('DISCONNECTED');
export const connectionError = signal<string | null>(null);
export const room = signal<RoomState | null>(null);
export const clockSynced = signal(false);
export const bestRttMs = signal(0);
export const isJoining = signal(false);
export const joinError = signal<string | null>(null);
export const publicRooms = signal<RoomSummary[]>([]);
export const myRooms = signal<RoomSummary[]>([]);
export const roomsLoading = signal(false);
const hostTokens = signal<Record<string, string>>(loadJson<Record<string, string>>(KEY.hostTokens, {}));
const myRoomCodes = signal<string[]>(loadJson<string[]>(KEY.myRooms, []));
export const isRoomHost = computed(() => !!(roomCode.value && hostTokens.value[roomCode.value]));
/** An invite from the URL; its serverUrl (https only) is used only when joining that room. */
export const pendingInvite = signal<{ roomCode: string; serverUrl: string | null } | null>(null);

export const positionMs = signal(0);
export const durationMs = signal(0);
export const bufferingAudio = signal(false);
export const lastDriftMs = signal<number | null>(null);
export const audioError = signal<string | null>(null);
export const needsAudioTap = signal(false);
export const seekingNotice = signal<string | null>(null);
export const reactions = signal<{ id: number; emoji: string; name: string; leftPct: number; swayPx: number; swayDur: string }[]>([]);
export const sleepMode = signal<'off' | 'track' | number>('off');

export const searchQuery = signal('');
export const searchFilter = signal<SearchFilter>('songs');
/** The search overlay's tab: songs/videos search, YouTube playlist search, or saved playlists. */
export type SearchTab = SearchFilter | 'playlists' | 'saved';
export const searchTab = signal<SearchTab>('songs');
/**
 * A playlist being previewed: from a pasted link, or opened from playlist search results
 * (fromResults: the card offers "Back to results").
 */
export const playlistPreview = signal<{ link: PlaylistLink; data: PlaylistData | null; error: string | null; fromResults?: boolean } | null>(null);
export const playlistResults = signal<PlaylistSearchResult[]>([]);
export const isSearching = signal(false);
export const searchError = signal<string | null>(null);
export const searchResults = signal<TrackInput[]>([]);

export const lyricsItemId = signal<string | null>(null);
export const lyrics = signal<LyricsData | null>(null);
export const isLoadingLyrics = signal(false);
export const lyricsOffsetMs = signal(0);

export const isLoadingSuggestions = signal(false);
export const dismissedIds = signal<Set<string>>(new Set());

export interface Toast { id: number; message: string; action?: { label: string; run: () => void }; durationMs: number }
export const toast = signal<Toast | null>(null);

export const track = computed(() => currentTrack(room.value));
export const autoplay = computed(() => room.value?.autoplay ?? true);
export const suggestions = computed(() => {
  const r = room.value;
  if (!r) return [];
  const queued = new Set(r.queue.map((t) => t.videoId));
  return r.suggestions.filter((t) => !queued.has(t.videoId) && !dismissedIds.value.has(t.videoId));
});

// ---------- toasts ----------
let toastSeq = 0;
let toastTimer: ReturnType<typeof setTimeout> | undefined;
export function showToast(message: string, action?: Toast['action'], durationMs = 2400): void {
  clearTimeout(toastTimer);
  const t = { id: ++toastSeq, message, action, durationMs };
  toast.value = t;
  toastTimer = setTimeout(() => { if (toast.value?.id === t.id) toast.value = null; }, durationMs);
}
export function dismissToast(): void { clearTimeout(toastTimer); toast.value = null; }

// ---------- realtime wiring ----------
let lastNotifiedVersion = -1;
let seekingTimer: ReturnType<typeof setTimeout> | undefined;
let lastOptimisticSeekAt = 0;
let reactionSeq = 0;
let sleepTimerId: ReturnType<typeof setTimeout> | undefined;
let sleepAfterTrackItemId: string | null = null;
const recentIds: string[] = [];

function pushReaction(emoji: string, name: string): void {
  const id = ++reactionSeq;
  const leftPct = 14 + Math.round(Math.random() * 72);
  const swayPx = (Math.random() < 0.5 ? 1 : -1) * (4 + Math.round(Math.random() * 6));
  const swayDur = `${(1.4 + Math.random() * 1.0).toFixed(2)}s`;
  reactions.value = [...reactions.value.slice(-14), { id, emoji, name, leftPct, swayPx, swayDur }];
  setTimeout(() => {
    reactions.value = reactions.value.filter((r) => r.id !== id);
  }, 2200);
}

export const socket = new RoomSocket({
  onConnection(state, error) {
    connection.value = state;
    connectionError.value = state === 'CONNECTED' ? null : error;
  },
  onRoomState(state) {
    if (state.hostToken) {
      const next = { ...hostTokens.value, [state.roomCode]: state.hostToken };
      const keys = Object.keys(next);
      if (keys.length > 20) delete next[keys[0]];
      hostTokens.value = next;
      save(KEY.hostTokens, JSON.stringify(next));
    }
    const hadPrior = lastNotifiedVersion !== -1;
    if (state.stateVersion > lastNotifiedVersion) {
      lastNotifiedVersion = state.stateVersion;
      const { lastActionClientId: actor, lastActionBy: by, lastActionLabel: label } = state;
      if (hadPrior && actor && actor !== clientId && by && label) showToast(`${by} ${label}`);
    }
    for (const t of state.queue) recordRecent(t.videoId);
    if (sleepMode.value === 'track' && sleepAfterTrackItemId) {
      const activeId = currentTrack(state)?.queueItemId ?? null;
      if (activeId !== sleepAfterTrackItemId) {
        leaveRoom();
        showToast('Sleep timer ended');
        return;
      }
    }
    room.value = state;
    engine.setRoom(state);
    maybeRefreshSuggestions(state);
    ensureLyricsIfWanted();
    updateMediaSession();
  },
  onReaction(reaction) {
    pushReaction(reaction.emoji, reaction.name);
  },
  onSeeking(status) {
    clearTimeout(seekingTimer);
    if (!status.isSeeking) { seekingNotice.value = null; return; }
    seekingNotice.value = `${status.name} is scrubbing...`;
    seekingTimer = setTimeout(() => { seekingNotice.value = null; }, 3000);
  },
  onClock() {
    clockSynced.value = socket.clock.synced;
    bestRttMs.value = Math.round(socket.clock.bestRttMs);
  },
  onRejected(message) {
    resetRoom();
    joinError.value = message;
  },
});

export const engine = new YouTubeEngine(() => socket.clock.serverNow(), {
  ready: (queueItemId) => socket.send({ type: 'CMD_CLIENT_READY', queueItemId }),
  ended: (queueItemId) => {
    const r = room.value;
    if (r) socket.send({ type: 'CMD_TRACK_ENDED', baseStateVersion: r.stateVersion, queueItemId });
  },
  telemetry: ({ positionMs: pos, durationMs: dur, buffering, driftMs }) => {
    if (performance.now() - lastOptimisticSeekAt > 500) positionMs.value = pos;
    durationMs.value = dur;
    bufferingAudio.value = buffering;
    lastDriftMs.value = driftMs;
  },
  error: (msg) => { audioError.value = msg; },
  needsGesture: (blocked) => { needsAudioTap.value = blocked; },
});

function recordRecent(videoId: string): void {
  const i = recentIds.indexOf(videoId);
  if (i !== -1) recentIds.splice(i, 1);
  recentIds.push(videoId);
  if (recentIds.length > 40) recentIds.shift();
}

// ---------- name / room lifecycle ----------
export function saveDisplayName(name: string): void {
  const clean = name.trim().slice(0, 32);
  if (!clean) return;
  displayName.value = clean;
  save(KEY.name, clean);
}

export function renameInRoom(name: string): void {
  const clean = name.trim().slice(0, 32);
  if (!clean) return;
  saveDisplayName(clean);
  socket.updateName(clean);
  if (inRoom.value) socket.send({ type: 'CMD_RENAME', name: clean });
}

export function setServerUrl(url: string): void {
  if (serverConfigurable) serverUrl.value = url;
}

/** persistServer: remember `server` as the default (not for invite or rejoin servers). */
function enterRoom(code: string, server: string, create: boolean, persistServer = true): void {
  const cleanServer = server.trim() || defaultServer();
  if (persistServer && serverConfigurable) {
    save(KEY.server, cleanServer);
    serverUrl.value = cleanServer;
  }
  stampRoom(code, cleanServer);
  const nextCodes = [code, ...myRoomCodes.value.filter((c) => c !== code)].slice(0, 10);
  myRoomCodes.value = nextCodes;
  save(KEY.myRooms, JSON.stringify(nextCodes));
  roomServer.value = cleanServer;
  lastNotifiedVersion = -1;
  recentIds.length = 0;
  lastSeedAttempt = null;
  dismissedIds.value = new Set();
  room.value = null;
  roomCode.value = code;
  inRoom.value = true;
  joinError.value = null;
  pendingInvite.value = null;
  audioError.value = null;
  lyricsItemId.value = null;
  lyrics.value = null;
  lyricsOffsetMs.value = 0;
  socket.connect(cleanServer, code, clientId, displayName.value.trim() || 'Listener', create);
}

export function createRoom(): void {
  enterRoom(generateRoomCode(), serverUrl.value, true);
}

/** Joins without the Android app's GET /rooms pre-check (the server has no CORS); a missing room closes with 4404. */
export function joinRoom(rawCode: string): void {
  const code = sanitizeRoomCode(rawCode);
  if (!code) { joinError.value = 'Enter a valid room code'; pendingInvite.value = null; return; }
  const invite = pendingInvite.value;
  // The join screen shows an invite's server next to its code, so this tap is the confirm.
  if (invite?.serverUrl && invite.roomCode === code) enterRoom(code, invite.serverUrl, false, false);
  else enterRoom(code, serverUrl.value, false);
}

function resetRoom(): void {
  socket.disconnect();
  inRoom.value = false;
  room.value = null;
  roomCode.value = '';
  roomServer.value = '';
  engine.setRoom(null);
  save(KEY.room, null);
  searchQuery.value = '';
  searchResults.value = [];
  playlistPreview.value = null;
  playlistResults.value = [];
  lyrics.value = null;
  lyricsItemId.value = null;
  needsAudioTap.value = false;
  reactions.value = [];
  clearTimeout(sleepTimerId);
  sleepAfterTrackItemId = null;
  sleepMode.value = 'off';
  clearMediaSession();
}

export function leaveRoom(): void {
  resetRoom();
}

// The server drops a room 120 s after its last listener leaves (EMPTY_ROOM_TTL_SECONDS), so a
// saved room older than that has probably gone. The stamp is refreshed while in the room and when
// the page is hidden or closed, so it measures time since this browser was last there.
const REJOIN_WINDOW_MS = 120_000;
interface SavedRoom { code: string; server: string; at: number }

function stampRoom(code: string, server: string): void {
  save(KEY.room, JSON.stringify({ code, server, at: Date.now() } satisfies SavedRoom));
}
function refreshRoomStamp(): void {
  if (inRoom.value && roomCode.value) stampRoom(roomCode.value, roomServer.value || serverUrl.value);
}
if (typeof window !== 'undefined') {
  setInterval(refreshRoomStamp, 15_000);
  window.addEventListener('pagehide', refreshRoomStamp);
  document.addEventListener('visibilitychange', () => { if (document.hidden) refreshRoomStamp(); });
}

/** Room to rejoin after a reload (needs a tap first because of autoplay rules); null once stale. */
export function savedRoom(): (SavedRoom & { expiresAt: number }) | null {
  const raw = load(KEY.room);
  if (!raw) return null;
  try {
    const r = JSON.parse(raw) as Partial<SavedRoom>;
    const expiresAt = (r.at ?? 0) + REJOIN_WINDOW_MS;
    if (!r.code || !r.server || Date.now() >= expiresAt) { save(KEY.room, null); return null; }
    return { code: r.code, server: r.server, at: r.at!, expiresAt };
  } catch { return null; }
}

export function rejoinSaved(): boolean {
  const s = savedRoom();
  if (!s) return false;
  enterRoom(s.code, s.server, false, false);
  return true;
}

/** Holds an invite until the user joins; never changes the default server. */
export function applyInvite(invite: { roomCode: string; serverUrl: string | null }): void {
  pendingInvite.value = invite;
}

// ---------- commands ----------
const version = () => room.value?.stateVersion ?? 0;

export function addTrack(t: TrackInput, playNow: boolean): void {
  if (playNow && t.addedBy !== 'Autoplay') lastSeedAttempt = null;
  if (dismissedIds.value.has(t.videoId)) {
    const next = new Set(dismissedIds.value); next.delete(t.videoId); dismissedIds.value = next;
  }
  const { videoId, title, artist, durationMs: d, thumbnailUrl } = t;
  socket.send({ type: 'CMD_ADD_TRACK', baseStateVersion: version(), playNow, track: { videoId, title, artist, durationMs: d, thumbnailUrl } });
}

export function promoteSuggestion(t: TrackInput, playNow: boolean): void {
  addTrack({ ...t, addedBy: displayName.value || t.addedBy }, playNow);
}

export function dismissSuggestion(t: Track): void {
  const r = room.value;
  if (!r) return;
  recordRecent(t.videoId);
  dismissedIds.value = new Set([...dismissedIds.value, t.videoId]);
  room.value = { ...r, suggestions: r.suggestions.filter((s) => s.videoId !== t.videoId) };
  socket.send({ type: 'CMD_DISMISS_SUGGESTION', videoId: t.videoId });
}

export function setAutoplay(enabled: boolean): void {
  socket.send({ type: 'CMD_SET_AUTOPLAY', enabled });
}

export function sendReaction(emoji: string): void {
  pushReaction(emoji, displayName.value.trim() || 'You');
  socket.send({ type: 'CMD_REACT', emoji });
}

export function playNextTrack(t: TrackInput): void {
  const r = room.value;
  const insertIndex = r && r.trackIndex >= 0 ? r.trackIndex + 1 : undefined;
  socket.send({
    type: 'CMD_ADD_TRACK',
    baseStateVersion: version(),
    playNow: false,
    insertIndex,
    track: { ...t, addedBy: displayName.value.trim() || t.addedBy || 'Listener' },
  });
  showToast(`Playing next: ${t.title}`);
}

export function setSleepTimer(option: 'off' | 'track' | 15 | 30 | 60): void {
  clearTimeout(sleepTimerId);
  sleepAfterTrackItemId = null;
  if (option === 'off') {
    sleepMode.value = 'off';
    showToast('Sleep timer off');
    return;
  }
  if (option === 'track') {
    const activeId = currentTrack(room.value)?.queueItemId ?? null;
    if (!activeId) {
      sleepMode.value = 'off';
      showToast('No track playing right now');
      return;
    }
    sleepAfterTrackItemId = activeId;
    sleepMode.value = 'track';
    showToast('Sleep timer: after current track');
    return;
  }
  const ms = option * 60_000;
  sleepMode.value = Date.now() + ms;
  sleepTimerId = setTimeout(() => {
    leaveRoom();
    showToast('Sleep timer ended');
  }, ms);
  showToast(`Sleep timer: ${option} min`);
}

export function toggleRoomPublic(): void {
  const r = room.value;
  if (!r) return;
  const token = hostTokens.value[r.roomCode];
  if (!token) return;
  const next = !r.isPublic;
  socket.send({ type: 'CMD_SET_PUBLIC', isPublic: next, hostToken: token });
  showToast(next ? 'Room is now public' : 'Room is now private');
}

export async function refreshLobbyRooms(): Promise<void> {
  const base = (serverUrl.value || DEFAULT_SERVER_URL).trim().replace(/\/+$/, '');
  roomsLoading.value = true;
  try {
    const savedCodes = myRoomCodes.value;
    const [pubRes, myRes] = await Promise.all([
      fetch(`${base}/public-rooms`),
      savedCodes.length
        ? fetch(`${base}/my-rooms`, {
            method: 'POST',
            headers: { 'Content-Type': 'application/json' },
            body: JSON.stringify({ codes: savedCodes }),
          })
        : Promise.resolve(null),
    ]);
    if (pubRes.ok) {
      const data = (await pubRes.json()) as { rooms?: RoomSummary[] };
      publicRooms.value = Array.isArray(data.rooms) ? data.rooms : [];
    }
    if (myRes && myRes.ok) {
      const data = (await myRes.json()) as { rooms?: RoomSummary[] };
      myRooms.value = Array.isArray(data.rooms) ? data.rooms : [];
    } else if (!savedCodes.length) {
      myRooms.value = [];
    }
  } catch {
    /* ignore offline/network errors */
  } finally {
    roomsLoading.value = false;
  }
}

export function selectTrack(queueItemId: string): void {
  socket.send({ type: 'CMD_SELECT_TRACK', baseStateVersion: version(), queueItemId });
}

export function removeTrack(queueItemId: string): void {
  const r = room.value;
  if (!r) return;
  const index = r.queue.findIndex((t) => t.queueItemId === queueItemId);
  if (index === -1) return;
  const removed = r.queue[index];
  const wasActive = index === r.trackIndex;
  const queue = r.queue.filter((_, i) => i !== index);
  const trackIndex = !queue.length ? -1 : index < r.trackIndex ? r.trackIndex - 1 : index === r.trackIndex ? Math.min(index, queue.length - 1) : r.trackIndex;
  room.value = { ...r, queue, trackIndex };
  socket.send({ type: 'CMD_REMOVE_TRACK', baseStateVersion: r.stateVersion, queueItemId });
  showToast(`Removed ${removed.title}`, {
    label: 'UNDO',
    run: () => {
      const { videoId, title, artist, durationMs: d, thumbnailUrl } = removed;
      socket.send({ type: 'CMD_ADD_TRACK', baseStateVersion: version(), playNow: wasActive, track: { videoId, title, artist, durationMs: d, thumbnailUrl }, insertIndex: index });
    },
  }, 4000);
}

export function moveTrack(queueItemId: string, toIndex: number): void {
  const r = room.value;
  if (!r) return;
  const from = r.queue.findIndex((t) => t.queueItemId === queueItemId);
  const to = Math.max(0, Math.min(toIndex, r.queue.length - 1));
  if (from === -1 || from === to) return;
  const activeId = currentTrack(r)?.queueItemId;
  const queue = [...r.queue];
  const [item] = queue.splice(from, 1);
  queue.splice(to, 0, item);
  // Optimistic order so a drop never snaps back before the server echo.
  room.value = { ...r, queue, trackIndex: activeId ? queue.findIndex((t) => t.queueItemId === activeId) : r.trackIndex };
  socket.send({ type: 'CMD_MOVE_TRACK', baseStateVersion: r.stateVersion, queueItemId, toIndex: to });
}

export function togglePlayPause(): void {
  const r = room.value;
  if (!r) return;
  if (r.status === 'PLAYING') socket.send({ type: 'CMD_PAUSE', baseStateVersion: r.stateVersion, positionMs: Math.max(0, Math.round(positionMs.value)) });
  else socket.send({ type: 'CMD_PLAY', baseStateVersion: r.stateVersion });
}

export function nextTrack(): void { if (room.value) socket.send({ type: 'CMD_NEXT', baseStateVersion: version() }); }
export function prevTrack(): void { if (room.value) socket.send({ type: 'CMD_PREV', baseStateVersion: version() }); }

export function notifySeeking(isSeeking: boolean): void { socket.send({ type: 'CMD_SEEKING', isSeeking }); }

export function commitSeek(ms: number): void {
  if (!room.value) return;
  const clamped = Math.max(0, Math.round(ms));
  lastOptimisticSeekAt = performance.now();
  positionMs.value = clamped;
  socket.send({ type: 'CMD_SEEK', baseStateVersion: version(), positionMs: clamped });
  socket.send({ type: 'CMD_SEEKING', isSeeking: false });
}

export function seekByDelta(deltaMs: number): void {
  const dur = durationMs.value || track.value?.durationMs || 0;
  const raw = positionMs.value + deltaMs;
  commitSeek(dur > 0 ? Math.min(Math.max(raw, 0), dur) : Math.max(raw, 0));
}

export function unlockAudio(): void {
  engine.unlock();
}

// ---------- search ----------
let searchTimer: ReturnType<typeof setTimeout> | undefined;
let searchAbort: AbortController | null = null;
let lastSearched: { q: string; filter: SearchFilter } | null = null;

// Aborted searches are also detached, so their finally blocks can't flip isSearching for a newer one.
function abortSongSearch(): void { searchAbort?.abort(); searchAbort = null; }
function abortPlaylistSearch(): void { playlistSearchAbort?.abort(); playlistSearchAbort = null; }

export function setSearchFilter(f: SearchFilter): void {
  if (searchFilter.value === f) return;
  searchFilter.value = f;
  searchError.value = null;
  if (searchQuery.value.trim().length >= 2) searchSongs(searchQuery.value, true);
}

export function setSearchTab(tab: SearchTab): void {
  searchTab.value = tab;
  searchError.value = null;
  // Nothing in flight may land on the new tab; searchSongs below restarts what this tab needs.
  clearTimeout(searchTimer);
  abortSongSearch();
  abortPlaylistSearch();
  isSearching.value = false;
  if (playlistPreview.value) { playlistAbort?.abort(); playlistPreview.value = null; }
  if (tab === 'songs' || tab === 'videos') {
    searchFilter.value = tab;
    lastSearched = null;
  }
  if (tab !== 'saved' && searchQuery.value.trim().length >= 2) searchSongs(searchQuery.value, true);
}

let playlistSearchAbort: AbortController | null = null;
let lastPlaylistQuery = '';

function runPlaylistSearch(q: string, immediate: boolean): void {
  if (q.length < 2) {
    abortPlaylistSearch();
    lastPlaylistQuery = '';
    playlistResults.value = [];
    isSearching.value = false;
    return;
  }
  if (!immediate && q.toLowerCase() === lastPlaylistQuery && playlistResults.value.length) return;
  const run = async () => {
    abortSongSearch();
    abortPlaylistSearch();
    const ctrl = new AbortController();
    playlistSearchAbort = ctrl;
    isSearching.value = true;
    try {
      const list = await searchPlaylists(q, ctrl.signal);
      if (ctrl.signal.aborted) return;
      lastPlaylistQuery = q.toLowerCase();
      playlistResults.value = list;
    } catch (err) {
      if (ctrl.signal.aborted) return;
      searchError.value = err instanceof Error ? err.message : 'YouTube playlist search failed';
    } finally {
      if (playlistSearchAbort === ctrl) isSearching.value = false;
    }
  };
  if (immediate) void run(); else searchTimer = setTimeout(run, 450);
}

/** Opens a playlist search result in the same preview card as a pasted link. */
export function openPlaylistResult(r: PlaylistSearchResult): void {
  loadPlaylistPreview({ listId: r.id }, true);
}

export function closePlaylistPreview(): void {
  playlistAbort?.abort();
  playlistPreview.value = null;
}

export function searchSongs(query: string, immediate = false): void {
  const q = query.trim();
  const filter = searchFilter.value;
  searchQuery.value = query;
  searchError.value = null;
  clearTimeout(searchTimer);
  const link = parsePlaylistLink(q);
  if (link) {
    abortSongSearch();
    abortPlaylistSearch();
    isSearching.value = false;
    loadPlaylistPreview(link);
    return;
  }
  if (playlistPreview.value) { playlistAbort?.abort(); playlistPreview.value = null; }
  if (searchTab.value === 'saved') { abortSongSearch(); abortPlaylistSearch(); isSearching.value = false; return; }
  if (searchTab.value === 'playlists') { abortSongSearch(); runPlaylistSearch(q, immediate); return; }
  abortPlaylistSearch();
  if (q.length < 2) {
    abortSongSearch();
    lastSearched = null;
    searchResults.value = [];
    isSearching.value = false;
    return;
  }
  const hit = getCachedSearch(q, filter);
  if (hit) {
    abortSongSearch();
    lastSearched = { q, filter };
    searchResults.value = hit;
    isSearching.value = false;
    return;
  }
  if (!immediate && lastSearched && lastSearched.filter === filter && lastSearched.q.toLowerCase() === q.toLowerCase() && searchResults.value.length) return;
  const run = async () => {
    abortSongSearch();
    abortPlaylistSearch();
    const ctrl = new AbortController();
    searchAbort = ctrl;
    isSearching.value = true;
    try {
      const results = await searchTracks(q, filter, ctrl.signal);
      if (ctrl.signal.aborted) return;
      lastSearched = { q, filter };
      searchResults.value = results;
    } catch (err) {
      if (ctrl.signal.aborted) return;
      searchError.value = err instanceof Error ? err.message : 'YouTube search failed';
    } finally {
      if (searchAbort === ctrl) isSearching.value = false;
    }
  };
  if (immediate) void run(); else searchTimer = setTimeout(run, 450);
}

// ---------- playlists ----------
const localStorageOrNull = (() => { try { return localStorage; } catch { return null; } })();
const playlistStore = new PlaylistStore(localStorageOrNull);
const likedStore = new LikedSongsStore(localStorageOrNull);
export const savedPlaylists = signal<SavedPlaylist[]>(playlistStore.list());
export const likedSongs = signal<TrackInput[]>(likedStore.list());
let playlistAbort: AbortController | null = null;

function loadPlaylistPreview(link: PlaylistLink, fromResults = false): void {
  const cur = playlistPreview.value;
  if (cur && cur.link.listId === link.listId && cur.link.videoId === link.videoId && (cur.data || !cur.error)) return;
  playlistAbort?.abort();
  const ctrl = new AbortController();
  playlistAbort = ctrl;
  playlistPreview.value = { link, data: null, error: null, fromResults };
  fetchPlaylist(link.listId, link.videoId, ctrl.signal)
    .then((data) => { if (!ctrl.signal.aborted) playlistPreview.value = { link, data, error: null, fromResults }; })
    .catch((err) => {
      if (ctrl.signal.aborted) return;
      playlistPreview.value = { link, data: null, error: err instanceof Error ? err.message : "Couldn't load this playlist", fromResults };
    });
}

export type AddMode = 'all' | 'shuffle' | 'next';

/**
 * Sends a whole playlist as one CMD_ADD_TRACKS, so it lands as a single action for everyone.
 * Sends at most MAX_IMPORT_TRACKS, trimmed further to stay under the server's message size limit.
 * Returns how many tracks were sent: 0 when nothing was (not connected).
 */
export function addPlaylistToRoom(tracks: TrackInput[], label: string, mode: AddMode): number {
  if (!tracks.length) return 0;
  const ordered = (mode === 'shuffle' ? shuffled(tracks) : tracks).slice(0, MAX_IMPORT_TRACKS)
    .map(({ videoId, title, artist, durationMs: d, thumbnailUrl }) => ({ videoId, title, artist, durationMs: d, thumbnailUrl }));
  const build = (list: typeof ordered): ClientMessage => ({ type: 'CMD_ADD_TRACKS', position: mode === 'next' ? 'next' : 'end', label: label.slice(0, 80), tracks: list });
  const fitted = fitTracksToMessage(ordered, build);
  if (!fitted.length) return 0;
  return socket.send(build(fitted)) ? fitted.length : 0;
}

function refreshPlaylists(): void {
  savedPlaylists.value = playlistStore.list();
}

/** Saves a playlist (a pasted one updates in place if already saved). Returns false on failure. */
export function savePlaylist(name: string, tracks: TrackInput[], link: PlaylistLink | null = null): boolean {
  try {
    const p = playlistStore.save(name, tracks, link ? playlistSourceUrl(link) : null);
    refreshPlaylists();
    showToast(`Saved "${p.name}" (${p.tracks.length} tracks)`);
    return true;
  } catch (err) {
    showToast(err instanceof Error ? err.message : 'Could not save the playlist');
    return false;
  }
}

export function isPlaylistSaved(link: PlaylistLink): boolean {
  const url = playlistSourceUrl(link);
  return savedPlaylists.value.some((p) => p.sourceUrl === url);
}

export function renamePlaylist(id: string, name: string): void {
  try { playlistStore.rename(id, name); refreshPlaylists(); } catch (err) { showToast(err instanceof Error ? err.message : 'Could not rename'); }
}

export function deletePlaylist(id: string): void {
  try { playlistStore.remove(id); refreshPlaylists(); } catch (err) { showToast(err instanceof Error ? err.message : 'Could not delete'); }
}

export function isLiked(videoId: string | null | undefined): boolean {
  if (!videoId) return false;
  return likedSongs.value.some((t) => t.videoId === videoId);
}

export function toggleLike(track: TrackInput): void {
  try {
    const { liked, tracks } = likedStore.toggle(track);
    likedSongs.value = tracks;
    showToast(liked ? 'Saved to Liked Songs' : 'Removed from Liked Songs');
  } catch (err) {
    showToast(err instanceof Error ? err.message : 'Could not update Liked Songs');
  }
}

export function saveQueueAsPlaylist(name: string): boolean {
  const q = room.value?.queue ?? [];
  if (!q.length) return false;
  return savePlaylist(name, q);
}

// ---------- suggestions (server-held; this client tops them up like Android does) ----------
let lastSeedAttempt: string | null = null;
let suggestionsAbort: AbortController | null = null;

function maybeRefreshSuggestions(state: RoomState): void {
  const seed = currentTrack(state) ?? state.queue[state.queue.length - 1];
  if (!seed) { suggestionsAbort?.abort(); lastSeedAttempt = null; return; }
  const needInitial = state.suggestionsSeedVideoId == null && state.suggestions.length === 0;
  const needTopUp = state.suggestions.length < 4;
  if (!(needInitial || needTopUp) || lastSeedAttempt === seed.videoId) return;
  lastSeedAttempt = seed.videoId;
  suggestionsAbort?.abort();
  const ctrl = new AbortController();
  suggestionsAbort = ctrl;
  isLoadingSuggestions.value = true;
  const exclude = new Set([...state.queue.map((t) => t.videoId), ...recentIds, ...dismissedIds.value]);
  void (async () => {
    try {
      let fetched = await fetchSuggestions(seed.videoId, exclude, ctrl.signal);
      if (!fetched.length) {
        const strict = new Set([...state.queue.map((t) => t.videoId), ...dismissedIds.value]);
        fetched = await fetchSuggestions(seed.videoId, strict, ctrl.signal);
      }
      const now = room.value;
      if (ctrl.signal.aborted || !now || !fetched.length) return;
      const stillRelevant = currentTrack(now)?.videoId === seed.videoId || now.queue[now.queue.length - 1]?.videoId === seed.videoId;
      if (!stillRelevant) return;
      socket.send({
        type: 'CMD_SET_SUGGESTIONS',
        seedVideoId: seed.videoId,
        tracks: fetched.slice(0, 15),
        replace: now.suggestions.length === 0 || (now.suggestionsSeedVideoId == null && currentTrack(now)?.videoId === seed.videoId),
      });
    } catch { /* suggestions are best-effort */ } finally {
      if (suggestionsAbort === ctrl) isLoadingSuggestions.value = false;
    }
  })();
}

// ---------- lyrics ----------
export const lyricsWanted = signal(true);
let lyricsAbort: AbortController | null = null;

export function ensureLyricsIfWanted(): void {
  const t = track.value;
  if (!t) {
    lyricsAbort?.abort();
    lyricsItemId.value = null; lyrics.value = null; isLoadingLyrics.value = false; lyricsOffsetMs.value = 0;
    return;
  }
  if (!lyricsWanted.value) return;
  if (lyricsItemId.value === t.queueItemId && (isLoadingLyrics.value || lyrics.value)) return;
  lyricsAbort?.abort();
  const ctrl = new AbortController();
  lyricsAbort = ctrl;
  lyricsItemId.value = t.queueItemId;
  lyrics.value = null;
  isLoadingLyrics.value = true;
  lyricsOffsetMs.value = 0;
  void fetchLyrics(t, ctrl.signal).then((data) => {
    if (ctrl.signal.aborted || lyricsItemId.value !== t.queueItemId) return;
    lyrics.value = data;
    isLoadingLyrics.value = false;
  });
}

export function adjustLyricsOffset(delta: number): void {
  lyricsOffsetMs.value = Math.max(-90_000, Math.min(90_000, lyricsOffsetMs.value + delta));
}
export function resetLyricsOffset(): void { lyricsOffsetMs.value = 0; }
export function syncLyricsToLine(line: LyricLine): number {
  const next = Math.max(-90_000, Math.min(90_000, Math.round(positionMs.value - line.timeMs)));
  lyricsOffsetMs.value = next;
  return next;
}

// ---------- media session (lock screen / media keys) ----------
function updateMediaSession(): void {
  if (!('mediaSession' in navigator)) return;
  const t = track.value;
  if (!t) { clearMediaSession(); return; }
  navigator.mediaSession.metadata = new MediaMetadata({
    title: t.title,
    artist: t.artist,
    album: `JamWave · ${roomCode.value}`,
    artwork: (() => { const src = safeThumbnailUrl(t.thumbnailUrl, t.videoId); return src ? [{ src, sizes: '512x512' }] : []; })(),
  });
  navigator.mediaSession.playbackState = room.value?.status === 'PLAYING' ? 'playing' : 'paused';
  const set = (a: MediaSessionAction, fn: (() => void) | null) => { try { navigator.mediaSession.setActionHandler(a, fn); } catch { /* unsupported */ } };
  set('play', () => { if (room.value && room.value.status !== 'PLAYING') togglePlayPause(); });
  set('pause', () => { if (room.value?.status === 'PLAYING') togglePlayPause(); });
  set('nexttrack', nextTrack);
  set('previoustrack', prevTrack);
}

function clearMediaSession(): void {
  if (!('mediaSession' in navigator)) return;
  navigator.mediaSession.metadata = null;
  navigator.mediaSession.playbackState = 'none';
}
