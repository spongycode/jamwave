import { useEffect, useRef, useState } from 'preact/hooks';
import type { ComponentChildren } from 'preact';
import * as s from '../store';
import type { Track } from '../lib/protocol';
import { Icon } from './icons';
import { Thumb, formatDuration, vibrate } from './common';
import { SaveQueueDialog } from './Playlists';

const SWIPE_THRESHOLD = 0.36;
const FLING_PX_PER_MS = 0.6;

/** Swipe right-to-left past 36% (or fling) to delete, like the Android SwipeToDismissBox. */
function SwipeLeft({ onDelete, disabled, children }: { onDelete: () => void; disabled: boolean; children: ComponentChildren }) {
  const [dx, setDx] = useState(0);
  const [gone, setGone] = useState(false);
  const g = useRef<{ x: number; y: number; t: number; mode: 'idle' | 'swipe' | 'scroll'; width: number } | null>(null);

  const progress = g.current ? Math.min(1, -dx / (g.current.width * SWIPE_THRESHOLD)) : 0;
  const intensity = Math.min(0.9, Math.max(0.28, 0.28 + 0.62 * progress));
  return (
    <div
      class="swipe"
      onPointerDown={(e) => {
        if (disabled || e.button !== 0 || (e.target as HTMLElement).closest('.drag-handle, .add-btn')) return;
        g.current = { x: e.clientX, y: e.clientY, t: performance.now(), mode: 'idle', width: e.currentTarget.offsetWidth };
      }}
      onPointerMove={(e) => {
        const st = g.current;
        if (!st || st.mode === 'scroll') return;
        const mx = e.clientX - st.x, my = e.clientY - st.y;
        if (st.mode === 'idle') {
          if (Math.abs(my) > 10 && Math.abs(my) > Math.abs(mx)) { st.mode = 'scroll'; return; }
          if (mx < -10 && Math.abs(mx) > Math.abs(my)) { st.mode = 'swipe'; e.currentTarget.setPointerCapture(e.pointerId); }
          else return;
        }
        setDx(Math.min(0, mx));
      }}
      onPointerUp={(e) => {
        const st = g.current;
        g.current = null;
        if (!st || st.mode !== 'swipe') return;
        const mx = Math.min(0, e.clientX - st.x);
        const velocity = -mx / Math.max(1, performance.now() - st.t);
        if (-mx > st.width * SWIPE_THRESHOLD || (velocity > FLING_PX_PER_MS && -mx > 40)) {
          setGone(true);
          setDx(-st.width);
          setTimeout(onDelete, 160);
        } else setDx(0);
      }}
      onPointerCancel={() => { g.current = null; setDx(0); }}
      onClickCapture={(e) => { if (dx !== 0 || gone) { e.stopPropagation(); e.preventDefault(); } }}
    >
      {dx < 0 && (
        <div class="swipe-bg" style={{ background: `linear-gradient(to right, #280D14, rgba(244, 63, 94, ${intensity}))` }}>
          Remove <Icon name="delete" />
        </div>
      )}
      <div style={{ transform: `translateX(${dx}px)`, transition: g.current ? 'none' : 'transform 0.18s ease-out', opacity: gone ? 0 : 1 }}>
        {children}
      </div>
    </div>
  );
}

interface DragState { id: string; startY: number; clientY: number; dy: number; from: number; order: Track[]; rowH: number }

export function UpNext({ onOpenSaved }: { onOpenSaved: () => void }) {
  const r = s.room.value;
  const queue = r?.queue ?? [];
  const currentId = s.track.value?.queueItemId;
  const sugg = s.suggestions.value;
  const auto = s.autoplay.value;
  const loadingSugg = s.isLoadingSuggestions.value;
  const [drag, setDrag] = useState<DragState | null>(null);
  const [savingQueue, setSavingQueue] = useState(false);
  const hasSaved = s.savedPlaylists.value.length > 0 || s.likedSongs.value.length > 0;
  const dragRef = useRef<DragState | null>(null);
  const listRef = useRef<HTMLDivElement>(null);
  const upNextRef = useRef<HTMLDivElement>(null);

  // While dragging, render the local order; server updates apply again on drop.
  const display = drag ? drag.order : queue;
  const n = queue.length;
  // Short when the header also carries Save / My playlists, so it fits at 375px.
  const compact = n > 0 && hasSaved;
  const countLabel = n > 1 ? `${n} tracks${compact ? '' : ' • swipe left to delete'}` : n === 1 ? `1 track${compact ? '' : ' • swipe left to delete'}` : '0 tracks';
  const showSugg = (n > 0 && sugg.length > 0) || loadingSugg || auto;

  const syncDrag = (st: DragState, clientY: number): DragState => {
    let dy = clientY - st.startY;
    let startY = st.startY;
    let order = st.order;
    const idx = order.findIndex((x) => x.queueItemId === st.id);
    // Swap with a neighbour once the dragged row's centre passes theirs.
    if (dy > st.rowH / 2 && idx < order.length - 1) {
      order = [...order]; [order[idx], order[idx + 1]] = [order[idx + 1], order[idx]];
      dy -= st.rowH; startY += st.rowH; vibrate(5);
    } else if (dy < -st.rowH / 2 && idx > 0) {
      order = [...order]; [order[idx], order[idx - 1]] = [order[idx - 1], order[idx]];
      dy += st.rowH; startY -= st.rowH; vibrate(5);
    }
    return { ...st, startY, clientY, dy, order };
  };

  const isDraggingActive = !!drag;
  useEffect(() => {
    if (!isDraggingActive) return;
    let raf = 0;
    const findScroller = (): HTMLElement => {
      let el: HTMLElement | null = listRef.current;
      while (el && el !== document.documentElement) {
        const oy = getComputedStyle(el).overflowY;
        if ((oy === 'auto' || oy === 'scroll') && el.scrollHeight > el.clientHeight + 2) return el;
        el = el.parentElement;
      }
      return (document.scrollingElement as HTMLElement) || document.documentElement;
    };
    const step = () => {
      const st = dragRef.current;
      if (!st) return;
      const scroller = findScroller();
      const isDoc = scroller === document.documentElement || scroller === document.body;
      const rect = isDoc ? { top: 0, bottom: window.innerHeight } : scroller.getBoundingClientRect();
      const edge = 56;
      const y = st.clientY;
      let speed = 0;
      if (y < rect.top + edge) {
        speed = -((rect.top + edge - y) / edge) * 14;
      } else if (y > rect.bottom - edge) {
        const lastRow = upNextRef.current?.lastElementChild as HTMLElement | undefined;
        const canScrollQueueDown = !lastRow || lastRow.getBoundingClientRect().bottom > rect.bottom;
        if (canScrollQueueDown) speed = ((y - (rect.bottom - edge)) / edge) * 14;
      }
      if (speed !== 0) {
        const before = scroller.scrollTop;
        scroller.scrollTop = before + speed;
        const scrolled = scroller.scrollTop - before;
        if (scrolled !== 0) {
          const next = syncDrag({ ...st, startY: st.startY - scrolled }, y);
          dragRef.current = next;
          setDrag(next);
        }
      }
      raf = requestAnimationFrame(step);
    };
    raf = requestAnimationFrame(step);
    return () => cancelAnimationFrame(raf);
  }, [isDraggingActive]);

  const startDrag = (e: PointerEvent, t: Track, index: number) => {
    if (n < 2) return;
    e.preventDefault();
    (e.currentTarget as HTMLElement).setPointerCapture(e.pointerId);
    const row = (e.currentTarget as HTMLElement).closest('.swipe') as HTMLElement;
    const gap = 8;
    const st = { id: t.queueItemId, startY: e.clientY, clientY: e.clientY, dy: 0, from: index, order: [...queue], rowH: row.offsetHeight + gap };
    dragRef.current = st;
    setDrag(st);
    vibrate(15);
  };
  const moveDrag = (e: PointerEvent) => {
    const st = dragRef.current;
    if (!st) return;
    const next = syncDrag(st, e.clientY);
    dragRef.current = next;
    setDrag(next);
  };
  const endDrag = (cancel: boolean) => {
    const st = dragRef.current;
    dragRef.current = null;
    setDrag(null);
    if (!st || cancel) return;
    const to = st.order.findIndex((x) => x.queueItemId === st.id);
    if (to !== st.from) s.moveTrack(st.id, to);
  };

  const queueHead = (
    <div class="queue-head">
      <h2 class="t-title-m" style={{ margin: 0 }}>Up Next</h2>
      <span class="queue-head-right">
        <span class="t-label-s muted">{countLabel}</span>
        {n > 0 && <button class="text-btn press queue-save" onClick={() => setSavingQueue(true)} aria-label="Save queue as playlist"><Icon name="playlistAdd" />Save</button>}
        {hasSaved && <button class="text-btn press queue-save" onClick={onOpenSaved} aria-label="My playlists"><Icon name="library" />My playlists</button>}
      </span>
    </div>
  );

  return (
    <section class="queue" aria-label="Up Next">
      {n === 0 && sugg.length === 0 && !loadingSugg ? (
        <>
          {queueHead}
          <div class="empty t-body-s">
            Tap Search above to add your first song
            {hasSaved && (
              <button class="btn-secondary press empty-cta" onClick={onOpenSaved}><Icon name="library" />Load a saved playlist</button>
            )}
          </div>
        </>
      ) : (
        <div class="queue-list" ref={listRef}>
          <div class="queue-section" ref={upNextRef}>
            {queueHead}
            {display.map((t, i) => {
            const isCurrent = t.queueItemId === currentId;
            const isDragging = drag?.id === t.queueItemId;
            return (
              <div key={t.queueItemId} style={isDragging ? { transform: `translateY(${drag!.dy}px) scale(1.02)`, zIndex: 2, position: 'relative' } : { transition: drag ? 'transform 0.15s' : undefined }}>
                <SwipeLeft disabled={!!drag} onDelete={() => s.removeTrack(t.queueItemId)}>
                  <div
                    class={`row press ${isCurrent ? 'current' : ''} ${isDragging ? 'dragging' : ''}`}
                    role="button"
                    tabIndex={0}
                    aria-current={isCurrent ? 'true' : undefined}
                    onClick={() => { if (!drag) s.selectTrack(t.queueItemId); }}
                    onKeyDown={(e) => {
                      if (e.key === 'Enter') s.selectTrack(t.queueItemId);
                      if (e.key === 'Delete' || e.key === 'Backspace') s.removeTrack(t.queueItemId);
                      if (e.altKey && e.key === 'ArrowUp' && i > 0) s.moveTrack(t.queueItemId, i - 1);
                      if (e.altKey && e.key === 'ArrowDown' && i < n - 1) s.moveTrack(t.queueItemId, i + 1);
                    }}
                  >
                    <Thumb src={t.thumbnailUrl} videoId={t.videoId} />
                    <div class="row-text">
                      <div class="row-title t-body ellipsis">{t.title}</div>
                      <div class="t-label-s muted ellipsis">{t.artist} • {t.addedBy}</div>
                    </div>
                    <button
                      class={`heart-btn press ${s.isLiked(t.videoId) ? 'liked' : ''}`}
                      onClick={(e) => { e.stopPropagation(); s.toggleLike(t); }}
                      aria-label={s.isLiked(t.videoId) ? 'Remove from Liked Songs' : 'Save to Liked Songs'}
                      title={s.isLiked(t.videoId) ? 'Remove from Liked Songs' : 'Save to Liked Songs'}
                    >
                      <Icon name={s.isLiked(t.videoId) ? 'heart' : 'heartOutline'} />
                    </button>
                    <span class="t-label-s muted tnum">{formatDuration(t.durationMs)}</span>
                    {n > 1 && (
                      <span
                        class="drag-handle"
                        aria-label="Hold and drag to reorder (Alt+Arrow keys)"
                        onPointerDown={(e) => startDrag(e, t, i)}
                        onPointerMove={moveDrag}
                        onPointerUp={() => endDrag(false)}
                        onPointerCancel={() => endDrag(true)}
                        onClick={(e) => e.stopPropagation()}
                      >
                        <Icon name="drag" />
                      </span>
                    )}
                  </div>
                </SwipeLeft>
              </div>
            );
          })}
          </div>

          {showSugg && (
            <div class="queue-section">
              <div class="sugg-head">
                <div style={{ flex: 1, minWidth: 0, paddingRight: 8 }}>
                  <div class="t-title-s">Suggested</div>
                  <div class="t-label-s muted ellipsis">{auto ? 'Plays after queue • swipe left to remove' : 'Autoplay off • swipe left to remove'}</div>
                </div>
                <button class={`pill autoplay-pill press ${auto ? 'on' : ''}`} onClick={() => s.setAutoplay(!auto)} aria-label={auto ? 'Turn off autoplay' : 'Turn on autoplay'} aria-pressed={auto}>
                  <span style={{ fontSize: 13, display: 'flex' }}><Icon name="infinity" /></span>
                  {auto ? 'Autoplay ON' : 'Autoplay OFF'}
                </button>
              </div>
              {loadingSugg && sugg.length === 0 && (
                <div style={{ display: 'flex', alignItems: 'center', gap: 10, padding: '10px 0' }} class="t-body-s muted">
                  <span class="spinner" style={{ width: 16, height: 16, color: 'var(--accent)' }} /> Finding similar songs...
                </div>
              )}
              {sugg.map((t) => (
                <SwipeLeft key={`sugg-${t.videoId}`} disabled={!!drag} onDelete={() => s.dismissSuggestion(t)}>
                  <div class="row sugg press" role="button" tabIndex={0} onClick={() => s.promoteSuggestion(t, true)} onKeyDown={(e) => { if (e.key === 'Enter') s.promoteSuggestion(t, true); }}>
                    <Thumb src={t.thumbnailUrl} videoId={t.videoId} />
                    <div class="row-text">
                      <div class="row-title t-body ellipsis">{t.title}</div>
                      <div class="t-label-s muted ellipsis">{t.artist}</div>
                    </div>
                    {t.durationMs > 0 && <span class="t-label-s muted tnum">{formatDuration(t.durationMs)}</span>}
                    <button class="add-btn press" onClick={(e) => { e.stopPropagation(); s.playNextTrack(t); }} aria-label="Play next" title="Play next"><Icon name="playlistPlay" /></button>
                    <button class="add-btn press" onClick={(e) => { e.stopPropagation(); s.promoteSuggestion(t, false); }} aria-label="Add suggested song" title="Add to queue"><Icon name="add" /></button>
                    <button
                      class="row-remove press"
                      onClick={(e) => { e.stopPropagation(); s.dismissSuggestion(t); }}
                      aria-label={`Dismiss ${t.title}`}
                      title="Dismiss suggestion"
                    >
                      <Icon name="close" />
                    </button>
                  </div>
                </SwipeLeft>
              ))}
            </div>
          )}
        </div>
      )}
      {savingQueue && <SaveQueueDialog onClose={() => setSavingQueue(false)} />}
    </section>
  );
}
