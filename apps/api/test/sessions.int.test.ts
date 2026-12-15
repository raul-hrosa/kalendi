import type { INestApplication } from '@nestjs/common';
import request from 'supertest';
import { afterAll, beforeAll, describe, expect, it } from 'vitest';
import { createApp, createTenant, createUser, db, dropTenants, login } from './support.js';

let app: INestApplication;
let http: ReturnType<typeof request>;
let cookie: string;
let tenantId: string;
let contactId: string;
let serviceId: string;
let seq = 0;

const api = (path: string) => `/api/v1${path}`;
const get = (path: string) => http.get(api(path)).set('Cookie', cookie);
const patch = (path: string, body?: object) =>
  http.patch(api(path)).set('Cookie', cookie).send(body);

/** Sessão avulsa direto no banco, em um horário distinto a cada chamada. */
async function session(status: 'CONFIRMED' | 'COMPLETED' | 'CANCELLED' | 'NO_SHOW' = 'CONFIRMED') {
  const start = new Date(Date.UTC(2031, 0, 6 + seq++, 12, 0));
  return db.appointment.create({
    data: {
      tenantId,
      contactId,
      serviceId,
      source: 'ADMIN',
      status,
      scheduledAt: start,
      endsAt: new Date(start.getTime() + 50 * 60_000),
    },
  });
}

beforeAll(async () => {
  app = await createApp();
  http = request(app.getHttpServer());
  const { tenant } = await createTenant('PSYCHOLOGIST', 'psi');
  tenantId = tenant.id;
  const user = await createUser({ tenantIds: [tenantId], name: 'Helena' });
  cookie = (await login(app, user.email)).cookie;
  contactId = (
    await db.contact.create({ data: { tenantId, phone: '+5511900000001', name: 'Marina' } })
  ).id;
  serviceId = (await db.service.findFirstOrThrow({ where: { tenantId } })).id;
});

afterAll(async () => {
  await dropTenants();
  await app?.close();
});

describe('sessão: pagamento, motivo de cancelamento e modalidade', () => {
  it('marca como paga uma sessão realizada', async () => {
    const s = await session('COMPLETED');
    const res = await patch(`/appointments/${s.id}`, { paid: true }).expect(200);
    expect(res.body).toMatchObject({ paid: true, status: 'COMPLETED', seriesId: null });
  });

  it('não marca como paga uma sessão ainda confirmada (409 CONFLICT)', async () => {
    const s = await session('CONFIRMED');
    const res = await patch(`/appointments/${s.id}`, { paid: true }).expect(409);
    expect(res.body.error.code).toBe('CONFLICT');
  });

  it('realizada e paga na mesma chamada; voltar a confirmada zera o pagamento', async () => {
    const s = await session('CONFIRMED');
    const done = await patch(`/appointments/${s.id}`, { status: 'COMPLETED', paid: true }).expect(200);
    expect(done.body.paid).toBe(true);
    const back = await patch(`/appointments/${s.id}`, { status: 'CONFIRMED' }).expect(200);
    expect(back.body.paid).toBe(false);
  });

  it('cancelar grava o motivo (feriado)', async () => {
    const s = await session('CONFIRMED');
    const res = await patch(`/appointments/${s.id}/cancel`, { reason: 'Feriado' }).expect(200);
    expect(res.body).toMatchObject({ status: 'CANCELLED', cancelReason: 'Feriado' });
  });

  it('cancelar de novo é idempotente e mantém o primeiro motivo', async () => {
    const s = await session('CONFIRMED');
    await patch(`/appointments/${s.id}/cancel`, { reason: 'Feriado' }).expect(200);
    const again = await patch(`/appointments/${s.id}/cancel`, { reason: 'Outro' }).expect(200);
    expect(again.body.cancelReason).toBe('Feriado');
  });

  it('não cancela sessão já realizada nem falta (409 CONFLICT)', async () => {
    for (const status of ['COMPLETED', 'NO_SHOW'] as const) {
      const s = await session(status);
      const res = await patch(`/appointments/${s.id}/cancel`, {}).expect(409);
      expect(res.body.error.code).toBe('CONFLICT');
    }
  });

  it('filtra realizadas não pagas', async () => {
    const unpaid = await session('COMPLETED');
    const paid = await session('COMPLETED');
    await patch(`/appointments/${paid.id}`, { paid: true }).expect(200);
    const res = await get(
      '/appointments?from=2031-01-01&to=2031-12-31&status=COMPLETED&paid=false&limit=500',
    ).expect(200);
    const ids = res.body.items.map((i: { id: string }) => i.id);
    expect(ids).toContain(unpaid.id);
    expect(ids).not.toContain(paid.id);
    expect(res.body.items.every((i: { paid: boolean }) => i.paid === false)).toBe(true);
  });

  it('meetUrl aceita https e rejeita texto que não é URL', async () => {
    const s = await session('CONFIRMED');
    const ok = await patch(`/appointments/${s.id}`, {
      modality: 'ONLINE',
      meetUrl: 'https://meet.google.com/abc-defg-hij',
    }).expect(200);
    expect(ok.body).toMatchObject({
      modality: 'ONLINE',
      meetUrl: 'https://meet.google.com/abc-defg-hij',
    });
    for (const meetUrl of ['entre na sala', 'http://meet.google.com/x', 'javascript:alert(1)']) {
      await patch(`/appointments/${s.id}`, { meetUrl }).expect(400);
    }
    const cleared = await patch(`/appointments/${s.id}`, { meetUrl: null }).expect(200);
    expect(cleared.body.meetUrl).toBeNull();
  });

  it('criação manual aceita modalidade online (padrão presencial)', async () => {
    const slots = await get(`/appointments/available-dates?serviceId=${serviceId}`).expect(200);
    const date = slots.body.dates[0];
    const av = await get(`/appointments/availability?serviceId=${serviceId}&date=${date}`).expect(200);
    const created = await http
      .post(api('/appointments'))
      .set('Cookie', cookie)
      .send({ serviceId, contactId, startsAt: av.body.slots[0].startsAt, modality: 'ONLINE' })
      .expect(201);
    expect(created.body.modality).toBe('ONLINE');
  });
});
