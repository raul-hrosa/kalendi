import { INACTIVE_APPOINTMENT_STATUSES } from '@rhrosa/database';
import {
  availableDays,
  horizonRange,
  localDate,
  slotsForDay,
  type AvailabilityPort,
  type AvailabilityRules,
  type BookingPort,
  type BusyInterval,
  type CatalogPort,
} from '@rhrosa/engine';
import type { TenantTx } from '../database/types.js';

export function catalogPort(tx: TenantTx): CatalogPort {
  return {
    async listServices() {
      const rows = await tx.service.findMany({
        where: { active: true },
        orderBy: [{ sortOrder: 'asc' }, { name: 'asc' }],
      });
      return rows.map((s) => ({
        id: s.id,
        name: s.name,
        description: s.description,
        durationMinutes: s.durationMinutes,
        price: s.price?.toFixed(2) ?? null,
      }));
    },
    async listFaq() {
      const rows = await tx.faqEntry.findMany({
        where: { active: true },
        orderBy: [{ sortOrder: 'asc' }, { title: 'asc' }],
      });
      return rows.map((f) => ({
        id: f.id,
        title: f.title,
        answer: f.answer,
        keywords: f.keywords,
        source: f.source,
      }));
    },
  };
}

/** Agendamentos não cancelados entre `from` e `to` (a agenda é única por empresa). */
export async function loadBusy(tx: TenantTx, from: Date, to: Date): Promise<BusyInterval[]> {
  const rows = await tx.appointment.findMany({
    where: { status: { notIn: [...INACTIVE_APPOINTMENT_STATUSES] }, scheduledAt: { lt: to }, endsAt: { gt: from } },
    select: { scheduledAt: true, endsAt: true },
  });
  return rows.map((r) => ({ start: r.scheduledAt, end: r.endsAt }));
}

export function availabilityPort(tx: TenantTx, rules: AvailabilityRules): AvailabilityPort {
  return {
    async listDays(service, now) {
      const { from, to } = horizonRange(rules, now);
      return availableDays(rules, service.durationMinutes, now, await loadBusy(tx, from, to));
    },
    async listTimes(service, date, now) {
      const { from, to } = horizonRange(rules, now);
      return slotsForDay(rules, date, service.durationMinutes, now, await loadBusy(tx, from, to));
    },
  };
}

const EXCLUSION_VIOLATION = /23P01|appointments_no_overlap|exclusion constraint/i;

/**
 * Revalida o horário e cria o agendamento na transação do runner (spec 5.6).
 * O SAVEPOINT permite que uma colisão na constraint não derrube a transação inteira.
 */
export function bookingPort(
  tx: TenantTx,
  rules: AvailabilityRules,
  opts: { tenantId: string; contactId: string; conversationId: string; now: Date },
): BookingPort {
  return {
    async book({ serviceId, startsAt, endsAt, customerName }) {
      const duration = Math.round((endsAt.getTime() - startsAt.getTime()) / 60_000);
      const { from, to } = horizonRange(rules, opts.now);
      const day = localDate(startsAt, rules.timezone);
      const valid = slotsForDay(rules, day, duration, opts.now, [])
        .map((d) => d.getTime())
        .includes(startsAt.getTime());
      if (!valid || startsAt < from || startsAt >= to) return { ok: false, reason: 'SLOT_INVALID' };

      const busy = await loadBusy(tx, startsAt, endsAt);
      if (busy.length > 0) return { ok: false, reason: 'SLOT_TAKEN' };

      await tx.$executeRawUnsafe('SAVEPOINT booking');
      try {
        const appointment = await tx.appointment.create({
          data: {
            tenantId: opts.tenantId,
            contactId: opts.contactId,
            serviceId,
            conversationId: opts.conversationId,
            source: 'BOT',
            scheduledAt: startsAt,
            endsAt,
            notes: customerName ? `Agendado pelo bot em nome de ${customerName}` : null,
          },
          select: { id: true },
        });
        await tx.$executeRawUnsafe('RELEASE SAVEPOINT booking');
        return { ok: true, appointmentId: appointment.id };
      } catch (error) {
        await tx.$executeRawUnsafe('ROLLBACK TO SAVEPOINT booking');
        if (EXCLUSION_VIOLATION.test(String((error as Error).message))) {
          return { ok: false, reason: 'SLOT_TAKEN' };
        }
        throw error;
      }
    },
  };
}
