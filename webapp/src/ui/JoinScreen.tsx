import { useEffect, useState } from 'preact/hooks';
import * as s from '../store';
import { DEFAULT_SERVER_URL, safeThumbnailUrl, sameServer, serverHost } from '../lib/links';
import { Icon } from './icons';
import { ThemeDialog } from './common';

const isAndroid = typeof navigator !== 'undefined' && /Android/i.test(navigator.userAgent);

export function JoinScreen() {
  const savedName = s.displayName.value;
  const invite = s.pendingInvite.value;
  const [editingName, setEditingName] = useState(!savedName.trim());
  const [nameInput, setNameInput] = useState(savedName);
  const [code, setCode] = useState(invite?.roomCode ?? '');
  const [showServer, setShowServer] = useState(false);
  const [themeOpen, setThemeOpen] = useState(false);
  const joining = s.isJoining.value;
  const joinError = s.joinError.value;
  const saved = s.savedRoom();
  const publicRooms = s.publicRooms.value;
  const myRooms = s.myRooms.value;
  const roomsLoading = s.roomsLoading.value;
  // Re-render when the saved room goes stale so the Rejoin banner disappears on its own.
  const [, setTick] = useState(0);
  useEffect(() => {
    if (!saved) return;
    const t = setTimeout(() => setTick((n) => n + 1), Math.max(0, saved.expiresAt - Date.now()) + 50);
    return () => clearTimeout(t);
  }, [saved?.expiresAt]);
  useEffect(() => {
    if (!editingName) void s.refreshLobbyRooms();
  }, [editingName, s.serverUrl.value]);

  const commitName = () => {
    if (!nameInput.trim()) return;
    s.saveDisplayName(nameInput);
    setEditingName(false);
    // Invite flow: after naming yourself, go straight into the room (this tap unlocks audio).
    if (invite) s.joinRoom(invite.roomCode);
  };
  const canJoin = !!code.trim() && !joining;
  // An invite for a room on another server says so, so joining it is a visible choice.
  const inviteHost = invite?.serverUrl && !sameServer(invite.serverUrl, s.serverUrl.value) ? serverHost(invite.serverUrl) : null;
  const cancelInvite = () => { s.pendingInvite.value = null; setCode(''); };

  return (
    <div class="join-wrap">
    <main class="join">
      <header class="brand">
        <div class="brand-left">
          <img class="logo" src="/favicon.svg" alt="JamWave" width={46} height={46} />
          <div>
            <h1 class="t-headline" style={{ margin: 0 }}>JamWave</h1>
            {savedName.trim()
              ? <div class="t-body-s" style={{ color: 'var(--mint)' }}>Hi, {savedName}</div>
              : <div class="t-body-s muted">Listen in sync, anywhere</div>}
          </div>
        </div>
        <div style={{ display: 'flex', alignItems: 'center', gap: 8 }}>
          <button
            class="circle-btn press"
            style={{ padding: 10, fontSize: 16 }}
            onClick={() => setThemeOpen(true)}
            aria-label="Appearance and theme"
            title="Theme"
          >
            <Icon name="palette" />
          </button>
          {savedName.trim() && !editingName && (
            <button class="circle-btn press" style={{ padding: 10, fontSize: 16 }} onClick={() => { setNameInput(savedName); setEditingName(true); }} aria-label="Change name">
              <Icon name="edit" />
            </button>
          )}
        </div>
      </header>

      {editingName ? (
        <section class="card" style={{ gap: 16 }}>
          {invite && (
            <div class="invite-banner">
              <span class="t-label" style={{ minWidth: 0, overflowWrap: 'anywhere' }}>Joining room {invite.roomCode}{inviteHost ? ` on ${inviteHost}` : ''} once saved</span>
              <button class="press" style={{ color: 'var(--muted)', fontSize: 16 }} onClick={cancelInvite} aria-label="Cancel room invite">
                <Icon name="close" />
              </button>
            </div>
          )}
          <h2 class="t-title-m" style={{ margin: 0 }}>What should friends call you?</h2>
          <input
            class="input"
            placeholder="Enter your name"
            value={nameInput}
            maxLength={32}
            autocapitalize="words"
            enterkeyhint="done"
            autoFocus
            onInput={(e) => setNameInput(e.currentTarget.value)}
            onKeyDown={(e) => { if (e.key === 'Enter') commitName(); }}
          />
          <button class="btn-primary press" style={{ height: 52 }} disabled={!nameInput.trim()} onClick={commitName}>Continue</button>
        </section>
      ) : (
        <section class="card session-card" style={{ gap: 16 }}>
          {saved && (
            <button class="invite-banner press" style={{ width: '100%' }} onClick={() => s.rejoinSaved()}>
              <span class="t-label">Rejoin room {saved.code}</span>
              <Icon name="arrowForward" />
            </button>
          )}
          <div class="session-head">
            <div style={{ display: 'flex', flexDirection: 'column', gap: 3 }}>
              <h2 class="t-title-l" style={{ margin: 0 }}>Start a session</h2>
              <div class="t-body-s muted">Create a room or hop in with a code</div>
            </div>
            <span class="pill session-badge t-label-s">
              <Icon name="eq" />
              LIVE SYNC
            </span>
          </div>
          <button class="create-cta press" disabled={joining} onClick={() => s.createRoom()}>
            <span class="create-cta-icon"><Icon name="add" /></span>
            <span class="create-cta-text">
              <span class="t-title-m">Create Room</span>
              <span class="t-label-s create-cta-sub">Instant room &amp; shareable link</span>
            </span>
            <span class="create-cta-arrow"><Icon name="arrowForward" /></span>
          </button>
          <div class="join-section">
            <div class="join-label t-label-s muted">OR JOIN WITH CODE</div>
            {inviteHost && invite && code === invite.roomCode && (
              <div class="invite-banner">
                <span class="t-label" style={{ minWidth: 0, overflowWrap: 'anywhere' }}>Invite to room {invite.roomCode} on {inviteHost}</span>
                <button class="press" style={{ color: 'var(--muted)', fontSize: 16 }} onClick={cancelInvite} aria-label="Cancel room invite">
                  <Icon name="close" />
                </button>
              </div>
            )}
            <div class="code-pill">
              <span class="code-hash" aria-hidden="true">#</span>
              <input
                placeholder="JAM42X"
                value={code}
                autocapitalize="characters"
                autocomplete="off"
                spellcheck={false}
                enterkeyhint="go"
                aria-label="Room code"
                onInput={(e) => {
                  const v = e.currentTarget.value.toUpperCase().replace(/[^A-Z0-9]/g, '').slice(0, 8);
                  e.currentTarget.value = v;
                  setCode(v);
                  if (s.joinError.value) s.joinError.value = null;
                }}
                onKeyDown={(e) => { if (e.key === 'Enter' && canJoin) s.joinRoom(code); }}
              />
              <button class="code-go press" disabled={!canJoin} onClick={() => s.joinRoom(code)} aria-label="Join room">
                {joining ? <span class="spinner" style={{ color: 'var(--on-accent)' }} /> : <Icon name="arrowForward" />}
              </button>
            </div>
          </div>
          {joinError && <div class="t-body-s" style={{ color: 'var(--rose)', padding: '0 4px' }} role="alert">{joinError}</div>}
        </section>
      )}

      {!editingName && (
        <section class="lobby-wrap" aria-label="Active rooms">
          {myRooms.length > 0 && (
            <div class="lobby-section">
              <div class="lobby-head">
                <span class="t-label-s muted">My Rooms</span>
                <button
                  class="lobby-refresh press t-label-s"
                  disabled={roomsLoading}
                  onClick={() => void s.refreshLobbyRooms()}
                  aria-label="Refresh rooms"
                >
                  <span class={roomsLoading ? 'spin-icon' : ''} style={{ display: 'flex', fontSize: 14 }}><Icon name="refresh" /></span>
                  Refresh
                </button>
              </div>
              <div class="lobby-list">
                {myRooms.map((r) => {
                  const thumb = r.videoId ? safeThumbnailUrl(r.thumbnailUrl, r.videoId) : '';
                  return (
                    <button
                      key={`my-${r.roomCode}`}
                      class="lobby-row press"
                      disabled={joining}
                      onClick={() => s.joinRoom(r.roomCode)}
                    >
                      <div class="lobby-thumb">
                        {thumb
                          ? <img src={thumb} alt="" loading="lazy" />
                          : <Icon name="note" />}
                      </div>
                      <div class="lobby-row-main">
                        <div class="lobby-row-top">
                          <span class="lobby-song ellipsis">
                            {r.trackTitle ? `${r.trackTitle}${r.trackArtist ? ` · ${r.trackArtist}` : ''}` : 'Nothing playing'}
                          </span>
                        </div>
                        <div class="t-label-s muted lobby-sub">
                          <span class="lobby-code">{r.roomCode}</span>
                          <span>· {r.memberCount} {r.memberCount === 1 ? 'listener' : 'listeners'}</span>
                        </div>
                      </div>
                      <span class={`lobby-tag t-label-s ${r.isPublic ? 'pub' : ''}`} style={{ flex: 'none' }}>
                        <Icon name={r.isPublic ? 'globe' : 'lock'} />
                        {r.isPublic ? 'Public' : 'Private'}
                      </span>
                    </button>
                  );
                })}
              </div>
            </div>
          )}

          <div class="lobby-section">
            <div class="lobby-head">
              <span class="t-label-s muted">Public Rooms</span>
              {myRooms.length === 0 && (
                <button
                  class="lobby-refresh press t-label-s"
                  disabled={roomsLoading}
                  onClick={() => void s.refreshLobbyRooms()}
                  aria-label="Refresh public rooms"
                >
                  <span class={roomsLoading ? 'spin-icon' : ''} style={{ display: 'flex', fontSize: 14 }}><Icon name="refresh" /></span>
                  Refresh
                </button>
              )}
            </div>
            {publicRooms.length > 0 ? (
              <div class="lobby-list">
                {publicRooms.map((r) => {
                  const thumb = r.videoId ? safeThumbnailUrl(r.thumbnailUrl, r.videoId) : '';
                  return (
                    <button
                      key={`pub-${r.roomCode}`}
                      class="lobby-row press"
                      disabled={joining}
                      onClick={() => s.joinRoom(r.roomCode)}
                    >
                      <div class="lobby-thumb">
                        {thumb
                          ? <img src={thumb} alt="" loading="lazy" />
                          : <Icon name="note" />}
                      </div>
                      <div class="lobby-row-main">
                        <div class="lobby-row-top">
                          {r.isPlaying && <span class="dot" style={{ background: 'var(--mint)', flex: 'none' }} />}
                          <span class="lobby-song ellipsis">
                            {r.trackTitle ? `${r.trackTitle}${r.trackArtist ? ` · ${r.trackArtist}` : ''}` : 'Nothing playing'}
                          </span>
                        </div>
                        <div class="t-label-s muted lobby-sub">
                          <span class="lobby-code">{r.roomCode}</span>
                          <span>· {r.memberCount} {r.memberCount === 1 ? 'listener' : 'listeners'}</span>
                        </div>
                      </div>
                    </button>
                  );
                })}
              </div>
            ) : (
              <div class="lobby-empty t-body-s muted">
                {roomsLoading ? 'Checking live rooms...' : 'No public rooms live right now'}
              </div>
            )}
          </div>
        </section>
      )}

      {!editingName && (
        <footer class="footer">
          {isAndroid && (
            <a class="app-cta press" href="/" style={{ width: '100%' }}>
              <span style={{ display: 'flex', alignItems: 'center', gap: 10 }}>
                <span style={{ fontSize: 20, color: 'var(--mint)', display: 'flex' }}><Icon name="android" /></span>
                <span>
                  <span class="t-title-s" style={{ display: 'block' }}>Get the Android app</span>
                  <span class="t-label-s muted">Background play, lock-screen controls, tighter sync</span>
                </span>
              </span>
              <Icon name="arrowForward" />
            </a>
          )}
          {s.serverConfigurable && (
          <button class="pill press t-label-s" onClick={() => setShowServer(!showServer)} aria-expanded={showServer}>
            <span style={{ fontSize: 14, display: 'flex' }}><Icon name="tune" /></span>
            Sync server • {s.serverUrl.value.replace(/^https?:\/\//, '')}
          </button>
          )}
          {s.serverConfigurable && showServer && (
            <input
              class="input"
              placeholder={DEFAULT_SERVER_URL}
              value={s.serverUrl.value}
              autocapitalize="off"
              autocomplete="off"
              spellcheck={false}
              aria-label="Sync server URL"
              onInput={(e) => s.setServerUrl(e.currentTarget.value)}
            />
          )}
          <span class="web-badge t-label-s">Web player · keep this tab open while listening</span>
        </footer>
      )}
    </main>
    {themeOpen && <ThemeDialog onClose={() => setThemeOpen(false)} />}
    </div>
  );
}
