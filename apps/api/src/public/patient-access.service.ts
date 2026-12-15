import { createHash, randomBytes } from 'node:crypto';
import { HttpStatus, Inject, Injectable } from '@nestjs/common';
import { ERROR_CODES, type PatientSessions } from '@rhrosa/contracts';
import type { BasePrismaClient, TenantScopedClient } from '@rhrosa/database';
import { AppError } from '../common/errors/app-error.js';
import { TenantContext } from '../common/context/tenant-context.service.js';
import { ENV, type Env } from '../config/env.js';
import { PRISMA, TENANT_PRISMA } from '../database/database.module.js';
import { MAILER, type Mailer } from '../mail/mailer.js';
import { patientAccessMail } from '../mail/templates.js';
import type { PatientClaims } from './patient-session.service.js';
import { PublicBookingService } from './public-booking.service.js';
import { ACCESS_PER_EMAIL, ACCESS_PER_IP, PublicRateLimiter } from './public-rate-limiter.js';

export const ACCESS_TOKEN_TTL_MS = 15 * 60_000;
const UPCOMING_LIMIT = 10;

const hashToken = (token: string) => createHash('sha256').update(token, 'utf8').digest('hex');

const invalidLink = () =>
  new AppError(ERROR_CODES.NOT_FOUND, 'Link inválido. Peça um novo.', HttpStatus.NOT_FOUND);
const used = () => new AppError(ERROR_CODES.INVITE_USED, 'Este link já foi usado.', HttpStatus.GONE);
const expired = () =>
  new AppError(ERROR_CODES.INVITE_EXPIRED, 'Este link venceu. Peça um novo.', HttpStatus.GONE);

/** Área do paciente: link por e-mail (uso único, 15 min) e leitura das próximas sessões. */
@Injectable()
export class PatientAccessService {
  private readonly webOrigin: string;

  constructor(
    @Inject(PRISMA) private readonly base: BasePrismaClient,
    @Inject(TENANT_PRISMA) private readonly prisma: TenantScopedClient,
    @Inject(MAILER) private readonly mailer: Mailer,
    @Inject(ENV) env: Env,
    private readonly tenantContext: TenantContext,
    private readonly booking: PublicBookingService,
    private readonly limiter: PublicRateLimiter,
  ) {
    this.webOrigin = env.WEB_ORIGIN.replace(/\/+$/, '');
  }

  /** Resposta sempre igual: só quem tem cadastro com esse e-mail recebe o link. */
  async requestLink(slug: string, email: string, ip: string | null): Promise<{ ok: true }> {
    this.limiter.consume(`pub:access-ip:${ip ?? 'unknown'}`, ACCESS_PER_IP);
    const tenant = await this.booking.resolve(slug);
    this.limiter.consume(`pub:access:${tenant.id}:${email}`, ACCESS_PER_EMAIL);

    const known = await this.base.contact.findFirst({
      where: { tenantId: tenant.id, email: { equals: email, mode: 'insensitive' } },
      select: { id: true },
    });
    if (!known) return { ok: true };

    const token = randomBytes(32).toString('base64url');
    await this.base.patientAccessToken.create({
      data: {
        tenantId: tenant.id,
        email,
        tokenHash: hashToken(token),
        expiresAt: new Date(Date.now() + ACCESS_TOKEN_TTL_MS),
      },
    });
    await this.mailer
      .send(
        patientAccessMail({
          to: email,
          link: `${this.webOrigin}/agenda/${tenant.slug}/acesso?token=${token}`,
        }),
      )
      .catch(() => undefined);
    return { ok: true };
  }

  /** Troca o token (uso único) pelas claims da sessão do paciente. */
  async exchange(token: string): Promise<PatientClaims & { slug: string }> {
    const row = await this.base.patientAccessToken.findUnique({
      where: { tokenHash: hashToken(token) },
      include: { tenant: { select: { slug: true } } },
    });
    if (!row) throw invalidLink();
    if (row.usedAt) throw used();
    if (row.expiresAt <= new Date()) throw expired();
    const claimed = await this.base.patientAccessToken.updateMany({
      where: { id: row.id, usedAt: null, expiresAt: { gt: new Date() } },
      data: { usedAt: new Date() },
    });
    if (claimed.count !== 1) throw used();
    return { tenantId: row.tenantId, email: row.email, slug: row.tenant.slug };
  }

  /** Próximas sessões do paciente com este psicólogo: só leitura. */
  async sessions(claims: PatientClaims): Promise<PatientSessions> {
    const tenant = await this.base.tenant.findUnique({
      where: { id: claims.tenantId },
      select: { name: true, slug: true, timezone: true, status: true },
    });
    if (!tenant || tenant.status !== 'ACTIVE') {
      throw new AppError(ERROR_CODES.UNAUTHORIZED, 'Peça um novo link de acesso.', HttpStatus.UNAUTHORIZED);
    }
    // `await` dentro do contexto: a consulta do Prisma só roda quando é aguardada.
    const rows = await this.tenantContext.run(claims.tenantId, async () =>
      await this.prisma.appointment.findMany({
        where: {
          status: { in: ['PENDING', 'CONFIRMED'] },
          scheduledAt: { gte: new Date() },
          contact: { email: { equals: claims.email, mode: 'insensitive' } },
        },
        orderBy: [{ scheduledAt: 'asc' }, { id: 'asc' }],
        take: UPCOMING_LIMIT,
        select: {
          id: true,
          scheduledAt: true,
          endsAt: true,
          modality: true,
          status: true,
          meetUrl: true,
          seriesId: true,
        },
      }),
    );
    return {
      psychologist: { name: tenant.name, slug: tenant.slug },
      timezone: tenant.timezone,
      upcoming: rows.map((r) => ({
        id: r.id,
        startsAt: r.scheduledAt.toISOString(),
        endsAt: r.endsAt.toISOString(),
        modality: r.modality,
        status: r.status as 'PENDING' | 'CONFIRMED',
        meetUrl: r.status === 'CONFIRMED' && r.modality === 'ONLINE' ? r.meetUrl : null,
        recurring: r.seriesId !== null,
      })),
    };
  }
}
