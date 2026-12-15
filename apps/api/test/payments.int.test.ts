import type { INestApplication } from '@nestjs/common';
import request from 'supertest';
import { afterAll, beforeAll, describe, expect, it } from 'vitest';
import { createApp, createTenant, createUser, db, dropTenants, login } from './support.js';

let app: INestApplication;
let http: ReturnType<typeof request>;
let cookie: string;
let tenantId: string;
let serviceId: string;
let seq = 0;

const api = (path: string) => `/api/v1${path}`;
const patch = (path: string, body?: object) =>
  http.patch(api(path)).set('Cookie', cookie).send(body);

async function contact(paymentRule?: 'PAY_AT_SESSION' | 'PAY_LATER') {
  const n = seq++;
  return db.contact.create({
    data: { tenantId, phone: `+55119100${String(n).padStart(5, '0')}`, name: `Paciente ${n}`, ...(paymentRule ? { paymentRule } : {}) },
  });
}

async function confirmed(contactId: string) {
  const start = new Date(Date.UTC(2031, 0, 6 + seq++, 12, 0));
  return db.appointment.create({
    data: {
      tenantId,
      contactId,
      serviceId,
      source: 'ADMIN',
      status: 'CONFIRMED',
      scheduledAt: start,
      endsAt: new Date(start.getTime() + 50 * 60_000),
    },
  });
}

const setDefault = (rule: 'PAY_AT_SESSION' | 'PAY_LATER') =>
  patch('/settings', { defaultPaymentRule: rule }).expect(200);

beforeAll(async () => {
  app = await createApp();
  http = request(app.getHttpServer());
  const { tenant } = await createTenant('PSYCHOLOGIST', 'pay');
  tenantId = tenant.id;
  const user = await createUser({ tenantIds: [tenantId], name: 'Helena' });
  cookie = (await login(app, user.email)).cookie;
  serviceId = (await db.service.findFirstOrThrow({ where: { tenantId } })).id;
});

afterAll(async () => {
  await dropTenants();
  await app?.close();
});

describe('regra de pagamento', () => {
  it('o padrão é "paga depois": realizar a sessão não a marca como paga', async () => {
    const res = await http.get(api('/settings')).set('Cookie', cookie).expect(200);
    expect(res.body.defaultPaymentRule).toBe('PAY_LATER');
    const s = await confirmed((await contact()).id);
    const done = await patch(`/appointments/${s.id}`, { status: 'COMPLETED' }).expect(200);
    expect(done.body.paid).toBe(false);
  });

  it('padrão "paga na sessão": realizar marca como paga, pela regra', async () => {
    await setDefault('PAY_AT_SESSION');
    const s = await confirmed((await contact()).id);
    const done = await patch(`/appointments/${s.id}`, { status: 'COMPLETED' }).expect(200);
    expect(done.body.paid).toBe(true);
    const row = await db.appointment.findUniqueOrThrow({ where: { id: s.id } });
    expect(row.paidVia).toBe('RULE');
    expect(row.paidAt).not.toBeNull();
  });

  it('a regra do paciente vale mais que o padrão da empresa, nos dois sentidos', async () => {
    await setDefault('PAY_AT_SESSION');
    const later = await confirmed((await contact('PAY_LATER')).id);
    expect((await patch(`/appointments/${later.id}`, { status: 'COMPLETED' }).expect(200)).body.paid).toBe(false);

    await setDefault('PAY_LATER');
    const now = await confirmed((await contact('PAY_AT_SESSION')).id);
    expect((await patch(`/appointments/${now.id}`, { status: 'COMPLETED' }).expect(200)).body.paid).toBe(true);
  });

  it('"paid" enviado na mesma chamada vence a regra', async () => {
    await setDefault('PAY_AT_SESSION');
    const s = await confirmed((await contact()).id);
    const done = await patch(`/appointments/${s.id}`, { status: 'COMPLETED', paid: false }).expect(200);
    expect(done.body.paid).toBe(false);
  });

  it('desfazer o pagamento não faz a regra marcar de novo', async () => {
    await setDefault('PAY_AT_SESSION');
    const s = await confirmed((await contact()).id);
    await patch(`/appointments/${s.id}`, { status: 'COMPLETED' }).expect(200);
    await patch(`/appointments/${s.id}`, { paid: false }).expect(200);
    const again = await patch(`/appointments/${s.id}`, { status: 'COMPLETED' }).expect(200);
    expect(again.body.paid).toBe(false);
  });

  it('baixa manual grava origem MANUAL e data; desfazer limpa os dois', async () => {
    await setDefault('PAY_LATER');
    const s = await confirmed((await contact()).id);
    await patch(`/appointments/${s.id}`, { status: 'COMPLETED' }).expect(200);
    await patch(`/appointments/${s.id}`, { paid: true }).expect(200);
    let row = await db.appointment.findUniqueOrThrow({ where: { id: s.id } });
    expect(row.paidVia).toBe('MANUAL');
    expect(row.paidAt).not.toBeNull();
    await patch(`/appointments/${s.id}`, { paid: false }).expect(200);
    row = await db.appointment.findUniqueOrThrow({ where: { id: s.id } });
    expect(row.paidVia).toBeNull();
    expect(row.paidAt).toBeNull();
  });

  it('sair de "realizada" limpa o pagamento e sua origem', async () => {
    await setDefault('PAY_AT_SESSION');
    const s = await confirmed((await contact()).id);
    await patch(`/appointments/${s.id}`, { status: 'COMPLETED' }).expect(200);
    await patch(`/appointments/${s.id}`, { status: 'CONFIRMED' }).expect(200);
    const row = await db.appointment.findUniqueOrThrow({ where: { id: s.id } });
    expect(row).toMatchObject({ paid: false, paidVia: null, paidAt: null });
  });
});

describe('regra no cadastro do paciente', () => {
  it('cria com regra, troca e volta ao padrão com null', async () => {
    const created = await http
      .post(api('/contacts'))
      .set('Cookie', cookie)
      .send({ name: 'Paulo Regra', phone: '+5511977770001', paymentRule: 'PAY_AT_SESSION' })
      .expect(201);
    expect(created.body.paymentRule).toBe('PAY_AT_SESSION');
    const changed = await patch(`/contacts/${created.body.id}`, { paymentRule: 'PAY_LATER' }).expect(200);
    expect(changed.body.paymentRule).toBe('PAY_LATER');
    const reset = await patch(`/contacts/${created.body.id}`, { paymentRule: null }).expect(200);
    expect(reset.body.paymentRule).toBeNull();
  });

  it('valor inválido é recusado (400)', async () => {
    const c = await contact();
    await patch(`/contacts/${c.id}`, { paymentRule: 'PIX' }).expect(400);
    await patch('/settings', { defaultPaymentRule: 'PIX' }).expect(400);
  });
});
