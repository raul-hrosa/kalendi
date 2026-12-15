import {
  GoogleEventGoneError,
  type GoogleCalendar,
} from '../src/google/google-calendar.js';

type Call =
  | { op: 'create'; refreshToken: string; requestId: string; startsAt: Date; endsAt: Date }
  | { op: 'move'; eventId: string; startsAt: Date; endsAt: Date }
  | { op: 'delete'; eventId: string }
  | { op: 'revoke'; refreshToken: string };

/** Google falso para os testes: grava as chamadas e deixa programar falhas. */
export class FakeGoogleCalendar implements GoogleCalendar {
  calls: Call[] = [];
  events = new Set<string>();
  private n = 0;
  /** Quantas chamadas estão em andamento agora e o pico, para testar a concorrência. */
  inflight = 0;
  peak = 0;
  delayMs = 0;
  private failures: Error[] = [];
  /** Faz as próximas chamadas (create/move/delete) falharem com este erro, na ordem. */
  failNext(...errors: Error[]) {
    this.failures.push(...errors);
  }
  /** Programa o código que `exchangeCode` aceita e o resultado. */
  codes = new Map<string, { refreshToken: string; googleEmail: string }>();

  buildAuthUrl(state: string) {
    return `https://accounts.google.test/auth?state=${encodeURIComponent(state)}`;
  }
  async exchangeCode(code: string) {
    const r = this.codes.get(code);
    if (!r) throw new Error('código desconhecido');
    return r;
  }
  private async run<T>(fn: () => T): Promise<T> {
    this.inflight++;
    this.peak = Math.max(this.peak, this.inflight);
    try {
      if (this.delayMs) await new Promise((r) => setTimeout(r, this.delayMs));
      const failure = this.failures.shift();
      if (failure) throw failure;
      return fn();
    } finally {
      this.inflight--;
    }
  }
  createMeetEvent(
    refreshToken: string,
    i: { startsAt: Date; endsAt: Date; timezone: string; requestId: string },
  ) {
    return this.run(() => {
      const eventId = `evt-${++this.n}`;
      this.events.add(eventId);
      this.calls.push({ op: 'create', refreshToken, requestId: i.requestId, startsAt: i.startsAt, endsAt: i.endsAt });
      return { eventId, meetUrl: `https://meet.google.com/fake-${this.n}` };
    });
  }
  moveEvent(_rt: string, eventId: string, i: { startsAt: Date; endsAt: Date; timezone: string }) {
    return this.run(() => {
      if (!this.events.has(eventId)) throw new GoogleEventGoneError('sumiu');
      this.calls.push({ op: 'move', eventId, startsAt: i.startsAt, endsAt: i.endsAt });
    });
  }
  deleteEvent(_rt: string, eventId: string) {
    return this.run(() => {
      this.events.delete(eventId);
      this.calls.push({ op: 'delete', eventId });
    });
  }
  async revoke(refreshToken: string) {
    this.calls.push({ op: 'revoke', refreshToken });
  }
  count(op: Call['op']) {
    return this.calls.filter((c) => c.op === op).length;
  }
}
