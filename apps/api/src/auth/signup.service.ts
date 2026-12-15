import { randomBytes } from 'node:crypto';
import { HttpStatus, Inject, Injectable } from '@nestjs/common';
import { hash } from '@node-rs/argon2';
import {
  ERROR_CODES,
  RESERVED_SLUGS,
  TRIAL_DAYS,
  suggestSlug,
  type SignupRequest,
} from '@rhrosa/contracts';
import { provisionTenant, type BasePrismaClient } from '@rhrosa/database';
import { AuditService } from '../audit/audit.service.js';
import { AppError } from '../common/errors/app-error.js';
import { ENV, type Env } from '../config/env.js';
import { PRISMA } from '../database/database.module.js';
import { hashInviteToken } from '../invites/invites.service.js';
import { MAILER, type Mailer } from '../mail/mailer.js';
import { AuthService, type IssuedSession } from './auth.service.js';
import { SIGNUPS_PER_IP, SignupRateLimiter } from './signup-rate-limiter.js';

const VERIFICATION_TTL_MS = 24 * 60 * 60_000;
const MAX_SLUG_ATTEMPTS = 20;
const FALLBACK_SLUG = 'psicologo';

const conflict = (message: string, path: string) =>
  new AppError(ERROR_CODES.CONFLICT, message, HttpStatus.CONFLICT, [{ path, message }]);

const uniqueTarget = (error: unknown): string | null => {
  const e = error as { code?: string; meta?: unknown };
  if (e?.code !== 'P2002') return null;
  // Com o adapter pg, o campo vem em `meta.driverAdapterError`; o JSON cobre os dois formatos.
  return JSON.stringify(e.meta ?? {});
};

/** Cadastro self-service: usuário, empresa de psicólogo e vínculo ADMIN em uma transação. */
@Injectable()
export class SignupService {
  private readonly webOrigin: string;

  constructor(
    @Inject(PRISMA) private readonly prisma: BasePrismaClient,
    @Inject(MAILER) private readonly mailer: Mailer,
    @Inject(ENV) env: Env,
    private readonly auth: AuthService,
    private readonly audit: AuditService,
    private readonly limiter: SignupRateLimiter,
  ) {
    this.webOrigin = env.WEB_ORIGIN.replace(/\/+$/, '');
  }

  async signup(body: SignupRequest, ip: string | null): Promise<IssuedSession> {
    this.limiter.consume(`signup:${ip ?? 'unknown'}`, SIGNUPS_PER_IP);
    if (body.slug && (RESERVED_SLUGS as readonly string[]).includes(body.slug)) {
      throw conflict('Este endereço não está disponível', 'slug');
    }
    if (await this.prisma.user.findUnique({ where: { email: body.email } })) {
      throw conflict('Já existe uma conta com este e-mail', 'email');
    }

    const passwordHash = await hash(body.password);
    const token = randomBytes(32).toString('base64url');
    const created = await this.create(body, passwordHash, token);

    await this.audit.record({
      action: 'auth.signup',
      actorUserId: created.userId,
      tenantId: created.tenantId,
      ip,
    });
    // O cadastro vale mesmo se o e-mail falhar: a pessoa já está dentro e pode pedir outro.
    await this.mailer
      .send({
        to: body.email,
        subject: 'Confirme seu e-mail',
        text:
          `Olá, ${body.name}!\n\nConfirme seu e-mail para concluir o cadastro:\n` +
          `${this.webOrigin}/verificar-email?token=${token}\n\n` +
          'O link vale por 24 horas. Se não foi você, ignore esta mensagem.',
      })
      .catch(() => undefined);

    return this.auth.startSession(created.userId, created.tenantId);
  }

  /** Cria tudo; sem `slug`, tenta o endereço derivado do nome e depois com sufixo numérico. */
  private async create(body: SignupRequest, passwordHash: string, token: string) {
    const base = body.slug ?? (suggestSlug(body.name).length >= 3 ? suggestSlug(body.name) : FALLBACK_SLUG);
    for (let attempt = 1; attempt <= (body.slug ? 1 : MAX_SLUG_ATTEMPTS); attempt++) {
      const suffix = attempt === 1 ? '' : `-${attempt}`;
      const slug = `${base.slice(0, 40 - suffix.length).replace(/-+$/, '')}${suffix}`;
      if ((RESERVED_SLUGS as readonly string[]).includes(slug)) continue;
      try {
        return await this.prisma.$transaction(async (tx) => {
          const user = await tx.user.create({
            data: { name: body.name, email: body.email, passwordHash },
          });
          const tenant = await provisionTenant(tx, {
            name: body.name,
            slug,
            businessType: 'PSYCHOLOGIST',
          });
          await tx.tenantMembership.create({
            data: { userId: user.id, tenantId: tenant.id, role: 'ADMIN' },
          });
          await tx.subscription.create({
            data: {
              tenantId: tenant.id,
              planKey: 'BASIC',
              trialEndsAt: new Date(Date.now() + TRIAL_DAYS * 24 * 60 * 60_000),
            },
          });
          await tx.emailVerification.create({
            data: {
              userId: user.id,
              tokenHash: hashInviteToken(token),
              expiresAt: new Date(Date.now() + VERIFICATION_TTL_MS),
            },
          });
          return { userId: user.id, tenantId: tenant.id };
        });
      } catch (error) {
        const target = uniqueTarget(error);
        if (target === null) throw error;
        if (target.includes('email')) throw conflict('Já existe uma conta com este e-mail', 'email');
        if (target.includes('slug')) {
          if (body.slug) throw conflict('Este endereço não está disponível', 'slug');
          continue;
        }
        throw error;
      }
    }
    throw conflict('Não foi possível reservar um endereço. Informe outro.', 'slug');
  }

  /** Confirma o e-mail pelo token do link (uso único, 24 h). */
  async verifyEmail(token: string): Promise<{ ok: true }> {
    if (!/^[\w-]{20,100}$/.test(token)) throw invalidLink();
    const row = await this.prisma.emailVerification.findUnique({
      where: { tokenHash: hashInviteToken(token) },
    });
    if (!row) throw invalidLink();
    if (row.usedAt) throw used();
    if (row.expiresAt <= new Date()) {
      throw new AppError(
        ERROR_CODES.INVITE_EXPIRED,
        'Este link venceu. Entre no painel para receber outro.',
        HttpStatus.GONE,
      );
    }
    await this.prisma.$transaction(async (tx) => {
      const claimed = await tx.emailVerification.updateMany({
        where: { id: row.id, usedAt: null, expiresAt: { gt: new Date() } },
        data: { usedAt: new Date() },
      });
      if (claimed.count !== 1) throw used();
      await tx.user.update({ where: { id: row.userId }, data: { emailVerifiedAt: new Date() } });
    });
    return { ok: true };
  }
}

const invalidLink = () =>
  new AppError(
    ERROR_CODES.NOT_FOUND,
    'Link inválido. Confira se copiou o endereço inteiro.',
    HttpStatus.NOT_FOUND,
  );

const used = () =>
  new AppError(ERROR_CODES.INVITE_USED, 'Este link já foi usado.', HttpStatus.GONE);
