import { z } from 'zod';
import { outboundContentSchema } from './channel.js';

/**
 * Simulador público de WhatsApp (docs/spec.md, 4.4 e 7.2).
 * Schemas de requisição e resposta, usados pela API e pela tela web.
 */

/** GET /simulator/:tenantSlug — dados públicos da empresa. */
export const simulatorInfoSchema = z.object({
  name: z.string(),
  businessType: z.enum(['CLINIC', 'SALON', 'PSYCHOLOGIST', 'OTHER']),
  requiresAccessCode: z.boolean(),
});
export type SimulatorInfo = z.infer<typeof simulatorInfoSchema>;

/** POST /simulator/:tenantSlug/sessions */
export const createSimulatorSessionSchema = z.object({
  name: z.string().trim().min(1, 'Informe seu nome').max(80),
  /** Telefone fictício. Vazio ou ausente: a API gera um aleatório. */
  phone: z.string().trim().max(30).optional(),
  accessCode: z.string().max(100).optional(),
});
export type CreateSimulatorSession = z.infer<typeof createSimulatorSessionSchema>;

export const simulatorSessionSchema = z.object({
  sessionToken: z.string(),
  /** Conversa já aberta para este contato, se houver. */
  conversationId: z.string().nullable(),
  contact: z.object({ name: z.string(), phone: z.string() }),
});
export type SimulatorSession = z.infer<typeof simulatorSessionSchema>;

/** POST /simulator/session/messages → 202 */
export const simulatorSendResultSchema = z.object({ messageId: z.string().nullable() });
export type SimulatorSendResult = z.infer<typeof simulatorSendResultSchema>;

/** GET /simulator/session/messages?after=<id da última mensagem> */
export const simulatorMessagesQuerySchema = z.object({
  after: z.uuid().optional(),
});

export const simulatorMessageSchema = z.object({
  id: z.string(),
  /** Ordem total das mensagens; o cliente ordena por ela. */
  seq: z.number().int(),
  direction: z.enum(['INBOUND', 'OUTBOUND']),
  senderType: z.enum(['CONTACT', 'BOT', 'HUMAN', 'SYSTEM']),
  /** Conteúdo estruturado das mensagens da empresa, ou o texto plano. */
  content: z.union([outboundContentSchema, z.string()]),
  createdAt: z.string(),
});
export type SimulatorMessage = z.infer<typeof simulatorMessageSchema>;

export const simulatorConversationSchema = z.object({
  id: z.string(),
  status: z.enum(['OPEN', 'CLOSED']),
  mode: z.enum(['BOT', 'HUMAN']),
});
export type SimulatorConversation = z.infer<typeof simulatorConversationSchema>;

export const simulatorMessagesSchema = z.object({
  /** Conversa aberta do contato, ou a última encerrada. Nula antes da primeira mensagem. */
  conversation: simulatorConversationSchema.nullable(),
  messages: z.array(simulatorMessageSchema),
});
export type SimulatorMessages = z.infer<typeof simulatorMessagesSchema>;
