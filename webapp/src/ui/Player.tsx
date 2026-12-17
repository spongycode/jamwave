import { useEffect, useRef, useState } from 'preact/hooks';
import * as s from '../store';
import { Icon, MicIcon } from './icons';
import { formatDuration } from './common';

/** Seek bar: tap to seek, drag to scrub (announces CMD_SEEKING while dragging). */
export function Scrubber({ enabled, durationMs, playing }: { enabled: boolean; durationMs: number; playing: boolean }) {
  const ref = useRef<HTMLDivElement>(null);
  const [drag, setDrag] = useState<number | null>(null);
  const start = useRef<{ x: number; moved: boolean } | null>(null);

  const fractionAt = (clientX: number) => {
    const r = ref.current!.getBoundingClientRect();
    return Math.min(1, Math.max(0, (clientX - r.left) / r.width));
  };
  const progress = drag ?? (durationMs > 0 ? Math.min(1, Math.max(0, s.positionMs.value / durationMs)) : 0);

  return (
    <div style={{ display: 'flex', flexDirection: 'column', gap: 2 }}>
      <div
        ref={ref}
        class={`scrubber ${drag !== null ? 'dragging' : ''} ${enabled ? '' : 'disabled'}`}
        role="slider"
        aria-label="Seek"
        aria-valuemin={0}
        aria-valuemax={Math.round(durationMs / 1000)}
        aria-valuenow={Math.round((progress * durationMs) / 1000)}
        tabIndex={enabled ? 0 : -1}
        onKeyDown={(e) => {
          if (!enabled) return;
          if (e.key === 'ArrowRight') s.seekByDelta(5000);
          if (e.key === 'ArrowLeft') s.seekByDelta(-5000);
        }}
        onPointerDown={(e) => {
          if (!enabled) return;
          e.currentTarget.setPointerCapture(e.pointerId);
          start.current = { x: e.clientX, moved: false };
        }}
        onPointerMove={(e) => {
          const st = start.current;
          if (!st) return;
          if (!st.moved && Math.abs(e.clientX - st.x) > 4) {
            st.moved = true;
            s.notifySeeking(true);
          }
          if (st.moved) setDrag(fractionAt(e.clientX));
        }}
        onPointerUp={(e) => {
          if (!start.current) return;
          start.current = null;
          setDrag(null);
          s.commitSeek(fractionAt(e.clientX) * durationMs);
        }}
        onPointerCancel={() => {
          if (start.current?.moved && drag !== null) s.commitSeek(drag * durationMs);
          start.current = null;
          setDrag(null);
        }}
      >
        <div class="scrub-track" />
        <div class={`scrub-fill ${playing && drag === null ? 'wavy' : ''}`} style={{ width: `${progress * 100}%` }}>
          {playing && drag === null && (
            <svg class="scrub-wave" aria-hidden="true">
              <defs>
                <linearGradient id="scrub-grad" x1="0%" y1="0%" x2="100%" y2="0%">
                  <stop offset="0%" stop-color="var(--accent)" />
                  <stop offset="100%" stop-color="var(--accent-soft)" />
                </linearGradient>
                <pattern id="scrub-wave-pat" width="24" height="10" patternUnits="userSpaceOnUse">
                  <path
                    d="M 0 5 Q 6 1.5, 12 5 T 24 5"
                    fill="none"
                    stroke="url(#scrub-grad)"
                    stroke-width="3"
                    stroke-linecap="round"
                  />
                </pattern>
              </defs>
              <rect width="100%" height="10" fill="url(#scrub-wave-pat)" />
            </svg>
          )}
        </div>
        {enabled && <div class="scrub-thumb" style={{ left: `clamp(4.5px, ${progress * 100}%, calc(100% - 4.5px))` }} />}
      </div>
      <div class="times t-label-s tnum">
        <span style={{ color: drag !== null ? 'var(--accent-soft)' : undefined }}>
          {formatDuration(drag !== null ? drag * durationMs : Math.min(s.positionMs.value, durationMs))}
        </span>
        <span>{formatDuration(s.track.value?.durationMs ?? 0)}</span>
      </div>
    </div>
  );
}

/** Now playing card. The YouTube player sits where Android shows artwork; YouTube's terms need it visible (>= 200px). */
export function PlayerStage({ lyricsVisible, onToggleLyrics }: { lyricsVisible: boolean; onToggleLyrics: () => void }) {
  const hostRef = useRef<HTMLDivElement>(null);
  const r = s.room.value;
  const t = s.track.value;
  const status = r?.status;
  const buffering = status === 'BUFFERING' || s.bufferingAudio.value;
  const duration = Math.max(1, s.durationMs.value || t?.durationMs || 0);
  const sugg = s.suggestions.value;
  const canNext = !!r && (r.trackIndex + 1 < r.queue.length || (s.autoplay.value && sugg.length > 0));

  useEffect(() => {
    const el = hostRef.current!;
    let cancelled = false;
    s.engine.mount(el).catch((err) => { if (!cancelled) s.audioError.value = err.message; });
    return () => { cancelled = true; s.engine.destroy(); };
  }, []);

  const ambientArt = t ? (t.thumbnailUrl || `https://i.ytimg.com/vi/${t.videoId}/hqdefault.jpg`) : '';

  return (
    <section class={`stage ${status === 'PLAYING' ? 'playing' : ''}`} aria-label="Now playing">
      <div class="video">
        {/* Preact never touches this node's children: the engine owns the iframe. */}
        <div class="video-host" ref={hostRef} />
        {!t && <div class="video-empty" aria-hidden="true"><Icon name="note" /></div>}
        {t && s.needsAudioTap.value && (
          <button class="audio-gate press" onClick={() => s.unlockAudio()}>
            <Icon name="volume" />
            Tap to start listening
            <span class="t-label-s muted">Your browser needs a tap before playing sound</span>
          </button>
        )}
      </div>
      {ambientArt && <div class="stage-ambient" style={{ backgroundImage: `url(${ambientArt})` }} aria-hidden="true" />}

      <div class="np-row">
        <div class="np-text">
          <div class="t-title-m ellipsis">{t?.title ?? 'Nothing playing'}</div>
          <div class="t-body-s muted ellipsis">{t?.artist ?? 'Search a song below to start'}</div>
          <div class="buffering t-label-s" style={{ visibility: t && buffering ? 'visible' : 'hidden' }} aria-hidden={!(t && buffering)}>
            <span style={{ fontSize: 13, display: 'flex' }}><Icon name="eq" /></span>Buffering & syncing...
          </div>
        </div>
        {t && (
          <div style={{ display: 'flex', alignItems: 'center', gap: 6, flex: 'none' }}>
            <button
              class={`lyrics-toggle press ${s.isLiked(t.videoId) ? 'liked' : ''}`}
              onClick={() => s.toggleLike(t)}
              aria-label={s.isLiked(t.videoId) ? 'Remove from Liked Songs' : 'Save to Liked Songs'}
              aria-pressed={s.isLiked(t.videoId)}
              title={s.isLiked(t.videoId) ? 'Remove from Liked Songs' : 'Save to Liked Songs'}
            >
              <Icon name={s.isLiked(t.videoId) ? 'heart' : 'heartOutline'} />
            </button>
            <button class={`lyrics-toggle press ${lyricsVisible ? 'on' : ''}`} onClick={onToggleLyrics} aria-label={lyricsVisible ? 'Hide lyrics' : 'Show lyrics'} aria-pressed={lyricsVisible}>
              <MicIcon active={lyricsVisible} />
            </button>
          </div>
        )}
      </div>

      <Scrubber enabled={!!t} durationMs={duration} playing={status === 'PLAYING'} />

      <div class="transport">
        <button class="t-btn t-chip tnum press" disabled={!t} onClick={() => s.seekByDelta(-10000)} aria-label="Back 10 seconds">-10s</button>
        <button class="t-btn press" disabled={!t} onClick={() => s.prevTrack()} aria-label="Previous"><Icon name="prev" /></button>
        <button class="t-play press" disabled={!t} onClick={() => s.togglePlayPause()} aria-label="Play or Pause">
          {t && status === 'BUFFERING' ? <span class="spinner" style={{ width: 20, height: 20, borderWidth: 2.2 }} /> : <Icon name={status === 'PLAYING' ? 'pause' : 'play'} />}
        </button>
        <button class="t-btn press" disabled={!canNext} onClick={() => s.nextTrack()} aria-label="Next"><Icon name="next" /></button>
        <button class="t-btn t-chip tnum press" disabled={!t} onClick={() => s.seekByDelta(15000)} aria-label="Forward 15 seconds">+15s</button>
      </div>

      {(r?.reactionEmojis?.length ?? 0) > 0 && (
        <div class="reaction-bar" aria-label="Send reaction">
          {r!.reactionEmojis!.map((emoji) => (
            <button
              key={emoji}
              class="react-btn press"
              onClick={() => s.sendReaction(emoji)}
              aria-label={`React ${emoji}`}
            >
              {emoji}
            </button>
          ))}
        </div>
      )}

      {s.reactions.value.length > 0 && (
        <div class="reaction-layer" aria-hidden="true">
          {s.reactions.value.map((item) => (
            <div
              key={item.id}
              class="reaction-float"
              style={{
                left: `${item.leftPct}%`,
                '--sway': `${item.swayPx}px`,
                '--sway-dur': item.swayDur,
              } as Record<string, string>}
            >
              <div class="reaction-sway">
                <span class="reaction-emoji">{item.emoji}</span>
                <span class="reaction-name t-label-s">{item.name}</span>
              </div>
            </div>
          ))}
        </div>
      )}
    </section>
  );
}
