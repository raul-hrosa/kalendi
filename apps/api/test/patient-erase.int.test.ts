import type { INestApplication } from '@nestjs/common';
import request from 'supertest';
import { afterAll, beforeAll, beforeEach, describe, expect, it } from 'vitest';
import { encryptSecret } from '../src/channels/channel-secrets.js';
import { GOOGLE_CALENDAR } from '../src/google/google-calendar.js';
import { FakeGoogleCalendar } from './fake-google-calendar.js';
import { createApp, createTenant, createUser, db, dropTenants, login } from './support.js';

process.env['GOOGLE_CLIENT_ID'] = 'cid';
process.env['GOOGLE_CLIENT_SECRET'] = 'secret';
process.env['GOOGLE_REDIRECT_URI'] = 'http://localhost:3001/api/v1/integrations/google/callback';

const fake = new FakeGoogleCalendar();
let app: INestApplication;
let http: ReturnType<typeof request>;
let seq = 0;

beforeAll(async () => {
  app = await createApp([], (b) => b.overrideProvider(GOOGLE_CALENDAR).useValue(fake));
  http = request(app.getHttpServer());
});
beforeEach(() => {
  fake.calls = [];
});
afterAll(async () => {
  await dropTenants();
  await app?.close();
});

async function setup(role: 'ADMIN' | 'AGENT' = 'ADMIN') {
  const { tenant } = await createTenant('PSYCHOLOGIST', 'era');
  const user = await createUser({ tenantIds: [tenant.id], name: 'Helena', role });
  const { cookie } = await login(app, user.email);
  await db.googleConnection.create({
    data: {
      tenantId: tenant.id,
      googleEmail: 'h@gmail.com',
      refreshTokenSealed: encryptSecret('rt-era', process.env['CHANNEL_SECRETS_KEY']!),
    },
  });
  const service = await db.service.findFirstOrThrow({ where: { tenantId: tenant.id } });
  const phone = `+5511966${String(10000 + ++seq)}`;
  const contact = await db.contact.create({
    data: {
      tenantId: tenant.id,
      phone,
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
  const channel = await db.channelAccount.create({
    data: { tenantId: tenant.id, channelType: 'WHATSAPP_CLOUD', externalId: `pn-${seq}-${Date.now()}`, config: {} },
  });
  const conv = await db.conversation.create({
    data: { tenantId: tenant.id, contactId: contact.id, channelAccountId: channel.id },
  });
  await db.message.create({
    data: {
      tenantId: tenant.id,
      conversationId: conv.id,
      direction: 'INBOUND',
      senderType: 'CONTACT',
      content: 'Oi, preciso remarcar',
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
  const done = await mk(-7, {
    status: 'COMPLETED',
    paid: true,
    notes: 'Chegou ansiosa',
    seriesId: series.id,
    conversationId: conv.id,
  });
  const unpaid = await mk(-14, { status: 'COMPLETED', paid: false, notes: 'Segunda sessão' });
  const future = await mk(7, {
    modality: 'ONLINE',
    seriesId: series.id,
    googleEventId: 'evt-future',
    meetUrl: 'https://meet.google.com/abc-defg-hij',
  });
  fake.events.add('evt-future');
  const pending = await mk(9, { status: 'PENDING' });
  await db.patientAccessToken.create({
    data: { tenantId: tenant.id, email: 'marina@exemplo.com', tokenHash: `h-${seq}-${Date.now()}`, expiresAt: at(1) },
  });
  const post = (id: string, body: unknown = { confirm: true }) =>
    http.post(`/api/v1/contacts/${id}/erase`).set('Cookie', cookie).send(body as object);
  const get = (p: string) => http.get(`/api/v1${p}`).set('Cookie', cookie);
  return { tenant, user, cookie, contact, service, series, conv, done, unpaid, future, pending, post, get, phone };
}

describe('apagar (anonimizar) um paciente', () => {
  it('anonimiza o cadastro e apaga a identidade', async () => {
    const s = await setup();
    const r = await s.post(s.contact.id).expect(201);
    expect(r.body).toEqual({ erased: true, cancelledSessions: 2 });
    const c = await db.contact.findUniqueOrThrow({ where: { id: s.contact.id } });
    expect(c.name).toBe('Paciente removido');
    expect(c.phone).toBe(`removido:${s.contact.id}`);
    expect(c.email).toBeNull();
    expect(c.paymentRule).toBeNull();
    expect(c.erasedAt).not.toBeNull();
  });

  it('não mexe no financeiro e limpa as anotações', async () => {
    const s = await setup();
    const before = await db.appointment.findMany({
      where: { tenantId: s.tenant.id, status: 'COMPLETED' },
      orderBy: { id: 'asc' },
      select: { id: true, status: true, paid: true, serviceId: true },
    });
    const overview = await s.get('/overview').expect(200);
    await s.post(s.contact.id).expect(201);
    const after = await db.appointment.findMany({
      where: { tenantId: s.tenant.id, status: 'COMPLETED' },
      orderBy: { id: 'asc' },
      select: { id: true, status: true, paid: true, serviceId: true },
    });
    expect(after).toEqual(before);
    expect((await s.get('/overview').expect(200)).body.receivable).toEqual(overview.body.receivable);
    const notes = await db.appointment.findMany({
      where: { contactId: s.contact.id },
      select: { notes: true },
    });
    expect(notes.every((n) => n.notes === null)).toBe(true);
  });

  it('cancela as sessões futuras, libera o horário e apaga o evento do Google', async () => {
    const s = await setup();
    await s.post(s.contact.id).expect(201);
    for (const a of [s.future, s.pending]) {
      const row = await db.appointment.findUniqueOrThrow({ where: { id: a.id } });
      expect(row.status).toBe('CANCELLED');
      expect(row.cancelReason).toBe('Paciente removido');
      expect(row.cancelledAt).not.toBeNull();
    }
    expect((await db.appointment.findUniqueOrThrow({ where: { id: s.done.id } })).status).toBe('COMPLETED');
    expect(fake.calls.some((c) => c.op === 'delete' && c.eventId === 'evt-future')).toBe(true);
    expect((await db.appointment.findUniqueOrThrow({ where: { id: s.future.id } })).googleEventId).toBeNull();
  });

  it('apaga também o motivo de cancelamento escrito à mão nas sessões antigas', async () => {
    const s = await setup();
    const old = await db.appointment.create({
      data: {
        tenantId: s.tenant.id,
        contactId: s.contact.id,
        serviceId: s.service.id,
        source: 'ADMIN',
        status: 'CANCELLED',
        cancelledAt: new Date(Date.now() - 20 * 86_400_000),
        cancelReason: 'Internada com pneumonia',
        scheduledAt: new Date(Date.now() - 21 * 86_400_000),
        endsAt: new Date(Date.now() - 21 * 86_400_000 + 50 * 60_000),
      },
    });
    await s.post(s.contact.id).expect(201);
    expect((await db.appointment.findUniqueOrThrow({ where: { id: old.id } })).cancelReason).toBeNull();
    expect((await db.appointment.findUniqueOrThrow({ where: { id: s.future.id } })).cancelReason).toBe('Paciente removido');
  });

  it('encerra os atendimentos recorrentes', async () => {
    const s = await setup();
    await s.post(s.contact.id).expect(201);
    expect((await db.appointmentSeries.findUniqueOrThrow({ where: { id: s.series.id } })).endedAt).not.toBeNull();
  });

  it('apaga conversas, mensagens e links de acesso, e solta a sessão da conversa', async () => {
    const s = await setup();
    await s.post(s.contact.id).expect(201);
    expect(await db.conversation.count({ where: { contactId: s.contact.id } })).toBe(0);
    expect(await db.message.count({ where: { conversationId: s.conv.id } })).toBe(0);
    expect(await db.patientAccessToken.count({ where: { tenantId: s.tenant.id, email: 'marina@exemplo.com' } })).toBe(0);
    expect((await db.appointment.findUniqueOrThrow({ where: { id: s.done.id } })).conversationId).toBeNull();
  });

  it('paciente apagado não recebe sessão nem atendimento recorrente novos', async () => {
    const s = await setup();
    await s.post(s.contact.id).expect(201);
    const when = new Date(Date.now() + 20 * 86_400_000).toISOString();
    await http
      .post('/api/v1/appointments')
      .set('Cookie', s.cookie)
      .send({ contactId: s.contact.id, serviceId: s.service.id, startsAt: when })
      .expect(404);
    await http
      .post('/api/v1/appointment-series')
      .set('Cookie', s.cookie)
      .send({ contactId: s.contact.id, serviceId: s.service.id, weekday: 3, startTime: '10:00', count: 4 })
      .expect(404);
  });

  it('só ADMIN apaga, e exige a confirmação', async () => {
    const agent = await setup('AGENT');
    await agent.post(agent.contact.id).expect(403);
    expect((await db.contact.findUniqueOrThrow({ where: { id: agent.contact.id } })).erasedAt).toBeNull();
    const s = await setup();
    await s.post(s.contact.id, {}).expect(400);
    await s.post(s.contact.id, { confirm: false }).expect(400);
    expect((await db.contact.findUniqueOrThrow({ where: { id: s.contact.id } })).erasedAt).toBeNull();
  });

  it('outra empresa responde 404 e nada muda; apagar de novo também', async () => {
    const a = await setup();
    const b = await setup();
    await b.post(a.contact.id).expect(404);
    expect((await db.contact.findUniqueOrThrow({ where: { id: a.contact.id } })).erasedAt).toBeNull();
    await a.post(a.contact.id).expect(201);
    await a.post(a.contact.id).expect(404);
  });

  it('audita só o id e as contagens, e o telefone volta a poder ser usado', async () => {
    const s = await setup();
    await s.post(s.contact.id).expect(201);
    const row = await db.auditLog.findFirstOrThrow({
      where: { tenantId: s.tenant.id, action: 'contact.erased' },
    });
    expect(JSON.stringify(row.metadata)).not.toContain('Marina');
    expect(JSON.stringify(row.metadata)).not.toContain(s.phone);
    expect(row.metadata).toMatchObject({ contactId: s.contact.id, cancelledSessions: 2 });
    const again = await db.contact.create({ data: { tenantId: s.tenant.id, phone: s.phone, name: 'Nova' } });
    expect(again.id).not.toBe(s.contact.id);
    await s.get(`/contacts/${s.contact.id}`).expect(404);
  });
});
