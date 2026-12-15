import { z } from 'zod';

/** Formato único de erro da API (spec 7). */
export const apiErrorSchema = z.object({
  error: z.object({
    code: z.string(),
    message: z.string(),
    details: z.unknown().optional(),
  }),
});
export type ApiError = z.infer<typeof apiErrorSchema>;

export const ERROR_CODES = {
  VALIDATION_FAILED: 'VALIDATION_FAILED',
  NOT_FOUND: 'NOT_FOUND',
  UNAUTHORIZED: 'UNAUTHORIZED',
  FORBIDDEN: 'FORBIDDEN',
  TENANT_SUSPENDED: 'TENANT_SUSPENDED',
  /** Rota de empresa chamada sem empresa ativa no token: escolha com /auth/switch-tenant. */
  TENANT_REQUIRED: 'TENANT_REQUIRED',
  SLOT_UNAVAILABLE: 'SLOT_UNAVAILABLE',
  WINDOW_CLOSED: 'WINDOW_CLOSED',
  CONFLICT: 'CONFLICT',
  RATE_LIMITED: 'RATE_LIMITED',
  /** Assinatura vencida ou cancelada: o painel fica só para leitura até o pagamento. */
  SUBSCRIPTION_REQUIRED: 'SUBSCRIPTION_REQUIRED',
  /** Convite ou link de redefinição vencido. */
  INVITE_EXPIRED: 'INVITE_EXPIRED',
  /** Convite ou link de redefinição já usado (uso único). */
  INVITE_USED: 'INVITE_USED',
  INTERNAL: 'INTERNAL',
} as const;
export type ErrorCode = (typeof ERROR_CODES)[keyof typeof ERROR_CODES];
