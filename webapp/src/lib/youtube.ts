// YouTube IFrame player driven by the room timeline (web counterpart of JamWavePlaybackService.kt).
// Flow per track: load muted -> first PLAYING = buffered -> park at 0 -> CMD_CLIENT_READY ->
// start at anchorServerTimeMs -> 250ms seek-only drift loop (the embed has no fine rate control).
import { currentTrack, type RoomState } from './protocol';
import { SeekDriftController, targetPositionMs } from './syncMath';
import { syncDebug, type SeekReason } from './debug';

/* Minimal typings for the parts of the IFrame API we use. */
interface YTPlayer {
  loadVideoById(opts: { videoId: string; startSeconds?: number }): void;
  playVideo(): void;
  pauseVideo(): void;
  stopVideo(): void;
  seekTo(seconds: number, allowSeekAhead: boolean): void;
  mute(): void;
  unMute(): void;
  isMuted(): boolean;
  getCurrentTime(): number;
  getDuration(): number;
  getPlayerState(): number;
  getPlaybackQuality?(): string;
  destroy(): void;
  // Undocumented but long-standing; used to switch captions off.
  unloadModule?(name: string): void;
  setOption?(module: string, option: string, value: unknown): void;
}
declare global {
  interface Window {
    YT?: { Player: new (el: HTMLElement, opts: unknown) => YTPlayer; PlayerState: Record<string, number> };
    onYouTubeIframeAPIReady?: () => void;
  }
}

const PS = { UNSTARTED: -1, ENDED: 0, PLAYING: 1, PAUSED: 2, BUFFERING: 3, CUED: 5 };
const STATE_NAME: Record<number, string> = { [-1]: 'unstarted', 0: 'ended', 1: 'playing', 2: 'paused', 3: 'buffering', 5: 'cued' };
const TICK_MS = 250;
// Stop this far before the real end: at ENDED the embed shows its own end screen of suggested
// videos, which the room would sit on until the next track loads.
const END_GUARD_MS = 600;

let apiPromise: Promise<void> | null = null;
function loadApi(): Promise<void> {
  if (window.YT?.Player) return Promise.resolve();
  if (!apiPromise) {
    apiPromise = new Promise((resolve, reject) => {
      const prev = window.onYouTubeIframeAPIReady;
      window.onYouTubeIframeAPIReady = () => { prev?.(); resolve(); };
      const s = document.createElement('script');
      s.src = 'https://www.youtube.com/iframe_api';
      s.async = true;
      s.onerror = () => { apiPromise = null; reject(new Error('Could not load the YouTube player')); };
      document.head.appendChild(s);
    });
  }
  return apiPromise;
}

const ERROR_TEXT: Record<number, string> = {
  2: 'This video id is invalid',
  5: 'The browser could not play this video',
  100: 'This video was removed or is private',
  101: "This video can't be played outside YouTube",
  150: "This video can't be played outside YouTube",
};

export interface EngineEvents {
  ready(queueItemId: string): void;
  ended(queueItemId: string): void;
  telemetry(t: { positionMs: number; durationMs: number; buffering: boolean; driftMs: number | null }): void;
  error(message: string | null): void;
  /** Playback was blocked by the browser's autoplay policy; needs a user tap. */
  needsGesture(blocked: boolean): void;
}

export class YouTubeEngine {
  private player: YTPlayer | null = null;
  private playerReady = false;
  private room: RoomState | null = null;
  private loadedItemId: string | null = null;
  private preparing = false;
  private prepared = false;
  private readySentFor: string | null = null;
  private scheduleKey: string | null = null;
  private startTimer: ReturnType<typeof setTimeout> | undefined;
  private tickTimer: ReturnType<typeof setInterval> | undefined;
  private gestureTimer: ReturnType<typeof setTimeout> | undefined;
  private drift = new SeekDriftController();
  private lastCt = 0;
  private lastCtAt = 0;
  private endedSentFor: string | null = null;
  private endedSentAt = 0;
  private lastResumeAt = 0;
  /** Start of the current uninterrupted-playback window, for the debug playback-rate readout. */
  private rateFrom: { wall: number; ct: number } | null = null;
  /** When the last seek/play call was made, until the player reports PLAYING (seek cost). */
  private seekPendingAt: number | null = null;
  /** Bumped by every mount() and destroy(), so a mount that outlived its component bails out. */
  private mountGen = 0;

  constructor(private readonly serverNow: () => number, private readonly events: EngineEvents) {}

  async mount(el: HTMLElement): Promise<void> {
    const gen = ++this.mountGen;
    await loadApi();
    if (gen !== this.mountGen || !el.isConnected) return;
    const YT = window.YT!;
    const host = document.createElement('div');
    el.replaceChildren(host);
    this.player = new YT.Player(host, {
      width: '100%',
      height: '100%',
      playerVars: { autoplay: 0, controls: 0, disablekb: 1, playsinline: 1, rel: 0, iv_load_policy: 3, fs: 0, cc_load_policy: 0, origin: location.origin },
      events: {
        onReady: () => {
          this.playerReady = true;
          if (this.room) this.setRoom(this.room);
        },
        onStateChange: (e: { data: number }) => this.onState(e.data),
        onError: (e: { data: number }) => {
          syncDebug.event('error', { code: e.data });
          this.events.error(ERROR_TEXT[e.data] ?? `YouTube player error ${e.data}`);
          // A broken track must not hold the readiness barrier for everyone else.
          const tr = currentTrack(this.room);
          if (tr && tr.queueItemId === this.loadedItemId && this.readySentFor !== tr.queueItemId) {
            this.readySentFor = tr.queueItemId;
            this.events.ready(tr.queueItemId);
          }
        },
      },
    });
    clearInterval(this.tickTimer);
    this.tickTimer = setInterval(() => this.tick(), TICK_MS);
  }

  /** Tears down the iframe but keeps the room, so a remounted player resumes in sync. */
  destroy(): void {
    this.mountGen++;
    clearInterval(this.tickTimer);
    clearTimeout(this.startTimer);
    clearTimeout(this.gestureTimer);
    this.player?.destroy();
    this.player = null;
    this.playerReady = false;
    this.loadedItemId = null;
    this.prepared = false;
    this.preparing = false;
    this.readySentFor = null;
    this.scheduleKey = null;
  }

  /** Call from a user gesture (tap) to satisfy autoplay policies. */
  unlock(): void {
    if (!this.player || !this.playerReady) return;
    this.player.unMute();
    this.events.needsGesture(false);
    this.scheduleKey = null;
    if (!this.prepared && this.preparing) {
      this.player.playVideo();
      return;
    }
    if (this.room) this.setRoom(this.room);
  }

  setRoom(room: RoomState | null): void {
    this.room = room;
    if (!this.player || !this.playerReady) return;
    const tr = currentTrack(room);
    if (!room || !tr) {
      if (this.loadedItemId) this.player.stopVideo();
      this.loadedItemId = null;
      this.prepared = false;
      clearTimeout(this.startTimer);
      return;
    }
    if (tr.queueItemId !== this.loadedItemId) this.prepare(tr.queueItemId, tr.videoId);
    if (room.status === 'BUFFERING' && this.prepared && this.readySentFor !== tr.queueItemId) this.sendReady(tr.queueItemId);
    const key = `${room.status}|${room.anchorPositionMs}|${room.anchorServerTimeMs}|${tr.queueItemId}`;
    if (this.prepared && key !== this.scheduleKey) {
      this.scheduleKey = key;
      this.applyTimeline();
    }
  }

  /** Live values for the ?debug=1 readout. */
  debugSnapshot(): { state: string; seekLeadMs: number; quality: string; backoffLevel: number; cooldownMs: number; softThresholdMs: number; settled: boolean } {
    const st = this.player && this.playerReady ? this.player.getPlayerState() : -2;
    return {
      state: this.preparing ? 'preparing' : STATE_NAME[st] ?? 'none',
      seekLeadMs: Math.round(this.drift.seekLeadMs),
      backoffLevel: this.drift.backoffLevel,
      cooldownMs: this.drift.cooldownMs(),
      softThresholdMs: this.drift.softThresholdMs(),
      settled: this.drift.settled(performance.now()),
      quality: (this.playerReady && this.player?.getPlaybackQuality?.()) || '?',
    };
  }

  /** How fast the raw player clock advances against wall time over >= 5 s with no seek or stall. */
  private measureRate(now: number): void {
    const ct = this.player!.getCurrentTime() * 1000;
    if (!this.rateFrom) { this.rateFrom = { wall: now, ct }; return; }
    const wall = now - this.rateFrom.wall;
    if (wall < 5000) return;
    const rate = (ct - this.rateFrom.ct) / wall;
    syncDebug.sampleRate(rate, Math.round(wall));
    this.drift.noteRate(rate);
    this.rateFrom = { wall: now, ct };
  }

  /** Current best estimate of the local playback position. */
  positionMs(): number {
    if (!this.player || !this.playerReady) return 0;
    const ct = this.player.getCurrentTime();
    const now = performance.now();
    // getCurrentTime() only refreshes on a coarse postMessage cadence; interpolate between updates.
    if (ct !== this.lastCt) { this.lastCt = ct; this.lastCtAt = now; }
    const playing = this.player.getPlayerState() === PS.PLAYING;
    return this.lastCt * 1000 + (playing ? now - this.lastCtAt : 0);
  }

  private prepare(queueItemId: string, videoId: string): void {
    const p = this.player!;
    syncDebug.event('load', { videoId });
    this.loadedItemId = queueItemId;
    this.prepared = false;
    this.preparing = true;
    this.readySentFor = null;
    this.scheduleKey = null;
    this.endedSentFor = null;
    clearTimeout(this.startTimer);
    this.events.error(null);
    // Muted pre-roll lets the embed buffer without needing a gesture; we unmute when parking.
    p.mute();
    p.loadVideoById({ videoId, startSeconds: 0 });
    clearTimeout(this.gestureTimer);
    this.gestureTimer = setTimeout(() => {
      if (this.preparing && this.room?.status === 'PLAYING') {
        const st = p.getPlayerState();
        if (st !== PS.PLAYING && st !== PS.BUFFERING) {
          syncDebug.event('needsGesture');
          this.events.needsGesture(true);
        }
      }
    }, 2500);
  }

  private sendReady(queueItemId: string): void {
    this.readySentFor = queueItemId;
    this.events.ready(queueItemId);
  }

  private onState(state: number): void {
    const p = this.player!;
    if (state !== PS.PLAYING) this.rateFrom = null;
    syncDebug.state(state, STATE_NAME[state] ?? String(state), this.room?.status === 'PLAYING' && this.prepared && !this.preparing, this.prepared ? this.positionMs() : 0);
    if (state === PS.PLAYING && this.preparing) {
      this.preparing = false;
      this.prepared = true;
      p.pauseVideo();
      p.seekTo(0, true);
      p.unMute();
      const tr = currentTrack(this.room);
      if (tr && tr.queueItemId === this.loadedItemId && this.room?.status === 'BUFFERING') this.sendReady(tr.queueItemId);
      this.scheduleKey = null;
      if (this.room) this.setRoom(this.room);
      return;
    }
    if (state === PS.PLAYING) {
      if (this.seekPendingAt !== null) {
        const cost = performance.now() - this.seekPendingAt;
        // Ignore a start that waited on autoplay or a long network stall; that isn't seek cost.
        if (cost < 5000) this.drift.noteSeekCost(cost);
        this.seekPendingAt = null;
      }
      this.hideCaptions();
      clearTimeout(this.gestureTimer);
      this.events.needsGesture(false);
    }
    if (state === PS.ENDED) this.finishTrack();
  }

  /** Reports the end of the current track once (from the end guard or a real ENDED). */
  private finishTrack(): void {
    const tr = currentTrack(this.room);
    if (!tr || tr.queueItemId !== this.loadedItemId) return;
    // Resend if the room still hasn't moved on (the server ignores a report with a stale version).
    if (this.endedSentFor !== tr.queueItemId || performance.now() - this.endedSentAt > 3000) {
      this.endedSentFor = tr.queueItemId;
      this.endedSentAt = performance.now();
      this.events.ended(tr.queueItemId);
    }
  }

  /** cc_load_policy=0 is only a hint: captions the viewer turned on in YouTube still load. */
  private hideCaptions(): void {
    try {
      this.player?.unloadModule?.('captions');
      this.player?.unloadModule?.('cc');
    } catch { /* not supported by this player build */ }
  }

  /** Latest position we let the embed reach, so it never hits ENDED and its end screen. */
  private endGuardMs(): number {
    const d = (this.player?.getDuration() || 0) * 1000;
    return d > END_GUARD_MS * 2 ? d - END_GUARD_MS : Infinity;
  }

  private seek(ms: number, reason: SeekReason, extra: Record<string, unknown> = {}): void {
    syncDebug.seek(reason, { to: Math.round(ms), lead: Math.round(this.drift.seekLeadMs), backoff: this.drift.backoffLevel, ...extra });
    this.rateFrom = null;
    // A park seek happens while paused; the wait until the room starts isn't seek cost.
    this.seekPendingAt = reason === 'park' ? null : performance.now();
    this.player!.seekTo(Math.max(0, ms) / 1000, true);
    this.lastCt = ms / 1000;
    this.lastCtAt = performance.now();
    this.drift.noteSeek(performance.now());
  }

  private applyTimeline(): void {
    const room = this.room!;
    const p = this.player!;
    clearTimeout(this.startTimer);
    // Someone seeked back after we reported the end: this track is live again.
    if (targetPositionMs(room, this.serverNow()) < this.endGuardMs()) this.endedSentFor = null;
    if (room.status === 'PLAYING') {
      const start = () => {
        this.seek(targetPositionMs(room, this.serverNow()) + this.drift.seekLeadMs, 'start');
        p.playVideo();
        // If the browser blocks unmuted playback, the player never reaches PLAYING.
        clearTimeout(this.gestureTimer);
        this.gestureTimer = setTimeout(() => {
          if (this.room?.status === 'PLAYING' && p.getPlayerState() !== PS.PLAYING && p.getPlayerState() !== PS.BUFFERING) {
            syncDebug.event('needsGesture');
            this.events.needsGesture(true);
          }
        }, 2500);
      };
      const wait = room.anchorServerTimeMs - this.serverNow();
      if (wait > 0) this.startTimer = setTimeout(start, wait);
      else start();
    } else {
      p.pauseVideo();
      // A finished queue parks at the track's full length; stay just short of the end screen.
      this.seek(Math.min(targetPositionMs(room, this.serverNow()), this.endGuardMs()), 'park');
    }
  }

  private tick(): void {
    if (!this.player || !this.playerReady) return;
    const room = this.room;
    const tr = currentTrack(room);
    const state = this.player.getPlayerState();
    const durationMs = Math.round((this.player.getDuration() || 0) * 1000) || tr?.durationMs || 0;
    const positionMs = this.prepared ? this.positionMs() : 0;
    const buffering = !!tr && (this.preparing || state === PS.BUFFERING);
    let driftMs: number | null = null;

    // The embed stays clickable (YouTube's UI must remain usable), so a listener can pause only
    // their own copy. If the room is playing and the start time has passed, resume in sync.
    if (room && tr && room.status === 'PLAYING' && this.prepared && (state === PS.PAUSED || state === PS.CUED)
      && this.endedSentFor !== tr.queueItemId
      // Mobile browsers pause media in background tabs and won't resume it; wait until visible.
      && !document.hidden
      && this.serverNow() >= room.anchorServerTimeMs && performance.now() - this.lastResumeAt > 2000) {
      this.lastResumeAt = performance.now();
      this.seek(targetPositionMs(room, this.serverNow()) + this.drift.seekLeadMs, 'heal', { state: STATE_NAME[state] });
      this.player.playVideo();
    }

    if (room && tr && room.status === 'PLAYING' && this.prepared && tr.queueItemId === this.loadedItemId
      && positionMs >= this.endGuardMs() && (state === PS.PLAYING || this.endedSentFor === tr.queueItemId)) {
      if (state === PS.PLAYING) { this.player.pauseVideo(); syncDebug.event('endGuard', { pos: Math.round(positionMs) }); }
      this.finishTrack();
      this.events.telemetry({ positionMs, durationMs, buffering, driftMs });
      return;
    }

    if (room && tr && room.status === 'PLAYING' && this.prepared && state === PS.PLAYING) {
      const now = performance.now();
      const target = targetPositionMs(room, this.serverNow());
      driftMs = positionMs - target;
      if (!this.drift.inGrace(now)) {
        syncDebug.sampleDrift(driftMs);
        this.measureRate(now);
      }
      const action = this.drift.evaluate(positionMs, target, now);
      if (action.kind === 'seek') this.seek(action.toMs, action.hard ? 'hard' : 'soft', { drift: Math.round(driftMs) });
    }
    this.events.telemetry({ positionMs, durationMs, buffering, driftMs });
  }
}
