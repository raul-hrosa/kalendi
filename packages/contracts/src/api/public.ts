import { z } from 'zod';
import { personNameSchema } from '../person.js';
import { appointmentModalitySchema, meetUrlSchema } from './appointments.js';
import { isoDateTimeSchema, phoneSchema } from './common.js';

/** Dados que o link público mostra: nada de pacientes, só o necessário para escolher um horário. */
export const publicProfileSchema = z.object({
  name: z.string(),
  slug: z.string(),
  timezone: z.string(),
  horizonDays: z.number().int(),
  services: z.array(
    z.object({ id: z.uuid(), name: z.string(), durationMinutes: z.number().int() }),
  ),
});
export type PublicProfile = z.infer<typeof publicProfileSchema>;

/**
 * Pedido de sessão pelo link público. Sem motivo nem texto livre.
 * `website` é o campo isca: pessoas não o veem; robôs o preenchem.
 */
export const publicBookingRequestSchema = z.object({
  serviceId: z.uuid(),
  startsAt: isoDateTimeSchema,
  modality: appointmentModalitySchema,
  name: personNameSchema(120, 'Informe seu nome'),
  phone: phoneSchema,
  email: z.string().trim().toLowerCase().pipe(z.email()),
  website: z.string().max(200).optional(),
});
export type PublicBookingRequest = z.infer<typeof publicBookingRequestSchema>;

/** Resposta igual exista ou não um paciente com aquele telefone ou e-mail. */
export const publicOkSchema = z.object({ ok: z.literal(true) });

export const publicAccessRequestSchema = z.object({
  email: z.string().trim().toLowerCase().pipe(z.email()),
});
export type PublicAccessRequest = z.infer<typeof publicAccessRequestSchema>;

export const patientExchangeSchema = z.object({ token: z.string().min(20).max(100) });
export type PatientExchange = z.infer<typeof patientExchangeSchema>;

/** Depois da troca, a página sabe de qual psicólogo é a área que abriu. */
export const patientExchangeResultSchema = z.object({ ok: z.literal(true), slug: z.string() });
export type PatientExchangeResult = z.infer<typeof patientExchangeResultSchema>;

/** Área do paciente: só leitura, só as próximas sessões com aquele psicólogo. */
export const patientSessionsSchema = z.object({
  psychologist: z.object({ name: z.string(), slug: z.string() }),
  timezone: z.string(),
  upcoming: z.array(
    z.object({
      id: z.uuid(),
      startsAt: isoDateTimeSchema,
      endsAt: isoDateTimeSchema,
      modality: appointmentModalitySchema,
      status: z.enum(['PENDING', 'CONFIRMED']),
      meetUrl: z.string().nullable(),
      recurring: z.boolean(),
    }),
  ),
});
export type PatientSessions = z.infer<typeof patientSessionsSchema>;

/** Aprovar um pedido; para sessão online, o psicólogo pode já informar o link do Meet. */
export const approveAppointmentRequestSchema = z.object({ meetUrl: meetUrlSchema.optional() });
export type ApproveAppointmentRequest = z.infer<typeof approveAppointmentRequestSchema>;
