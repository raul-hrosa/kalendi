import type { INestApplication } from '@nestjs/common';
import request from 'supertest';
import { afterAll, beforeAll, beforeEach, describe, expect, it, vi } from 'vitest';
import { ForgotRateLimiter } from '../src/invites/forgot-rate-limiter.js';
import { MAILER, type MailMessage, type Mailer } from '../src/mail/mailer.js';
import { createApp, createTenant, createUser, db, dropTenants, login, TEST_PASSWORD } from './support.js';

// Um salto de proxy: cada teste usa o próprio IP em X-Forwarded-For.
process.env['TRUST_PROXY_HOPS'] = '1';

let app: INestApplication;
let http: ReturnType<typeof request>;
let sent: MailMessage[] = [];
let sendDelayMs = 0;
let tenantId: string;

beforeAll(async () => {
  app = await createApp();
  http = request(app.getHttpServer());
  vi.spyOn(app.get<Mailer>(MAILER), 'send').mockImplementation(async (m) => {
    if (sendDelayMs) await new Promise((r) => setTimeout(r, sendDelayMs));
    sent.push(m);
  });
  tenantId = (await createTenant('PSYCHOLOGIST', 'fgt')).tenant.id;
});
beforeEach(() => {
  sent = [];
  sendDelayMs = 0;
  app.get(ForgotRateLimiter).reset();
});
afterAll(async () => {
  await dropTenants();
  await app?.close();
});

const newIp = () => `10.${Math.floor(Math.random() * 250)}.${Math.floor(Math.random() * 250)}.${Math.floor(Math.random() * 250)}`;
const forgot = (email: string, ip = newIp()) =>
  http.post('/api/v1/auth/forgot-password').set('X-Forwarded-For', ip).send({ email });
const until = async (check: () => boolean, ms = 3000) => {
  const end = Date.now() + ms;
  while (Date.now() < end && !check()) await new Promise((r) => setTimeout(r, 25));
};
const settle = () => new Promise((r) => setTimeout(r, 350));
const linkOf = (m: MailMessage) => /\/convite\/([\w-]+)/.exec(m.text)![1]!;

describe('recuperação de senha pelo próprio usuário', () => {
  it('conta existente: envia o link e ele aceita a senha nova', async () => {
    const user = await createUser({ tenantIds: [tenantId], name: 'Helena' });
    const res = await forgot(user.email).expect(200);
    expect(res.body).toEqual({ ok: true });
    await until(() => sent.length === 1);
    expect(sent).toHaveLength(1);
    expect(sent[0]!.to).toBe(user.email);
    expect(sent[0]!.subject).toMatch(/senha/i);
    await http
      .post(`/api/v1/auth/invites/${linkOf(sent[0]!)}/accept`)
      .send({ password: 'senha-nova-forte-7' })
      .expect(200);
    await http.post('/api/v1/auth/login').send({ email: user.email, password: TEST_PASSWORD }).expect(401);
    await login(app, user.email, 'senha-nova-forte-7');
  });

  it('e-mail inexistente responde igual e não envia nada', async () => {
    const user = await createUser({ tenantIds: [tenantId], name: 'Helena' });
    const real = await forgot(user.email);
    const unknown = await forgot('ninguem-aqui@exemplo.com');
    expect(unknown.status).toBe(real.status);
    expect(unknown.body).toEqual(real.body);
    await settle();
    expect(sent.map((m) => m.to)).toEqual([user.email]);
  });

  it('empresa suspensa ou usuário sem vínculo: resposta igual e nenhum e-mail', async () => {
    const { tenant } = await createTenant('PSYCHOLOGIST', 'fgs');
    const suspended = await createUser({ tenantIds: [tenant.id], name: 'Suspensa' });
    await db.tenant.update({ where: { id: tenant.id }, data: { status: 'SUSPENDED' } });
    const loose = await createUser({ name: 'Sem vínculo' });
    for (const email of [suspended.email, loose.email]) {
      const res = await forgot(email);
      expect(res.status).toBe(200);
      expect(res.body).toEqual({ ok: true });
    }
    await settle();
    expect(sent).toHaveLength(0);
  });

  it('a resposta não espera o envio do e-mail', async () => {
    const user = await createUser({ tenantIds: [tenantId], name: 'Helena' });
    sendDelayMs = 1200;
    const t0 = Date.now();
    await forgot(user.email).expect(200);
    expect(Date.now() - t0).toBeLessThan(600);
    await until(() => sent.length === 1, 4000);
    expect(sent).toHaveLength(1);
  });

  it('o 4º pedido do mesmo e-mail na hora responde igual, mas não envia', async () => {
    const user = await createUser({ tenantIds: [tenantId], name: 'Helena' });
    for (let i = 0; i < 4; i++) {
      const res = await forgot(user.email);
      expect(res.status).toBe(200);
      expect(res.body).toEqual({ ok: true });
    }
    await until(() => sent.length >= 3);
    await settle();
    expect(sent).toHaveLength(3);
  });

  it('o 6º pedido do mesmo IP responde igual, mas não envia', async () => {
    const ip = newIp();
    const users = await Promise.all(Array.from({ length: 6 }, () => createUser({ tenantIds: [tenantId] })));
    for (const u of users) expect((await forgot(u.email, ip)).status).toBe(200);
    await until(() => sent.length >= 5);
    await settle();
    expect(sent).toHaveLength(5);
  });

  it('um pedido novo invalida o link anterior', async () => {
    const user = await createUser({ tenantIds: [tenantId], name: 'Helena' });
    await forgot(user.email);
    await until(() => sent.length === 1);
    await forgot(user.email);
    await until(() => sent.length === 2);
    await http
      .post(`/api/v1/auth/invites/${linkOf(sent[0]!)}/accept`)
      .send({ password: 'senha-nova-forte-7' })
      .expect(410);
    await http
      .post(`/api/v1/auth/invites/${linkOf(sent[1]!)}/accept`)
      .send({ password: 'senha-nova-forte-7' })
      .expect(200);
  });

  it('e-mail em formato inválido responde 400', async () => {
    await forgot('isso-nao-e-email').expect(400);
  });
});
