import { z } from 'zod';
import { isoDateTimeSchema } from './common.js';

/** Chave de um plano do catálogo (BASIC, COMPLETE…); os planos são cadastrados no console. */
export const planKeySchema = z.string().min(1);
export type PlanKey = z.infer<typeof planKeySchema>;

export const subscriptionStatusSchema = z.enum(['TRIAL', 'ACTIVE', 'PAST_DUE', 'CANCELLED']);
export type SubscriptionStatus = z.infer<typeof subscriptionStatusSchema>;

/** Dias de teste grátis no cadastro. */
export const TRIAL_DAYS = 30;

/** Complemento que um plano aceita. */
export const availableAddonSchema = z.object({
  key: z.string(),
  name: z.string(),
  description: z.string().nullable(),
  monthlyPriceCents: z.number().int().min(0),
});
export type AvailableAddon = z.infer<typeof availableAddonSchema>;

/** Plano que pode ser contratado hoje, com os complementos que aceita. */
export const availablePlanSchema = z.object({
  key: z.string(),
  name: z.string(),
  description: z.string().nullable(),
  monthlyPriceCents: z.number().int().min(0),
  addons: z.array(availableAddonSchema),
});
export type AvailablePlan = z.infer<typeof availablePlanSchema>;

/** Item contratado (o plano ou um complemento), com o preço da hora da compra. */
export const subscriptionItemSchema = z.object({
  kind: z.enum(['PLAN', 'ADDON']),
  key: z.string(),
  name: z.string(),
  priceCents: z.number().int().min(0),
  startsAt: isoDateTimeSchema,
  /** Preenchido quando o item sai no fim do período pago. */
  endsAt: isoDateTimeSchema.nullable(),
});
export type SubscriptionItem = z.infer<typeof subscriptionItemSchema>;

/** Recurso liberado hoje; `quota` só existe nos recursos medidos (mensagens de WhatsApp). */
export const grantedFeatureSchema = z.object({
  key: z.string(),
  quota: z.number().int().min(0).nullable(),
});
export type GrantedFeature = z.infer<typeof grantedFeatureSchema>;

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
  /** Itens contratados: os que valem hoje e os que entram ou saem no fim do período. */
  items: z.array(subscriptionItemSchema),
  /** O que será cobrado a partir da próxima cobrança. */
  monthlyTotalCents: z.number().int().min(0),
  features: z.array(grantedFeatureSchema),
});
export type Billing = z.infer<typeof billingSchema>;

export const checkoutRequestSchema = z.object({
  planKey: planKeySchema,
  addonKeys: z.array(z.string().min(1)).max(20).default([]),
});
export type CheckoutRequest = z.input<typeof checkoutRequestSchema>;

/** Troca de plano e de complementos numa assinatura ativa. */
export const changeSubscriptionRequestSchema = checkoutRequestSchema;
export type ChangeSubscriptionRequest = CheckoutRequest;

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
