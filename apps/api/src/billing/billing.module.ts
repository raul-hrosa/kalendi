import { Module } from '@nestjs/common';
import { APP_GUARD } from '@nestjs/core';
import { ENV, type Env } from '../config/env.js';
import { AsaasGateway, UnconfiguredBillingGateway } from './asaas-gateway.js';
import { BILLING_GATEWAY, type BillingGateway } from './billing-gateway.js';
import { BillingController } from './billing.controller.js';
import { BillingService } from './billing.service.js';
import { SubscriptionGuard } from './subscription.guard.js';

export function createBillingGateway(env: Env): BillingGateway {
  return env.ASAAS_API_KEY
    ? new AsaasGateway(env.ASAAS_API_KEY, env.ASAAS_BASE_URL.replace(/\/+$/, ''))
    : new UnconfiguredBillingGateway();
}

/** Assinatura e cobrança. Importado depois do AuthModule: o guard roda após o AuthGuard. */
@Module({
  controllers: [BillingController],
  providers: [
    BillingService,
    { provide: BILLING_GATEWAY, inject: [ENV], useFactory: createBillingGateway },
    { provide: APP_GUARD, useClass: SubscriptionGuard },
  ],
})
export class BillingModule {}
