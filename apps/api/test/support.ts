import 'reflect-metadata';
import { randomUUID } from 'node:crypto';
import type { INestApplication, Type } from '@nestjs/common';
import { hash } from '@node-rs/argon2';
import { Test, type TestingModuleBuilder } from '@nestjs/testing';
import { SESSION_COOKIE } from '@rhrosa/contracts';
import {
  createPrismaClient,
  provisionTenant,
  type BasePrismaClient,
  type BusinessType,
  type MembershipRole,
} from '@rhrosa/database';
import request from 'supertest';
import { AppModule } from '../src/app.module.js';
import { configureApp } from '../src/bootstrap.js';
import { LoginRateLimiter } from '../src/auth/login-rate-limiter.js';
import { OutboundMessageService } from '../src/messaging/outbound.service.js';

export const db: BasePrismaClient = createPrismaClient(process.env['DATABASE_URL']);

/** `controllers`: controllers extras só do teste (ex.: sondas de guard). */
export async function createApp(
  controllers: Type[] = [],
  configure: (builder: TestingModuleBuilder) => TestingModuleBuilder = (b) => b,
): Promise<INestApplication> {
  const moduleRef = await configure(
    Test.createTestingModule({
      imports: [AppModule],
      controllers,
    }),
  ).compile();
  const app = moduleRef.createNestApplication({ bufferLogs: true, rawBody: true });
  configureApp(app);
  await app.init();
  app.get(OutboundMessageService).retryDelaysMs = [0, 0, 0];
  // Os testes entram dezenas de vezes pelo mesmo IP: o limite real só vale no teste dele.
  const loginLimiter = app.get(LoginRateLimiter);
  loginLimiter.perIp = { limit: 1_000_000, windowMs: 60_000 };
  loginLimiter.perEmailIp = { limit: 1_000_000, windowMs: 60_000 };
  return app;
}

const created: string[] = [];

/** Empresa de teste isolada, com slug único. Removida em `dropTenants`. */
export async function createTenant(businessType: BusinessType = 'CLINIC', slugPrefix = 't') {
  const slug = `${slugPrefix}-${randomUUID().slice(0, 8)}`;
  const tenant = await db.$transaction((tx) =>
    provisionTenant(tx, { name: 'Clínica Teste', slug, businessType }),
  );
  created.push(tenant.id);
  const channel = await db.channelAccount.findFirstOrThrow({
    where: { tenantId: tenant.id, channelType: 'SIMULATOR' },
  });
  return { tenant, channel };
}

const createdUsers: string[] = [];
export const TEST_PASSWORD = 'senha-de-teste-123';

/** Usuário de teste com vínculo nas empresas informadas. Removido em `dropTenants`. */
export async function createUser(
  opts: {
    tenantIds?: string[];
    platformRole?: 'ADMIN';
    role?: MembershipRole;
    name?: string;
  } = {},
) {
  const email = `u-${randomUUID().slice(0, 8)}@teste.local`;
  const user = await db.user.create({
    data: {
      name: opts.name ?? 'Ana Teste',
      email,
      passwordHash: await hash(TEST_PASSWORD),
      platformRole: opts.platformRole ?? null,
      memberships: {
        create: (opts.tenantIds ?? []).map((tenantId) => ({
          tenantId,
          role: opts.role ?? 'ADMIN',
        })),
      },
    },
  });
  createdUsers.push(user.id);
  return user;
}

/**
 * Remove as empresas e os usuários de teste. A auditoria é somente inserção (trigger),
 * então as linhas de teste saem com os triggers desligados só nesta transação.
 */
/** Empresa criada pela API no teste (ex.: console): removida em `dropTenants`. */
export function trackTenant(id: string) {
  created.push(id);
}

const createdEmails: string[] = [];
/** Usuário criado pela API (ex.: aceite de convite), pelo e-mail: removido em `dropTenants`. */
export function trackEmail(email: string) {
  createdEmails.push(email.toLowerCase());
}

export async function dropTenants() {
  const emails = createdEmails.splice(0, createdEmails.length);
  if (emails.length > 0) {
    const rows = await db.user.findMany({ where: { email: { in: emails } }, select: { id: true } });
    createdUsers.push(...rows.map((r) => r.id));
  }
  const tenants = created.splice(0, created.length);
  const users = createdUsers.splice(0, createdUsers.length);
  if (tenants.length === 0 && users.length === 0) return;
  await db.$transaction([
    db.$executeRawUnsafe(`SET LOCAL session_replication_role = replica`),
    db.$executeRawUnsafe(
      `DELETE FROM audit_logs WHERE tenant_id = ANY($1::uuid[]) OR actor_user_id = ANY($2::uuid[])`,
      tenants,
      users,
    ),
    db.$executeRawUnsafe(`SET LOCAL session_replication_role = origin`),
    db.$executeRawUnsafe(`DELETE FROM tenants WHERE id = ANY($1::uuid[])`, tenants),
    db.$executeRawUnsafe(`DELETE FROM invites WHERE created_by = ANY($1::uuid[])`, users),
    db.$executeRawUnsafe(`DELETE FROM users WHERE id = ANY($1::uuid[])`, users),
  ]);
}

/** Faz login e devolve o cookie de sessão e o token (para Bearer). */
export async function login(app: INestApplication, email: string, password = TEST_PASSWORD) {
  const res = await request(app.getHttpServer())
    .post('/api/v1/auth/login')
    .send({ email, password })
    .expect(200);
  return sessionFrom(res);
}

export function sessionFrom(res: request.Response) {
  const raw = ([] as string[]).concat(res.headers['set-cookie'] ?? []);
  const cookie = raw.find((c) => c.startsWith(`${SESSION_COOKIE}=`));
  if (!cookie) throw new Error('Resposta sem cookie de sessão');
  const pair = cookie.split(';')[0]!;
  return {
    cookie: pair,
    token: pair.slice(SESSION_COOKIE.length + 1),
    setCookie: cookie,
    body: res.body,
  };
}

/** Mensagens da conversa em ordem, como o polling veria. */
export async function transcript(conversationId: string) {
  const rows = await db.message.findMany({ where: { conversationId }, orderBy: { seq: 'asc' } });
  return rows.map((m) => ({
    from: m.senderType,
    text: (m.payload as { text?: string } | null)?.text ?? m.content,
    payload: m.payload as {
      buttons?: { id: string; title: string }[];
      items?: { id: string; title: string }[];
    } | null,
    status: m.deliveryStatus,
  }));
}

export async function lastBot(conversationId: string) {
  const all = await transcript(conversationId);
  return all.filter((m) => m.from === 'BOT').at(-1)!;
}

/** Opção da última mensagem do bot pelo título (ou a primeira, se `title` for omitido). */
export async function optionFrom(conversationId: string, title?: string) {
  const last = await lastBot(conversationId);
  const options = last.payload?.buttons ?? last.payload?.items ?? [];
  const found = title ? options.find((o) => o.title === title) : options[0];
  if (!found) throw new Error(`Sem opção "${title}" em: ${options.map((o) => o.title).join(', ')}`);
  return { kind: 'option' as const, optionId: found.id, title: found.title };
}
