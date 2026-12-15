import { Body, Controller, HttpCode, Post, Req } from '@nestjs/common';
import { ApiOperation, ApiTags } from '@nestjs/swagger';
import {
  forgotPasswordRequestSchema,
  okSchema,
  type ForgotPasswordRequest,
} from '@rhrosa/contracts';
import type { Request } from 'express';
import { Public } from '../auth/auth.decorators.js';
import { ApiZodBody, ApiZodOk } from '../common/openapi.js';
import { ZodValidationPipe } from '../common/validation/zod-validation.pipe.js';
import { PasswordResetService } from './password-reset.service.js';

@ApiTags('auth')
@Controller('auth/forgot-password')
export class PasswordResetController {
  constructor(private readonly reset: PasswordResetService) {}

  @Post()
  @Public()
  @HttpCode(200)
  @ApiOperation({
    summary: 'Pede o link de redefinição de senha por e-mail',
    description:
      'Sempre 200 com a mesma resposta, exista a conta ou não (e mesmo acima do limite). Se houver conta ativa, o link chega por e-mail e vale por 1 hora.',
  })
  @ApiZodBody(forgotPasswordRequestSchema)
  @ApiZodOk(okSchema)
  forgot(
    @Body(new ZodValidationPipe(forgotPasswordRequestSchema)) body: ForgotPasswordRequest,
    @Req() req: Request,
  ) {
    this.reset.request(body.email, req.ip ?? null);
    return { ok: true as const };
  }
}
