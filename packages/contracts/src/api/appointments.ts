import { z } from 'zod';
import { personNameSchema } from '../person.js';
import {
  appointmentStatusSchema,
  contactRefSchema,
  isoDateTimeSchema,
  localDateSchema,
  moneyAmountSchema,
  phoneSchema,
  serviceRefSchema,
} from './common.js';

export const appointmentSourceSchema = z.enum(['BOT', 'ADMIN', 'PUBLIC_LINK']);
export const appointmentModalitySchema = z.enum(['IN_PERSON', 'ONLINE']);

/** Link de reunião online: só https (nunca javascript: nem texto solto). */
export const meetUrlSchema = z.url({ protocol: /^https$/ }).max(500);

export const appointmentSchema = z.object({
  id: z.uuid(),
  status: appointmentStatusSchema,
  source: appointmentSourceSchema,
  scheduledAt: isoDateTimeSchema,
  endsAt: isoDateTimeSchema,
  notes: z.string().nullable(),
  cancelledAt: isoDateTimeSchema.nullable(),
  conversationId: z.uuid().nullable(),
  modality: appointmentModalitySchema,
  meetUrl: z.string().nullable(),
  /** O link foi criado pelo Google Agenda (e não colado à mão). */
  meetAuto: z.boolean(),
  paid: z.boolean(),
  /** Valor efetivo da sessão: o da sessão, senão o do paciente, senão o do serviço. Nulo se nenhum tem valor. */
  price: z.number().nullable(),
  /** De onde vem `price`. */
  priceSource: z.enum(['SESSION', 'PATIENT', 'SERVICE']).nullable(),
  cancelReason: z.string().nullable(),
  seriesId: z.uuid().nullable(),
  contact: contactRefSchema,
  service: serviceRefSchema,
  createdAt: isoDateTimeSchema,
  updatedAt: isoDateTimeSchema,
});
export type AppointmentView = z.infer<typeof appointmentSchema>;

/** Data local (YYYY-MM-DD, no fuso da empresa) ou data e hora ISO. */
const boundSchema = z.union([localDateSchema, isoDateTimeSchema]);

/**
 * Lista por período (spec 7.6), em ordem de horário.
 * `from`: padrão hoje (início do dia local). `to`: padrão `from` + 30 dias; uma data
 * local inclui o dia inteiro. `status` aceita vários, separados por vírgula.
 */
export const listAppointmentsQuerySchema = z.object({
  from: boundSchema.optional(),
  to: boundSchema.optional(),
  status: z
    .string()
    .optional()
    .transform((v) => (v ? v.split(',').map((s) => s.trim()) : undefined))
    .pipe(z.array(appointmentStatusSchema).optional()),
  paid: z
    .enum(['true', 'false'])
    .optional()
    .transform((v) => (v === undefined ? undefined : v === 'true')),
  limit: z.coerce.number().int().min(1).max(500).default(200),
});
export type ListAppointmentsQuery = z.input<typeof listAppointmentsQuerySchema>;

export const appointmentListSchema = z.object({ items: z.array(appointmentSchema) });
export type AppointmentList = z.infer<typeof appointmentListSchema>;

/**
 * Criação manual (source ADMIN). Informe `contactId` (contato existente) ou `contact`
 * (procura pelo telefone e cria se não existir). `startsAt` precisa ser um horário da
 * grade (expediente + intervalo), no futuro e sem conflito (senão 409 SLOT_UNAVAILABLE).
 */
export const createAppointmentRequestSchema = z
  .object({
    serviceId: z.uuid(),
    startsAt: isoDateTimeSchema,
    contactId: z.uuid().optional(),
    contact: z
      .object({ name: personNameSchema(80, 'Informe o nome'), phone: phoneSchema })
      .optional(),
    notes: z.string().trim().max(1000).optional(),
    modality: appointmentModalitySchema.default('IN_PERSON'),
  })
  .refine((v) => (v.contactId ? !v.contact : !!v.contact), {
    message: 'Informe contactId ou contact (só um dos dois)',
    path: ['contactId'],
  });
export type CreateAppointmentRequest = z.infer<typeof createAppointmentRequestSchema>;

/** Marca como realizado, não compareceu ou volta a confirmado; edita observações, pagamento e valor. */
export const updateAppointmentRequestSchema = z
  .object({
    status: z.enum(['CONFIRMED', 'COMPLETED', 'NO_SHOW']),
    notes: z.string().trim().max(1000).nullable(),
    paid: z.boolean(),
    modality: appointmentModalitySchema,
    meetUrl: meetUrlSchema.nullable(),
    /** Valor só desta sessão; `null` volta ao do paciente ou do serviço. */
    price: moneyAmountSchema.nullable(),
  })
  .partial()
  .refine((v) => Object.keys(v).length > 0, 'Informe ao menos um campo');
export type UpdateAppointmentRequest = z.infer<typeof updateAppointmentRequestSchema>;

/** Remarca uma única sessão (a série e as outras datas não mudam). */
export const rescheduleAppointmentRequestSchema = z.object({ startsAt: isoDateTimeSchema });
export type RescheduleAppointmentRequest = z.infer<typeof rescheduleAppointmentRequestSchema>;

export const cancelAppointmentRequestSchema = z
  .object({ reason: z.string().trim().max(500).optional() })
  .default({});
export type CancelAppointmentRequest = z.input<typeof cancelAppointmentRequestSchema>;

export const availabilityQuerySchema = z.object({
  serviceId: z.uuid(),
  date: localDateSchema,
});
export type AvailabilityQuery = z.infer<typeof availabilityQuerySchema>;

export const availabilitySlotSchema = z.object({
  startsAt: isoDateTimeSchema,
  /** Horário local de início (HH:MM). */
  time: z.string(),
});

/** Horários livres no dia (spec 6), no fuso da empresa. */
export const availabilitySchema = z.object({
  serviceId: z.uuid(),
  date: localDateSchema,
  timezone: z.string(),
  slots: z.array(availabilitySlotSchema),
});
export type Availability = z.infer<typeof availabilitySchema>;

export const availableDatesQuerySchema = z.object({ serviceId: z.uuid() });
export type AvailableDatesQuery = z.infer<typeof availableDatesQuerySchema>;

/** Dias locais com pelo menos um horário livre, de hoje até o horizonte da agenda. */
export const availableDatesSchema = z.object({
  serviceId: z.uuid(),
  timezone: z.string(),
  dates: z.array(localDateSchema),
});
export type AvailableDates = z.infer<typeof availableDatesSchema>;
