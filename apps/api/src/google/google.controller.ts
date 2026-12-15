import { Controller, Delete, Get, HttpCode, Post, Query, Res } from '@nestjs/common';
import { ApiOperation, ApiTags } from '@nestjs/swagger';
import { googleConnectResponseSchema, googleStatusSchema, okSchema } from '@rhrosa/contracts';
import type { Response } from 'express';
import { CurrentAuth } from '../auth/auth.decorators.js';
import type { AuthInfo } from '../auth/auth.types.js';
import { ApiPanelAuth, ApiZodOk } from '../common/openapi.js';
import { ENV, type Env } from '../config/env.js';
import { Inject } from '@nestjs/common';
import { GoogleConnectionService } from './google-connection.service.js';

@ApiTags('integrations')
@ApiPanelAuth()
@Controller('integrations/google')
export class GoogleController {
  constructor(
    private readonly google: GoogleConnectionService,
    @Inject(ENV) private readonly env: Env,
  ) {}

  @Get('status')
  @ApiOperation({ summary: 'Estado da conexão com a conta Google (Meet automático)' })
  @ApiZodOk(googleStatusSchema)
  status(@CurrentAuth() auth: AuthInfo) {
    return this.google.status(auth.tenantId!);
  }

  @Post('connect')
  @ApiOperation({ summary: 'Começa a conexão: devolve a URL de consentimento do Google (só ADMIN)' })
  @ApiZodOk(googleConnectResponseSchema)
  async connect(@CurrentAuth() auth: AuthInfo) {
    return { url: await this.google.connectUrl(auth) };
  }

  @Get('callback')
  @ApiOperation({
    summary: 'Retorno do Google: grava a conexão e volta para as configurações do painel',
  })
  async callback(
    @CurrentAuth() auth: AuthInfo,
    @Res() res: Response,
    @Query('code') code?: string,
    @Query('state') state?: string,
  ) {
    const ok = await this.google.handleCallback(auth, code, state);
    const origin = this.env.WEB_ORIGIN.replace(/\/+$/, '');
    res.redirect(`${origin}/painel/settings?google=${ok ? 'conectado' : 'erro'}`);
  }

  @Delete()
  @HttpCode(200)
  @ApiOperation({ summary: 'Desconecta a conta Google (só ADMIN); eventos já criados ficam' })
  @ApiZodOk(okSchema)
  async disconnect(@CurrentAuth() auth: AuthInfo) {
    await this.google.disconnect(auth);
    return { ok: true as const };
  }
}
