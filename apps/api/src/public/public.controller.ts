import { Body, Controller, Get, HttpCode, HttpStatus, Ip, Param, Post, Query } from '@nestjs/common';
import { ApiOperation, ApiTags } from '@nestjs/swagger';
import {
  availabilityQuerySchema,
  availabilitySchema,
  availableDatesQuerySchema,
  availableDatesSchema,
  publicAccessRequestSchema,
  publicBookingRequestSchema,
  publicOkSchema,
  publicProfileSchema,
  type AvailabilityQuery,
  type AvailableDatesQuery,
  type PublicAccessRequest,
  type PublicBookingRequest,
} from '@rhrosa/contracts';
import { Public } from '../auth/auth.decorators.js';
import { ApiZodBody, ApiZodOk, ApiZodQuery } from '../common/openapi.js';
import { ZodValidationPipe } from '../common/validation/zod-validation.pipe.js';
import { PatientAccessService } from './patient-access.service.js';
import { PublicBookingService } from './public-booking.service.js';

/** Link público do psicólogo: sem login. O paciente só vê horários livres, nunca outros pacientes. */
@ApiTags('public')
@Public()
@Controller('public/psychologists/:slug')
export class PublicController {
  constructor(
    private readonly booking: PublicBookingService,
    private readonly patientAccess: PatientAccessService,
  ) {}

  @Get()
  @ApiOperation({ summary: 'Nome, serviços e janela de agendamento do psicólogo' })
  @ApiZodOk(publicProfileSchema)
  profile(@Param('slug') slug: string) {
    return this.booking.profile(slug);
  }

  @Get('available-dates')
  @ApiOperation({ summary: 'Dias com horário livre (antecedência mínima e janela da empresa)' })
  @ApiZodQuery(availableDatesQuerySchema)
  @ApiZodOk(availableDatesSchema)
  availableDates(
    @Param('slug') slug: string,
    @Query(new ZodValidationPipe(availableDatesQuerySchema)) query: AvailableDatesQuery,
  ) {
    return this.booking.availableDates(slug, query.serviceId);
  }

  @Get('availability')
  @ApiOperation({ summary: 'Horários livres no dia' })
  @ApiZodQuery(availabilityQuerySchema)
  @ApiZodOk(availabilitySchema)
  availability(
    @Param('slug') slug: string,
    @Query(new ZodValidationPipe(availabilityQuerySchema)) query: AvailabilityQuery,
  ) {
    return this.booking.availability(slug, query.serviceId, query.date);
  }

  @Post('requests')
  @HttpCode(HttpStatus.ACCEPTED)
  @ApiOperation({
    summary: 'Pede uma sessão',
    description: 'Cria um pedido pendente que reserva o horário até o psicólogo responder.',
  })
  @ApiZodBody(publicBookingRequestSchema)
  @ApiZodOk(publicOkSchema)
  request(
    @Param('slug') slug: string,
    @Body(new ZodValidationPipe(publicBookingRequestSchema)) body: PublicBookingRequest,
    @Ip() ip: string,
  ) {
    return this.booking.request(slug, body, ip || null);
  }

  @Post('access')
  @HttpCode(HttpStatus.ACCEPTED)
  @ApiOperation({
    summary: 'Pede o link de acesso da área do paciente',
    description: 'A resposta é a mesma exista ou não um paciente com esse e-mail.',
  })
  @ApiZodBody(publicAccessRequestSchema)
  @ApiZodOk(publicOkSchema)
  access(
    @Param('slug') slug: string,
    @Body(new ZodValidationPipe(publicAccessRequestSchema)) body: PublicAccessRequest,
    @Ip() ip: string,
  ) {
    return this.patientAccess.requestLink(slug, body.email, ip || null);
  }
}
