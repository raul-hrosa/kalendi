import { z } from 'zod';
import { isoDateTimeSchema } from './common.js';

/** Nome do cookie httpOnly com o JWT do painel (spec 7.1). */
export const SESSION_COOKIE = 'rhrosa_session';

export const loginRequestSchema = z.object({
  email: z.string().trim().toLowerCase().pipe(z.email('E-mail inválido')),
  password: z.string().min(1, 'Informe a senha').max(200),
});
export type LoginRequest = z.infer<typeof loginRequestSchema>;

export const switchTenantRequestSchema = z.object({ tenantId: z.uuid() });
export type SwitchTenantRequest = z.infer<typeof switchTenantRequestSchema>;

export const membershipRoleSchema = z.enum(['ADMIN', 'AGENT']);
export const tenantStatusSchema = z.enum(['ACTIVE', 'SUSPENDED', 'ARCHIVED']);
export const businessTypeSchema = z.enum(['CLINIC', 'SALON', 'PSYCHOLOGIST', 'OTHER']);

/** Vínculo do usuário com uma empresa. */
export const membershipSchema = z.object({
  tenantId: z.uuid(),
  tenantName: z.string(),
  tenantSlug: z.string(),
  businessType: businessTypeSchema,
  tenantStatus: tenantStatusSchema,
  role: membershipRoleSchema,
});
export type Membership = z.infer<typeof membershipSchema>;

export const sessionUserSchema = z.object({
  id: z.uuid(),
  name: z.string(),
  email: z.string(),
  platformRole: z.enum(['ADMIN']).nullable(),
});
export type SessionUser = z.infer<typeof sessionUserSchema>;

/**
 * Resposta de login, /auth/me e /auth/switch-tenant. O token vai só no cookie.
 * `activeTenant` nulo: o usuário tem vários vínculos e precisa escolher com
 * /auth/switch-tenant, ou é só da plataforma (vai para /platform).
 */
export const sessionSchema = z.object({
  user: sessionUserSchema,
  activeTenant: membershipSchema.nullable(),
  memberships: z.array(membershipSchema),
  expiresAt: isoDateTimeSchema,
  /**
   * Acesso de suporte da RHROSA (spec 16.4): o painel mostra a faixa de aviso com o tempo
   * restante e o botão Sair (POST /auth/support-session/end). Nulo ou ausente fora dele.
   */
  supportSession: z
    .object({ tenantId: z.uuid(), reason: z.string(), expiresAt: isoDateTimeSchema })
    .nullable()
    .optional(),
});
export type Session = z.infer<typeof sessionSchema>;
