import { useEffect, useRef } from 'preact/hooks';
import * as s from '../store';
import { findActiveLineIndex, type LyricLine } from '../lib/lyrics';
import { Icon } from './icons';
import { formatDuration, formatOffsetLabel, useEscape, vibrate } from './common';

const LONG_PRESS_MS = 500;

function LyricRow({ line, state, compact, onSeek, onSync, refCb }: {
  line: LyricLine; state: 'past' | 'active' | 'future'; compact: boolean;
  onSeek: () => void; onSync: () => void; refCb?: (el: HTMLButtonElement | null) => void;
}) {
  const blank = !line.text.trim();
  const press = useRef<{ timer: ReturnType<typeof setTimeout>; fired: boolean; x: number; y: number } | null>(null);
  const active = state === 'active';
  const size = compact ? (active && !blank ? [17, 22] : [14, 19]) : (active && !blank ? [19, 26] : [15.5, 22]);
  return (
    <button
      ref={refCb}
      class={`lyric ${state} ${blank ? 'blank' : ''}`}
      style={{ fontSize: size[0], lineHeight: `${size[1]}px`, padding: compact ? '5px 10px' : '8px 12px', borderRadius: compact ? 10 : 12, fontWeight: active ? 600 : 400 }}
      disabled={blank}
      onContextMenu={(e) => e.preventDefault()}
      onPointerDown={(e) => {
        const timer = setTimeout(() => { if (press.current) { press.current.fired = true; vibrate(20); onSync(); } }, LONG_PRESS_MS);
        press.current = { timer, fired: false, x: e.clientX, y: e.clientY };
      }}
      onPointerMove={(e) => {
        const p = press.current;
        if (p && Math.hypot(e.clientX - p.x, e.clientY - p.y) > 8) { clearTimeout(p.timer); press.current = null; }
      }}
      onPointerUp={() => {
        const p = press.current;
        press.current = null;
        if (!p) return;
        clearTimeout(p.timer);
        if (!p.fired) onSeek();
      }}
      onPointerCancel={() => { if (press.current) clearTimeout(press.current.timer); press.current = null; }}
      onKeyDown={(e) => { if (e.key === 'Enter' || e.key === ' ') { e.preventDefault(); onSeek(); } }}
    >
      {blank ? '♪' : line.text}
    </button>
  );
}

export function LyricsList({ compact }: { compact: boolean }) {
  const data = s.lyrics.value;
  const loading = s.isLoadingLyrics.value;
  const offset = s.lyricsOffsetMs.value;
  const scrollRef = useRef<HTMLDivElement>(null);
  const rows = useRef<(HTMLButtonElement | null)[]>([]);
  const effective = Math.max(0, s.positionMs.value - offset);
  const active = data?.isSynced ? findActiveLineIndex(data.lines, effective) : -1;
  const lead = compact ? 1 : 3;

  useEffect(() => {
    const box = scrollRef.current;
    if (!box || !data?.isSynced) return;
    const target = rows.current[Math.max(0, active - lead)];
    if (!target) { box.scrollTo({ top: 0, behavior: 'smooth' }); return; }
    box.scrollTo({ top: target.offsetTop - (compact ? 14 : 18), behavior: 'smooth' });
  }, [active, data, compact, lead]);

  if (loading) return <div class="lyrics-center"><span class="spinner" style={{ color: 'var(--accent)', width: compact ? 22 : 32, height: compact ? 22 : 32, borderWidth: compact ? 2 : 2.5 }} /></div>;
  if (!data) return <div class="lyrics-center t-body-s">No lyrics found for this track</div>;

  if (!data.isSynced) {
    return (
      <div class="lyrics-scroll">
        <div class="lyrics-plain" style={{ padding: compact ? '14px 70px 14px 14px' : '16px', fontSize: compact ? 14.5 : 15.5, lineHeight: compact ? '21px' : '24px' }}>{data.plainText}</div>
      </div>
    );
  }

  const onSync = (line: LyricLine) => s.showToast(`Lyrics synced (${formatOffsetLabel(s.syncLyricsToLine(line))})`);
  return (
    <div class="lyrics-scroll" ref={scrollRef}>
      <div class="lyrics-list" style={{ padding: compact ? '14px 70px 14px 12px' : '18px 16px', gap: compact ? 6 : 10, position: 'relative' }}>
        {data.lines.map((line, i) => (
          <LyricRow
            key={`${i}-${line.timeMs}`}
            line={line}
            compact={compact}
            state={i === active ? 'active' : i < active ? 'past' : 'future'}
            refCb={(el) => { rows.current[i] = el; }}
            onSeek={() => s.commitSeek(Math.max(0, line.timeMs + offset))}
            onSync={() => onSync(line)}
          />
        ))}
      </div>
    </div>
  );
}

export function InlineLyrics({ onExpand, onClose }: { onExpand: () => void; onClose: () => void }) {
  return (
    <section class="lyrics-card" aria-label="Lyrics">
      <div class="lyrics-fade-top" />
      <LyricsList compact />
      <div class="lyrics-fade-bottom" />
      <div class="lyrics-actions">
        <button class="chip-icon press" onClick={onExpand} aria-label="Expand lyrics"><Icon name="openFull" /></button>
        <button class="chip-icon press" onClick={onClose} aria-label="Collapse lyrics"><Icon name="close" /></button>
      </div>
    </section>
  );
}

export function FullScreenLyrics({ onClose }: { onClose: () => void }) {
  useEscape(true, onClose);
  const t = s.track.value;
  const data = s.lyrics.value;
  const offset = s.lyricsOffsetMs.value;
  const playing = s.room.value?.status === 'PLAYING';
  return (
    <div class="overlay lyrics-full" role="dialog" aria-modal="true" aria-label="Lyrics">
      <div class="overlay-inner" style={{ gap: 10 }}>
        <div class="head">
          <div style={{ flex: 1, minWidth: 0, paddingRight: 12 }}>
            <div class="t-title-m ellipsis">{t?.title ?? 'Lyrics'}</div>
            {t?.artist && <div class="t-body-s muted ellipsis">{t.artist}</div>}
          </div>
          <button class="chip-icon press" style={{ width: 34, height: 34, fontSize: 17 }} onClick={onClose} aria-label="Minimize lyrics"><Icon name="closeFull" /></button>
        </div>
        {data?.isSynced && (
          <div class="offset-row">
            <span class="t-label-s ellipsis" style={{ flex: 1, paddingRight: 8, color: data.hasDurationMismatch && offset === 0 ? 'var(--amber)' : 'var(--muted)' }}>
              {data.hasDurationMismatch && offset === 0 ? 'Video intro? Hold line when sung to align' : 'Tap line to seek • Hold line to sync'}
            </span>
            <div class="offset-chips">
              <button class="pill mini-chip tnum press" onClick={() => s.adjustLyricsOffset(-500)}>-0.5s</button>
              <button class={`pill mini-chip tnum press ${offset !== 0 ? 'on' : ''}`} onClick={() => s.resetLyricsOffset()} aria-label="Reset lyrics offset">{formatOffsetLabel(offset)}</button>
              <button class="pill mini-chip tnum press" onClick={() => s.adjustLyricsOffset(500)}>+0.5s</button>
            </div>
          </div>
        )}
        <div class="lyrics-full-card"><LyricsList compact={false} /></div>
        <div class="mini-transport">
          <span class="t-label-s muted tnum">{formatDuration(s.positionMs.value)} / {formatDuration(s.durationMs.value || t?.durationMs || 0)}</span>
          <div style={{ display: 'flex', alignItems: 'center', gap: 12 }}>
            <button class="pill mini-chip tnum press" onClick={() => s.seekByDelta(-10000)}>-10s</button>
            <button class="t-play press" style={{ width: 38, height: 38, fontSize: 21 }} disabled={!t} onClick={() => s.togglePlayPause()} aria-label="Play or Pause">
              <Icon name={playing ? 'pause' : 'play'} />
            </button>
            <button class="pill mini-chip tnum press" onClick={() => s.seekByDelta(15000)}>+15s</button>
          </div>
        </div>
      </div>
    </div>
  );
}
