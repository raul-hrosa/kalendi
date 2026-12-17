import { z } from 'zod';
import { personNameSchema } from '../person.js';
import {
  cursorQuerySchema,
  isoDateTimeSchema,
  moneyAmountSchema,
  pageSchema,
  paymentRuleSchema,
  phoneSchema,
} from './common.js';
import { appointmentModalitySchema } from './appointments.js';
import {
  contactAppointmentSchema,
  conversationModeSchema,
  conversationStatusSchema,
} from './conversations.js';

/** `search` procura no nome, telefone e e-mail. Ordem: mais recentes primeiro. */
export const listContactsQuerySchema = cursorQuerySchema.extend({
  search: z.string().trim().max(100).optional(),
});
export type ListContactsQuery = z.infer<typeof listContactsQuerySchema>;

export const contactSchema = z.object({
  id: z.uuid(),
  name: z.string().nullable(),
  phone: z.string(),
  email: z.string().nullable(),
  /** Sobrepõe a regra padrão da empresa; nulo = usar o padrão. */
  paymentRule: paymentRuleSchema.nullable(),
  /** Valor combinado com o paciente; nulo = vale o valor do serviço. */
  sessionPrice: z.number().nullable(),
  createdAt: isoDateTimeSchema,
  updatedAt: isoDateTimeSchema,
});
export type ContactView = z.infer<typeof contactSchema>;

export const contactListItemSchema = contactSchema.extend({
  conversationCount: z.number().int(),
  appointmentCount: z.number().int(),
  /** Próxima sessão confirmada (a partir de agora). */
  nextSessionAt: isoDateTimeSchema.nullable(),
  completedCount: z.number().int(),
  /** Sessões realizadas ainda não pagas, em centavos (preço do serviço). */
  receivable: z.object({ cents: z.number().int(), count: z.number().int() }),
  /** Série semanal ativa mais recente, ex.: "Segundas, 09:00 · presencial". */
  seriesLabel: z.string().nullable(),
});
export type ContactListItem = z.infer<typeof contactListItemSchema>;

export const contactPageSchema = pageSchema(contactListItemSchema);
export type ContactPage = z.infer<typeof contactPageSchema>;

export const contactConversationSchema = z.object({
  id: z.uuid(),
  status: conversationStatusSchema,
  mode: conversationModeSchema,
  lastMessageAt: isoDateTimeSchema,
  createdAt: isoDateTimeSchema,
});

/** Detalhe: conversas e agendamentos mais recentes primeiro (até 20 de cada). */
export const contactDetailSchema = contactSchema.extend({
  conversations: z.array(contactConversationSchema),
  appointments: z.array(contactAppointmentSchema),
});
export type ContactDetail = z.infer<typeof contactDetailSchema>;

/** Exportação dos dados de um paciente (LGPD): tudo o que o sistema guarda sobre ele. */
export const patientExportSchema = z.object({
  exportedAt: isoDateTimeSchema,
  contact: z.object({
    name: z.string().nullable(),
    phone: z.string(),
    email: z.string().nullable(),
    paymentRule: paymentRuleSchema.nullable(),
    sessionPrice: z.number().nullable(),
    createdAt: isoDateTimeSchema,
  }),
  appointments: z.array(
    z.object({
      id: z.uuid(),
      scheduledAt: isoDateTimeSchema,
      endsAt: isoDateTimeSchema,
      status: z.string(),
      modality: appointmentModalitySchema,
      paid: z.boolean(),
      price: z.number().nullable(),
      notes: z.string().nullable(),
      cancelReason: z.string().nullable(),
      meetUrl: z.string().nullable(),
    }),
  ),
  series: z.array(
    z.object({
      id: z.uuid(),
      weekday: z.number().int(),
      startTime: z.string(),
      modality: appointmentModalitySchema,
      startsOn: isoDateTimeSchema,
      sessionCount: z.number().int(),
      endedAt: isoDateTimeSchema.nullable(),
    }),
  ),
});
export type PatientExport = z.infer<typeof patientExportSchema>;

/** Apagar (anonimizar) um paciente: irreversível, exige confirmação explícita. */
export const eraseContactRequestSchema = z.object({ confirm: z.literal(true) });
export type EraseContactRequest = z.infer<typeof eraseContactRequestSchema>;
export const eraseContactResultSchema = z.object({
  erased: z.literal(true),
  cancelledSessions: z.number().int().nonnegative(),
});
export type EraseContactResult = z.infer<typeof eraseContactResultSchema>;

/** Cadastro de paciente pelo painel. O telefone identifica o paciente na empresa. */
export const createContactRequestSchema = z.object({
  name: personNameSchema(80, 'Informe o nome'),
  phone: phoneSchema,
  email: z.string().trim().toLowerCase().pipe(z.email('E-mail inválido')).optional(),
  paymentRule: paymentRuleSchema.optional(),
  sessionPrice: moneyAmountSchema.optional(),
});
export type CreateContactRequest = z.infer<typeof createContactRequestSchema>;

/** Nome e e-mail; `null` apaga. O telefone vem do canal e não muda. */
export const updateContactRequestSchema = z
  .object({
    name: personNameSchema(80, 'Informe o nome').nullable(),
    email: z.string().trim().toLowerCase().pipe(z.email('E-mail inválido')).nullable(),
    paymentRule: paymentRuleSchema.nullable(),
    /** Valor combinado com o paciente; `null` volta ao valor do serviço. */
    sessionPrice: moneyAmountSchema.nullable(),
  })
  .partial()
  .refine((v) => Object.keys(v).length > 0, 'Informe ao menos um campo');
export type UpdateContactRequest = z.infer<typeof updateContactRequestSchema>;
