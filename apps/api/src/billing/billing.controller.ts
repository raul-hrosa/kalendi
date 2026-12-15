import { Body, Controller, Get, Headers, HttpCode, Post } from '@nestjs/common';
import { ApiOperation, ApiTags } from '@nestjs/swagger';
import {
  asaasWebhookSchema,
  billingSchema,
  checkoutRequestSchema,
  checkoutResponseSchema,
  ERROR_CODES,
  okSchema,
  type AsaasWebhook,
  type CheckoutRequest,
} from '@rhrosa/contracts';
import { CurrentAuth, Public } from '../auth/auth.decorators.js';
import type { AuthInfo } from '../auth/auth.types.js';
import { AppError } from '../common/errors/app-error.js';
import { ApiPanelAuth, ApiZodBody, ApiZodOk } from '../common/openapi.js';
import { ZodValidationPipe } from '../common/validation/zod-validation.pipe.js';
import { BillingService } from './billing.service.js';

@ApiTags('billing')
@Controller('billing')
export class BillingController {
  constructor(private readonly billing: BillingService) {}

  @Get()
  @ApiPanelAuth()
  @ApiOperation({ summary: 'Estado da assinatura: teste grátis, plano e modo somente leitura' })
  @ApiZodOk(billingSchema)
  get(@CurrentAuth() auth: AuthInfo) {
    return this.billing.get(auth.tenantId!);
  }

  @Post('checkout')
  @ApiPanelAuth()
  @ApiOperation({
    summary: 'Abre a cobrança do plano escolhido',
    description: 'Devolve a página de pagamento do provedor. Assinatura ativa: 409.',
  })
  @ApiZodBody(checkoutRequestSchema)
  @ApiZodOk(checkoutResponseSchema)
  checkout(
    @Body(new ZodValidationPipe(checkoutRequestSchema)) body: CheckoutRequest,
    @CurrentAuth() auth: AuthInfo,
  ) {
    return this.billing.checkout(auth.tenantId!, { name: auth.name, email: auth.email }, body);
  }

  @Post('webhook')
  @Public()
  @HttpCode(200)
  @ApiOperation({
    summary: 'Eventos de cobrança do Asaas',
    description: 'Exige o cabeçalho asaas-access-token. Evento repetido ou desconhecido: 200 sem efeito.',
  })
  @ApiZodOk(okSchema)
  async webhook(
    @Headers('asaas-access-token') token: string | undefined,
    @Body(new ZodValidationPipe(asaasWebhookSchema)) body: AsaasWebhook,
  ) {
    if (!this.billing.isValidWebhookToken(token)) {
      throw new AppError(ERROR_CODES.UNAUTHORIZED, 'Token inválido', 401);
    }
    await this.billing.applyEvent(body);
    return { ok: true as const };
  }
}
