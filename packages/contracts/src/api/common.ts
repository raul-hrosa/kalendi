import { z } from 'zod';

/** Data e hora em ISO 8601 (ex.: 2026-12-11T13:30:00.000Z). */
export const isoDateTimeSchema = z.iso.datetime({ offset: true });
/** Data local da empresa, no fuso do tenant (ex.: 2026-12-11). */
export const localDateSchema = z.iso.date();
/** Mês no formato YYYY-MM (ex.: 2026-12). */
export const periodMonthSchema = z
  .string()
  .regex(/^\d{4}-(0[1-9]|1[0-2])$/, 'Use o formato YYYY-MM');

/** Paginação por cursor: `nextCursor` nulo indica a última página. */
export const cursorQuerySchema = z.object({
  cursor: z.uuid().optional(),
  limit: z.coerce.number().int().min(1).max(100).default(30),
});

export function pageSchema<T extends z.ZodType>(item: T) {
  return z.object({ items: z.array(item), nextCursor: z.string().nullable() });
}

/** Usuário resumido (atendente que assumiu, autor de mensagem). */
export const userRefSchema = z.object({ id: z.uuid(), name: z.string() });
export type UserRef = z.infer<typeof userRefSchema>;

export const contactRefSchema = z.object({
  id: z.uuid(),
  name: z.string().nullable(),
  phone: z.string(),
});
export type ContactRef = z.infer<typeof contactRefSchema>;

export const serviceRefSchema = z.object({
  id: z.uuid(),
  name: z.string(),
  durationMinutes: z.number().int(),
});
export type ServiceRef = z.infer<typeof serviceRefSchema>;

/** Telefone em E.164 (ex.: +5511999990001). */
/** Quando a sessão realizada passa a contar como paga. */
/** Valor em reais (ex.: 150.5), com duas casas. Nunca negativo. */
export const moneyAmountSchema = z
  .number()
  .min(0)
  .max(99_999_999)
  .transform((v) => Math.round(v * 100) / 100);

export const paymentRuleSchema = z.enum(['PAY_AT_SESSION', 'PAY_LATER']);
export type PaymentRule = z.infer<typeof paymentRuleSchema>;

export const phoneSchema = z
  .string()
  .trim()
  .regex(/^\+[1-9]\d{7,14}$/, 'Use o formato internacional, ex.: +5511999990001');

export const appointmentStatusSchema = z.enum([
  'CONFIRMED',
  'CANCELLED',
  'COMPLETED',
  'NO_SHOW',
  'PENDING',
  'DECLINED',
  'EXPIRED',
]);
export type AppointmentStatus = z.infer<typeof appointmentStatusSchema>;

export const okSchema = z.object({ ok: z.literal(true) });
