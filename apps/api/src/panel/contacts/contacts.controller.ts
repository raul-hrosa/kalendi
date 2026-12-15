import {
  Body,
  Controller,
  Get,
  HttpStatus,
  Inject,
  Injectable,
  Param,
  Patch,
  Post,
  Query,
  Res,
} from '@nestjs/common';
import { ApiOperation, ApiTags } from '@nestjs/swagger';
import {
  contactDetailSchema,
  contactPageSchema,
  contactSchema,
  createContactRequestSchema,
  eraseContactRequestSchema,
  eraseContactResultSchema,
  ERROR_CODES,
  listContactsQuerySchema,
  patientExportSchema,
  updateContactRequestSchema,
  type ContactDetail,
  type ContactPage,
  type ContactView,
  type CreateContactRequest,
  type EraseContactResult,
  type ListContactsQuery,
  type PatientExport,
  type UpdateContactRequest,
} from '@rhrosa/contracts';
import type { Prisma, TenantScopedClient } from '@rhrosa/database';
import { AppError } from '../../common/errors/app-error.js';
import type { Response } from 'express';
import { AuditService } from '../../audit/audit.service.js';
import { MeetService } from '../../google/meet.service.js';
import { CurrentAuth } from '../../auth/auth.decorators.js';
import type { AuthInfo } from '../../auth/auth.types.js';
import { ApiPanelAuth, ApiZodBody, ApiZodOk, ApiZodQuery } from '../../common/openapi.js';
import { IdPipe, notFound } from '../../common/validation/id.pipe.js';
import { ZodValidationPipe } from '../../common/validation/zod-validation.pipe.js';
import { TENANT_PRISMA } from '../../database/database.module.js';
import { contactAppointmentInclude, iso, paginate, toContactAppointment } from '../views.js';

type ContactRow = Prisma.ContactGetPayload<object>;

function toContact(c: ContactRow): ContactView {
  return {
    id: c.id,
    name: c.name,
    phone: c.phone,
    email: c.email,
    paymentRule: c.paymentRule,
    createdAt: iso(c.createdAt),
    updatedAt: iso(c.updatedAt),
  };
}

const WEEKDAYS = ['Segundas', 'Terças', 'Quartas', 'Quintas', 'Sextas', 'Sábados', 'Domingos'];

/** Contatos (spec 7.4). Nascem pelo canal ou pelo cadastro de paciente; o painel edita nome e e-mail. */
@Injectable()
export class ContactsService {
  constructor(
    @Inject(TENANT_PRISMA) private readonly prisma: TenantScopedClient,
    private readonly audit: AuditService,
    private readonly meet: MeetService,
  ) {}

  async list(query: ListContactsQuery): Promise<ContactPage> {
    const search = query.search?.trim();
    // Paciente anonimizado (LGPD) não aparece mais.
    const where: Prisma.ContactWhereInput = {
      erasedAt: null,
      ...(search
        ? {
            OR: [
              { name: { contains: search, mode: 'insensitive' } },
              { phone: { contains: search.replace(/[^\d+]/g, '') || search } },
              { email: { contains: search, mode: 'insensitive' } },
            ],
          }
        : {}),
    };
    const cursor =
      query.cursor && (await this.prisma.contact.count({ where: { id: query.cursor } }))
        ? query.cursor
        : undefined;
    const rows = await this.prisma.contact.findMany({
      where,
      include: { _count: { select: { conversations: true, appointments: true } } },
      orderBy: [{ createdAt: 'desc' }, { id: 'desc' }],
      take: query.limit + 1,
      ...(cursor ? { cursor: { id: cursor }, skip: 1 } : {}),
    });
    const { page, nextCursor } = paginate(rows, query.limit);
    const summaries = await this.sessionSummaries(page.map((c) => c.id));
    return {
      items: page.map((c) => ({
        ...toContact(c),
        conversationCount: c._count.conversations,
        appointmentCount: c._count.appointments,
        ...summaries(c.id),
      })),
      nextCursor,
    };
  }

  /** Cadastro pelo painel; o telefone é único por empresa (409). */
  async create(tenantId: string, body: CreateContactRequest): Promise<ContactView> {
    if (await this.prisma.contact.count({ where: { phone: body.phone } })) {
      throw new AppError(
        ERROR_CODES.CONFLICT,
        'Já existe um paciente com este telefone',
        HttpStatus.CONFLICT,
        [{ path: 'phone', message: 'Já existe um paciente com este telefone' }],
      );
    }
    return toContact(
      await this.prisma.contact.create({
        data: {
          tenantId,
          phone: body.phone,
          name: body.name,
          email: body.email ?? null,
          paymentRule: body.paymentRule ?? null,
        },
      }),
    );
  }

  /** Próxima sessão, realizadas, valor a receber e série ativa, em consultas agregadas. */
  private async sessionSummaries(ids: string[]) {
    const empty = {
      nextSessionAt: null,
      completedCount: 0,
      receivable: { cents: 0, count: 0 },
      seriesLabel: null,
    };
    if (ids.length === 0) return () => empty;
    const [next, completed, unpaid, series] = await Promise.all([
      this.prisma.appointment.groupBy({
        by: ['contactId'],
        where: { contactId: { in: ids }, status: 'CONFIRMED', scheduledAt: { gt: new Date() } },
        _min: { scheduledAt: true },
      }),
      this.prisma.appointment.groupBy({
        by: ['contactId'],
        where: { contactId: { in: ids }, status: 'COMPLETED' },
        _count: { _all: true },
      }),
      this.prisma.appointment.groupBy({
        by: ['contactId', 'serviceId'],
        where: { contactId: { in: ids }, status: 'COMPLETED', paid: false },
        _count: { _all: true },
      }),
      this.prisma.appointmentSeries.findMany({
        where: { contactId: { in: ids }, endedAt: null },
        orderBy: { createdAt: 'desc' },
      }),
    ]);
    const serviceIds = [...new Set(unpaid.map((u) => u.serviceId))];
    const prices = new Map(
      (
        await this.prisma.service.findMany({
          where: { id: { in: serviceIds } },
          select: { id: true, price: true },
        })
      ).map((s) => [s.id, s.price ? Math.round(Number(s.price) * 100) : 0]),
    );
    return (id: string) => {
      const mine = unpaid.filter((u) => u.contactId === id);
      const latest = series.find((s) => s.contactId === id);
      return {
        nextSessionAt:
          next.find((n) => n.contactId === id)?._min.scheduledAt?.toISOString() ?? null,
        completedCount: completed.find((c) => c.contactId === id)?._count._all ?? 0,
        receivable: {
          cents: mine.reduce((sum, u) => sum + (prices.get(u.serviceId) ?? 0) * u._count._all, 0),
          count: mine.reduce((sum, u) => sum + u._count._all, 0),
        },
        seriesLabel: latest
          ? `${WEEKDAYS[latest.weekday - 1]}, ${latest.startTime} · ${latest.modality === 'ONLINE' ? 'online' : 'presencial'}`
          : null,
      };
    };
  }

  async detail(id: string): Promise<ContactDetail> {
    const c = await this.prisma.contact.findFirst({
      where: { id, erasedAt: null },
      include: {
        conversations: { orderBy: { lastMessageAt: 'desc' }, take: 20 },
        appointments: {
          include: contactAppointmentInclude,
          orderBy: { scheduledAt: 'desc' },
          take: 20,
        },
      },
    });
    if (!c) throw notFound('Contato');
    return {
      ...toContact(c),
      conversations: c.conversations.map((v) => ({
        id: v.id,
        status: v.status,
        mode: v.mode,
        lastMessageAt: iso(v.lastMessageAt),
        createdAt: iso(v.createdAt),
      })),
      appointments: c.appointments.map(toContactAppointment),
    };
  }

  async update(id: string, body: UpdateContactRequest): Promise<ContactView> {
    if (!(await this.prisma.contact.count({ where: { id, erasedAt: null } })))
      throw notFound('Contato');
    return toContact(await this.prisma.contact.update({ where: { id }, data: body }));
  }

  /**
   * Apaga o paciente (LGPD) sem apagar o financeiro: o cadastro vira "Paciente removido", as
   * sessões futuras são canceladas, as anotações e os motivos de cancelamento (texto livre) somem e conversas e links de acesso são apagados.
   * Valor, status e pagamento das sessões já feitas ficam como estão.
   */
  async erase(id: string, auth: AuthInfo): Promise<EraseContactResult> {
    const c = await this.prisma.contact.findFirst({ where: { id, erasedAt: null } });
    if (!c) throw notFound('Contato');
    const now = new Date();
    const future = {
      contactId: id,
      status: { in: ['CONFIRMED', 'PENDING'] as ('CONFIRMED' | 'PENDING')[] },
      scheduledAt: { gt: now },
    };
    const withEvent = await this.prisma.appointment.findMany({
      where: { ...future, googleEventId: { not: null } },
      select: { id: true },
    });
    const conversationIds = (
      await this.prisma.conversation.findMany({ where: { contactId: id }, select: { id: true } })
    ).map((v) => v.id);
    const byConversation = { conversationId: { in: conversationIds } };
    const [, cancelled] = await this.prisma.$transaction([
      this.prisma.appointment.updateMany({
        where: { contactId: id },
        data: { notes: null, conversationId: null, cancelReason: null },
      }),
      this.prisma.appointment.updateMany({
        where: future,
        data: { status: 'CANCELLED', cancelledAt: now, cancelReason: 'Paciente removido' },
      }),
      this.prisma.appointmentSeries.updateMany({
        where: { contactId: id, endedAt: null },
        data: { endedAt: now },
      }),
      this.prisma.message.deleteMany({ where: byConversation }),
      this.prisma.automationExecution.deleteMany({ where: byConversation }),
      this.prisma.automationEvent.deleteMany({ where: byConversation }),
      this.prisma.conversationOutcome.deleteMany({ where: byConversation }),
      this.prisma.conversation.deleteMany({ where: { contactId: id } }),
      ...(c.email
        ? [
            this.prisma.patientAccessToken.deleteMany({
              where: { email: { equals: c.email, mode: 'insensitive' as const } },
            }),
          ]
        : []),
      this.prisma.contact.update({
        where: { id },
        data: {
          name: 'Paciente removido',
          phone: `removido:${id}`,
          email: null,
          paymentRule: null,
          erasedAt: now,
        },
      }),
    ]);
    await this.meet.releaseMany(
      auth.tenantId!,
      withEvent.map((a) => a.id),
    );
    await this.audit.record({
      action: 'contact.erased',
      actorUserId: auth.userId,
      tenantId: auth.tenantId,
      metadata: {
        contactId: id,
        cancelledSessions: cancelled.count,
        conversations: conversationIds.length,
      },
    });
    return { erased: true, cancelledSessions: cancelled.count };
  }

  /** Tudo o que o sistema guarda sobre o paciente (LGPD). Paciente anonimizado: 404. */
  async export(id: string, auth: AuthInfo): Promise<PatientExport> {
    const c = await this.prisma.contact.findFirst({
      where: { id, erasedAt: null },
      include: {
        appointments: { orderBy: { scheduledAt: 'asc' } },
        appointmentSeries: { orderBy: { createdAt: 'asc' } },
      },
    });
    if (!c) throw notFound('Contato');
    await this.audit.record({
      action: 'contact.exported',
      actorUserId: auth.userId,
      tenantId: auth.tenantId,
      metadata: { contactId: id },
    });
    return {
      exportedAt: new Date().toISOString(),
      contact: {
        name: c.name,
        phone: c.phone,
        email: c.email,
        paymentRule: c.paymentRule,
        createdAt: iso(c.createdAt),
      },
      appointments: c.appointments.map((a) => ({
        id: a.id,
        scheduledAt: iso(a.scheduledAt),
        endsAt: iso(a.endsAt),
        status: a.status,
        modality: a.modality,
        paid: a.paid,
        notes: a.notes,
        cancelReason: a.cancelReason,
        meetUrl: a.meetUrl,
      })),
      series: c.appointmentSeries.map((s) => ({
        id: s.id,
        weekday: s.weekday,
        startTime: s.startTime,
        modality: s.modality,
        startsOn: iso(s.startsOn),
        sessionCount: s.sessionCount,
        endedAt: s.endedAt ? iso(s.endedAt) : null,
      })),
    };
  }
}

@ApiTags('contacts')
@ApiPanelAuth()
@Controller('contacts')
export class ContactsController {
  constructor(private readonly contacts: ContactsService) {}

  @Get()
  @ApiOperation({
    summary: 'Lista de contatos',
    description: 'Busca por nome, telefone ou e-mail.',
  })
  @ApiZodQuery(listContactsQuerySchema)
  @ApiZodOk(contactPageSchema)
  list(@Query(new ZodValidationPipe(listContactsQuerySchema)) query: ListContactsQuery) {
    return this.contacts.list(query);
  }

  @Post()
  @ApiOperation({
    summary: 'Cadastra um paciente',
    description: 'Telefone em formato internacional. Telefone já cadastrado na empresa: 409.',
  })
  @ApiZodBody(createContactRequestSchema)
  @ApiZodOk(contactSchema)
  create(
    @Body(new ZodValidationPipe(createContactRequestSchema)) body: CreateContactRequest,
    @CurrentAuth() auth: AuthInfo,
  ) {
    return this.contacts.create(auth.tenantId!, body);
  }

  @Get(':id')
  @ApiOperation({ summary: 'Detalhe do contato, com conversas e agendamentos' })
  @ApiZodOk(contactDetailSchema)
  detail(@Param('id', IdPipe) id: string) {
    return this.contacts.detail(id);
  }

  @Get(':id/export')
  @ApiOperation({
    summary: 'Exporta os dados do paciente (LGPD)',
    description:
      'Arquivo JSON com cadastro, sessões e atendimentos recorrentes. Paciente anonimizado: 404.',
  })
  @ApiZodOk(patientExportSchema)
  async export(
    @Param('id', IdPipe) id: string,
    @CurrentAuth() auth: AuthInfo,
    @Res({ passthrough: true }) res: Response,
  ) {
    const data = await this.contacts.export(id, auth);
    res.setHeader('Content-Disposition', `attachment; filename="paciente-${id}.json"`);
    return data;
  }

  @Post(':id/erase')
  @ApiOperation({
    summary: 'Apaga (anonimiza) o paciente (LGPD)',
    description:
      'Só ADMIN. Irreversível: remove a identidade, cancela as sessões futuras e apaga conversas e links de acesso. O financeiro é mantido.',
  })
  @ApiZodBody(eraseContactRequestSchema)
  @ApiZodOk(eraseContactResultSchema)
  erase(
    @Param('id', IdPipe) id: string,
    @Body(new ZodValidationPipe(eraseContactRequestSchema)) _body: unknown,
    @CurrentAuth() auth: AuthInfo,
  ) {
    if (auth.role !== 'ADMIN') {
      throw new AppError(
        ERROR_CODES.FORBIDDEN,
        'Só quem administra a conta pode apagar um paciente',
        HttpStatus.FORBIDDEN,
      );
    }
    return this.contacts.erase(id, auth);
  }

  @Patch(':id')
  @ApiOperation({ summary: 'Atualiza nome e e-mail' })
  @ApiZodBody(updateContactRequestSchema)
  @ApiZodOk(contactSchema)
  update(
    @Param('id', IdPipe) id: string,
    @Body(new ZodValidationPipe(updateContactRequestSchema)) body: UpdateContactRequest,
  ) {
    return this.contacts.update(id, body);
  }
}
