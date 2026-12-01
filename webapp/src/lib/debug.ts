// Sync diagnostics for /app/?debug=1 (?debug=0 turns it off). The choice is kept per device, so
// it survives invite links, new tabs and rejoining.
// Recording is cheap and always on; only the readout is gated, so a log exists when it's opened.

export type SeekReason = 'start' | 'soft' | 'hard' | 'heal' | 'park';

export interface DebugEvent {
  t: number; // ms since page load
  kind: string;
  [k: string]: unknown;
}

const MAX_EVENTS = 300;
const DRIFT_WINDOW_MS = 30_000;

export const debugEnabled = (() => {
  try {
    const q = new URLSearchParams(location.search).get('debug');
    if (q === '1') localStorage.setItem('jw.debug', '1');
    if (q === '0') localStorage.removeItem('jw.debug');
    return q === '1' || localStorage.getItem('jw.debug') === '1';
  } catch {
    return false;
  }
})();

class SyncDebug {
  events: DebugEvent[] = [];
  seeks: Record<SeekReason, number> = { start: 0, soft: 0, hard: 0, heal: 0, park: 0 };
  /** Buffering while the room was playing (not the muted pre-roll of a new track), split by
   *  cause: right after one of our seek/play calls, or on its own (network). */
  stalls = 0;
  stallMs = 0;
  seekStalls = 0;
  seekStallMs = 0;
  private stallFromSeek = false;
  /** Time from our last seek/play call until the player reported PLAYING. */
  lastSeekToPlayingMs: number | null = null;
  seekToPlaying: number[] = [];
  /** Raw player-clock speed vs wall time, from uninterrupted windows (1.00 = real time). */
  lastRate: number | null = null;
  rates: number[] = [];
  private drift: { at: number; d: number }[] = [];
  private stallStart: number | null = null;
  private pendingSeekAt: number | null = null;

  event(kind: string, data: Record<string, unknown> = {}): void {
    this.events.push({ t: Math.round(performance.now()), kind, ...data });
    if (this.events.length > MAX_EVENTS) this.events.splice(0, this.events.length - MAX_EVENTS);
  }

  seek(reason: SeekReason, data: Record<string, unknown>): void {
    this.seeks[reason]++;
    this.pendingSeekAt = performance.now();
    this.event(`seek:${reason}`, data);
  }

  /** Player state changes; `roomPlaying` separates real stalls from the expected pre-roll. */
  state(state: number, name: string, roomPlaying: boolean, positionMs: number): void {
    const now = performance.now();
    // A seek that landed without any state change shouldn't take the blame for a later stall.
    if (this.pendingSeekAt !== null && now - this.pendingSeekAt > 3000) this.pendingSeekAt = null;
    if (state === 1 && this.pendingSeekAt !== null) {
      this.lastSeekToPlayingMs = Math.round(now - this.pendingSeekAt);
      this.seekToPlaying.push(this.lastSeekToPlayingMs);
      if (this.seekToPlaying.length > 50) this.seekToPlaying.shift();
      this.pendingSeekAt = null;
    }
    if (state === 3 && roomPlaying && this.stallStart === null) {
      this.stallStart = now;
      this.stallFromSeek = this.pendingSeekAt !== null;
      if (this.stallFromSeek) this.seekStalls++; else this.stalls++;
    }
    let stallFor: number | undefined;
    if (state !== 3 && this.stallStart !== null) {
      stallFor = Math.round(now - this.stallStart);
      if (this.stallFromSeek) this.seekStallMs += stallFor; else this.stallMs += stallFor;
      this.stallStart = null;
    }
    this.event(`state:${name}`, { pos: Math.round(positionMs), ...(stallFor !== undefined ? { stallMs: stallFor, afterSeek: this.stallFromSeek } : {}) });
  }

  sampleRate(rate: number, windowMs: number): void {
    this.lastRate = Math.round(rate * 1000) / 1000;
    this.rates.push(this.lastRate);
    if (this.rates.length > 50) this.rates.shift();
    this.event('rate', { rate: this.lastRate, windowMs });
  }

  medianRate(): number | null {
    if (!this.rates.length) return null;
    const b = [...this.rates].sort((x, y) => x - y);
    return b[Math.floor(b.length / 2)];
  }

  sampleDrift(d: number): void {
    const now = performance.now();
    this.drift.push({ at: now, d });
    while (this.drift.length && now - this.drift[0].at > DRIFT_WINDOW_MS) this.drift.shift();
  }

  /** p50/p90 of |drift| over the last 30 s of playing samples. */
  driftPercentiles(): { p50: number; p90: number; n: number } | null {
    if (!this.drift.length) return null;
    const a = this.drift.map((x) => Math.abs(x.d)).sort((x, y) => x - y);
    const at = (p: number) => Math.round(a[Math.min(a.length - 1, Math.floor(p * a.length))]);
    return { p50: at(0.5), p90: at(0.9), n: a.length };
  }

  currentStallMs(): number {
    return this.stallStart === null ? 0 : Math.round(performance.now() - this.stallStart);
  }

  reset(): void {
    this.events = [];
    this.seeks = { start: 0, soft: 0, hard: 0, heal: 0, park: 0 };
    this.stalls = 0;
    this.stallMs = 0;
    this.seekStalls = 0;
    this.seekStallMs = 0;
    this.lastSeekToPlayingMs = null;
    this.seekToPlaying = [];
    this.drift = [];
    this.lastRate = null;
    this.rates = [];
    this.stallStart = null;
    this.pendingSeekAt = null;
  }
}

export const syncDebug = new SyncDebug();
