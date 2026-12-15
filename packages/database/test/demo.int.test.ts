import { afterAll, beforeEach, describe, expect, it } from 'vitest';
import { createPrismaClient } from '../src/client.js';
import { resetDemoData } from '../src/demo.js';
import { ensureAutoFaq, provisionTenant } from '../src/provision.js';

const prisma = createPrismaClient(process.env['TEST_DATABASE_URL']);

beforeEach(async () => {
  await prisma.$executeRawUnsafe('TRUNCATE tenants, users CASCADE');
});

afterAll(async () => {
  await prisma.$disconnect();
});

async function clinic() {
  return prisma.$transaction((tx) =>
    provisionTenant(tx, { name: 'Clínica Demo', slug: 'demo', businessType: 'CLINIC' }),
  );
}

describe('resetDemoData', () => {
  it('gera histórico coerente e relativo à data atual', async () => {
    const tenant = await clinic();
    const now = new Date();
    const r = await prisma.$transaction((tx) => resetDemoData(tx, tenant.id, { now }), {
      timeout: 60_000,
    });
    expect(r.conversations).toBe(25);
    expect(r.contacts).toBe(15);

    const future = await prisma.appointment.count({
      where: { tenantId: tenant.id, scheduledAt: { gt: now }, status: 'CONFIRMED' },
    });
    const past = await prisma.appointment.count({
      where: { tenantId: tenant.id, endsAt: { lt: now }, status: { in: ['COMPLETED', 'NO_SHOW'] } },
    });
    expect(future).toBeGreaterThan(3);
    expect(past).toBeGreaterThan(3);
    // Nada "confirmado" no passado.
    expect(
      await prisma.appointment.count({
        where: { tenantId: tenant.id, endsAt: { lt: now }, status: 'CONFIRMED' },
      }),
    ).toBe(0);
    expect(
      await prisma.conversation.count({
        where: { tenantId: tenant.id, status: 'OPEN', mode: 'HUMAN' },
      }),
    ).toBeGreaterThan(0);
    // Todo agendamento pelo bot tem resultado registrado.
    const bot = await prisma.appointment.count({ where: { tenantId: tenant.id, source: 'BOT' } });
    const outcomes = await prisma.conversationOutcome.count({
      where: { tenantId: tenant.id, type: 'appointment.created' },
    });
    expect(outcomes).toBe(bot);
  });

  it('é repetível: o segundo reset substitui o primeiro', async () => {
    const tenant = await clinic();
    await prisma.$transaction((tx) => resetDemoData(tx, tenant.id), { timeout: 60_000 });
    await prisma.$transaction((tx) => resetDemoData(tx, tenant.id), { timeout: 60_000 });
    expect(await prisma.conversation.count({ where: { tenantId: tenant.id } })).toBe(25);
  });
});

describe('resetDemoData (psicólogo)', () => {
  const psychologist = () =>
    prisma.$transaction((tx) =>
      provisionTenant(tx, { name: 'Helena Souza', slug: 'helena-test', businessType: 'PSYCHOLOGIST' }),
    );

  it('cria pacientes, séries e cinco semanas de histórico com pagamentos pendentes', async () => {
    const tenant = await psychologist();
    const now = new Date();
    const r = await prisma.$transaction((tx) => resetDemoData(tx, tenant.id, { now }), {
      timeout: 60_000,
    });
    expect(r.contacts).toBe(8);
    expect(await prisma.contact.count({ where: { tenantId: tenant.id } })).toBe(8);
    expect(await prisma.appointmentSeries.count({ where: { tenantId: tenant.id } })).toBeGreaterThanOrEqual(5);

    const completed = await prisma.appointment.count({
      where: { tenantId: tenant.id, status: 'COMPLETED', endsAt: { lt: now } },
    });
    const unpaid = await prisma.appointment.count({
      where: { tenantId: tenant.id, status: 'COMPLETED', paid: false },
    });
    const noShows = await prisma.appointment.count({ where: { tenantId: tenant.id, status: 'NO_SHOW' } });
    const upcoming = await prisma.appointment.count({
      where: { tenantId: tenant.id, status: 'CONFIRMED', scheduledAt: { gt: now } },
    });
    expect(completed).toBeGreaterThan(10);
    expect(unpaid).toBe(2);
    expect(noShows).toBe(1);
    expect(upcoming).toBeGreaterThan(5);
    // Nada confirmado no passado.
    expect(
      await prisma.appointment.count({
        where: { tenantId: tenant.id, status: 'CONFIRMED', endsAt: { lt: now } },
      }),
    ).toBe(0);
    // Link público ligado e dois pedidos pendentes, de pacientes novos com e-mail, no futuro.
    const settings = await prisma.tenantSettings.findUniqueOrThrow({ where: { tenantId: tenant.id } });
    expect(settings.publicBookingEnabled).toBe(true);
    const pending = await prisma.appointment.findMany({
      where: { tenantId: tenant.id, status: 'PENDING', source: 'PUBLIC_LINK' },
      include: { contact: true },
    });
    expect(pending).toHaveLength(2);
    for (const p of pending) {
      expect(p.scheduledAt.getTime()).toBeGreaterThan(now.getTime());
      expect(p.contact.email).toMatch(/@/);
    }
    // Sem conversas nem perguntas frequentes: o produto não usa o bot.
    expect(await prisma.conversation.count({ where: { tenantId: tenant.id } })).toBe(0);
  });

  it('é repetível: o segundo reset dá o mesmo resultado', async () => {
    const tenant = await psychologist();
    const run = () =>
      prisma.$transaction((tx) => resetDemoData(tx, tenant.id), { timeout: 60_000 });
    const first = await run();
    const second = await run();
    expect(second).toEqual(first);
    expect(await prisma.contact.count({ where: { tenantId: tenant.id } })).toBe(8);
    expect(await prisma.appointmentSeries.count({ where: { tenantId: tenant.id } })).toBe(5);
    expect(await prisma.appointment.count({ where: { tenantId: tenant.id, status: 'PENDING' } })).toBe(2);
  });

  it('ensureAutoFaq não cria perguntas para quem não tem o módulo de perguntas', async () => {
    const tenant = await psychologist();
    expect(await prisma.$transaction((tx) => ensureAutoFaq(tx, tenant.id))).toBe(0);
    expect(await prisma.faqEntry.count({ where: { tenantId: tenant.id } })).toBe(0);
  });
});
