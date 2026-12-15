import { HttpStatus, Inject, Injectable } from '@nestjs/common';
import {
  ERROR_CODES,
  type AppointmentList,
  type AppointmentView,
  type ApproveAppointmentRequest,
  type Availability,
  type AvailableDates,
  type CreateAppointmentRequest,
  type PaymentRule,
  type RescheduleAppointmentRequest,
  type UpdateAppointmentRequest,
  type listAppointmentsQuerySchema,
} from '@rhrosa/contracts';
import type { TenantScopedClient } from '@rhrosa/database';
import {
  addDays,
  availableDays,
  formatTime,
  horizonRange,
  localDate,
  slotsForDay,
  zonedTimeToUtc,
  type AvailabilityRules,
} from '@rhrosa/engine';
import type { z } from 'zod';
import { AuditService } from '../../audit/audit.service.js';
import { GoogleConnectionService } from '../../google/google-connection.service.js';
import { MeetService } from '../../google/meet.service.js';
import { loadBusy } from '../../automation/ports.js';
import { loadTenant } from '../../automation/tenant-loader.js';
import type { AuthInfo } from '../../auth/auth.types.js';
import { AppError } from '../../common/errors/app-error.js';
import { notFound } from '../../common/validation/id.pipe.js';
import { TENANT_PRISMA } from '../../database/database.module.js';
import type { TenantTx } from '../../database/types.js';
import { appointmentInclude, toAppointment } from '../views.js';
import { MAILER, type Mailer } from '../../mail/mailer.js';
import {
  formatWhen,
  requestApprovedMail,
  requestDeclinedMail,
  sessionCancelledMail,
  sessionRescheduledMail,
} from '../../mail/templates.js';
import { paymentChange } from './payment-change.js';
import { expirePending } from './pending-expiry.js';
import { EXCLUSION_VIOLATION } from '../../common/slot-conflict.js';

type ListQuery = z.output<typeof listAppointmentsQuerySchema>;

const LOCAL_DATE = /^\d{4}-\d{2}-\d{2}$/;

const slotUnavailable = () =>
  new AppError(
    ERROR_CODES.SLOT_UNAVAILABLE,
    'Esse horário não está mais disponível',
    HttpStatus.CONFLICT,
  );

const conflict = (message: string) =>
  new AppError(ERROR_CODES.CONFLICT, message, HttpStatus.CONFLICT);

/**
 * Regras da agenda no painel: a mesma grade do bot (expediente, intervalo, duração),
 * sem antecedência mínima nem horizonte, que são regras do atendimento automático.
 */
function adminRules(rules: AvailabilityRules): AvailabilityRules {
  return { ...rules, minLeadMinutes: 0 };
}

/** Agendamentos do painel (spec 7.6). */
@Injectable()
export class AppointmentsService {
  constructor(
    @Inject(TENANT_PRISMA) private readonly prisma: TenantScopedClient,
    private readonly audit: AuditService,
    @Inject(MAILER) private readonly mailer: Mailer,
    private readonly meet: MeetService,
    private readonly google: GoogleConnectionService,
  ) {}

  async list(tenantId: string, query: ListQuery): Promise<AppointmentList> {
    await this.prisma.$transaction((tx) => expirePending(tx, new Date()));
    const { timezone } = await this.prisma.tenant.findUniqueOrThrow({ where: { id: tenantId } });
    const today = localDate(new Date(), timezone);
    const from = toInstant(query.from ?? today, timezone, 'start');
    const to = query.to
      ? toInstant(query.to, timezone, 'end')
      : new Date(from.getTime() + 30 * 24 * 60 * 60_000);
    const rows = await this.prisma.appointment.findMany({
      where: {
        scheduledAt: { gte: from, lt: to },
        ...(query.status ? { status: { in: query.status } } : {}),
        ...(query.paid === undefined ? {} : { paid: query.paid }),
      },
      include: appointmentInclude,
      orderBy: [{ scheduledAt: 'asc' }, { id: 'asc' }],
      take: query.limit,
    });
    // Completa, sem segurar a resposta, os links que faltam nesta janela (até 10).
    void this.meet
      .backfillWeek(tenantId, from, to, 10)
      .catch(() => undefined);
    return { items: rows.map(toAppointment) };
  }

  async detail(id: string): Promise<AppointmentView> {
    const row = await this.prisma.appointment.findUnique({
      where: { id },
      include: appointmentInclude,
    });
    if (!row) throw notFound('Agendamento');
    return toAppointment(row);
  }

  /** Criação manual (source ADMIN): valida a grade e o conflito; 409 SLOT_UNAVAILABLE. */
  async create(tenantId: string, body: CreateAppointmentRequest): Promise<AppointmentView> {
    const now = new Date();
    const id = await this.prisma.$transaction(async (tx) => {
      const service = await tx.service.findUnique({ where: { id: body.serviceId } });
      if (!service) throw notFound('Serviço');
      if (!service.active) {
        throw new AppError(ERROR_CODES.VALIDATION_FAILED, 'Este serviço está desativado', 400);
      }
      const contactId = await this.resolveContact(tx, tenantId, body);

      const { rules } = await loadTenant(tx, tenantId);
      const startsAt = new Date(body.startsAt);
      const endsAt = new Date(startsAt.getTime() + service.durationMinutes * 60_000);
      const day = localDate(startsAt, rules.timezone);
      const onGrid = slotsForDay(adminRules(rules), day, service.durationMinutes, now, [])
        .map((d) => d.getTime())
        .includes(startsAt.getTime());
      if (!onGrid) {
        throw new AppError(
          ERROR_CODES.VALIDATION_FAILED,
          'Horário fora da grade de atendimento ou no passado',
          400,
          [{ path: 'startsAt', message: 'Escolha um horário da lista de disponíveis' }],
        );
      }
      if ((await loadBusy(tx, startsAt, endsAt)).length > 0) throw slotUnavailable();

      await tx.$executeRawUnsafe('SAVEPOINT manual_booking');
      try {
        const created = await tx.appointment.create({
          data: {
            tenantId,
            contactId,
            serviceId: service.id,
            source: 'ADMIN',
            scheduledAt: startsAt,
            endsAt,
            notes: body.notes || null,
            modality: body.modality,
          },
          select: { id: true },
        });
        await tx.$executeRawUnsafe('RELEASE SAVEPOINT manual_booking');
        return created.id;
      } catch (error) {
        await tx.$executeRawUnsafe('ROLLBACK TO SAVEPOINT manual_booking');
        if (EXCLUSION_VIOLATION.test(String((error as Error).message))) throw slotUnavailable();
        throw error;
      }
    });
    await this.meet.ensureLink(tenantId, id);
    return this.detail(id);
  }

  async update(
    tenantId: string,
    id: string,
    body: UpdateAppointmentRequest,
  ): Promise<AppointmentView> {
    const current = await this.prisma.appointment.findUnique({ where: { id } });
    if (!current) throw notFound('Agendamento');
    if (current.status === 'CANCELLED' && body.status) {
      throw conflict('Agendamento cancelado não muda de status; crie um novo');
    }
    const nextStatus = body.status ?? current.status;
    if (body.paid === true && nextStatus !== 'COMPLETED') {
      throw conflict('Só uma sessão realizada pode ser marcada como paga');
    }
    const { paid: requestedPaid, ...rest } = body;
    const payment = paymentChange({
      currentStatus: current.status,
      currentPaid: current.paid,
      nextStatus,
      requestedPaid,
      rule: await this.paymentRuleOf(current.contactId, requestedPaid, current.status, nextStatus),
      now: new Date(),
    });
    await this.prisma.appointment.update({ where: { id }, data: { ...rest, ...(payment ?? {}) } });
    await this.syncMeetAfterUpdate(tenantId, current, body, nextStatus);
    return this.detail(id);
  }

  /**
   * Mantém o evento do Meet coerente com a edição. O link colado à mão sempre vence:
   * apaga o evento e fica o link do psicólogo. Presencial apaga evento e link.
   */
  private async syncMeetAfterUpdate(
    tenantId: string,
    current: { id: string; status: string; modality: string; googleEventId: string | null },
    body: UpdateAppointmentRequest,
    nextStatus: string,
  ): Promise<void> {
    if (current.googleEventId) {
      if (body.modality === 'IN_PERSON') {
        await this.meet.release(tenantId, current.id, { clearLink: true });
      } else if (body.meetUrl !== undefined) {
        await this.meet.release(tenantId, current.id, { clearLink: false });
      }
    }
    const becameConfirmed = nextStatus === 'CONFIRMED' && current.status !== 'CONFIRMED';
    const becameOnline = body.modality === 'ONLINE' && current.modality !== 'ONLINE';
    if (becameConfirmed || becameOnline) await this.meet.ensureLink(tenantId, current.id);
  }

  /** Regra de pagamento do paciente, ou o padrão da empresa. Só é consultada quando pode importar. */
  private async paymentRuleOf(
    contactId: string,
    requestedPaid: boolean | undefined,
    currentStatus: string,
    nextStatus: string,
  ): Promise<PaymentRule> {
    if (requestedPaid !== undefined || nextStatus !== 'COMPLETED' || currentStatus === 'COMPLETED') {
      return 'PAY_LATER';
    }
    const contact = await this.prisma.contact.findUnique({ where: { id: contactId } });
    if (contact?.paymentRule) return contact.paymentRule;
    const settings = await this.prisma.tenantSettings.findFirstOrThrow();
    return settings.defaultPaymentRule;
  }

  /**
   * Remarca só esta sessão para outro horário da grade. Horário ocupado, igual ao atual,
   * no passado ou fora da grade: 409 SLOT_UNAVAILABLE. Sessão cancelada ou realizada: 409 CONFLICT.
   */
  async reschedule(
    tenantId: string,
    id: string,
    body: RescheduleAppointmentRequest,
  ): Promise<AppointmentView> {
    await this.prisma.$transaction(async (tx) => {
      const current = await tx.appointment.findUnique({
        where: { id },
        include: { service: true },
      });
      if (!current) throw notFound('Agendamento');
      if (current.status !== 'CONFIRMED') {
        throw conflict('Só uma sessão confirmada pode ser remarcada');
      }
      const startsAt = new Date(body.startsAt);
      if (startsAt.getTime() === current.scheduledAt.getTime()) throw slotUnavailable();
      const endsAt = new Date(startsAt.getTime() + current.service.durationMinutes * 60_000);

      const { rules } = await loadTenant(tx, tenantId);
      const day = localDate(startsAt, rules.timezone);
      const onGrid = slotsForDay(
        adminRules(rules),
        day,
        current.service.durationMinutes,
        new Date(),
        [],
      )
        .map((d) => d.getTime())
        .includes(startsAt.getTime());
      if (!onGrid) throw slotUnavailable();

      // A própria sessão (no horário antigo) não conta como ocupação.
      const busy = (await loadBusy(tx, startsAt, endsAt)).filter(
        (b) =>
          b.start.getTime() !== current.scheduledAt.getTime() ||
          b.end.getTime() !== current.endsAt.getTime(),
      );
      if (busy.length > 0) throw slotUnavailable();

      await tx.$executeRawUnsafe('SAVEPOINT reschedule');
      try {
        await tx.appointment.update({ where: { id }, data: { scheduledAt: startsAt, endsAt } });
        await tx.$executeRawUnsafe('RELEASE SAVEPOINT reschedule');
      } catch (error) {
        await tx.$executeRawUnsafe('ROLLBACK TO SAVEPOINT reschedule');
        if (EXCLUSION_VIOLATION.test(String((error as Error).message))) throw slotUnavailable();
        throw error;
      }
    });
    await this.meet.onMoved(tenantId, id);
    await this.notifyPatient(id, 'rescheduled');
    return this.detail(id);
  }

  async cancel(id: string, reason: string | undefined, auth: AuthInfo): Promise<AppointmentView> {
    const current = await this.prisma.appointment.findUnique({ where: { id } });
    if (!current) throw notFound('Agendamento');
    if (current.status !== 'CANCELLED' && current.status !== 'CONFIRMED') {
      throw conflict('Só uma sessão confirmada pode ser cancelada');
    }
    if (current.status === 'CONFIRMED') {
      await this.prisma.appointment.update({
        where: { id },
        data: { status: 'CANCELLED', cancelledAt: new Date(), cancelReason: reason || null },
      });
      await this.audit.record({
        action: 'appointment.cancelled',
        actorUserId: auth.userId,
        tenantId: auth.tenantId,
        metadata: {
          appointmentId: id,
          previousStatus: current.status,
          scheduledAt: current.scheduledAt.toISOString(),
          ...(reason ? { reason } : {}),
        },
      });
      await this.meet.onCancelled(auth.tenantId!, id);
      await this.notifyPatient(id, 'cancelled');
    }
    return this.detail(id);
  }

  /**
   * Avisa o paciente por e-mail de uma remarcação ou cancelamento feito pelo psicólogo. Sem e-mail
   * no cadastro nada sai; falha do envio nunca desfaz a ação.
   */
  private async notifyPatient(id: string, kind: 'rescheduled' | 'cancelled'): Promise<void> {
    try {
      const a = await this.prisma.appointment.findUnique({
        where: { id },
        select: {
          scheduledAt: true,
          modality: true,
          meetUrl: true,
          contact: { select: { email: true } },
        },
      });
      const to = a?.contact.email;
      if (!a || !to) return;
      const { timezone } = await this.prisma.tenant.findFirstOrThrow({ select: { timezone: true } });
      const whenText = formatWhen(a.scheduledAt, timezone);
      await this.mailer
        .send(
          kind === 'rescheduled'
            ? sessionRescheduledMail({ to, whenText, modality: a.modality, meetUrl: a.meetUrl })
            : sessionCancelledMail({ to, whenText }),
        )
        .catch(() => undefined);
    } catch {
      // O aviso é cortesia: o psicólogo já fez a ação.
    }
  }

  /** Aprova um pedido do link público: vira confirmada e o paciente recebe o e-mail. */
  async approve(
    id: string,
    body: ApproveAppointmentRequest,
    auth: AuthInfo,
  ): Promise<AppointmentView> {
    const decided = await this.respond(id, 'CONFIRMED', body.meetUrl);
    await this.audit.record({
      action: 'appointment.approved',
      actorUserId: auth.userId,
      tenantId: auth.tenantId,
      metadata: { appointmentId: id, scheduledAt: decided.startsAt.toISOString() },
    });
    // O evento nasce antes do e-mail, para o link do Meet já ir nele.
    if (decided.modality === 'ONLINE' && !decided.meetUrl) {
      await this.meet.ensureLink(auth.tenantId!, id);
    }
    const meetUrl =
      decided.modality === 'ONLINE'
        ? (await this.prisma.appointment.findUnique({ where: { id }, select: { meetUrl: true } }))?.meetUrl ?? null
        : null;
    if (decided.email) {
      await this.mailer
        .send(
          requestApprovedMail({
            to: decided.email,
            whenText: formatWhen(decided.startsAt, decided.timezone),
            modality: decided.modality,
            meetUrl,
          }),
        )
        .catch(() => undefined);
    }
    return this.detail(id);
  }

  /** Gera o link do Meet de uma sessão online confirmada que ainda não tem um. */
  async generateMeet(tenantId: string, id: string): Promise<AppointmentView> {
    const current = await this.prisma.appointment.findUnique({ where: { id } });
    if (!current) throw notFound('Agendamento');
    if (current.status !== 'CONFIRMED' || current.modality !== 'ONLINE') {
      throw conflict('Só uma sessão online confirmada recebe link do Meet');
    }
    if (current.meetUrl) throw conflict('Esta sessão já tem um link');
    if (!(await this.google.load(tenantId))) {
      throw new AppError(
        ERROR_CODES.INTERNAL,
        'Conecte a conta Google em Configurações para gerar o link',
        HttpStatus.SERVICE_UNAVAILABLE,
      );
    }
    if ((await this.meet.ensureLink(tenantId, id)) === 'FAILED') {
      throw new AppError(
        ERROR_CODES.INTERNAL,
        'Não foi possível gerar o link agora. Tente de novo em instantes',
        HttpStatus.SERVICE_UNAVAILABLE,
      );
    }
    return this.detail(id);
  }

  /** Recusa um pedido do link público: o horário volta a ficar livre e o paciente é avisado. */
  async decline(id: string, auth: AuthInfo): Promise<AppointmentView> {
    const decided = await this.respond(id, 'DECLINED');
    await this.audit.record({
      action: 'appointment.declined',
      actorUserId: auth.userId,
      tenantId: auth.tenantId,
      metadata: { appointmentId: id, scheduledAt: decided.startsAt.toISOString() },
    });
    if (decided.email) {
      await this.mailer
        .send(
          requestDeclinedMail({
            to: decided.email,
            whenText: formatWhen(decided.startsAt, decided.timezone),
          }),
        )
        .catch(() => undefined);
    }
    return this.detail(id);
  }

  /** Só um pedido ainda pendente muda; um pedido de mais de 48 horas expira antes da checagem. */
  private async respond(id: string, next: 'CONFIRMED' | 'DECLINED', meetUrl?: string) {
    const now = new Date();
    // Transação própria: se a resposta falhar com 409, a expiração já está gravada.
    await this.prisma.$transaction((tx) => expirePending(tx, now));
    return this.prisma.$transaction(async (tx) => {
      const current = await tx.appointment.findUnique({
        where: { id },
        include: { contact: { select: { email: true } } },
      });
      if (!current) throw notFound('Agendamento');
      if (current.status !== 'PENDING') {
        throw conflict(
          current.status === 'EXPIRED'
            ? 'Este pedido expirou e o horário foi liberado'
            : 'Só um pedido pendente pode ser respondido',
        );
      }
      const keepMeet = next === 'CONFIRMED' && current.modality === 'ONLINE' && meetUrl;
      await tx.appointment.update({
        where: { id },
        data:
          next === 'CONFIRMED'
            ? { status: 'CONFIRMED', ...(keepMeet ? { meetUrl } : {}) }
            : { status: 'DECLINED', cancelledAt: now },
      });
      const { timezone } = await tx.tenant.findUniqueOrThrow({ where: { id: current.tenantId } });
      return {
        email: current.contact.email,
        startsAt: current.scheduledAt,
        modality: current.modality,
        meetUrl: keepMeet ? meetUrl : null,
        timezone,
      };
    });
  }

  /** Horários livres no dia (spec 6), com os ocupados do banco. */
  async availability(tenantId: string, serviceId: string, date: string): Promise<Availability> {
    return this.prisma.$transaction(async (tx) => {
      const service = await this.findService(tx, serviceId);
      const { rules } = await loadTenant(tx, tenantId);
      const busy = await loadBusy(
        tx,
        zonedTimeToUtc(date, '00:00', rules.timezone),
        zonedTimeToUtc(addDays(date, 1), '00:00', rules.timezone),
      );
      const slots = slotsForDay(adminRules(rules), date, service.durationMinutes, new Date(), busy);
      return {
        serviceId,
        date,
        timezone: rules.timezone,
        slots: slots.map((s) => ({
          startsAt: s.toISOString(),
          time: formatTime(s, rules.timezone),
        })),
      };
    });
  }

  /** Dias com vaga, de hoje até o horizonte da agenda. */
  async availableDates(tenantId: string, serviceId: string): Promise<AvailableDates> {
    return this.prisma.$transaction(async (tx) => {
      const service = await this.findService(tx, serviceId);
      const { rules } = await loadTenant(tx, tenantId);
      const now = new Date();
      const { from, to } = horizonRange(rules, now);
      const dates = availableDays(
        adminRules(rules),
        service.durationMinutes,
        now,
        await loadBusy(tx, from, to),
        rules.bookingHorizonDays,
      );
      return { serviceId, timezone: rules.timezone, dates };
    });
  }

  private async findService(tx: TenantTx, id: string) {
    const service = await tx.service.findUnique({ where: { id } });
    if (!service) throw notFound('Serviço');
    return service;
  }

  /** Contato existente (por id) ou encontrado/criado pelo telefone. */
  private async resolveContact(
    tx: TenantTx,
    tenantId: string,
    body: CreateAppointmentRequest,
  ): Promise<string> {
    if (body.contactId) {
      const contact = await tx.contact.findFirst({ where: { id: body.contactId, erasedAt: null } });
      if (!contact) throw notFound('Contato');
      return contact.id;
    }
    const { name, phone } = body.contact!;
    const contact = await tx.contact.upsert({
      where: { tenantId_phone: { tenantId, phone } },
      create: { tenantId, phone, name },
      update: {},
    });
    if (!contact.name) await tx.contact.update({ where: { id: contact.id }, data: { name } });
    return contact.id;
  }
}

/** Data local (dia inteiro no fuso da empresa) ou instante ISO. */
function toInstant(value: string, timezone: string, edge: 'start' | 'end'): Date {
  if (!LOCAL_DATE.test(value)) return new Date(value);
  return zonedTimeToUtc(edge === 'start' ? value : addDays(value, 1), '00:00', timezone);
}
