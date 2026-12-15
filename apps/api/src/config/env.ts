import { z } from 'zod';

/** Variável opcional: vazia (como no .env.example) conta como ausente. */
const blankToUndefined = (v: unknown) => (typeof v === 'string' && v.trim() === '' ? undefined : v);
const optional = <T extends z.ZodType>(schema: T) =>
  z.preprocess(blankToUndefined, schema.optional());

const optionalString = optional(z.string().trim());

/** Chave AES-256 em base64 (32 bytes). Gere com `openssl rand -base64 32`. */
const secretsKey = optional(
  z
    .string()
    .trim()
    .refine(
      (v) => Buffer.from(v, 'base64').length === 32,
      'CHANNEL_SECRETS_KEY precisa ter 32 bytes em base64 (openssl rand -base64 32)',
    ),
);

/** Variáveis de ambiente da API, validadas na subida (falha cedo se faltar algo). */
export const envSchema = z.object({
  NODE_ENV: z.enum(['development', 'test', 'production']).default('development'),
  DATABASE_URL: z.url({ protocol: /^postgres(ql)?$/ }),
  API_PORT: z.coerce.number().int().positive().default(3001),
  /** Quantos proxies confiáveis ficam na frente da API (0 = nenhum). Em produção atrás do proxy: 1. */
  TRUST_PROXY_HOPS: z.preprocess(blankToUndefined, z.coerce.number().int().min(0).default(0)),
  WEB_ORIGIN: z.url().default('http://localhost:3000'),
  LOG_LEVEL: z.enum(['fatal', 'error', 'warn', 'info', 'debug', 'trace', 'silent']).default('info'),
  JWT_SECRET: z.string().min(32, 'JWT_SECRET precisa de pelo menos 32 caracteres'),
  /** Empresas cujo histórico pode ser restaurado pelo painel (POST /demo/reset). */
  DEMO_TENANT_SLUGS: z
    .string()
    .default('clinica-saude,studio-bella')
    .transform((v) =>
      v
        .split(',')
        .map((x) => x.trim())
        .filter(Boolean),
    ),
  SIMULATOR_JWT_SECRET: z
    .string()
    .min(32, 'SIMULATOR_JWT_SECRET precisa de pelo menos 32 caracteres'),

  /** Criptografia dos tokens de canal guardados no banco (spec 3.4 e 17.4). */
  CHANNEL_SECRETS_KEY: secretsKey,

  // WhatsApp Cloud API (spec 4.5). Opcionais: sem elas, o canal fica desligado.
  WHATSAPP_API_VERSION: z.preprocess(
    blankToUndefined,
    z
      .string()
      .regex(/^v\d+\.\d+$/, 'Use o formato v23.0')
      .default('v23.0'),
  ),
  /** Segredo do app na Meta: valida a assinatura X-Hub-Signature-256 do webhook. */
  WHATSAPP_APP_SECRET: optionalString,
  /** Token combinado com a Meta na verificação do webhook. */
  WHATSAPP_VERIFY_TOKEN: optionalString,
  /** Só desenvolvimento: token usado quando o ChannelAccount não tem token próprio. */
  WHATSAPP_ACCESS_TOKEN: optionalString,
  /** Só desenvolvimento: número de teste da Meta, usado pelo script whatsapp:link. */
  WHATSAPP_PHONE_NUMBER_ID: optionalString,
  WHATSAPP_BUSINESS_ACCOUNT_ID: optionalString,
  WHATSAPP_TEST_NUMBER: optionalString,

  /** E-mail transacional (Resend). Sem a chave, os e-mails só vão para o log. */
  RESEND_API_KEY: optionalString,
  /** Cobrança recorrente (Asaas). Sem a chave, o pagamento fica indisponível. */
  ASAAS_API_KEY: optionalString,
  ASAAS_BASE_URL: z.preprocess(
    blankToUndefined,
    z.url().default('https://sandbox.asaas.com/api/v3'),
  ),
  /** Token que o Asaas envia no cabeçalho asaas-access-token do webhook. */
  ASAAS_WEBHOOK_TOKEN: optionalString,
  /** Google Meet automático (OAuth). Sem as três, a função fica desligada. */
  GOOGLE_CLIENT_ID: optionalString,
  GOOGLE_CLIENT_SECRET: optionalString,
  /** Endereço do callback na API, por exemplo https://api.exemplo.com/api/v1/integrations/google/callback. */
  GOOGLE_REDIRECT_URI: optional(z.url()),
  MAIL_FROM: z.preprocess(
    blankToUndefined,
    z.string().trim().default('Agenda Psi <nao-responda@localhost>'),
  ),
  /** Documentação em /api/docs. Padrão: ligada fora de produção, desligada em produção. */
  DOCS_ENABLED: optional(z.enum(['true', 'false']).transform((v) => v === 'true')),
}).superRefine((env, ctx) => {
  if (env.NODE_ENV !== 'production') return;
  const google = env.GOOGLE_CLIENT_ID || env.GOOGLE_CLIENT_SECRET || env.GOOGLE_REDIRECT_URI;
  if (google && !env.CHANNEL_SECRETS_KEY) {
    ctx.addIssue({
      code: 'custom',
      path: ['CHANNEL_SECRETS_KEY'],
      message: 'obrigatória quando o Google está configurado (o acesso fica guardado cifrado com ela)',
    });
  }
  if (env.JWT_SECRET === env.SIMULATOR_JWT_SECRET) {
    ctx.addIssue({
      code: 'custom',
      path: ['SIMULATOR_JWT_SECRET'],
      message: 'precisa ser diferente de JWT_SECRET',
    });
  }
});

/** A documentação da API vale só quando pedida ou, sem pedido, fora de produção. */
export function docsEnabled(env: Pick<Env, 'NODE_ENV' | 'DOCS_ENABLED'>): boolean {
  return env.DOCS_ENABLED ?? env.NODE_ENV !== 'production';
}

export type Env = z.infer<typeof envSchema>;

export const ENV = Symbol('ENV');

export function parseEnv(source: Record<string, string | undefined> = process.env): Env {
  const result = envSchema.safeParse(source);
  if (!result.success) {
    const lines = result.error.issues.map((i) => `  - ${i.path.join('.')}: ${i.message}`);
    throw new Error(`Configuração inválida:\n${lines.join('\n')}`);
  }
  return result.data;
}
