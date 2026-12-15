import { z } from 'zod';

/** Estado da conexão com a conta Google do psicólogo (Meet automático). */
export const googleStatusSchema = z.object({
  /** Falso quando a instalação não tem as credenciais do Google configuradas. */
  available: z.boolean(),
  status: z.enum(['NOT_CONNECTED', 'CONNECTED', 'BROKEN']),
  googleEmail: z.string().nullable(),
});
export type GoogleStatus = z.infer<typeof googleStatusSchema>;

export const googleConnectResponseSchema = z.object({ url: z.url() });
export type GoogleConnectResponse = z.infer<typeof googleConnectResponseSchema>;
