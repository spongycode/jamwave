// Wire types for the JamWave sync server (/ws/{roomCode}); mirrors android data/SyncProtocol.kt.

export type RoomStatus = 'IDLE' | 'BUFFERING' | 'PLAYING' | 'PAUSED';

export interface Track {
  queueItemId: string;
  videoId: string;
  title: string;
  artist: string;
  durationMs: number;
  thumbnailUrl: string;
  addedBy: string;
}

/** A search/suggestion result before it is queued (no queueItemId yet). */
export type TrackInput = Pick<Track, 'videoId' | 'title' | 'artist' | 'durationMs' | 'thumbnailUrl'> & {
  addedBy?: string;
};

export interface Member {
  clientId: string;
  name: string;
  readyForItemId: string | null;
  rttMs: number;
}

export interface RoomState {
  type: 'ROOM_STATE';
  roomCode: string;
  stateVersion: number;
  trackIndex: number;
  queue: Track[];
  status: RoomStatus;
  anchorPositionMs: number;
  anchorServerTimeMs: number;
  serverNowMs: number;
  playbackSpeed: number;
  members: Member[];
  autoplay: boolean;
  isPublic?: boolean;
  hostToken?: string;
  suggestions: Track[];
  suggestionsSeedVideoId: string | null;
  suggestionsSupported: boolean;
  lastActionBy: string | null;
  lastActionClientId: string | null;
  lastActionLabel: string | null;
  reactionEmojis?: string[];
}

export interface RoomSummary {
  roomCode: string;
  memberCount: number;
  isPublic: boolean;
  isPlaying: boolean;
  trackTitle: string | null;
  trackArtist: string | null;
  videoId?: string | null;
  thumbnailUrl?: string | null;
}

export interface Pong { type: 'PONG'; t1: number; t2: number; t3: number }
export interface SeekingStatus { type: 'SEEKING_STATUS'; clientId: string; name: string; isSeeking: boolean }
export interface ReactionMsg { type: 'REACTION'; clientId: string; name: string; emoji: string }
export interface RoomError { type: 'ROOM_ERROR'; code: string; message: string }

export type ServerMessage = RoomState | Pong | SeekingStatus | ReactionMsg | RoomError;

export type ClientMessage =
  | { type: 'PING'; t1: number }
  | { type: 'CLOCK_REPORT'; rttMs: number }
  | { type: 'CMD_SEEKING'; isSeeking: boolean }
  | { type: 'CMD_ADD_TRACK'; baseStateVersion: number; playNow: boolean; track: TrackInput; insertIndex?: number }
  | { type: 'CMD_ADD_TRACKS'; tracks: TrackInput[]; position: 'end' | 'next'; label: string }
  | { type: 'CMD_SELECT_TRACK' | 'CMD_REMOVE_TRACK' | 'CMD_TRACK_ENDED'; baseStateVersion: number; queueItemId: string }
  | { type: 'CMD_MOVE_TRACK'; baseStateVersion: number; queueItemId: string; toIndex: number }
  | { type: 'CMD_CLIENT_READY'; queueItemId: string }
  | { type: 'CMD_PLAY' | 'CMD_NEXT' | 'CMD_PREV'; baseStateVersion: number }
  | { type: 'CMD_PAUSE'; baseStateVersion: number; positionMs: number }
  | { type: 'CMD_SEEK'; baseStateVersion: number; positionMs: number }
  | { type: 'CMD_RENAME'; name: string }
  | { type: 'CMD_SET_AUTOPLAY'; enabled: boolean }
  | { type: 'CMD_SET_PUBLIC'; isPublic: boolean; hostToken: string }
  | { type: 'CMD_REACT'; emoji: string }
  | { type: 'CMD_SET_SUGGESTIONS'; seedVideoId: string; tracks: TrackInput[]; replace: boolean }
  | { type: 'CMD_DISMISS_SUGGESTION'; videoId: string };

export function currentTrack(room: RoomState | null): Track | null {
  if (!room) return null;
  return room.queue[room.trackIndex] ?? null;
}
