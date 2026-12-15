import { HttpStatus, Inject, Injectable } from '@nestjs/common';
import {
  ERROR_CODES,
  type Availability,
  type AvailableDates,
  type PublicBookingRequest,
  type PublicProfile,
} from '@rhrosa/contracts';
import type { BasePrismaClient, TenantScopedClient } from '@rhrosa/database';
import {
  addDays,
  availableDays,
  formatTime,
  horizonRange,
  localDate,
  slotsForDay,
  zonedTimeToUtc,
} from '@rhrosa/engine';
import { isReadOnly } from '../billing/billing.service.js';
import { loadBusy } from '../automation/ports.js';
import { loadTenant } from '../automation/tenant-loader.js';
import { AppError } from '../common/errors/app-error.js';
import { TenantContext } from '../common/context/tenant-context.service.js';
import { notFound } from '../common/validation/id.pipe.js';
import { ENV, type Env } from '../config/env.js';
import { PRISMA, TENANT_PRISMA } from '../database/database.module.js';
import { MAILER, type Mailer } from '../mail/mailer.js';
import {
  formatWhen,
  newRequestMail,
  requestReceivedMail,
} from '../mail/templates.js';
import { expirePending } from '../panel/appointments/pending-expiry.js';
import {
  MAX_PENDING_PER_PHONE,
  PublicRateLimiter,
  REQUESTS_PER_IP,
  REQUESTS_PER_PHONE,
  REQUESTS_PER_TENANT,
} from './public-rate-limiter.js';

const EXCLUSION_VIOLATION = /23P01|exclusion constraint|appointments_no_overlap/i;

/** Mesma resposta para endereço inexistente, link desligado, empresa que não é psicólogo ou assinatura vencida. */
const unavailable = () =>
  new AppError(ERROR_CODES.NOT_FOUND, 'Esta agenda não está disponível', HttpStatus.NOT_FOUND);

const slotUnavailable = () =>
  new AppError(
    ERROR_CODES.SLOT_UNAVAILABLE,
    'Esse horário não está mais disponível',
    HttpStatus.CONFLICT,
  );

export interface PublicTenant {
  id: string;
  name: string;
  slug: string;
  timezone: string;
}

/** Link público de agendamento do psicólogo: perfil, horários livres e pedido de sessão. */
@Injectable()
export class PublicBookingService {
  private readonly webOrigin: string;

  constructor(
    @Inject(PRISMA) private readonly base: BasePrismaClient,
    @Inject(TENANT_PRISMA) private readonly prisma: TenantScopedClient,
    @Inject(MAILER) private readonly mailer: Mailer,
    @Inject(ENV) env: Env,
    private readonly tenantContext: TenantContext,
    private readonly limiter: PublicRateLimiter,
  ) {
    this.webOrigin = env.WEB_ORIGIN.replace(/\/+$/, '');
  }

  /** Empresa do endereço, ou o 404 único de "agenda indisponível". */
  async resolve(slug: string): Promise<PublicTenant> {
    const tenant = await this.base.tenant.findUnique({
      where: { slug },
      select: {
        id: true,
        name: true,
        slug: true,
        timezone: true,
        businessType: true,
        status: true,
        settings: { select: { publicBookingEnabled: true } },
        subscription: { select: { status: true, trialEndsAt: true } },
      },
    });
    if (
      !tenant ||
      tenant.businessType !== 'PSYCHOLOGIST' ||
      tenant.status !== 'ACTIVE' ||
      !tenant.settings?.publicBookingEnabled ||
      (tenant.subscription && isReadOnly(tenant.subscription))
    ) {
      throw unavailable();
    }
    return { id: tenant.id, name: tenant.name, slug: tenant.slug, timezone: tenant.timezone };
  }

  async profile(slug: string): Promise<PublicProfile> {
    const t = await this.resolve(slug);
    return this.tenantContext.run(t.id, async () => {
      const [services, settings] = await Promise.all([
        this.prisma.service.findMany({ where: { active: true }, orderBy: { name: 'asc' } }),
        this.prisma.tenantSettings.findFirstOrThrow(),
      ]);
      return {
        name: t.name,
        slug: t.slug,
        timezone: t.timezone,
        horizonDays: settings.bookingHorizonDays,
        services: services.map((s) => ({ id: s.id, name: s.name, durationMinutes: s.durationMinutes })),
      };
    });
  }

  async availableDates(slug: string, serviceId: string): Promise<AvailableDates> {
    const t = await this.resolve(slug);
    return this.tenantContext.run(t.id, () =>
      this.prisma.$transaction(async (tx) => {
        const now = new Date();
        await expirePending(tx, now);
        const service = await tx.service.findFirst({ where: { id: serviceId, active: true } });
        if (!service) throw notFound('Serviço');
        const { rules } = await loadTenant(tx, t.id);
        const { from, to } = horizonRange(rules, now);
        const dates = availableDays(
          rules,
          service.durationMinutes,
          now,
          await loadBusy(tx, from, to),
          rules.bookingHorizonDays,
        );
        return { serviceId, timezone: rules.timezone, dates };
      }),
    );
  }

  async availability(slug: string, serviceId: string, date: string): Promise<Availability> {
    const t = await this.resolve(slug);
    return this.tenantContext.run(t.id, () =>
      this.prisma.$transaction(async (tx) => {
        const now = new Date();
        await expirePending(tx, now);
        const service = await tx.service.findFirst({ where: { id: serviceId, active: true } });
        if (!service) throw notFound('Serviço');
        const { rules } = await loadTenant(tx, t.id);
        const { from, to } = horizonRange(rules, now);
        const busy = await loadBusy(
          tx,
          zonedTimeToUtc(date, '00:00', rules.timezone),
          zonedTimeToUtc(addDays(date, 1), '00:00', rules.timezone),
        );
        const slots = slotsForDay(rules, date, service.durationMinutes, now, busy).filter(
          (s) => s >= from && s < to,
        );
        return {
          serviceId,
          date,
          timezone: rules.timezone,
          slots: slots.map((s) => ({ startsAt: s.toISOString(), time: formatTime(s, rules.timezone) })),
        };
      }),
    );
  }

  /**
   * Cria um pedido pendente. Descartes silenciosos (campo isca, excesso de pendentes do telefone)
   * respondem igual a sucesso; conflito de horário é 409.
   */
  async request(slug: string, body: PublicBookingRequest, ip: string | null): Promise<{ ok: true }> {
    this.limiter.consume(`pub:ip:${ip ?? 'unknown'}`, REQUESTS_PER_IP);
    const t = await this.resolve(slug);
    this.limiter.consume(`pub:tenant:${t.id}`, REQUESTS_PER_TENANT);
    this.limiter.consume(`pub:phone:${t.id}:${body.phone}`, REQUESTS_PER_PHONE);
    if (body.website) return { ok: true };

    const created = await this.tenantContext.run(t.id, async () => {
      const now = new Date();
      // Transação própria: um 400 ou 409 abaixo não pode desfazer a expiração.
      await this.prisma.$transaction((tx) => expirePending(tx, now));
      return this.prisma.$transaction(async (tx) => {
        const service = await tx.service.findFirst({ where: { id: body.serviceId, active: true } });
        if (!service) throw notFound('Serviço');

        const { rules } = await loadTenant(tx, t.id);
        const startsAt = new Date(body.startsAt);
        const endsAt = new Date(startsAt.getTime() + service.durationMinutes * 60_000);
        const { from, to } = horizonRange(rules, now);
        const onGrid = slotsForDay(rules, localDate(startsAt, rules.timezone), service.durationMinutes, now, [])
          .map((d) => d.getTime())
          .includes(startsAt.getTime());
        if (!onGrid || startsAt < from || startsAt >= to) {
          throw new AppError(ERROR_CODES.VALIDATION_FAILED, 'Escolha um horário da lista de disponíveis', 400, [
            { path: 'startsAt', message: 'Horário indisponível' },
          ]);
        }
        if ((await loadBusy(tx, startsAt, endsAt)).length > 0) throw slotUnavailable();

        await tx.contact.createMany({
          data: [{ tenantId: t.id, phone: body.phone, name: body.name, email: body.email }],
          skipDuplicates: true,
        });
        const contact = await tx.contact.findUniqueOrThrow({
          where: { tenantId_phone: { tenantId: t.id, phone: body.phone } },
        });
        // Cadastro existente nunca é sobrescrito: só preenche o que está vazio.
        const fill = {
          ...(contact.name ? {} : { name: body.name }),
          ...(contact.email ? {} : { email: body.email }),
        };
        const email = contact.email ?? body.email;
        if (Object.keys(fill).length > 0) {
          await tx.contact.update({ where: { id: contact.id }, data: fill });
        }

        const pending = await tx.appointment.count({ where: { contactId: contact.id, status: 'PENDING' } });
        if (pending >= MAX_PENDING_PER_PHONE) return null;

        await tx.$executeRawUnsafe('SAVEPOINT public_request');
        try {
          await tx.appointment.create({
            data: {
              tenantId: t.id,
              contactId: contact.id,
              serviceId: service.id,
              source: 'PUBLIC_LINK',
              status: 'PENDING',
              scheduledAt: startsAt,
              endsAt,
              modality: body.modality,
            },
          });
          await tx.$executeRawUnsafe('RELEASE SAVEPOINT public_request');
        } catch (error) {
          await tx.$executeRawUnsafe('ROLLBACK TO SAVEPOINT public_request');
          if (EXCLUSION_VIOLATION.test(String((error as Error).message))) throw slotUnavailable();
          throw error;
        }
        return { email, whenText: formatWhen(startsAt, rules.timezone) };
      });
    });

    if (created) await this.notify(t.id, created.email, created.whenText);
    return { ok: true };
  }

  /** Avisos depois do commit: uma falha de e-mail nunca desfaz nem atrasa o pedido. */
  private async notify(tenantId: string, patientEmail: string, whenText: string): Promise<void> {
    const admin = await this.base.tenantMembership.findFirst({
      where: { tenantId, role: 'ADMIN' },
      orderBy: { createdAt: 'asc' },
      select: { user: { select: { email: true } } },
    });
    const mails = [
      requestReceivedMail({ to: patientEmail, whenText }),
      ...(admin
        ? [newRequestMail({ to: admin.user.email, whenText, panelUrl: `${this.webOrigin}/painel/pedidos` })]
        : []),
    ];
    await Promise.all(mails.map((m) => this.mailer.send(m).catch(() => undefined)));
  }
}
