// Reconnecting room WebSocket with SNTP ping bursts (port of android RoomWebSocketClient.kt).
import { ClockSync } from './clock';
import { wsUrl } from './links';
import type { ClientMessage, ReactionMsg, RoomState, SeekingStatus, ServerMessage } from './protocol';

export type ConnectionState = 'DISCONNECTED' | 'CONNECTING' | 'CONNECTED';

export interface SocketListener {
  onConnection(state: ConnectionState, error: string | null): void;
  onRoomState(state: RoomState): void;
  onSeeking(status: SeekingStatus): void;
  onReaction?(reaction: ReactionMsg): void;
  onClock(): void;
  /** The server refused the room (invalid code / not found); no reconnect follows. */
  onRejected(message: string): void;
}

const BURST_PINGS = 6;
const BURST_SPACING_MS = 140;
const KEEPALIVE_MS = 15_000;

export class RoomSocket {
  readonly clock = new ClockSync();
  private ws: WebSocket | null = null;
  private target: { server: string; code: string; clientId: string; name: string; create: boolean } | null = null;
  private reconnectAttempt = 0;
  private reconnectTimer: ReturnType<typeof setTimeout> | undefined;
  private burstTimer: ReturnType<typeof setInterval> | undefined;
  private keepaliveTimer: ReturnType<typeof setInterval> | undefined;
  private rejectedMessage: string | null = null;
  /** Set on every (re)connect: the first PONG on the new socket starts a fresh clock estimate. */
  private freshClock = false;

  constructor(private readonly listener: SocketListener) {
    // Timers are throttled in background tabs; re-measure the clock when the tab comes back.
    if (typeof document !== 'undefined') {
      document.addEventListener('visibilitychange', () => {
        if (document.visibilityState === 'visible' && this.ws?.readyState === WebSocket.OPEN) this.startBurst();
      });
    }
  }

  connect(server: string, code: string, clientId: string, name: string, create: boolean): void {
    this.disconnect();
    this.target = { server, code, clientId, name, create };
    this.reconnectAttempt = 0;
    this.clock.reset();
    this.open();
  }

  updateName(name: string): void {
    if (this.target) this.target.name = name;
  }

  send(msg: ClientMessage): boolean {
    if (this.ws?.readyState !== WebSocket.OPEN) return false;
    this.ws.send(JSON.stringify(msg));
    return true;
  }

  disconnect(): void {
    this.target = null;
    clearTimeout(this.reconnectTimer);
    this.stopTimers();
    const ws = this.ws;
    this.ws = null;
    if (ws) {
      ws.onclose = null;
      ws.close();
    }
    this.listener.onConnection('DISCONNECTED', null);
  }

  private open(): void {
    const t = this.target;
    if (!t) return;
    this.listener.onConnection('CONNECTING', null);
    this.rejectedMessage = null;
    let ws: WebSocket;
    try {
      ws = new WebSocket(wsUrl(t.server, t.code, t.clientId, t.name, t.create));
    } catch {
      this.scheduleReconnect('Could not reach sync server');
      return;
    }
    this.ws = ws;
    ws.onopen = () => {
      if (this.ws !== ws) return;
      this.reconnectAttempt = 0;
      // The old estimate stays in use until the new socket's first sample replaces it.
      this.freshClock = true;
      this.listener.onConnection('CONNECTED', null);
      this.startBurst();
      clearInterval(this.keepaliveTimer);
      this.keepaliveTimer = setInterval(() => this.ping(), KEEPALIVE_MS);
    };
    ws.onmessage = (ev) => {
      if (this.ws !== ws) return;
      const t4 = performance.now();
      let msg: ServerMessage;
      try { msg = JSON.parse(ev.data); } catch { return; }
      switch (msg.type) {
        case 'PONG':
          if (this.freshClock) { this.freshClock = false; this.clock.reset(); }
          this.clock.record(msg.t1, msg.t2, msg.t3, t4);
          this.send({ type: 'CLOCK_REPORT', rttMs: Math.max(1, Math.round(this.clock.bestRttMs)) });
          this.listener.onClock();
          break;
        case 'ROOM_STATE':
          this.listener.onRoomState(msg);
          break;
        case 'SEEKING_STATUS':
          this.listener.onSeeking(msg);
          break;
        case 'REACTION':
          this.listener.onReaction?.(msg);
          break;
        case 'ROOM_ERROR':
          this.rejectedMessage = msg.message;
          break;
      }
    };
    ws.onclose = (ev) => {
      if (this.ws !== ws) return;
      this.stopTimers();
      this.ws = null;
      // 4429: server limits (full room/server, too many rooms or connections from this network).
      if (ev.code === 4400 || ev.code === 4404 || ev.code === 4429) {
        const message = this.rejectedMessage ?? (ev.code === 4404 ? `Room ${t.code} doesn't exist or has expired` : ev.code === 4429 ? 'The server is busy, try again in a few minutes' : 'Invalid room code');
        this.target = null;
        this.listener.onConnection('DISCONNECTED', message);
        this.listener.onRejected(message);
        return;
      }
      this.scheduleReconnect('Reconnecting...');
    };
  }

  private scheduleReconnect(error: string): void {
    if (!this.target) return;
    this.listener.onConnection('DISCONNECTED', error);
    clearTimeout(this.reconnectTimer);
    const backoff = Math.min(1000 * 2 ** Math.min(this.reconnectAttempt, 4), 15_000);
    this.reconnectAttempt++;
    this.reconnectTimer = setTimeout(() => this.open(), backoff);
  }

  private ping(): void {
    this.send({ type: 'PING', t1: Math.round(performance.now()) });
  }

  private startBurst(): void {
    clearInterval(this.burstTimer);
    let sent = 0;
    this.ping();
    sent++;
    this.burstTimer = setInterval(() => {
      this.ping();
      if (++sent >= BURST_PINGS) clearInterval(this.burstTimer);
    }, BURST_SPACING_MS);
  }

  private stopTimers(): void {
    clearInterval(this.burstTimer);
    clearInterval(this.keepaliveTimer);
  }
}
