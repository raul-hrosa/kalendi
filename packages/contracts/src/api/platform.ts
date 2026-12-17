import { z } from 'zod';
import { businessTypeSchema, membershipRoleSchema, tenantStatusSchema } from './auth.js';
import { subscriptionStatusSchema } from './billing.js';
import { isoDateTimeSchema } from './common.js';
import { invitePurposeSchema } from './invites.js';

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
  'suporte',
  'www',
] as const;

/** Slug da empresa: usado na URL pública de agendamento (/agenda/<slug>). */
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

export const ATTENTION_KINDS = ['NO_ACTIVITY', 'SUSPENDED'] as const;
export const attentionKindSchema = z.enum(ATTENTION_KINDS);
export type AttentionKind = z.infer<typeof attentionKindSchema>;

export const attentionItemSchema = z.object({
  tenant: tenantRefSchema,
  reasons: z.array(z.object({ kind: attentionKindSchema, message: z.string() })),
});
export type AttentionItem = z.infer<typeof attentionItemSchema>;

/** GET /platform/overview (spec 16.3, Visão geral). */
export const platformOverviewSchema = z.object({
  generatedAt: isoDateTimeSchema,
  tenants: z.object({
    active: z.number().int(),
    suspended: z.number().int(),
    archived: z.number().int(),
  }),
  /** Sessões marcadas nos últimos 30 dias, todas as empresas. */
  appointments30d: z.number().int(),
  attention: z.array(attentionItemSchema),
});
export type PlatformOverview = z.infer<typeof platformOverviewSchema>;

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
  appointments30d: z.number().int(),
  /** Última sessão criada; nulo sem sessões. */
  lastActivityAt: isoDateTimeSchema.nullable(),
});
export type TenantListItem = z.infer<typeof tenantListItemSchema>;

export const tenantListSchema = z.object({ items: z.array(tenantListItemSchema) });
export type TenantList = z.infer<typeof tenantListSchema>;

export const tenantPlanSchema = z.object({
  plan: planKindSchema,
  monthlyPriceCents: z.number().int(),
  setupFeeCents: z.number().int(),
  billingCycle: billingCycleSchema,
  startedAt: z.iso.date(),
});
export type TenantPlanView = z.infer<typeof tenantPlanSchema>;

/** Situação da assinatura no console. `readOnly`: o painel da empresa está só para leitura. */
export const tenantSubscriptionSchema = z.object({
  status: subscriptionStatusSchema,
  trialEndsAt: isoDateTimeSchema,
  courtesyUntil: isoDateTimeSchema.nullable(),
  currentPeriodEnd: isoDateTimeSchema.nullable(),
  readOnly: z.boolean(),
});
export type TenantSubscriptionView = z.infer<typeof tenantSubscriptionSchema>;

/** GET /platform/tenants/:id. */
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
  /** Nulo na empresa criada pelo console que nunca teve assinatura (acesso sem prazo). */
  subscription: tenantSubscriptionSchema.nullable(),
  /** Caminho público de agendamento, ex.: /agenda/maria-souza. */
  publicBookingPath: z.string(),
  counts: z.object({
    members: z.number().int(),
    pendingInvites: z.number().int(),
    services: z.number().int(),
    contacts: z.number().int(),
    appointments30d: z.number().int(),
  }),
});
export type TenantDetail = z.infer<typeof tenantDetailSchema>;

const emailSchema = z.string().trim().toLowerCase().pipe(z.email('E-mail inválido'));

/** POST /platform/tenants: cria a empresa da psicóloga com a sessão e os horários padrão. */
export const createTenantRequestSchema = z.object({
  name: z.string().trim().min(2, 'Informe o nome').max(80),
  slug: tenantSlugSchema,
  timezone: timezoneSchema.default('America/Sao_Paulo'),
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
  /** Endereço público de agendamento da empresa nova. */
  publicBookingUrl: z.string(),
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
    billingCycle: billingCycleSchema,
    startedAt: z.iso.date(),
  })
  .partial()
  .strict()
  .refine((v) => Object.keys(v).length > 0, 'Informe ao menos um campo');
export type UpdatePlanRequest = z.infer<typeof updatePlanRequestSchema>;

/** POST /platform/tenants/:id/courtesy: de 1 a 12 meses de acesso grátis, com motivo (auditoria). */
export const grantCourtesyRequestSchema = z
  .object({
    months: z.number().int().min(1).max(12),
    reason: z.string().trim().min(5, 'Informe o motivo').max(300),
  })
  .strict();
export type GrantCourtesyRequest = z.infer<typeof grantCourtesyRequestSchema>;

/** Valores iniciais sugeridos dos planos. */
export const PLAN_PRESETS = {
  ESSENTIAL: { monthlyPriceCents: 1990, setupFeeCents: 0 },
  PROFESSIONAL: { monthlyPriceCents: 4990, setupFeeCents: 0 },
} as const;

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

// ───────────── Ações ─────────────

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

// ───────────── catálogo de planos e complementos ─────────────

export const catalogFeatureKindSchema = z.enum(['QUOTA', 'FLAG']);

/** Recurso conhecido pelo sistema: QUOTA tem quantidade, FLAG só liga ou desliga. */
export const catalogFeatureSchema = z.object({
  key: z.string(),
  label: z.string(),
  kind: catalogFeatureKindSchema,
});
export type CatalogFeature = z.infer<typeof catalogFeatureSchema>;

export const featureGrantSchema = z.object({
  key: z.string(),
  quota: z.number().int().nullable(),
});
export type FeatureGrantView = z.infer<typeof featureGrantSchema>;

const catalogItemBase = {
  key: z.string(),
  name: z.string(),
  description: z.string().nullable(),
  monthlyPriceCents: z.number().int().min(0),
  active: z.boolean(),
  sortOrder: z.number().int(),
  features: z.array(featureGrantSchema),
};

export const catalogPlanSchema = z.object({ ...catalogItemBase, addonKeys: z.array(z.string()) });
export type CatalogPlan = z.infer<typeof catalogPlanSchema>;

export const catalogAddonSchema = z.object(catalogItemBase);
export type CatalogAddon = z.infer<typeof catalogAddonSchema>;

export const catalogSchema = z.object({
  plans: z.array(catalogPlanSchema),
  addons: z.array(catalogAddonSchema),
  features: z.array(catalogFeatureSchema),
});
export type Catalog = z.infer<typeof catalogSchema>;

/** Chave de plano ou complemento: maiúsculas, números e _, de 2 a 30 caracteres. */
export const CATALOG_KEY_PATTERN = /^[A-Z][A-Z0-9_]{1,29}$/;
/** Os recursos que têm quantidade; os demais só ligam ou desligam. */
export const QUOTA_FEATURES = ['WHATSAPP_MESSAGES'] as const;

const featureInputSchema = z
  .object({ key: z.string(), quota: z.number().int().min(1).max(1_000_000).optional() })
  .strict()
  .superRefine((f, ctx) => {
    const hasQuota = (QUOTA_FEATURES as readonly string[]).includes(f.key);
    if (hasQuota && f.quota === undefined) {
      ctx.addIssue({ code: 'custom', path: ['quota'], message: 'Informe a quantidade' });
    }
    if (!hasQuota && f.quota !== undefined) {
      ctx.addIssue({ code: 'custom', path: ['quota'], message: 'Este recurso só liga ou desliga' });
    }
  });

/** Corpo de criar (com `key`) ou editar plano/complemento; `addonKeys` só vale em plano. */
export const catalogItemRequestSchema = z
  .object({
    key: z.string().regex(CATALOG_KEY_PATTERN, 'Use letras maiúsculas, números e _'),
    name: z.string().trim().min(1, 'Informe o nome').max(60),
    description: z.string().trim().max(200).nullable().optional(),
    monthlyPriceCents: z.number().int().min(0).max(1_000_000),
    active: z.boolean().optional(),
    sortOrder: z.number().int().min(0).max(10_000).optional(),
    addonKeys: z.array(z.string()).optional(),
    features: z.array(featureInputSchema).optional(),
  })
  .strict();
export type CatalogItemRequest = z.infer<typeof catalogItemRequestSchema>;

/** Rótulos das ações da auditoria, para exibição. */
/** Fato do histórico da assinatura de uma empresa (mais recente primeiro). */
export const subscriptionEventViewSchema = z.object({
  type: z.string(),
  data: z.record(z.string(), z.unknown()),
  createdAt: isoDateTimeSchema,
});
export type SubscriptionEventView = z.infer<typeof subscriptionEventViewSchema>;

export const AUDIT_ACTION_LABELS: Record<string, string> = {
  'auth.login': 'Entrou no sistema',
  'auth.signup': 'Criou a conta',
  'auth.tenant_switched': 'Trocou de empresa',
  'settings.updated': 'Alterou configurações',
  'appointment.cancelled': 'Cancelou agendamento',
  'tenant.created': 'Criou empresa',
  'tenant.updated': 'Alterou dados da empresa',
  'tenant.suspended': 'Suspendeu empresa',
  'tenant.reactivated': 'Reativou empresa',
  'tenant.archived': 'Arquivou empresa',
  'tenant.plan_updated': 'Alterou plano',
  'subscription.courtesy_granted': 'Concedeu cortesia',
  'subscription.changed': 'Trocou plano ou complementos da assinatura',
  'partner_application.status_changed': 'Mudou a situação de um pedido de parceria',
  'catalog.plan_created': 'Criou plano',
  'catalog.plan_updated': 'Alterou plano do catálogo',
  'catalog.addon_created': 'Criou complemento',
  'catalog.addon_updated': 'Alterou complemento',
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

/** Pedidos de parceria vindos da landing page (programa de psicólogos parceiros do piloto). */
export const PARTNER_STATUSES = ['NEW', 'CONTACTED', 'APPROVED', 'REJECTED'] as const;
export const partnerStatusSchema = z.enum(PARTNER_STATUSES);
export type PartnerStatus = z.infer<typeof partnerStatusSchema>;

export const partnerApplicationSchema = z.object({
  id: z.uuid(),
  name: z.string(),
  email: z.string(),
  /** Só dígitos, com DDD. */
  phone: z.string(),
  crp: z.string(),
  experience: z.string(),
  format: z.string(),
  challenge: z.string().nullable(),
  source: z.string(),
  status: partnerStatusSchema,
  createdAt: z.string(),
});
export type PartnerApplication = z.infer<typeof partnerApplicationSchema>;

export const partnerApplicationListSchema = z.object({
  items: z.array(partnerApplicationSchema),
  counts: z.record(partnerStatusSchema, z.number().int().nonnegative()),
});
export type PartnerApplicationList = z.infer<typeof partnerApplicationListSchema>;

export const changePartnerStatusRequestSchema = z.object({ status: partnerStatusSchema }).strict();
export type ChangePartnerStatusRequest = z.infer<typeof changePartnerStatusRequestSchema>;
