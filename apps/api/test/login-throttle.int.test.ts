import { createHash, randomUUID } from 'node:crypto';
import type { INestApplication } from '@nestjs/common';
import request from 'supertest';
import { afterAll, beforeAll, beforeEach, describe, expect, it } from 'vitest';
import { LOGIN_PER_EMAIL_IP, LOGIN_PER_IP, LoginRateLimiter } from '../src/auth/login-rate-limiter.js';
import { createApp, createTenant, createUser, db, dropTenants, TEST_PASSWORD } from './support.js';

// Um salto de proxy: o IP do cliente é o último endereço de X-Forwarded-For.
process.env['TRUST_PROXY_HOPS'] = '1';

let app: INestApplication;
let http: ReturnType<typeof request>;
let email: string;

beforeAll(async () => {
  app = await createApp();
  http = request(app.getHttpServer());
  const { tenant } = await createTenant('PSYCHOLOGIST', 'thr');
  const user = await createUser({ tenantIds: [tenant.id], name: 'Helena' });
  email = user.email;
});
beforeEach(() => {
  const limiter = app.get(LoginRateLimiter);
  limiter.perIp = { ...LOGIN_PER_IP };
  limiter.perEmailIp = { ...LOGIN_PER_EMAIL_IP };
  limiter.reset();
});
afterAll(async () => {
  await dropTenants();
  await app?.close();
});

const newIp = () => `10.${Math.floor(Math.random() * 250)}.${Math.floor(Math.random() * 250)}.${Math.floor(Math.random() * 250)}`;
const attempt = (ip: string, body: { email: string; password: string }) =>
  http.post('/api/v1/auth/login').set('X-Forwarded-For', ip).send(body);
const wrong = (ip: string, who = email) => attempt(ip, { email: who, password: 'errada-errada-1' });
const right = (ip: string) => attempt(ip, { email, password: TEST_PASSWORD });

describe('limite de tentativas no login', () => {
  it('a 11ª tentativa do mesmo IP responde 429, mesmo com a senha certa', async () => {
    const ip = newIp();
    for (let i = 0; i < 10; i++) {
      const res = await wrong(ip, `outro${i}-${randomUUID().slice(0, 4)}@exemplo.com`);
      expect(res.status).toBe(401);
    }
    const res = await right(ip);
    expect(res.status).toBe(429);
  });

  it('o 6º login errado do mesmo e-mail e IP responde 429, e a senha certa também fica barrada', async () => {
    const ip = newIp();
    for (let i = 0; i < 5; i++) expect((await wrong(ip)).status).toBe(401);
    expect((await wrong(ip)).status).toBe(429);
    expect((await right(ip)).status).toBe(429);
  });

  it('outro IP continua entrando com a senha certa', async () => {
    const blocked = newIp();
    for (let i = 0; i < 5; i++) await wrong(blocked);
    expect((await wrong(blocked)).status).toBe(429);
    expect((await right(newIp())).status).toBe(200);
  });

  it('o 429 traz Retry-After e corpo neutro, sem dizer se o e-mail existe', async () => {
    const ip = newIp();
    for (let i = 0; i < 5; i++) await wrong(ip, 'ninguem@exemplo.com');
    const res = await wrong(ip, 'ninguem@exemplo.com');
    expect(res.status).toBe(429);
    expect(Number(res.headers['retry-after'])).toBeGreaterThan(0);
    expect(res.body.error.code).toBe('RATE_LIMITED');
    expect(JSON.stringify(res.body)).not.toMatch(/e-?mail|exist|conta/i);
  });

  it('logins corretos não esgotam o limite por e-mail e IP', async () => {
    const limiter = app.get(LoginRateLimiter);
    limiter.perIp = { limit: 1000, windowMs: 60_000 };
    const ip = newIp();
    for (let i = 0; i < 7; i++) expect((await right(ip)).status).toBe(200);
    expect((await wrong(ip)).status).toBe(401);
  });

  it('com um salto de proxy, o IP é o último de X-Forwarded-For e o primeiro forjado não conta', async () => {
    const real = newIp();
    for (let i = 0; i < 5; i++) await wrong(real);
    // O cliente forja o começo da lista; o proxy acrescenta o IP real no fim.
    const forged = await wrong(`1.2.3.4, ${real}`);
    expect(forged.status).toBe(429);
    // IPs finais diferentes têm contadores diferentes.
    expect((await wrong(newIp())).status).toBe(401);
  });

  it('registra auth.login_throttled uma vez por janela, com IP e e-mail em hash', async () => {
    const ip = newIp();
    for (let i = 0; i < 5; i++) await wrong(ip);
    for (let i = 0; i < 3; i++) expect((await wrong(ip)).status).toBe(429);
    const ipHash = createHash('sha256').update(ip).digest('hex');
    const rows = await db.auditLog.findMany({ where: { action: 'auth.login_throttled' } });
    const mine = rows.filter((r) => (r.metadata as { ipHash?: string }).ipHash === ipHash);
    expect(mine).toHaveLength(1);
    expect(JSON.stringify(mine[0]!.metadata)).not.toContain(email);
    expect(mine[0]!.ip).toBeNull();
  });
});
