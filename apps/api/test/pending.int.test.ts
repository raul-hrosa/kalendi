import type { INestApplication } from '@nestjs/common';
import { withTenantScope } from '@rhrosa/database';
import { localDate, zonedTimeToUtc } from '@rhrosa/engine';
import request from 'supertest';
import { afterAll, beforeAll, describe, expect, it } from 'vitest';
import { loadBusy } from '../src/automation/ports.js';
import { expirePending, PENDING_TTL_MS } from '../src/panel/appointments/pending-expiry.js';
import { createApp, createTenant, createUser, db, dropTenants, login } from './support.js';

const TZ = 'America/Sao_Paulo';
let app: INestApplication;

beforeAll(async () => {
  app = await createApp();
});
afterAll(async () => {
  await app.close();
  await dropTenants();
});

async function setup() {
  const { tenant } = await createTenant('PSYCHOLOGIST', 'pd');
  const contact = await db.contact.create({
    data: { tenantId: tenant.id, phone: '+5511900000010', name: 'Paciente' },
  });
  const service = await db.service.findFirstOrThrow({ where: { tenantId: tenant.id } });
  const scoped = withTenantScope(db, () => tenant.id);
  const add = (
    status: 'PENDING' | 'CONFIRMED' | 'DECLINED' | 'EXPIRED' | 'CANCELLED',
    startsAt: Date,
    createdAt = new Date(),
  ) =>
    db.appointment.create({
      data: {
        tenantId: tenant.id,
        contactId: contact.id,
        serviceId: service.id,
        source: 'PUBLIC_LINK',
        scheduledAt: startsAt,
        endsAt: new Date(startsAt.getTime() + 50 * 60_000),
        status,
        createdAt,
      },
    });
  return { tenant, scoped, add };
}

const future = (hours: number) => new Date(Date.now() + hours * 3_600_000);
const hoursAgo = (h: number) => new Date(Date.now() - h * 3_600_000);

describe('expirePending', () => {
  it('expira só o PENDING com mais de 48 horas e deixa o resto como está', async () => {
    const { scoped, add } = await setup();
    const old = await add('PENDING', future(100), hoursAgo(49));
    const recent = await add('PENDING', future(200), hoursAgo(47));
    const confirmed = await add('CONFIRMED', future(300), hoursAgo(80));

    const count = await scoped.$transaction((tx) => expirePending(tx, new Date()));

    expect(count).toBe(1);
    const status = async (id: string) =>
      (await db.appointment.findUniqueOrThrow({ where: { id } })).status;
    expect(await status(old.id)).toBe('EXPIRED');
    expect(await status(recent.id)).toBe('PENDING');
    expect(await status(confirmed.id)).toBe('CONFIRMED');
    expect(PENDING_TTL_MS).toBe(48 * 3_600_000);
  });

  it('expira o pedido cujo horário já começou, mesmo com menos de 48 horas', async () => {
    const { scoped, add } = await setup();
    const started = await add('PENDING', hoursAgo(1), hoursAgo(5));
    const ahead = await add('PENDING', future(30), hoursAgo(5));

    const count = await scoped.$transaction((tx) => expirePending(tx, new Date()));

    expect(count).toBe(1);
    expect((await db.appointment.findUniqueOrThrow({ where: { id: started.id } })).status).toBe('EXPIRED');
    expect((await db.appointment.findUniqueOrThrow({ where: { id: ahead.id } })).status).toBe('PENDING');
  });

  it('depois de expirar, o horário aceita um novo agendamento', async () => {
    const { scoped, add } = await setup();
    const slot = future(100);
    await add('PENDING', slot, hoursAgo(49));
    await expect(add('CONFIRMED', slot)).rejects.toThrow(/appointments_no_overlap|exclusion/i);
    await scoped.$transaction((tx) => expirePending(tx, new Date()));
    await expect(add('CONFIRMED', slot)).resolves.toMatchObject({ status: 'CONFIRMED' });
  });
});

describe('loadBusy', () => {
  it('conta PENDING e ignora DECLINED, EXPIRED e CANCELLED', async () => {
    const { scoped, add } = await setup();
    await add('PENDING', future(10));
    await add('DECLINED', future(20));
    await add('EXPIRED', future(30));
    await add('CANCELLED', future(40));
    const busy = await scoped.$transaction((tx) => loadBusy(tx, future(0), future(100)));
    expect(busy).toHaveLength(1);
  });
});

describe('visão geral', () => {
  it('pedido pendente não conta como sessão de hoje nem aparece em "Hoje"', async () => {
    const { tenant, add } = await setup();
    const user = await createUser({ tenantIds: [tenant.id], name: 'Helena' });
    const { cookie } = await login(app, user.email);
    const day = localDate(new Date(), TZ);
    // Meio-dia local de hoje, sempre dentro do dia; o status não depende da hora.
    const noon = zonedTimeToUtc(day, '12:00', TZ);
    await add('PENDING', noon);
    await add('DECLINED', new Date(noon.getTime() + 2 * 3_600_000));

    const res = await request(app.getHttpServer()).get('/api/v1/overview').set('Cookie', cookie);
    expect(res.status).toBe(200);
    expect(res.body.kpis.sessionsToday).toBe(0);
    expect(res.body.today).toEqual([]);
  });
});
