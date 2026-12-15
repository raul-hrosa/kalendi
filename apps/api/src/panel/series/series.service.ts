import { Inject, Injectable, Logger } from '@nestjs/common';
import {
  ERROR_CODES,
  type CreateSeriesRequest,
  type EndSeriesResult,
  type SeriesResult,
} from '@rhrosa/contracts';
import type { TenantScopedClient } from '@rhrosa/database';
import { addDays, localDate, slotsForDay, zonedTimeToUtc } from '@rhrosa/engine';
import { loadBusy } from '../../automation/ports.js';
import { loadTenant } from '../../automation/tenant-loader.js';
import { AppError } from '../../common/errors/app-error.js';
import { notFound } from '../../common/validation/id.pipe.js';
import { TENANT_PRISMA } from '../../database/database.module.js';
import { appointmentInclude, toAppointment } from '../views.js';
import { EXCLUSION_VIOLATION } from '../../common/slot-conflict.js';
import { MeetService } from '../../google/meet.service.js';

const SERIES_ENDED_REASON = 'Atendimento recorrente encerrado';

/** Dia da semana ISO (1 = segunda ... 7 = domingo) de uma data local. */
function isoWeekday(date: string): number {
  const [y, m, d] = date.split('-').map(Number) as [number, number, number];
  const day = new Date(Date.UTC(y, m - 1, d)).getUTCDay();
  return day === 0 ? 7 : day;
}

/** Séries semanais de sessões: cada data é uma sessão independente. */
@Injectable()
export class SeriesService {
  private readonly log = new Logger(SeriesService.name);

  constructor(
    @Inject(TENANT_PRISMA) private readonly prisma: TenantScopedClient,
    private readonly meet: MeetService,
  ) {}

  async create(tenantId: string, body: CreateSeriesRequest): Promise<SeriesResult> {
    const result = await this.createSessions(tenantId, body);
    // Segundo plano: o psicólogo não espera dezenas de chamadas ao Google. O MeetService abre o
    // próprio contexto da empresa e o que faltar é completado quando a agenda é aberta.
    if (body.modality === 'ONLINE' && result.created.length > 0) {
      void this.meet
        .ensureMany(tenantId, result.created.map((a) => a.id))
        .catch((e: Error) => this.log.warn(`Meet do atendimento recorrente: ${e.message}`));
    }
    return result;
  }

  private async createSessions(tenantId: string, body: CreateSeriesRequest): Promise<SeriesResult> {
    const now = new Date();
    return this.prisma.$transaction(async (tx) => {
      const [contact, service] = await Promise.all([
        tx.contact.findFirst({ where: { id: body.contactId, erasedAt: null } }),
        tx.service.findUnique({ where: { id: body.serviceId } }),
      ]);
      if (!contact) throw notFound('Contato');
      if (!service) throw notFound('Serviço');
      if (!service.active) {
        throw new AppError(ERROR_CODES.VALIDATION_FAILED, 'Este serviço está desativado', 400);
      }

      const { rules } = await loadTenant(tx, tenantId);
      // Mesma regra do painel: sem antecedência mínima; passado é tratado à parte.
      const adminRules = { ...rules, minLeadMinutes: 0 };
      let date = body.startsOn ?? localDate(now, rules.timezone);
      while (isoWeekday(date) !== body.weekday) date = addDays(date, 1);

      const series = await tx.appointmentSeries.create({
        data: {
          tenantId,
          contactId: contact.id,
          serviceId: service.id,
          weekday: body.weekday,
          startTime: body.startTime,
          modality: body.modality,
          startsOn: new Date(`${date}T00:00:00Z`),
          sessionCount: body.count,
        },
      });

      const createdIds: string[] = [];
      const skipped: SeriesResult['skipped'] = [];
      for (let n = 0; n < body.count; n++, date = addDays(date, 7)) {
        const startsAt = zonedTimeToUtc(date, body.startTime, rules.timezone);
        if (startsAt.getTime() < now.getTime()) {
          skipped.push({ date, reason: 'PAST' });
          continue;
        }
        const onGrid = slotsForDay(adminRules, date, service.durationMinutes, now, [])
          .map((d) => d.getTime())
          .includes(startsAt.getTime());
        if (!onGrid) {
          skipped.push({ date, reason: 'OUTSIDE_HOURS' });
          continue;
        }
        const endsAt = new Date(startsAt.getTime() + service.durationMinutes * 60_000);
        if ((await loadBusy(tx, startsAt, endsAt)).length > 0) {
          skipped.push({ date, reason: 'BUSY' });
          continue;
        }
        // Savepoint por sessão: uma colisão simultânea não aborta a transação inteira.
        await tx.$executeRawUnsafe('SAVEPOINT series_session');
        try {
          const row = await tx.appointment.create({
            data: {
              tenantId,
              contactId: contact.id,
              serviceId: service.id,
              seriesId: series.id,
              source: 'ADMIN',
              modality: body.modality,
              scheduledAt: startsAt,
              endsAt,
            },
            select: { id: true },
          });
          await tx.$executeRawUnsafe('RELEASE SAVEPOINT series_session');
          createdIds.push(row.id);
        } catch (error) {
          await tx.$executeRawUnsafe('ROLLBACK TO SAVEPOINT series_session');
          if (!EXCLUSION_VIOLATION.test(String((error as Error).message))) throw error;
          skipped.push({ date, reason: 'BUSY' });
        }
      }

      if (createdIds.length === 0) {
        await tx.appointmentSeries.delete({ where: { id: series.id } });
        return { seriesId: null, created: [], skipped };
      }
      const rows = await tx.appointment.findMany({
        where: { id: { in: createdIds } },
        include: appointmentInclude,
        orderBy: { scheduledAt: 'asc' },
      });
      return { seriesId: series.id, created: rows.map(toAppointment), skipped };
    });
  }

  /** Encerra a série: cancela as sessões futuras ainda confirmadas; as demais ficam. */
  async end(tenantId: string, id: string): Promise<EndSeriesResult> {
    const series = await this.prisma.appointmentSeries.findUnique({ where: { id } });
    if (!series) throw notFound('Atendimento recorrente');
    const now = new Date();
    const withEvent = await this.prisma.appointment.findMany({
      where: {
        seriesId: id,
        status: 'CONFIRMED',
        scheduledAt: { gt: now },
        googleEventId: { not: null },
      },
      select: { id: true },
    });
    const [cancelled] = await this.prisma.$transaction([
      this.prisma.appointment.updateMany({
        where: { seriesId: id, status: 'CONFIRMED', scheduledAt: { gt: now } },
        data: { status: 'CANCELLED', cancelledAt: now, cancelReason: SERIES_ENDED_REASON },
      }),
      this.prisma.appointmentSeries.update({
        where: { id },
        data: { endedAt: series.endedAt ?? now },
      }),
    ]);
    await this.meet.releaseMany(tenantId, withEvent.map((a) => a.id));
    return { cancelled: cancelled.count };
  }
}

