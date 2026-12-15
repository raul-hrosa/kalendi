/**
 * Garantias de isolamento e integridade no banco (docs/spec.md 3.0, 3.8, 3.10, 3.12, 3.14).
 * Roda contra TEST_DATABASE_URL.
 */
import path from 'node:path';
import { config } from 'dotenv';
import { afterAll, beforeEach, describe, expect, it } from 'vitest';
import {
  MissingTenantError,
  TenantMismatchError,
  createPrismaClient,
  withTenantScope,
} from '../src/index.js';

config({ path: path.resolve(import.meta.dirname, '../../../.env'), quiet: true });

const base = createPrismaClient(process.env['TEST_DATABASE_URL']);
let currentTenant: string | undefined;
const scoped = withTenantScope(base, () => currentTenant);

interface Fixture {
  tenantId: string;
  channelId: string;
  contactId: string;
  serviceId: string;
  conversationId: string;
}

async function createTenant(slug: string): Promise<Fixture> {
  const tenant = await base.tenant.create({ data: { name: slug, slug } });
  const tenantId = tenant.id;
  const channel = await base.channelAccount.create({
    data: { tenantId, channelType: 'SIMULATOR', externalId: slug },
  });
  const contact = await base.contact.create({ data: { tenantId, phone: '+5511999990001' } });
  const service = await base.service.create({
    data: { tenantId, name: 'Consulta', durationMinutes: 30 },
  });
  const conversation = await base.conversation.create({
    data: { tenantId, contactId: contact.id, channelAccountId: channel.id },
  });
  return {
    tenantId,
    channelId: channel.id,
    contactId: contact.id,
    serviceId: service.id,
    conversationId: conversation.id,
  };
}

const at = (iso: string) => new Date(iso);

let a: Fixture;
let b: Fixture;

beforeEach(async () => {
  currentTenant = undefined;
  // TRUNCATE não dispara o trigger de linha que protege audit_logs.
  await base.$executeRawUnsafe('TRUNCATE TABLE tenants, users RESTART IDENTITY CASCADE');
  a = await createTenant('empresa-a');
  b = await createTenant('empresa-b');
});

afterAll(async () => {
  await base.$disconnect();
});

describe('client com escopo de tenant', () => {
  it('falha sem tenant no contexto', async () => {
    await expect(scoped.contact.findMany()).rejects.toBeInstanceOf(MissingTenantError);
  });

  it('lista só os registros da própria empresa', async () => {
    currentTenant = a.tenantId;
    const contacts = await scoped.contact.findMany();
    expect(contacts).toHaveLength(1);
    expect(contacts[0]?.tenantId).toBe(a.tenantId);
  });

  it('não encontra registro de outra empresa pelo id', async () => {
    currentTenant = a.tenantId;
    expect(await scoped.contact.findUnique({ where: { id: b.contactId } })).toBeNull();
    expect(await scoped.contact.count({ where: { id: b.contactId } })).toBe(0);
  });

  it('não altera nem apaga registro de outra empresa', async () => {
    currentTenant = a.tenantId;
    await expect(
      scoped.contact.update({ where: { id: b.contactId }, data: { name: 'Invasor' } }),
    ).rejects.toThrow();
    const result = await scoped.contact.deleteMany({ where: { id: b.contactId } });
    expect(result.count).toBe(0);
    const intact = await base.contact.findUniqueOrThrow({ where: { id: b.contactId } });
    expect(intact.name).toBeNull();
  });

  it('preenche o tenant na criação', async () => {
    currentTenant = a.tenantId;
    const created = await scoped.contact.create({
      data: { phone: '+5511999990002' } as never,
    });
    expect(created.tenantId).toBe(a.tenantId);
  });

  it('recusa tenantId diferente do contexto', async () => {
    currentTenant = a.tenantId;
    await expect(
      scoped.contact.create({ data: { tenantId: b.tenantId, phone: '+5511999990003' } }),
    ).rejects.toBeInstanceOf(TenantMismatchError);
    await expect(
      scoped.contact.findMany({ where: { tenantId: b.tenantId } }),
    ).rejects.toBeInstanceOf(TenantMismatchError);
  });

  it('não interfere nos modelos globais', async () => {
    const tenants = await scoped.tenant.findMany();
    expect(tenants).toHaveLength(2);
  });
});

describe('integridade entre empresas no banco', () => {
  it('chave composta impede agendamento com serviço de outra empresa', async () => {
    await expect(
      base.appointment.create({
        data: {
          tenantId: a.tenantId,
          contactId: a.contactId,
          serviceId: b.serviceId,
          source: 'ADMIN',
          scheduledAt: at('2026-12-11T13:00:00Z'),
          endsAt: at('2026-12-11T13:30:00Z'),
        },
      }),
    ).rejects.toThrow();
  });

  it('trigger impede agendamento ligado a conversa de outra empresa', async () => {
    const withConversation = (conversationId: string, start: string, end: string) =>
      base.appointment.create({
        data: {
          tenantId: a.tenantId,
          contactId: a.contactId,
          serviceId: a.serviceId,
          conversationId,
          source: 'BOT',
          scheduledAt: at(start),
          endsAt: at(end),
        },
      });
    // A conversa de B existe, então a FK simples passaria: quem bloqueia é o trigger.
    // Ele usa o código 23503, que o Prisma apresenta como violação de chave estrangeira.
    await expect(
      withConversation(b.conversationId, '2026-12-11T13:00:00Z', '2026-12-11T13:30:00Z'),
    ).rejects.toThrow(/Foreign key/);
    await expect(
      withConversation(a.conversationId, '2026-12-11T13:00:00Z', '2026-12-11T13:30:00Z'),
    ).resolves.toBeDefined();
  });
});

describe('agenda sem sobreposição', () => {
  const appointment = (f: Fixture, start: string, end: string) =>
    base.appointment.create({
      data: {
        tenantId: f.tenantId,
        contactId: f.contactId,
        serviceId: f.serviceId,
        source: 'ADMIN',
        scheduledAt: at(start),
        endsAt: at(end),
      },
    });

  it('recusa horário que se sobrepõe a outro na mesma empresa', async () => {
    await appointment(a, '2026-12-11T13:30:00Z', '2026-12-11T14:10:00Z');
    await expect(appointment(a, '2026-12-11T14:00:00Z', '2026-12-11T14:30:00Z')).rejects.toThrow();
  });

  it('aceita horários encostados e o mesmo horário em outra empresa', async () => {
    await appointment(a, '2026-12-11T13:00:00Z', '2026-12-11T13:30:00Z');
    await expect(
      appointment(a, '2026-12-11T13:30:00Z', '2026-12-11T14:00:00Z'),
    ).resolves.toBeDefined();
    await expect(
      appointment(b, '2026-12-11T13:00:00Z', '2026-12-11T13:30:00Z'),
    ).resolves.toBeDefined();
  });

  it('horário cancelado volta a ficar livre', async () => {
    const first = await appointment(a, '2026-12-11T15:00:00Z', '2026-12-11T15:30:00Z');
    await base.appointment.update({ where: { id: first.id }, data: { status: 'CANCELLED' } });
    await expect(
      appointment(a, '2026-12-11T15:00:00Z', '2026-12-11T15:30:00Z'),
    ).resolves.toBeDefined();
  });

  it('recusa término antes do início', async () => {
    await expect(appointment(a, '2026-12-11T15:00:00Z', '2026-12-11T14:00:00Z')).rejects.toThrow();
  });
});

describe('unicidades parciais', () => {
  it('só uma conversa aberta por contato e canal', async () => {
    await expect(
      base.conversation.create({
        data: { tenantId: a.tenantId, contactId: a.contactId, channelAccountId: a.channelId },
      }),
    ).rejects.toThrow();

    await base.conversation.update({
      where: { id: a.conversationId },
      data: { status: 'CLOSED', closedAt: new Date() },
    });
    await expect(
      base.conversation.create({
        data: { tenantId: a.tenantId, contactId: a.contactId, channelAccountId: a.channelId },
      }),
    ).resolves.toBeDefined();
  });

  it('só uma execução ativa por conversa', async () => {
    const flow = await base.automationFlow.create({
      data: { tenantId: a.tenantId, key: 'core_v1', name: 'Atendimento' },
    });
    const execution = (status: 'ACTIVE' | 'COMPLETED') =>
      base.automationExecution.create({
        data: {
          tenantId: a.tenantId,
          flowId: flow.id,
          conversationId: a.conversationId,
          currentStep: 'MAIN_MENU',
          status,
          expiresAt: new Date(Date.now() + 30 * 60_000),
        },
      });
    await execution('ACTIVE');
    await expect(execution('ACTIVE')).rejects.toThrow();
    await expect(execution('COMPLETED')).resolves.toBeDefined();
  });
});

describe('auditoria', () => {
  it('aceita inserção e recusa alteração e exclusão', async () => {
    const user = await base.user.create({ data: { name: 'Operador', email: 'op@test.local' } });
    const log = await base.auditLog.create({
      data: { actorUserId: user.id, tenantId: a.tenantId, action: 'tenant.created' },
    });
    await expect(
      base.auditLog.update({ where: { id: log.id }, data: { action: 'outra' } }),
    ).rejects.toThrow(/somente inserção/);
    await expect(base.auditLog.delete({ where: { id: log.id } })).rejects.toThrow(
      /somente inserção/,
    );
  });
  it('remover a empresa mantém o registro, só com tenant_id nulo', async () => {
    const user = await base.user.create({ data: { name: 'Operador', email: 'op2@test.local' } });
    const log = await base.auditLog.create({
      data: { actorUserId: user.id, tenantId: a.tenantId, action: 'tenant.created' },
    });
    await expect(
      base.auditLog.update({ where: { id: log.id }, data: { tenantId: null, action: 'x' } }),
    ).rejects.toThrow(/somente inserção/);
    await base.tenant.delete({ where: { id: a.tenantId } });
    const after = await base.auditLog.findUniqueOrThrow({ where: { id: log.id } });
    expect(after).toMatchObject({ tenantId: null, action: 'tenant.created' });
  });
});

describe('séries semanais', () => {
  const series = (f: Fixture, over: Record<string, unknown> = {}) =>
    base.appointmentSeries.create({
      data: {
        tenantId: f.tenantId,
        contactId: f.contactId,
        serviceId: f.serviceId,
        weekday: 2,
        startTime: '10:00',
        startsOn: new Date('2026-12-15'),
        sessionCount: 8,
        ...over,
      },
    });

  it('aceita série da própria empresa e grava a sessão com os padrões novos', async () => {
    const s = await series(a);
    const appt = await base.appointment.create({
      data: {
        tenantId: a.tenantId,
        contactId: a.contactId,
        serviceId: a.serviceId,
        seriesId: s.id,
        source: 'ADMIN',
        scheduledAt: at('2026-12-15T13:00:00Z'),
        endsAt: at('2026-12-15T13:50:00Z'),
      },
    });
    expect(appt).toMatchObject({ modality: 'IN_PERSON', paid: false, meetUrl: null });
  });

  it('chave composta impede série com paciente de outra empresa', async () => {
    await expect(series(a, { contactId: b.contactId })).rejects.toThrow();
  });

  it('chave composta impede sessão ligada à série de outra empresa', async () => {
    const other = await series(b);
    await expect(
      base.appointment.create({
        data: {
          tenantId: a.tenantId,
          contactId: a.contactId,
          serviceId: a.serviceId,
          seriesId: other.id,
          source: 'ADMIN',
          scheduledAt: at('2026-12-15T13:00:00Z'),
          endsAt: at('2026-12-15T13:50:00Z'),
        },
      }),
    ).rejects.toThrow();
  });

  it('o client com escopo exige tenant para consultar séries', async () => {
    await expect(scoped.appointmentSeries.findMany()).rejects.toBeInstanceOf(MissingTenantError);
  });
});
