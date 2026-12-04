import { useEffect, useRef, useState } from 'preact/hooks';
import * as s from '../store';
import type { TrackInput } from '../lib/protocol';
import { Icon } from './icons';
import { Thumb, formatDuration, useEscape } from './common';
import { PastedPlaylist, PlaylistResults, SavedPlaylists } from './Playlists';

export function SearchPill({ onOpen }: { onOpen: () => void }) {
  const q = s.searchQuery.value;
  return (
    <button class="search-pill press" onClick={onOpen} aria-label="Open search">
      <Icon name="search" />
      <span class={`t-body ellipsis ${q.trim() ? '' : 'muted'}`} style={{ flex: 1 }}>{q.trim() ? q : 'Search any song, artist...'}</span>
      <kbd class="kbd-hint" aria-hidden="true">/</kbd>
    </button>
  );
}

export function SearchOverlay({ onClose }: { onClose: () => void }) {
  const inputRef = useRef<HTMLInputElement>(null);
  const [queued, setQueued] = useState<Set<string>>(new Set());
  const query = s.searchQuery.value;
  const tab = s.searchTab.value;
  const preview = s.playlistPreview.value;
  const results = s.searchResults.value;
  const searching = s.isSearching.value;
  const error = s.searchError.value;
  const t = s.track.value;
  const playing = s.room.value?.status === 'PLAYING';
  useEscape(true, onClose);
  useEffect(() => { inputRef.current?.focus(); }, []);

  const playNow = (track: TrackInput) => {
    s.addTrack(track, true);
    s.searchSongs('', true);
    inputRef.current?.blur();
    onClose();
  };

  const finish = () => {
    s.searchSongs('', true);
    inputRef.current?.blur();
    onClose();
  };

  let body;
  if (preview) body = <PastedPlaylist onDone={finish} />;
  else if (tab === 'saved') body = <SavedPlaylists filter={query} onDone={finish} />;
  else if (tab === 'playlists') body = <PlaylistResults />;
  else if (query.trim().length < 2) body = <div class="lyrics-center t-body-s">Type at least 2 characters to search, or paste a YouTube playlist link</div>;
  else if (error) body = <div class="t-body-s" style={{ color: 'var(--rose)', paddingTop: 8 }} role="alert">{error}</div>;
  else if (!results.length && searching) body = <div class="lyrics-center"><span class="spinner" style={{ width: 40, height: 40, borderWidth: 2.5, color: 'var(--accent)' }} /></div>;
  else if (!results.length) body = <div class="lyrics-center t-body-s">Searching or no matches yet</div>;
  else body = results.map((r) => {
    const done = queued.has(r.videoId);
    return (
      <div key={r.videoId} class="result press" role="button" tabIndex={0} onClick={() => playNow(r)} onKeyDown={(e) => { if (e.key === 'Enter') playNow(r); }}>
        <Thumb src={r.thumbnailUrl} videoId={r.videoId} />
        <div class="row-text">
          <div class="t-body ellipsis">{r.title}</div>
          <div class="t-label-s muted ellipsis">{r.artist} • {formatDuration(r.durationMs)}</div>
        </div>
        <button
          class="res-btn queue press"
          onClick={(e) => { e.stopPropagation(); setQueued(new Set([...queued, r.videoId])); s.playNextTrack(r); }}
          aria-label="Play next"
          title="Play next"
        >
          <Icon name="playlistPlay" />
        </button>
        <button
          class={`res-btn queue press ${done ? 'done' : ''}`}
          onClick={(e) => { e.stopPropagation(); setQueued(new Set([...queued, r.videoId])); s.addTrack(r, false); }}
          aria-label="Add to queue"
          title="Add to queue"
        >
          <Icon name={done ? 'check' : 'add'} />
        </button>
        <button class="res-btn play press" onClick={(e) => { e.stopPropagation(); playNow(r); }} aria-label="Play now"><Icon name="play" /></button>
      </div>
    );
  });

  return (
    <div class="overlay" role="dialog" aria-modal="true" aria-label="Search">
      <div class="overlay-inner">
        <div class="search-top">
          <button class="circle-btn press" style={{ padding: 11, fontSize: 20, color: 'var(--text)' }} onClick={onClose} aria-label="Back to room"><Icon name="arrowBack" /></button>
          <div class="search-field">
            <Icon name="search" />
            <input
              ref={inputRef}
              type="search"
              placeholder={tab === 'saved' ? 'Filter saved playlists' : tab === 'playlists' ? 'Search playlists, or paste a link' : 'Search songs, or paste a playlist link'}
              value={query}
              enterkeyhint="search"
              autocomplete="off"
              aria-label="Search songs"
              onInput={(e) => s.searchSongs(e.currentTarget.value)}
              onKeyDown={(e) => { if (e.key === 'Enter') { e.currentTarget.blur(); s.searchSongs(query, true); } }}
            />
            <span style={{ width: 28, height: 28, flex: 'none' }}>
              {query && <button class="clear-btn press" onClick={() => { s.searchSongs('', true); inputRef.current?.focus(); }} aria-label="Clear search"><Icon name="close" /></button>}
            </span>
          </div>
        </div>
        <div class="filters">
          <div style={{ display: 'flex', gap: 8 }} role="tablist">
            {(['songs', 'videos', 'playlists', 'saved'] as const).map((f) => {
              const on = (!preview || preview.fromResults) && tab === f;
              return (
                <button key={f} role="tab" aria-selected={on} class={`pill tab press ${on ? 'on' : ''}`}
                  onClick={() => { if (preview && !preview.fromResults) s.searchSongs('', true); s.setSearchTab(f); }}>
                  {f === 'songs' ? 'Songs' : f === 'videos' ? 'Videos' : f === 'playlists' ? 'Playlists' : 'Saved'}
                </button>
              );
            })}
          </div>
          <span class="t-label-s muted filters-hint">{preview && !preview.fromResults ? 'Playlist link' : tab === 'songs' ? 'Official audio tracks' : tab === 'videos' ? 'Music videos & mixes' : tab === 'playlists' ? 'From YouTube' : 'On this device'}</span>
        </div>
        {(searching || (preview && !preview.data && !preview.error)) && <div class="progress" />}
        <div class="results">{body}</div>
        {t && (
          <div class="mini press" role="button" tabIndex={0} onClick={onClose} onKeyDown={(e) => { if (e.key === 'Enter') onClose(); }}>
            <Thumb src={t.thumbnailUrl} videoId={t.videoId} />
            <div class="row-text">
              <div class="t-body-s ellipsis" style={{ fontWeight: 600 }}>{t.title}</div>
              <div class="t-label-s muted ellipsis">{t.artist}</div>
            </div>
            <button class="mini-play press" onClick={(e) => { e.stopPropagation(); s.togglePlayPause(); }} aria-label="Play or Pause"><Icon name={playing ? 'pause' : 'play'} /></button>
          </div>
        )}
      </div>
    </div>
  );
}
