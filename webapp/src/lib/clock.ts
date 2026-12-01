// Port of android playback/ClockSyncTracker.kt: SNTP offset between performance.now()
// and the server's monotonic epoch-aligned clock, filtered to the lowest-RTT samples.
// Samples older than maxAgeMs are dropped so the offset follows clock drift and laptop sleep.

interface Sample { rtt: number; offset: number; at: number }

export class ClockSync {
  private samples: Sample[] = [];
  offsetMs = 0;
  bestRttMs = 0;
  synced = false;

  constructor(
    private readonly now: () => number = () => performance.now(),
    private readonly maxSamples = 32,
    private readonly lowestToAverage = 3,
    private readonly hysteresisMs = 10,
    private readonly maxAgeMs = 180_000,
  ) {}

  record(t1: number, t2: number, t3: number, t4: number = this.now()): Sample {
    const rtt = Math.max(0, (t4 - t1) - (t3 - t2));
    const offset = ((t2 - t1) + (t3 - t4)) / 2;
    const sample = { rtt, offset, at: t4 };
    this.samples = this.samples.filter((s) => t4 - s.at <= this.maxAgeMs);
    if (this.samples.length >= this.maxSamples) {
      // Keep the clean low-RTT baseline: evict the worst sample, not the oldest.
      let worst = 0;
      for (let i = 1; i < this.samples.length; i++) {
        if (this.samples[i].rtt > this.samples[worst].rtt) worst = i;
      }
      this.samples.splice(worst, 1);
    }
    this.samples.push(sample);
    const lowest = [...this.samples].sort((a, b) => a.rtt - b.rtt).slice(0, this.lowestToAverage);
    const candidate = lowest.reduce((sum, s) => sum + s.offset, 0) / lowest.length;
    if (!this.synced || this.samples.length <= this.lowestToAverage || Math.abs(candidate - this.offsetMs) >= this.hysteresisMs) {
      this.offsetMs = candidate;
    }
    this.bestRttMs = lowest[0].rtt;
    this.synced = true;
    return sample;
  }

  reset(): void {
    this.samples = [];
    this.offsetMs = 0;
    this.bestRttMs = 0;
    this.synced = false;
  }

  serverNow(): number {
    return this.now() + this.offsetMs;
  }
}
