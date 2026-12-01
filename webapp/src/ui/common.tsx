import { useEffect, useRef, useState } from 'preact/hooks';
import type { ComponentChildren } from 'preact';
import * as s from '../store';

export function formatDuration(ms: number): string {
  const total = Math.max(0, Math.floor(ms / 1000));
  return `${Math.floor(total / 60)}:${String(total % 60).padStart(2, '0')}`;
}

export function formatOffsetLabel(ms: number): string {
  if (ms === 0) return '0.0s';
  const v = ms / 1000;
  return `${v > 0 ? '+' : ''}${v.toFixed(1)}s`;
}

/** Track artwork; falls back to YouTube's own video thumbnail, then to a plain tile. */
export function Thumb({ src, videoId }: { src: string; videoId?: string }) {
  const fallback = videoId ? `https://i.ytimg.com/vi/${videoId}/mqdefault.jpg` : '';
  const [attempt, setAttempt] = useState(0);
  const url = attempt === 0 ? src || fallback : attempt === 1 && src && fallback ? fallback : '';
  if (!url) return <div class="thumb-ph" />;
  return <img key={url} src={url} alt="" loading="lazy" referrerpolicy="no-referrer" onError={() => setAttempt(attempt + 1)} />;
}

export function vibrate(ms: number): void {
  try { navigator.vibrate?.(ms); } catch { /* unsupported */ }
}

export function Toast() {
  const t = s.toast.value;
  if (!t) return null;
  return (
    <div class="toast-wrap" role="status" aria-live="polite">
      <div class={`toast ${t.action ? 'has-action' : ''}`} key={t.id}>
        <span class="t-body ellipsis" style={{ flex: 1 }}>{t.message}</span>
        {t.action && (
          <button class="toast-action press" onClick={() => { t.action!.run(); s.dismissToast(); }}>{t.action.label}</button>
        )}
      </div>
    </div>
  );
}

/** Modal dialog: closes on scrim click and Escape. */
export function Dialog({ onClose, label, children }: { onClose: () => void; label: string; children: ComponentChildren }) {
  const ref = useRef<HTMLDivElement>(null);
  useEffect(() => {
    const onKey = (e: KeyboardEvent) => { if (e.key === 'Escape') onClose(); };
    document.addEventListener('keydown', onKey);
    return () => document.removeEventListener('keydown', onKey);
  }, [onClose]);
  return (
    <div class="scrim" onClick={(e) => { if (e.target === e.currentTarget) onClose(); }}>
      <div class="dialog" role="dialog" aria-modal="true" aria-label={label} ref={ref}>{children}</div>
    </div>
  );
}

/** Escape closes the topmost overlay (stands in for Android's system back). */
export function useEscape(active: boolean, onEscape: () => void): void {
  useEffect(() => {
    if (!active) return;
    const onKey = (e: KeyboardEvent) => { if (e.key === 'Escape') onEscape(); };
    document.addEventListener('keydown', onKey);
    return () => document.removeEventListener('keydown', onKey);
  }, [active, onEscape]);
}
