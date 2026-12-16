import { z } from 'zod';
import { personNameSchema } from '../person.js';
import { isoDateTimeSchema } from './common.js';

/** Nome do cookie httpOnly com o JWT do painel (spec 7.1). */
export const SESSION_COOKIE = 'rhrosa_session';

export const loginRequestSchema = z.object({
  email: z.string().trim().toLowerCase().pipe(z.email('E-mail inválido')),
  password: z.string().min(1, 'Informe a senha').max(200),
});
export type LoginRequest = z.infer<typeof loginRequestSchema>;

/** Pedido de redefinição de senha: só o e-mail; a resposta nunca diz se a conta existe. */
export const forgotPasswordRequestSchema = z.object({
  email: z.string().trim().toLowerCase().pipe(z.email('E-mail inválido')),
});
export type ForgotPasswordRequest = z.infer<typeof forgotPasswordRequestSchema>;

/**
 * Cadastro self-service do psicólogo. O `slug` é opcional: sem ele, o endereço sai do nome.
 * Slug reservado ou já usado é 409 (não 400): o formato está certo, o endereço é que não está livre.
 */
export const signupRequestSchema = z.object({
  name: personNameSchema(80, 'Informe seu nome'),
  email: z.string().trim().toLowerCase().pipe(z.email('E-mail inválido')),
  password: z.string().min(8, 'Use pelo menos 8 caracteres').max(72, 'Use no máximo 72 caracteres'),
  slug: z
    .string()
    .trim()
    .toLowerCase()
    .min(3, 'Use pelo menos 3 caracteres')
    .max(40, 'Use no máximo 40 caracteres')
    .regex(/^[a-z0-9]+(?:-[a-z0-9]+)*$/, 'Use só letras minúsculas, números e hífens')
    .optional(),
});
export type SignupRequest = z.infer<typeof signupRequestSchema>;

export const verifyEmailRequestSchema = z.object({ token: z.string().min(1).max(200) });
export type VerifyEmailRequest = z.infer<typeof verifyEmailRequestSchema>;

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
