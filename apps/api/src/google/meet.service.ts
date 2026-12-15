import { Inject, Injectable, Logger } from '@nestjs/common';
import type { BasePrismaClient } from '@rhrosa/database';
import { PRISMA } from '../database/database.module.js';
import {
  GOOGLE_CALENDAR,
  GoogleAuthRevokedError,
  GoogleEventGoneError,
  type GoogleCalendar,
} from './google-calendar.js';
import { GoogleConnectionService } from './google-connection.service.js';

export type EnsureResult = 'CREATED' | 'SKIPPED' | 'FAILED';

const CONCURRENCY = 3;
const BACKFILL_ALL_LIMIT = 200;

/**
 * Eventos do Google Agenda com link do Meet, um por sessão online confirmada.
 * Nada aqui lança: uma falha do Google nunca desfaz a ação do psicólogo.
 * Usa o client base com `tenantId` explícito, para rodar também fora de uma requisição.
 */
@Injectable()
export class MeetService {
  private readonly log = new Logger(MeetService.name);
  /** Sessões cujo evento está sendo criado agora: evita criar o mesmo evento duas vezes. */
  private readonly inflight = new Set<string>();

  constructor(
    @Inject(PRISMA) private readonly base: BasePrismaClient,
    @Inject(GOOGLE_CALENDAR) private readonly calendar: GoogleCalendar | null,
    private readonly connection: GoogleConnectionService,
  ) {
    this.connection.onConnected = (tenantId) => {
      void this.backfillAll(tenantId).catch((e) => this.log.warn(`backfill: ${(e as Error).message}`));
    };
  }

  async ensureLink(tenantId: string, appointmentId: string): Promise<EnsureResult> {
    if (!this.calendar || this.inflight.has(appointmentId)) return 'SKIPPED';
    this.inflight.add(appointmentId);
    try {
      const a = await this.base.appointment.findFirst({
        where: { id: appointmentId, tenantId },
        select: { scheduledAt: true, endsAt: true, status: true, modality: true, meetUrl: true, googleEventId: true },
      });
      if (!a || a.status !== 'CONFIRMED' || a.modality !== 'ONLINE' || a.meetUrl || a.googleEventId) {
        return 'SKIPPED';
      }
      const conn = await this.connection.load(tenantId);
      if (!conn) return 'SKIPPED';
      const { timezone } = await this.base.tenant.findUniqueOrThrow({
        where: { id: tenantId },
        select: { timezone: true },
      });
      let created: { eventId: string; meetUrl: string };
      try {
        created = await this.calendar.createMeetEvent(conn.refreshToken, {
          startsAt: a.scheduledAt,
          endsAt: a.endsAt,
          timezone,
          requestId: appointmentId,
        });
      } catch (e) {
        await this.handleFailure(tenantId, e);
        return 'FAILED';
      }
      // Só grava se ninguém colou um link à mão enquanto o Google respondia.
      const saved = await this.base.appointment.updateMany({
        where: { id: appointmentId, tenantId, meetUrl: null, googleEventId: null, status: 'CONFIRMED' },
        data: { meetUrl: created.meetUrl, googleEventId: created.eventId },
      });
      if (saved.count === 1) return 'CREATED';
      await this.calendar.deleteEvent(conn.refreshToken, created.eventId).catch(() => undefined);
      return 'SKIPPED';
    } catch (e) {
      this.log.warn(`ensureLink: ${(e as Error).message}`);
      return 'FAILED';
    } finally {
      this.inflight.delete(appointmentId);
    }
  }

  async ensureMany(tenantId: string, ids: string[]): Promise<void> {
    const queue = [...ids];
    const worker = async () => {
      for (let id = queue.shift(); id; id = queue.shift()) await this.ensureLink(tenantId, id);
    };
    await Promise.all(Array.from({ length: Math.min(CONCURRENCY, ids.length) }, worker));
  }

  /** Apaga os eventos de várias sessões canceladas, 3 por vez. */
  async releaseMany(tenantId: string, ids: string[]): Promise<void> {
    const queue = [...ids];
    const worker = async () => {
      for (let id = queue.shift(); id; id = queue.shift()) await this.onCancelled(tenantId, id);
    };
    await Promise.all(Array.from({ length: Math.min(CONCURRENCY, ids.length) }, worker));
  }

  /** O horário da sessão mudou: acompanha o evento. Evento que sumiu do Google limpa o link. */
  async onMoved(tenantId: string, appointmentId: string): Promise<void> {
    if (!this.calendar) return;
    try {
      const a = await this.base.appointment.findFirst({
        where: { id: appointmentId, tenantId },
        select: { scheduledAt: true, endsAt: true, googleEventId: true },
      });
      if (!a?.googleEventId) return;
      const conn = await this.connection.load(tenantId);
      if (!conn) return;
      const { timezone } = await this.base.tenant.findUniqueOrThrow({
        where: { id: tenantId },
        select: { timezone: true },
      });
      try {
        await this.calendar.moveEvent(conn.refreshToken, a.googleEventId, {
          startsAt: a.scheduledAt,
          endsAt: a.endsAt,
          timezone,
        });
      } catch (e) {
        if (e instanceof GoogleEventGoneError) {
          await this.base.appointment.updateMany({
            where: { id: appointmentId, tenantId },
            data: { meetUrl: null, googleEventId: null },
          });
        } else await this.handleFailure(tenantId, e);
      }
    } catch (e) {
      this.log.warn(`onMoved: ${(e as Error).message}`);
    }
  }

  /** Sessão cancelada: apaga o evento e limpa o link. */
  onCancelled(tenantId: string, appointmentId: string): Promise<void> {
    return this.release(tenantId, appointmentId, { clearLink: true });
  }

  /**
   * Apaga o evento que criamos. `clearLink: false` mantém o `meetUrl` (o psicólogo colou um
   * link próprio ou mudou a sessão de modalidade e quer outro tratamento do link).
   */
  async release(tenantId: string, appointmentId: string, opts: { clearLink: boolean }): Promise<void> {
    try {
      const a = await this.base.appointment.findFirst({
        where: { id: appointmentId, tenantId },
        select: { googleEventId: true },
      });
      if (!a?.googleEventId) return;
      const clear = () =>
        this.base.appointment.updateMany({
          where: { id: appointmentId, tenantId },
          data: opts.clearLink ? { meetUrl: null, googleEventId: null } : { googleEventId: null },
        });
      const conn = this.calendar ? await this.connection.load(tenantId) : null;
      if (!this.calendar || !conn) {
        await clear(); // sem como apagar: o evento fica no Google, mas deixamos de apontar para ele
        return;
      }
      try {
        await this.calendar.deleteEvent(conn.refreshToken, a.googleEventId);
      } catch (e) {
        await this.handleFailure(tenantId, e);
        if (!(e instanceof GoogleAuthRevokedError)) return; // temporário: tenta de novo na próxima
      }
      await clear();
    } catch (e) {
      this.log.warn(`release: ${(e as Error).message}`);
    }
  }

  /** Completa os links que faltam na semana vista (até `max`), sem segurar quem pediu. */
  async backfillWeek(tenantId: string, from: Date, to: Date, max = 10): Promise<void> {
    if (!(await this.connected(tenantId))) return;
    const rows = await this.base.appointment.findMany({
      where: this.missing(tenantId, { gte: new Date(Math.max(from.getTime(), Date.now())), lt: to }),
      orderBy: { scheduledAt: 'asc' },
      take: max,
      select: { id: true },
    });
    await this.ensureMany(tenantId, rows.map((r) => r.id));
  }

  /** Ao conectar a conta: sessões futuras online confirmadas que já existiam. */
  async backfillAll(tenantId: string): Promise<void> {
    if (!(await this.connected(tenantId))) return;
    const rows = await this.base.appointment.findMany({
      where: this.missing(tenantId, { gte: new Date() }),
      orderBy: { scheduledAt: 'asc' },
      take: BACKFILL_ALL_LIMIT,
      select: { id: true },
    });
    await this.ensureMany(tenantId, rows.map((r) => r.id));
  }

  /** Sem Google ligado ou sem conta conectada, não há o que preencher (nem consulta ao banco). */
  private async connected(tenantId: string): Promise<boolean> {
    return this.calendar !== null && (await this.connection.load(tenantId)) !== null;
  }

  private missing(tenantId: string, scheduledAt: { gte: Date; lt?: Date }) {
    return {
      tenantId,
      status: 'CONFIRMED' as const,
      modality: 'ONLINE' as const,
      meetUrl: null,
      googleEventId: null,
      scheduledAt,
    };
  }

  private async handleFailure(tenantId: string, e: unknown): Promise<void> {
    if (e instanceof GoogleAuthRevokedError) await this.connection.markBroken(tenantId);
    else this.log.warn(`Google Agenda: ${(e as Error).message}`);
  }
}
