import type { INestApplication } from '@nestjs/common';
import request from 'supertest';
import { afterAll, beforeAll, describe, expect, it } from 'vitest';
import { dashboardWidgetsSchema, type DashboardWidget } from '@rhrosa/contracts';
import { InboundMessageService } from '../src/messaging/inbound.service.js';
import {
  createApp,
  createTenant,
  createUser,
  db,
  dropTenants,
  lastBot,
  login,
  optionFrom,
  transcript,
} from './support.js';

let app: INestApplication;
let inbound: InboundMessageService;
let http: ReturnType<typeof request>;

type Ctx = Awaited<ReturnType<typeof createTenant>> & { cookie: string; userId: string };
let A: Ctx;
let B: Ctx;
let phoneSeq = 0;

async function setupTenant(name: string): Promise<Ctx> {
  const created = await createTenant();
  const user = await createUser({ tenantIds: [created.tenant.id], name });
  const { cookie } = await login(app, user.email);
  return { ...created, cookie, userId: user.id };
}

const text = (t: string) => ({ kind: 'text' as const, text: t });

async function send(
  ctx: Ctx,
  phone: string,
  input: Parameters<InboundMessageService['receive']>[0]['input'],
) {
  const r = await inbound.receive({ channelAccountId: ctx.channel.id, from: phone, input });
  await r.processed;
  return r.conversationId;
}

/** Abre uma conversa nova pelo simulador; devolve o id e o telefone. */
async function newConversation(ctx: Ctx) {
  const phone = `+55119${String(++phoneSeq).padStart(8, '0')}`;
  return { phone, id: await send(ctx, phone, text('oi')) };
}

const get = (ctx: Ctx, path: string) => http.get(`/api/v1${path}`).set('Cookie', ctx.cookie);
const post = (ctx: Ctx, path: string, body?: object) =>
  http.post(`/api/v1${path}`).set('Cookie', ctx.cookie).send(body);
const patch = (ctx: Ctx, path: string, body?: object) =>
  http.patch(`/api/v1${path}`).set('Cookie', ctx.cookie).send(body);
const del = (ctx: Ctx, path: string) => http.delete(`/api/v1${path}`).set('Cookie', ctx.cookie);

beforeAll(async () => {
  app = await createApp();
  inbound = app.get(InboundMessageService);
  http = request(app.getHttpServer());
  A = await setupTenant('Ana Atendente');
  B = await setupTenant('Bruno Bella');
});

afterAll(async () => {
  await dropTenants();
  await app?.close();
});

describe('isolamento entre empresas', () => {
  it('admin da empresa A não vê nada da B, nem por id direto (404)', async () => {
    const convA = await newConversation(A);
    const convB = await newConversation(B);
    const contactB = await db.contact.findFirstOrThrow({ where: { tenantId: B.tenant.id } });
    const serviceB = await db.service.findFirstOrThrow({ where: { tenantId: B.tenant.id } });
    const faqB = await db.faqEntry.findFirstOrThrow({ where: { tenantId: B.tenant.id } });
    const appointmentB = await db.appointment.create({
      data: {
        tenantId: B.tenant.id,
        contactId: contactB.id,
        serviceId: serviceB.id,
        source: 'ADMIN',
        scheduledAt: new Date('2030-01-07T12:00:00Z'),
        endsAt: new Date('2030-01-07T12:30:00Z'),
      },
    });

    const list = await get(A, '/conversations').expect(200);
    const ids = list.body.items.map((c: { id: string }) => c.id);
    expect(ids).toContain(convA.id);
    expect(ids).not.toContain(convB.id);

    const contacts = await get(A, '/contacts').expect(200);
    expect(contacts.body.items.map((c: { id: string }) => c.id)).not.toContain(contactB.id);
    const services = await get(A, '/services').expect(200);
    expect(services.body.items.map((s: { id: string }) => s.id)).not.toContain(serviceB.id);

    for (const path of [
      `/conversations/${convB.id}`,
      `/conversations/${convB.id}/messages`,
      `/contacts/${contactB.id}`,
      `/appointments/${appointmentB.id}`,
      '/conversations/nao-e-uuid',
    ]) {
      const res = await get(A, path).expect(404);
      expect(res.body.error.code).toBe('NOT_FOUND');
    }
    await post(A, `/conversations/${convB.id}/messages`, { text: 'oi' }).expect(404);
    await patch(A, `/conversations/${convB.id}/mode`, { mode: 'HUMAN' }).expect(404);
    await patch(A, `/conversations/${convB.id}/close`).expect(404);
    await patch(A, `/contacts/${contactB.id}`, { name: 'Invasor' }).expect(404);
    await patch(A, `/services/${serviceB.id}`, { active: false }).expect(404);
    await patch(A, `/appointments/${appointmentB.id}/cancel`).expect(404);
    await patch(A, `/faq/${faqB.id}`, { active: false }).expect(404);
    await del(A, `/faq/${faqB.id}`).expect(404);
    await get(A, `/appointments/availability?serviceId=${serviceB.id}&date=2030-01-07`).expect(404);
    await post(A, '/appointments', {
      serviceId: serviceB.id,
      startsAt: '2030-01-07T13:00:00.000Z',
      contactId: contactB.id,
    }).expect(404);

    // Nada mudou na empresa B.
    expect((await db.service.findUniqueOrThrow({ where: { id: serviceB.id } })).active).toBe(true);
    expect(
      (await db.appointment.findUniqueOrThrow({ where: { id: appointmentB.id } })).status,
    ).toBe('CONFIRMED');
  });
});

describe('conversas', () => {
  it('enviar em BOT assume; o bot para; devolver reenvia o menu; encerrar', async () => {
    const { id, phone } = await newConversation(A);

    const sent = await post(A, `/conversations/${id}/messages`, { text: 'Olá, sou a Ana!' }).expect(
      201,
    );
    expect(sent.body.conversation).toMatchObject({
      mode: 'HUMAN',
      assignedUser: { id: A.userId, name: 'Ana Atendente' },
    });
    expect(sent.body.message).toMatchObject({
      senderType: 'HUMAN',
      content: 'Olá, sou a Ana!',
      deliveryStatus: 'SENT',
      senderUser: { name: 'Ana Atendente' },
    });
    const afterSend = await transcript(id);
    expect(afterSend.slice(-2).map((m) => [m.from, m.text])).toEqual([
      ['SYSTEM', 'Atendimento assumido por Ana Atendente'],
      ['HUMAN', 'Olá, sou a Ana!'],
    ]);

    // Em HUMAN, o bot não responde.
    await send(A, phone, text('quero agendar'));
    expect((await transcript(id)).at(-1)).toMatchObject({ from: 'CONTACT' });

    const summary = await get(A, '/conversations/summary').expect(200);
    expect(summary.body.waitingHuman).toBeGreaterThanOrEqual(1);
    const human = await get(A, '/conversations?status=OPEN&mode=HUMAN').expect(200);
    expect(human.body.items.map((c: { id: string }) => c.id)).toContain(id);

    const back = await patch(A, `/conversations/${id}/mode`, { mode: 'BOT' }).expect(200);
    expect(back.body).toMatchObject({ mode: 'BOT', assignedUser: null });
    expect((await lastBot(id)).text).toMatch(/^Voltei! Como posso ajudar\?/);

    // O bot volta a responder.
    await send(A, phone, await optionFrom(id, 'Agendar consulta'));
    expect((await lastBot(id)).text).toMatch(/Qual especialidade/);

    const taken = await patch(A, `/conversations/${id}/mode`, { mode: 'HUMAN' }).expect(200);
    expect(taken.body.mode).toBe('HUMAN');
    const executions = await get(A, `/automation/executions?conversationId=${id}`).expect(200);
    expect(executions.body.items[0]).toMatchObject({
      currentStep: 'HUMAN_HANDOFF',
      events: expect.arrayContaining([
        expect.objectContaining({
          fromStep: 'scheduling.SERVICE_SELECTION',
          toStep: 'HUMAN_HANDOFF',
          reason: 'HANDOFF',
        }),
      ]),
    });

    const closed = await patch(A, `/conversations/${id}/close`).expect(200);
    expect(closed.body.status).toBe('CLOSED');
    expect((await transcript(id)).at(-1)).toMatchObject({
      from: 'SYSTEM',
      text: 'Conversa encerrada por Ana Atendente.',
    });
    const refused = await post(A, `/conversations/${id}/messages`, { text: 'oi' }).expect(409);
    expect(refused.body.error.code).toBe('CONFLICT');
    await patch(A, `/conversations/${id}/mode`, { mode: 'HUMAN' }).expect(409);

    const detail = await get(A, `/conversations/${id}`).expect(200);
    expect(detail.body).toMatchObject({
      id,
      status: 'CLOSED',
      contact: { phone },
      replyWindowEndsAt: null,
      appointments: [],
    });
  });

  it('mensagens em ordem com cursor `after` para polling', async () => {
    const { id } = await newConversation(A);
    const all = await get(A, `/conversations/${id}/messages`).expect(200);
    expect(all.body.items.length).toBeGreaterThanOrEqual(2);
    const seqs = all.body.items.map((m: { seq: string }) => BigInt(m.seq));
    expect([...seqs].sort((a, b) => (a < b ? -1 : 1))).toEqual(seqs);

    const first = all.body.items[0].id;
    const rest = await get(A, `/conversations/${id}/messages?after=${first}`).expect(200);
    expect(rest.body.items).toHaveLength(all.body.items.length - 1);
    const last = all.body.items.at(-1).id;
    const none = await get(A, `/conversations/${id}/messages?after=${last}`).expect(200);
    expect(none.body.items).toEqual([]);
  });

  it('lista paginada por cursor', async () => {
    await newConversation(A);
    await newConversation(A);
    const page1 = await get(A, '/conversations?limit=1').expect(200);
    expect(page1.body.items).toHaveLength(1);
    expect(page1.body.nextCursor).toBeTruthy();
    const page2 = await get(A, `/conversations?limit=1&cursor=${page1.body.nextCursor}`).expect(
      200,
    );
    expect(page2.body.items[0].id).not.toBe(page1.body.items[0].id);
    expect(page1.body.items[0]).toMatchObject({
      channelType: 'SIMULATOR',
      lastMessage: { senderType: 'BOT' },
      execution: { currentStep: 'MAIN_MENU', status: 'ACTIVE' },
    });
  });
});

describe('agendamentos', () => {
  it('criação manual pela grade, conflito 409, cancelamento auditado', async () => {
    const services = await get(A, '/services').expect(200);
    const derm = services.body.items.find((s: { name: string }) => s.name === 'Dermatologia');

    const dates = await get(A, `/appointments/available-dates?serviceId=${derm.id}`).expect(200);
    expect(dates.body.dates.length).toBeGreaterThan(0);
    const date = dates.body.dates.at(-1);
    const slots = await get(
      A,
      `/appointments/availability?serviceId=${derm.id}&date=${date}`,
    ).expect(200);
    const slot = slots.body.slots[0];
    expect(slot.time).toMatch(/^\d{2}:\d{2}$/);

    const body = {
      serviceId: derm.id,
      startsAt: slot.startsAt,
      contact: { name: 'Paula Manual', phone: '+5511988887777' },
      notes: 'Ligou por telefone',
    };
    const created = await post(A, '/appointments', body).expect(201);
    expect(created.body).toMatchObject({
      source: 'ADMIN',
      status: 'CONFIRMED',
      contact: { name: 'Paula Manual', phone: '+5511988887777' },
      service: { id: derm.id, durationMinutes: 40 },
      notes: 'Ligou por telefone',
    });

    const conflict = await post(A, '/appointments', body).expect(409);
    expect(conflict.body.error.code).toBe('SLOT_UNAVAILABLE');
    const after = await get(
      A,
      `/appointments/availability?serviceId=${derm.id}&date=${date}`,
    ).expect(200);
    expect(after.body.slots.map((s: { startsAt: string }) => s.startsAt)).not.toContain(
      slot.startsAt,
    );

    const offGrid = new Date(new Date(slot.startsAt).getTime() + 7 * 60_000).toISOString();
    await post(A, '/appointments', { ...body, startsAt: offGrid }).expect(400);
    await post(A, '/appointments', { serviceId: derm.id, startsAt: slot.startsAt }).expect(400);

    const list = await get(A, `/appointments?from=${date}&to=${date}`).expect(200);
    expect(list.body.items.map((a: { id: string }) => a.id)).toContain(created.body.id);
    const onlyCancelled = await get(
      A,
      `/appointments?from=${date}&to=${date}&status=CANCELLED`,
    ).expect(200);
    expect(onlyCancelled.body.items).toEqual([]);

    const done = await patch(A, `/appointments/${created.body.id}`, {
      status: 'COMPLETED',
      notes: 'Atendida',
    }).expect(200);
    expect(done.body).toMatchObject({ status: 'COMPLETED', notes: 'Atendida' });
    // Sessão realizada não é cancelada (409); volta a confirmada para testar o cancelamento.
    await patch(A, `/appointments/${created.body.id}/cancel`).expect(409);
    await patch(A, `/appointments/${created.body.id}`, { status: 'CONFIRMED' }).expect(200);

    const cancelled = await patch(A, `/appointments/${created.body.id}/cancel`, {
      reason: 'Paciente desmarcou',
    }).expect(200);
    expect(cancelled.body.status).toBe('CANCELLED');
    expect(cancelled.body.cancelledAt).toBeTruthy();
    const audit = await db.auditLog.findFirstOrThrow({
      where: { tenantId: A.tenant.id, action: 'appointment.cancelled' },
    });
    expect(audit.metadata).toMatchObject({
      appointmentId: created.body.id,
      reason: 'Paciente desmarcou',
    });
    await patch(A, `/appointments/${created.body.id}`, { status: 'CONFIRMED' }).expect(409);

    // O horário foi liberado.
    await post(A, '/appointments', body).expect(201);
  });
});

describe('cadastros', () => {
  it('serviços validam limites do WhatsApp e duração', async () => {
    await post(A, '/services', { name: 'x'.repeat(25), durationMinutes: 30 }).expect(400);
    await post(A, '/services', { name: 'Ok', durationMinutes: 4 }).expect(400);
    await post(A, '/services', {
      name: 'Ok',
      durationMinutes: 30,
      description: 'x'.repeat(73),
    }).expect(400);
    const created = await post(A, '/services', {
      name: 'Pediatria',
      durationMinutes: 30,
      price: 180.5,
    }).expect(201);
    expect(created.body).toMatchObject({ name: 'Pediatria', price: 180.5, active: true });
    const off = await patch(A, `/services/${created.body.id}`, { active: false }).expect(200);
    expect(off.body.active).toBe(false);
  });

  it('contatos: busca e edição de nome e e-mail', async () => {
    const { phone } = await newConversation(A);
    const contact = await db.contact.findFirstOrThrow({ where: { tenantId: A.tenant.id, phone } });
    const updated = await patch(A, `/contacts/${contact.id}`, {
      name: 'Carla Busca',
      email: 'CARLA@exemplo.com',
    }).expect(200);
    expect(updated.body).toMatchObject({ name: 'Carla Busca', email: 'carla@exemplo.com' });
    const found = await get(A, '/contacts?search=carla').expect(200);
    expect(found.body.items.map((c: { id: string }) => c.id)).toEqual([contact.id]);
    const detail = await get(A, `/contacts/${contact.id}`).expect(200);
    expect(detail.body.conversations).toHaveLength(1);
    await patch(A, `/contacts/${contact.id}`, { email: 'nao-e-email' }).expect(400);
  });

  it('FAQ: automáticas não são apagadas, só desativadas', async () => {
    const list = await get(A, '/faq').expect(200);
    const auto = list.body.items.find((f: { source: string }) => f.source === 'AUTO_SERVICES');
    expect(auto.answer).toMatch(/Dermatologia \(40 min\)/);

    const refused = await del(A, `/faq/${auto.id}`).expect(409);
    expect(refused.body.error.code).toBe('CONFLICT');
    await patch(A, `/faq/${auto.id}`, { answer: 'texto' }).expect(400);
    const off = await patch(A, `/faq/${auto.id}`, { active: false }).expect(200);
    expect(off.body.active).toBe(false);

    await post(A, '/faq', { title: 'x'.repeat(25), answer: 'a' }).expect(400);
    const created = await post(A, '/faq', {
      title: 'Estacionamento',
      answer: 'Temos vagas no subsolo.',
      keywords: ['estacionar', 'vaga'],
    }).expect(201);
    expect(created.body).toMatchObject({ source: 'MANUAL', active: true });
    await del(A, `/faq/${created.body.id}`).expect(200);
    await get(A, '/faq').expect(200);
    expect(await db.faqEntry.count({ where: { id: created.body.id } })).toBe(0);
  });
});

describe('configurações', () => {
  it('valida e grava nome, parâmetros e textos, com auditoria', async () => {
    const before = await get(A, '/settings').expect(200);
    expect(before.body).toMatchObject({
      tenant: { id: A.tenant.id, businessType: 'CLINIC' },
      slotIntervalMinutes: 30,
      vocabulary: { service: 'especialidade' },
      messages: { handback: 'Voltei! Como posso ajudar?' },
    });

    for (const invalid of [
      { slotIntervalMinutes: 0 },
      { bookingHorizonDays: 365 },
      { businessHours: { ...before.body.businessHours, mon: [{ start: '18:00', end: '08:00' }] } },
      { messages: { welcome: '' } },
      { vocabulary: { service: 'x' } },
      {},
    ]) {
      const res = await patch(A, '/settings', invalid).expect(400);
      expect(res.body.error.code).toBe('VALIDATION_FAILED');
    }

    const saved = await patch(A, '/settings', {
      name: 'Clínica Renomeada',
      slotIntervalMinutes: 20,
      messages: { welcome: 'Oi! Aqui é a {tenantName}.' },
    }).expect(200);
    expect(saved.body).toMatchObject({
      tenant: { name: 'Clínica Renomeada' },
      slotIntervalMinutes: 20,
      messages: { welcome: 'Oi! Aqui é a {tenantName}.', handback: 'Voltei! Como posso ajudar?' },
    });
    const audit = await db.auditLog.findFirstOrThrow({
      where: { tenantId: A.tenant.id, action: 'settings.updated' },
    });
    expect(audit.metadata).toMatchObject({
      fields: ['name', 'slotIntervalMinutes', 'messages'],
    });

    // O bot já usa o texto novo.
    const { id } = await newConversation(A);
    expect((await lastBot(id)).text).toBe('Oi! Aqui é a Clínica Renomeada.');
  });

  it('módulos (só leitura) e consumo do mês com franquia', async () => {
    const modules = await get(A, '/modules').expect(200);
    expect(
      modules.body.items.map((m: { key: string; enabled: boolean }) => [m.key, m.enabled]),
    ).toEqual([
      ['scheduling', true],
      ['faq', true],
    ]);

    await db.usageCounter.create({
      data: {
        tenantId: A.tenant.id,
        channelAccountId: A.channel.id,
        period: '2026-11',
        category: 'SERVICE',
        deliveredCount: 1200,
        freeCount: 1000,
        estimatedCostCents: 900,
      },
    });
    const usage = await get(A, '/usage?period=2026-11').expect(200);
    expect(usage.body).toMatchObject({
      period: '2026-11',
      totals: { delivered: 1200, free: 1000, estimatedCostCents: 900 },
      plan: { plan: 'ESSENTIAL', includedMessages: 1000, overagePriceCents: 8 },
      overageMessages: 200,
      overageCents: 1600,
      usedPercent: 120,
    });
    await get(A, '/usage?period=2026-13').expect(400);
    const other = await get(B, '/usage?period=2026-11').expect(200);
    expect(other.body.totals.delivered).toBe(0);
  });
});

describe('dashboard', () => {
  it('widgets do núcleo e dos módulos, com funil e maior perda', async () => {
    const ctx = await setupTenant('Dani Dashboard');

    // Conversa 1: agendamento completo pelo bot.
    const c1 = await newConversation(ctx);
    await send(ctx, c1.phone, await optionFrom(c1.id, 'Agendar consulta'));
    await send(ctx, c1.phone, await optionFrom(c1.id, 'Dermatologia'));
    await send(ctx, c1.phone, await optionFrom(c1.id));
    await send(ctx, c1.phone, await optionFrom(c1.id));
    await send(ctx, c1.phone, text('Maria Souza'));
    await send(ctx, c1.phone, await optionFrom(c1.id, 'Confirmar'));
    expect((await lastBot(c1.id)).text).toMatch(/^Agendamento confirmado!/);

    // Conversa 2: chega à escolha do dia e é encerrada pelo painel (abandono).
    const c2 = await newConversation(ctx);
    await send(ctx, c2.phone, await optionFrom(c2.id, 'Agendar consulta'));
    await send(ctx, c2.phone, await optionFrom(c2.id, 'Clínica geral'));
    await send(ctx, c2.phone, await optionFrom(c2.id));
    await patch(ctx, `/conversations/${c2.id}/close`).expect(200);

    // Conversa 3: dúvida respondida pela FAQ.
    const c3 = await newConversation(ctx);
    await send(ctx, c3.phone, text('qual o endereço?'));

    const res = await get(ctx, '/dashboard/widgets?period=30d').expect(200);
    // A resposta segue o contrato que o frontend usa.
    const { widgets } = dashboardWidgetsSchema.parse(res.body);
    function w<K extends DashboardWidget['kind']>(key: string, kind: K) {
      const found = widgets.find((x) => x.key === key);
      expect(found?.kind).toBe(kind);
      return found as Extract<DashboardWidget, { kind: K }>;
    }
    expect(widgets[0]!.module).toBe('core');
    expect(new Set(widgets.map((x) => x.kind))).toEqual(
      new Set(['kpi', 'funnel', 'list', 'timeseries']),
    );
    expect(widgets.map((x) => x.module).filter((m, i, a) => a.indexOf(m) === i)).toEqual([
      'core',
      'scheduling',
      'faq',
    ]);

    expect(w('core.conversations', 'kpi').value).toBe(3);
    expect(w('core.automation_rate', 'kpi').value).toBe(1);
    expect(w('core.with_outcome', 'kpi')).toMatchObject({
      value: 2,
      breakdown: expect.arrayContaining([
        { key: 'appointment.created', label: 'Agendamentos', value: 1 },
        { key: 'faq.answered', label: 'Dúvidas respondidas', value: 1 },
      ]),
    });
    expect(w('core.recent_conversations', 'list').items).toHaveLength(3);
    const perDay = w('core.conversations_per_day', 'timeseries').series[0]!.points;
    expect(perDay).toHaveLength(31);
    expect(perDay.reduce((t, p) => t + p.value, 0)).toBe(3);

    expect(w('scheduling.bot_appointments', 'kpi').value).toBe(1);
    expect(w('scheduling.upcoming', 'kpi').value).toBe(1);
    expect(w('scheduling.time_to_book', 'kpi').value).toEqual(expect.any(Number));
    const funnel = w('scheduling.funnel', 'funnel');
    expect(funnel.steps.map((s) => [s.key, s.count])).toEqual([
      ['started', 2],
      ['service', 2],
      ['day', 2],
      ['time', 1],
      ['confirmation', 1],
      ['completed', 1],
    ]);
    expect(funnel.biggestLossStep).toBe('time');
    expect(funnel.abandonment).toEqual([
      { step: 'scheduling.TIME_SELECTION', label: 'Escolhendo o horário', count: 1 },
    ]);
    expect(w('scheduling.upcoming_appointments', 'list').items).toHaveLength(1);
    expect(w('faq.answered', 'kpi').value).toBe(1);
    expect(w('faq.top_questions', 'list').items[0]).toMatchObject({
      title: 'Endereço',
      badge: '1 vez',
    });

    const overview = await get(ctx, '/dashboard/overview').expect(200);
    expect(overview.body).toMatchObject({
      period: '30d',
      conversations: 3,
      botAppointments: 1,
      upcomingAppointments: 1,
      conversationsWithOutcome: 2,
    });
    const funnelRoute = await get(ctx, '/dashboard/funnel?period=7d').expect(200);
    expect(funnelRoute.body.biggestLossStep).toBe('time');
    const recent = await get(ctx, '/dashboard/recent-conversations').expect(200);
    expect(recent.body.items).toHaveLength(3);
    const upcoming = await get(ctx, '/dashboard/upcoming-appointments').expect(200);
    expect(upcoming.body.items[0]).toMatchObject({
      source: 'BOT',
      contact: { name: 'Maria Souza' },
    });
    await get(ctx, '/dashboard/widgets?period=1y').expect(400);
  });

  it('sem o módulo de agendamento, o dashboard mostra só núcleo e FAQ', async () => {
    const ctx = await setupTenant('Edu Sem Agenda');
    await db.tenantModule.update({
      where: { tenantId_moduleKey: { tenantId: ctx.tenant.id, moduleKey: 'scheduling' } },
      data: { enabled: false },
    });
    const res = await get(ctx, '/dashboard/widgets').expect(200);
    const modules = new Set(res.body.widgets.map((w: { module: string }) => w.module));
    expect(modules).toEqual(new Set(['core', 'faq']));
    const overview = await get(ctx, '/dashboard/overview').expect(200);
    expect(overview.body.botAppointments).toBeNull();
  });
});
