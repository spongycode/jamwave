import { describe, expect, it } from 'vitest';
import { LikedSongsStore, MAX_SAVED_PLAYLISTS, MAX_SAVED_TRACKS, PlaylistStore, fitTracksToMessage, parsePlaylistLink, shuffled } from './playlists';

const track = (i: number) => ({ videoId: `vid${String(i).padStart(8, '0')}`, title: `T${i}`, artist: 'A', durationMs: 200_000, thumbnailUrl: '' });
const mem = () => { const m = new Map<string, string>(); return { getItem: (k: string) => m.get(k) ?? null, setItem: (k: string, v: string) => void m.set(k, v) }; };

describe('parsePlaylistLink', () => {
  it('reads playlist, album, music and watch links', () => {
    expect(parsePlaylistLink('https://www.youtube.com/playlist?list=PLFgquLnL59alCl_2TQvOiD5Vgm1hCaGSI')).toEqual({ listId: 'PLFgquLnL59alCl_2TQvOiD5Vgm1hCaGSI' });
    expect(parsePlaylistLink('music.youtube.com/playlist?list=OLAK5uy_kDxY4xsmWdGvYXIzj1bhPEDBkd7cqOTCY&si=abc')).toEqual({ listId: 'OLAK5uy_kDxY4xsmWdGvYXIzj1bhPEDBkd7cqOTCY' });
    expect(parsePlaylistLink('https://www.youtube.com/watch?v=fsiPzT50ZiM&list=RDfsiPzT50ZiM&start_radio=1')).toEqual({ listId: 'RDfsiPzT50ZiM', videoId: 'fsiPzT50ZiM' });
    expect(parsePlaylistLink('https://youtu.be/fsiPzT50ZiM?list=PLabcdefghij')).toEqual({ listId: 'PLabcdefghij', videoId: 'fsiPzT50ZiM' });
    expect(parsePlaylistLink('https://music.youtube.com/browse/VLPLabcdefghij?list=VLPLabcdefghij')).toEqual({ listId: 'PLabcdefghij' });
    expect(parsePlaylistLink('PLFgquLnL59alCl_2TQvOiD5Vgm1hCaGSI')).toEqual({ listId: 'PLFgquLnL59alCl_2TQvOiD5Vgm1hCaGSI' });
    expect(parsePlaylistLink('OLAK5uy_kDxY4xsmWdGvYXIzj1bhPEDBkd7cqOTCY')).toEqual({ listId: 'OLAK5uy_kDxY4xsmWdGvYXIzj1bhPEDBkd7cqOTCY' });
    expect(parsePlaylistLink('UUX6OQ3DkcsbYNE6H8uQQuVA')).toEqual({ listId: 'UUX6OQ3DkcsbYNE6H8uQQuVA' });
    expect(parsePlaylistLink('RDCLAK5uy_kmPRjHDECIcuVwnKsx2Ng7fyNgFKWNJFs')).toEqual({ listId: 'RDCLAK5uy_kmPRjHDECIcuVwnKsx2Ng7fyNgFKWNJFs' });
  });
  it('ignores searches, private lists and other sites', () => {
    expect(parsePlaylistLink('arijit singh')).toBeNull();
    expect(parsePlaylistLink('https://www.youtube.com/watch?v=fsiPzT50ZiM')).toBeNull();
    expect(parsePlaylistLink('https://www.youtube.com/playlist?list=LL')).toBeNull();
    expect(parsePlaylistLink('https://www.youtube.com/playlist?list=WL')).toBeNull();
    expect(parsePlaylistLink('https://example.com/playlist?list=PLabcdefghij')).toBeNull();
    expect(parsePlaylistLink('Playlist')).toBeNull();
    // All-caps words that happen to start with a prefix are searches, not ids.
    expect(parsePlaylistLink('FLASHLIGHTS')).toBeNull();
    expect(parsePlaylistLink('PLAYBOICARTI')).toBeNull();
    expect(parsePlaylistLink('PLAYBOICARTIWHOLELOTTARED')).toBeNull();
  });
});

describe('PlaylistStore', () => {
  it('saves newest first, updates a re-saved source, renames and deletes', () => {
    let t = 1000;
    const store = new PlaylistStore(mem(), () => t++);
    const a = store.save('  Road   trip ', [track(1), track(2)]);
    const b = store.save('Chill', [track(3)], 'https://www.youtube.com/playlist?list=PL1');
    expect(store.list().map((p) => p.name)).toEqual(['Chill', 'Road trip']);
    store.save('Chill v2', [track(3), track(4)], 'https://www.youtube.com/playlist?list=PL1');
    const list = store.list();
    expect(list).toHaveLength(2);
    expect(list[0].id).toBe(b.id);
    expect(list[0].tracks).toHaveLength(2);
    store.rename(a.id, 'Drive');
    expect(store.list().find((p) => p.id === a.id)?.name).toBe('Drive');
    store.remove(b.id);
    expect(store.list().map((p) => p.id)).toEqual([a.id]);
  });
  it('enforces limits and survives bad storage', () => {
    const store = new PlaylistStore(mem());
    const big = store.save('Big', Array.from({ length: MAX_SAVED_TRACKS + 20 }, (_, i) => track(i)));
    expect(big.tracks).toHaveLength(MAX_SAVED_TRACKS);
    for (let i = 1; i < MAX_SAVED_PLAYLISTS; i++) store.save(`P${i}`, [track(i)]);
    expect(() => store.save('One too many', [track(1)])).toThrow(/up to/);
    const broken = new PlaylistStore({ getItem: () => '{not json', setItem: () => {} });
    expect(broken.list()).toEqual([]);
    expect(new PlaylistStore(null).list()).toEqual([]);
  });
});

describe('fitTracksToMessage', () => {
  const build = (tracks: unknown[]) => ({ type: 'CMD_ADD_TRACKS', position: 'end', label: 'L', tracks });
  it('keeps everything that fits and trims to the byte budget', () => {
    const tracks = Array.from({ length: 50 }, (_, i) => track(i));
    expect(fitTracksToMessage(tracks, build)).toBe(tracks);
    const fitted = fitTracksToMessage(tracks, build, 1000);
    expect(fitted.length).toBeGreaterThan(0);
    expect(fitted.length).toBeLessThan(50);
    expect(new TextEncoder().encode(JSON.stringify(build(fitted))).length).toBeLessThanOrEqual(1000);
    expect(new TextEncoder().encode(JSON.stringify(build(tracks.slice(0, fitted.length + 1)))).length).toBeGreaterThan(1000);
  });
});

describe('shuffled', () => {
  it('keeps every item and does not mutate the input', () => {
    const items = [1, 2, 3, 4, 5];
    const out = shuffled(items, () => 0);
    expect(out.sort()).toEqual([1, 2, 3, 4, 5]);
    expect(items).toEqual([1, 2, 3, 4, 5]);
  });
});

describe('LikedSongsStore', () => {
  it('toggles tracks newest-first and persists them', () => {
    const store = new LikedSongsStore(mem());
    expect(store.toggle(track(1))).toEqual({ liked: true, tracks: [track(1)] });
    expect(store.toggle(track(2)).tracks.map((t) => t.videoId)).toEqual([track(2).videoId, track(1).videoId]);
    expect(store.toggle(track(1))).toEqual({ liked: false, tracks: [track(2)] });
    expect(store.list().map((t) => t.videoId)).toEqual([track(2).videoId]);
  });
});
