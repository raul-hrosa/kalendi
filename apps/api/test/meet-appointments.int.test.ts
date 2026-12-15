import type { INestApplication } from '@nestjs/common';
import request from 'supertest';
import { afterAll, beforeAll, beforeEach, describe, expect, it, vi } from 'vitest';
import { encryptSecret } from '../src/channels/channel-secrets.js';
import { GOOGLE_CALENDAR, GoogleTemporaryError } from '../src/google/google-calendar.js';
import { MAILER, type MailMessage, type Mailer } from '../src/mail/mailer.js';
import { FakeGoogleCalendar } from './fake-google-calendar.js';
import { createApp, createTenant, createUser, db, dropTenants, login } from './support.js';

process.env['GOOGLE_CLIENT_ID'] = 'cid';
process.env['GOOGLE_CLIENT_SECRET'] = 'secret';
process.env['GOOGLE_REDIRECT_URI'] = 'http://localhost:3001/api/v1/integrations/google/callback';

const fake = new FakeGoogleCalendar();
let app: INestApplication;
let http: ReturnType<typeof request>;
let sent: MailMessage[] = [];
let seq = 0;

beforeAll(async () => {
  app = await createApp([], (b) => b.overrideProvider(GOOGLE_CALENDAR).useValue(fake));
  http = request(app.getHttpServer());
  vi.spyOn(app.get<Mailer>(MAILER), 'send').mockImplementation(async (m) => {
    sent.push(m);
  });
});
beforeEach(() => {
  sent = [];
  fake.calls = [];
});
afterAll(async () => {
  await dropTenants();
  await app?.close();
});

async function setup(opts: { connected?: boolean } = {}) {
  const { tenant } = await createTenant('PSYCHOLOGIST', 'ma');
  const user = await createUser({ tenantIds: [tenant.id], name: 'Helena' });
  const { cookie } = await login(app, user.email);
  if (opts.connected !== false) {
    await db.googleConnection.create({
      data: {
        tenantId: tenant.id,
        googleEmail: 'h@gmail.com',
        refreshTokenSealed: encryptSecret('rt-ma', process.env['CHANNEL_SECRETS_KEY']!),
      },
    });
  }
  const service = await db.service.findFirstOrThrow({ where: { tenantId: tenant.id } });
  const contact = await db.contact.create({
    data: { tenantId: tenant.id, phone: `+5511955${String(10000 + ++seq)}`, name: 'Maria', email: `m${seq}@exemplo.com` },
  });
  const get = (path: string) => http.get(`/api/v1${path}`).set('Cookie', cookie);
  const post = (path: string) => http.post(`/api/v1${path}`).set('Cookie', cookie);
  const patch = (path: string) => http.patch(`/api/v1${path}`).set('Cookie', cookie);

  /** Horários livres da grade, em ordem. */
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
  const pending = async (modality: 'ONLINE' | 'IN_PERSON') => {
    const [start] = await slots(1);
    const at = new Date(start!);
    return db.appointment.create({
      data: {
        tenantId: tenant.id,
        contactId: contact.id,
        serviceId: service.id,
        source: 'PUBLIC_LINK',
        status: 'PENDING',
        scheduledAt: at,
        endsAt: new Date(at.getTime() + 50 * 60_000),
        modality,
      },
    });
  };
  const createSession = async (modality: 'ONLINE' | 'IN_PERSON', index = 0) => {
    const start = (await slots(index + 1))[index]!;
    const res = await post('/appointments')
      .send({ serviceId: service.id, startsAt: start, contactId: contact.id, modality })
      .expect(201);
    return res.body as { id: string; meetUrl: string | null };
  };
  const reload = (id: string) => db.appointment.findUniqueOrThrow({ where: { id } });
  return { tenant, cookie, contact, service, get, post, patch, slots, pending, createSession, reload };
}

describe('Meet ao aprovar e criar', () => {
  it('aprovar pedido online cria o evento antes do e-mail, e o e-mail leva o link do Meet', async () => {
    const s = await setup();
    const row = await s.pending('ONLINE');
    const res = await s.post(`/appointments/${row.id}/approve`).send({}).expect(201);
    expect(res.body.meetUrl).toMatch(/^https:\/\/meet\.google\.com\/fake-/);
    expect(fake.count('create')).toBe(1);
    const mail = sent.find((m) => m.to === s.contact.email);
    expect(mail?.text).toContain(res.body.meetUrl);
  });

  it('aprovar com link manual no corpo não cria evento', async () => {
    const s = await setup();
    const row = await s.pending('ONLINE');
    const res = await s
      .post(`/appointments/${row.id}/approve`)
      .send({ meetUrl: 'https://meet.google.com/abc-defg-hij' })
      .expect(201);
    expect(res.body.meetUrl).toBe('https://meet.google.com/abc-defg-hij');
    expect(fake.count('create')).toBe(0);
  });

  it('aprovar pedido presencial não cria evento', async () => {
    const s = await setup();
    const row = await s.pending('IN_PERSON');
    await s.post(`/appointments/${row.id}/approve`).send({}).expect(201);
    expect(fake.count('create')).toBe(0);
  });

  it('criar sessão avulsa online cria o evento; presencial não', async () => {
    const s = await setup();
    const online = await s.createSession('ONLINE', 0);
    expect(online.meetUrl).toMatch(/^https:\/\/meet\.google\.com\/fake-/);
    const inPerson = await s.createSession('IN_PERSON', 1);
    expect(inPerson.meetUrl).toBeNull();
    expect(fake.count('create')).toBe(1);
  });

  it('voltar uma sessão realizada para confirmada cria o evento', async () => {
    const s = await setup();
    const a = await s.createSession('ONLINE');
    await s.patch(`/appointments/${a.id}`).send({ meetUrl: null }).expect(200); // apaga o evento e o link
    await s.patch(`/appointments/${a.id}`).send({ status: 'COMPLETED' }).expect(200);
    fake.calls = [];
    const res = await s.patch(`/appointments/${a.id}`).send({ status: 'CONFIRMED' }).expect(200);
    expect(res.body.meetUrl).toMatch(/^https:\/\/meet\.google\.com\/fake-/);
    expect(fake.count('create')).toBe(1);
  });
});

describe('Meet ao remarcar, cancelar e editar', () => {
  it('remarcar muda o horário do evento', async () => {
    const s = await setup();
    const a = await s.createSession('ONLINE', 0);
    const [, other] = await s.slots(2);
    fake.calls = [];
    await s.post(`/appointments/${a.id}/reschedule`).send({ startsAt: other }).expect(res200or201);
    const move = fake.calls.find((c) => c.op === 'move') as { startsAt: Date } | undefined;
    expect(move?.startsAt.toISOString()).toBe(new Date(other!).toISOString());
  });

  it('cancelar apaga o evento e limpa o link', async () => {
    const s = await setup();
    const a = await s.createSession('ONLINE');
    fake.calls = [];
    await s.patch(`/appointments/${a.id}/cancel`).send({ reason: 'Feriado' }).expect(res200or201);
    expect(fake.count('delete')).toBe(1);
    const row = await s.reload(a.id);
    expect(row.meetUrl).toBeNull();
    expect(row.googleEventId).toBeNull();
  });

  it('mudar para presencial apaga o evento e limpa o link', async () => {
    const s = await setup();
    const a = await s.createSession('ONLINE');
    fake.calls = [];
    const res = await s.patch(`/appointments/${a.id}`).send({ modality: 'IN_PERSON' }).expect(200);
    expect(res.body.meetUrl).toBeNull();
    expect(fake.count('delete')).toBe(1);
  });

  it('colar um link manual numa sessão com evento apaga o evento e mantém o link manual', async () => {
    const s = await setup();
    const a = await s.createSession('ONLINE');
    fake.calls = [];
    const res = await s
      .patch(`/appointments/${a.id}`)
      .send({ meetUrl: 'https://meet.google.com/manual-zzz' })
      .expect(200);
    expect(res.body.meetUrl).toBe('https://meet.google.com/manual-zzz');
    expect(fake.count('delete')).toBe(1);
    expect((await s.reload(a.id)).googleEventId).toBeNull();
  });

  it('limpar o link apaga o evento e não cria outro', async () => {
    const s = await setup();
    const a = await s.createSession('ONLINE');
    fake.calls = [];
    const res = await s.patch(`/appointments/${a.id}`).send({ meetUrl: null }).expect(200);
    expect(res.body.meetUrl).toBeNull();
    expect(fake.count('delete')).toBe(1);
    expect(fake.count('create')).toBe(0);
  });
});

describe('POST /appointments/:id/meet', () => {
  it('gera o link de uma sessão online confirmada sem link', async () => {
    const s = await setup({ connected: false });
    const a = await s.createSession('ONLINE');
    expect(a.meetUrl).toBeNull();
    await db.googleConnection.create({
      data: {
        tenantId: s.tenant.id,
        googleEmail: 'h@gmail.com',
        refreshTokenSealed: encryptSecret('rt-ma', process.env['CHANNEL_SECRETS_KEY']!),
      },
    });
    const res = await s.post(`/appointments/${a.id}/meet`).expect(res200or201);
    expect(res.body.meetUrl).toMatch(/^https:\/\/meet\.google\.com\/fake-/);
  });

  it('409 se for presencial ou já tiver link; 503 sem conexão; 404 de outra empresa', async () => {
    const s = await setup();
    const withLink = await s.createSession('ONLINE', 0);
    await s.post(`/appointments/${withLink.id}/meet`).expect(409);
    const inPerson = await s.createSession('IN_PERSON', 1);
    await s.post(`/appointments/${inPerson.id}/meet`).expect(409);

    const noConn = await setup({ connected: false });
    const b = await noConn.createSession('ONLINE');
    await noConn.post(`/appointments/${b.id}/meet`).expect(503);

    await s.post(`/appointments/${b.id}/meet`).expect(404);
  });
});

describe('quando o Google falha', () => {
  it('aprovar, criar, remarcar e cancelar continuam com sucesso', async () => {
    const s = await setup();
    const row = await s.pending('ONLINE');
    fake.failNext(new GoogleTemporaryError('x'));
    const approved = await s.post(`/appointments/${row.id}/approve`).send({}).expect(201);
    expect(approved.body.status).toBe('CONFIRMED');
    expect(approved.body.meetUrl).toBeNull();
    expect(sent.find((m) => m.to === s.contact.email)?.subject).toBe('Seu horário foi confirmado');

    fake.failNext(new GoogleTemporaryError('x'));
    const created = await s.createSession('ONLINE', 1);
    expect(created.meetUrl).toBeNull();

    const ok = await s.createSession('ONLINE', 2);
    const slots = await s.slots(6);
    fake.failNext(new GoogleTemporaryError('x'));
    await s.post(`/appointments/${ok.id}/reschedule`).send({ startsAt: slots[5] }).expect(res200or201);
    fake.failNext(new GoogleTemporaryError('x'));
    await s.patch(`/appointments/${ok.id}/cancel`).send({}).expect(res200or201);
  });
});

function res200or201(res: request.Response) {
  if (res.status !== 200 && res.status !== 201) throw new Error(`esperava 200 ou 201, veio ${res.status}`);
}
