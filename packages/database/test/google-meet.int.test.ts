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

const tenant = (slug: string) =>
  prisma.$transaction((tx) => provisionTenant(tx, { name: 'Helena', slug, businessType: 'PSYCHOLOGIST' }));

describe('Google Meet', () => {
  it('a conexão é única por empresa e some junto com a empresa', async () => {
    const t = await tenant('helena-gm');
    const data = { tenantId: t.id, googleEmail: 'h@gmail.com', refreshTokenSealed: 'v1.x.y.z' };
    await prisma.googleConnection.create({ data });
    await expect(prisma.googleConnection.create({ data })).rejects.toThrow();
    expect((await prisma.googleConnection.findUniqueOrThrow({ where: { tenantId: t.id } })).status).toBe('CONNECTED');
    await prisma.$executeRawUnsafe(`DELETE FROM tenants WHERE id = '${t.id}'`);
    expect(await prisma.googleConnection.count()).toBe(0);
  });

  it('a sessão guarda o id do evento do Google, que pode ser nulo', async () => {
    const t = await tenant('helena-gm2');
    const contact = await prisma.contact.create({ data: { tenantId: t.id, phone: '+5511999990001', name: 'P' } });
    const service = await prisma.service.findFirstOrThrow({ where: { tenantId: t.id } });
    const base = {
      tenantId: t.id,
      contactId: contact.id,
      serviceId: service.id,
      source: 'ADMIN' as const,
      endsAt: new Date('2031-03-04T13:50:00Z'),
    };
    const a = await prisma.appointment.create({ data: { ...base, scheduledAt: new Date('2031-03-04T13:00:00Z') } });
    expect(a.googleEventId).toBeNull();
    const b = await prisma.appointment.create({
      data: { ...base, scheduledAt: new Date('2031-03-05T13:00:00Z'), endsAt: new Date('2031-03-05T13:50:00Z'), googleEventId: 'evt1' },
    });
    expect(b.googleEventId).toBe('evt1');
  });
});
