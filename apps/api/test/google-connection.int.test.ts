import type { INestApplication } from '@nestjs/common';
import { SignJWT } from 'jose';
import request from 'supertest';
import { afterAll, beforeAll, describe, expect, it } from 'vitest';
import { GOOGLE_CALENDAR } from '../src/google/google-calendar.js';
import { FakeGoogleCalendar } from './fake-google-calendar.js';
import { createApp, createTenant, createUser, db, dropTenants, login } from './support.js';

process.env['GOOGLE_CLIENT_ID'] = 'cid';
process.env['GOOGLE_CLIENT_SECRET'] = 'secret';
process.env['GOOGLE_REDIRECT_URI'] = 'http://localhost:3001/api/v1/integrations/google/callback';

const fake = new FakeGoogleCalendar();
let app: INestApplication;
let http: ReturnType<typeof request>;

beforeAll(async () => {
  app = await createApp([], (b) => b.overrideProvider(GOOGLE_CALENDAR).useValue(fake));
  http = request(app.getHttpServer());
});
afterAll(async () => {
  await dropTenants();
  await app?.close();
});

async function setup(role: 'ADMIN' | 'AGENT' = 'ADMIN') {
  const { tenant } = await createTenant('PSYCHOLOGIST', 'gc');
  const user = await createUser({ tenantIds: [tenant.id], role });
  const { cookie } = await login(app, user.email);
  return { tenant, user, cookie };
}
const stateOf = (url: string) => new URL(url).searchParams.get('state')!;
async function connectUrl(cookie: string) {
  const res = await http.post('/api/v1/integrations/google/connect').set('Cookie', cookie).expect(201);
  return res.body.url as string;
}
const callback = (cookie: string, code: string, state: string) =>
  http.get('/api/v1/integrations/google/callback').query({ code, state }).set('Cookie', cookie);

describe('conexão com a conta Google', () => {
  it('sem conexão, o status é NOT_CONNECTED e a função está disponível', async () => {
    const { cookie } = await setup();
    const res = await http.get('/api/v1/integrations/google/status').set('Cookie', cookie).expect(200);
    expect(res.body).toEqual({ available: true, status: 'NOT_CONNECTED', googleEmail: null });
  });

  it('o connect devolve a URL do Google com um state assinado de 10 minutos', async () => {
    const { cookie } = await setup();
    const url = await connectUrl(cookie);
    expect(url.startsWith('https://accounts.google.test/auth')).toBe(true);
    const payload = JSON.parse(Buffer.from(stateOf(url).split('.')[1]!, 'base64url').toString());
    expect(payload.exp - payload.iat).toBe(600);
  });

  it('o callback válido grava a conexão com o refresh token cifrado', async () => {
    const { tenant, cookie } = await setup();
    fake.codes.set('c1', { refreshToken: 'rt-segredo-1', googleEmail: 'h@gmail.com' });
    const res = await callback(cookie, 'c1', stateOf(await connectUrl(cookie))).expect(302);
    expect(res.headers['location']).toMatch(/\/painel\/settings\?google=conectado$/);
    const row = await db.googleConnection.findUniqueOrThrow({ where: { tenantId: tenant.id } });
    expect(row.status).toBe('CONNECTED');
    expect(row.googleEmail).toBe('h@gmail.com');
    expect(row.refreshTokenSealed.startsWith('v1.')).toBe(true);
    expect(row.refreshTokenSealed).not.toContain('rt-segredo-1');
    const status = await http.get('/api/v1/integrations/google/status').set('Cookie', cookie);
    expect(status.body).toEqual({ available: true, status: 'CONNECTED', googleEmail: 'h@gmail.com' });
  });

  it('state adulterado, vencido, de outra empresa ou de outro usuário não grava nada', async () => {
    const a = await setup();
    const b = await setup();
    fake.codes.set('c2', { refreshToken: 'rt2', googleEmail: 'x@gmail.com' });
    const urlA = await connectUrl(a.cookie);
    const key = new TextEncoder().encode(process.env['JWT_SECRET']);
    const forged = async (claims: Record<string, unknown>, exp: string) =>
      new SignJWT(claims)
        .setProtectedHeader({ alg: 'HS256' })
        .setAudience('google-state')
        .setIssuedAt()
        .setExpirationTime(exp)
        .sign(key);
    const cases = [
      stateOf(urlA).slice(0, -3) + 'abc',
      await forged({ tid: a.tenant.id, uid: a.user.id }, '-1m'),
    ];
    for (const state of cases) {
      const res = await callback(a.cookie, 'c2', state).expect(302);
      expect(res.headers['location']).toMatch(/google=erro$/);
    }
    // state de A usado na sessão de B (outra empresa e outro usuário)
    const cross = await callback(b.cookie, 'c2', stateOf(urlA)).expect(302);
    expect(cross.headers['location']).toMatch(/google=erro$/);
    expect(await db.googleConnection.count({ where: { tenantId: { in: [a.tenant.id, b.tenant.id] } } })).toBe(0);
  });

  it('reconectar substitui a conexão', async () => {
    const { tenant, cookie } = await setup();
    fake.codes.set('c3', { refreshToken: 'rt3', googleEmail: 'um@gmail.com' });
    fake.codes.set('c4', { refreshToken: 'rt4', googleEmail: 'dois@gmail.com' });
    await callback(cookie, 'c3', stateOf(await connectUrl(cookie)));
    await db.googleConnection.update({ where: { tenantId: tenant.id }, data: { status: 'BROKEN' } });
    await callback(cookie, 'c4', stateOf(await connectUrl(cookie)));
    const rows = await db.googleConnection.findMany({ where: { tenantId: tenant.id } });
    expect(rows).toHaveLength(1);
    expect(rows[0]!.googleEmail).toBe('dois@gmail.com');
    expect(rows[0]!.status).toBe('CONNECTED');
  });

  it('desconectar revoga no Google e apaga a conexão', async () => {
    const { tenant, cookie } = await setup();
    fake.codes.set('c5', { refreshToken: 'rt5', googleEmail: 'h@gmail.com' });
    await callback(cookie, 'c5', stateOf(await connectUrl(cookie)));
    await http.delete('/api/v1/integrations/google').set('Cookie', cookie).expect(200);
    expect(fake.calls.some((c) => c.op === 'revoke' && c.refreshToken === 'rt5')).toBe(true);
    expect(await db.googleConnection.count({ where: { tenantId: tenant.id } })).toBe(0);
  });

  it('quem não é ADMIN recebe 403 ao conectar e ao desconectar', async () => {
    const { cookie } = await setup('AGENT');
    await http.post('/api/v1/integrations/google/connect').set('Cookie', cookie).expect(403);
    await http.delete('/api/v1/integrations/google').set('Cookie', cookie).expect(403);
  });
});
