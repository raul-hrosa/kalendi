import { afterAll, beforeEach, describe, expect, it } from 'vitest';
import { createPrismaClient } from '../src/client.js';
import { provisionTenant } from '../src/provision.js';

const prisma = createPrismaClient(process.env['TEST_DATABASE_URL']);

beforeEach(async () => {
  await prisma.$executeRawUnsafe('TRUNCATE tenants, users CASCADE');
});

afterAll(async () => {
  await prisma.$disconnect();
});

describe('provisionTenant PSYCHOLOGIST', () => {
  it('cria a conta do psicólogo com sessão de 50 min, passo de 60 min e sem perguntas frequentes', async () => {
    const tenant = await prisma.$transaction((tx) =>
      provisionTenant(tx, { name: 'Helena Souza', slug: 'helena', businessType: 'PSYCHOLOGIST' }),
    );
    const settings = await prisma.tenantSettings.findUniqueOrThrow({
      where: { tenantId: tenant.id },
    });
    expect(settings.slotIntervalMinutes).toBe(60);

    const services = await prisma.service.findMany({ where: { tenantId: tenant.id } });
    expect(services).toHaveLength(1);
    expect(services[0]).toMatchObject({ name: 'Sessão', durationMinutes: 50 });
    expect(Number(services[0]!.price)).toBe(180);

    const modules = await prisma.tenantModule.findMany({ where: { tenantId: tenant.id } });
    expect(modules.map((m) => m.moduleKey)).toEqual(['scheduling']);
    expect(await prisma.faqEntry.count({ where: { tenantId: tenant.id } })).toBe(0);
  });

  it('nasce no plano básico de R$ 19,90, sem taxa de adesão nem franquia de WhatsApp', async () => {
    const tenant = await prisma.$transaction((tx) =>
      provisionTenant(tx, { name: 'Helena Souza', slug: 'helena-plano', businessType: 'PSYCHOLOGIST' }),
    );
    const plan = await prisma.tenantPlan.findUniqueOrThrow({ where: { tenantId: tenant.id } });
    expect(plan).toMatchObject({
      plan: 'ESSENTIAL',
      monthlyPriceCents: 1990,
      setupFeeCents: 0,
      includedMessages: 0,
    });
    const clinic = await prisma.$transaction((tx) =>
      provisionTenant(tx, { name: 'Clínica', slug: 'clinica-plano', businessType: 'CLINIC' }),
    );
    expect(
      (await prisma.tenantPlan.findUniqueOrThrow({ where: { tenantId: clinic.id } })).monthlyPriceCents,
    ).toBe(24900);
  });

  it('mantém o passo padrão de 30 minutos nos outros ramos', async () => {
    const tenant = await prisma.$transaction((tx) =>
      provisionTenant(tx, { name: 'Clínica', slug: 'clinica-x', businessType: 'CLINIC' }),
    );
    const settings = await prisma.tenantSettings.findUniqueOrThrow({
      where: { tenantId: tenant.id },
    });
    expect(settings.slotIntervalMinutes).toBe(30);
  });
});
