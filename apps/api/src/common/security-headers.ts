import type { RequestHandler } from 'express';
import type { Env } from '../config/env.js';

const DOCS_PREFIX = '/api/docs';

/**
 * Cabeçalhos de segurança da API. As respostas têm dado de paciente, então nada fica em cache.
 * A documentação (/api/docs) precisa de scripts e estilos próprios: fica sem a CSP fechada e sem
 * `no-store`, mas leva o resto.
 */
export function securityHeaders(env: Pick<Env, 'NODE_ENV'>): RequestHandler {
  const hsts = env.NODE_ENV === 'production';
  return (req, res, next) => {
    res.setHeader('X-Content-Type-Options', 'nosniff');
    res.setHeader('X-Frame-Options', 'DENY');
    res.setHeader('Referrer-Policy', 'no-referrer');
    if (hsts) res.setHeader('Strict-Transport-Security', 'max-age=31536000; includeSubDomains');
    if (!req.path.startsWith(DOCS_PREFIX)) {
      res.setHeader('Cache-Control', 'no-store');
      res.setHeader('Content-Security-Policy', "default-src 'none'; frame-ancestors 'none'");
    }
    next();
  };
}
