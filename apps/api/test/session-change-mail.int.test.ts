import type { INestApplication } from '@nestjs/common';
import request from 'supertest';
import { afterAll, beforeAll, beforeEach, describe, expect, it, vi } from 'vitest';
import { MAILER, type MailMessage, type Mailer } from '../src/mail/mailer.js';
import { createApp, createTenant, createUser, db, dropTenants, login } from './support.js';

let app: INestApplication;
let http: ReturnType<typeof request>;
let sent: MailMessage[] = [];
let fail = false;
let seq = 0;

beforeAll(async () => {
  app = await createApp();
  http = request(app.getHttpServer());
  vi.spyOn(app.get<Mailer>(MAILER), 'send').mockImplementation(async (m) => {
    if (fail) throw new Error('smtp fora do ar');
    sent.push(m);
  });
});
beforeEach(() => {
  sent = [];
  fail = false;
});
afterAll(async () => {
  await dropTenants();
  await app?.close();
});

async function setup(email: string | null = 'marina@exemplo.com') {
  const { tenant } = await createTenant('PSYCHOLOGIST', 'scm');
  const user = await createUser({ tenantIds: [tenant.id], name: 'Helena' });
  const { cookie } = await login(app, user.email);
  const service = await db.service.findFirstOrThrow({ where: { tenantId: tenant.id } });
  const contact = await db.contact.create({
    data: { tenantId: tenant.id, phone: `+5511944${String(10000 + ++seq)}`, name: 'Marina', email },
  });
  const get = (p: string) => http.get(`/api/v1${p}`).set('Cookie', cookie);
  const post = (p: string) => http.post(`/api/v1${p}`).set('Cookie', cookie);
  const patch = (p: string) => http.patch(`/api/v1${p}`).set('Cookie', cookie);
  async function slots(n: number): Promise<string[]> {
    const dates = await get('/appointments/available-dates').query({ serviceId: service.id }).expect(200);
    const out: string[] = [];
    for (const date of dates.body.dates as string[]) {
      const day = await get('/appointments/availability').query({ serviceId: service.id, date }).expect(200);
      out.push(...(day.body.slots as { startsAt: string }[]).map((x) => x.startsAt));
      if (out.length >= n) break;
    }
    return out;
  }
  const session = async (modality: 'ONLINE' | 'IN_PERSON' = 'IN_PERSON') => {
    const [start] = await slots(1);
    const res = await post('/appointments')
      .send({ serviceId: service.id, startsAt: start, contactId: contact.id, modality })
      .expect(201);
    return res.body as { id: string };
  };
  return { tenant, cookie, contact, service, get, post, patch, slots, session };
}

describe('e-mail ao remarcar e cancelar', () => {
  it('remarcar avisa o paciente com a nova data e o link do Meet quando é online', async () => {
    const s = await setup();
    const a = await s.session('ONLINE');
    await s.patch(`/appointments/${a.id}`).send({ meetUrl: 'https://meet.google.com/abc-defg-hij' }).expect(200);
    const other = (await s.slots(4))[3]!;
    await s.post(`/appointments/${a.id}/reschedule`).send({ startsAt: other }).expect(201);
    const mail = sent.find((m) => m.to === 'marina@exemplo.com');
    expect(mail?.subject).toBe('Sua sessão foi remarcada');
    expect(mail?.text).toContain('online');
    expect(mail?.text).toContain('https://meet.google.com/abc-defg-hij');
  });

  it('cancelar avisa o paciente e nunca leva o motivo', async () => {
    const s = await setup();
    const a = await s.session();
    await s.patch(`/appointments/${a.id}/cancel`).send({ reason: 'Feriado de família' }).expect(200);
    const mail = sent.find((m) => m.to === 'marina@exemplo.com');
    expect(mail?.subject).toBe('Sua sessão foi cancelada');
    expect(mail?.text).not.toContain('Feriado');
    expect(mail?.subject).not.toContain('Feriado');
  });

  it('paciente sem e-mail: nada é enviado e a ação funciona', async () => {
    const s = await setup(null);
    const a = await s.session();
    await s.patch(`/appointments/${a.id}/cancel`).send({}).expect(200);
    expect(sent).toHaveLength(0);
  });

  it('falha do e-mail não desfaz remarcar nem cancelar', async () => {
    const s = await setup();
    const a = await s.session();
    fail = true;
    const other = (await s.slots(4))[3]!;
    await s.post(`/appointments/${a.id}/reschedule`).send({ startsAt: other }).expect(201);
    await s.patch(`/appointments/${a.id}/cancel`).send({}).expect(200);
    expect((await db.appointment.findUniqueOrThrow({ where: { id: a.id } })).status).toBe('CANCELLED');
  });

  it('cancelar uma sessão já cancelada não reenvia o aviso', async () => {
    const s = await setup();
    const a = await s.session();
    await s.patch(`/appointments/${a.id}/cancel`).send({}).expect(200);
    sent = [];
    await s.patch(`/appointments/${a.id}/cancel`).send({}).expect(200);
    expect(sent).toHaveLength(0);
  });

  it('encerrar um atendimento recorrente não envia e-mail', async () => {
    const s = await setup();
    const created = await s
      .post('/appointment-series')
      .send({ contactId: s.contact.id, serviceId: s.service.id, weekday: 3, startTime: '10:00', count: 3 })
      .expect(201);
    sent = [];
    await s.post(`/appointment-series/${created.body.seriesId}/end`).expect(201);
    expect(sent).toHaveLength(0);
  });
});
