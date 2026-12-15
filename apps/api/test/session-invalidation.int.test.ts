import type { INestApplication } from '@nestjs/common';
import request from 'supertest';
import { afterAll, beforeAll, describe, expect, it } from 'vitest';
import { InvitesService } from '../src/invites/invites.service.js';
import { TokenService } from '../src/auth/token.service.js';
import { createApp, createTenant, createUser, db, dropTenants, login, TEST_PASSWORD } from './support.js';

let app: INestApplication;
let http: ReturnType<typeof request>;
let tenantId: string;

beforeAll(async () => {
  app = await createApp();
  http = request(app.getHttpServer());
  tenantId = (await createTenant('PSYCHOLOGIST', 'ses')).tenant.id;
});
afterAll(async () => {
  await dropTenants();
  await app?.close();
});

/** O `iat` do token tem precisão de segundo: espera virar o segundo antes de revogar. */
const tick = () => new Promise((r) => setTimeout(r, 1100));
const me = (cookie: string) => http.get('/api/v1/auth/me').set('Cookie', cookie);
const newUser = () => createUser({ tenantIds: [tenantId], name: 'Helena' });

describe('sair invalida as sessões antigas', () => {
  it('depois do logout, o cookie antigo responde 401, mesmo reenviado à mão', async () => {
    const user = await newUser();
    const { cookie } = await login(app, user.email);
    expect((await me(cookie)).status).toBe(200);
    await tick();
    await http.post('/api/v1/auth/logout').set('Cookie', cookie).expect(200);
    expect((await me(cookie)).status).toBe(401);
  });

  it('um login novo depois do logout vale', async () => {
    const user = await newUser();
    const old = await login(app, user.email);
    await tick();
    await http.post('/api/v1/auth/logout').set('Cookie', old.cookie).expect(200);
    const fresh = await login(app, user.email);
    expect((await me(fresh.cookie)).status).toBe(200);
    expect((await me(old.cookie)).status).toBe(401);
  });

  it('o logout também vale para quem usa Bearer', async () => {
    const user = await newUser();
    const { token } = await login(app, user.email);
    await tick();
    await http.post('/api/v1/auth/logout').set('Authorization', `Bearer ${token}`).expect(200);
    expect((await http.get('/api/v1/auth/me').set('Authorization', `Bearer ${token}`)).status).toBe(401);
  });

  it('logout sem cookie ou com cookie inválido responde 200 e não altera o usuário', async () => {
    const user = await newUser();
    await http.post('/api/v1/auth/logout').expect(200);
    await http.post('/api/v1/auth/logout').set('Cookie', 'rhrosa_session=lixo.lixo.lixo').expect(200);
    const row = await db.user.findUniqueOrThrow({ where: { id: user.id } });
    expect(row.sessionsValidFrom).toBeNull();
  });

  it('usuário sem sessionsValidFrom segue válido', async () => {
    const user = await newUser();
    const { cookie } = await login(app, user.email);
    expect((await db.user.findUniqueOrThrow({ where: { id: user.id } })).sessionsValidFrom).toBeNull();
    expect((await me(cookie)).status).toBe(200);
  });

  it('registra auth.logout na auditoria, sem dado pessoal', async () => {
    const user = await newUser();
    const { cookie } = await login(app, user.email);
    await tick();
    await http.post('/api/v1/auth/logout').set('Cookie', cookie).expect(200);
    const row = await db.auditLog.findFirstOrThrow({ where: { action: 'auth.logout', actorUserId: user.id } });
    expect(JSON.stringify(row.metadata)).not.toContain(user.email);
  });

  it('o logout de um usuário não derruba a sessão de suporte do operador', async () => {
    const operator = await createUser({ platformRole: 'ADMIN', name: 'Operadora' });
    const support = await app.get(TokenService).signSupport(operator.id, tenantId, 'Chamado 1');
    const user = await newUser();
    const { cookie } = await login(app, user.email);
    await tick();
    await http.post('/api/v1/auth/logout').set('Cookie', cookie).expect(200);
    const res = await http.get('/api/v1/auth/me').set('Authorization', `Bearer ${support.token}`);
    expect(res.status).toBe(200);
  });
});

describe('redefinir a senha invalida as sessões antigas', () => {
  it('concluir a redefinição derruba os tokens anteriores; o login novo vale', async () => {
    const user = await newUser();
    const old = await login(app, user.email);
    const link = await app.get(InvitesService).create({
      tenantId,
      email: user.email,
      role: 'ADMIN',
      purpose: 'PASSWORD_RESET',
      createdById: user.id,
    });
    await tick();
    await http.post(`/api/v1/auth/invites/${link.token}/accept`).send({ password: 'outra-senha-forte-9' }).expect(200);
    expect((await me(old.cookie)).status).toBe(401);
    const fresh = await login(app, user.email, 'outra-senha-forte-9');
    expect((await me(fresh.cookie)).status).toBe(200);
    await http.post('/api/v1/auth/login').send({ email: user.email, password: TEST_PASSWORD }).expect(401);
  });
});
