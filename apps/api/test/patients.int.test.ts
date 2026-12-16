import type { INestApplication } from '@nestjs/common';
import { addDays, localDate, zonedTimeToUtc } from '@rhrosa/engine';
import request from 'supertest';
import { afterAll, beforeAll, describe, expect, it } from 'vitest';
import { createApp, createTenant, createUser, db, dropTenants, login } from './support.js';

const TZ = 'America/Sao_Paulo';
let app: INestApplication;
let http: ReturnType<typeof request>;
let seq = 0;

interface Ctx {
  cookie: string;
  tenantId: string;
  serviceId: string;
}

async function psychologist(): Promise<Ctx> {
  const { tenant } = await createTenant('PSYCHOLOGIST', 'pac');
  const user = await createUser({ tenantIds: [tenant.id], name: 'Helena' });
  const { cookie } = await login(app, user.email);
  const service = await db.service.findFirstOrThrow({ where: { tenantId: tenant.id } });
  return { cookie, tenantId: tenant.id, serviceId: service.id };
}

const phone = () => `+55119${String(++seq).padStart(8, '0')}`;
const at = (offsetDays: number, time: string) =>
  zonedTimeToUtc(addDays(localDate(new Date(), TZ), offsetDays), time, TZ);

async function session(
  c: Ctx,
  contactId: string,
  start: Date,
  status: 'CONFIRMED' | 'COMPLETED' | 'CANCELLED' = 'CONFIRMED',
  extra: { seriesId?: string; paid?: boolean } = {},
) {
  return db.appointment.create({
    data: {
      tenantId: c.tenantId,
      contactId,
      serviceId: c.serviceId,
      source: 'ADMIN',
      status,
      scheduledAt: start,
      endsAt: new Date(start.getTime() + 50 * 60_000),
      ...extra,
    },
  });
}

const list = async (c: Ctx) =>
  (await http.get('/api/v1/contacts?limit=100').set('Cookie', c.cookie).expect(200)).body.items as {
    id: string;
    nextSessionAt: string | null;
    completedCount: number;
    receivable: { cents: number; count: number };
    seriesLabel: string | null;
  }[];

beforeAll(async () => {
  app = await createApp();
  http = request(app.getHttpServer());
});

afterAll(async () => {
  await dropTenants();
  await app?.close();
});

describe('lista de pacientes', () => {
  it('traz a próxima sessão, realizadas, valor a receber e a série ativa', async () => {
    const c = await psychologist();
    const marina = await db.contact.create({ data: { tenantId: c.tenantId, phone: phone(), name: 'Marina' } });
    const series = await db.appointmentSeries.create({
      data: {
        tenantId: c.tenantId,
        contactId: marina.id,
        serviceId: c.serviceId,
        weekday: 1,
        startTime: '09:00',
        startsOn: new Date('2031-02-03'),
        sessionCount: 4,
        modality: 'IN_PERSON',
      },
    });
    await session(c, marina.id, at(-7, '09:00'), 'COMPLETED', { seriesId: series.id });
    const later = await session(c, marina.id, at(14, '09:00'), 'CONFIRMED', { seriesId: series.id });
    await session(c, marina.id, at(7, '09:00'), 'CONFIRMED', { seriesId: series.id });
    await session(c, marina.id, at(3, '09:00'), 'CANCELLED');

    const [item] = (await list(c)).filter((i) => i.id === marina.id);
    expect(item!.nextSessionAt).toBe(at(7, '09:00').toISOString());
    expect(later.id).toBeTruthy();
    expect(item).toMatchObject({
      completedCount: 1,
      receivable: { cents: 18000, count: 1 },
      seriesLabel: 'Segundas, 09:00 · presencial',
    });
  });

  it('paciente sem sessões vem com nulos e zeros; série encerrada não aparece', async () => {
    const c = await psychologist();
    const novo = await db.contact.create({ data: { tenantId: c.tenantId, phone: phone(), name: 'Novo' } });
    const ended = await db.contact.create({ data: { tenantId: c.tenantId, phone: phone(), name: 'Encerrada' } });
    await db.appointmentSeries.create({
      data: {
        tenantId: c.tenantId,
        contactId: ended.id,
        serviceId: c.serviceId,
        weekday: 3,
        startTime: '14:00',
        startsOn: new Date('2031-02-05'),
        sessionCount: 2,
        endedAt: new Date(),
      },
    });
    const items = await list(c);
    expect(items.find((i) => i.id === novo.id)).toMatchObject({
      nextSessionAt: null,
      completedCount: 0,
      receivable: { cents: 0, count: 0 },
      seriesLabel: null,
    });
    expect(items.find((i) => i.id === ended.id)!.seriesLabel).toBeNull();
  });

  it('série online mostra o dia e a modalidade; sessões pagas não entram no a receber', async () => {
    const c = await psychologist();
    const p = await db.contact.create({ data: { tenantId: c.tenantId, phone: phone(), name: 'Online' } });
    await db.appointmentSeries.create({
      data: {
        tenantId: c.tenantId,
        contactId: p.id,
        serviceId: c.serviceId,
        weekday: 5,
        startTime: '16:00',
        startsOn: new Date('2031-02-07'),
        sessionCount: 2,
        modality: 'ONLINE',
      },
    });
    await session(c, p.id, at(-2, '16:00'), 'COMPLETED', { paid: true });
    const item = (await list(c)).find((i) => i.id === p.id)!;
    expect(item.seriesLabel).toBe('Sextas, 16:00 · online');
    expect(item.receivable).toEqual({ cents: 0, count: 0 });
    expect(item.completedCount).toBe(1);
  });

  it('nunca mistura sessões de outra empresa', async () => {
    const a = await psychologist();
    const b = await psychologist();
    const pa = await db.contact.create({ data: { tenantId: a.tenantId, phone: phone(), name: 'A' } });
    const pb = await db.contact.create({ data: { tenantId: b.tenantId, phone: phone(), name: 'B' } });
    await session(b, pb.id, at(2, '10:00'), 'CONFIRMED');
    await session(b, pb.id, at(-2, '10:00'), 'COMPLETED');
    const items = await list(a);
    expect(items.map((i) => i.id)).toEqual([pa.id]);
    expect(items[0]).toMatchObject({ nextSessionAt: null, completedCount: 0 });
  });
});

describe('cadastro de paciente', () => {
  const post = (c: Ctx, body: object) => http.post('/api/v1/contacts').set('Cookie', c.cookie).send(body);

  it('cria o paciente com nome, telefone e e-mail opcional', async () => {
    const c = await psychologist();
    const res = await post(c, { name: 'Rafael Lima', phone: '+5511988880001', email: 'Rafael@Exemplo.com' }).expect(201);
    expect(res.body).toMatchObject({ name: 'Rafael Lima', phone: '+5511988880001', email: 'rafael@exemplo.com' });
    const bare = await post(c, { name: 'Sem Email', phone: '+5511988880002' }).expect(201);
    expect(bare.body.email).toBeNull();
  });

  it('telefone repetido na mesma empresa: 409; em outra empresa: permitido', async () => {
    const a = await psychologist();
    const b = await psychologist();
    await post(a, { name: 'Paciente', phone: '+5511988880003' }).expect(201);
    const dup = await post(a, { name: 'Outro', phone: '+5511988880003' });
    expect(dup.status).toBe(409);
    expect(dup.body.error.code).toBe('CONFLICT');
    await post(b, { name: 'Paciente', phone: '+5511988880003' }).expect(201);
  });

  it('valida nome e telefone (400)', async () => {
    const c = await psychologist();
    await post(c, { name: 'A', phone: '+5511988880004' }).expect(400);
    await post(c, { name: 'Nome Ok', phone: '11988880004' }).expect(400);
    await post(c, { phone: '+5511988880004' }).expect(400);
  });

  it('recusa nome com número ou símbolo e telefone com letras (400)', async () => {
    const c = await psychologist();
    for (const name of ['Maria123', 'asdasd 99', '@@@@', 'Maria <b>']) {
      await post(c, { name, phone: '+5511988880005' }).expect(400);
    }
    for (const phone of ['+55asdasdasdasd', '+5511abc880005', '+55 11 98888 0005', '(11) 98888-0005', '+55']) {
      await post(c, { name: 'Maria Silva', phone }).expect(400);
    }
    await post(c, { name: 'Maria Silva', phone: '+5511988880005', email: 'maria@semponto' }).expect(400);
    await post(c, { name: "Joana D'Ávila-Souza Jr.", phone: '+5511988880005' }).expect(201);
  });
});
