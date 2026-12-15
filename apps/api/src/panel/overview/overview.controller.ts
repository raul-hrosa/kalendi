import { Controller, Get } from '@nestjs/common';
import { ApiOperation, ApiTags } from '@nestjs/swagger';
import { overviewSchema } from '@rhrosa/contracts';
import { CurrentAuth } from '../../auth/auth.decorators.js';
import type { AuthInfo } from '../../auth/auth.types.js';
import { ApiPanelAuth, ApiZodOk } from '../../common/openapi.js';
import { OverviewService } from './overview.service.js';

@ApiTags('overview')
@ApiPanelAuth()
@Controller('overview')
export class OverviewController {
  constructor(private readonly overview: OverviewService) {}

  @Get()
  @ApiOperation({
    summary: 'Visão geral do psicólogo: indicadores, gráfico semanal, hoje, próximas e financeiro',
  })
  @ApiZodOk(overviewSchema)
  get(@CurrentAuth() auth: AuthInfo) {
    return this.overview.overview(auth.tenantId!);
  }
}
