import { fileURLToPath } from 'node:url';
import type { NextConfig } from 'next';

const production = process.env.NODE_ENV === 'production';

/**
 * Cabeçalhos de segurança do site. A CSP cobre só o que não exige nonce: sem `script-src`
 * estrito (o Next injeta scripts em linha), então ela NÃO protege contra script injetado.
 * `Referrer-Policy` mantém o link de acesso do paciente (que vai na URL) fora de outros sites.
 */
const securityHeaders = [
  { key: 'X-Frame-Options', value: 'DENY' },
  { key: 'X-Content-Type-Options', value: 'nosniff' },
  { key: 'Referrer-Policy', value: 'strict-origin-when-cross-origin' },
  { key: 'Permissions-Policy', value: 'camera=(), microphone=(), geolocation=(), payment=()' },
  {
    key: 'Content-Security-Policy',
    value: "frame-ancestors 'none'; base-uri 'self'; form-action 'self'; object-src 'none'",
  },
  // Só em produção: em desenvolvimento o site roda em HTTP.
  ...(production
    ? [{ key: 'Strict-Transport-Security', value: 'max-age=31536000; includeSubDomains' }]
    : []),
];

const config: NextConfig = {
  // @rhrosa/contracts é compilado para dist; o Next só precisa resolvê-lo pelo workspace.
  poweredByHeader: false,
  // Saída "standalone": a imagem de produção leva só o necessário para rodar (`node server.js`).
  // A raiz do monorepo entra no rastreio para incluir o pacote @rhrosa/contracts.
  output: 'standalone',
  outputFileTracingRoot: fileURLToPath(new URL('../..', import.meta.url)),
  async headers() {
    return [{ source: '/:path*', headers: securityHeaders }];
  },
};

export default config;
