import type { INestApplication } from '@nestjs/common';
import { afterAll, beforeAll, describe, expect, it } from 'vitest';
import { encryptSecret } from '../src/channels/channel-secrets.js';
import {
  GOOGLE_CALENDAR,
  GoogleAuthRevokedError,
  GoogleTemporaryError,
} from '../src/google/google-calendar.js';
import { MeetService } from '../src/google/meet.service.js';
import { FakeGoogleCalendar } from './fake-google-calendar.js';
import { createApp, createTenant, db, dropTenants } from './support.js';

process.env['GOOGLE_CLIENT_ID'] = 'cid';
process.env['GOOGLE_CLIENT_SECRET'] = 'secret';
process.env['GOOGLE_REDIRECT_URI'] = 'http://localhost:3001/api/v1/integrations/google/callback';

const fake = new FakeGoogleCalendar();
let app: INestApplication;
let meet: MeetService;
let seq = 0;

beforeAll(async () => {
  app = await createApp([], (b) => b.overrideProvider(GOOGLE_CALENDAR).useValue(fake));
  meet = app.get(MeetService);
});
afterAll(async () => {
  await dropTenants();
  await app?.close();
});

const at = (h: number) => new Date(Date.now() + h * 3_600_000);

async function setup(opts: { connected?: boolean } = {}) {
  fake.calls = [];
  const { tenant } = await createTenant('PSYCHOLOGIST', 'mv');
  if (opts.connected !== false) {
    await db.googleConnection.create({
      data: {
        tenantId: tenant.id,
        googleEmail: 'h@gmail.com',
        refreshTokenSealed: encryptSecret('rt-meet', process.env['CHANNEL_SECRETS_KEY']!),
      },
    });
  }
  const contact = await db.contact.create({
    data: { tenantId: tenant.id, phone: `+5511966${String(10000 + ++seq)}`, name: 'P' },
  });
  const service = await db.service.findFirstOrThrow({ where: { tenantId: tenant.id } });
  let n = 0;
  const book = (
    over: Partial<{
      modality: 'ONLINE' | 'IN_PERSON';
      status: 'CONFIRMED' | 'CANCELLED' | 'PENDING';
      meetUrl: string | null;
      googleEventId: string | null;
      start: Date;
    }> = {},
  ) => {
    const start = over.start ?? at(48 + 2 * ++n);
    return db.appointment.create({
      data: {
        tenantId: tenant.id,
        contactId: contact.id,
        serviceId: service.id,
        source: 'ADMIN',
        scheduledAt: start,
        endsAt: new Date(start.getTime() + 50 * 60_000),
        modality: over.modality ?? 'ONLINE',
        status: over.status ?? 'CONFIRMED',
        meetUrl: over.meetUrl ?? null,
        googleEventId: over.googleEventId ?? null,
      },
    });
  };
  const reload = (id: string) => db.appointment.findUniqueOrThrow({ where: { id } });
  return { tenant, book, reload };
}

describe('MeetService.ensureLink', () => {
  it('cria o evento e grava o link e o id do evento numa sessão online confirmada sem link', async () => {
    const { tenant, book, reload } = await setup();
    const a = await book();
    expect(await meet.ensureLink(tenant.id, a.id)).toBe('CREATED');
    const row = await reload(a.id);
    expect(row.meetUrl).toMatch(/^https:\/\/meet\.google\.com\/fake-/);
    expect(row.googleEventId).toMatch(/^evt-/);
    expect(fake.calls).toHaveLength(1);
    expect(fake.calls[0]).toMatchObject({ op: 'create', requestId: a.id, refreshToken: 'rt-meet' });
  });

  it('não cria com link manual, presencial, cancelada, pendente ou sem conexão', async () => {
    const { tenant, book, reload } = await setup();
    const manual = await book({ meetUrl: 'https://meet.google.com/manual-aaa' });
    for (const a of [
      manual,
      await book({ modality: 'IN_PERSON' }),
      await book({ status: 'CANCELLED' }),
      await book({ status: 'PENDING' }),
    ]) {
      expect(await meet.ensureLink(tenant.id, a.id)).toBe('SKIPPED');
    }
    expect(fake.calls).toHaveLength(0);
    expect((await reload(manual.id)).meetUrl).toBe('https://meet.google.com/manual-aaa');

    const other = await setup({ connected: false });
    const b = await other.book();
    expect(await meet.ensureLink(other.tenant.id, b.id)).toBe('SKIPPED');
    expect(fake.calls).toHaveLength(0);
  });

  it('não mexe em sessão de outra empresa', async () => {
    const a = await setup();
    const b = await setup();
    const row = await b.book();
    expect(await meet.ensureLink(a.tenant.id, row.id)).toBe('SKIPPED');
    expect(fake.calls).toHaveLength(0);
  });

  it('invalid_grant marca a conexão BROKEN e devolve FAILED sem lançar', async () => {
    const { tenant, book, reload } = await setup();
    const a = await book();
    fake.failNext(new GoogleAuthRevokedError('revogado'));
    expect(await meet.ensureLink(tenant.id, a.id)).toBe('FAILED');
    expect((await db.googleConnection.findUniqueOrThrow({ where: { tenantId: tenant.id } })).status).toBe('BROKEN');
    expect((await reload(a.id)).meetUrl).toBeNull();
    // BROKEN: as próximas ficam SKIPPED
    const b = await book();
    expect(await meet.ensureLink(tenant.id, b.id)).toBe('SKIPPED');
  });

  it('erro temporário devolve FAILED e deixa a sessão sem link', async () => {
    const { tenant, book, reload } = await setup();
    const a = await book();
    fake.failNext(new GoogleTemporaryError('limite'));
    expect(await meet.ensureLink(tenant.id, a.id)).toBe('FAILED');
    expect((await reload(a.id)).meetUrl).toBeNull();
    expect((await db.googleConnection.findUniqueOrThrow({ where: { tenantId: tenant.id } })).status).toBe('CONNECTED');
  });

  it('se um link manual entrou durante a criação, o evento recém-criado é apagado', async () => {
    const { tenant, book, reload } = await setup();
    const a = await book();
    fake.delayMs = 40;
    const running = meet.ensureLink(tenant.id, a.id);
    await new Promise((r) => setTimeout(r, 10));
    await db.appointment.update({ where: { id: a.id }, data: { meetUrl: 'https://meet.google.com/manual-bbb' } });
    expect(await running).toBe('SKIPPED');
    fake.delayMs = 0;
    expect((await reload(a.id)).meetUrl).toBe('https://meet.google.com/manual-bbb');
    expect(fake.count('delete')).toBe(1);
  });
});

describe('MeetService.onMoved e onCancelled', () => {
  it('onMoved muda o horário do evento', async () => {
    const { tenant, book, reload } = await setup();
    const a = await book();
    await meet.ensureLink(tenant.id, a.id);
    const newStart = at(500);
    await db.appointment.update({
      where: { id: a.id },
      data: { scheduledAt: newStart, endsAt: new Date(newStart.getTime() + 50 * 60_000) },
    });
    await meet.onMoved(tenant.id, a.id);
    const move = fake.calls.find((c) => c.op === 'move');
    expect(move).toMatchObject({ op: 'move', eventId: (await reload(a.id)).googleEventId });
    expect((move as { startsAt: Date }).startsAt.getTime()).toBe(newStart.getTime());
  });

  it('se o evento sumiu do Google, onMoved limpa o link e o id', async () => {
    const { tenant, book, reload } = await setup();
    const a = await book({ meetUrl: 'https://meet.google.com/fake-x', googleEventId: 'evt-inexistente' });
    await meet.onMoved(tenant.id, a.id);
    const row = await reload(a.id);
    expect(row.meetUrl).toBeNull();
    expect(row.googleEventId).toBeNull();
  });

  it('onMoved não faz nada numa sessão com link manual (sem id de evento)', async () => {
    const { tenant, book } = await setup();
    const a = await book({ meetUrl: 'https://meet.google.com/manual-ccc' });
    await meet.onMoved(tenant.id, a.id);
    expect(fake.calls).toHaveLength(0);
  });

  it('onCancelled apaga o evento e limpa os dois campos; evento já apagado não gera erro', async () => {
    const { tenant, book, reload } = await setup();
    const a = await book();
    await meet.ensureLink(tenant.id, a.id);
    await meet.onCancelled(tenant.id, a.id);
    expect(fake.count('delete')).toBe(1);
    const row = await reload(a.id);
    expect(row.meetUrl).toBeNull();
    expect(row.googleEventId).toBeNull();

    const b = await book({ meetUrl: 'https://meet.google.com/fake-y', googleEventId: 'evt-ja-apagado' });
    await expect(meet.onCancelled(tenant.id, b.id)).resolves.toBeUndefined();
    expect((await reload(b.id)).googleEventId).toBeNull();
  });

  it('onCancelled mantém o link manual de uma sessão sem evento', async () => {
    const { tenant, book, reload } = await setup();
    const a = await book({ meetUrl: 'https://meet.google.com/manual-ddd' });
    await meet.onCancelled(tenant.id, a.id);
    expect(fake.calls).toHaveLength(0);
    expect((await reload(a.id)).meetUrl).toBe('https://meet.google.com/manual-ddd');
  });
});

describe('MeetService em lote', () => {
  it('ensureMany nunca passa de 3 chamadas simultâneas e cria todos', async () => {
    const { tenant, book, reload } = await setup();
    const rows = [];
    for (let i = 0; i < 7; i++) rows.push(await book());
    fake.peak = 0;
    fake.delayMs = 15;
    await meet.ensureMany(tenant.id, rows.map((r) => r.id));
    fake.delayMs = 0;
    expect(fake.peak).toBeLessThanOrEqual(3);
    expect(fake.peak).toBeGreaterThan(1);
    for (const r of rows) expect((await reload(r.id)).meetUrl).not.toBeNull();
  });

  it('backfillWeek respeita o máximo e só pega sessões sem link', async () => {
    const { tenant, book, reload } = await setup();
    for (let i = 0; i < 4; i++) await book({ start: at(24 * 3 + i * 2) });
    const hasLink = await book({ start: at(24 * 3 + 20), meetUrl: 'https://meet.google.com/manual-eee' });
    await meet.backfillWeek(tenant.id, at(24), at(24 * 5), 3);
    expect(fake.count('create')).toBe(3);
    expect((await reload(hasLink.id)).googleEventId).toBeNull();
  });

  it('backfillAll preenche as sessões futuras online confirmadas sem link', async () => {
    const { tenant, book } = await setup();
    await book();
    await book();
    await book({ modality: 'IN_PERSON' });
    await book({ start: at(-30) });
    await meet.backfillAll(tenant.id);
    expect(fake.count('create')).toBe(2);
  });
});
