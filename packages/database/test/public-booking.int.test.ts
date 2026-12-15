import { afterAll, beforeEach, describe, expect, it } from 'vitest';
import { createPrismaClient } from '../src/client.js';
import { INACTIVE_APPOINTMENT_STATUSES } from '../src/index.js';
import { provisionTenant } from '../src/provision.js';

const prisma = createPrismaClient(process.env['TEST_DATABASE_URL']);

beforeEach(async () => {
  await prisma.$executeRawUnsafe('TRUNCATE tenants, users CASCADE');
});

afterAll(async () => {
  await prisma.$disconnect();
});

async function setup() {
  const tenant = await prisma.$transaction((tx) =>
    provisionTenant(tx, { name: 'Helena', slug: 'helena-pb', businessType: 'PSYCHOLOGIST' }),
  );
  const contact = await prisma.contact.create({
    data: { tenantId: tenant.id, phone: '+5511999990001', name: 'Paciente' },
  });
  const service = await prisma.service.findFirstOrThrow({ where: { tenantId: tenant.id } });
  const start = new Date('2030-03-04T13:00:00Z');
  const end = new Date('2030-03-04T13:50:00Z');
  const book = (status: 'PENDING' | 'CONFIRMED' | 'DECLINED' | 'EXPIRED' | 'CANCELLED') =>
    prisma.appointment.create({
      data: {
        tenantId: tenant.id,
        contactId: contact.id,
        serviceId: service.id,
        source: 'PUBLIC_LINK',
        scheduledAt: start,
        endsAt: end,
        status,
      },
    });
  return { tenant, book };
}

describe('pedidos pendentes e a regra de horário único', () => {
  it('um pedido PENDING bloqueia o horário', async () => {
    const { book } = await setup();
    await book('PENDING');
    await expect(book('CONFIRMED')).rejects.toThrow(/appointments_no_overlap|exclusion/i);
  });

  it.each(['DECLINED', 'EXPIRED', 'CANCELLED'] as const)(
    'um pedido %s libera o horário',
    async (status) => {
      const { book } = await setup();
      await book(status);
      await expect(book('CONFIRMED')).resolves.toMatchObject({ status: 'CONFIRMED' });
    },
  );

  it('lista exatamente os status que não ocupam a agenda', () => {
    expect([...INACTIVE_APPOINTMENT_STATUSES].sort()).toEqual(['CANCELLED', 'DECLINED', 'EXPIRED']);
  });
});

describe('acesso do paciente', () => {
  it('o hash do token é único e o link nasce desligado por padrão', async () => {
    const { tenant } = await setup();
    const settings = await prisma.tenantSettings.findUniqueOrThrow({
      where: { tenantId: tenant.id },
    });
    expect(settings.publicBookingEnabled).toBe(false);

    const data = {
      tenantId: tenant.id,
      email: 'a@x.com',
      tokenHash: 'hash-1',
      expiresAt: new Date(Date.now() + 60_000),
    };
    await prisma.patientAccessToken.create({ data });
    await expect(prisma.patientAccessToken.create({ data })).rejects.toThrow(/unique/i);
  });
});
