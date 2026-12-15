import { HttpStatus, Inject, Injectable, Logger } from '@nestjs/common';
import { hash, verify } from '@node-rs/argon2';
import { ERROR_CODES, type Membership, type Session } from '@rhrosa/contracts';
import type { BasePrismaClient } from '@rhrosa/database';
import { AuditService } from '../audit/audit.service.js';
import { AppError } from '../common/errors/app-error.js';
import { PRISMA } from '../database/database.module.js';
import { LoginRateLimiter, sha256 } from './login-rate-limiter.js';
import { TokenService } from './token.service.js';

const INVALID_CREDENTIALS = 'E-mail ou senha inválidos';

const suspended = () =>
  new AppError(
    ERROR_CODES.TENANT_SUSPENDED,
    'Esta empresa está suspensa. Fale com a RHROSA.',
    HttpStatus.FORBIDDEN,
  );

export interface IssuedSession {
  session: Session;
  token: string;
}

/** Login, troca de empresa e montagem da sessão (spec 7.1). */
@Injectable()
export class AuthService {
  private readonly logger = new Logger(AuthService.name);
  /** Hash usado quando o e-mail não existe, para o tempo de resposta não revelar isso. */
  private dummyHash?: Promise<string>;

  constructor(
    @Inject(PRISMA) private readonly prisma: BasePrismaClient,
    private readonly tokens: TokenService,
    private readonly audit: AuditService,
    private readonly limiter: LoginRateLimiter,
  ) {}

  async login(email: string, password: string, ip: string | null): Promise<IssuedSession> {
    const ipKey = ip ?? 'desconhecido';
    const emailKey = email.trim().toLowerCase();
    try {
      this.limiter.attempt(ipKey);
      this.limiter.assertEmailAllowed(emailKey, ipKey);
    } catch (e) {
      // No máximo um registro por janela. A auditoria exige um autor, então só entra quando o
      // e-mail é de uma conta (o alvo do ataque); para e-mail desconhecido sobra o log de aviso.
      if (this.limiter.firstThrottle(emailKey, ipKey)) {
        this.logger.warn({ ip }, 'Limite de tentativas de login atingido');
        const target = await this.prisma.user.findUnique({
          where: { email: emailKey },
          select: { id: true },
        });
        if (target) {
          await this.audit.record({
            action: 'auth.login_throttled',
            actorUserId: target.id,
            tenantId: null,
            metadata: { ipHash: sha256(ipKey), emailHash: sha256(emailKey) },
          });
        }
      }
      throw e;
    }
    const user = await this.prisma.user.findUnique({ where: { email } });
    const valid = user?.passwordHash
      ? await verify(user.passwordHash, password).catch(() => false)
      : await verify(await (this.dummyHash ??= hash('senha-inexistente')), password).then(
          () => false,
          () => false,
        );
    if (!user || !valid) {
      this.limiter.recordFailure(emailKey, ipKey);
      this.logger.warn({ ip }, 'Tentativa de login recusada');
      throw new AppError(ERROR_CODES.UNAUTHORIZED, INVALID_CREDENTIALS, HttpStatus.UNAUTHORIZED);
    }

    const memberships = await this.memberships(user.id);
    if (memberships.length === 0 && user.platformRole !== 'ADMIN') {
      throw new AppError(
        ERROR_CODES.FORBIDDEN,
        'Seu usuário não tem acesso a nenhuma empresa',
        HttpStatus.FORBIDDEN,
      );
    }

    // Com um único vínculo, já entra na empresa. Com vários, o frontend mostra a escolha.
    let active: Membership | null = null;
    if (memberships.length === 1) {
      const only = memberships[0]!;
      if (only.tenantStatus === 'ACTIVE') active = only;
      else if (user.platformRole !== 'ADMIN') throw suspended();
    }

    await this.prisma.user.update({ where: { id: user.id }, data: { lastLoginAt: new Date() } });
    await this.audit.record({
      action: 'auth.login',
      actorUserId: user.id,
      tenantId: active?.tenantId ?? null,
      ip,
    });
    return this.issue(user.id, active?.tenantId ?? null);
  }

  async switchTenant(
    userId: string,
    tenantId: string,
    fromTenantId: string | null,
    ip: string | null,
  ): Promise<IssuedSession> {
    const membership = await this.prisma.tenantMembership.findUnique({
      where: { userId_tenantId: { userId, tenantId } },
      select: { tenant: { select: { status: true } } },
    });
    if (!membership) {
      throw new AppError(
        ERROR_CODES.FORBIDDEN,
        'Você não tem acesso a esta empresa',
        HttpStatus.FORBIDDEN,
      );
    }
    if (membership.tenant.status !== 'ACTIVE') throw suspended();
    await this.audit.record({
      action: 'auth.tenant_switched',
      actorUserId: userId,
      tenantId,
      metadata: { fromTenantId },
      ip,
    });
    return this.issue(userId, tenantId);
  }

  /** Sessão atual, sem emitir token novo (/auth/me). */
  async session(
    userId: string,
    tenantId: string | null,
    expiresAt: Date,
    support?: { reason: string },
  ): Promise<Session> {
    const [user, memberships] = await Promise.all([
      this.prisma.user.findUniqueOrThrow({ where: { id: userId } }),
      this.memberships(userId),
    ]);
    let activeTenant = memberships.find((m) => m.tenantId === tenantId) ?? null;
    if (support && tenantId) {
      // Em suporte, o operador não tem vínculo: a empresa ativa vem do token (spec 16.4).
      const tenant = await this.prisma.tenant.findUniqueOrThrow({ where: { id: tenantId } });
      activeTenant = {
        tenantId: tenant.id,
        tenantName: tenant.name,
        tenantSlug: tenant.slug,
        businessType: tenant.businessType,
        tenantStatus: tenant.status,
        role: 'ADMIN',
      };
    }
    return {
      user: { id: user.id, name: user.name, email: user.email, platformRole: user.platformRole },
      activeTenant,
      memberships,
      expiresAt: expiresAt.toISOString(),
      supportSession:
        support && tenantId
          ? { tenantId, reason: support.reason, expiresAt: expiresAt.toISOString() }
          : null,
    };
  }

  /**
   * Abre o painel da empresa em modo suporte (spec 16.4): token de 60 minutos com o
   * operador como autor e o motivo na auditoria.
   */
  async startSupport(
    operatorId: string,
    tenantId: string,
    reason: string,
    ip: string | null,
  ): Promise<IssuedSession> {
    const tenant = await this.prisma.tenant.findUnique({ where: { id: tenantId } });
    if (!tenant) {
      throw new AppError(ERROR_CODES.NOT_FOUND, 'Empresa não encontrada', HttpStatus.NOT_FOUND);
    }
    if (tenant.status !== 'ACTIVE') {
      throw new AppError(
        ERROR_CODES.TENANT_SUSPENDED,
        'Só é possível abrir o painel de empresas ativas',
        HttpStatus.FORBIDDEN,
      );
    }
    const { token, expiresAt } = await this.tokens.signSupport(operatorId, tenantId, reason);
    await this.audit.record({
      action: 'support.session_started',
      actorUserId: operatorId,
      tenantId,
      metadata: { reason, expiresAt: expiresAt.toISOString() },
      viaSupportSession: true,
      ip,
    });
    return {
      token,
      session: await this.session(operatorId, tenantId, expiresAt, { reason }),
    };
  }

  /** Sai do modo suporte: volta a uma sessão normal do operador, sem empresa. */
  async endSupport(operatorId: string, tenantId: string, ip: string | null) {
    await this.audit.record({
      action: 'support.session_ended',
      actorUserId: operatorId,
      tenantId,
      viaSupportSession: true,
      ip,
    });
    return this.issue(operatorId, null);
  }

  /** Abre a sessão de um usuário já autenticado por outro caminho (cadastro). */
  startSession(userId: string, tenantId: string): Promise<IssuedSession> {
    return this.issue(userId, tenantId);
  }

  /** Invalida todos os tokens já emitidos para o usuário (sair, redefinir a senha). */
  async revokeSessions(userId: string): Promise<void> {
    await this.prisma.user.update({ where: { id: userId }, data: { sessionsValidFrom: new Date() } });
  }

  /** Sair: lê o token da requisição; token ausente ou inválido não faz nada. */
  async logout(token: string | undefined): Promise<void> {
    const claims = token ? await this.tokens.verify(token) : null;
    if (!claims) return;
    await this.revokeSessions(claims.sub);
    await this.audit.record({
      action: 'auth.logout',
      actorUserId: claims.sub,
      tenantId: claims.tenantId ?? null,
    });
  }

  private async issue(userId: string, tenantId: string | null): Promise<IssuedSession> {
    const { token, expiresAt } = await this.tokens.sign(userId, tenantId);
    return { token, session: await this.session(userId, tenantId, expiresAt) };
  }

  private async memberships(userId: string): Promise<Membership[]> {
    const rows = await this.prisma.tenantMembership.findMany({
      where: { userId },
      include: { tenant: true },
      orderBy: { tenant: { name: 'asc' } },
    });
    return rows.map((m) => ({
      tenantId: m.tenantId,
      tenantName: m.tenant.name,
      tenantSlug: m.tenant.slug,
      businessType: m.tenant.businessType,
      tenantStatus: m.tenant.status,
      role: m.role,
    }));
  }
}
