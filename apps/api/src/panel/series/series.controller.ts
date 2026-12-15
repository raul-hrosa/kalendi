import { Body, Controller, Param, Post } from '@nestjs/common';
import { ApiOperation, ApiTags } from '@nestjs/swagger';
import {
  createSeriesRequestSchema,
  endSeriesResultSchema,
  seriesResultSchema,
  type CreateSeriesRequest,
} from '@rhrosa/contracts';
import { CurrentAuth } from '../../auth/auth.decorators.js';
import type { AuthInfo } from '../../auth/auth.types.js';
import { ApiPanelAuth, ApiZodBody, ApiZodOk } from '../../common/openapi.js';
import { IdPipe } from '../../common/validation/id.pipe.js';
import { ZodValidationPipe } from '../../common/validation/zod-validation.pipe.js';
import { SeriesService } from './series.service.js';

@ApiTags('appointment-series')
@ApiPanelAuth()
@Controller('appointment-series')
export class SeriesController {
  constructor(private readonly series: SeriesService) {}

  @Post()
  @ApiOperation({
    summary: 'Cria um atendimento recorrente semanal (uma sessão por data)',
    description:
      'Cada data vira uma sessão independente. Datas ocupadas, fora do expediente ou passadas são ignoradas e listadas em skipped.',
  })
  @ApiZodBody(createSeriesRequestSchema)
  @ApiZodOk(seriesResultSchema)
  create(
    @Body(new ZodValidationPipe(createSeriesRequestSchema)) body: CreateSeriesRequest,
    @CurrentAuth() auth: AuthInfo,
  ) {
    return this.series.create(auth.tenantId!, body);
  }

  @Post(':id/end')
  @ApiOperation({ summary: 'Encerra o atendimento recorrente e cancela as sessões futuras confirmadas' })
  @ApiZodOk(endSeriesResultSchema)
  end(@Param('id', IdPipe) id: string, @CurrentAuth() auth: AuthInfo) {
    return this.series.end(auth.tenantId!, id);
  }
}
