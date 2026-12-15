import type { INestApplication } from '@nestjs/common';
import request from 'supertest';
import { afterAll, beforeAll, describe, expect, it } from 'vitest';
import { createApp, createTenant, createUser, db, dropTenants, login } from './support.js';

let app: INestApplication;
let http: ReturnType<typeof request>;
let seq = 0;

beforeAll(async () => {
  app = await createApp();
  http = request(app.getHttpServer());
});
afterAll(async () => {
  await dropTenants();
  await app?.close();
});

async function setup(role: 'ADMIN' | 'AGENT' = 'ADMIN') {
  const { tenant } = await createTenant('PSYCHOLOGIST', 'exp');
  const user = await createUser({ tenantIds: [tenant.id], name: 'Helena', role });
  const { cookie } = await login(app, user.email);
  const service = await db.service.findFirstOrThrow({ where: { tenantId: tenant.id } });
  const contact = await db.contact.create({
    data: {
      tenantId: tenant.id,
      phone: `+5511977${String(10000 + ++seq)}`,
      name: 'Marina Souza',
      email: 'marina@exemplo.com',
      paymentRule: 'PAY_AT_SESSION',
    },
  });
  const at = (days: number) => new Date(Date.now() + days * 86_400_000);
  const series = await db.appointmentSeries.create({
    data: {
      tenantId: tenant.id,
      contactId: contact.id,
      serviceId: service.id,
      weekday: 2,
      startTime: '10:00',
      modality: 'ONLINE',
      startsOn: at(1),
      sessionCount: 4,
    },
  });
  const mk = (days: number, over: object = {}) =>
    db.appointment.create({
      data: {
        tenantId: tenant.id,
        contactId: contact.id,
        serviceId: service.id,
        source: 'ADMIN',
        scheduledAt: at(days),
        endsAt: new Date(at(days).getTime() + 50 * 60_000),
        ...over,
      },
    });
  await mk(-7, { status: 'COMPLETED', paid: true, notes: 'Chegou ansiosa', seriesId: series.id });
  await mk(7, { status: 'CANCELLED', cancelReason: 'Feriado', seriesId: series.id });
  await mk(14, { modality: 'ONLINE', meetUrl: 'https://meet.google.com/abc-defg-hij', seriesId: series.id });
  return { tenant, user, cookie, contact, service, get: (p: string) => http.get(`/api/v1${p}`).set('Cookie', cookie) };
}

describe('exportar os dados de um paciente', () => {
  it('devolve cadastro, sessões e atendimentos recorrentes, e só dele', async () => {
    const s = await setup();
    const other = await db.contact.create({
      data: { tenantId: s.tenant.id, phone: '+5511977999999', name: 'Outro Paciente' },
    });
    await db.appointment.create({
      data: {
        tenantId: s.tenant.id,
        contactId: other.id,
        serviceId: s.service.id,
        source: 'ADMIN',
        scheduledAt: new Date(Date.now() + 3 * 86_400_000),
        endsAt: new Date(Date.now() + 3 * 86_400_000 + 3_000_000),
      },
    });
    const res = await s.get(`/contacts/${s.contact.id}/export`).expect(200);
    expect(res.body.contact).toMatchObject({
      name: 'Marina Souza',
      phone: s.contact.phone,
      email: 'marina@exemplo.com',
      paymentRule: 'PAY_AT_SESSION',
    });
    expect(res.body.appointments).toHaveLength(3);
    const done = res.body.appointments.find((a: { status: string }) => a.status === 'COMPLETED');
    expect(done).toMatchObject({ paid: true, notes: 'Chegou ansiosa', modality: 'IN_PERSON' });
    const cancelled = res.body.appointments.find((a: { status: string }) => a.status === 'CANCELLED');
    expect(cancelled.cancelReason).toBe('Feriado');
    expect(res.body.appointments.some((a: { meetUrl: string | null }) => a.meetUrl?.includes('meet.google.com'))).toBe(true);
    expect(res.body.series).toHaveLength(1);
    expect(res.body.series[0]).toMatchObject({ weekday: 2, startTime: '10:00', modality: 'ONLINE', sessionCount: 4 });
    expect(JSON.stringify(res.body)).not.toContain('Outro Paciente');
    expect(new Date(res.body.exportedAt).getTime()).toBeGreaterThan(Date.now() - 60_000);
  });

  it('a resposta é um anexo para baixar', async () => {
    const s = await setup();
    const res = await s.get(`/contacts/${s.contact.id}/export`).expect(200);
    expect(res.headers['content-disposition']).toMatch(/^attachment; filename="paciente-[\w-]+\.json"$/);
  });

  it('paciente de outra empresa responde 404', async () => {
    const a = await setup();
    const b = await setup();
    await b.get(`/contacts/${a.contact.id}/export`).expect(404);
  });

  it('AGENT também exporta', async () => {
    const s = await setup('AGENT');
    await s.get(`/contacts/${s.contact.id}/export`).expect(200);
  });

  it('registra contact.exported na auditoria sem dado pessoal', async () => {
    const s = await setup();
    await s.get(`/contacts/${s.contact.id}/export`).expect(200);
    const row = await db.auditLog.findFirstOrThrow({
      where: { action: 'contact.exported', actorUserId: s.user.id },
    });
    expect(row.tenantId).toBe(s.tenant.id);
    expect(row.metadata).toEqual({ contactId: s.contact.id });
  });

  it('paciente já anonimizado responde 404 na exportação e no detalhe', async () => {
    const s = await setup();
    await db.contact.update({ where: { id: s.contact.id }, data: { erasedAt: new Date() } });
    await s.get(`/contacts/${s.contact.id}/export`).expect(404);
    await s.get(`/contacts/${s.contact.id}`).expect(404);
  });

  it('paciente anonimizado some da lista e da busca', async () => {
    const s = await setup();
    const before = await s.get('/contacts').query({ search: 'Marina' }).expect(200);
    expect(before.body.items).toHaveLength(1);
    await db.contact.update({ where: { id: s.contact.id }, data: { erasedAt: new Date() } });
    const after = await s.get('/contacts').query({ search: 'Marina' }).expect(200);
    expect(after.body.items).toHaveLength(0);
    const all = await s.get('/contacts').expect(200);
    expect(all.body.items.some((c: { id: string }) => c.id === s.contact.id)).toBe(false);
  });
});
