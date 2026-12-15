import type { INestApplication } from '@nestjs/common';
import request from 'supertest';
import { afterAll, describe, expect, it } from 'vitest';
import { docsEnabled, envSchema, type Env } from '../src/config/env.js';
import { securityHeaders } from '../src/common/security-headers.js';
import { createApp } from './support.js';

const baseEnv = {
  DATABASE_URL: 'postgresql://u:p@localhost:5432/db',
  JWT_SECRET: 'a'.repeat(40),
  SIMULATOR_JWT_SECRET: 'b'.repeat(40),
};

const apps: INestApplication[] = [];
afterAll(async () => {
  for (const a of apps) await a.close();
});
async function boot() {
  const app = await createApp();
  apps.push(app);
  return request(app.getHttpServer());
}

describe('cabeçalhos de segurança da API', () => {
  it('toda resposta leva nosniff, quadro negado, sem referrer, sem cache e CSP fechada', async () => {
    const http = await boot();
    const res = await http.get('/api/v1/health');
    expect(res.headers['x-content-type-options']).toBe('nosniff');
    expect(res.headers['x-frame-options']).toBe('DENY');
    expect(res.headers['referrer-policy']).toBe('no-referrer');
    expect(res.headers['cache-control']).toBe('no-store');
    expect(res.headers['content-security-policy']).toBe("default-src 'none'; frame-ancestors 'none'");
    expect(res.headers['strict-transport-security']).toBeUndefined();
  });

  it('respostas de erro também levam os cabeçalhos', async () => {
    const http = await boot();
    const res = await http.get('/api/v1/appointments');
    expect(res.status).toBe(401);
    expect(res.headers['x-content-type-options']).toBe('nosniff');
    expect(res.headers['cache-control']).toBe('no-store');
  });

  it('HSTS só aparece em produção', () => {
    const run = (nodeEnv: Env['NODE_ENV']) => {
      const headers: Record<string, string> = {};
      const res = { setHeader: (k: string, v: string) => (headers[k.toLowerCase()] = v) };
      securityHeaders({ NODE_ENV: nodeEnv } as Env)({ path: '/api/v1/x' } as never, res as never, () => undefined);
      return headers;
    };
    expect(run('production')['strict-transport-security']).toBe('max-age=31536000; includeSubDomains');
    expect(run('development')['strict-transport-security']).toBeUndefined();
  });
});

describe('documentação da API', () => {
  it('ligada fora de produção, sem a CSP fechada que a quebraria', async () => {
    const http = await boot();
    const res = await http.get('/api/docs');
    expect(res.status).toBe(200);
    expect(res.headers['content-security-policy']).toBeUndefined();
  });

  it('com DOCS_ENABLED=false responde 404', async () => {
    process.env['DOCS_ENABLED'] = 'false';
    try {
      const http = await boot();
      expect((await http.get('/api/docs')).status).toBe(404);
    } finally {
      delete process.env['DOCS_ENABLED'];
    }
  });

  it('o padrão é ligada fora de produção e desligada em produção', () => {
    const parse = (extra: object) => envSchema.parse({ ...baseEnv, ...extra });
    expect(docsEnabled(parse({ NODE_ENV: 'development' }))).toBe(true);
    expect(docsEnabled(parse({ NODE_ENV: 'production' }))).toBe(false);
    expect(docsEnabled(parse({ NODE_ENV: 'production', DOCS_ENABLED: 'true' }))).toBe(true);
  });
});

describe('segredos em produção', () => {
  const prod = { ...baseEnv, NODE_ENV: 'production' };
  const google = {
    GOOGLE_CLIENT_ID: 'id',
    GOOGLE_CLIENT_SECRET: 'secret',
    GOOGLE_REDIRECT_URI: 'https://api.exemplo.com/api/v1/integrations/google/callback',
  };

  it('recusa Google sem CHANNEL_SECRETS_KEY', () => {
    const r = envSchema.safeParse({ ...prod, ...google });
    expect(r.success).toBe(false);
    expect(JSON.stringify(r.error?.issues)).toContain('CHANNEL_SECRETS_KEY');
  });

  it('aceita Google com CHANNEL_SECRETS_KEY', () => {
    const key = Buffer.alloc(32, 3).toString('base64');
    expect(envSchema.safeParse({ ...prod, ...google, CHANNEL_SECRETS_KEY: key }).success).toBe(true);
  });

  it('recusa JWT_SECRET igual ao SIMULATOR_JWT_SECRET', () => {
    const same = 'c'.repeat(40);
    expect(envSchema.safeParse({ ...prod, JWT_SECRET: same, SIMULATOR_JWT_SECRET: same }).success).toBe(false);
  });

  it('fora de produção as mesmas combinações passam', () => {
    const same = 'c'.repeat(40);
    expect(
      envSchema.safeParse({ ...baseEnv, JWT_SECRET: same, SIMULATOR_JWT_SECRET: same, ...google }).success,
    ).toBe(true);
  });
});
