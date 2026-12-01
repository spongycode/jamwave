import { describe, expect, it } from 'vitest';
import { ClockSync } from './clock';
import { SeekDriftController, targetPositionMs, HUGE_DRIFT_MS, SEEK_COOLDOWN_MS, SETTLE_GRACE_MS, SETTLE_DELAY_MS, MAX_SETTLE_WAIT_MS, MAX_SEEK_LEAD_MS, MAX_COOLDOWN_MS, QUIET_RESET_MS } from './syncMath';
import { buildSearchQuery, cleanArtistHint, cleanYouTubeTitle, detectDominantScript, findActiveLineIndex, parseLrc, selectBestCandidate } from './lyrics';
import { buildShareInviteUrl, generateRoomCode, parseAppInvite, safeThumbnailUrl, sanitizeRoomCode, wsUrl } from './links';

describe('ClockSync', () => {
  it('averages the lowest-RTT samples and ignores spikes', () => {
    const c = new ClockSync(() => 0);
    // server is 1000ms ahead; symmetric 20ms RTT
    c.record(0, 1010, 1010, 20);
    c.record(100, 1110, 1110, 120);
    c.record(200, 1210, 1210, 220);
    expect(c.offsetMs).toBe(1000);
    // asymmetric 400ms spike must not move the estimate
    c.record(300, 1700, 1700, 700);
    expect(c.offsetMs).toBe(1000);
    expect(c.bestRttMs).toBe(20);
  });
  it('ages out old samples so the offset follows drift and sleep', () => {
    const c = new ClockSync(() => 0);
    // Clean 20 ms samples at offset 1000...
    for (let i = 0; i < 3; i++) c.record(i * 100, i * 100 + 1010, i * 100 + 1010, i * 100 + 20);
    expect(c.offsetMs).toBe(1000);
    // ...then, 4 minutes later, the clocks have moved 300 ms apart; samples are noisier (60 ms).
    const t = 240_000;
    for (let i = 0; i < 3; i++) c.record(t + i * 100, t + i * 100 + 1330, t + i * 100 + 1330, t + i * 100 + 60);
    expect(c.offsetMs).toBe(1300);
    expect(c.bestRttMs).toBe(60);
  });
});

describe('targetPositionMs', () => {
  const room = { status: 'PLAYING' as const, anchorPositionMs: 5000, anchorServerTimeMs: 1000, playbackSpeed: 1, trackIndex: 0, queue: [{ durationMs: 10000 }] as never };
  it('projects forward while playing and clamps to duration', () => {
    expect(targetPositionMs(room, 3000)).toBe(7000);
    expect(targetPositionMs(room, 99999)).toBe(10000);
  });
  it('holds the anchor before the scheduled start and when paused', () => {
    expect(targetPositionMs(room, 500)).toBe(5000);
    expect(targetPositionMs({ ...room, status: 'PAUSED' }, 3000)).toBe(5000);
  });
});

describe('SeekDriftController', () => {
  it('learns a constant seek lag and corrects it', () => {
    const d = new SeekDriftController();
    d.noteSeek(0);
    let t = SETTLE_DELAY_MS + 1;
    d.noteRate(1);
    let action = d.evaluate(-200, 0, t);
    for (let i = 0; i < 3; i++) action = d.evaluate(-200, 0, (t += 250));
    expect(d.seekLeadMs).toBe(200);
    // Next settled window after the corrective seek: on target, nothing to do.
    d.noteSeek(t);
    t += SETTLE_DELAY_MS + 1;
    d.noteRate(1);
    for (let i = 0; i < 4; i++) action = d.evaluate(0, 0, (t += 250));
    expect(d.seekLeadMs).toBe(200);
    expect(action).toEqual({ kind: 'none' });
  });
  it('waits for a steady playback rate before judging drift', () => {
    const d = new SeekDriftController();
    d.noteSeek(0);
    d.noteRate(0.8); // still in the slow start
    expect(d.evaluate(-400, 0, SETTLE_DELAY_MS + 500)).toEqual({ kind: 'none' });
    expect(d.settled(SETTLE_DELAY_MS + 500)).toBe(false);
    d.noteRate(1.0);
    expect(d.settled(SETTLE_DELAY_MS + 750)).toBe(true);
    // No rate reports at all (e.g. a player that never runs 5 s unbroken): fall back to a timeout.
    const e = new SeekDriftController();
    e.noteSeek(0);
    expect(e.settled(MAX_SETTLE_WAIT_MS - 1)).toBe(false);
    expect(e.settled(MAX_SETTLE_WAIT_MS)).toBe(true);
  });
  it('moves the lead halfway after the first measurement', () => {
    const d = new SeekDriftController();
    const settleAt = (t: number, drift: number) => {
      d.noteSeek(t);
      d.noteRate(1);
      for (let i = 0; i < 4; i++) d.evaluate(drift, 0, t + SETTLE_DELAY_MS + 1 + i * 250);
    };
    settleAt(0, -1000);
    expect(d.seekLeadMs).toBe(1000);
    settleAt(100_000, -600); // one bad seek: lead moves 300, not 600
    expect(d.seekLeadMs).toBe(1300);
  });
  it('backs off when corrections keep failing, and recovers after a quiet spell', () => {
    const d = new SeekDriftController();
    let t = 10_000;
    // A phone that is 1.2 s behind again every time.
    const seekTimes: number[] = [];
    let lastSeek = -Infinity;
    for (let step = 0; step < 800; step++, t += 250) {
      if (t - lastSeek > 6200 && (t - lastSeek) % 5000 < 250) d.noteRate(1);
      const a = d.evaluate(-1200, 0, t);
      if (a.kind === 'seek') { seekTimes.push(t); lastSeek = t; d.noteSeek(t); }
    }
    const gaps = seekTimes.slice(1).map((x, i) => x - seekTimes[i]);
    expect(gaps[0]).toBeLessThan(MAX_SETTLE_WAIT_MS);
    expect(gaps[gaps.length - 1]).toBeGreaterThanOrEqual(MAX_COOLDOWN_MS);
    expect(d.backoffLevel).toBeGreaterThan(0);
    expect(d.softThresholdMs()).toBe(300);
    const quiet = t + QUIET_RESET_MS + 1;
    d.evaluate(0, 0, quiet);
    expect(d.backoffLevel).toBe(0);
    expect(d.softThresholdMs()).toBe(120);
  });
  it('skips small corrections when seeks are costly', () => {
    const d = new SeekDriftController();
    expect(d.softThresholdMs()).toBe(120);
    for (const ms of [300, 250, 280]) d.noteSeekCost(ms); // a fast desktop
    expect(d.softThresholdMs()).toBe(120);
    for (const ms of [727, 733, 868, 567, 710, 713]) d.noteSeekCost(ms); // the slow phone
    expect(d.softThresholdMs()).toBe(250);
    // A 136 ms drift (the phone's last needless correction) is now left alone.
    d.noteSeek(0);
    d.noteRate(1);
    let action = d.evaluate(136, 0, SETTLE_DELAY_MS + 1);
    for (let i = 1; i < 6; i++) action = d.evaluate(136, 0, SETTLE_DELAY_MS + 1 + i * 250);
    expect(action).toEqual({ kind: 'none' });
  });
  it('fixes a huge drift right away, even inside the backoff cooldown', () => {
    const d = new SeekDriftController();
    d.noteSeek(0);
    const t = SETTLE_GRACE_MS + 1; // past the grace period, well inside the cooldown and unsettled
    expect(t).toBeLessThan(SEEK_COOLDOWN_MS);
    expect(d.evaluate(-2000, 0, t)).toEqual({ kind: 'none' });
    expect(d.evaluate(0, HUGE_DRIFT_MS + 1000, t + 250)).toEqual({ kind: 'seek', toMs: HUGE_DRIFT_MS + 1000, hard: true });
  });
  it('hard-seeks big drift without learning from it', () => {
    const d = new SeekDriftController();
    const action = d.evaluate(0, 6000, 10_000);
    expect(action).toEqual({ kind: 'seek', toMs: 6000, hard: true });
    expect(d.seekLeadMs).toBe(0);
  });
  it('converges on a phone whose slow start after each seek varies (5-15 s, 1-2 s lost)', () => {
    // Replays the phone logs: each seek lands where asked, then plays at 0.8x for a random
    // 5-15 s (deterministic here) before running at 1.00x. Rate is reported every 5 s like the engine.
    let seed = 7;
    const rand = () => ((seed = (seed * 1103515245 + 12345) % 2 ** 31) / 2 ** 31);
    const d = new SeekDriftController();
    let pos = 0, seekAt = 0, slowFor = 10_000, windowFrom = SETTLE_GRACE_MS, windowPos = 0;
    d.noteSeek(0);
    const late: number[] = [];
    for (let t = 0; t < 600_000; t += 250) {
      const rate = t - seekAt < slowFor ? 0.8 : 1;
      if (t > 0) pos += 250 * rate;
      const since = t - seekAt;
      if (since >= SETTLE_GRACE_MS) {
        if (t - windowFrom >= 5000) { d.noteRate((pos - windowPos) / (t - windowFrom)); windowFrom = t; windowPos = pos; }
      }
      const drift = pos - t; // the room timeline is simply t
      if (t > 300_000) late.push(Math.abs(drift));
      const a = d.evaluate(pos, t, t);
      if (a.kind === 'seek') {
        pos = a.toMs; seekAt = t; slowFor = 5000 + rand() * 10_000;
        windowFrom = t + SETTLE_GRACE_MS; windowPos = pos + 0.8 * SETTLE_GRACE_MS;
        d.noteSeek(t);
      }
    }
    late.sort((x, y) => x - y);
    const p50 = late[Math.floor(late.length / 2)];
    expect(p50).toBeLessThan(400);
    expect(d.seekLeadMs).toBeGreaterThan(800);
    expect(d.seekLeadMs).toBeLessThan(MAX_SEEK_LEAD_MS);
  });
});

describe('lyrics', () => {
  it('cleans YouTube titles and generic channels', () => {
    expect(cleanYouTubeTitle('The Weeknd - Blinding Lights (Official Video)')).toBe('The Weeknd - Blinding Lights');
    expect(cleanYouTubeTitle('Kesariya | Brahmastra | Ranbir')).toBe('Kesariya');
    expect(cleanArtistHint('T-Series')).toBe('');
    expect(cleanArtistHint('Arijit Singh - Topic')).toBe('Arijit Singh');
    expect(buildSearchQuery('Kesariya', 'Arijit Singh')).toBe('Kesariya Arijit Singh');
    expect(buildSearchQuery('Tum Hi Ho', 'Arijit Singh')).toBe('Tum Hi Ho');
  });
  it('parses LRC with offsets, multi-tags and blank collapsing', () => {
    const lines = parseLrc('[offset:500]\n[00:01.00]a\n[00:02.5][00:04.00]b\n[00:03.00]\n[00:03.50]\n');
    expect(lines.map((l) => [l.timeMs, l.text])).toEqual([[500, 'a'], [2000, 'b'], [2500, ''], [3500, 'b']]);
    expect(findActiveLineIndex(lines, 2100)).toBe(1);
    expect(findActiveLineIndex(lines, 100)).toBe(-1);
  });
  it('prefers synced, duration-matched, Latin-script lyrics', () => {
    expect(detectDominantScript('तुम ही हो')).toBe('DEVANAGARI');
    const best = selectBestCandidate([
      { trackName: 'Tum Hi Ho', artistName: 'Arijit Singh', duration: 262, syncedLyrics: '[00:01.00]तुम ही हो' },
      { trackName: 'Tum Hi Ho', artistName: 'Arijit Singh', duration: 262, syncedLyrics: '[00:01.00]tum hi ho' },
      { trackName: 'Tum Hi Ho', artistName: 'Arijit Singh', duration: 262, plainLyrics: 'tum hi ho' },
    ], 262000, 'Arijit Singh');
    expect(best?.isSynced).toBe(true);
    expect(best?.lines[0].text).toBe('tum hi ho');
  });
});

describe('links', () => {
  it('generates and sanitizes room codes', () => {
    expect(generateRoomCode(() => 0)).toBe('AAAAAA');
    expect(sanitizeRoomCode(' jam-42x ')).toBe('JAM42X');
    expect(sanitizeRoomCode('ab')).toBeNull();
  });
  it('builds ws and invite urls', () => {
    expect(wsUrl('https://h.io/', 'ABC', 'c1', 'Me', true)).toBe('wss://h.io/ws/ABC?clientId=c1&name=Me&create=true');
    expect(buildShareInviteUrl('https://140-238-245-51.sslip.io', 'abc123')).toBe('https://jamwave.pages.dev/join/ABC123');
    expect(buildShareInviteUrl('http://127.0.0.1:8000', 'ABC')).toBe('https://jamwave.pages.dev/join/ABC?server=http%3A%2F%2F127.0.0.1%3A8000');
  });
  it('only accepts https servers from invites', () => {
    expect(parseAppInvite('?join=abc&server=https%3A%2F%2Fsync.example.com%2F')).toEqual({ roomCode: 'ABC', serverUrl: 'https://sync.example.com' });
    expect(parseAppInvite('?join=abc&server=wss%3A%2F%2Fsync.example.com')).toEqual({ roomCode: 'ABC', serverUrl: 'https://sync.example.com' });
    expect(parseAppInvite('?join=abc&server=http%3A%2F%2F127.0.0.1%3A8000')).toEqual({ roomCode: 'ABC', serverUrl: null });
    expect(parseAppInvite('?join=abc&server=evil.example.com')).toEqual({ roomCode: 'ABC', serverUrl: null });
    expect(parseAppInvite('?join=abc')).toEqual({ roomCode: 'ABC', serverUrl: null });
    expect(parseAppInvite('?join=a')).toBeNull();
  });
  it('only loads artwork from YouTube image hosts', () => {
    expect(safeThumbnailUrl('https://i.ytimg.com/vi/abc/hq.jpg', 'fsiPzT50ZiM')).toBe('https://i.ytimg.com/vi/abc/hq.jpg');
    expect(safeThumbnailUrl('https://yt3.ggpht.com/a=s120', 'fsiPzT50ZiM')).toBe('https://yt3.ggpht.com/a=s120');
    expect(safeThumbnailUrl('https://lh3.googleusercontent.com/x=w544', undefined)).toBe('https://lh3.googleusercontent.com/x=w544');
    const fallback = 'https://i.ytimg.com/vi/fsiPzT50ZiM/mqdefault.jpg';
    expect(safeThumbnailUrl('http://i.ytimg.com/vi/abc/hq.jpg', 'fsiPzT50ZiM')).toBe(fallback);
    expect(safeThumbnailUrl('https://tracker.example.com/p.gif', 'fsiPzT50ZiM')).toBe(fallback);
    expect(safeThumbnailUrl('https://i.ytimg.com.evil.io/x.jpg', 'fsiPzT50ZiM')).toBe(fallback);
    expect(safeThumbnailUrl('https://evilggpht.com/x.jpg', 'fsiPzT50ZiM')).toBe(fallback);
    expect(safeThumbnailUrl('javascript:alert(1)', 'fsiPzT50ZiM')).toBe(fallback);
    expect(safeThumbnailUrl('', 'fsiPzT50ZiM')).toBe(fallback);
    expect(safeThumbnailUrl('https://tracker.example.com/p.gif')).toBe('');
    expect(safeThumbnailUrl('', '../../x')).toBe('');
  });
});

describe('parseConfigServer', () => {
  it('accepts a bare https origin and normalizes it', async () => {
    const { parseConfigServer } = await import('./links');
    expect(parseConfigServer('https://140-238-245-51.sslip.io')).toBe('https://140-238-245-51.sslip.io');
    expect(parseConfigServer(' https://sync.example.com/ ')).toBe('https://sync.example.com');
    expect(parseConfigServer('https://sync.example.com:443')).toBe('https://sync.example.com');
  });
  it('rejects anything that is not a bare https origin', async () => {
    const { parseConfigServer } = await import('./links');
    for (const bad of ['http://sync.example.com', 'wss://sync.example.com', 'https://u:p@sync.example.com', 'https://sync.example.com:8000',
      'https://sync.example.com/ws', 'https://sync.example.com/?x=1', 'https://sync.example.com/#a', 'not a url', '', 42, null, undefined]) {
      expect(parseConfigServer(bad)).toBeNull();
    }
  });
});
