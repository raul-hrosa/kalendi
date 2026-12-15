import type { INestApplication } from '@nestjs/common';
import request from 'supertest';
import { afterAll, beforeAll, describe, expect, it } from 'vitest';
import { createApp, createTenant, createUser, db, dropTenants, login } from './support.js';

let app: INestApplication;
let http: ReturnType<typeof request>;

interface Ctx {
  cookie: string;
  tenantId: string;
  contactId: string;
  serviceId: string;
}

const api = (p: string) => `/api/v1${p}`;
const post = (c: Ctx, p: string, body?: object) =>
  http.post(api(p)).set('Cookie', c.cookie).send(body);
const patch = (c: Ctx, p: string, body?: object) =>
  http.patch(api(p)).set('Cookie', c.cookie).send(body);

async function psychologist(timezone?: string): Promise<Ctx> {
  const { tenant } = await createTenant('PSYCHOLOGIST', 'ser');
  if (timezone) await db.tenant.update({ where: { id: tenant.id }, data: { timezone } });
  const user = await createUser({ tenantIds: [tenant.id], name: 'Helena' });
  const { cookie } = await login(app, user.email);
  const contact = await db.contact.create({
    data: { tenantId: tenant.id, phone: '+5511900000002', name: 'Marina' },
  });
  const service = await db.service.findFirstOrThrow({ where: { tenantId: tenant.id } });
  return { cookie, tenantId: tenant.id, contactId: contact.id, serviceId: service.id };
}

const body = (c: Ctx, over: object = {}) => ({
  contactId: c.contactId,
  serviceId: c.serviceId,
  weekday: 1,
  startTime: '10:00',
  count: 8,
  startsOn: '2031-03-03',
  ...over,
});

const localHour = (iso: string, timeZone: string) =>
  new Intl.DateTimeFormat('en-GB', { timeZone, hour: '2-digit', minute: '2-digit', hour12: false }).format(
    new Date(iso),
  );

beforeAll(async () => {
  app = await createApp();
  http = request(app.getHttpServer());
});

afterAll(async () => {
  await dropTenants();
  await app?.close();
});

describe('série semanal', () => {
  it('cria 8 sessões semanais no mesmo horário local, todas confirmadas e na mesma série', async () => {
    const c = await psychologist();
    const res = await post(c, '/appointment-series', body(c)).expect(201);
    expect(res.body.skipped).toEqual([]);
    expect(res.body.created).toHaveLength(8);
    const ids = new Set(res.body.created.map((a: { seriesId: string }) => a.seriesId));
    expect(ids).toEqual(new Set([res.body.seriesId]));
    for (const a of res.body.created) {
      expect(a.status).toBe('CONFIRMED');
      expect(a.source).toBe('ADMIN');
      expect(localHour(a.scheduledAt, 'America/Sao_Paulo')).toBe('10:00');
    }
    const first = new Date(res.body.created[0].scheduledAt).getTime();
    expect(new Date(res.body.created[1].scheduledAt).getTime() - first).toBe(7 * 86_400_000);
    const series = await db.appointmentSeries.findUniqueOrThrow({ where: { id: res.body.seriesId } });
    expect(series).toMatchObject({ weekday: 1, startTime: '10:00', sessionCount: 8 });
  });

  it('data ocupada vira BUSY e as demais são criadas', async () => {
    const c = await psychologist();
    const start = new Date('2031-06-10T13:00:00Z'); // terça, 10:00 em São Paulo
    await db.appointment.create({
      data: {
        tenantId: c.tenantId,
        contactId: c.contactId,
        serviceId: c.serviceId,
        source: 'ADMIN',
        scheduledAt: start,
        endsAt: new Date(start.getTime() + 50 * 60_000),
      },
    });
    const res = await post(c, '/appointment-series', body(c, { weekday: 2, count: 4, startsOn: '2031-06-03' })).expect(201);
    expect(res.body.skipped).toEqual([{ date: '2031-06-10', reason: 'BUSY' }]);
    expect(res.body.created).toHaveLength(3);
  });

  it('dia sem atendimento, horário de almoço e datas passadas são ignorados com o motivo', async () => {
    const c = await psychologist();
    const sat = await post(c, '/appointment-series', body(c, { weekday: 6, count: 2 })).expect(201);
    expect(sat.body.created).toEqual([]);
    expect(sat.body.seriesId).toBeNull();
    expect(sat.body.skipped.map((s: { reason: string }) => s.reason)).toEqual(['OUTSIDE_HOURS', 'OUTSIDE_HOURS']);
    const lunch = await post(c, '/appointment-series', body(c, { startTime: '12:30', count: 1 })).expect(201);
    expect(lunch.body.skipped[0].reason).toBe('OUTSIDE_HOURS');
    const past = await post(c, '/appointment-series', body(c, { startsOn: '2020-01-06', count: 2 })).expect(201);
    expect(past.body.skipped.map((s: { reason: string }) => s.reason)).toEqual(['PAST', 'PAST']);
    expect(await db.appointmentSeries.count({ where: { tenantId: c.tenantId } })).toBe(0);
  });

  it('mantém o horário local ao atravessar a troca de horário de verão', async () => {
    const tz = 'America/New_York';
    const c = await psychologist(tz);
    // 2031-03-09 é a troca (EST → EDT): a série de segundas cruza essa data.
    const res = await post(c, '/appointment-series', body(c, { startsOn: '2031-02-24', count: 4 })).expect(201);
    expect(res.body.created).toHaveLength(4);
    const instants = res.body.created.map((a: { scheduledAt: string }) => a.scheduledAt);
    expect(instants.map((i: string) => localHour(i, tz))).toEqual(['10:00', '10:00', '10:00', '10:00']);
    const gaps = instants.slice(1).map((i: string, n: number) => new Date(i).getTime() - new Date(instants[n]).getTime());
    expect(new Set(gaps).size).toBe(2); // uma semana é 1h mais curta na troca
  });

  it('duas criações simultâneas no mesmo horário não geram erro e não duplicam sessões', async () => {
    const c = await psychologist();
    const payload = body(c, { count: 3, startsOn: '2031-09-01' });
    const [a, b] = await Promise.all([
      post(c, '/appointment-series', payload),
      post(c, '/appointment-series', payload),
    ]);
    expect([a.status, b.status]).toEqual([201, 201]);
    const rows = await db.appointment.findMany({ where: { tenantId: c.tenantId, status: 'CONFIRMED' } });
    expect(rows).toHaveLength(3);
    expect(new Set(rows.map((r) => r.scheduledAt.toISOString())).size).toBe(3);
  });

  it('exige contato e serviço da própria empresa', async () => {
    const c = await psychologist();
    const other = await psychologist();
    await post(c, '/appointment-series', body(c, { contactId: other.contactId })).expect(404);
    await post(c, '/appointment-series', body(c, { serviceId: other.serviceId })).expect(404);
    await post(c, '/appointment-series', body(c, { weekday: 8 })).expect(400);
    await post(c, '/appointment-series', body(c, { startTime: '25:99' })).expect(400);
    await post(c, '/appointment-series', body(c, { count: 0 })).expect(400);
  });
});

describe('encerrar e cancelar dentro da série', () => {
  it('cancelar uma sessão avulsa não altera as outras', async () => {
    const c = await psychologist();
    const res = await post(c, '/appointment-series', body(c, { count: 4 })).expect(201);
    const [one, ...rest] = res.body.created as { id: string }[];
    await patch(c, `/appointments/${one!.id}/cancel`, { reason: 'Feriado' }).expect(200);
    const rows = await db.appointment.findMany({ where: { id: { in: rest.map((r) => r.id) } } });
    expect(rows.every((r) => r.status === 'CONFIRMED')).toBe(true);
    const detail = await db.appointment.findUniqueOrThrow({ where: { id: one!.id } });
    expect(detail).toMatchObject({ status: 'CANCELLED', cancelReason: 'Feriado', seriesId: res.body.seriesId });
  });

  it('encerrar cancela só as futuras confirmadas e preserva realizadas e passadas', async () => {
    const c = await psychologist();
    const res = await post(c, '/appointment-series', body(c, { count: 4 })).expect(201);
    const ids = res.body.created.map((a: { id: string }) => a.id) as string[];
    await patch(c, `/appointments/${ids[0]}`, { status: 'COMPLETED' }).expect(200);
    const past = new Date('2020-01-06T13:00:00Z');
    const old = await db.appointment.create({
      data: {
        tenantId: c.tenantId,
        contactId: c.contactId,
        serviceId: c.serviceId,
        seriesId: res.body.seriesId,
        source: 'ADMIN',
        scheduledAt: past,
        endsAt: new Date(past.getTime() + 50 * 60_000),
      },
    });

    const end = await post(c, `/appointment-series/${res.body.seriesId}/end`).expect(201);
    expect(end.body).toEqual({ cancelled: 3 });

    const after = await db.appointment.findMany({ where: { seriesId: res.body.seriesId } });
    const byId = new Map(after.map((a) => [a.id, a]));
    expect(byId.get(ids[0]!)!.status).toBe('COMPLETED');
    expect(byId.get(old.id)!.status).toBe('CONFIRMED');
    for (const id of ids.slice(1)) {
      expect(byId.get(id)).toMatchObject({ status: 'CANCELLED', cancelReason: 'Atendimento recorrente encerrado' });
    }
    const series = await db.appointmentSeries.findUniqueOrThrow({ where: { id: res.body.seriesId } });
    expect(series.endedAt).not.toBeNull();
    await post(c, `/appointment-series/${res.body.seriesId}/end`).expect(201);
  });

  it('série de outra empresa não existe (404)', async () => {
    const c = await psychologist();
    const other = await psychologist();
    const res = await post(other, '/appointment-series', body(other, { count: 1 })).expect(201);
    await post(c, `/appointment-series/${res.body.seriesId}/end`).expect(404);
  });
});
