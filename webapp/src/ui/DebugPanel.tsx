import { useEffect, useState } from 'preact/hooks';
import * as s from '../store';
import { syncDebug } from '../lib/debug';

type NetInfo = { effectiveType?: string; downlink?: number; rtt?: number; saveData?: boolean };

function median(a: number[]): number | null {
  if (!a.length) return null;
  const b = [...a].sort((x, y) => x - y);
  return b[Math.floor(b.length / 2)];
}
const ms = (v: number | null | undefined) => (v === null || v === undefined ? '–' : `${Math.round(v)}`);

/** Live sync readout for /app/?debug=1. Copy puts a JSON report on the clipboard to paste back. */
export function DebugPanel() {
  const [, setTick] = useState(0);
  const [open, setOpen] = useState(false);
  const [copied, setCopied] = useState(false);
  useEffect(() => {
    const t = setInterval(() => setTick((n) => n + 1), 500);
    return () => clearInterval(t);
  }, []);

  const snap = s.engine.debugSnapshot();
  const pct = syncDebug.driftPercentiles();
  const net = (navigator as unknown as { connection?: NetInfo }).connection;
  const sk = syncDebug.seeks;
  const s2p = median(syncDebug.seekToPlaying);

  const report = () => ({
    at: new Date().toISOString(),
    ua: navigator.userAgent,
    net: net ? { type: net.effectiveType, downlinkMbps: net.downlink, rttMs: net.rtt, saveData: net.saveData } : null,
    room: s.roomCode.value,
    connection: s.connection.value,
    clock: { rttMs: Math.round(s.socket.clock.bestRttMs), synced: s.clockSynced.value },
    player: snap,
    driftAbs30s: pct,
    seeks: sk,
    backoff: { level: snap.backoffLevel, cooldownMs: snap.cooldownMs, softThresholdMs: snap.softThresholdMs },
    playRate: { last: syncDebug.lastRate, median: syncDebug.medianRate(), samples: syncDebug.rates },
    seekToPlayingMs: { last: syncDebug.lastSeekToPlayingMs, median: s2p, samples: syncDebug.seekToPlaying },
    stalls: { network: { count: syncDebug.stalls, totalMs: syncDebug.stallMs }, afterSeek: { count: syncDebug.seekStalls, totalMs: syncDebug.seekStallMs } },
    events: syncDebug.events,
  });

  const copy = async () => {
    const text = JSON.stringify(report(), null, 1);
    try {
      await navigator.clipboard.writeText(text);
    } catch {
      // Clipboard needs a secure context and focus; fall back to a selectable prompt.
      window.prompt('Copy the debug report', text);
    }
    setCopied(true);
    setTimeout(() => setCopied(false), 1500);
  };

  const drift = s.lastDriftMs.value;
  if (!open) {
    return (
      <button class="dbg-strip" onClick={() => setOpen(true)} aria-label="Open sync debug readout">
        {snap.state} · drift {ms(drift)} · p90 {pct ? pct.p90 : '–'} · stalls {syncDebug.stalls}/{syncDebug.seekStalls} · seeks {sk.soft + sk.hard + sk.heal} · L{snap.backoffLevel} · {syncDebug.lastRate?.toFixed(2) ?? '–'}×
      </button>
    );
  }
  return (
    <div class="dbg" role="status" aria-label="Sync debug readout">
      <div class="dbg-grid">
        <span>state</span><b>{snap.state}</b>
        <span>drift now</span><b class={drift !== null && Math.abs(drift) > 120 ? 'dbg-bad' : ''}>{ms(drift)} ms</b>
        <span>|drift| 30s</span><b>{pct ? `p50 ${pct.p50} · p90 ${pct.p90}` : '–'}</b>
        <span>seek lead</span><b>{snap.seekLeadMs} ms · {snap.settled ? 'settled' : 'settling'}</b>
        <span>backoff</span><b class={snap.backoffLevel > 0 ? 'dbg-bad' : ''}>L{snap.backoffLevel} · cool {snap.cooldownMs / 1000}s · soft &gt;{snap.softThresholdMs}</b>
        <span>play rate</span><b class={syncDebug.lastRate !== null && Math.abs(syncDebug.lastRate - 1) > 0.05 ? 'dbg-bad' : ''}>{syncDebug.lastRate === null ? '– (needs 5 s unbroken)' : `${syncDebug.lastRate.toFixed(2)}× · med ${syncDebug.medianRate()?.toFixed(2)}× (${syncDebug.rates.length})`}</b>
        <span>seek→play</span><b>last {ms(syncDebug.lastSeekToPlayingMs)} · med {ms(s2p)}</b>
        <span>seeks</span><b>soft {sk.soft} · hard {sk.hard} · heal {sk.heal} · start {sk.start}</b>
        <span>net stalls</span><b class={syncDebug.stalls > 0 ? 'dbg-bad' : ''}>{syncDebug.stalls} · {(syncDebug.stallMs / 1000).toFixed(1)} s</b>
        <span>seek stalls</span><b class={syncDebug.seekStalls > 2 ? 'dbg-bad' : ''}>{syncDebug.seekStalls} · {(syncDebug.seekStallMs / 1000).toFixed(1)} s{syncDebug.currentStallMs() ? ` (now ${(syncDebug.currentStallMs() / 1000).toFixed(1)} s)` : ''}</b>
        <span>clock rtt</span><b>{Math.round(s.socket.clock.bestRttMs)} ms{s.clockSynced.value ? '' : ' (syncing)'}</b>
        <span>net</span><b>{net ? `${net.effectiveType ?? '?'} · ${net.downlink ?? '?'} Mb/s · ${net.rtt ?? '?'} ms` : 'n/a'}</b>
        <span>quality</span><b>{snap.quality}</b>
      </div>
      <div class="dbg-actions">
        <button class="press" onClick={copy}>{copied ? 'Copied' : 'Copy report'}</button>
        <button class="press" onClick={() => syncDebug.reset()}>Reset</button>
        <button class="press" onClick={() => setOpen(false)}>Hide</button>
      </div>
    </div>
  );
}
