import { z } from 'zod';
import { botMessagesSchema, businessHoursSchema, vocabularySchema } from '../tenant.js';
import { businessTypeSchema, tenantStatusSchema } from './auth.js';
import { isoDateTimeSchema, paymentRuleSchema } from './common.js';

/** Limites dos parâmetros de agenda e do fluxo (spec 3.2). */
export const SETTINGS_LIMITS = {
  slotIntervalMinutes: { min: 5, max: 240 },
  minLeadMinutes: { min: 0, max: 10_080 },
  bookingHorizonDays: { min: 1, max: 90 },
  inactivityTimeoutMinutes: { min: 5, max: 1_440 },
} as const;

const limit = (key: keyof typeof SETTINGS_LIMITS) =>
  z.number().int().min(SETTINGS_LIMITS[key].min).max(SETTINGS_LIMITS[key].max);

/** GET /settings: Tenant + TenantSettings. `messages` já vem completo (padrões aplicados). */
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
  inactivityTimeoutMinutes: z.number().int(),
  messages: botMessagesSchema,
  /** Regra de pagamento padrão dos pacientes (cada paciente pode sobrepor). */
  defaultPaymentRule: paymentRuleSchema,
  /** Link público de agendamento ligado ou desligado. */
  publicBookingEnabled: z.boolean(),
  /** Termos do ramo (somente leitura no painel; definidos pelo modelo e pela operação). */
  vocabulary: vocabularySchema,
  /** Simulador e código de acesso: somente leitura no painel (a operação configura). */
  simulatorEnabled: z.boolean(),
  simulatorAccessCodeRequired: z.boolean(),
  updatedAt: isoDateTimeSchema,
});
export type SettingsView = z.infer<typeof settingsSchema>;

/**
 * PATCH /settings: nome, horários, parâmetros da agenda e textos do bot (spec 7.7).
 * `messages` é parcial: só os textos enviados mudam.
 */
export const updateSettingsRequestSchema = z
  .object({
    name: z.string().trim().min(2).max(80),
    businessHours: businessHoursSchema,
    slotIntervalMinutes: limit('slotIntervalMinutes'),
    minLeadMinutes: limit('minLeadMinutes'),
    bookingHorizonDays: limit('bookingHorizonDays'),
    inactivityTimeoutMinutes: limit('inactivityTimeoutMinutes'),
    messages: botMessagesSchema.partial(),
    defaultPaymentRule: paymentRuleSchema,
    publicBookingEnabled: z.boolean(),
  })
  .partial()
  .strict()
  .refine((v) => Object.keys(v).length > 0, 'Informe ao menos um campo');
export type UpdateSettingsRequest = z.infer<typeof updateSettingsRequestSchema>;
