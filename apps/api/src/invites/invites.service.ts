import { createHash, randomBytes } from 'node:crypto';
import { HttpStatus, Inject, Injectable } from '@nestjs/common';
import { hash, verify } from '@node-rs/argon2';
import {
  ERROR_CODES,
  INVITE_TTL_HOURS,
  PASSWORD_RESET_TTL_HOURS,
  type AcceptInviteRequest,
  type AcceptInviteResponse,
  type InviteLink,
  type InvitePurpose,
  type PublicInvite,
} from '@rhrosa/contracts';
import type { BasePrismaClient, MembershipRole } from '@rhrosa/database';
import { AuditService } from '../audit/audit.service.js';
import { AppError } from '../common/errors/app-error.js';
import { ENV, type Env } from '../config/env.js';
import { PRISMA } from '../database/database.module.js';

/** Só o hash fica no banco (spec 3.3). O token tem 256 bits, então SHA-256 basta. */
export const hashInviteToken = (token: string) =>
  createHash('sha256').update(token, 'utf8').digest('hex');

const invalid = () =>
  new AppError(
    ERROR_CODES.NOT_FOUND,
    'Link inválido. Confira se copiou o endereço inteiro ou peça um novo à RHROSA.',
    HttpStatus.NOT_FOUND,
  );

/**
 * Convites e links de redefinição de senha (spec 3.3, 7.1 e 15: link para copiar, sem
 * e-mail). O console gera; o aceite é público, pelo token, e de uso único.
 */
@Injectable()
export class InvitesService {
  private readonly webOrigin: string;

  constructor(
    @Inject(PRISMA) private readonly prisma: BasePrismaClient,
    private readonly audit: AuditService,
    @Inject(ENV) env: Env,
  ) {
    this.webOrigin = env.WEB_ORIGIN.replace(/\/+$/, '');
  }

  /** Endereço completo no site (WEB_ORIGIN + caminho). */
  webUrl(path: string) {
    return `${this.webOrigin}${path}`;
  }

  /**
   * Gera um link novo. Links pendentes do mesmo e-mail, empresa e propósito vencem na hora,
   * para só o último valer.
   */
  async create(args: {
    tenantId: string;
    email: string;
    role: MembershipRole;
    purpose: InvitePurpose;
    createdById: string;
  }): Promise<InviteLink> {
    const token = randomBytes(32).toString('base64url');
    const hours = args.purpose === 'INVITE' ? INVITE_TTL_HOURS : PASSWORD_RESET_TTL_HOURS;
    const now = new Date();
    const invite = await this.prisma.$transaction(async (tx) => {
      await tx.invite.updateMany({
        where: {
          tenantId: args.tenantId,
          email: args.email,
          purpose: args.purpose,
          usedAt: null,
          expiresAt: { gt: now },
        },
        data: { expiresAt: now },
      });
      return tx.invite.create({
        data: {
          tenantId: args.tenantId,
          email: args.email,
          role: args.role,
          purpose: args.purpose,
          tokenHash: hashInviteToken(token),
          expiresAt: new Date(now.getTime() + hours * 3_600_000),
          createdById: args.createdById,
        },
      });
    });
    return {
      id: invite.id,
      email: invite.email,
      role: invite.role,
      purpose: invite.purpose,
      expiresAt: invite.expiresAt.toISOString(),
      token,
      url: this.webUrl(`/convite/${token}`),
    };
  }

  /** GET /auth/invites/:token: dados públicos, se o link ainda vale. */
  async describe(token: string): Promise<PublicInvite> {
    const invite = await this.usable(token);
    const user = await this.prisma.user.findUnique({ where: { email: invite.email } });
    return {
      purpose: invite.purpose,
      email: invite.email,
      role: invite.role,
      tenant: { name: invite.tenant.name, businessType: invite.tenant.businessType },
      accountExists: Boolean(user?.passwordHash),
      name: user?.name ?? null,
      expiresAt: invite.expiresAt.toISOString(),
    };
  }

  /**
   * POST /auth/invites/:token/accept. Convite: cria o usuário (ou confirma a senha de quem
   * já tem conta) e o vínculo. Redefinição: grava a senha nova. O link é marcado como usado
   * na mesma transação, com condição, então dois aceites simultâneos não passam.
   */
  async accept(
    token: string,
    body: AcceptInviteRequest,
    ip: string | null,
  ): Promise<AcceptInviteResponse> {
    const invite = await this.usable(token);
    const existing = await this.prisma.user.findUnique({ where: { email: invite.email } });

    if (invite.purpose === 'PASSWORD_RESET' && !existing) throw invalid();
    if (invite.purpose === 'INVITE' && existing?.passwordHash) {
      const ok = await verify(existing.passwordHash, body.password).catch(() => false);
      if (!ok) {
        throw new AppError(
          ERROR_CODES.UNAUTHORIZED,
          'Você já tem conta na RHROSA. Informe a sua senha atual para aceitar o convite.',
          HttpStatus.UNAUTHORIZED,
        );
      }
    }
    if (!existing?.passwordHash && invite.purpose === 'INVITE' && !body.name && !existing?.name) {
      throw new AppError(
        ERROR_CODES.VALIDATION_FAILED,
        'Informe seu nome',
        HttpStatus.BAD_REQUEST,
        [{ path: 'name', message: 'Informe seu nome' }],
      );
    }

    const needsNewPassword = invite.purpose === 'PASSWORD_RESET' || !existing?.passwordHash;
    const passwordHash = needsNewPassword ? await hash(body.password) : undefined;

    const userId = await this.prisma.$transaction(async (tx) => {
      const claimed = await tx.invite.updateMany({
        where: { id: invite.id, usedAt: null, expiresAt: { gt: new Date() } },
        data: { usedAt: new Date() },
      });
      if (claimed.count !== 1) {
        throw new AppError(ERROR_CODES.INVITE_USED, 'Este link já foi usado.', HttpStatus.GONE);
      }
      let user = existing;
      if (!user) {
        user = await tx.user.create({
          data: { email: invite.email, name: body.name!, passwordHash: passwordHash! },
        });
      } else if (passwordHash) {
        user = await tx.user.update({
          where: { id: user.id },
          data: {
            passwordHash,
            ...(body.name && !existing?.passwordHash ? { name: body.name } : {}),
          },
        });
      }
      if (invite.purpose === 'INVITE') {
        await tx.tenantMembership.upsert({
          where: { userId_tenantId: { userId: user.id, tenantId: invite.tenantId } },
          create: { userId: user.id, tenantId: invite.tenantId, role: invite.role },
          update: { role: invite.role },
        });
      }
      // Redefinir a senha derruba as sessões abertas com a senha antiga.
      if (invite.purpose === 'PASSWORD_RESET') {
        await tx.user.update({ where: { id: user.id }, data: { sessionsValidFrom: new Date() } });
      }
      return user.id;
    });

    await this.audit.record({
      action: invite.purpose === 'INVITE' ? 'invite.accepted' : 'user.password_reset',
      actorUserId: userId,
      tenantId: invite.tenantId,
      metadata: { inviteId: invite.id, role: invite.role },
      ip,
      viaSupportSession: false,
    });
    return { ok: true, email: invite.email, purpose: invite.purpose };
  }

  private async usable(token: string) {
    if (!/^[\w-]{20,100}$/.test(token)) throw invalid();
    const invite = await this.prisma.invite.findUnique({
      where: { tokenHash: hashInviteToken(token) },
      include: { tenant: { select: { name: true, businessType: true, status: true } } },
    });
    if (!invite || invite.tenant.status === 'ARCHIVED') throw invalid();
    if (invite.usedAt) {
      throw new AppError(
        ERROR_CODES.INVITE_USED,
        'Este link já foi usado. Entre com seu e-mail e senha.',
        HttpStatus.GONE,
      );
    }
    if (invite.expiresAt <= new Date()) {
      throw new AppError(
        ERROR_CODES.INVITE_EXPIRED,
        'Este link venceu. Peça um novo à RHROSA.',
        HttpStatus.GONE,
      );
    }
    return invite;
  }
}
