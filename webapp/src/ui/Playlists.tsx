import { useEffect, useRef, useState } from 'preact/hooks';
import type { ComponentChildren } from 'preact';
import * as s from '../store';
import type { TrackInput } from '../lib/protocol';
import { MAX_IMPORT_TRACKS, MAX_NAME_LENGTH, type SavedPlaylist } from '../lib/playlists';
import { Icon } from './icons';
import { Dialog, Thumb, formatDuration } from './common';

function totalDuration(tracks: TrackInput[]): string {
  const min = Math.round(tracks.reduce((a, t) => a + (t.durationMs || 0), 0) / 60000);
  return min >= 60 ? `${Math.floor(min / 60)} h ${min % 60} min` : `${min} min`;
}

/** Preview of a playlist with the three ways to put it in the room. */
export function PlaylistCard({
  title, subtitle, thumbnailUrl, tracks, note, onAdd, children,
}: {
  title: string;
  subtitle: string;
  thumbnailUrl: string;
  tracks: TrackInput[];
  note?: string;
  onAdd: (mode: s.AddMode) => void;
  children?: ComponentChildren;
}) {
  const first = tracks[0];
  return (
    <div class="pl-card">
      <div class="pl-head">
        <div class="pl-cover"><Thumb src={thumbnailUrl} videoId={first?.videoId} /></div>
        <div class="row-text">
          <div class="t-title-s pl-title">{title}</div>
          <div class="t-label-s muted ellipsis">{subtitle}</div>
          <div class="t-label-s muted">{tracks.length} tracks • {totalDuration(tracks)}{note ? ` • ${note}` : ''}</div>
        </div>
      </div>
      <div class="pl-actions">
        <button class="btn-primary press pl-btn" onClick={() => onAdd('all')} disabled={!tracks.length}><Icon name="add" />Add all</button>
        <button class="btn-secondary press pl-btn" onClick={() => onAdd('shuffle')} disabled={!tracks.length}><Icon name="shuffle" />Shuffle in</button>
        <button class="btn-secondary press pl-btn" onClick={() => onAdd('next')} disabled={!tracks.length}><Icon name="next" />Play next</button>
      </div>
      {children}
      <div class="pl-tracks">
        {tracks.slice(0, 5).map((t, i) => (
          <div key={`${t.videoId}-${i}`} class="pl-track">
            <span class="t-label-s muted pl-num">{i + 1}</span>
            <div class="row-text">
              <div class="t-body-s ellipsis">{t.title}</div>
              <div class="t-label-s muted ellipsis">{t.artist} • {formatDuration(t.durationMs)}</div>
            </div>
          </div>
        ))}
        {tracks.length > 5 && <div class="t-label-s muted pl-more">+ {tracks.length - 5} more</div>}
      </div>
    </div>
  );
}

const addedToast = (n: number, of: number, mode: s.AddMode) => {
  const count = n < of ? `first ${n}` : `${n}`;
  return mode === 'next' ? `Playing ${count} tracks next` : mode === 'shuffle' ? `Shuffled ${count} tracks into the queue` : `Added ${count} tracks`;
};

/** Adds to the room; toasts the result and closes only when the send went through. */
function addToRoom(tracks: TrackInput[], label: string, mode: s.AddMode, onDone: () => void): void {
  const sent = s.addPlaylistToRoom(tracks, label, mode);
  if (!sent) { s.showToast('Not connected, try again'); return; }
  s.showToast(addedToast(sent, tracks.length, mode));
  onDone();
}

/** A pasted YouTube link: loading, error, or its preview with Save. */
export function PastedPlaylist({ onDone }: { onDone: () => void }) {
  const p = s.playlistPreview.value;
  if (!p) return null;
  if (p.error) {
    return (
      <>
        {p.fromResults && <button class="text-btn press muted pl-back" onClick={() => s.closePlaylistPreview()}><Icon name="arrowBack" />Back to results</button>}
        <div class="t-body-s" style={{ color: 'var(--rose)', paddingTop: 8 }} role="alert">{p.error}</div>
      </>
    );
  }
  if (!p.data) {
    return (
      <div class="lyrics-center" style={{ height: 'auto', paddingTop: 40 }}>
        <span class="spinner" style={{ width: 36, height: 36, borderWidth: 2.5, color: 'var(--accent)' }} />
        <div class="t-body-s" style={{ marginTop: 12 }}>Opening playlist…</div>
      </div>
    );
  }
  const d = p.data;
  const saved = s.isPlaylistSaved(p.link);
  const back = p.fromResults && <button class="text-btn press muted pl-back" onClick={() => s.closePlaylistPreview()}><Icon name="arrowBack" />Back to results</button>;
  const note = d.truncated || d.tracks.length > MAX_IMPORT_TRACKS ? `first ${MAX_IMPORT_TRACKS}` : d.total > d.tracks.length ? `${d.total - d.tracks.length} unavailable` : undefined;
  return (
    <>
    {back}
    <PlaylistCard
      title={d.title}
      subtitle={d.author ? `YouTube playlist • ${d.author}` : 'YouTube playlist'}
      thumbnailUrl={d.thumbnailUrl}
      tracks={d.tracks}
      note={note}
      onAdd={(mode) => addToRoom(d.tracks, d.title, mode, onDone)}
    >
      <button class="text-btn press pl-save" onClick={() => s.savePlaylist(d.title, d.tracks, p.link)}>
        <Icon name={saved ? 'check' : 'playlistAdd'} />{saved ? 'Saved (tap to update)' : 'Save to Saved playlists'}
      </button>
    </PlaylistCard>
    </>
  );
}

const LIKED_PLAYLIST_ID = '__liked__';

/** The Playlists tab: Liked Songs pinned first + saved playlists, filtered by the search text. */
export function SavedPlaylists({ filter, onDone }: { filter: string; onDone: () => void }) {
  const list = s.savedPlaylists.value;
  const liked = s.likedSongs.value;
  const [openId, setOpenId] = useState<string | null>(null);
  const [renaming, setRenaming] = useState<SavedPlaylist | null>(null);
  const [confirmDelete, setConfirmDelete] = useState<SavedPlaylist | null>(null);
  const q = filter.trim().toLowerCase();
  const showLiked = liked.length > 0 && (!q || 'liked songs'.includes(q) || liked.some((t) => t.title.toLowerCase().includes(q) || t.artist.toLowerCase().includes(q)));
  const shown = q ? list.filter((p) => p.name.toLowerCase().includes(q)) : list;
  const open = list.find((p) => p.id === openId) ?? null;

  if (!list.length && !liked.length) {
    return (
      <div class="empty t-body-s" style={{ padding: '40px 16px' }}>
        No liked songs or saved playlists yet. Tap the heart on any song, paste a YouTube playlist link, or save the queue from Up Next.
      </div>
    );
  }
  return (
    <>
      {openId === LIKED_PLAYLIST_ID && liked.length > 0 ? (
        <>
          <button class="text-btn press muted pl-back" onClick={() => setOpenId(null)}><Icon name="arrowBack" />All playlists</button>
          <div class="pl-card">
            <div class="pl-head">
              <div class="pl-cover liked-cover"><Icon name="heart" /></div>
              <div class="row-text">
                <div class="t-title-s pl-title">Liked Songs</div>
                <div class="t-label-s muted ellipsis">Saved on this device</div>
                <div class="t-label-s muted">{liked.length} {liked.length === 1 ? 'track' : 'tracks'} • {totalDuration(liked)}</div>
              </div>
            </div>
            <div class="pl-actions">
              <button class="btn-primary press pl-btn" onClick={() => addToRoom(liked, 'Liked Songs', 'all', onDone)}><Icon name="add" />Add all</button>
              <button class="btn-secondary press pl-btn" onClick={() => addToRoom(liked, 'Liked Songs', 'shuffle', onDone)}><Icon name="shuffle" />Shuffle in</button>
              <button class="btn-secondary press pl-btn" onClick={() => addToRoom(liked, 'Liked Songs', 'next', onDone)}><Icon name="next" />Play next</button>
            </div>
            <div class="pl-tracks">
              {liked.map((t) => (
                <div key={t.videoId} class="result press" role="button" tabIndex={0} onClick={() => { s.addTrack(t, true); onDone(); }} onKeyDown={(e) => { if (e.key === 'Enter') { s.addTrack(t, true); onDone(); } }}>
                  <Thumb src={t.thumbnailUrl} videoId={t.videoId} />
                  <div class="row-text">
                    <div class="t-body-s ellipsis">{t.title}</div>
                    <div class="t-label-s muted ellipsis">{t.artist}{t.durationMs > 0 ? ` • ${formatDuration(t.durationMs)}` : ''}</div>
                  </div>
                  <button class="heart-btn liked press" onClick={(e) => { e.stopPropagation(); s.toggleLike(t); if (liked.length <= 1) setOpenId(null); }} aria-label="Remove from Liked Songs" title="Unlike"><Icon name="heart" /></button>
                  <button class="add-btn press" onClick={(e) => { e.stopPropagation(); s.playNextTrack(t); }} aria-label="Play next" title="Play next"><Icon name="playlistPlay" /></button>
                  <button class="add-btn press" onClick={(e) => { e.stopPropagation(); s.addTrack(t, false); }} aria-label="Add to queue" title="Add to queue"><Icon name="add" /></button>
                </div>
              ))}
            </div>
          </div>
        </>
      ) : open ? (
        <>
          <button class="text-btn press muted pl-back" onClick={() => setOpenId(null)}><Icon name="arrowBack" />All playlists</button>
          <PlaylistCard
            title={open.name}
            subtitle="Saved on this device"
            thumbnailUrl={open.tracks[0]?.thumbnailUrl ?? ''}
            tracks={open.tracks}
            note={open.tracks.length > MAX_IMPORT_TRACKS ? `first ${MAX_IMPORT_TRACKS}` : undefined}
            onAdd={(mode) => addToRoom(open.tracks, open.name, mode, onDone)}
          >
            <div class="pl-manage">
              <button class="text-btn press" onClick={() => setRenaming(open)}><Icon name="edit" />Rename</button>
              <button class="text-btn press" style={{ color: 'var(--rose)' }} onClick={() => setConfirmDelete(open)}><Icon name="delete" />Delete</button>
            </div>
          </PlaylistCard>
        </>
      ) : (showLiked || shown.length > 0) ? (
        <>
          {showLiked && (
            <div class="result press" role="button" tabIndex={0} onClick={() => setOpenId(LIKED_PLAYLIST_ID)} onKeyDown={(e) => { if (e.key === 'Enter') setOpenId(LIKED_PLAYLIST_ID); }}>
              <div class="thumb liked-cover"><Icon name="heart" /></div>
              <div class="row-text">
                <div class="t-body ellipsis">Liked Songs</div>
                <div class="t-label-s muted ellipsis">{liked.length} {liked.length === 1 ? 'track' : 'tracks'} • {totalDuration(liked)}</div>
              </div>
              <span class="muted" style={{ fontSize: 18, display: 'flex' }}><Icon name="arrowForward" /></span>
            </div>
          )}
          {shown.map((p) => (
            <div key={p.id} class="result press" role="button" tabIndex={0} onClick={() => setOpenId(p.id)} onKeyDown={(e) => { if (e.key === 'Enter') setOpenId(p.id); }}>
              <Thumb src={p.tracks[0]?.thumbnailUrl ?? ''} videoId={p.tracks[0]?.videoId} />
              <div class="row-text">
                <div class="t-body ellipsis">{p.name}</div>
                <div class="t-label-s muted ellipsis">{p.tracks.length} tracks • {totalDuration(p.tracks)}</div>
              </div>
              <span class="muted" style={{ fontSize: 18, display: 'flex' }}><Icon name="arrowForward" /></span>
            </div>
          ))}
        </>
      ) : (
        <div class="empty t-body-s">No saved playlist matches "{filter.trim()}"</div>
      )}
      {renaming && (
        <NameDialog
          title="Rename playlist"
          initial={renaming.name}
          confirm="Save"
          onClose={() => setRenaming(null)}
          onConfirm={(name) => { s.renamePlaylist(renaming.id, name); setRenaming(null); }}
        />
      )}
      {confirmDelete && (
        <Dialog onClose={() => setConfirmDelete(null)} label="Delete playlist">
          <h2 class="t-title-m" style={{ margin: 0 }}>Delete "{confirmDelete.name}"?</h2>
          <div class="t-body-s muted">It's only saved on this device, so it can't be recovered.</div>
          <div class="dialog-actions">
            <button class="text-btn press muted" onClick={() => setConfirmDelete(null)}>Cancel</button>
            <button class="text-btn press" style={{ color: 'var(--rose)', fontWeight: 600 }} onClick={() => { s.deletePlaylist(confirmDelete.id); setConfirmDelete(null); setOpenId(null); }}>Delete</button>
          </div>
        </Dialog>
      )}
    </>
  );
}

/** Small dialog asking for a playlist name. */
export function NameDialog({ title, initial, confirm, onClose, onConfirm }: {
  title: string; initial: string; confirm: string; onClose: () => void; onConfirm: (name: string) => void;
}) {
  const [value, setValue] = useState(initial);
  const inputRef = useRef<HTMLInputElement>(null);
  useEffect(() => { inputRef.current?.focus(); inputRef.current?.select(); }, []);
  const ok = () => { if (value.trim()) onConfirm(value); };
  return (
    <Dialog onClose={onClose} label={title}>
      <h2 class="t-title-m" style={{ margin: 0 }}>{title}</h2>
      <input
        ref={inputRef}
        class="input"
        style={{ borderRadius: 14, padding: 14 }}
        placeholder="Playlist name"
        value={value}
        maxLength={MAX_NAME_LENGTH}
        enterkeyhint="done"
        onInput={(e) => setValue(e.currentTarget.value)}
        onKeyDown={(e) => { if (e.key === 'Enter') ok(); }}
      />
      <div class="dialog-actions">
        <button class="text-btn press muted" onClick={onClose}>Cancel</button>
        <button class="text-btn press" style={{ color: 'var(--mint)', fontWeight: 600 }} disabled={!value.trim()} onClick={ok}>{confirm}</button>
      </div>
    </Dialog>
  );
}

/** "Save queue as playlist" from Up Next. */
export function SaveQueueDialog({ onClose }: { onClose: () => void }) {
  const code = s.roomCode.value;
  const date = new Date().toLocaleDateString(undefined, { day: 'numeric', month: 'short' });
  return (
    <NameDialog
      title="Save queue as playlist"
      initial={`Room ${code} · ${date}`}
      confirm="Save"
      onClose={onClose}
      onConfirm={(name) => { if (s.saveQueueAsPlaylist(name)) onClose(); }}
    />
  );
}

/** The Playlists tab: YouTube playlist search results. */
export function PlaylistResults() {
  const q = s.searchQuery.value.trim();
  const results = s.playlistResults.value;
  const error = s.searchError.value;
  if (q.length < 2) return <div class="lyrics-center t-body-s">Search YouTube for playlists, or paste a playlist link</div>;
  if (error) return <div class="t-body-s" style={{ color: 'var(--rose)', paddingTop: 8 }} role="alert">{error}</div>;
  if (!results.length && s.isSearching.value) return <div class="lyrics-center"><span class="spinner" style={{ width: 40, height: 40, borderWidth: 2.5, color: 'var(--accent)' }} /></div>;
  if (!results.length) return <div class="lyrics-center t-body-s">No playlists found</div>;
  return (
    <>
      {results.map((r) => (
        <div key={r.id} class="result press" role="button" tabIndex={0} onClick={() => s.openPlaylistResult(r)} onKeyDown={(e) => { if (e.key === 'Enter') s.openPlaylistResult(r); }}>
          <Thumb src={r.thumbnailUrl} />
          <div class="row-text">
            <div class="t-body ellipsis">{r.title}</div>
            <div class="t-label-s muted ellipsis">{[r.author, r.trackCount ? `${r.trackCount} tracks` : ''].filter(Boolean).join(' • ') || 'YouTube playlist'}</div>
          </div>
          <span class="muted" style={{ fontSize: 18, display: 'flex' }}><Icon name="arrowForward" /></span>
        </div>
      ))}
    </>
  );
}
