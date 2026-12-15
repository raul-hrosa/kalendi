import type { INestApplication } from '@nestjs/common';
import request from 'supertest';
import { afterAll, beforeAll, beforeEach, describe, expect, it, vi } from 'vitest';
import { SignupRateLimiter } from '../src/auth/signup-rate-limiter.js';
import { BILLING_GATEWAY, type BillingGateway } from '../src/billing/billing-gateway.js';
import {
  createApp,
  createTenant,
  createUser,
  db,
  dropTenants,
  login,
  trackEmail,
  trackTenant,
} from './support.js';

const WEBHOOK_TOKEN = 'token-do-webhook-de-teste';
let app: INestApplication;
let http: ReturnType<typeof request>;
let gateway: BillingGateway;
let seq = 0;

interface Account {
  cookie: string;
  tenantId: string;
}

const api = (p: string) => `/api/v1${p}`;
const as = (a: Account) => ({
  get: (p: string) => http.get(api(p)).set('Cookie', a.cookie),
  post: (p: string, body: object = {}) => http.post(api(p)).set('Cookie', a.cookie).send(body),
});

/** Conta nova pelo cadastro (já nasce em teste grátis). */
async function newAccount(): Promise<Account> {
  const email = `cobranca.${Date.now().toString(36)}${seq++}@exemplo.com`;
  const res = await http
    .post(api('/auth/signup'))
    .send({ name: 'Helena Souza', email, password: 'uma-senha-forte-1' })
    .expect(201);
  trackEmail(email);
  const tenantId = res.body.activeTenant.tenantId as string;
  trackTenant(tenantId);
  const cookie = (res.headers['set-cookie'] as unknown as string[])[0]!.split(';')[0]!;
  return { cookie, tenantId };
}

const webhook = (event: string, subscriptionId: string, token: string | null = WEBHOOK_TOKEN) => {
  const req = http.post(api('/billing/webhook'));
  if (token) req.set('asaas-access-token', token);
  const body =
    event === 'SUBSCRIPTION_DELETED'
      ? { event, subscription: { id: subscriptionId } }
      : { event, payment: { subscription: subscriptionId, dueDate: '2031-01-10' } };
  return req.send(body);
};

const statusOf = async (tenantId: string) =>
  (await db.subscription.findUniqueOrThrow({ where: { tenantId } })).status;

/** Conta com assinatura no gateway falso, pronta para receber eventos. */
async function withGatewaySubscription(planKey: 'BASIC' | 'COMPLETE' = 'BASIC') {
  const account = await newAccount();
  const subscriptionId = `sub_${Date.now().toString(36)}${seq++}`;
  vi.spyOn(gateway, 'createSubscription').mockResolvedValueOnce({
    customerId: `cus_${seq}`,
    subscriptionId,
    checkoutUrl: 'https://pagamento.teste/checkout',
  });
  await as(account).post('/billing/checkout', { planKey }).expect(201);
  return { account, subscriptionId };
}

beforeAll(async () => {
  process.env['ASAAS_WEBHOOK_TOKEN'] = WEBHOOK_TOKEN;
  app = await createApp();
  http = request(app.getHttpServer());
  gateway = app.get<BillingGateway>(BILLING_GATEWAY);
});

beforeEach(() => app.get(SignupRateLimiter).reset());

afterAll(async () => {
  delete process.env['ASAAS_WEBHOOK_TOKEN'];
  await dropTenants();
  await app?.close();
});

describe('teste grátis e modo somente leitura', () => {
  it('conta nova está em TRIAL por 14 dias, plano básico a R$ 19,90', async () => {
    const a = await newAccount();
    const res = await as(a).get('/billing').expect(200);
    expect(res.body).toMatchObject({ status: 'TRIAL', planKey: 'BASIC', daysLeft: 14, readOnly: false });
    const plan = await db.tenantPlan.findUniqueOrThrow({ where: { tenantId: a.tenantId } });
    expect(plan).toMatchObject({ plan: 'ESSENTIAL', monthlyPriceCents: 1990, setupFeeCents: 0 });
  });

  it('teste vencido bloqueia gravações (403 SUBSCRIPTION_REQUIRED) mas deixa ler e pagar', async () => {
    const a = await newAccount();
    await db.subscription.update({
      where: { tenantId: a.tenantId },
      data: { trialEndsAt: new Date(Date.now() - 60_000) },
    });
    const blocked = await as(a).post('/appointments', {});
    expect(blocked.status).toBe(403);
    expect(blocked.body.error.code).toBe('SUBSCRIPTION_REQUIRED');
    await as(a).post('/appointment-series', {}).expect(403);
    await as(a).get('/appointments').expect(200);
    await as(a).get('/overview').expect(200);
    const billing = await as(a).get('/billing').expect(200);
    expect(billing.body).toMatchObject({ status: 'TRIAL', daysLeft: 0, readOnly: true });
    await as(a).get('/auth/me').expect(200);
  });

  it('empresa sem assinatura (criada pelo console) não é afetada', async () => {
    const { tenant } = await createTenant('CLINIC');
    const user = await createUser({ tenantIds: [tenant.id], name: 'Ana' });
    const { cookie } = await login(app, user.email);
    const res = await http.post(api('/appointments')).set('Cookie', cookie).send({});
    expect(res.status).toBe(400);
    await http.get(api('/billing')).set('Cookie', cookie).expect(404);
  });
});

describe('checkout', () => {
  it('devolve a URL do gateway e grava os ids; COMPLETE grava plano de R$ 49,90', async () => {
    const { account, subscriptionId } = await withGatewaySubscription('COMPLETE');
    const sub = await db.subscription.findUniqueOrThrow({ where: { tenantId: account.tenantId } });
    expect(sub).toMatchObject({ gatewaySubscriptionId: subscriptionId, planKey: 'COMPLETE', status: 'TRIAL' });
    expect(sub.gatewayCustomerId).toMatch(/^cus_/);
    const plan = await db.tenantPlan.findUniqueOrThrow({ where: { tenantId: account.tenantId } });
    expect(plan).toMatchObject({ plan: 'PROFESSIONAL', monthlyPriceCents: 4990, includedMessages: 300 });
  });

  it('BASIC grava R$ 19,90; plano inválido é 400; conta ativa não abre outro checkout (409)', async () => {
    const { account, subscriptionId } = await withGatewaySubscription('BASIC');
    const plan = await db.tenantPlan.findUniqueOrThrow({ where: { tenantId: account.tenantId } });
    expect(plan.monthlyPriceCents).toBe(1990);
    await as(account).post('/billing/checkout', { planKey: 'GRATIS' }).expect(400);
    await webhook('PAYMENT_CONFIRMED', subscriptionId).expect(200);
    const again = await as(account).post('/billing/checkout', { planKey: 'COMPLETE' });
    expect(again.status).toBe(409);
    expect(again.body.error.code).toBe('CONFLICT');
  });

  it('o corpo do checkout devolve a URL', async () => {
    const account = await newAccount();
    vi.spyOn(gateway, 'createSubscription').mockResolvedValueOnce({
      customerId: 'cus_x',
      subscriptionId: `sub_url_${seq++}`,
      checkoutUrl: 'https://pagamento.teste/abc',
    });
    const res = await as(account).post('/billing/checkout', { planKey: 'BASIC' }).expect(201);
    expect(res.body).toEqual({ checkoutUrl: 'https://pagamento.teste/abc' });
  });
});

describe('webhook', () => {
  it('token ausente ou errado: 401 e nada muda', async () => {
    const { account, subscriptionId } = await withGatewaySubscription();
    await webhook('PAYMENT_CONFIRMED', subscriptionId, 'token-errado').expect(401);
    await webhook('PAYMENT_CONFIRMED', subscriptionId, null).expect(401);
    expect(await statusOf(account.tenantId)).toBe('TRIAL');
  });

  it('pagamento confirmado ativa a assinatura e libera gravações; repetir o evento não muda nada', async () => {
    const { account, subscriptionId } = await withGatewaySubscription();
    await db.subscription.update({
      where: { tenantId: account.tenantId },
      data: { trialEndsAt: new Date(Date.now() - 60_000) },
    });
    await as(account).post('/appointments', {}).expect(403);

    await webhook('PAYMENT_CONFIRMED', subscriptionId).expect(200);
    const first = await db.subscription.findUniqueOrThrow({ where: { tenantId: account.tenantId } });
    expect(first.status).toBe('ACTIVE');
    expect(first.currentPeriodEnd).not.toBeNull();
    expect((await as(account).post('/appointments', {})).status).toBe(400);

    await webhook('PAYMENT_RECEIVED', subscriptionId).expect(200);
    await webhook('PAYMENT_CONFIRMED', subscriptionId).expect(200);
    const again = await db.subscription.findUniqueOrThrow({ where: { tenantId: account.tenantId } });
    expect(again.status).toBe('ACTIVE');
    expect(again.currentPeriodEnd?.toISOString()).toBe(first.currentPeriodEnd?.toISOString());
  });

  it('dois eventos iguais ao mesmo tempo terminam em ACTIVE, sem erro', async () => {
    const { account, subscriptionId } = await withGatewaySubscription();
    const results = await Promise.all([
      webhook('PAYMENT_CONFIRMED', subscriptionId),
      webhook('PAYMENT_CONFIRMED', subscriptionId),
    ]);
    expect(results.map((r) => r.status)).toEqual([200, 200]);
    expect(await statusOf(account.tenantId)).toBe('ACTIVE');
  });

  it('pagamento atrasado leva a PAST_DUE (somente leitura); depois de cancelada, nenhum evento ressuscita', async () => {
    const { account, subscriptionId } = await withGatewaySubscription();
    await webhook('PAYMENT_CONFIRMED', subscriptionId).expect(200);
    await webhook('PAYMENT_OVERDUE', subscriptionId).expect(200);
    expect(await statusOf(account.tenantId)).toBe('PAST_DUE');
    expect((await as(account).post('/appointments', {})).status).toBe(403);
    expect((await as(account).get('/billing').expect(200)).body.readOnly).toBe(true);

    await webhook('PAYMENT_CONFIRMED', subscriptionId).expect(200);
    expect(await statusOf(account.tenantId)).toBe('ACTIVE');

    await webhook('SUBSCRIPTION_DELETED', subscriptionId).expect(200);
    expect(await statusOf(account.tenantId)).toBe('CANCELLED');
    await webhook('PAYMENT_OVERDUE', subscriptionId).expect(200);
    await webhook('PAYMENT_CONFIRMED', subscriptionId).expect(200);
    expect(await statusOf(account.tenantId)).toBe('CANCELLED');
    expect((await as(account).post('/appointments', {})).status).toBe(403);
  });

  it('assinatura desconhecida ou evento sem uso: 200 sem efeito', async () => {
    await webhook('PAYMENT_CONFIRMED', 'sub_que_nao_existe').expect(200);
    const { account, subscriptionId } = await withGatewaySubscription();
    await webhook('PAYMENT_CREATED', subscriptionId).expect(200);
    expect(await statusOf(account.tenantId)).toBe('TRIAL');
    await http.post(api('/billing/webhook')).set('asaas-access-token', WEBHOOK_TOKEN).send({}).expect(200);
  });
});
