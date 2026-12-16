import { createHash } from 'node:crypto';
import type { INestApplication } from '@nestjs/common';
import { verify } from '@node-rs/argon2';
import request from 'supertest';
import { afterAll, beforeAll, beforeEach, describe, expect, it, vi } from 'vitest';
import { SignupRateLimiter } from '../src/auth/signup-rate-limiter.js';
import { MAILER, type MailMessage, type Mailer } from '../src/mail/mailer.js';
import { createApp, db, dropTenants, sessionFrom, trackEmail, trackTenant } from './support.js';

let app: INestApplication;
let http: ReturnType<typeof request>;
let sent: MailMessage[] = [];
let seq = 0;

const PASSWORD = 'uma-senha-forte-1';
const unique = () => `${Date.now().toString(36)}${seq++}`;
const signupBody = (over: Record<string, unknown> = {}) => ({
  name: 'Helena Souza',
  email: `helena.${unique()}@exemplo.com`,
  password: PASSWORD,
  ...over,
});

/** Cadastro que deve dar certo; registra empresa e usuário para limpeza. */
async function signup(over: Record<string, unknown> = {}) {
  const body = signupBody(over);
  const res = await http.post('/api/v1/auth/signup').send(body).expect(201);
  trackEmail(body.email as string);
  trackTenant(res.body.activeTenant.tenantId);
  return { body, res };
}

const tokenFrom = (message: MailMessage) => /token=([\w-]+)/.exec(message.text)![1]!;

beforeAll(async () => {
  app = await createApp();
  http = request(app.getHttpServer());
  const mailer = app.get<Mailer>(MAILER);
  vi.spyOn(mailer, 'send').mockImplementation(async (m) => {
    sent.push(m);
  });
});

beforeEach(() => {
  sent = [];
  app.get(SignupRateLimiter).reset();
});

afterAll(async () => {
  await dropTenants();
  await app?.close();
});

describe('cadastro', () => {
  it('cria usuário, empresa de psicólogo e vínculo ADMIN, abre a sessão e envia o e-mail de verificação', async () => {
    const { body, res } = await signup();
    expect(res.body.user).toMatchObject({ name: 'Helena Souza', email: body.email });
    expect(res.body.activeTenant).toMatchObject({ businessType: 'PSYCHOLOGIST', role: 'ADMIN' });
    expect(res.body.memberships).toHaveLength(1);
    const { cookie } = sessionFrom(res);
    const me = await http.get('/api/v1/auth/me').set('Cookie', cookie).expect(200);
    expect(me.body.user.email).toBe(body.email);

    const user = await db.user.findUniqueOrThrow({ where: { email: body.email as string } });
    expect(user.emailVerifiedAt).toBeNull();
    expect(await verify(user.passwordHash!, PASSWORD)).toBe(true);

    expect(sent).toHaveLength(1);
    expect(sent[0]!.to).toBe(body.email);
    expect(sent[0]!.text).toMatch(/\/verificar-email\?token=[\w-]{20,}/);
    expect(sent[0]!.text).not.toContain(PASSWORD);
    await http
      .post('/api/v1/auth/login')
      .send({ email: body.email, password: PASSWORD })
      .expect(200);
  });

  it('grava o e-mail em minúsculas e recusa o mesmo e-mail em outra caixa (409 CONFLICT)', async () => {
    const email = `Ana.${unique()}@Exemplo.com`;
    await signup({ email });
    const stored = await db.user.findUnique({ where: { email: email.toLowerCase() } });
    expect(stored).not.toBeNull();
    const again = await http.post('/api/v1/auth/signup').send(signupBody({ email: email.toUpperCase() }));
    expect(again.status).toBe(409);
    expect(again.body.error.code).toBe('CONFLICT');
  });

  it('exige senha de 8 a 72 caracteres, nome e e-mail válidos (400)', async () => {
    for (const over of [
      { password: '1234567' },
      { password: 'x'.repeat(73) },
      { name: 'A' },
      { name: 'Helena123' },
      { name: 'Helena@@' },
      { email: 'sem-arroba' },
      { email: 'sem-ponto@dominio' },
    ]) {
      await http.post('/api/v1/auth/signup').send(signupBody(over)).expect(400);
    }
  });

  it('slug reservado ou já usado: 409; formato inválido: 400; e nada fica gravado', async () => {
    const mine = `psi-${unique()}`;
    await signup({ slug: mine });
    const reserved = await http.post('/api/v1/auth/signup').send(signupBody({ slug: 'admin' }));
    expect(reserved.status).toBe(409);
    const taken = signupBody({ slug: mine });
    const dup = await http.post('/api/v1/auth/signup').send(taken);
    expect(dup.status).toBe(409);
    expect(dup.body.error.code).toBe('CONFLICT');
    expect(await db.user.findUnique({ where: { email: taken.email } })).toBeNull();
    await http.post('/api/v1/auth/signup').send(signupBody({ slug: 'AB' })).expect(400);
    await http.post('/api/v1/auth/signup').send(signupBody({ slug: 'com espaço' })).expect(400);
  });

  it('sem slug, dois cadastros com o mesmo nome geram endereços distintos', async () => {
    const name = `Marcos Teste ${unique().replace(/\d/g, (d) => 'abcdefghij'[Number(d)]!)}`;
    const a = await signup({ name });
    const b = await signup({ name });
    expect(a.res.body.activeTenant.tenantSlug).not.toBe(b.res.body.activeTenant.tenantSlug);
    expect(b.res.body.activeTenant.tenantSlug).toMatch(/-2$/);
  });

  it('nome sem letras ou curto demais para virar endereço usa um padrão válido', async () => {
    const { res } = await signup({ name: '李小龍' });
    expect(res.body.activeTenant.tenantSlug).toMatch(/^[a-z0-9]+(-[a-z0-9]+)*$/);
    expect(res.body.activeTenant.tenantSlug.length).toBeGreaterThanOrEqual(3);
  });

  it('a 6ª tentativa do mesmo IP em 1 hora é barrada (429 RATE_LIMITED)', async () => {
    for (let n = 0; n < 5; n++) await signup();
    const res = await http.post('/api/v1/auth/signup').send(signupBody());
    expect(res.status).toBe(429);
    expect(res.body.error.code).toBe('RATE_LIMITED');
  });
});

describe('verificação de e-mail', () => {
  it('o token fica só como hash; usar preenche emailVerifiedAt e o segundo uso dá 410 INVITE_USED', async () => {
    const { body } = await signup();
    const token = tokenFrom(sent[0]!);
    const user = await db.user.findUniqueOrThrow({ where: { email: body.email as string } });
    const row = await db.emailVerification.findFirstOrThrow({ where: { userId: user.id } });
    expect(row.tokenHash).toBe(createHash('sha256').update(token).digest('hex'));
    expect(JSON.stringify(row)).not.toContain(token);

    const ok = await http.post('/api/v1/auth/verify-email').send({ token }).expect(200);
    expect(ok.body).toEqual({ ok: true });
    const after = await db.user.findUniqueOrThrow({ where: { id: user.id } });
    expect(after.emailVerifiedAt).not.toBeNull();

    const again = await http.post('/api/v1/auth/verify-email').send({ token });
    expect(again.status).toBe(410);
    expect(again.body.error.code).toBe('INVITE_USED');
  });

  it('token vencido: 410 INVITE_EXPIRED e o e-mail segue não verificado', async () => {
    const { body } = await signup();
    const token = tokenFrom(sent[0]!);
    await db.emailVerification.updateMany({ data: { expiresAt: new Date(Date.now() - 1000) }, where: { user: { email: body.email as string } } });
    const res = await http.post('/api/v1/auth/verify-email').send({ token });
    expect(res.status).toBe(410);
    expect(res.body.error.code).toBe('INVITE_EXPIRED');
    const user = await db.user.findUniqueOrThrow({ where: { email: body.email as string } });
    expect(user.emailVerifiedAt).toBeNull();
  });

  it('token inexistente ou malformado: 404; duas verificações simultâneas: só uma vale', async () => {
    await http.post('/api/v1/auth/verify-email').send({ token: 'a'.repeat(43) }).expect(404);
    await http.post('/api/v1/auth/verify-email').send({ token: 'curto' }).expect(404);
    await signup();
    const token = tokenFrom(sent[0]!);
    const results = await Promise.all([
      http.post('/api/v1/auth/verify-email').send({ token }),
      http.post('/api/v1/auth/verify-email').send({ token }),
    ]);
    expect(results.map((r) => r.status).sort()).toEqual([200, 410]);
  });
});
