import { ERROR_CODES } from '@rhrosa/contracts';
import type { RequestHandler } from 'express';
import type { Env } from '../config/env.js';

const MUTATING = new Set(['POST', 'PUT', 'PATCH', 'DELETE']);

/** Webhooks se autenticam por assinatura ou token próprios e são chamados por servidores, não por navegadores. */
const EXEMPT_PREFIXES = ['/api/v1/channels/whatsapp/webhook', '/api/v1/billing/webhook'];

const trim = (origin: string) => origin.replace(/\/+$/, '');

/**
 * Defesa em profundidade contra requisição forjada entre sites (além de SameSite=Lax e do CORS):
 * uma mutação que traga `Origin` diferente do site é recusada. Sem `Origin` (chamadas de servidor,
 * testes) passa, porque navegadores sempre o enviam nas mutações entre origens.
 */
export function originCheck(env: Pick<Env, 'WEB_ORIGIN'>): RequestHandler {
  const allowed = trim(env.WEB_ORIGIN);
  return (req, res, next) => {
    const origin = req.headers.origin;
    if (!origin || !MUTATING.has(req.method) || trim(origin) === allowed) return next();
    if (EXEMPT_PREFIXES.some((p) => req.path.startsWith(p))) return next();
    res.status(403).json({
      error: { code: ERROR_CODES.FORBIDDEN, message: 'Origem não permitida para esta operação' },
    });
  };
}
