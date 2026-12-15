import { Body, Controller, Get, Param, Patch, Post, Query } from '@nestjs/common';
import { ApiOperation, ApiTags } from '@nestjs/swagger';
import {
  appointmentListSchema,
  appointmentSchema,
  availabilityQuerySchema,
  availabilitySchema,
  availableDatesQuerySchema,
  availableDatesSchema,
  cancelAppointmentRequestSchema,
  createAppointmentRequestSchema,
  listAppointmentsQuerySchema,
  rescheduleAppointmentRequestSchema,
  updateAppointmentRequestSchema,
  type AvailabilityQuery,
  type AvailableDatesQuery,
  type CreateAppointmentRequest,
  type RescheduleAppointmentRequest,
  type UpdateAppointmentRequest,
} from '@rhrosa/contracts';
import type { z } from 'zod';
import { CurrentAuth } from '../../auth/auth.decorators.js';
import type { AuthInfo } from '../../auth/auth.types.js';
import { ApiPanelAuth, ApiZodBody, ApiZodOk, ApiZodQuery } from '../../common/openapi.js';
import { IdPipe } from '../../common/validation/id.pipe.js';
import { ZodValidationPipe } from '../../common/validation/zod-validation.pipe.js';
import { AppointmentsService } from './appointments.service.js';

@ApiTags('appointments')
@ApiPanelAuth()
@Controller('appointments')
export class AppointmentsController {
  constructor(private readonly appointments: AppointmentsService) {}

  // Rotas fixas antes de ':id'.

  @Get('availability')
  @ApiOperation({
    summary: 'Horários livres no dia (spec 6)',
    description: 'Grade do expediente sem os ocupados; no painel não há antecedência mínima.',
  })
  @ApiZodQuery(availabilityQuerySchema)
  @ApiZodOk(availabilitySchema)
  availability(
    @Query(new ZodValidationPipe(availabilityQuerySchema)) query: AvailabilityQuery,
    @CurrentAuth() auth: AuthInfo,
  ) {
    return this.appointments.availability(auth.tenantId!, query.serviceId, query.date);
  }

  @Get('available-dates')
  @ApiOperation({ summary: 'Dias com vaga, de hoje até o horizonte da agenda' })
  @ApiZodQuery(availableDatesQuerySchema)
  @ApiZodOk(availableDatesSchema)
  availableDates(
    @Query(new ZodValidationPipe(availableDatesQuerySchema)) query: AvailableDatesQuery,
    @CurrentAuth() auth: AuthInfo,
  ) {
    return this.appointments.availableDates(auth.tenantId!, query.serviceId);
  }

  @Get()
  @ApiOperation({
    summary: 'Lista por período e status',
    description: 'from/to em data local (YYYY-MM-DD) ou ISO; status separado por vírgula.',
  })
  @ApiZodQuery(listAppointmentsQuerySchema)
  @ApiZodOk(appointmentListSchema)
  list(
    @Query(new ZodValidationPipe(listAppointmentsQuerySchema))
    query: z.output<typeof listAppointmentsQuerySchema>,
    @CurrentAuth() auth: AuthInfo,
  ) {
    return this.appointments.list(auth.tenantId!, query);
  }

  @Get(':id')
  @ApiOperation({ summary: 'Detalhe do agendamento' })
  @ApiZodOk(appointmentSchema)
  detail(@Param('id', IdPipe) id: string) {
    return this.appointments.detail(id);
  }

  @Post()
  @ApiOperation({
    summary: 'Criação manual (source ADMIN)',
    description:
      'Horário precisa estar na grade e no futuro (400). Conflito: 409 SLOT_UNAVAILABLE.',
  })
  @ApiZodBody(createAppointmentRequestSchema)
  @ApiZodOk(appointmentSchema)
  create(
    @Body(new ZodValidationPipe(createAppointmentRequestSchema)) body: CreateAppointmentRequest,
    @CurrentAuth() auth: AuthInfo,
  ) {
    return this.appointments.create(auth.tenantId!, body);
  }

  @Patch(':id')
  @ApiOperation({ summary: 'Atualiza status (confirmado, realizado, não compareceu) e notas' })
  @ApiZodBody(updateAppointmentRequestSchema)
  @ApiZodOk(appointmentSchema)
  update(
    @Param('id', IdPipe) id: string,
    @Body(new ZodValidationPipe(updateAppointmentRequestSchema)) body: UpdateAppointmentRequest,
  ) {
    return this.appointments.update(id, body);
  }

  @Post(':id/reschedule')
  @ApiOperation({
    summary: 'Remarca só esta sessão (as outras do atendimento recorrente não mudam)',
    description: 'Horário indisponível: 409 SLOT_UNAVAILABLE. Cancelada ou realizada: 409 CONFLICT.',
  })
  @ApiZodBody(rescheduleAppointmentRequestSchema)
  @ApiZodOk(appointmentSchema)
  reschedule(
    @Param('id', IdPipe) id: string,
    @Body(new ZodValidationPipe(rescheduleAppointmentRequestSchema))
    body: RescheduleAppointmentRequest,
    @CurrentAuth() auth: AuthInfo,
  ) {
    return this.appointments.reschedule(auth.tenantId!, id, body);
  }

  @Patch(':id/cancel')
  @ApiOperation({ summary: 'Cancela (libera o horário); registrado na auditoria' })
  @ApiZodBody(cancelAppointmentRequestSchema)
  @ApiZodOk(appointmentSchema)
  cancel(
    @Param('id', IdPipe) id: string,
    @Body(new ZodValidationPipe(cancelAppointmentRequestSchema))
    body: z.output<typeof cancelAppointmentRequestSchema>,
    @CurrentAuth() auth: AuthInfo,
  ) {
    return this.appointments.cancel(id, body.reason, auth);
  }
}
