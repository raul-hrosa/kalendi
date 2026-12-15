import type { INestApplication } from '@nestjs/common';
import request from 'supertest';
import { afterAll, beforeAll, beforeEach, describe, expect, it } from 'vitest';
import { encryptSecret } from '../src/channels/channel-secrets.js';
import { GOOGLE_CALENDAR, GoogleTemporaryError } from '../src/google/google-calendar.js';
import { GoogleConnectionService } from '../src/google/google-connection.service.js';
import { FakeGoogleCalendar } from './fake-google-calendar.js';
import { createApp, createTenant, createUser, db, dropTenants, login } from './support.js';

process.env['GOOGLE_CLIENT_ID'] = 'cid';
process.env['GOOGLE_CLIENT_SECRET'] = 'secret';
process.env['GOOGLE_REDIRECT_URI'] = 'http://localhost:3001/api/v1/integrations/google/callback';

const fake = new FakeGoogleCalendar();
let app: INestApplication;
let http: ReturnType<typeof request>;

beforeAll(async () => {
  app = await createApp([], (b) => b.overrideProvider(GOOGLE_CALENDAR).useValue(fake));
  http = request(app.getHttpServer());
});
beforeEach(() => {
  fake.calls = [];
  fake.delayMs = 0;
});
afterAll(async () => {
  await dropTenants();
  await app?.close();
});

const sealed = () => encryptSecret('rt-series', process.env['CHANNEL_SECRETS_KEY']!);

async function setup(opts: { connected?: boolean } = {}) {
  const { tenant } = await createTenant('PSYCHOLOGIST', 'mse');
  const user = await createUser({ tenantIds: [tenant.id], name: 'Helena' });
  const { cookie } = await login(app, user.email);
  if (opts.connected !== false) {
    await db.googleConnection.create({
      data: { tenantId: tenant.id, googleEmail: 'h@gmail.com', refreshTokenSealed: sealed() },
    });
  }
  const contact = await db.contact.create({
    data: { tenantId: tenant.id, phone: '+5511944000001', name: 'Marina' },
  });
  const service = await db.service.findFirstOrThrow({ where: { tenantId: tenant.id } });
  const body = (over: object = {}) => ({
    contactId: contact.id,
    serviceId: service.id,
    weekday: 1,
    startTime: '10:00',
    count: 6,
    startsOn: '2031-03-03',
    modality: 'ONLINE',
    ...over,
  });
  const createSeries = (over: object = {}) =>
    http.post('/api/v1/appointment-series').set('Cookie', cookie).send(body(over));
  const rows = (where: object = {}) =>
    db.appointment.findMany({ where: { tenantId: tenant.id, ...where }, orderBy: { scheduledAt: 'asc' } });
  return { tenant, cookie, contact, service, createSeries, rows };
}

/** Espera o trabalho em segundo plano terminar (a resposta já voltou). */
async function until(check: () => Promise<boolean>, ms = 8000) {
  const end = Date.now() + ms;
  while (Date.now() < end) {
    if (await check()) return;
    await new Promise((r) => setTimeout(r, 50));
  }
  throw new Error('o segundo plano não terminou a tempo');
}

describe('atendimento recorrente com Meet', () => {
  it('responde sem esperar o Google e depois todas as sessões online têm link', async () => {
    const s = await setup();
    fake.delayMs = 150;
    const t0 = Date.now();
    const res = await s.createSeries().expect(201);
    const elapsed = Date.now() - t0;
    expect(res.body.created).toHaveLength(6);
    // 6 eventos a 150 ms, 3 por vez, levariam ~300 ms: a resposta não os espera.
    expect(fake.count('create')).toBeLessThan(6);
    expect(elapsed).toBeLessThan(2000);
    await until(async () => (await s.rows({ meetUrl: { not: null } })).length === 6);
    expect(fake.count('create')).toBe(6);
    expect(fake.peak).toBeLessThanOrEqual(3);
  });

  it('uma falha no meio deixa só aquela sessão sem link', async () => {
    const s = await setup();
    fake.failNext(new GoogleTemporaryError('x'));
    await s.createSeries().expect(201);
    await until(async () => fake.count('create') >= 5);
    await until(async () => (await s.rows({ meetUrl: { not: null } })).length === 5);
    const without = await s.rows({ meetUrl: null });
    expect(without).toHaveLength(1);
  });

  it('atendimento presencial não gera chamadas ao Google', async () => {
    const s = await setup();
    await s.createSeries({ modality: 'IN_PERSON' }).expect(201);
    await new Promise((r) => setTimeout(r, 300));
    expect(fake.calls).toHaveLength(0);
  });

  it('encerrar o atendimento apaga os eventos das sessões canceladas', async () => {
    const s = await setup();
    const res = await s.createSeries().expect(201);
    await until(async () => (await s.rows({ meetUrl: { not: null } })).length === 6);
    fake.calls = [];
    const ended = await http
      .post(`/api/v1/appointment-series/${res.body.seriesId}/end`)
      .set('Cookie', s.cookie);
    expect([200, 201]).toContain(ended.status);
    expect(ended.body.cancelled).toBe(6);
    expect(fake.count('delete')).toBe(6);
    expect(await s.rows({ googleEventId: { not: null } })).toHaveLength(0);
  });
});

describe('preenchimento de links pendentes', () => {
  it('listar a agenda preenche até 10 sessões sem link da semana vista', async () => {
    const s = await setup({ connected: false });
    // 12 sessões online confirmadas sem link, uma por dia, depois conecta a conta.
    const base = new Date('2031-03-03T13:00:00Z').getTime();
    for (let i = 0; i < 12; i++) {
      const at = new Date(base + i * 86_400_000);
      await db.appointment.create({
        data: {
          tenantId: s.tenant.id,
          contactId: s.contact.id,
          serviceId: s.service.id,
          source: 'ADMIN',
          status: 'CONFIRMED',
          modality: 'ONLINE',
          scheduledAt: at,
          endsAt: new Date(at.getTime() + 50 * 60_000),
        },
      });
    }
    await db.googleConnection.create({
      data: { tenantId: s.tenant.id, googleEmail: 'h@gmail.com', refreshTokenSealed: sealed() },
    });
    fake.calls = [];
    await http
      .get('/api/v1/appointments')
      .query({ from: '2031-03-03', to: '2031-03-20' })
      .set('Cookie', s.cookie)
      .expect(200);
    await until(async () => (await s.rows({ meetUrl: { not: null } })).length === 10);
    await new Promise((r) => setTimeout(r, 200));
    expect(fake.count('create')).toBe(10);
  });

  it('duas listagens seguidas não criam o mesmo evento duas vezes', async () => {
    const s = await setup({ connected: false });
    const at = new Date('2031-04-07T13:00:00Z');
    await db.appointment.create({
      data: {
        tenantId: s.tenant.id,
        contactId: s.contact.id,
        serviceId: s.service.id,
        source: 'ADMIN',
        status: 'CONFIRMED',
        modality: 'ONLINE',
        scheduledAt: at,
        endsAt: new Date(at.getTime() + 50 * 60_000),
      },
    });
    await db.googleConnection.create({
      data: { tenantId: s.tenant.id, googleEmail: 'h@gmail.com', refreshTokenSealed: sealed() },
    });
    fake.calls = [];
    fake.delayMs = 200;
    const list = () =>
      http
        .get('/api/v1/appointments')
        .query({ from: '2031-04-01', to: '2031-04-30' })
        .set('Cookie', s.cookie)
        .expect(200);
    await Promise.all([list(), list(), list()]);
    await until(async () => (await s.rows({ meetUrl: { not: null } })).length === 1);
    await new Promise((r) => setTimeout(r, 500));
    expect(fake.count('create')).toBe(1);
  });

  it('sem conta Google conectada, listar a agenda não consulta nem chama o Google', async () => {
    const s = await setup({ connected: false });
    await s.createSeries().expect(201);
    fake.calls = [];
    await http
      .get('/api/v1/appointments')
      .query({ from: '2031-03-01', to: '2031-04-30' })
      .set('Cookie', s.cookie)
      .expect(200);
    await new Promise((r) => setTimeout(r, 300));
    expect(fake.calls).toHaveLength(0);
  });

  it('conectar a conta preenche as sessões futuras online que já existiam', async () => {
    const s = await setup({ connected: false });
    await s.createSeries().expect(201);
    expect(fake.calls).toHaveLength(0);
    await db.googleConnection.create({
      data: { tenantId: s.tenant.id, googleEmail: 'h@gmail.com', refreshTokenSealed: sealed() },
    });
    app.get(GoogleConnectionService).onConnected(s.tenant.id);
    await until(async () => (await s.rows({ meetUrl: { not: null } })).length === 6);
  });
});
