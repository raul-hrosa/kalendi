import type { INestApplication } from '@nestjs/common';
import request from 'supertest';
import { afterAll, beforeAll, beforeEach, describe, expect, it, vi } from 'vitest';
import { MAILER, type MailMessage, type Mailer } from '../src/mail/mailer.js';
import { createApp, createTenant, createUser, db, dropTenants, login } from './support.js';

let app: INestApplication;
let http: ReturnType<typeof request>;
let sent: MailMessage[] = [];
let seq = 0;

beforeAll(async () => {
  app = await createApp();
  http = request(app.getHttpServer());
  vi.spyOn(app.get<Mailer>(MAILER), 'send').mockImplementation(async (m) => {
    sent.push(m);
  });
});
beforeEach(() => {
  sent = [];
});
afterAll(async () => {
  await dropTenants();
  await app?.close();
});

const hoursAhead = (h: number) => new Date(Date.now() + h * 3_600_000);

async function setup() {
  const { tenant } = await createTenant('PSYCHOLOGIST', 'rq');
  const user = await createUser({ tenantIds: [tenant.id], name: 'Helena' });
  const { cookie } = await login(app, user.email);
  const service = await db.service.findFirstOrThrow({ where: { tenantId: tenant.id } });
  const contact = await db.contact.create({
    data: { tenantId: tenant.id, phone: `+5511977${String(10000 + ++seq)}`, name: 'Maria', email: `maria${seq}@exemplo.com` },
  });
  const pending = (over: { createdAt?: Date; modality?: 'IN_PERSON' | 'ONLINE'; at?: Date } = {}) => {
    const at = over.at ?? hoursAhead(72 + seq++ * 2);
    return db.appointment.create({
      data: {
        tenantId: tenant.id,
        contactId: contact.id,
        serviceId: service.id,
        source: 'PUBLIC_LINK',
        status: 'PENDING',
        scheduledAt: at,
        endsAt: new Date(at.getTime() + 50 * 60_000),
        modality: over.modality ?? 'IN_PERSON',
        ...(over.createdAt ? { createdAt: over.createdAt } : {}),
      },
    });
  };
  return { tenant, cookie, contact, pending };
}

describe('aprovar e recusar pedidos', () => {
  it('aprovar: vira CONFIRMED, grava o Meet só em sessão online e avisa o paciente', async () => {
    const s = await setup();
    const online = await s.pending({ modality: 'ONLINE' });
    const res = await http
      .post(`/api/v1/appointments/${online.id}/approve`)
      .set('Cookie', s.cookie)
      .send({ meetUrl: 'https://meet.google.com/abc-defg-hij' })
      .expect(201);
    expect(res.body).toMatchObject({ status: 'CONFIRMED', meetUrl: 'https://meet.google.com/abc-defg-hij' });
    const mail = sent.find((m) => m.to === s.contact.email);
    expect(mail?.subject).toBe('Seu horário foi confirmado');
    expect(mail?.text).toContain('meet.google.com/abc-defg-hij');

    const inPerson = await s.pending({ modality: 'IN_PERSON' });
    const res2 = await http
      .post(`/api/v1/appointments/${inPerson.id}/approve`)
      .set('Cookie', s.cookie)
      .send({ meetUrl: 'https://meet.google.com/zzz' })
      .expect(201);
    expect(res2.body.meetUrl).toBeNull();
  });

  it('recusar: vira DECLINED, libera o horário e avisa o paciente', async () => {
    const s = await setup();
    const row = await s.pending();
    const res = await http.post(`/api/v1/appointments/${row.id}/decline`).set('Cookie', s.cookie).expect(201);
    expect(res.body.status).toBe('DECLINED');
    expect(sent.find((m) => m.to === s.contact.email)?.subject).toBe('Sobre o seu pedido de horário');
    // O horário voltou: outro agendamento no mesmo instante é aceito.
    await expect(
      db.appointment.create({
        data: {
          tenantId: s.tenant.id,
          contactId: s.contact.id,
          serviceId: row.serviceId,
          source: 'ADMIN',
          scheduledAt: row.scheduledAt,
          endsAt: row.endsAt,
        },
      }),
    ).resolves.toBeTruthy();
  });

  it('responder uma sessão que não está pendente dá 409', async () => {
    const s = await setup();
    const row = await s.pending();
    await http.post(`/api/v1/appointments/${row.id}/approve`).set('Cookie', s.cookie).send({}).expect(201);
    await http.post(`/api/v1/appointments/${row.id}/approve`).set('Cookie', s.cookie).send({}).expect(409);
    await http.post(`/api/v1/appointments/${row.id}/decline`).set('Cookie', s.cookie).expect(409);
  });

  it('aprovar um pedido de mais de 48 horas dá 409 e o horário fica livre', async () => {
    const s = await setup();
    const row = await s.pending({ createdAt: new Date(Date.now() - 49 * 3_600_000) });
    const res = await http.post(`/api/v1/appointments/${row.id}/approve`).set('Cookie', s.cookie).send({});
    expect(res.status).toBe(409);
    expect((await db.appointment.findUniqueOrThrow({ where: { id: row.id } })).status).toBe('EXPIRED');
    await expect(
      db.appointment.create({
        data: {
          tenantId: s.tenant.id, contactId: s.contact.id, serviceId: row.serviceId, source: 'ADMIN',
          scheduledAt: row.scheduledAt, endsAt: row.endsAt,
        },
      }),
    ).resolves.toBeTruthy();
  });

  it('com a assinatura vencida, aprovar dá 403 SUBSCRIPTION_REQUIRED', async () => {
    const s = await setup();
    await db.subscription.create({
      data: { tenantId: s.tenant.id, planKey: 'BASIC', trialEndsAt: new Date(Date.now() - 86_400_000) },
    });
    const row = await s.pending();
    const res = await http.post(`/api/v1/appointments/${row.id}/approve`).set('Cookie', s.cookie).send({});
    expect(res.status).toBe(403);
    expect(res.body.error.code).toBe('SUBSCRIPTION_REQUIRED');
  });

  it('uma empresa não responde pedido de outra', async () => {
    const a = await setup();
    const b = await setup();
    const row = await a.pending();
    await http.post(`/api/v1/appointments/${row.id}/approve`).set('Cookie', b.cookie).send({}).expect(404);
    await http.post(`/api/v1/appointments/${row.id}/decline`).set('Cookie', b.cookie).expect(404);
  });
});

describe('visão geral e configurações', () => {
  it('pendingRequests traz a contagem e os pedidos, e some depois de aprovar', async () => {
    const s = await setup();
    const a = await s.pending();
    await s.pending();
    let res = await http.get('/api/v1/overview').set('Cookie', s.cookie).expect(200);
    expect(res.body.pendingRequests.count).toBe(2);
    expect(res.body.pendingRequests.items).toHaveLength(2);
    expect(res.body.pendingRequests.items[0].status).toBe('PENDING');

    await http.post(`/api/v1/appointments/${a.id}/approve`).set('Cookie', s.cookie).send({}).expect(201);
    res = await http.get('/api/v1/overview').set('Cookie', s.cookie).expect(200);
    expect(res.body.pendingRequests.count).toBe(1);
  });

  it('liga e desliga o link público', async () => {
    const s = await setup();
    let res = await http.get('/api/v1/settings').set('Cookie', s.cookie).expect(200);
    expect(res.body.publicBookingEnabled).toBe(false);
    res = await http.patch('/api/v1/settings').set('Cookie', s.cookie).send({ publicBookingEnabled: true }).expect(200);
    expect(res.body.publicBookingEnabled).toBe(true);
    res = await http.patch('/api/v1/settings').set('Cookie', s.cookie).send({ publicBookingEnabled: false }).expect(200);
    expect(res.body.publicBookingEnabled).toBe(false);
  });
});
