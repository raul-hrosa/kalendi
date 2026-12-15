import {
  Body,
  Controller,
  Get,
  HttpCode,
  HttpStatus,
  Post,
  Req,
  Res,
  UseGuards,
} from '@nestjs/common';
import { ApiOperation, ApiTags } from '@nestjs/swagger';
import {
  patientExchangeResultSchema,
  patientExchangeSchema,
  patientSessionsSchema,
  publicOkSchema,
  type PatientExchange,
} from '@rhrosa/contracts';
import type { Request, Response } from 'express';
import { Public } from '../auth/auth.decorators.js';
import { ApiZodBody, ApiZodOk } from '../common/openapi.js';
import { ZodValidationPipe } from '../common/validation/zod-validation.pipe.js';
import { PatientAccessService } from './patient-access.service.js';
import {
  PatientSessionGuard,
  PatientSessionService,
  type PatientClaims,
} from './patient-session.service.js';

/** Área do paciente: somente leitura, aberta por link enviado ao e-mail. */
@ApiTags('public')
@Public()
@Controller('public/patient')
export class PatientController {
  constructor(
    private readonly access: PatientAccessService,
    private readonly sessions: PatientSessionService,
  ) {}

  @Post('session')
  @ApiOperation({
    summary: 'Troca o link do e-mail por uma sessão de 30 dias (cookie httpOnly)',
    description: 'Uso único. Link usado ou vencido: 410.',
  })
  @ApiZodBody(patientExchangeSchema)
  @ApiZodOk(patientExchangeResultSchema)
  async exchange(
    @Body(new ZodValidationPipe(patientExchangeSchema)) body: PatientExchange,
    @Res({ passthrough: true }) res: Response,
  ) {
    const { slug, ...claims } = await this.access.exchange(body.token);
    this.sessions.setCookie(res, await this.sessions.sign(claims));
    return { ok: true as const, slug };
  }

  @Get('sessions')
  @UseGuards(PatientSessionGuard)
  @ApiOperation({ summary: 'Próximas sessões do paciente com este psicólogo' })
  @ApiZodOk(patientSessionsSchema)
  list(@Req() req: Request & { patient: PatientClaims }) {
    return this.access.sessions(req.patient);
  }

  @Post('logout')
  @HttpCode(HttpStatus.CREATED)
  @ApiOperation({ summary: 'Sai da área do paciente (remove o cookie)' })
  @ApiZodOk(publicOkSchema)
  logout(@Res({ passthrough: true }) res: Response) {
    this.sessions.clearCookie(res);
    return { ok: true as const };
  }
}
