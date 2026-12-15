import { Global, Inject, Injectable, Module } from '@nestjs/common';
import type { BasePrismaClient } from '@rhrosa/database';
import { ClsService } from 'nestjs-cls';
import type { RequestContext } from '../common/context/request-context.js';
import { PRISMA } from '../database/database.module.js';

/** Ações registradas na auditoria. Formato `entidade.verbo` (spec 3.14). */
export type AuditAction =
  | 'auth.login'
  | 'auth.signup'
  | 'auth.login_throttled'
  | 'auth.logout'
  | 'contact.exported'
  | 'contact.erased'
  | 'auth.tenant_switched'
  | 'settings.updated'
  | 'appointment.cancelled'
  | 'appointment.approved'
  | 'appointment.declined'
  | 'faq.deleted'
  // Console de operação (spec 7.9 e 16).
  | 'tenant.created'
  | 'tenant.updated'
  | 'tenant.suspended'
  | 'tenant.reactivated'
  | 'tenant.archived'
  | 'tenant.settings_updated'
  | 'tenant.plan_updated'
  | 'module.updated'
  | 'channel.updated'
  | 'user.invited'
  | 'invite.revoked'
  | 'user.password_reset_requested'
  | 'membership.removed'
  | 'demo.reset'
  | 'support.session_started'
  | 'support.session_ended'
  // Links públicos (spec 7.1).
  | 'invite.accepted'
  | 'user.password_reset';

export interface AuditEntry {
  action: AuditAction;
  actorUserId: string;
  /** Empresa afetada; nulo em ações globais. */
  tenantId: string | null;
  metadata?: Record<string, unknown>;
  ip?: string | null;
  /** Força a marcação de suporte; por padrão vem do contexto da requisição (guard). */
  viaSupportSession?: boolean;
}

/**
 * Grava a trilha de auditoria (tabela somente inserção). Usa o client sem escopo:
 * AuditLog é da plataforma e o tenant vai explícito.
 */
@Injectable()
export class AuditService {
  constructor(
    @Inject(PRISMA) private readonly prisma: BasePrismaClient,
    private readonly cls: ClsService<RequestContext>,
  ) {}

  async record(entry: AuditEntry): Promise<void> {
    await this.prisma.auditLog.create({
      data: {
        action: entry.action,
        actorUserId: entry.actorUserId,
        tenantId: entry.tenantId,
        metadata: (entry.metadata ?? {}) as object,
        ip: entry.ip ?? null,
        // Sessão de suporte (spec 16.4): o guard marca o contexto a partir do token.
        viaSupportSession:
          entry.viaSupportSession ??
          (this.cls.isActive() ? this.cls.get('viaSupportSession') === true : false),
      },
    });
  }
}

@Global()
@Module({ providers: [AuditService], exports: [AuditService] })
export class AuditModule {}
