import { HttpStatus, Logger } from '@nestjs/common';
import { ERROR_CODES, PSYCHOLOGIST_PLANS } from '@rhrosa/contracts';
import { AppError } from '../common/errors/app-error.js';
import type {
  BillingGateway,
  CreateSubscriptionInput,
  GatewaySubscription,
} from './billing-gateway.js';

const unavailable = () =>
  new AppError(
    ERROR_CODES.INTERNAL,
    'A cobrança não está disponível agora. Tente de novo em alguns minutos.',
    HttpStatus.SERVICE_UNAVAILABLE,
  );

/** Sem chave do provedor configurada: o painel funciona, mas o pagamento não. */
export class UnconfiguredBillingGateway implements BillingGateway {
  async createSubscription(): Promise<GatewaySubscription> {
    throw unavailable();
  }
  async cancel(): Promise<void> {
    throw unavailable();
  }
}

interface AsaasList<T> {
  data?: T[];
}

/** Cobrança recorrente pelo Asaas (API v3), com `fetch` nativo. */
export class AsaasGateway implements BillingGateway {
  private readonly logger = new Logger(AsaasGateway.name);

  constructor(
    private readonly apiKey: string,
    private readonly baseUrl: string,
  ) {}

  async createSubscription(input: CreateSubscriptionInput): Promise<GatewaySubscription> {
    const customer = await this.call<{ id: string }>('POST', '/customers', {
      name: input.name,
      email: input.email,
      externalReference: input.tenantId,
      notificationDisabled: false,
    });
    const plan = PSYCHOLOGIST_PLANS[input.planKey];
    const subscription = await this.call<{ id: string }>('POST', '/subscriptions', {
      customer: customer.id,
      billingType: 'UNDEFINED',
      value: plan.monthlyPriceCents / 100,
      nextDueDate: new Date().toISOString().slice(0, 10),
      cycle: 'MONTHLY',
      description: `Agenda Psi — plano ${plan.label}`,
      externalReference: input.tenantId,
    });
    const payments = await this.call<AsaasList<{ invoiceUrl?: string }>>(
      'GET',
      `/subscriptions/${subscription.id}/payments`,
    );
    const checkoutUrl = payments.data?.[0]?.invoiceUrl;
    if (!checkoutUrl) throw unavailable();
    return { customerId: customer.id, subscriptionId: subscription.id, checkoutUrl };
  }

  async cancel(subscriptionId: string): Promise<void> {
    await this.call('DELETE', `/subscriptions/${subscriptionId}`);
  }

  private async call<T>(method: string, path: string, body?: object): Promise<T> {
    const response = await fetch(`${this.baseUrl}${path}`, {
      method,
      headers: { access_token: this.apiKey, 'Content-Type': 'application/json' },
      body: body ? JSON.stringify(body) : undefined,
    });
    if (!response.ok) {
      // Nunca registra o corpo da requisição (dados da pessoa) nem a chave.
      this.logger.error(`Asaas ${method} ${path} respondeu HTTP ${response.status}`);
      throw unavailable();
    }
    return (await response.json()) as T;
  }
}
