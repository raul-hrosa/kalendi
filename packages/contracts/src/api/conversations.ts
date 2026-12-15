import { z } from 'zod';
import {
  appointmentStatusSchema,
  contactRefSchema,
  cursorQuerySchema,
  isoDateTimeSchema,
  pageSchema,
  serviceRefSchema,
  userRefSchema,
} from './common.js';
import { appointmentSourceSchema } from './appointments.js';

export const conversationStatusSchema = z.enum(['OPEN', 'CLOSED']);
export const conversationModeSchema = z.enum(['BOT', 'HUMAN']);
export type ConversationStatus = z.infer<typeof conversationStatusSchema>;
export type ConversationMode = z.infer<typeof conversationModeSchema>;

export const executionStatusSchema = z.enum([
  'ACTIVE',
  'COMPLETED',
  'EXPIRED',
  'CANCELLED',
  'FAILED',
]);

/** Estado do fluxo na conversa (execução mais recente). */
export const executionSummarySchema = z.object({
  id: z.uuid(),
  /** Etapa com prefixo do módulo, ex.: `scheduling.TIME_SELECTION` (spec 5.0). */
  currentStep: z.string(),
  status: executionStatusSchema,
  startedAt: isoDateTimeSchema,
  updatedAt: isoDateTimeSchema,
  expiresAt: isoDateTimeSchema,
});
export type ExecutionSummary = z.infer<typeof executionSummarySchema>;

export const messageSchema = z.object({
  id: z.uuid(),
  /** Ordem total das mensagens (BigInt serializado como texto). */
  seq: z.string(),
  direction: z.enum(['INBOUND', 'OUTBOUND']),
  senderType: z.enum(['CONTACT', 'BOT', 'HUMAN', 'SYSTEM']),
  /** Atendente que enviou (HUMAN) ou que causou o evento (SYSTEM). */
  senderUser: userRefSchema.nullable(),
  messageType: z.enum(['TEXT', 'BUTTONS', 'LIST', 'OPTION_REPLY', 'MEDIA']),
  /** Texto legível. */
  content: z.string(),
  /** Estrutura original: OutboundContent (botões, lista) ou a opção escolhida. */
  payload: z.unknown().nullable(),
  deliveryStatus: z.enum(['PENDING', 'SENT', 'DELIVERED', 'READ', 'FAILED']),
  createdAt: isoDateTimeSchema,
});
export type MessageView = z.infer<typeof messageSchema>;

export const lastMessageSchema = z.object({
  content: z.string(),
  senderType: messageSchema.shape.senderType,
  createdAt: isoDateTimeSchema,
});

export const conversationListItemSchema = z.object({
  id: z.uuid(),
  status: conversationStatusSchema,
  mode: conversationModeSchema,
  channelType: z.enum(['SIMULATOR', 'WHATSAPP_CLOUD']),
  contact: contactRefSchema,
  assignedUser: userRefSchema.nullable(),
  lastMessage: lastMessageSchema.nullable(),
  lastMessageAt: isoDateTimeSchema,
  handedOffAt: isoDateTimeSchema.nullable(),
  closedAt: isoDateTimeSchema.nullable(),
  createdAt: isoDateTimeSchema,
  execution: executionSummarySchema.nullable(),
});
export type ConversationListItem = z.infer<typeof conversationListItemSchema>;

/**
 * Filtros da lista (spec 8.1): Todas = sem filtro; Bot = status OPEN + mode BOT;
 * Aguardando humano = status OPEN + mode HUMAN; Encerradas = status CLOSED.
 * Ordem: última mensagem mais recente primeiro.
 */
export const listConversationsQuerySchema = cursorQuerySchema.extend({
  status: conversationStatusSchema.optional(),
  mode: conversationModeSchema.optional(),
});
export type ListConversationsQuery = z.infer<typeof listConversationsQuerySchema>;

export const conversationPageSchema = pageSchema(conversationListItemSchema);
export type ConversationPage = z.infer<typeof conversationPageSchema>;

export const contactAppointmentSchema = z.object({
  id: z.uuid(),
  scheduledAt: isoDateTimeSchema,
  endsAt: isoDateTimeSchema,
  status: appointmentStatusSchema,
  source: appointmentSourceSchema,
  service: serviceRefSchema,
});
export type ContactAppointment = z.infer<typeof contactAppointmentSchema>;

export const conversationDetailSchema = conversationListItemSchema.extend({
  contact: contactRefSchema.extend({ email: z.string().nullable() }),
  lastInboundAt: isoDateTimeSchema.nullable(),
  /**
   * WhatsApp: fim da janela de 24h para texto livre (nulo em canais sem janela).
   * Depois dele, enviar responde 409 WINDOW_CLOSED.
   */
  replyWindowEndsAt: isoDateTimeSchema.nullable(),
  /** Agendamentos do contato, mais recentes primeiro (até 10). */
  appointments: z.array(contactAppointmentSchema),
});
export type ConversationDetail = z.infer<typeof conversationDetailSchema>;

/** `after`: id da última mensagem que o painel já tem; devolve só as posteriores (polling). */
export const listMessagesQuerySchema = z.object({
  after: z.uuid().optional(),
  limit: z.coerce.number().int().min(1).max(500).default(200),
});
export type ListMessagesQuery = z.infer<typeof listMessagesQuerySchema>;

/** Mensagens em ordem crescente. Sem `after`, as últimas `limit` mensagens. */
export const messageListSchema = z.object({ items: z.array(messageSchema) });
export type MessageList = z.infer<typeof messageListSchema>;

export const sendMessageRequestSchema = z.object({
  text: z.string().trim().min(1, 'Escreva a mensagem').max(1024),
});
export type SendMessageRequest = z.infer<typeof sendMessageRequestSchema>;

/** Estado da conversa depois de uma ação (assumir, devolver, encerrar, enviar). */
export const conversationStateSchema = z.object({
  id: z.uuid(),
  status: conversationStatusSchema,
  mode: conversationModeSchema,
  assignedUser: userRefSchema.nullable(),
  handedOffAt: isoDateTimeSchema.nullable(),
  closedAt: isoDateTimeSchema.nullable(),
});
export type ConversationState = z.infer<typeof conversationStateSchema>;

export const sendMessageResponseSchema = z.object({
  message: messageSchema,
  conversation: conversationStateSchema,
});
export type SendMessageResponse = z.infer<typeof sendMessageResponseSchema>;

/** HUMAN: o atendente assume. BOT: devolve ao bot, que reenvia o menu (spec 5.5). */
export const setModeRequestSchema = z.object({ mode: conversationModeSchema });
export type SetModeRequest = z.infer<typeof setModeRequestSchema>;

/** Contadores leves para o selo da barra lateral (polling). */
export const conversationSummarySchema = z.object({
  open: z.number().int(),
  waitingHuman: z.number().int(),
});
export type ConversationSummary = z.infer<typeof conversationSummarySchema>;
