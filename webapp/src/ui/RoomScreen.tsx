import { useEffect, useRef, useState } from 'preact/hooks';
import * as s from '../store';
import { buildShareInviteUrl } from '../lib/links';
import { Icon } from './icons';
import { Dialog, ThemeDialog } from './common';
import { PlayerStage } from './Player';
import { FullScreenLyrics, InlineLyrics } from './Lyrics';
import { SearchOverlay, SearchPill } from './Search';
import { UpNext } from './Queue';

function TopBar({ onShare, onRename, onTheme, onSleep }: { onShare: () => void; onRename: () => void; onTheme: () => void; onSleep: () => void }) {
  const conn = s.connection.value;
  const name = s.displayName.value;
  const isHost = s.isRoomHost.value;
  const isPublic = !!s.room.value?.isPublic;
  const sleepActive = s.sleepMode.value !== 'off';
  const [dot, text] =
    conn === 'CONNECTING' ? ['var(--amber)', name || 'Connecting'] :
    conn === 'DISCONNECTED' ? ['var(--rose)', name || 'Offline'] :
    s.clockSynced.value ? ['var(--mint)', name] : ['var(--amber)', name];
  return (
    <header class="topbar">
      <div class="topbar-left">
        <button class="pill room-pill press" onClick={onShare} aria-label={`Share room ${s.roomCode.value}`}>
          {s.roomCode.value}
          <span style={{ fontSize: 14, color: 'var(--muted)', display: 'flex' }}><Icon name="share" /></span>
        </button>
        {isHost ? (
          <button
            class={`pill visibility-pill press t-label-s ${isPublic ? 'public' : ''}`}
            onClick={() => s.toggleRoomPublic()}
            aria-label={isPublic ? 'Make room private' : 'Make room public'}
            title={isPublic ? 'Public room · tap to make private' : 'Private room · tap to make public'}
          >
            <Icon name={isPublic ? 'globe' : 'lock'} />
            <span>{isPublic ? 'Public' : 'Private'}</span>
          </button>
        ) : isPublic ? (
          <span class="pill visibility-pill public readonly t-label-s" title="Public room">
            <Icon name="globe" />
            <span>Public</span>
          </span>
        ) : null}
      </div>
      <div class="topbar-right">
        <button class="pill me-pill press t-label-s" onClick={onRename} aria-label="Change your name">
          <span class="dot" style={{ background: dot }} />
          <span class="ellipsis">{text}</span>
        </button>
        <button
          class="circle-btn press"
          style={{ padding: 8, fontSize: 16, color: sleepActive ? 'var(--accent-soft)' : undefined, borderColor: sleepActive ? 'var(--accent-45)' : undefined }}
          onClick={onSleep}
          aria-label="Sleep timer"
          title="Sleep timer"
        >
          <Icon name="timer" />
        </button>
        <button
          class="circle-btn press"
          style={{ padding: 8, fontSize: 16 }}
          onClick={onTheme}
          aria-label="Appearance and theme"
          title="Theme"
        >
          <Icon name="palette" />
        </button>
        <button class="circle-btn press" style={{ padding: 8, fontSize: 16 }} onClick={() => s.leaveRoom()} aria-label="Leave room">
          <Icon name="exit" />
        </button>
      </div>
    </header>
  );
}

function Listeners() {
  const r = s.room.value;
  const activeId = s.track.value?.queueItemId;
  const others = (r?.members ?? []).filter((m) => m.clientId !== s.clientId);
  const notice = s.audioError.value ?? s.connectionError.value ?? s.seekingNotice.value;
  const noticeIsError = !!(s.audioError.value || s.connectionError.value);
  return (
    <div class="listeners">
      {others.length ? (
        <div class="member-row" aria-label="Listeners">
          {others.map((m) => {
            const ready = !activeId || m.readyForItemId === activeId;
            return (
              <span key={m.clientId} class="pill member t-label-s" title={ready ? 'In sync' : 'Loading'}>
                <span class="dot" style={{ background: ready ? 'var(--mint)' : 'var(--amber)' }} />
                {m.name}
              </span>
            );
          })}
        </div>
      ) : (
        <div class="t-label-s muted">Only you here • share {s.roomCode.value}</div>
      )}
      {notice && <div class="t-label-s ellipsis" style={{ color: noticeIsError ? 'var(--rose)' : 'var(--muted)' }} role={noticeIsError ? 'alert' : undefined}>{notice}</div>}
    </div>
  );
}

function ShareDialog({ onClose }: { onClose: () => void }) {
  const code = s.roomCode.value;
  const url = buildShareInviteUrl(s.roomServer.value || s.serverUrl.value, code);
  const share = async () => {
    onClose();
    const data = { title: `Join JamWave room ${code}`, text: `Join my JamWave room (${code}):`, url };
    try {
      if (navigator.share) { await navigator.share(data); return; }
    } catch (err) {
      if ((err as DOMException).name === 'AbortError') return;
    }
    try { await navigator.clipboard.writeText(url); s.showToast('Copied invite link'); } catch { s.showToast(url, undefined, 6000); }
  };
  const copyCode = async () => {
    onClose();
    try { await navigator.clipboard.writeText(code); s.showToast(`Copied room code ${code}`); } catch { s.showToast(`Room code ${code}`); }
  };
  return (
    <Dialog onClose={onClose} label="Invite friends">
      <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center' }}>
        <h2 class="t-title-m" style={{ margin: 0 }}>Invite friends</h2>
        <button class="press" style={{ fontSize: 20, color: 'var(--muted)', display: 'flex' }} onClick={onClose} aria-label="Close"><Icon name="close" /></button>
      </div>
      <div class="code-box">
        <div class="t-title-l" style={{ fontWeight: 700, letterSpacing: 2.5, color: 'var(--accent-soft)' }}>{code}</div>
        <div class="t-label-s muted ellipsis">{url}</div>
      </div>
      <button class="btn-primary press" style={{ height: 48, borderRadius: 14 }} onClick={share}>
        <span style={{ fontSize: 18, display: 'flex' }}><Icon name="share" /></span>Share link
      </button>
      <button class="btn-secondary press" onClick={copyCode}>
        <span style={{ fontSize: 16, display: 'flex' }}><Icon name="copy" /></span>Copy code
      </button>
    </Dialog>
  );
}

function RenameDialog({ onClose }: { onClose: () => void }) {
  const [value, setValue] = useState(s.displayName.value);
  const inputRef = useRef<HTMLInputElement>(null);
  useEffect(() => { inputRef.current?.focus(); inputRef.current?.select(); }, []);
  const save = () => {
    const clean = value.trim().slice(0, 32);
    const changed = !!clean && clean !== s.displayName.value;
    if (changed) s.renameInRoom(clean);
    onClose();
    if (changed) s.showToast(`Renamed to ${clean}`);
  };
  return (
    <Dialog onClose={onClose} label="Change your name">
      <h2 class="t-title-m" style={{ margin: 0 }}>Change your name</h2>
      <input
        ref={inputRef}
        class="input"
        style={{ borderRadius: 14, padding: 14 }}
        placeholder="Enter your name"
        value={value}
        maxLength={32}
        autocapitalize="words"
        enterkeyhint="done"
        onInput={(e) => setValue(e.currentTarget.value)}
        onKeyDown={(e) => { if (e.key === 'Enter' && value.trim()) save(); }}
      />
      <div class="dialog-actions">
        <button class="text-btn press muted" onClick={onClose}>Cancel</button>
        <button class="text-btn press" style={{ color: 'var(--mint)', fontWeight: 600 }} disabled={!value.trim()} onClick={save}>Save</button>
      </div>
    </Dialog>
  );
}

function SleepDialog({ onClose }: { onClose: () => void }) {
  const mode = s.sleepMode.value;
  const remainingMin = typeof mode === 'number' ? Math.max(1, Math.ceil((mode - Date.now()) / 60_000)) : null;
  const options: { label: string; value: 'off' | 'track' | 15 | 30 | 60; active: boolean }[] = [
    { label: 'Off', value: 'off', active: mode === 'off' },
    { label: '15 min', value: 15, active: false },
    { label: '30 min', value: 30, active: false },
    { label: '60 min', value: 60, active: false },
    { label: 'After current track', value: 'track', active: mode === 'track' },
  ];
  return (
    <Dialog label="Sleep timer" onClose={onClose}>
      <h2 class="t-title-m" style={{ margin: 0 }}>Sleep timer</h2>
      {remainingMin !== null && (
        <div class="t-body-s" style={{ color: 'var(--accent-soft)' }}>Leaving room in ~{remainingMin} min</div>
      )}
      {mode === 'track' && (
        <div class="t-body-s" style={{ color: 'var(--accent-soft)' }}>Leaving after this track finishes</div>
      )}
      <div class="sleep-grid">
        {options.map((o) => (
          <button
            key={String(o.value)}
            class={`btn-secondary press ${o.active ? 'active-opt' : ''}`}
            style={{ height: 42, fontSize: 14, justifyContent: 'flex-start', padding: '0 14px' }}
            onClick={() => { s.setSleepTimer(o.value); onClose(); }}
          >
            {o.label}
          </button>
        ))}
      </div>
    </Dialog>
  );
}

export function RoomScreen() {
  const [searchOpen, setSearchOpen] = useState(false);
  const [lyricsVisible, setLyricsVisible] = useState(true);
  const [lyricsFull, setLyricsFull] = useState(false);
  const [dialog, setDialog] = useState<'share' | 'rename' | 'theme' | 'sleep' | null>(null);
  const t = s.track.value;

  useEffect(() => {
    s.lyricsWanted.value = lyricsVisible || lyricsFull;
    if (!t) setLyricsFull(false);
    s.ensureLyricsIfWanted();
  }, [lyricsVisible, lyricsFull, t?.queueItemId]);

  // Keyboard shortcuts on desktop: space = play/pause, "/" = search.
  useEffect(() => {
    const onKey = (e: KeyboardEvent) => {
      const el = e.target as HTMLElement;
      if (searchOpen || dialog || el.closest('input, textarea, [role="slider"]')) return;
      if (e.key === '/') { e.preventDefault(); setSearchOpen(true); }
      if (e.key === ' ' && !el.closest('button, [role="button"]')) { e.preventDefault(); s.togglePlayPause(); }
    };
    document.addEventListener('keydown', onKey);
    return () => document.removeEventListener('keydown', onKey);
  }, [searchOpen, dialog]);

  return (
    <main class="room">
      <div class="room-grid">
        <TopBar onShare={() => setDialog('share')} onRename={() => setDialog('rename')} onTheme={() => setDialog('theme')} onSleep={() => setDialog('sleep')} />
        <Listeners />
        <div class="room-col left">
          <PlayerStage lyricsVisible={lyricsVisible} onToggleLyrics={() => setLyricsVisible(!lyricsVisible)} />
          {lyricsVisible && t && <InlineLyrics onExpand={() => setLyricsFull(true)} onClose={() => setLyricsVisible(false)} />}
        </div>
        <div class="room-col">
          <SearchPill onOpen={() => { if (s.searchTab.value === 'saved') s.setSearchTab('songs'); setSearchOpen(true); }} />
          <UpNext onOpenSaved={() => { s.setSearchTab('saved'); setSearchOpen(true); }} />
        </div>
      </div>
      {lyricsFull && t && <FullScreenLyrics onClose={() => setLyricsFull(false)} />}
      {searchOpen && <SearchOverlay onClose={() => setSearchOpen(false)} />}
      {dialog === 'share' && <ShareDialog onClose={() => setDialog(null)} />}
      {dialog === 'rename' && <RenameDialog onClose={() => setDialog(null)} />}
      {dialog === 'theme' && <ThemeDialog onClose={() => setDialog(null)} />}
      {dialog === 'sleep' && <SleepDialog onClose={() => setDialog(null)} />}
    </main>
  );
}
