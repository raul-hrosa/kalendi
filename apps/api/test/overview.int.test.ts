import type { INestApplication } from '@nestjs/common';
import { addDays, localDate, zonedTimeToUtc } from '@rhrosa/engine';
import request from 'supertest';
import { afterAll, beforeAll, describe, expect, it } from 'vitest';
import { createApp, createTenant, createUser, db, dropTenants, login } from './support.js';

const TZ = 'America/Sao_Paulo';
let app: INestApplication;
let http: ReturnType<typeof request>;

interface Ctx {
  cookie: string;
  tenantId: string;
  contactId: string;
  serviceId: string;
}

async function psychologist(): Promise<Ctx> {
  const { tenant } = await createTenant('PSYCHOLOGIST', 'ov');
  const user = await createUser({ tenantIds: [tenant.id], name: 'Helena' });
  const { cookie } = await login(app, user.email);
  const contact = await db.contact.create({
    data: { tenantId: tenant.id, phone: '+5511900000003', name: 'Marina' },
  });
  const service = await db.service.findFirstOrThrow({ where: { tenantId: tenant.id } });
  return { cookie, tenantId: tenant.id, contactId: contact.id, serviceId: service.id };
}

const today = () => localDate(new Date(), TZ);
const mondayOfWeek = (offsetWeeks = 0) => {
  const t = today();
  const [y, m, d] = t.split('-').map(Number) as [number, number, number];
  const iso = new Date(Date.UTC(y, m - 1, d)).getUTCDay() || 7;
  return addDays(t, -(iso - 1) + offsetWeeks * 7);
};
/** Instante local: `date` (YYYY-MM-DD) às `time`. */
const at = (date: string, time: string) => zonedTimeToUtc(date, time, TZ);

async function add(
  c: Ctx,
  start: Date,
  status: 'CONFIRMED' | 'COMPLETED' | 'CANCELLED' | 'NO_SHOW',
  extra: { paid?: boolean; serviceId?: string } = {},
) {
  return db.appointment.create({
    data: {
      tenantId: c.tenantId,
      contactId: c.contactId,
      serviceId: extra.serviceId ?? c.serviceId,
      source: 'ADMIN',
      status,
      paid: extra.paid ?? false,
      scheduledAt: start,
      endsAt: new Date(start.getTime() + 50 * 60_000),
    },
  });
}

const overview = async (c: Ctx) =>
  (await http.get('/api/v1/overview').set('Cookie', c.cookie).expect(200)).body;

beforeAll(async () => {
  app = await createApp();
  http = request(app.getHttpServer());
});

afterAll(async () => {
  await dropTenants();
  await app?.close();
});

describe('visão geral', () => {
  it('empresa sem sessões devolve zeros, comparecimento 100 e listas vazias', async () => {
    const c = await psychologist();
    const o = await overview(c);
    expect(o.kpis).toEqual({
      sessionsToday: 0,
      sessionsThisWeek: 0,
      sessionsPrevWeek: 0,
      attendance30d: { percent: 100, noShows: 0, total: 0 },
      receivable: { cents: 0, count: 0 },
    });
    expect(o.today).toEqual([]);
    expect(o.next).toEqual([]);
    expect(o.weekly).toHaveLength(8);
    expect(o.weekly.every((w: { completed: number; scheduled: number }) => w.completed === 0 && w.scheduled === 0)).toBe(true);
    expect(o.finance).toMatchObject({ receivedCents: 0, receivableCents: 0, forecastCents: 0 });
  });

  it('o gráfico tem 8 semanas começando na segunda, de 5 atrás a 2 à frente', async () => {
    const c = await psychologist();
    const o = await overview(c);
    const starts = o.weekly.map((w: { weekStart: string }) => w.weekStart);
    expect(starts[0]).toBe(mondayOfWeek(-5));
    expect(starts[5]).toBe(mondayOfWeek(0));
    expect(starts[7]).toBe(mondayOfWeek(2));
  });

  it('conta hoje e a semana, ignorando canceladas', async () => {
    const c = await psychologist();
    await add(c, at(today(), '08:00'), 'CONFIRMED');
    await add(c, at(today(), '20:00'), 'COMPLETED');
    await add(c, at(today(), '21:00'), 'CANCELLED');
    await add(c, at(addDays(mondayOfWeek(-1), 1), '09:00'), 'COMPLETED');
    await add(c, at(addDays(mondayOfWeek(-1), 2), '09:00'), 'CANCELLED');
    const o = await overview(c);
    expect(o.kpis.sessionsToday).toBe(2);
    expect(o.today.map((a: { status: string }) => a.status)).toEqual(['CONFIRMED', 'COMPLETED']);
    expect(o.kpis.sessionsPrevWeek).toBe(1);
    expect(o.kpis.sessionsThisWeek).toBeGreaterThanOrEqual(2);
    const prev = o.weekly.find((w: { weekStart: string }) => w.weekStart === mondayOfWeek(-1));
    expect(prev).toMatchObject({ completed: 1, scheduled: 0 });
  });

  it('comparecimento: realizadas ÷ (realizadas + faltas), sem contar canceladas', async () => {
    const c = await psychologist();
    for (const [n, status] of (['COMPLETED', 'COMPLETED', 'COMPLETED', 'NO_SHOW', 'CANCELLED'] as const).entries()) {
      await add(c, at(addDays(today(), -(n + 2)), '10:00'), status);
    }
    const o = await overview(c);
    expect(o.kpis.attendance30d).toEqual({ percent: 75, noShows: 1, total: 4 });
  });

  it('a receber soma só realizadas não pagas, com preço do serviço (nulo vale 0)', async () => {
    const c = await psychologist();
    const free = await db.service.create({
      data: { tenantId: c.tenantId, name: 'Cortesia', durationMinutes: 50, price: null },
    });
    await add(c, at(addDays(today(), -3), '09:00'), 'COMPLETED');
    await add(c, at(addDays(today(), -4), '09:00'), 'COMPLETED');
    await add(c, at(addDays(today(), -5), '09:00'), 'COMPLETED', { paid: true });
    await add(c, at(addDays(today(), -6), '09:00'), 'COMPLETED', { serviceId: free.id });
    await add(c, at(addDays(today(), -7), '09:00'), 'CONFIRMED');
    const o = await overview(c);
    expect(o.kpis.receivable).toEqual({ cents: 2 * 18000, count: 3 });
  });

  it('financeiro do mês: recebido, a receber e previsão das confirmadas futuras', async () => {
    const c = await psychologist();
    const t = today();
    const month = t.slice(0, 7);
    const first = `${month}-01`;
    await add(c, at(first, '07:00'), 'COMPLETED', { paid: true });
    await add(c, at(first, '08:00'), 'COMPLETED');
    const lastDay = (() => {
      const [y, m] = month.split('-').map(Number) as [number, number];
      return `${month}-${String(new Date(Date.UTC(y, m, 0)).getUTCDate()).padStart(2, '0')}`;
    })();
    const future = at(lastDay, '23:00');
    await add(c, future, 'CONFIRMED');
    const o = await overview(c);
    expect(o.finance.month).toBe(month);
    expect(o.finance.receivedCents).toBe(18000);
    expect(o.finance.receivableCents).toBe(18000);
    expect(o.finance.forecastCents).toBe(future.getTime() > Date.now() ? 18000 : 0);
  });

  it('próximas sessões: até 4, confirmadas, depois de hoje', async () => {
    const c = await psychologist();
    for (let n = 1; n <= 6; n++) await add(c, at(addDays(today(), n), '10:00'), 'CONFIRMED');
    await add(c, at(addDays(today(), 1), '11:00'), 'CANCELLED');
    const o = await overview(c);
    expect(o.next).toHaveLength(4);
    expect(o.next.every((a: { status: string }) => a.status === 'CONFIRMED')).toBe(true);
    const dates = o.next.map((a: { scheduledAt: string }) => localDate(new Date(a.scheduledAt), TZ));
    expect(dates).toEqual([1, 2, 3, 4].map((n) => addDays(today(), n)));
  });

  it('nunca mostra sessão de outra empresa', async () => {
    const a = await psychologist();
    const b = await psychologist();
    await add(b, at(today(), '08:00'), 'COMPLETED');
    await add(b, at(addDays(today(), 1), '08:00'), 'CONFIRMED');
    const o = await overview(a);
    expect(o.kpis.sessionsToday).toBe(0);
    expect(o.kpis.receivable).toEqual({ cents: 0, count: 0 });
    expect(o.today).toEqual([]);
    expect(o.next).toEqual([]);
  });
});
