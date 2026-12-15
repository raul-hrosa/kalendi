import { z } from 'zod';
import { moduleKeySchema } from '../modules.js';
import { botMessagesSchema, businessHoursSchema, vocabularySchema } from '../tenant.js';
import { usageSchema } from './automation.js';
import { businessTypeSchema, membershipRoleSchema, tenantStatusSchema } from './auth.js';
import { isoDateTimeSchema } from './common.js';
import { dashboardOverviewSchema } from './dashboard.js';
import { invitePurposeSchema } from './invites.js';
import { SETTINGS_LIMITS, settingsSchema } from './settings.js';

// Contratos do console de operação da RHROSA (spec 7.9 e 16). Todas as rotas exigem
// platform_role ADMIN e recebem o id da empresa na URL.

// ───────────── Comuns ─────────────

/** Slugs que colidiriam com rotas do site. */
export const RESERVED_SLUGS = [
  'admin',
  'agenda',
  'api',
  'app',
  'convite',
  'login',
  'painel',
  'platform',
  'simulator',
  'suporte',
  'www',
] as const;

/** Slug da empresa: usado na URL do simulador e no ChannelAccount do simulador. */
export const tenantSlugSchema = z
  .string()
  .trim()
  .toLowerCase()
  .min(3, 'Use pelo menos 3 caracteres')
  .max(40, 'Use no máximo 40 caracteres')
  .regex(
    /^[a-z0-9]+(?:-[a-z0-9]+)*$/,
    'Use só letras minúsculas, números e hífens (sem hífen no início ou no fim)',
  )
  .refine((v) => !(RESERVED_SLUGS as readonly string[]).includes(v), 'Este endereço é reservado');

/** Sugestão de slug a partir do nome (sem acentos, minúsculas, hífens). */
export function suggestSlug(name: string): string {
  return name
    .normalize('NFD')
    .replace(/[̀-ͯ]/g, '')
    .toLowerCase()
    .replace(/[^a-z0-9]+/g, '-')
    .replace(/^-+|-+$/g, '')
    .slice(0, 40)
    .replace(/-+$/, '');
}

/** Fusos oferecidos no console (Brasil). */
export const BRAZIL_TIMEZONES = [
  'America/Sao_Paulo',
  'America/Bahia',
  'America/Fortaleza',
  'America/Recife',
  'America/Belem',
  'America/Manaus',
  'America/Cuiaba',
  'America/Campo_Grande',
  'America/Porto_Velho',
  'America/Boa_Vista',
  'America/Rio_Branco',
  'America/Noronha',
] as const;

export const timezoneSchema = z
  .string()
  .trim()
  .min(1)
  .max(64)
  .refine((tz) => {
    try {
      new Intl.DateTimeFormat('en-US', { timeZone: tz });
      return true;
    } catch {
      return false;
    }
  }, 'Fuso horário inválido');

export const channelTypeSchema = z.enum(['SIMULATOR', 'WHATSAPP_CLOUD']);
export const planKindSchema = z.enum(['ESSENTIAL', 'PROFESSIONAL', 'CUSTOM']);
export const billingCycleSchema = z.enum(['MONTHLY', 'ANNUAL']);

export const tenantRefSchema = z.object({
  id: z.uuid(),
  name: z.string(),
  slug: z.string(),
  status: tenantStatusSchema,
});
export type TenantRef = z.infer<typeof tenantRefSchema>;

// ───────────── Visão geral ─────────────

export const ATTENTION_KINDS = [
  'WAITING_HUMAN',
  'FAILED_EXECUTIONS',
  'FAILED_MESSAGES',
  'NO_ACTIVITY',
  'OVER_QUOTA',
  'SUSPENDED',
] as const;
export const attentionKindSchema = z.enum(ATTENTION_KINDS);
export type AttentionKind = z.infer<typeof attentionKindSchema>;

export const attentionItemSchema = z.object({
  tenant: tenantRefSchema,
  reasons: z.array(z.object({ kind: attentionKindSchema, message: z.string() })),
});
export type AttentionItem = z.infer<typeof attentionItemSchema>;

/**
 * "Mensagens por conversa" (spec 5.9): balões do bot ÷ conversas iniciadas nos últimos
 * 30 dias. Ajuda a achar fluxos que gastam demais.
 */
export const messagesPerConversationSchema = z.object({
  tenant: tenantRefSchema,
  conversations: z.number().int(),
  botMessages: z.number().int(),
  /** Nulo sem conversas no período. */
  perConversation: z.number().nullable(),
});
export type MessagesPerConversation = z.infer<typeof messagesPerConversationSchema>;

/** GET /platform/overview (spec 16.3, Visão geral). */
export const platformOverviewSchema = z.object({
  generatedAt: isoDateTimeSchema,
  tenants: z.object({
    active: z.number().int(),
    suspended: z.number().int(),
    archived: z.number().int(),
  }),
  /** Últimos 30 dias, todas as empresas. */
  conversations30d: z.number().int(),
  messages30d: z.number().int(),
  appointments30d: z.number().int(),
  /** Mês corrente (UTC). */
  conversationsThisMonth: z.number().int(),
  messagesThisMonth: z.number().int(),
  failedExecutions24h: z.number().int(),
  failedMessages24h: z.number().int(),
  waitingHuman: z.number().int(),
  attention: z.array(attentionItemSchema),
  messagesPerConversation: z.array(messagesPerConversationSchema),
});
export type PlatformOverview = z.infer<typeof platformOverviewSchema>;

// ───────────── Modelos de ramo ─────────────

export const templateServiceSchema = z.object({
  name: z.string().trim().min(1, 'Informe o nome').max(24, 'Use no máximo 24 caracteres'),
  description: z.string().trim().max(72).optional(),
  durationMinutes: z.number().int().min(5).max(600),
});
export type TemplateServiceInput = z.infer<typeof templateServiceSchema>;

export const businessTemplateSchema = z.object({
  businessType: businessTypeSchema,
  label: z.string(),
  vocabulary: vocabularySchema,
  businessHours: businessHoursSchema,
  modules: z.array(moduleKeySchema),
  services: z.array(templateServiceSchema),
  faq: z.array(z.object({ title: z.string(), answer: z.string(), keywords: z.array(z.string()) })),
  messages: botMessagesSchema,
});
export type BusinessTemplateView = z.infer<typeof businessTemplateSchema>;

export const templateListSchema = z.object({ items: z.array(businessTemplateSchema) });
export type TemplateList = z.infer<typeof templateListSchema>;

// ───────────── Empresas ─────────────

export const tenantListQuerySchema = z.object({
  search: z.string().trim().max(80).optional(),
  /** `ALL` inclui as arquivadas; sem filtro, as arquivadas ficam ocultas (spec 16.6). */
  status: z.enum(['ACTIVE', 'SUSPENDED', 'ARCHIVED', 'ALL']).optional(),
});
export type TenantListQuery = z.infer<typeof tenantListQuerySchema>;

export const tenantListItemSchema = z.object({
  id: z.uuid(),
  name: z.string(),
  slug: z.string(),
  businessType: businessTypeSchema,
  status: tenantStatusSchema,
  plan: planKindSchema.nullable(),
  createdAt: isoDateTimeSchema,
  conversations30d: z.number().int(),
  appointments30d: z.number().int(),
  waitingHuman: z.number().int(),
  /** Última mensagem em qualquer conversa; nulo sem conversas. */
  lastActivityAt: isoDateTimeSchema.nullable(),
  activeChannels: z.array(channelTypeSchema),
});
export type TenantListItem = z.infer<typeof tenantListItemSchema>;

export const tenantListSchema = z.object({ items: z.array(tenantListItemSchema) });
export type TenantList = z.infer<typeof tenantListSchema>;

export const tenantPlanSchema = z.object({
  plan: planKindSchema,
  monthlyPriceCents: z.number().int(),
  setupFeeCents: z.number().int(),
  includedMessages: z.number().int(),
  overagePriceCents: z.number().int(),
  billingCycle: billingCycleSchema,
  startedAt: z.iso.date(),
});
export type TenantPlanView = z.infer<typeof tenantPlanSchema>;

export const channelAccountViewSchema = z.object({
  id: z.uuid(),
  channelType: channelTypeSchema,
  externalId: z.string(),
  active: z.boolean(),
  /** Número exibido (WhatsApp), quando conhecido. */
  displayPhone: z.string().nullable(),
  createdAt: isoDateTimeSchema,
});
export type ChannelAccountView = z.infer<typeof channelAccountViewSchema>;

/** GET /platform/tenants/:id. `metrics` são as mesmas do dashboard da empresa (30 dias). */
export const tenantDetailSchema = z.object({
  id: z.uuid(),
  name: z.string(),
  slug: z.string(),
  businessType: businessTypeSchema,
  timezone: z.string(),
  status: tenantStatusSchema,
  createdAt: isoDateTimeSchema,
  updatedAt: isoDateTimeSchema,
  plan: tenantPlanSchema.nullable(),
  channels: z.array(channelAccountViewSchema),
  simulator: z.object({
    enabled: z.boolean(),
    accessCodeRequired: z.boolean(),
    /** Caminho no site, ex.: /simulator/clinica-exemplo. */
    path: z.string(),
  }),
  counts: z.object({
    members: z.number().int(),
    pendingInvites: z.number().int(),
    services: z.number().int(),
    faqEntries: z.number().int(),
    contacts: z.number().int(),
  }),
  metrics: dashboardOverviewSchema,
});
export type TenantDetail = z.infer<typeof tenantDetailSchema>;

const emailSchema = z.string().trim().toLowerCase().pipe(z.email('E-mail inválido'));

/**
 * POST /platform/tenants: cria a empresa a partir do modelo do ramo (spec 16.3, Nova
 * empresa). Os campos de `template` substituem os do modelo antes de criar.
 */
export const createTenantRequestSchema = z.object({
  name: z.string().trim().min(2, 'Informe o nome').max(80),
  slug: tenantSlugSchema,
  businessType: businessTypeSchema,
  timezone: timezoneSchema.default('America/Sao_Paulo'),
  template: z
    .object({
      services: z.array(templateServiceSchema).max(30),
      businessHours: businessHoursSchema,
      vocabulary: vocabularySchema,
      messages: botMessagesSchema.partial(),
    })
    .partial()
    .optional(),
  firstAdmin: z
    .object({
      name: z.string().trim().max(80).optional(),
      email: emailSchema,
    })
    .optional(),
});
export type CreateTenantRequest = z.input<typeof createTenantRequestSchema>;
export type CreateTenantInput = z.output<typeof createTenantRequestSchema>;

/** Link de convite ou de redefinição. O token só aparece aqui, na criação. */
export const inviteLinkSchema = z.object({
  id: z.uuid(),
  email: z.string(),
  role: membershipRoleSchema,
  purpose: invitePurposeSchema,
  expiresAt: isoDateTimeSchema,
  token: z.string(),
  /** Link completo para copiar (WEB_ORIGIN/convite/<token>). */
  url: z.string(),
});
export type InviteLink = z.infer<typeof inviteLinkSchema>;

export const createTenantResponseSchema = z.object({
  tenant: tenantDetailSchema,
  invite: inviteLinkSchema.nullable(),
  simulatorUrl: z.string(),
});
export type CreateTenantResponse = z.infer<typeof createTenantResponseSchema>;

/** PATCH /platform/tenants/:id: nome, slug e status (ativar, suspender, arquivar). */
export const updateTenantRequestSchema = z
  .object({
    name: z.string().trim().min(2).max(80),
    slug: tenantSlugSchema,
    timezone: timezoneSchema,
    status: tenantStatusSchema,
    /** Motivo da mudança de status (fica na auditoria). */
    reason: z.string().trim().max(300),
  })
  .partial()
  .strict()
  .refine(
    (v) => Object.keys(v).some((k) => k !== 'reason'),
    'Informe ao menos um campo para alterar',
  );
export type UpdateTenantRequest = z.infer<typeof updateTenantRequestSchema>;

/** PATCH /platform/tenants/:id/plan (spec 3.19). */
export const updatePlanRequestSchema = z
  .object({
    plan: planKindSchema,
    monthlyPriceCents: z.number().int().min(0).max(100_000_00),
    setupFeeCents: z.number().int().min(0).max(100_000_00),
    includedMessages: z.number().int().min(0).max(10_000_000),
    overagePriceCents: z.number().int().min(0).max(10_000),
    billingCycle: billingCycleSchema,
    startedAt: z.iso.date(),
  })
  .partial()
  .strict()
  .refine((v) => Object.keys(v).length > 0, 'Informe ao menos um campo');
export type UpdatePlanRequest = z.infer<typeof updatePlanRequestSchema>;

/** Valores iniciais sugeridos dos planos (spec 15). */
export const PLAN_PRESETS = {
  ESSENTIAL: { monthlyPriceCents: 24900, setupFeeCents: 80000, includedMessages: 1000 },
  PROFESSIONAL: { monthlyPriceCents: 44900, setupFeeCents: 150000, includedMessages: 3000 },
} as const;
export const DEFAULT_OVERAGE_PRICE_CENTS = 8;

// ───────────── Configurações ─────────────

const limit = (key: keyof typeof SETTINGS_LIMITS) =>
  z.number().int().min(SETTINGS_LIMITS[key].min).max(SETTINGS_LIMITS[key].max);

/** GET /platform/tenants/:id/settings: o mesmo formato do painel. */
export const platformSettingsSchema = settingsSchema;

/**
 * PATCH /platform/tenants/:id/settings: os campos do painel mais vocabulário e simulador.
 * `simulatorAccessCode`: texto define o código (guardado com argon2), `null` remove.
 */
export const updatePlatformSettingsRequestSchema = z
  .object({
    name: z.string().trim().min(2).max(80),
    businessHours: businessHoursSchema,
    slotIntervalMinutes: limit('slotIntervalMinutes'),
    minLeadMinutes: limit('minLeadMinutes'),
    bookingHorizonDays: limit('bookingHorizonDays'),
    inactivityTimeoutMinutes: limit('inactivityTimeoutMinutes'),
    messages: botMessagesSchema.partial(),
    vocabulary: vocabularySchema,
    simulatorEnabled: z.boolean(),
    simulatorAccessCode: z
      .string()
      .trim()
      .min(4, 'Use pelo menos 4 caracteres')
      .max(40, 'Use no máximo 40 caracteres')
      .nullable(),
  })
  .partial()
  .strict()
  .refine((v) => Object.keys(v).length > 0, 'Informe ao menos um campo');
export type UpdatePlatformSettingsRequest = z.infer<typeof updatePlatformSettingsRequestSchema>;

// ───────────── Canais ─────────────

export const tenantChannelsSchema = z.object({
  simulator: z.object({
    enabled: z.boolean(),
    accessCodeRequired: z.boolean(),
    path: z.string(),
  }),
  accounts: z.array(channelAccountViewSchema),
  /** O Embedded Signup do WhatsApp ainda não está disponível (spec 7.10). */
  whatsappSignupAvailable: z.boolean(),
});
export type TenantChannels = z.infer<typeof tenantChannelsSchema>;

export const updateChannelRequestSchema = z.object({ active: z.boolean() }).strict();
export type UpdateChannelRequest = z.infer<typeof updateChannelRequestSchema>;

// ───────────── Módulos ─────────────

export const platformModuleSchema = z.object({
  key: moduleKeySchema,
  label: z.string(),
  description: z.string(),
  enabled: z.boolean(),
  sortOrder: z.number().int(),
  config: z.unknown(),
  /** Se a empresa já tem a linha em TenantModule (módulo novo ainda sem configuração). */
  configured: z.boolean(),
  updatedAt: isoDateTimeSchema.nullable(),
});
export type PlatformModule = z.infer<typeof platformModuleSchema>;

export const platformModuleListSchema = z.object({ items: z.array(platformModuleSchema) });
export type PlatformModuleList = z.infer<typeof platformModuleListSchema>;

export const updateModuleRequestSchema = z
  .object({
    enabled: z.boolean(),
    sortOrder: z.number().int().min(0).max(1000),
    config: z.record(z.string(), z.unknown()),
  })
  .partial()
  .strict()
  .refine((v) => Object.keys(v).length > 0, 'Informe ao menos um campo');
export type UpdateModuleRequest = z.infer<typeof updateModuleRequestSchema>;

// ───────────── Usuários e convites ─────────────

export const memberViewSchema = z.object({
  userId: z.uuid(),
  name: z.string(),
  email: z.string(),
  role: membershipRoleSchema,
  /** Já definiu senha (aceitou o convite). */
  active: z.boolean(),
  lastLoginAt: isoDateTimeSchema.nullable(),
  createdAt: isoDateTimeSchema,
});
export type MemberView = z.infer<typeof memberViewSchema>;

export const inviteStatusSchema = z.enum(['PENDING', 'USED', 'EXPIRED']);

export const inviteViewSchema = z.object({
  id: z.uuid(),
  email: z.string(),
  role: membershipRoleSchema,
  purpose: invitePurposeSchema,
  status: inviteStatusSchema,
  expiresAt: isoDateTimeSchema,
  usedAt: isoDateTimeSchema.nullable(),
  createdAt: isoDateTimeSchema,
  createdBy: z.object({ id: z.uuid(), name: z.string() }),
});
export type InviteView = z.infer<typeof inviteViewSchema>;

/** GET /platform/tenants/:id/members: vínculos e convites (pendentes primeiro). */
export const tenantMembersSchema = z.object({
  members: z.array(memberViewSchema),
  invites: z.array(inviteViewSchema),
});
export type TenantMembers = z.infer<typeof tenantMembersSchema>;

export const createInviteRequestSchema = z.object({
  email: emailSchema,
  role: membershipRoleSchema.default('ADMIN'),
});
export type CreateInviteRequest = z.input<typeof createInviteRequestSchema>;

// ───────────── Uso e plano ─────────────

/**
 * GET /platform/tenants/:id/usage?period=: consumo medido (UsageCounter, WhatsApp), balões
 * enviados no mês (todos os canais) e o valor a faturar (mensalidade + excedente).
 */
export const platformUsageSchema = usageSchema.extend({
  outbound: z.object({
    bot: z.number().int(),
    human: z.number().int(),
    total: z.number().int(),
  }),
  planDetails: tenantPlanSchema.nullable(),
  /** Mensalidade + excedente, em centavos (estimativa; cobrança fora do sistema). */
  invoiceCents: z.number().int(),
});
export type PlatformUsage = z.infer<typeof platformUsageSchema>;

// ───────────── Ações ─────────────

/** Quantidades recriadas (contatos, conversas, mensagens, agendamentos...). */
export const demoResetResponseSchema = z.object({
  ok: z.literal(true),
  counts: z.record(z.string(), z.number().int()),
});
export type DemoResetResponse = z.infer<typeof demoResetResponseSchema>;

export const SUPPORT_SESSION_MINUTES = 60;

export const supportSessionRequestSchema = z.object({
  reason: z.string().trim().min(5, 'Descreva o motivo (mínimo 5 caracteres)').max(300),
});
export type SupportSessionRequest = z.infer<typeof supportSessionRequestSchema>;

export const supportSessionResponseSchema = z.object({
  ok: z.literal(true),
  tenantId: z.uuid(),
  expiresAt: isoDateTimeSchema,
  /** Para onde o navegador vai depois de receber o cookie. */
  redirectTo: z.string(),
});
export type SupportSessionResponse = z.infer<typeof supportSessionResponseSchema>;

// ───────────── Auditoria ─────────────

export const auditQuerySchema = z.object({
  tenantId: z.uuid().optional(),
  /** Id do autor ou parte do e-mail. */
  actor: z.string().trim().max(120).optional(),
  /** Ação exata ou prefixo (ex.: `tenant.`). */
  action: z.string().trim().max(80).optional(),
  from: isoDateTimeSchema.optional(),
  to: isoDateTimeSchema.optional(),
  cursor: z.uuid().optional(),
  limit: z.coerce.number().int().min(1).max(100).default(50),
});
export type AuditQuery = z.input<typeof auditQuerySchema>;

export const auditEntrySchema = z.object({
  id: z.uuid(),
  action: z.string(),
  actor: z.object({ id: z.uuid(), name: z.string(), email: z.string() }),
  tenant: z.object({ id: z.uuid(), name: z.string(), slug: z.string() }).nullable(),
  metadata: z.unknown(),
  viaSupportSession: z.boolean(),
  ip: z.string().nullable(),
  createdAt: isoDateTimeSchema,
});
export type AuditEntryView = z.infer<typeof auditEntrySchema>;

export const auditPageSchema = z.object({
  items: z.array(auditEntrySchema),
  nextCursor: z.string().nullable(),
});
export type AuditPage = z.infer<typeof auditPageSchema>;

/** Rótulos das ações da auditoria, para exibição. */
export const AUDIT_ACTION_LABELS: Record<string, string> = {
  'auth.login': 'Entrou no sistema',
  'auth.signup': 'Criou a conta',
  'auth.tenant_switched': 'Trocou de empresa',
  'settings.updated': 'Alterou configurações',
  'appointment.cancelled': 'Cancelou agendamento',
  'faq.deleted': 'Removeu pergunta frequente',
  'tenant.created': 'Criou empresa',
  'tenant.updated': 'Alterou dados da empresa',
  'tenant.suspended': 'Suspendeu empresa',
  'tenant.reactivated': 'Reativou empresa',
  'tenant.archived': 'Arquivou empresa',
  'tenant.settings_updated': 'Alterou configurações (console)',
  'tenant.plan_updated': 'Alterou plano',
  'module.updated': 'Alterou módulo',
  'channel.updated': 'Alterou canal',
  'user.invited': 'Gerou convite',
  'invite.revoked': 'Revogou convite',
  'invite.accepted': 'Aceitou convite',
  'user.password_reset_requested': 'Gerou link de redefinição de senha',
  'user.password_reset': 'Redefiniu a senha',
  'membership.removed': 'Removeu acesso',
  'demo.reset': 'Restaurou dados de demonstração',
  'support.session_started': 'Abriu sessão de suporte',
  'support.session_ended': 'Encerrou sessão de suporte',
};
