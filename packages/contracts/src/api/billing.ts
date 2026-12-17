import { z } from 'zod';
import { isoDateTimeSchema } from './common.js';

export const planKeySchema = z.enum(['BASIC', 'COMPLETE']);
export type PlanKey = z.infer<typeof planKeySchema>;

export const subscriptionStatusSchema = z.enum(['TRIAL', 'ACTIVE', 'PAST_DUE', 'CANCELLED']);
export type SubscriptionStatus = z.infer<typeof subscriptionStatusSchema>;

/** Dias de teste grátis no cadastro. */
export const TRIAL_DAYS = 14;

/**
 * Planos do psicólogo. `planKind` é o valor gravado em TenantPlan; `includedMessages` é a
 * franquia de mensagens (o básico não inclui mensagens).
 */
export const PSYCHOLOGIST_PLANS = {
  BASIC: { label: 'Básico', monthlyPriceCents: 1990, planKind: 'ESSENTIAL', includedMessages: 0 },
  COMPLETE: {
    label: 'Completo',
    monthlyPriceCents: 4990,
    planKind: 'PROFESSIONAL',
    includedMessages: 300,
  },
} as const;

/** Estado da assinatura para o painel; `readOnly` liga a faixa de pagamento pendente. */
export const billingSchema = z.object({
  status: subscriptionStatusSchema,
  planKey: planKeySchema,
  trialEndsAt: isoDateTimeSchema,
  /** Dias que faltam do teste grátis (0 depois dele ou fora do teste). */
  daysLeft: z.number().int().min(0),
  currentPeriodEnd: isoDateTimeSchema.nullable(),
  /** Fim da cortesia concedida pelo console; vale mesmo com o teste acabado. */
  courtesyUntil: isoDateTimeSchema.nullable(),
  /** Gravações bloqueadas até o pagamento. */
  readOnly: z.boolean(),
});
export type Billing = z.infer<typeof billingSchema>;

export const checkoutRequestSchema = z.object({ planKey: planKeySchema });
export type CheckoutRequest = z.infer<typeof checkoutRequestSchema>;

export const checkoutResponseSchema = z.object({ checkoutUrl: z.url() });
export type CheckoutResponse = z.infer<typeof checkoutResponseSchema>;

/** Corpo dos eventos do Asaas que interessam (o restante é ignorado). */
export const asaasWebhookSchema = z.looseObject({
  event: z.string().optional(),
  payment: z
    .looseObject({ subscription: z.string().optional(), dueDate: z.string().optional() })
    .optional(),
  subscription: z.looseObject({ id: z.string().optional() }).optional(),
});
export type AsaasWebhook = z.infer<typeof asaasWebhookSchema>;
