import type {
  AppointmentView,
  ContactAppointment,
  ConversationListItem,
  ConversationState,
  ExecutionSummary,
  MessageView,
  ServiceView,
} from '@rhrosa/contracts';
import type { Prisma } from '@rhrosa/database';

/**
 * Conversão das linhas do Prisma para os contratos de resposta (@rhrosa/contracts).
 * Datas saem em ISO; BigInt e Decimal viram texto e número.
 */

export const iso = (d: Date) => d.toISOString();
export const isoOrNull = (d: Date | null | undefined) => (d ? d.toISOString() : null);

const userRef = { select: { id: true, name: true } } as const;

// ───────────── Mensagens ─────────────

export const messageInclude = { senderUser: userRef } satisfies Prisma.MessageInclude;
type MessageRow = Prisma.MessageGetPayload<{ include: typeof messageInclude }>;

export function toMessage(m: MessageRow): MessageView {
  return {
    id: m.id,
    seq: m.seq.toString(),
    direction: m.direction,
    senderType: m.senderType,
    senderUser: m.senderUser,
    messageType: m.messageType,
    content: m.content,
    payload: m.payload ?? null,
    deliveryStatus: m.deliveryStatus,
    createdAt: iso(m.createdAt),
  };
}

// ───────────── Execuções ─────────────

type ExecutionRow = Prisma.AutomationExecutionGetPayload<object>;

export function toExecutionSummary(e: ExecutionRow): ExecutionSummary {
  return {
    id: e.id,
    currentStep: e.currentStep,
    status: e.status,
    startedAt: iso(e.startedAt),
    updatedAt: iso(e.updatedAt),
    expiresAt: iso(e.expiresAt),
  };
}

// ───────────── Conversas ─────────────

export const conversationInclude = {
  contact: true,
  assignedUser: userRef,
  channelAccount: { select: { channelType: true } },
  messages: {
    orderBy: { seq: 'desc' },
    take: 1,
    select: { content: true, senderType: true, createdAt: true },
  },
  executions: { orderBy: { startedAt: 'desc' }, take: 1 },
} satisfies Prisma.ConversationInclude;
export type ConversationRow = Prisma.ConversationGetPayload<{
  include: typeof conversationInclude;
}>;

export function toConversationListItem(c: ConversationRow): ConversationListItem {
  const last = c.messages[0];
  const execution = c.executions[0];
  return {
    id: c.id,
    status: c.status,
    mode: c.mode,
    channelType: c.channelAccount.channelType,
    contact: { id: c.contact.id, name: c.contact.name, phone: c.contact.phone },
    assignedUser: c.assignedUser,
    lastMessage: last
      ? { content: last.content, senderType: last.senderType, createdAt: iso(last.createdAt) }
      : null,
    lastMessageAt: iso(c.lastMessageAt),
    handedOffAt: isoOrNull(c.handedOffAt),
    closedAt: isoOrNull(c.closedAt),
    createdAt: iso(c.createdAt),
    execution: execution ? toExecutionSummary(execution) : null,
  };
}

export const conversationStateInclude = {
  assignedUser: userRef,
} satisfies Prisma.ConversationInclude;
type ConversationStateRow = Prisma.ConversationGetPayload<{
  include: typeof conversationStateInclude;
}>;

export function toConversationState(c: ConversationStateRow): ConversationState {
  return {
    id: c.id,
    status: c.status,
    mode: c.mode,
    assignedUser: c.assignedUser,
    handedOffAt: isoOrNull(c.handedOffAt),
    closedAt: isoOrNull(c.closedAt),
  };
}

// ───────────── Serviços e agendamentos ─────────────

type ServiceRow = Prisma.ServiceGetPayload<object>;

export function toService(s: ServiceRow): ServiceView {
  return {
    id: s.id,
    name: s.name,
    description: s.description,
    durationMinutes: s.durationMinutes,
    price: s.price === null ? null : s.price.toNumber(),
    active: s.active,
    sortOrder: s.sortOrder,
    createdAt: iso(s.createdAt),
    updatedAt: iso(s.updatedAt),
  };
}

const serviceRef = { select: { id: true, name: true, durationMinutes: true } } as const;

export const contactAppointmentInclude = {
  service: serviceRef,
} satisfies Prisma.AppointmentInclude;
type ContactAppointmentRow = Prisma.AppointmentGetPayload<{
  include: typeof contactAppointmentInclude;
}>;

export function toContactAppointment(a: ContactAppointmentRow): ContactAppointment {
  return {
    id: a.id,
    scheduledAt: iso(a.scheduledAt),
    endsAt: iso(a.endsAt),
    status: a.status,
    source: a.source,
    service: a.service,
  };
}

export const appointmentInclude = {
  service: serviceRef,
  contact: { select: { id: true, name: true, phone: true } },
} satisfies Prisma.AppointmentInclude;
export type AppointmentRow = Prisma.AppointmentGetPayload<{ include: typeof appointmentInclude }>;

export function toAppointment(a: AppointmentRow): AppointmentView {
  return {
    id: a.id,
    status: a.status,
    source: a.source,
    scheduledAt: iso(a.scheduledAt),
    endsAt: iso(a.endsAt),
    notes: a.notes,
    cancelledAt: isoOrNull(a.cancelledAt),
    conversationId: a.conversationId,
    modality: a.modality,
    meetUrl: a.meetUrl,
    meetAuto: a.googleEventId !== null,
    paid: a.paid,
    cancelReason: a.cancelReason,
    seriesId: a.seriesId,
    contact: a.contact,
    service: a.service,
    createdAt: iso(a.createdAt),
    updatedAt: iso(a.updatedAt),
  };
}

/** Próxima página: busca `limit + 1` e devolve o id do último item mostrado como cursor. */
export function paginate<T extends { id: string }>(rows: T[], limit: number) {
  const hasMore = rows.length > limit;
  const page = hasMore ? rows.slice(0, limit) : rows;
  return { page, nextCursor: hasMore ? page[page.length - 1]!.id : null };
}
