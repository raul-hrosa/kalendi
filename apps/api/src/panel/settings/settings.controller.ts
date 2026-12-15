import { Body, Controller, Get, Inject, Injectable, Patch, Req } from '@nestjs/common';
import { ApiOperation, ApiTags } from '@nestjs/swagger';
import {
  botMessagesSchema,
  BUSINESS_TEMPLATES,
  businessHoursSchema,
  DEFAULT_BOT_MESSAGES,
  settingsSchema,
  updateSettingsRequestSchema,
  vocabularySchema,
  type SettingsView,
  type UpdateSettingsRequest,
} from '@rhrosa/contracts';
import type { TenantScopedClient } from '@rhrosa/database';
import type { Request } from 'express';
import { AuditService } from '../../audit/audit.service.js';
import { CurrentAuth } from '../../auth/auth.decorators.js';
import type { AuthInfo } from '../../auth/auth.types.js';
import { ApiPanelAuth, ApiZodBody, ApiZodOk } from '../../common/openapi.js';
import { ZodValidationPipe } from '../../common/validation/zod-validation.pipe.js';
import { TENANT_PRISMA } from '../../database/database.module.js';
import { iso } from '../views.js';

/** Configurações da empresa (spec 7.7): Tenant + TenantSettings. */
@Injectable()
export class SettingsService {
  constructor(
    @Inject(TENANT_PRISMA) private readonly prisma: TenantScopedClient,
    private readonly audit: AuditService,
  ) {}

  async get(tenantId: string): Promise<SettingsView> {
    const [tenant, s] = await Promise.all([
      this.prisma.tenant.findUniqueOrThrow({ where: { id: tenantId } }),
      this.prisma.tenantSettings.findUniqueOrThrow({ where: { tenantId } }),
    ]);
    const messages = botMessagesSchema.safeParse({
      ...DEFAULT_BOT_MESSAGES,
      ...(s.messages as object),
    });
    const vocabulary = vocabularySchema.safeParse(s.vocabulary);
    return {
      tenant: {
        id: tenant.id,
        name: tenant.name,
        slug: tenant.slug,
        businessType: tenant.businessType,
        timezone: tenant.timezone,
        status: tenant.status,
      },
      businessHours: businessHoursSchema.parse(s.businessHours),
      slotIntervalMinutes: s.slotIntervalMinutes,
      minLeadMinutes: s.minLeadMinutes,
      bookingHorizonDays: s.bookingHorizonDays,
      inactivityTimeoutMinutes: s.inactivityTimeoutMinutes,
      messages: messages.success ? messages.data : DEFAULT_BOT_MESSAGES,
      defaultPaymentRule: s.defaultPaymentRule,
      publicBookingEnabled: s.publicBookingEnabled,
      vocabulary: vocabulary.success
        ? vocabulary.data
        : BUSINESS_TEMPLATES[tenant.businessType].vocabulary,
      simulatorEnabled: s.simulatorEnabled,
      simulatorAccessCodeRequired: s.simulatorAccessCodeHash !== null,
      updatedAt: iso(s.updatedAt > tenant.updatedAt ? s.updatedAt : tenant.updatedAt),
    };
  }

  async update(
    auth: AuthInfo,
    body: UpdateSettingsRequest,
    ip: string | null,
  ): Promise<SettingsView> {
    const tenantId = auth.tenantId!;
    const { name, messages, ...settings } = body;
    await this.prisma.$transaction(async (tx) => {
      if (name !== undefined) {
        await tx.tenant.update({ where: { id: tenantId }, data: { name } });
      }
      let mergedMessages: object | undefined;
      if (messages) {
        const current = await tx.tenantSettings.findUniqueOrThrow({ where: { tenantId } });
        mergedMessages = { ...DEFAULT_BOT_MESSAGES, ...(current.messages as object), ...messages };
      }
      if (mergedMessages || Object.keys(settings).length > 0) {
        await tx.tenantSettings.update({
          where: { tenantId },
          data: { ...settings, ...(mergedMessages ? { messages: mergedMessages } : {}) },
        });
      }
    });
    await this.audit.record({
      action: 'settings.updated',
      actorUserId: auth.userId,
      tenantId,
      metadata: {
        fields: Object.keys(body),
        ...(messages ? { messages: Object.keys(messages) } : {}),
      },
      ip,
    });
    return this.get(tenantId);
  }
}

@ApiTags('settings')
@ApiPanelAuth()
@Controller('settings')
export class SettingsController {
  constructor(private readonly settings: SettingsService) {}

  @Get()
  @ApiOperation({ summary: 'Configurações da empresa (Tenant + TenantSettings)' })
  @ApiZodOk(settingsSchema)
  get(@CurrentAuth() auth: AuthInfo) {
    return this.settings.get(auth.tenantId!);
  }

  @Patch()
  @ApiOperation({
    summary: 'Atualiza nome, horários, parâmetros da agenda e textos do bot',
    description: 'Parcial; `messages` muda só os textos enviados. Registrado na auditoria.',
  })
  @ApiZodBody(updateSettingsRequestSchema)
  @ApiZodOk(settingsSchema)
  update(
    @Body(new ZodValidationPipe(updateSettingsRequestSchema)) body: UpdateSettingsRequest,
    @CurrentAuth() auth: AuthInfo,
    @Req() req: Request,
  ) {
    return this.settings.update(auth, body, req.ip ?? null);
  }
}
