import { useEffect, useRef, useState } from 'preact/hooks';
import type { ComponentChildren } from 'preact';
import * as s from '../store';
import { safeThumbnailUrl } from '../lib/links';
import { THEMES, resolveDark, setThemeMode, setThemeName, themeMode, themeName } from '../lib/theme';
import { Icon } from './icons';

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
  const primary = safeThumbnailUrl(src, videoId);
  const fallback = safeThumbnailUrl(null, videoId);
  const [attempt, setAttempt] = useState(0);
  // A recycled row showing another track starts over with that track's artwork.
  useEffect(() => setAttempt(0), [src, videoId]);
  const url = attempt === 0 ? primary : attempt === 1 && fallback !== primary ? fallback : '';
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

// Escape layers (overlays and dialogs), newest last: one Escape closes only the topmost one.
const escapeStack: { current: () => void }[] = [];
function onEscapeKey(e: KeyboardEvent): void {
  if (e.key !== 'Escape' || !escapeStack.length) return;
  e.stopPropagation();
  escapeStack[escapeStack.length - 1].current();
}

/** Registers an Escape layer while active; the handler is read through a ref, so re-renders keep its place. */
function useEscapeLayer(active: boolean, onEscape: () => void): void {
  const handler = useRef(onEscape);
  handler.current = onEscape;
  useEffect(() => {
    if (!active) return;
    if (!escapeStack.length) document.addEventListener('keydown', onEscapeKey);
    escapeStack.push(handler);
    return () => {
      const i = escapeStack.lastIndexOf(handler);
      if (i !== -1) escapeStack.splice(i, 1);
      if (!escapeStack.length) document.removeEventListener('keydown', onEscapeKey);
    };
  }, [active]);
}

/** Modal dialog: closes on scrim click and Escape. */
export function Dialog({ onClose, label, children }: { onClose: () => void; label: string; children: ComponentChildren }) {
  const ref = useRef<HTMLDivElement>(null);
  useEscapeLayer(true, onClose);
  return (
    <div class="scrim" onClick={(e) => { if (e.target === e.currentTarget) onClose(); }}>
      <div class="dialog" role="dialog" aria-modal="true" aria-label={label} ref={ref}>{children}</div>
    </div>
  );
}

/** Escape closes the topmost overlay (stands in for Android's system back). */
export function useEscape(active: boolean, onEscape: () => void): void {
  useEscapeLayer(active, onEscape);
}

/** Shared Light/Dark + Palette picker modal used on both Join and Room screens. */
export function ThemeDialog({ onClose }: { onClose: () => void }) {
  const mode = themeMode.value;
  const active = themeName.value;
  const isDark = resolveDark(mode);
  return (
    <Dialog onClose={onClose} label="Theme">
      <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center' }}>
        <h2 class="t-title-m" style={{ margin: 0 }}>Appearance</h2>
        <button class="press" style={{ fontSize: 20, color: 'var(--muted)', display: 'flex' }} onClick={onClose} aria-label="Close">
          <Icon name="close" />
        </button>
      </div>
      <div class="mode-seg" role="group" aria-label="Brightness mode">
        {(['system', 'light', 'dark'] as const).map((m) => (
          <button
            key={m}
            class={`mode-btn press ${mode === m ? 'on' : ''}`}
            onClick={() => setThemeMode(m)}
            aria-pressed={mode === m}
          >
            {m === 'system' ? 'Auto' : m === 'light' ? 'Light' : 'Dark'}
          </button>
        ))}
      </div>
      <div class="theme-grid" role="radiogroup" aria-label="Color theme">
        {THEMES.map((t) => {
          const selected = active === t.id;
          const swatch = isDark ? t.darkSwatch : t.lightSwatch;
          return (
            <button
              key={t.id}
              class={`theme-item press ${selected ? 'on' : ''}`}
              role="radio"
              aria-checked={selected}
              onClick={() => setThemeName(t.id)}
            >
              <span class="theme-swatch" style={{ background: swatch }} aria-hidden="true" />
              <span class="t-body-s" style={{ fontWeight: selected ? 700 : 500 }}>{t.label}</span>
            </button>
          );
        })}
      </div>
    </Dialog>
  );
}
