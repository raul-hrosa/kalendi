import type { PlanKey } from '@rhrosa/contracts';

export interface CreateSubscriptionInput {
  name: string;
  email: string;
  planKey: PlanKey;
  tenantId: string;
}

export interface GatewaySubscription {
  customerId: string;
  subscriptionId: string;
  /** Página onde a pessoa escolhe Pix, boleto ou cartão. */
  checkoutUrl: string;
}

/** Porta do provedor de cobrança recorrente (hoje o Asaas). */
export interface BillingGateway {
  createSubscription(input: CreateSubscriptionInput): Promise<GatewaySubscription>;
  cancel(subscriptionId: string): Promise<void>;
}

/** Token de injeção do BillingGateway. */
export const BILLING_GATEWAY = Symbol('BILLING_GATEWAY');
