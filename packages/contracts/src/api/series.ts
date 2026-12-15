import { z } from 'zod';
import { appointmentModalitySchema, appointmentSchema } from './appointments.js';
import { localDateSchema } from './common.js';

/**
 * Série semanal: o psicólogo escolhe dia da semana (1 = segunda ... 7 = domingo),
 * horário local e quantas sessões. Cada data vira uma sessão independente.
 */
export const createSeriesRequestSchema = z.object({
  contactId: z.uuid(),
  serviceId: z.uuid(),
  weekday: z.number().int().min(1).max(7),
  startTime: z.string().regex(/^([01]\d|2[0-3]):[0-5]\d$/, 'Use o formato HH:MM'),
  modality: appointmentModalitySchema.default('IN_PERSON'),
  count: z.number().int().min(1).max(52),
  /** Primeiro dia considerado (padrão: hoje, no fuso da empresa). */
  startsOn: localDateSchema.optional(),
});
export type CreateSeriesRequest = z.infer<typeof createSeriesRequestSchema>;

export const skippedReasonSchema = z.enum(['BUSY', 'OUTSIDE_HOURS', 'PAST']);

/** `seriesId` é nulo quando nenhuma data pôde ser criada (nada é gravado). */
export const seriesResultSchema = z.object({
  seriesId: z.uuid().nullable(),
  created: z.array(appointmentSchema),
  skipped: z.array(z.object({ date: localDateSchema, reason: skippedReasonSchema })),
});
export type SeriesResult = z.infer<typeof seriesResultSchema>;

export const endSeriesResultSchema = z.object({ cancelled: z.number().int().min(0) });
export type EndSeriesResult = z.infer<typeof endSeriesResultSchema>;
