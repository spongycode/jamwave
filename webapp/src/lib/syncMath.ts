// Port of android playback/SyncMath.kt timeline projection, plus the seek-only drift policy
// the YouTube embed needs (it only supports 0.25-step playback rates, so no speed nudging).
import type { RoomState } from './protocol';

export const HARD_SEEK_THRESHOLD_MS = 1500;
export const SOFT_SEEK_THRESHOLD_MS = 120;
export const SEEK_COOLDOWN_MS = 3000;
export const SETTLE_GRACE_MS = 1200;
export const SETTLE_SAMPLES = 4;
// Measured on a slow Android phone: after each seek it played at ~0.8x for 5-15 s (losing 1-2+ s),
// then at 1.00x with a steady offset. Drift is only judged, and the seek lead only learned, once
// the player has settled: at least SETTLE_DELAY_MS after the seek AND a 5 s window measured at
// 1.00x (noteRate). Players that never report a rate are judged after MAX_SETTLE_WAIT_MS.
export const SETTLE_DELAY_MS = 6000;
export const MAX_SETTLE_WAIT_MS = 20_000;
export const STEADY_RATE_TOLERANCE = 0.03;
/** After the first measurement, move the lead only this fraction of the way per measurement. */
export const LEAD_LEARN_STEP = 0.5;
export const MAX_SEEK_LEAD_MS = 2500;
/** Beyond this, the player is simply in the wrong place (not seek lag): fix it right away. */
export const HUGE_DRIFT_MS = 5000;
// Backoff for devices where corrections don't hold (seen on a slow Android phone: each seek
// emptied the buffer, playback stuttered, and it was 1.2 s behind again 3 s later). A drift seek
// needed within REPEAT_WINDOW_MS after the cooldown ends raises the level; each level doubles the cooldown
// and raises the soft threshold. QUIET_RESET_MS without a drift seek drops back to level 0.
export const REPEAT_WINDOW_MS = 10_000;
export const QUIET_RESET_MS = 60_000;
export const MAX_BACKOFF_LEVEL = 4;
export const MAX_COOLDOWN_MS = 30_000;
export const BACKOFF_SOFT_THRESHOLD_MS = 300;
// When a seek itself costs a long buffer (the slow phone: ~0.7 s from seek to playing), fixing a
// ~130 ms drift does more harm than good. Above COSTLY_SEEK_MS (median of recent seeks), small
// corrections need COSTLY_SOFT_THRESHOLD_MS of drift.
export const COSTLY_SEEK_MS = 500;
export const COSTLY_SOFT_THRESHOLD_MS = 250;
const SEEK_COST_SAMPLES = 8;

export function targetPositionMs(room: Pick<RoomState, 'status' | 'anchorPositionMs' | 'anchorServerTimeMs' | 'playbackSpeed' | 'queue' | 'trackIndex'>, serverNowMs: number): number {
  const duration = room.queue[room.trackIndex]?.durationMs ?? 0;
  let raw = room.anchorPositionMs;
  if (room.status === 'PLAYING') {
    raw += Math.max(0, serverNowMs - room.anchorServerTimeMs) * (room.playbackSpeed || 1);
  }
  return duration > 0 ? Math.min(Math.max(raw, 0), duration) : Math.max(raw, 0);
}

export type DriftAction = { kind: 'none' } | { kind: 'seek'; toMs: number; hard: boolean };

/**
 * Seek-only drift controller. The embed lags each seek/play by a roughly constant amount,
 * so it learns that lag from settled samples after a seek and leads later seeks by it.
 */
export class SeekDriftController {
  seekLeadMs = 0;
  seeks = 0;
  backoffLevel = 0;
  private lastDriftSeekAt = -Infinity;
  private settle: number[] = [];
  private lastSeekAt = -Infinity;
  private graceUntil = 0;
  private steadySinceSeek = false;
  private leadSamples = 0;
  private seekCosts: number[] = [];

  /** Call whenever the player is repositioned (by us or by a new track/start). */
  noteSeek(nowMs: number): void {
    this.settle = [];
    this.lastSeekAt = nowMs;
    this.graceUntil = nowMs + SETTLE_GRACE_MS;
    this.steadySinceSeek = false;
  }

  /** Time from a seek/play call until the player reported PLAYING again. */
  noteSeekCost(ms: number): void {
    this.seekCosts.push(ms);
    if (this.seekCosts.length > SEEK_COST_SAMPLES) this.seekCosts.shift();
  }

  /** Median of recent seek costs, or null before any were measured. */
  seekCostMs(): number | null {
    if (!this.seekCosts.length) return null;
    const b = [...this.seekCosts].sort((x, y) => x - y);
    return b[Math.floor(b.length / 2)];
  }

  /** Playback rate measured over an unbroken window that started after the last seek. */
  noteRate(rate: number): void {
    if (Math.abs(rate - 1) <= STEADY_RATE_TOLERANCE) this.steadySinceSeek = true;
  }

  /** True once drift after the last seek can be trusted (see SETTLE_DELAY_MS). */
  settled(nowMs: number): boolean {
    const since = nowMs - this.lastSeekAt;
    return since >= SETTLE_DELAY_MS && (this.steadySinceSeek || since >= MAX_SETTLE_WAIT_MS);
  }

  inGrace(nowMs: number): boolean {
    return nowMs < this.graceUntil;
  }

  cooldownMs(): number {
    return Math.min(MAX_COOLDOWN_MS, SEEK_COOLDOWN_MS * 2 ** this.backoffLevel);
  }

  softThresholdMs(): number {
    if (this.backoffLevel > 0) return BACKOFF_SOFT_THRESHOLD_MS;
    const cost = this.seekCostMs();
    return cost !== null && cost > COSTLY_SEEK_MS ? COSTLY_SOFT_THRESHOLD_MS : SOFT_SEEK_THRESHOLD_MS;
  }

  private driftSeek(targetMs: number, nowMs: number, hard: boolean): DriftAction {
    // Needed again soon after the cooldown allowed it: the last correction didn't hold.
    if (nowMs - this.lastDriftSeekAt < this.cooldownMs() + REPEAT_WINDOW_MS) {
      this.backoffLevel = Math.min(MAX_BACKOFF_LEVEL, this.backoffLevel + 1);
    }
    this.lastDriftSeekAt = nowMs;
    this.seeks++;
    return { kind: 'seek', toMs: targetMs + this.seekLeadMs, hard };
  }

  evaluate(actualMs: number, targetMs: number, nowMs: number): DriftAction {
    if (this.backoffLevel > 0 && nowMs - this.lastDriftSeekAt > QUIET_RESET_MS) this.backoffLevel = 0;
    if (nowMs < this.graceUntil) return { kind: 'none' };
    const drift = actualMs - targetMs;
    const abs = Math.abs(drift);
    const coolOk = nowMs - this.lastSeekAt > this.cooldownMs();

    // Wrong place entirely (not seek lag): fix it now, without waiting out the backoff cooldown.
    if (abs > HUGE_DRIFT_MS) return this.driftSeek(targetMs, nowMs, true);
    if (!this.settled(nowMs)) return { kind: 'none' };
    if (abs > HARD_SEEK_THRESHOLD_MS && coolOk) return this.driftSeek(targetMs, nowMs, true);

    this.settle.push(drift);
    if (this.settle.length === SETTLE_SAMPLES) {
      const avg = this.settle.reduce((a, b) => a + b, 0) / SETTLE_SAMPLES;
      if (Math.abs(avg) > 40) {
        // One odd seek shouldn't swing the lead: after the first measurement, go halfway.
        const step = this.leadSamples === 0 ? 1 : LEAD_LEARN_STEP;
        this.seekLeadMs = Math.min(MAX_SEEK_LEAD_MS, Math.max(0, this.seekLeadMs - avg * step));
      }
      this.leadSamples++;
    }
    if (this.settle.length >= SETTLE_SAMPLES && abs > this.softThresholdMs() && coolOk) {
      return this.driftSeek(targetMs, nowMs, false);
    }
    return { kind: 'none' };
  }
}
