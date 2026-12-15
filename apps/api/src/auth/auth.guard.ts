import {
  type CanActivate,
  type ExecutionContext,
  HttpStatus,
  Inject,
  Injectable,
} from '@nestjs/common';
import { Reflector } from '@nestjs/core';
import { ERROR_CODES } from '@rhrosa/contracts';
import type { BasePrismaClient } from '@rhrosa/database';
import type { Request } from 'express';
import { ClsService } from 'nestjs-cls';
import { PinoLogger } from 'nestjs-pino';
import type { RequestContext } from '../common/context/request-context.js';
import { AppError } from '../common/errors/app-error.js';
import { PRISMA } from '../database/database.module.js';
import { AUTH_MODE, type AuthMode } from './auth.decorators.js';
import type { AuthInfo } from './auth.types.js';
import { readSessionToken } from './session-cookie.js';
import { TokenService } from './token.service.js';

const unauthorized = () =>
  new AppError(
    ERROR_CODES.UNAUTHORIZED,
    'Sessão expirada ou inválida. Entre novamente.',
    HttpStatus.UNAUTHORIZED,
  );

/**
 * Guard global (spec 7.1). Toda rota exige o JWT do painel, salvo as marcadas com
 * `@Public()`. A cada requisição, revalida o usuário, o vínculo e o status da empresa
 * (remover um vínculo ou suspender a empresa tem efeito imediato) e põe `tenantId` e
 * `userId` no contexto (CLS) e nos logs.
 */
@Injectable()
export class AuthGuard implements CanActivate {
  constructor(
    private readonly reflector: Reflector,
    private readonly tokens: TokenService,
    private readonly cls: ClsService<RequestContext>,
    private readonly logger: PinoLogger,
    @Inject(PRISMA) private readonly prisma: BasePrismaClient,
  ) {}

  async canActivate(context: ExecutionContext): Promise<boolean> {
    if (context.getType() !== 'http') return true;
    const mode =
      this.reflector.getAllAndOverride<AuthMode | undefined>(AUTH_MODE, [
        context.getHandler(),
        context.getClass(),
      ]) ?? 'tenant';
    if (mode === 'public') return true;

    const req = context.switchToHttp().getRequest<Request & { auth?: AuthInfo }>();
    const token = readSessionToken(req);
    const claims = token ? await this.tokens.verify(token) : null;
    if (!claims) throw unauthorized();

    const user = await this.prisma.user.findUnique({
      where: { id: claims.sub },
      select: {
        id: true,
        name: true,
        email: true,
        platformRole: true,
        passwordHash: true,
        sessionsValidFrom: true,
      },
    });
    if (!user?.passwordHash) throw unauthorized();
    // Sair e redefinir a senha avançam `sessionsValidFrom`: token emitido antes não vale mais.
    // O `iat` tem precisão de segundo, então um token do mesmo segundo da revogação ainda passa.
    if (user.sessionsValidFrom && claims.iat < Math.floor(user.sessionsValidFrom.getTime() / 1000)) {
      throw unauthorized();
    }

    const auth: AuthInfo = {
      userId: user.id,
      name: user.name,
      email: user.email,
      platformRole: user.platformRole,
      tenantId: null,
      role: null,
      expiresAt: new Date(claims.exp * 1000),
    };

    if (mode === 'platform') {
      if (user.platformRole !== 'ADMIN') {
        throw new AppError(ERROR_CODES.FORBIDDEN, 'Acesso restrito à equipe RHROSA', 403);
      }
    } else if (claims.support && claims.tenantId) {
      // Sessão de suporte (spec 16.4): o operador entra sem vínculo, só enquanto continuar
      // ADMIN da plataforma e a empresa estiver ativa.
      if (user.platformRole !== 'ADMIN' || claims.support.by !== user.id) throw unauthorized();
      const tenant = await this.prisma.tenant.findUnique({
        where: { id: claims.tenantId },
        select: { status: true },
      });
      if (!tenant) throw unauthorized();
      if (mode === 'tenant' && tenant.status !== 'ACTIVE') {
        throw new AppError(
          ERROR_CODES.TENANT_SUSPENDED,
          'Esta empresa está suspensa. Fale com a RHROSA.',
          403,
        );
      }
      auth.tenantId = claims.tenantId;
      auth.role = 'ADMIN';
      auth.support = { reason: claims.support.reason };
      this.cls.set('viaSupportSession', true);
    } else if (claims.tenantId) {
      const membership = await this.prisma.tenantMembership.findUnique({
        where: { userId_tenantId: { userId: user.id, tenantId: claims.tenantId } },
        select: { role: true, tenant: { select: { status: true } } },
      });
      if (mode === 'tenant') {
        if (!membership) {
          throw new AppError(ERROR_CODES.FORBIDDEN, 'Você não tem mais acesso a esta empresa', 403);
        }
        if (membership.tenant.status !== 'ACTIVE') {
          throw new AppError(
            ERROR_CODES.TENANT_SUSPENDED,
            'Esta empresa está suspensa. Fale com a RHROSA.',
            403,
          );
        }
      }
      // Em rotas `session`, um vínculo removido apenas deixa a sessão sem empresa ativa.
      if (membership) {
        auth.tenantId = claims.tenantId;
        auth.role = membership.role;
      }
    } else if (mode === 'tenant') {
      throw new AppError(ERROR_CODES.TENANT_REQUIRED, 'Escolha uma empresa para continuar', 403);
    }

    req.auth = auth;
    this.cls.set('userId', auth.userId);
    if (auth.tenantId && mode === 'tenant') this.cls.set('tenantId', auth.tenantId);
    try {
      this.logger.assign({ user_id: auth.userId, tenant_id: auth.tenantId ?? undefined });
    } catch {
      // Fora do escopo do pino-http (ex.: testes sem middleware): segue sem os campos extras.
    }
    return true;
  }
}
