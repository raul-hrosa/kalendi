import { Inject, Injectable, Logger } from '@nestjs/common';
import type { BasePrismaClient } from '@rhrosa/database';
import { PRISMA } from '../database/database.module.js';
import { MAILER, type Mailer } from '../mail/mailer.js';
import { passwordResetMail } from '../mail/templates.js';
import { FORGOT_PER_EMAIL, FORGOT_PER_IP, ForgotRateLimiter } from './forgot-rate-limiter.js';
import { InvitesService } from './invites.service.js';

/**
 * Recuperação de senha pelo próprio usuário. O pedido nunca diz se o e-mail tem conta: o limite
 * estourado também é descartado em silêncio, e o trabalho (consulta e envio) corre depois da
 * resposta, para o tempo de resposta não revelar nada.
 */
@Injectable()
export class PasswordResetService {
  private readonly log = new Logger(PasswordResetService.name);

  constructor(
    @Inject(PRISMA) private readonly prisma: BasePrismaClient,
    @Inject(MAILER) private readonly mailer: Mailer,
    private readonly invites: InvitesService,
    private readonly limiter: ForgotRateLimiter,
  ) {}

  /** Volta na hora; o envio, se couber, acontece em segundo plano. */
  request(email: string, ip: string | null): void {
    try {
      this.limiter.consume(`forgot:ip:${ip ?? 'desconhecido'}`, FORGOT_PER_IP);
      this.limiter.consume(`forgot:email:${email}`, FORGOT_PER_EMAIL);
    } catch {
      return; // excedente descartado em silêncio
    }
    void this.send(email).catch((e: Error) => this.log.warn(`redefinição de senha: ${e.message}`));
  }

  private async send(email: string): Promise<void> {
    const user = await this.prisma.user.findUnique({ where: { email } });
    if (!user?.passwordHash) return;
    const membership = await this.prisma.tenantMembership.findFirst({
      where: { userId: user.id, tenant: { status: 'ACTIVE' } },
      orderBy: { createdAt: 'asc' },
    });
    if (!membership) return;
    const link = await this.invites.create({
      tenantId: membership.tenantId,
      email: user.email,
      role: membership.role,
      purpose: 'PASSWORD_RESET',
      createdById: user.id,
    });
    await this.mailer.send(passwordResetMail({ to: user.email, link: link.url }));
  }
}
