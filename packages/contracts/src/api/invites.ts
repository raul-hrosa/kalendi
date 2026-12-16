import { z } from 'zod';
import { personNameSchema } from '../person.js';
import { businessTypeSchema, membershipRoleSchema } from './auth.js';
import { isoDateTimeSchema } from './common.js';

/** Validade dos links (spec 3.3): 7 dias para convite, 1 hora para redefinição de senha. */
export const INVITE_TTL_HOURS = 7 * 24;
export const PASSWORD_RESET_TTL_HOURS = 1;

export const invitePurposeSchema = z.enum(['INVITE', 'PASSWORD_RESET']);
export type InvitePurpose = z.infer<typeof invitePurposeSchema>;

/** Senha definida ao aceitar o convite ou redefinir a senha. */
export const newPasswordSchema = z
  .string()
  .min(8, 'Use pelo menos 8 caracteres')
  .max(200, 'Use no máximo 200 caracteres');

/**
 * GET /auth/invites/:token: dados públicos do convite (spec 7.1).
 * `accountExists`: o e-mail já tem senha; o aceite pede a senha atual em vez de criar uma.
 */
export const publicInviteSchema = z.object({
  purpose: invitePurposeSchema,
  email: z.string(),
  role: membershipRoleSchema,
  tenant: z.object({ name: z.string(), businessType: businessTypeSchema }),
  accountExists: z.boolean(),
  /** Nome já cadastrado, quando a conta existe. */
  name: z.string().nullable(),
  expiresAt: isoDateTimeSchema,
});
export type PublicInvite = z.infer<typeof publicInviteSchema>;

/**
 * POST /auth/invites/:token/accept. `name` é obrigatório quando a conta ainda não existe.
 * Conta existente: no convite, `password` é a senha atual (confirma a identidade); na
 * redefinição, é a senha nova.
 */
export const acceptInviteRequestSchema = z.object({
  name: personNameSchema(80, 'Informe seu nome').optional(),
  password: newPasswordSchema,
});
export type AcceptInviteRequest = z.infer<typeof acceptInviteRequestSchema>;

export const acceptInviteResponseSchema = z.object({
  ok: z.literal(true),
  email: z.string(),
  purpose: invitePurposeSchema,
});
export type AcceptInviteResponse = z.infer<typeof acceptInviteResponseSchema>;
