import { type CanActivate, type ExecutionContext, HttpStatus, Inject, Injectable } from '@nestjs/common';
import { ERROR_CODES } from '@rhrosa/contracts';
import type { BasePrismaClient } from '@rhrosa/database';
import type { Request } from 'express';
import type { AuthInfo } from '../auth/auth.types.js';
import { AppError } from '../common/errors/app-error.js';
import { PRISMA } from '../database/database.module.js';
import { isReadOnly } from './billing.service.js';

const READ_METHODS = new Set(['GET', 'HEAD', 'OPTIONS']);
/** Caminhos que continuam livres para quem está com a assinatura vencida. */
const FREE_PREFIXES = ['/api/v1/billing', '/api/v1/auth'];

/**
 * Modo somente leitura: depois do AuthGuard, nega gravações de empresas com assinatura
 * vencida (403 SUBSCRIPTION_REQUIRED). Empresas sem assinatura (criadas pelo console) e
 * sessões de suporte não são afetadas.
 */
@Injectable()
export class SubscriptionGuard implements CanActivate {
  constructor(@Inject(PRISMA) private readonly prisma: BasePrismaClient) {}

  async canActivate(context: ExecutionContext): Promise<boolean> {
    if (context.getType() !== 'http') return true;
    const req = context.switchToHttp().getRequest<Request & { auth?: AuthInfo }>();
    if (READ_METHODS.has(req.method)) return true;
    const auth = req.auth;
    if (!auth?.tenantId || auth.support) return true;
    const path = req.originalUrl.split('?')[0] ?? '';
    if (FREE_PREFIXES.some((p) => path === p || path.startsWith(`${p}/`))) return true;

    const sub = await this.prisma.subscription.findUnique({
      where: { tenantId: auth.tenantId },
      select: { status: true, trialEndsAt: true },
    });
    if (!sub || !isReadOnly(sub)) return true;
    throw new AppError(
      ERROR_CODES.SUBSCRIPTION_REQUIRED,
      'Sua assinatura está vencida. Você pode consultar seus dados, mas só volta a alterar depois do pagamento.',
      HttpStatus.FORBIDDEN,
    );
  }
}
