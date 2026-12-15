import { Inject, Injectable } from '@nestjs/common';
import type { Overview } from '@rhrosa/contracts';
import { INACTIVE_APPOINTMENT_STATUSES, type Prisma, type TenantScopedClient } from '@rhrosa/database';
import { addDays, localDate, zonedTimeToUtc } from '@rhrosa/engine';
import { TENANT_PRISMA } from '../../database/database.module.js';
import { expirePending } from '../appointments/pending-expiry.js';
import { appointmentInclude, toAppointment } from '../views.js';

const WEEKS_BACK = 5;
const WEEKS_AHEAD = 2;

/** Dia da semana ISO (1 = segunda ... 7 = domingo) de uma data local. */
function isoWeekday(date: string): number {
  const [y, m, d] = date.split('-').map(Number) as [number, number, number];
  return new Date(Date.UTC(y, m - 1, d)).getUTCDay() || 7;
}

function nextMonthStart(month: string): string {
  const [y, m] = month.split('-').map(Number) as [number, number];
  return m === 12 ? `${y + 1}-01-01` : `${y}-${String(m + 1).padStart(2, '0')}-01`;
}

/** Indicadores do painel do psicólogo: consultas agregadas, no fuso da empresa. */
@Injectable()
export class OverviewService {
  constructor(@Inject(TENANT_PRISMA) private readonly prisma: TenantScopedClient) {}

  async overview(tenantId: string): Promise<Overview> {
    const { timezone } = await this.prisma.tenant.findUniqueOrThrow({ where: { id: tenantId } });
    const now = new Date();
    await this.prisma.$transaction((tx) => expirePending(tx, now));
    const startOf = (date: string) => zonedTimeToUtc(date, '00:00', timezone);

    const today = localDate(now, timezone);
    const thisMonday = addDays(today, -(isoWeekday(today) - 1));
    const month = today.slice(0, 7);
    const weekStarts = Array.from({ length: WEEKS_BACK + 1 + WEEKS_AHEAD }, (_, n) =>
      addDays(thisMonday, (n - WEEKS_BACK) * 7),
    );

    // Sessão de verdade: pedido pendente, recusado ou expirado não conta (o pendente aparece à parte).
    const live = {
      status: { notIn: [...INACTIVE_APPOINTMENT_STATUSES, 'PENDING'] },
    } satisfies Prisma.AppointmentWhereInput;
    const between = (from: string, to: string): Prisma.AppointmentWhereInput => ({
      scheduledAt: { gte: startOf(from), lt: startOf(to) },
    });
    const thirtyDaysAgo = new Date(now.getTime() - 30 * 24 * 60 * 60_000);

    const [
      sessionsToday,
      sessionsThisWeek,
      sessionsPrevWeek,
      attendance,
      weekly,
      todayRows,
      nextRows,
      receivable,
      received,
      monthReceivable,
      forecast,
      pendingCount,
      pendingRows,
    ] = await Promise.all([
      this.prisma.appointment.count({ where: { ...live, ...between(today, addDays(today, 1)) } }),
      this.prisma.appointment.count({ where: { ...live, ...between(thisMonday, addDays(thisMonday, 7)) } }),
      this.prisma.appointment.count({
        where: { ...live, ...between(addDays(thisMonday, -7), thisMonday) },
      }),
      this.prisma.appointment.groupBy({
        by: ['status'],
        where: {
          status: { in: ['COMPLETED', 'NO_SHOW'] },
          scheduledAt: { gte: thirtyDaysAgo, lte: now },
        },
        _count: { _all: true },
      }),
      Promise.all(
        weekStarts.map((weekStart) =>
          this.prisma.appointment.groupBy({
            by: ['status'],
            where: { status: { in: ['COMPLETED', 'CONFIRMED'] }, ...between(weekStart, addDays(weekStart, 7)) },
            _count: { _all: true },
          }),
        ),
      ),
      this.prisma.appointment.findMany({
        where: { ...live, ...between(today, addDays(today, 1)) },
        include: appointmentInclude,
        orderBy: [{ scheduledAt: 'asc' }, { id: 'asc' }],
      }),
      this.prisma.appointment.findMany({
        where: { status: 'CONFIRMED', scheduledAt: { gte: startOf(addDays(today, 1)) } },
        include: appointmentInclude,
        orderBy: [{ scheduledAt: 'asc' }, { id: 'asc' }],
        take: 4,
      }),
      this.money({ status: 'COMPLETED', paid: false }),
      this.money({ status: 'COMPLETED', paid: true, ...between(`${month}-01`, nextMonthStart(month)) }),
      this.money({ status: 'COMPLETED', paid: false, ...between(`${month}-01`, nextMonthStart(month)) }),
      this.money({
        status: 'CONFIRMED',
        scheduledAt: { gt: now, lt: startOf(nextMonthStart(month)) },
      }),
      this.prisma.appointment.count({ where: { status: 'PENDING' } }),
      this.prisma.appointment.findMany({
        where: { status: 'PENDING' },
        include: appointmentInclude,
        orderBy: [{ createdAt: 'asc' }, { id: 'asc' }],
        take: 5,
      }),
    ]);

    const counted = (rows: { status: string; _count: { _all: number } }[], status: string) =>
      rows.find((r) => r.status === status)?._count._all ?? 0;
    const completed = counted(attendance, 'COMPLETED');
    const noShows = counted(attendance, 'NO_SHOW');
    const total = completed + noShows;

    return {
      timezone,
      kpis: {
        sessionsToday,
        sessionsThisWeek,
        sessionsPrevWeek,
        attendance30d: {
          percent: total === 0 ? 100 : Math.round((completed / total) * 100),
          noShows,
          total,
        },
        receivable: { cents: receivable.cents, count: receivable.count },
      },
      weekly: weekStarts.map((weekStart, n) => ({
        weekStart,
        completed: counted(weekly[n]!, 'COMPLETED'),
        scheduled: counted(weekly[n]!, 'CONFIRMED'),
      })),
      today: todayRows.map(toAppointment),
      next: nextRows.map(toAppointment),
      pendingRequests: { count: pendingCount, items: pendingRows.map(toAppointment) },
      finance: {
        month,
        receivedCents: received.cents,
        receivableCents: monthReceivable.cents,
        forecastCents: forecast.cents,
      },
    };
  }

  /** Soma em centavos (preço do serviço × sessões) sem carregar as sessões. */
  private async money(where: Prisma.AppointmentWhereInput): Promise<{ cents: number; count: number }> {
    const groups = await this.prisma.appointment.groupBy({
      by: ['serviceId'],
      where,
      _count: { _all: true },
    });
    if (groups.length === 0) return { cents: 0, count: 0 };
    const services = await this.prisma.service.findMany({
      where: { id: { in: groups.map((g) => g.serviceId) } },
      select: { id: true, price: true },
    });
    const price = new Map(services.map((s) => [s.id, s.price ? Math.round(Number(s.price) * 100) : 0]));
    return groups.reduce(
      (acc, g) => ({
        cents: acc.cents + (price.get(g.serviceId) ?? 0) * g._count._all,
        count: acc.count + g._count._all,
      }),
      { cents: 0, count: 0 },
    );
  }
}
