import { timingSafeEqual } from 'node:crypto';
import { HttpStatus, Inject, Injectable } from '@nestjs/common';
import {
  ERROR_CODES,
  PSYCHOLOGIST_PLANS,
  type AsaasWebhook,
  type Billing,
  type CheckoutRequest,
  type CheckoutResponse,
} from '@rhrosa/contracts';
import { DEFAULT_OVERAGE_PRICE_CENTS } from '@rhrosa/contracts';
import type { BasePrismaClient } from '@rhrosa/database';
import { AppError } from '../common/errors/app-error.js';
import { ENV, type Env } from '../config/env.js';
import { PRISMA } from '../database/database.module.js';
import { notFound } from '../common/validation/id.pipe.js';
import { BILLING_GATEWAY, type BillingGateway } from './billing-gateway.js';

const DAY_MS = 24 * 60 * 60_000;

/** Assinatura vencida: teste acabou, pagamento atrasado ou cancelada. */
export function isReadOnly(sub: { status: string; trialEndsAt: Date }, now = new Date()): boolean {
  if (sub.status === 'ACTIVE') return false;
  if (sub.status === 'TRIAL') return sub.trialEndsAt.getTime() <= now.getTime();
  return true;
}

/** Assinatura do psicólogo: estado, checkout e eventos do gateway. */
@Injectable()
export class BillingService {
  constructor(
    @Inject(PRISMA) private readonly prisma: BasePrismaClient,
    @Inject(BILLING_GATEWAY) private readonly gateway: BillingGateway,
    @Inject(ENV) private readonly env: Env,
  ) {}

  async get(tenantId: string): Promise<Billing> {
    const sub = await this.prisma.subscription.findUnique({ where: { tenantId } });
    if (!sub) throw notFound('Assinatura');
    const now = new Date();
    return {
      status: sub.status,
      planKey: sub.planKey,
      trialEndsAt: sub.trialEndsAt.toISOString(),
      daysLeft:
        sub.status === 'TRIAL'
          ? Math.max(0, Math.ceil((sub.trialEndsAt.getTime() - now.getTime()) / DAY_MS))
          : 0,
      currentPeriodEnd: sub.currentPeriodEnd?.toISOString() ?? null,
      readOnly: isReadOnly(sub, now),
    };
  }

  async checkout(
    tenantId: string,
    user: { name: string; email: string },
    body: CheckoutRequest,
  ): Promise<CheckoutResponse> {
    const sub = await this.prisma.subscription.findUnique({ where: { tenantId } });
    if (!sub) throw notFound('Assinatura');
    if (sub.status === 'ACTIVE') {
      throw new AppError(
        ERROR_CODES.CONFLICT,
        'Sua assinatura já está ativa. Para trocar de plano, fale com o suporte.',
        HttpStatus.CONFLICT,
      );
    }
    const created = await this.gateway.createSubscription({
      name: user.name,
      email: user.email,
      planKey: body.planKey,
      tenantId,
    });
    // O gateway antigo, se havia, deixa de cobrar: o novo passa a valer.
    if (sub.gatewaySubscriptionId) {
      await this.gateway.cancel(sub.gatewaySubscriptionId).catch(() => undefined);
    }
    const plan = PSYCHOLOGIST_PLANS[body.planKey];
    const planData = {
      plan: plan.planKind,
      monthlyPriceCents: plan.monthlyPriceCents,
      setupFeeCents: 0,
      includedMessages: plan.includedMessages,
      overagePriceCents: DEFAULT_OVERAGE_PRICE_CENTS,
    };
    await this.prisma.$transaction([
      this.prisma.subscription.update({
        where: { tenantId },
        data: {
          planKey: body.planKey,
          gatewayCustomerId: created.customerId,
          gatewaySubscriptionId: created.subscriptionId,
        },
      }),
      this.prisma.tenantPlan.upsert({
        where: { tenantId },
        create: { tenantId, ...planData, startedAt: new Date() },
        update: planData,
      }),
    ]);
    return { checkoutUrl: created.checkoutUrl };
  }

  /** O token do webhook confere em tempo constante; sem token configurado, nada entra. */
  isValidWebhookToken(received: string | undefined): boolean {
    const expected = this.env.ASAAS_WEBHOOK_TOKEN;
    if (!expected || !received) return false;
    const a = Buffer.from(received);
    const b = Buffer.from(expected);
    return a.length === b.length && timingSafeEqual(a, b);
  }

  /**
   * Aplica um evento do gateway. Cada evento trava a linha da assinatura, então repetir ou
   * receber dois iguais ao mesmo tempo dá o mesmo resultado. Cancelada nunca volta.
   */
  async applyEvent(payload: AsaasWebhook): Promise<void> {
    const subscriptionId = payload.payment?.subscription ?? payload.subscription?.id;
    if (!payload.event || !subscriptionId) return;
    await this.prisma.$transaction(async (tx) => {
      const rows = await tx.$queryRaw<{ tenant_id: string; status: string }[]>`
        SELECT tenant_id, status::text AS status FROM subscriptions
        WHERE gateway_subscription_id = ${subscriptionId} FOR UPDATE`;
      const row = rows[0];
      if (!row || row.status === 'CANCELLED') return;

      if (payload.event === 'PAYMENT_CONFIRMED' || payload.event === 'PAYMENT_RECEIVED') {
        const due = payload.payment?.dueDate ? new Date(`${payload.payment.dueDate}T00:00:00Z`) : new Date();
        const end = new Date(due);
        end.setUTCMonth(end.getUTCMonth() + 1);
        await tx.subscription.update({
          where: { tenantId: row.tenant_id },
          data: { status: 'ACTIVE', currentPeriodEnd: end },
        });
      } else if (payload.event === 'PAYMENT_OVERDUE') {
        await tx.subscription.update({
          where: { tenantId: row.tenant_id },
          data: { status: 'PAST_DUE' },
        });
      } else if (payload.event === 'SUBSCRIPTION_DELETED') {
        await tx.subscription.update({
          where: { tenantId: row.tenant_id },
          data: { status: 'CANCELLED' },
        });
      }
    });
  }
}
