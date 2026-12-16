import type { INestApplication } from '@nestjs/common';
import request from 'supertest';
import { afterAll, beforeAll, beforeEach, describe, expect, it, vi } from 'vitest';
import { MAILER, type MailMessage, type Mailer } from '../src/mail/mailer.js';
import { PublicRateLimiter } from '../src/public/public-rate-limiter.js';
import { createApp, createTenant, createUser, db, dropTenants } from './support.js';

let app: INestApplication;
let http: ReturnType<typeof request>;
let sent: MailMessage[] = [];
let seq = 0;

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
  app.get(PublicRateLimiter).reset();
});

afterAll(async () => {
  await dropTenants();
  await app?.close();
});

const phone = () => `+55119${String(90000000 + ++seq).padStart(8, '0')}`;

interface Setup {
  tenantId: string;
  slug: string;
  serviceId: string;
  adminEmail: string;
}

/** Psicólogo com o link ligado e um administrador (destino do aviso de novo pedido). */
async function psychologist(opts: { enabled?: boolean; type?: 'PSYCHOLOGIST' | 'CLINIC' } = {}): Promise<Setup> {
  const { tenant } = await createTenant(opts.type ?? 'PSYCHOLOGIST', 'pb');
  await db.tenantSettings.update({
    where: { tenantId: tenant.id },
    data: { publicBookingEnabled: opts.enabled ?? true },
  });
  const user = await createUser({ tenantIds: [tenant.id], name: 'Helena' });
  const service = await db.service.findFirstOrThrow({ where: { tenantId: tenant.id } });
  return { tenantId: tenant.id, slug: tenant.slug, serviceId: service.id, adminEmail: user.email };
}

const base = (s: Setup) => `/api/v1/public/psychologists/${s.slug}`;

/** Primeiro horário livre que a própria API pública oferece. */
async function firstSlot(s: Setup, skip = 0): Promise<string> {
  const dates = await http.get(`${base(s)}/available-dates`).query({ serviceId: s.serviceId }).expect(200);
  const slots: string[] = [];
  for (const date of dates.body.dates as string[]) {
    const day = await http.get(`${base(s)}/availability`).query({ serviceId: s.serviceId, date }).expect(200);
    slots.push(...(day.body.slots as { startsAt: string }[]).map((x) => x.startsAt));
    if (slots.length > skip) break;
  }
  return slots[skip]!;
}

const body = (s: Setup, startsAt: string, over: Record<string, unknown> = {}) => ({
  serviceId: s.serviceId,
  startsAt,
  modality: 'IN_PERSON',
  name: 'Maria Silva',
  phone: phone(),
  email: `maria.${seq}@exemplo.com`,
  ...over,
});

describe('perfil e horários', () => {
  it('mostra o perfil sem dados de pacientes', async () => {
    const s = await psychologist();
    const res = await http.get(base(s)).expect(200);
    expect(res.body).toMatchObject({ slug: s.slug, timezone: 'America/Sao_Paulo', horizonDays: 14 });
    expect(res.body.services).toEqual([
      { id: s.serviceId, name: 'Sessão', durationMinutes: 50 },
    ]);
    expect(Object.keys(res.body).sort()).toEqual(['horizonDays', 'name', 'services', 'slug', 'timezone']);
  });

  it('oferece só horários dentro da grade, depois da antecedência mínima e dentro da janela', async () => {
    const s = await psychologist();
    const dates = await http.get(`${base(s)}/available-dates`).query({ serviceId: s.serviceId }).expect(200);
    expect(dates.body.dates.length).toBeGreaterThan(0);
    const first = await firstSlot(s);
    const startsAt = new Date(first);
    expect(startsAt.getTime() - Date.now()).toBeGreaterThanOrEqual(120 * 60_000);
    expect(startsAt.getTime() - Date.now()).toBeLessThan(15 * 24 * 3_600_000);
  });

  it('o horário com pedido pendente deixa de aparecer', async () => {
    const s = await psychologist();
    const first = await firstSlot(s);
    await http.post(`${base(s)}/requests`).send(body(s, first)).expect(202);
    const date = (await http.get(`${base(s)}/available-dates`).query({ serviceId: s.serviceId })).body.dates[0];
    const day = await http.get(`${base(s)}/availability`).query({ serviceId: s.serviceId, date });
    expect((day.body.slots as { startsAt: string }[]).map((x) => x.startsAt)).not.toContain(first);
  });
});

describe('pedido de sessão', () => {
  it('cria um PENDING do link público, sem observações, e avisa paciente e psicólogo', async () => {
    const s = await psychologist();
    const first = await firstSlot(s);
    const req = body(s, first);
    await http.post(`${base(s)}/requests`).send(req).expect(202, { ok: true });

    const rows = await db.appointment.findMany({ where: { tenantId: s.tenantId } });
    expect(rows).toHaveLength(1);
    expect(rows[0]).toMatchObject({ status: 'PENDING', source: 'PUBLIC_LINK', notes: null, modality: 'IN_PERSON' });
    expect(rows[0]!.scheduledAt.toISOString()).toBe(first);

    const toPatient = sent.find((m) => m.to === req.email);
    const toAdmin = sent.find((m) => m.to === s.adminEmail);
    expect(toPatient?.subject).toBe('Recebemos o seu pedido de horário');
    expect(toAdmin?.subject).toBe('Novo pedido de horário');
    expect(toAdmin?.text).toContain('/painel/pedidos');
  });

  it('dois pedidos simultâneos para o mesmo horário: um 202 e um 409, nunca 500', async () => {
    const s = await psychologist();
    const first = await firstSlot(s);
    const results = await Promise.all([
      http.post(`${base(s)}/requests`).send(body(s, first)),
      http.post(`${base(s)}/requests`).send(body(s, first)),
    ]);
    expect(results.map((r) => r.status).sort()).toEqual([202, 409]);
    expect(results.find((r) => r.status === 409)!.body.error.code).toBe('SLOT_UNAVAILABLE');
    expect(await db.appointment.count({ where: { tenantId: s.tenantId } })).toBe(1);
  });

  it('mesma resposta para telefone já cadastrado e para telefone novo', async () => {
    const s = await psychologist();
    const known = phone();
    await db.contact.create({ data: { tenantId: s.tenantId, phone: known, name: 'Já Paciente', email: 'ja@exemplo.com' } });
    const a = await http.post(`${base(s)}/requests`).send(body(s, await firstSlot(s), { phone: known }));
    const b = await http.post(`${base(s)}/requests`).send(body(s, await firstSlot(s)));
    expect(a.status).toBe(202);
    expect(b.status).toBe(a.status);
    expect(b.body).toEqual(a.body);
  });

  it('cadastro existente: nome intacto e e-mail diferente não é trocado; sem e-mail, recebe o digitado', async () => {
    const s = await psychologist();
    const withEmail = phone();
    const withoutEmail = phone();
    await db.contact.create({ data: { tenantId: s.tenantId, phone: withEmail, name: 'Nome Original', email: 'original@exemplo.com' } });
    await db.contact.create({ data: { tenantId: s.tenantId, phone: withoutEmail, name: 'Sem Email' } });

    await http.post(`${base(s)}/requests`).send(body(s, await firstSlot(s), { phone: withEmail, name: 'Outro Nome', email: 'novo@exemplo.com' })).expect(202);
    await http.post(`${base(s)}/requests`).send(body(s, await firstSlot(s, 1), { phone: withoutEmail, email: 'digitado@exemplo.com' })).expect(202);

    const a = await db.contact.findUniqueOrThrow({ where: { tenantId_phone: { tenantId: s.tenantId, phone: withEmail } } });
    const b = await db.contact.findUniqueOrThrow({ where: { tenantId_phone: { tenantId: s.tenantId, phone: withoutEmail } } });
    expect(a).toMatchObject({ name: 'Nome Original', email: 'original@exemplo.com' });
    expect(b).toMatchObject({ name: 'Sem Email', email: 'digitado@exemplo.com' });
    // O aviso vai para o e-mail do cadastro, não para o digitado.
    expect(sent.some((m) => m.to === 'novo@exemplo.com')).toBe(false);
    expect(sent.some((m) => m.to === 'original@exemplo.com')).toBe(true);
  });

  it('campo isca preenchido e terceiro pedido pendente do mesmo telefone: 202 sem criar nada', async () => {
    const s = await psychologist();
    const p = phone();
    await http.post(`${base(s)}/requests`).send(body(s, await firstSlot(s), { website: 'http://spam' })).expect(202, { ok: true });
    expect(await db.appointment.count({ where: { tenantId: s.tenantId } })).toBe(0);

    for (let i = 0; i < 3; i++) {
      await http.post(`${base(s)}/requests`).send(body(s, await firstSlot(s, i), { phone: p })).expect(202);
    }
    expect(await db.appointment.count({ where: { tenantId: s.tenantId, status: 'PENDING' } })).toBe(2);
  });

  it('404 igual para endereço inexistente, não psicólogo, link desligado e assinatura vencida', async () => {
    const off = await psychologist({ enabled: false });
    const clinic = await psychologist({ type: 'CLINIC' });
    const expired = await psychologist();
    await db.subscription.create({
      data: { tenantId: expired.tenantId, planKey: 'BASIC', trialEndsAt: new Date(Date.now() - 86_400_000) },
    });
    const paths = [
      '/api/v1/public/psychologists/nao-existe-xyz',
      base(off),
      base(clinic),
      base(expired),
    ];
    const bodies = [];
    for (const path of paths) {
      const res = await http.get(path);
      expect(res.status).toBe(404);
      bodies.push(res.body);
    }
    expect(new Set(bodies.map((b) => JSON.stringify({ ...b, requestId: undefined }))).size).toBe(1);
    const post = await http.post(`${base(off)}/requests`).send(body(off, new Date(Date.now() + 5 * 86_400_000).toISOString()));
    expect(post.status).toBe(404);
  });

  it('horário fora da grade, no passado, antes da antecedência e depois da janela: nada é criado', async () => {
    const s = await psychologist();
    const first = new Date(await firstSlot(s));
    const offGrid = new Date(first.getTime() + 15 * 60_000).toISOString();
    const past = new Date(Date.now() - 86_400_000).toISOString();
    const soon = new Date(Date.now() + 30 * 60_000).toISOString();
    const far = new Date(first.getTime() + 60 * 86_400_000).toISOString();
    for (const startsAt of [offGrid, past, soon, far]) {
      const res = await http.post(`${base(s)}/requests`).send(body(s, startsAt));
      expect([400, 409]).toContain(res.status);
    }
    expect(await db.appointment.count({ where: { tenantId: s.tenantId } })).toBe(0);
  });

  it('recusa nome com número ou símbolo, telefone com letras e e-mail sem domínio (400)', async () => {
    const s = await psychologist();
    const slot = await firstSlot(s);
    for (const over of [
      { name: 'Maria 2' },
      { name: '@@@@' },
      { name: 'Maria <b>' },
      { phone: '+55asdasdasdasd' },
      { phone: '+5511abc990001' },
      { email: 'maria@semponto' },
      { email: 'maria silva@exemplo.com' },
    ]) {
      const res = await http.post(`${base(s)}/requests`).send(body(s, slot, over));
      expect(res.status, JSON.stringify(over)).toBe(400);
    }
    expect(await db.appointment.count({ where: { tenantId: s.tenantId } })).toBe(0);
  });

  it('pedir um horário preso por pedido vencido libera o horário e funciona na primeira tentativa', async () => {
    const s = await psychologist();
    const first = await firstSlot(s);
    const contact = await db.contact.create({ data: { tenantId: s.tenantId, phone: phone(), name: 'Antigo' } });
    await db.appointment.create({
      data: {
        tenantId: s.tenantId, contactId: contact.id, serviceId: s.serviceId, source: 'PUBLIC_LINK', status: 'PENDING',
        scheduledAt: new Date(first), endsAt: new Date(new Date(first).getTime() + 50 * 60_000),
        createdAt: new Date(Date.now() - 49 * 3_600_000),
      },
    });
    await http.post(`${base(s)}/requests`).send(body(s, first)).expect(202);
    expect(await db.appointment.count({ where: { tenantId: s.tenantId, status: 'PENDING' } })).toBe(1);
    expect(await db.appointment.count({ where: { tenantId: s.tenantId, status: 'EXPIRED' } })).toBe(1);
  });

  it('o 11º pedido do mesmo IP na hora devolve 429', async () => {
    const s = await psychologist();
    let last = 0;
    for (let i = 0; i < 11; i++) {
      // Honeypot: não cria nada, mas conta no limite de IP.
      last = (await http.post(`${base(s)}/requests`).send(body(s, new Date().toISOString(), { website: 'x' }))).status;
    }
    expect(last).toBe(429);
  });
});
