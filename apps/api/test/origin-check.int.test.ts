import type { INestApplication } from '@nestjs/common';
import request from 'supertest';
import { afterAll, beforeAll, describe, expect, it } from 'vitest';
import { ENV, type Env } from '../src/config/env.js';
import { createApp, createTenant, createUser, dropTenants, login, TEST_PASSWORD } from './support.js';

let app: INestApplication;
let http: ReturnType<typeof request>;
let webOrigin: string;
let email: string;
let cookie: string;
const EVIL = 'https://site-malicioso.example';

beforeAll(async () => {
  app = await createApp();
  http = request(app.getHttpServer());
  webOrigin = app.get<Env>(ENV).WEB_ORIGIN.replace(/\/+$/, '');
  const { tenant } = await createTenant('PSYCHOLOGIST', 'org');
  const user = await createUser({ tenantIds: [tenant.id], name: 'Helena' });
  email = user.email;
  cookie = (await login(app, email)).cookie;
});
afterAll(async () => {
  await dropTenants();
  await app?.close();
});

const isOriginRefusal = (res: request.Response) =>
  res.status === 403 && /origem/i.test(String(res.body?.error?.message));

describe('checagem de Origin nas mutações', () => {
  it('POST de login com Origin estranho responde 403 e não autentica', async () => {
    const res = await http
      .post('/api/v1/auth/login')
      .set('Origin', EVIL)
      .send({ email, password: TEST_PASSWORD });
    expect(isOriginRefusal(res)).toBe(true);
    expect(res.headers['set-cookie']).toBeUndefined();
  });

  it('POST com o Origin do site passa, e sem Origin também', async () => {
    const a = await http.post('/api/v1/auth/login').set('Origin', webOrigin).send({ email, password: TEST_PASSWORD });
    expect(a.status).toBe(200);
    const b = await http.post('/api/v1/auth/login').send({ email, password: TEST_PASSWORD });
    expect(b.status).toBe(200);
  });

  it('o Origin do site com barra no fim também vale', async () => {
    const res = await http
      .post('/api/v1/auth/login')
      .set('Origin', `${webOrigin}/`)
      .send({ email, password: TEST_PASSWORD });
    expect(res.status).toBe(200);
  });

  it('PATCH e DELETE com Origin estranho respondem 403 sem executar a ação', async () => {
    const patch = await http.patch('/api/v1/settings').set('Cookie', cookie).set('Origin', EVIL).send({ name: 'Hackeada' });
    expect(isOriginRefusal(patch)).toBe(true);
    const del = await http.delete('/api/v1/integrations/google').set('Cookie', cookie).set('Origin', EVIL);
    expect(isOriginRefusal(del)).toBe(true);
    const settings = await http.get('/api/v1/settings').set('Cookie', cookie);
    expect(settings.body.tenant.name).not.toBe('Hackeada');
  });

  it('GET com Origin estranho passa', async () => {
    const res = await http.get('/api/v1/auth/me').set('Cookie', cookie).set('Origin', EVIL);
    expect(res.status).toBe(200);
  });

  it('os webhooks do WhatsApp e do Asaas não são barrados pela checagem de origem', async () => {
    for (const path of ['/api/v1/channels/whatsapp/webhook', '/api/v1/billing/webhook']) {
      const res = await http.post(path).set('Origin', EVIL).send({});
      expect(isOriginRefusal(res)).toBe(false);
    }
  });
});

describe('logs sem token na URL', () => {
  it('mascara o token dos convites e qualquer ?token= na URL registrada', async () => {
    const { scrubUrl } = await import('../src/common/log-serializers.js');
    expect(scrubUrl('/api/v1/auth/invites/abcDEF123_-xyzabcDEF123/accept')).toBe(
      '/api/v1/auth/invites/[oculto]/accept',
    );
    expect(scrubUrl('/api/v1/auth/invites/abcDEF123_-xyzabcDEF123')).toBe('/api/v1/auth/invites/[oculto]');
    expect(scrubUrl('/api/v1/x?token=segredo&a=1')).toBe('/api/v1/x?token=[oculto]&a=1');
    expect(scrubUrl('/api/v1/appointments?from=2031-01-01')).toBe('/api/v1/appointments?from=2031-01-01');
    expect(scrubUrl(undefined)).toBeUndefined();
  });

  it('o serializador de requisição não leva cabeçalhos nem corpo', async () => {
    const { requestSerializer } = await import('../src/common/log-serializers.js');
    const out = requestSerializer({
      id: 'r1',
      method: 'POST',
      url: '/api/v1/auth/invites/abcDEF123_-xyzabcDEF123/accept',
      headers: { cookie: 'segredo', authorization: 'Bearer x' },
      body: { password: 'senha' },
    } as never);
    expect(JSON.stringify(out)).not.toMatch(/segredo|Bearer|senha|abcDEF123/);
    expect(out).toMatchObject({ id: 'r1', method: 'POST' });
  });
});
