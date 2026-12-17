import { z } from 'zod';
import { businessHoursSchema } from '../tenant.js';
import { businessTypeSchema, tenantStatusSchema } from './auth.js';
import { isoDateTimeSchema, paymentRuleSchema } from './common.js';

/** Limites dos parâmetros de agenda (spec 3.2). */
export const SETTINGS_LIMITS = {
  slotIntervalMinutes: { min: 5, max: 240 },
  minLeadMinutes: { min: 0, max: 10_080 },
  bookingHorizonDays: { min: 1, max: 90 },
} as const;

const limit = (key: keyof typeof SETTINGS_LIMITS) =>
  z.number().int().min(SETTINGS_LIMITS[key].min).max(SETTINGS_LIMITS[key].max);

/** GET /settings: Tenant + TenantSettings. */
export const settingsSchema = z.object({
  tenant: z.object({
    id: z.uuid(),
    name: z.string(),
    slug: z.string(),
    businessType: businessTypeSchema,
    timezone: z.string(),
    status: tenantStatusSchema,
  }),
  businessHours: businessHoursSchema,
  slotIntervalMinutes: z.number().int(),
  minLeadMinutes: z.number().int(),
  bookingHorizonDays: z.number().int(),
  /** Regra de pagamento padrão dos pacientes (cada paciente pode sobrepor). */
  defaultPaymentRule: paymentRuleSchema,
  /** Link público de agendamento ligado ou desligado. */
  publicBookingEnabled: z.boolean(),
  updatedAt: isoDateTimeSchema,
});
export type SettingsView = z.infer<typeof settingsSchema>;

/** PATCH /settings: nome, horários e parâmetros da agenda (spec 7.7). */
export const updateSettingsRequestSchema = z
  .object({
    name: z.string().trim().min(2).max(80),
    businessHours: businessHoursSchema,
    slotIntervalMinutes: limit('slotIntervalMinutes'),
    minLeadMinutes: limit('minLeadMinutes'),
    bookingHorizonDays: limit('bookingHorizonDays'),
    defaultPaymentRule: paymentRuleSchema,
    publicBookingEnabled: z.boolean(),
  })
  .partial()
  .strict()
  .refine((v) => Object.keys(v).length > 0, 'Informe ao menos um campo');
export type UpdateSettingsRequest = z.infer<typeof updateSettingsRequestSchema>;
