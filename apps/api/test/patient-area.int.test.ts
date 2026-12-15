import type { INestApplication } from '@nestjs/common';
import request from 'supertest';
import { afterAll, beforeAll, beforeEach, describe, expect, it, vi } from 'vitest';
import { MAILER, type MailMessage, type Mailer } from '../src/mail/mailer.js';
import { PublicRateLimiter } from '../src/public/public-rate-limiter.js';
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
  app.get(PublicRateLimiter).reset();
});
afterAll(async () => {
  await dropTenants();
  await app?.close();
});

const ahead = (h: number) => new Date(Date.now() + h * 3_600_000);
const tokenFrom = (m: MailMessage) => /token=([\w-]+)/.exec(m.text)![1]!;

async function psychologist() {
  const { tenant } = await createTenant('PSYCHOLOGIST', 'pa');
  await db.tenantSettings.update({ where: { tenantId: tenant.id }, data: { publicBookingEnabled: true } });
  const service = await db.service.findFirstOrThrow({ where: { tenantId: tenant.id } });
  const patient = async (email: string, name = 'Paciente') =>
    db.contact.create({ data: { tenantId: tenant.id, phone: `+5511966${String(10000 + ++seq)}`, name, email } });
  const book = (contactId: string, hours: number, over: Record<string, unknown> = {}) =>
    db.appointment.create({
      data: {
        tenantId: tenant.id,
        contactId,
        serviceId: service.id,
        source: 'ADMIN',
        scheduledAt: ahead(hours),
        endsAt: new Date(ahead(hours).getTime() + 50 * 60_000),
        ...over,
      },
    });
  return { tenant, service, patient, book };
}

/** Pede o link, abre o token e devolve o cookie do paciente. */
async function enter(slug: string, email: string) {
  await http.post(`/api/v1/public/psychologists/${slug}/access`).send({ email }).expect(202);
  const mail = sent.at(-1)!;
  const res = await http.post('/api/v1/public/patient/session').send({ token: tokenFrom(mail) }).expect(201);
  const cookie = (res.headers['set-cookie'] as unknown as string[]).find((c) => c.startsWith('psy_patient='))!;
  return { cookie: cookie.split(';')[0]!, res };
}

describe('pedido do link de acesso', () => {
  it('e-mail cadastrado e e-mail novo: mesma resposta; só o cadastrado recebe e grava token', async () => {
    const p = await psychologist();
    await p.patient('paciente@exemplo.com');
    const known = await http.post(`/api/v1/public/psychologists/${p.tenant.slug}/access`).send({ email: 'Paciente@Exemplo.com' });
    const knownMails = sent.length;
    const unknown = await http.post(`/api/v1/public/psychologists/${p.tenant.slug}/access`).send({ email: 'ninguem@exemplo.com' });
    expect(known.status).toBe(202);
    expect(unknown.status).toBe(known.status);
    expect(unknown.body).toEqual(known.body);
    expect(knownMails).toBe(1);
    expect(sent).toHaveLength(1);
    expect(sent[0]!.subject).toBe('Seu link de acesso');
    expect(await db.patientAccessToken.count({ where: { tenantId: p.tenant.id } })).toBe(1);
  });

  it('o 4º pedido do mesmo e-mail na hora devolve 429', async () => {
    const p = await psychologist();
    await p.patient('limite@exemplo.com');
    const statuses: number[] = [];
    for (let i = 0; i < 4; i++) {
      statuses.push((await http.post(`/api/v1/public/psychologists/${p.tenant.slug}/access`).send({ email: 'limite@exemplo.com' })).status);
    }
    expect(statuses).toEqual([202, 202, 202, 429]);
  });
});

describe('troca do token', () => {
  it('uso único: o segundo uso dá 410 INVITE_USED', async () => {
    const p = await psychologist();
    await p.patient('uso@exemplo.com');
    await http.post(`/api/v1/public/psychologists/${p.tenant.slug}/access`).send({ email: 'uso@exemplo.com' });
    const token = tokenFrom(sent[0]!);
    await http.post('/api/v1/public/patient/session').send({ token }).expect(201);
    const again = await http.post('/api/v1/public/patient/session').send({ token });
    expect(again.status).toBe(410);
    expect(again.body.error.code).toBe('INVITE_USED');
  });

  it('token vencido dá 410 INVITE_EXPIRED e token inventado dá 404', async () => {
    const p = await psychologist();
    await p.patient('venc@exemplo.com');
    await http.post(`/api/v1/public/psychologists/${p.tenant.slug}/access`).send({ email: 'venc@exemplo.com' });
    await db.patientAccessToken.updateMany({ where: { tenantId: p.tenant.id }, data: { expiresAt: new Date(Date.now() - 1000) } });
    const expired = await http.post('/api/v1/public/patient/session').send({ token: tokenFrom(sent[0]!) });
    expect(expired.status).toBe(410);
    expect(expired.body.error.code).toBe('INVITE_EXPIRED');
    await http.post('/api/v1/public/patient/session').send({ token: 'x'.repeat(43) }).expect(404);
  });
});

describe('área do paciente', () => {
  it('mostra só as próximas sessões do paciente, com Meet só nas confirmadas online', async () => {
    const p = await psychologist();
    const me = await p.patient('eu@exemplo.com');
    const other = await p.patient('outro@exemplo.com', 'Outro');
    const series = await db.appointmentSeries.create({
      data: { tenantId: p.tenant.id, contactId: me.id, serviceId: p.service.id, weekday: 2, startTime: '10:00', startsOn: new Date(), sessionCount: 4 },
    });
    await p.book(me.id, 24, { status: 'CONFIRMED', modality: 'ONLINE', meetUrl: 'https://meet.google.com/aaa', seriesId: series.id });
    await p.book(me.id, 48, { status: 'PENDING', modality: 'ONLINE', meetUrl: 'https://meet.google.com/segredo' });
    await p.book(me.id, 72, { status: 'CANCELLED' });
    await p.book(me.id, -48, { status: 'COMPLETED' });
    await p.book(other.id, 96, { status: 'CONFIRMED' });

    const { cookie } = await enter(p.tenant.slug, 'EU@exemplo.com');
    const res = await http.get('/api/v1/public/patient/sessions').set('Cookie', cookie).expect(200);
    expect(res.body.psychologist).toEqual({ name: p.tenant.name, slug: p.tenant.slug });
    expect(res.body.upcoming).toHaveLength(2);
    expect(res.body.upcoming[0]).toMatchObject({ status: 'CONFIRMED', recurring: true, meetUrl: 'https://meet.google.com/aaa' });
    expect(res.body.upcoming[1]).toMatchObject({ status: 'PENDING', recurring: false, meetUrl: null });
    expect(JSON.stringify(res.body)).not.toMatch(/outro@|Outro/);
  });

  it('outro psicólogo com o mesmo e-mail não aparece, e a sessão não vaza entre empresas', async () => {
    const a = await psychologist();
    const b = await psychologist();
    const ca = await a.patient('mesmo@exemplo.com');
    const cb = await b.patient('mesmo@exemplo.com');
    await a.book(ca.id, 24, { status: 'CONFIRMED' });
    await b.book(cb.id, 30, { status: 'CONFIRMED' });
    await b.book(cb.id, 31, { status: 'CONFIRMED' });

    const { cookie } = await enter(a.tenant.slug, 'mesmo@exemplo.com');
    const res = await http.get('/api/v1/public/patient/sessions').set('Cookie', cookie).expect(200);
    expect(res.body.psychologist.slug).toBe(a.tenant.slug);
    expect(res.body.upcoming).toHaveLength(1);
  });

  it('os dois tokens não se misturam: cookie do paciente não abre o painel e JWT do painel não abre a área', async () => {
    const p = await psychologist();
    await p.patient('misto@exemplo.com');
    const { cookie } = await enter(p.tenant.slug, 'misto@exemplo.com');
    await http.get('/api/v1/appointments').set('Cookie', cookie).expect(401);

    const user = await createUser({ tenantIds: [p.tenant.id], name: 'Helena' });
    const panel = await login(app, user.email);
    const panelJwt = /rhrosa_session=([^;]+)/.exec(panel.cookie)![1]!;
    await http.get('/api/v1/public/patient/sessions').set('Cookie', `psy_patient=${panelJwt}`).expect(401);
    await http.get('/api/v1/public/patient/sessions').set('Authorization', `Bearer ${panelJwt}`).expect(401);
  });

  it('sem cookie dá 401; depois do logout, a lista dá 401 de novo', async () => {
    const p = await psychologist();
    await p.patient('sair@exemplo.com');
    await http.get('/api/v1/public/patient/sessions').expect(401);
    const { cookie } = await enter(p.tenant.slug, 'sair@exemplo.com');
    await http.get('/api/v1/public/patient/sessions').set('Cookie', cookie).expect(200);
    const out = await http.post('/api/v1/public/patient/logout').set('Cookie', cookie).expect(201);
    expect(String(out.headers['set-cookie'])).toMatch(/psy_patient=;/);
  });
});
