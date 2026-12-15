import {
  autoFaqEntries,
  BUSINESS_TEMPLATES,
  DEFAULT_BOT_MESSAGES,
  PSYCHOLOGIST_PLANS,
  type BusinessType,
} from '@rhrosa/contracts';
import type { BasePrismaClient } from './client.js';

type Tx = Parameters<Parameters<BasePrismaClient['$transaction']>[0]>[0];

export interface ProvisionTenantInput {
  name: string;
  slug: string;
  businessType: BusinessType;
  timezone?: string;
}

/**
 * Cria uma empresa completa a partir do modelo de ramo (spec 16.5): configurações,
 * plano Essencial, módulos, serviços, perguntas (incluindo as automáticas), canal do
 * simulador e o fluxo de atendimento. Usado pelo seed, pelo console e pelos testes.
 */
export async function provisionTenant(tx: Tx, input: ProvisionTenantInput) {
  const template = BUSINESS_TEMPLATES[input.businessType];
  const tenant = await tx.tenant.create({
    data: {
      name: input.name,
      slug: input.slug,
      businessType: input.businessType,
      timezone: input.timezone ?? 'America/Sao_Paulo',
    },
  });
  const tenantId = tenant.id;

  await tx.tenantSettings.create({
    data: {
      tenantId,
      businessHours: template.businessHours,
      vocabulary: template.vocabulary,
      messages: DEFAULT_BOT_MESSAGES,
      ...(template.slotIntervalMinutes ? { slotIntervalMinutes: template.slotIntervalMinutes } : {}),
    },
  });
  // O psicólogo nasce no plano básico (sem taxa de adesão nem franquia de WhatsApp).
  const psychologist = input.businessType === 'PSYCHOLOGIST' ? PSYCHOLOGIST_PLANS.BASIC : null;
  await tx.tenantPlan.create({
    data: {
      tenantId,
      plan: psychologist?.planKind ?? 'ESSENTIAL',
      monthlyPriceCents: psychologist?.monthlyPriceCents ?? 24900,
      setupFeeCents: psychologist ? 0 : 80000,
      includedMessages: psychologist?.includedMessages ?? 1000,
      overagePriceCents: 8,
      startedAt: new Date(),
    },
  });
  await tx.tenantModule.createMany({
    data: template.modules.map((moduleKey, sortOrder) => ({ tenantId, moduleKey, sortOrder })),
  });
  await tx.service.createMany({
    data: template.services.map((s, sortOrder) => ({ tenantId, ...s, sortOrder })),
  });
  // Sem o módulo de perguntas frequentes (psicólogo), não há nenhuma pergunta, nem automática.
  if (template.modules.includes('faq')) {
    const auto = template.modules.includes('scheduling')
      ? autoFaqEntries(template.vocabulary)
      : autoFaqEntries(template.vocabulary).filter((f) => f.source === 'AUTO_HOURS');
    await tx.faqEntry.createMany({
      data: [...template.faq.map((f) => ({ ...f, source: 'MANUAL' as const })), ...auto].map(
        (f, sortOrder) => ({ tenantId, ...f, sortOrder }),
      ),
    });
  }
  await tx.channelAccount.create({
    data: { tenantId, channelType: 'SIMULATOR', externalId: input.slug },
  });
  await tx.automationFlow.create({
    data: { tenantId, key: 'core_v1', name: 'Atendimento' },
  });
  return tenant;
}

/** Acrescenta as perguntas automáticas que faltarem (empresas criadas antes delas existirem). */
export async function ensureAutoFaq(tx: Tx, tenantId: string) {
  const tenant = await tx.tenant.findUniqueOrThrow({ where: { id: tenantId } });
  // Sem o módulo de perguntas (psicólogo), não há pergunta automática a criar.
  if (!BUSINESS_TEMPLATES[tenant.businessType].modules.includes('faq')) return 0;
  const existing = await tx.faqEntry.findMany({
    where: { tenantId, source: { in: ['AUTO_SERVICES', 'AUTO_HOURS'] } },
    select: { source: true },
  });
  const have = new Set(existing.map((e) => e.source));
  const max = await tx.faqEntry.aggregate({ where: { tenantId }, _max: { sortOrder: true } });
  const missing = autoFaqEntries(BUSINESS_TEMPLATES[tenant.businessType].vocabulary).filter(
    (f) => !have.has(f.source),
  );
  if (missing.length === 0) return 0;
  await tx.faqEntry.createMany({
    data: missing.map((f, i) => ({ tenantId, ...f, sortOrder: (max._max.sortOrder ?? 0) + 1 + i })),
  });
  return missing.length;
}
