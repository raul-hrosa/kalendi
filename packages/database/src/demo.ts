/**
 * Histórico de demonstração (spec 10). As conversas são geradas rodando o próprio motor
 * sobre roteiros (agendar, desistir no meio, tirar dúvida, pedir atendente), então mensagens,
 * eventos do funil, resultados e agendamentos ficam iguais aos de uma conversa real.
 * Tudo é relativo à data atual: o dashboard nunca fica vazio nem com datas vencidas.
 */
import {
  botMessagesSchema,
  businessHoursSchema,
  DEFAULT_BOT_MESSAGES,
  moduleKeySchema,
  outboundToPlainText,
  vocabularySchema,
  BUSINESS_TEMPLATES,
  type InboundInput,
  type ModuleKey,
  type OutboundContent,
} from '@rhrosa/contracts';
import {
  availableDays,
  isTerminal,
  slotsForDay,
  step,
  type AvailabilityRules,
  type BusyInterval,
  type EngineDeps,
  type FlowContext,
  type TenantInfo,
} from '@rhrosa/engine';
import type { BasePrismaClient } from './client.js';
import { resetPsychologistDemo } from './demo-psychologist.js';

type Tx = Parameters<Parameters<BasePrismaClient['$transaction']>[0]>[0];

const FIRST = [
  'Maria',
  'João',
  'Ana',
  'Pedro',
  'Juliana',
  'Lucas',
  'Fernanda',
  'Rafael',
  'Camila',
  'Bruno',
  'Patrícia',
  'Gustavo',
  'Aline',
  'Thiago',
  'Beatriz',
  'Diego',
  'Larissa',
  'Marcelo',
];
const LAST = [
  'Souza',
  'Oliveira',
  'Santos',
  'Lima',
  'Costa',
  'Pereira',
  'Almeida',
  'Ferreira',
  'Rodrigues',
  'Carvalho',
  'Gomes',
  'Martins',
  'Ribeiro',
  'Barbosa',
];
const HUMAN_REPLIES = [
  'Olá! Aqui é a recepção. Como posso ajudar?',
  'Claro, vou verificar e já te retorno.',
  'Pronto! Qualquer coisa é só chamar.',
];

/** Gerador determinístico: a mesma demo a cada reset (só as datas mudam). */
function rng(seed: number) {
  let a = seed >>> 0;
  const next = () => {
    a = (a + 0x6d2b79f5) >>> 0;
    let t = a;
    t = Math.imul(t ^ (t >>> 15), t | 1);
    t ^= t + Math.imul(t ^ (t >>> 7), t | 61);
    return ((t ^ (t >>> 14)) >>> 0) / 4294967296;
  };
  return {
    next,
    int: (min: number, max: number) => min + Math.floor(next() * (max - min + 1)),
    pick: <T>(items: readonly T[]): T => items[Math.floor(next() * items.length)]!,
  };
}

type Kind =
  | 'booked'
  | 'abandon_service'
  | 'abandon_day'
  | 'abandon_time'
  | 'abandon_confirm'
  | 'faq'
  | 'faq_unanswered'
  | 'handoff'
  | 'invalid_handoff';

const MIX_CLINIC: Kind[] = [
  'booked',
  'booked',
  'booked',
  'booked',
  'booked',
  'booked',
  'booked',
  'booked',
  'booked',
  'abandon_service',
  'abandon_day',
  'abandon_day',
  'abandon_time',
  'abandon_time',
  'abandon_confirm',
  'faq',
  'faq',
  'faq',
  'faq',
  'faq_unanswered',
  'handoff',
  'handoff',
  'handoff',
  'invalid_handoff',
  'booked',
];
const MIX_SMALL: Kind[] = [
  'booked',
  'booked',
  'booked',
  'booked',
  'abandon_time',
  'faq',
  'faq',
  'handoff',
  'abandon_day',
  'booked',
];

interface Loaded {
  info: TenantInfo;
  rules: AvailabilityRules;
  inactivityMinutes: number;
  channelAccountId: string;
  flowId: string;
}

async function load(tx: Tx, tenantId: string): Promise<Loaded> {
  const tenant = await tx.tenant.findUniqueOrThrow({ where: { id: tenantId } });
  const settings = await tx.tenantSettings.findUniqueOrThrow({ where: { tenantId } });
  const modules = await tx.tenantModule.findMany({
    where: { tenantId, enabled: true },
    orderBy: { sortOrder: 'asc' },
  });
  const channel = await tx.channelAccount.findFirstOrThrow({
    where: { tenantId, channelType: 'SIMULATOR' },
  });
  const flow = await tx.automationFlow.findFirstOrThrow({ where: { tenantId, key: 'core_v1' } });
  const businessHours = businessHoursSchema.parse(settings.businessHours);
  const vocabulary = vocabularySchema.safeParse(settings.vocabulary);
  const messages = botMessagesSchema.safeParse({
    ...DEFAULT_BOT_MESSAGES,
    ...(settings.messages as object),
  });
  return {
    info: {
      name: tenant.name,
      timezone: tenant.timezone,
      vocabulary: vocabulary.success
        ? vocabulary.data
        : BUSINESS_TEMPLATES[tenant.businessType].vocabulary,
      messages: messages.success ? messages.data : DEFAULT_BOT_MESSAGES,
      businessHours,
      modules: modules.flatMap((m) => {
        const r = moduleKeySchema.safeParse(m.moduleKey);
        return r.success ? [r.data as ModuleKey] : [];
      }),
    },
    rules: {
      businessHours,
      slotIntervalMinutes: settings.slotIntervalMinutes,
      minLeadMinutes: settings.minLeadMinutes,
      bookingHorizonDays: settings.bookingHorizonDays,
      timezone: tenant.timezone,
    },
    inactivityMinutes: settings.inactivityTimeoutMinutes,
    channelAccountId: channel.id,
    flowId: flow.id,
  };
}

/** Apaga os dados transacionais da empresa (contatos, conversas, mensagens, execuções, agendamentos). */
export async function clearTenantActivity(tx: Tx, tenantId: string) {
  const where = { tenantId };
  await tx.conversationOutcome.deleteMany({ where });
  await tx.automationEvent.deleteMany({ where });
  await tx.appointment.deleteMany({ where });
  await tx.appointmentSeries.deleteMany({ where });
  await tx.automationExecution.deleteMany({ where });
  await tx.message.deleteMany({ where });
  await tx.conversation.deleteMany({ where });
  await tx.contact.deleteMany({ where });
  await tx.usageCounter.deleteMany({ where });
}

function optionsOf(reply: OutboundContent | undefined) {
  if (reply?.type === 'buttons') return reply.buttons;
  if (reply?.type === 'list') return reply.items;
  return [];
}

/** Próxima entrada do roteiro, olhando a última resposta do bot. `null` = o contato some. */
type Script = (
  state: string,
  last: OutboundContent | undefined,
  r: ReturnType<typeof rng>,
) => InboundInput | null;

function scriptFor(kind: Kind, info: TenantInfo, contactName: string): Script {
  const choose = (
    last: OutboundContent | undefined,
    r: ReturnType<typeof rng>,
    avoid?: RegExp,
  ): InboundInput | null => {
    const opts = optionsOf(last).filter((o) => !avoid?.test(o.title));
    if (opts.length === 0) return null;
    const o = r.pick(opts.slice(0, 6));
    return { kind: 'option', optionId: o.id, title: o.title };
  };
  const byTitle = (last: OutboundContent | undefined, title: RegExp): InboundInput | null => {
    const o = optionsOf(last).find((x) => title.test(x.title));
    return o ? { kind: 'option', optionId: o.id, title: o.title } : null;
  };
  const stopAt: Partial<Record<Kind, string>> = {
    abandon_service: 'scheduling.SERVICE_SELECTION',
    abandon_day: 'scheduling.DATE_SELECTION',
    abandon_time: 'scheduling.TIME_SELECTION',
    abandon_confirm: 'scheduling.CONFIRMATION',
  };
  let turns = 0;
  return (state, last, r) => {
    turns++;
    if (turns === 1)
      return { kind: 'text', text: r.pick(['Oi', 'Olá', 'Bom dia', 'Boa tarde', 'oi, tudo bem?']) };
    if (turns > 12) return null;
    switch (kind) {
      case 'faq':
        if (state === 'MAIN_MENU') return byTitle(last, /dúvidas/i);
        if (state === 'faq.TOPIC_LIST') return choose(last, r, /Outra pergunta/);
        return null;
      case 'faq_unanswered':
        if (state === 'MAIN_MENU') return byTitle(last, /dúvidas/i);
        if (state === 'faq.TOPIC_LIST') return byTitle(last, /Outra pergunta/);
        if (state === 'faq.FREE_TEXT')
          return {
            kind: 'text',
            text: r.pick([
              'Vocês fazem exame de sangue?',
              'Tem estacionamento gratuito?',
              'Atendem criança?',
            ]),
          };
        if (state === 'faq.NO_MATCH') return byTitle(last, /atendente/i);
        return null;
      case 'handoff':
        if (state === 'MAIN_MENU') return byTitle(last, /atendente/i);
        return null;
      case 'invalid_handoff':
        if (state === 'MAIN_MENU' && turns <= 4)
          return {
            kind: 'text',
            text: r.pick(['quanto tempo demora o resultado', 'hmm', 'preciso remarcar']),
          };
        return byTitle(last, /atendente/i);
      default: {
        if (stopAt[kind] === state) return null;
        if (state === 'MAIN_MENU')
          return (
            byTitle(last, new RegExp(info.vocabulary.appointment, 'i')) ?? byTitle(last, /agendar/i)
          );
        if (state === 'scheduling.CUSTOMER_NAME') return { kind: 'text', text: contactName };
        if (state === 'scheduling.CONFIRMATION') return byTitle(last, /Confirmar/);
        if (state === 'scheduling.COMPLETED')
          return r.next() < 0.5 ? byTitle(last, /Encerrar/) : null;
        if (state === 'scheduling.TIME_SELECTION') return choose(last, r, /Ver mais/);
        if (state === 'scheduling.DATE_SELECTION') {
          // Prefere dias mais à frente, para haver agendamentos futuros no painel.
          const days = optionsOf(last);
          const o = days[r.int(Math.max(0, days.length - 6), days.length - 1)];
          return o ? { kind: 'option', optionId: o.id, title: o.title } : null;
        }
        return choose(last, r);
      }
    }
  };
}

interface DemoOptions {
  now?: Date;
  /** Número de conversas; o padrão segue o ramo (25 na clínica, 10 nos demais). */
  conversations?: number;
  seed?: number;
}

/**
 * Recria o histórico de demonstração da empresa. Apaga antes os dados transacionais.
 * Retorna quantos registros foram criados.
 */
export async function resetDemoData(tx: Tx, tenantId: string, options: DemoOptions = {}) {
  const now = options.now ?? new Date();
  const r = rng(options.seed ?? 20261210);
  await clearTenantActivity(tx, tenantId);
  const tenant = await tx.tenant.findUniqueOrThrow({ where: { id: tenantId } });
  // O psicólogo não usa o bot: a demonstração é agenda, séries e financeiro.
  if (tenant.businessType === 'PSYCHOLOGIST') return resetPsychologistDemo(tx, tenantId, now);
  const L = await load(tx, tenantId);
  const mix = tenant.businessType === 'CLINIC' ? MIX_CLINIC : MIX_SMALL;
  const total = options.conversations ?? mix.length;

  const services = (
    await tx.service.findMany({ where: { tenantId, active: true }, orderBy: { sortOrder: 'asc' } })
  ).map((s) => ({
    id: s.id,
    name: s.name,
    description: s.description,
    durationMinutes: s.durationMinutes,
    price: s.price?.toFixed(2) ?? null,
  }));
  const faq = (
    await tx.faqEntry.findMany({ where: { tenantId, active: true }, orderBy: { sortOrder: 'asc' } })
  ).map((f) => ({
    id: f.id,
    title: f.title,
    answer: f.answer,
    keywords: f.keywords,
    source: f.source,
  }));
  const busy: BusyInterval[] = [];

  // Contatos: cerca de 60% das conversas, então alguns voltam mais de uma vez.
  const contactCount = Math.max(3, Math.round(total * 0.6));
  const contacts: { id: string; name: string; phone: string; known: boolean }[] = [];
  for (let i = 0; i < contactCount; i++) {
    const name = `${r.pick(FIRST)} ${r.pick(LAST)}`;
    const phone = `+55119${String(10000000 + i * 7919 + r.int(0, 999)).slice(0, 8)}`;
    const known = r.next() < 0.3;
    const c = await tx.contact.create({ data: { tenantId, phone, name: known ? name : null } });
    contacts.push({ id: c.id, name, phone, known });
  }
  const openByContact = new Map<string, string>();
  const counts = { conversations: 0, messages: 0, appointments: 0 };

  // Do mais antigo ao mais recente, nos últimos 14 dias, em horário comercial.
  // As últimas conversas são de agora há pouco: aparecem abertas (com o bot ou aguardando humano).
  const recent: Kind[] =
    tenant.businessType === 'CLINIC'
      ? ['abandon_day', 'handoff', 'abandon_time', 'invalid_handoff']
      : ['handoff', 'abandon_time'];
  const kinds = Array.from({ length: total }, (_, i) =>
    i >= total - recent.length ? recent[i - (total - recent.length)]! : mix[i % mix.length]!,
  );
  const starts = Array.from({ length: total }, (_, i) => {
    if (i >= total - recent.length) {
      return new Date(now.getTime() - (total - i) * r.int(25, 45) * 60_000);
    }
    const daysAgo = Math.round(((total - 1 - i) / Math.max(1, total - 1)) * 13);
    const t = new Date(now.getTime() - daysAgo * 86_400_000);
    t.setUTCHours(11 + r.int(0, 9), r.int(0, 59), 0, 0); // 08:00–17:59 em UTC−3
    return t.getTime() > now.getTime() - 15 * 60_000
      ? new Date(now.getTime() - r.int(20, 90) * 60_000)
      : t;
  });

  for (let i = 0; i < total; i++) {
    const kind = kinds[i]!;
    const contact = contacts[i % contactCount]!;
    let clock = starts[i]!;
    const tick = () => (clock = new Date(clock.getTime() + r.int(15, 120) * 1000));

    const conversation = await tx.conversation.create({
      data: {
        tenantId,
        contactId: contact.id,
        channelAccountId: L.channelAccountId,
        createdAt: clock,
        lastMessageAt: clock,
      },
    });
    const execution = await tx.automationExecution.create({
      data: {
        tenantId,
        flowId: L.flowId,
        conversationId: conversation.id,
        currentStep: 'MAIN_MENU',
        context: {},
        startedAt: clock,
        expiresAt: clock,
      },
    });
    await tx.automationEvent.create({
      data: {
        tenantId,
        executionId: execution.id,
        conversationId: conversation.id,
        toStep: 'MAIN_MENU',
        reason: 'INPUT',
        createdAt: clock,
      },
    });

    let state = 'MAIN_MENU';
    let context: FlowContext = {};
    let last: OutboundContent | undefined;
    let contactName: string | null = contact.known ? contact.name : null;
    let closed = false;
    let human = false;
    const script = scriptFor(kind, L.info, contact.name);

    const save = async (data: {
      direction: 'INBOUND' | 'OUTBOUND';
      senderType: 'CONTACT' | 'BOT' | 'HUMAN' | 'SYSTEM';
      messageType: 'TEXT' | 'BUTTONS' | 'LIST' | 'OPTION_REPLY';
      content: string;
      payload?: object;
    }) => {
      await tx.message.create({
        data: {
          tenantId,
          conversationId: conversation.id,
          ...data,
          deliveryStatus: data.direction === 'INBOUND' ? 'DELIVERED' : 'SENT',
          createdAt: clock,
        },
      });
      counts.messages++;
    };

    for (;;) {
      const input = script(state, last, r);
      if (!input) break;
      tick();
      await save(
        input.kind === 'text'
          ? {
              direction: 'INBOUND',
              senderType: 'CONTACT',
              messageType: 'TEXT',
              content: input.text,
            }
          : {
              direction: 'INBOUND',
              senderType: 'CONTACT',
              messageType: 'OPTION_REPLY',
              content: input.title,
              payload: input,
            },
      );
      const turnTime = new Date(clock);
      const deps: EngineDeps = {
        catalog: { listServices: async () => services, listFaq: async () => faq },
        availability: {
          listDays: async (s, n) => availableDays(L.rules, s.durationMinutes, n, busy),
          listTimes: async (s, d, n) => slotsForDay(L.rules, d, s.durationMinutes, n, busy),
        },
        booking: {
          book: async ({ serviceId, startsAt, endsAt }) => {
            if (busy.some((b) => startsAt < b.end && b.start < endsAt))
              return { ok: false, reason: 'SLOT_TAKEN' };
            busy.push({ start: startsAt, end: endsAt });
            const past = endsAt < now;
            const status = past
              ? r.next() < 0.85
                ? 'COMPLETED'
                : 'NO_SHOW'
              : r.next() < 0.08
                ? 'CANCELLED'
                : 'CONFIRMED';
            const a = await tx.appointment.create({
              data: {
                tenantId,
                contactId: contact.id,
                serviceId,
                conversationId: conversation.id,
                source: 'BOT',
                scheduledAt: startsAt,
                endsAt,
                status,
                cancelledAt: status === 'CANCELLED' ? turnTime : null,
                createdAt: turnTime,
              },
            });
            counts.appointments++;
            return { ok: true, appointmentId: a.id };
          },
        },
      };
      const result = await step({
        state,
        context,
        input,
        now: turnTime,
        tenant: L.info,
        contact: { name: contactName },
        deps,
      });
      for (const action of result.actions) {
        if (action.type === 'SET_CONTACT_NAME') {
          contactName = action.name;
          await tx.contact.update({ where: { id: contact.id }, data: { name: action.name } });
        } else if (action.type === 'OUTCOME') {
          await tx.conversationOutcome.create({
            data: {
              tenantId,
              conversationId: conversation.id,
              executionId: execution.id,
              moduleKey: action.moduleKey,
              type: action.outcomeType,
              refId: action.refId && /^[0-9a-f-]{36}$/.test(action.refId) ? action.refId : null,
              createdAt: turnTime,
            },
          });
        } else if (action.type === 'HANDOFF') human = true;
        else if (action.type === 'CLOSE') closed = true;
      }
      if (result.state !== state) {
        await tx.automationEvent.create({
          data: {
            tenantId,
            executionId: execution.id,
            conversationId: conversation.id,
            fromStep: state,
            toStep: result.state,
            reason: human ? 'HANDOFF' : 'INPUT',
            createdAt: turnTime,
          },
        });
      }
      for (const reply of result.replies) {
        tick();
        await save({
          direction: 'OUTBOUND',
          senderType: 'BOT',
          messageType:
            reply.type === 'buttons' ? 'BUTTONS' : reply.type === 'list' ? 'LIST' : 'TEXT',
          content: outboundToPlainText(reply),
          payload: reply,
        });
      }
      state = result.state;
      context = result.context;
      last = result.replies.at(-1);
      if (isTerminal(state)) break;
    }

    // Transferidas antigas: um atendente respondeu e encerrou. As recentes ficam aguardando.
    const recent = now.getTime() - clock.getTime() < 2 * 86_400_000;
    if (human && !recent) {
      for (const text of HUMAN_REPLIES.slice(0, r.int(1, 3))) {
        tick();
        await save({
          direction: 'OUTBOUND',
          senderType: 'HUMAN',
          messageType: 'TEXT',
          content: text,
          payload: { type: 'text', text },
        });
      }
      closed = true;
    }
    // Uma conversa aberta por contato (índice parcial): a mais nova fica aberta e a anterior
    // é encerrada. Conversas antigas paradas no bot também são encerradas.
    const stale = now.getTime() - clock.getTime() > 6 * 3600_000;
    if (!closed && stale && !human) closed = true;
    if (!closed) {
      const previous = openByContact.get(contact.id);
      if (previous) {
        await tx.conversation.update({
          where: { id: previous },
          data: { status: 'CLOSED', closedAt: starts[i]!, mode: 'BOT' },
        });
      }
      openByContact.set(contact.id, conversation.id);
    }

    const expired =
      !isTerminal(state) && now.getTime() - clock.getTime() > L.inactivityMinutes * 60_000;
    await tx.automationExecution.update({
      where: { id: execution.id },
      data: {
        currentStep: state,
        context: context as object,
        status:
          isTerminal(state) || closed
            ? expired && !isTerminal(state)
              ? 'EXPIRED'
              : 'COMPLETED'
            : expired
              ? 'EXPIRED'
              : 'ACTIVE',
        expiresAt: new Date(clock.getTime() + L.inactivityMinutes * 60_000),
      },
    });
    if (closed) {
      tick();
      await save({
        direction: 'OUTBOUND',
        senderType: 'SYSTEM',
        messageType: 'TEXT',
        content: 'Conversa encerrada.',
        payload: { type: 'text', text: 'Conversa encerrada.' },
      });
    }
    await tx.conversation.update({
      where: { id: conversation.id },
      data: {
        lastMessageAt: clock,
        lastInboundAt: clock,
        status: closed ? 'CLOSED' : 'OPEN',
        closedAt: closed ? clock : null,
        mode: human && !closed ? 'HUMAN' : 'BOT',
        handedOffAt: human ? clock : null,
      },
    });
    counts.conversations++;
  }
  // Agendamentos feitos pela recepção nos próximos dias (origem ADMIN).
  const adminCount = tenant.businessType === 'CLINIC' ? 6 : 3;
  for (let k = 0; k < adminCount && services.length > 0; k++) {
    const service = r.pick(services);
    const days = availableDays(L.rules, service.durationMinutes, now, busy, 7);
    if (days.length === 0) break;
    const day = r.pick(days);
    const slots = slotsForDay(L.rules, day, service.durationMinutes, now, busy);
    const startsAt = r.pick(slots);
    const endsAt = new Date(startsAt.getTime() + service.durationMinutes * 60_000);
    busy.push({ start: startsAt, end: endsAt });
    const contact = contacts[k % contacts.length]!;
    await tx.appointment.create({
      data: {
        tenantId,
        contactId: contact.id,
        serviceId: service.id,
        source: 'ADMIN',
        scheduledAt: startsAt,
        endsAt,
        notes: 'Agendado pela recepção por telefone',
        createdAt: new Date(now.getTime() - r.int(1, 72) * 3600_000),
      },
    });
    if (!contact.known) {
      await tx.contact.update({ where: { id: contact.id }, data: { name: contact.name } });
    }
    counts.appointments++;
  }
  return { contacts: contacts.length, ...counts };
}
