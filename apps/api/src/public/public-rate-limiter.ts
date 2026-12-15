import { Injectable } from '@nestjs/common';
import { SimulatorRateLimiter, type RateLimit } from '../simulator/rate-limiter.js';

const HOUR = 60 * 60_000;

/** Pedidos de sessão por hora, por IP, por empresa e por telefone. */
export const REQUESTS_PER_IP: RateLimit = { limit: 10, windowMs: HOUR };
export const REQUESTS_PER_TENANT: RateLimit = { limit: 40, windowMs: HOUR };
export const REQUESTS_PER_PHONE: RateLimit = { limit: 3, windowMs: HOUR };

/** Pedidos de link de acesso por hora, por IP e por e-mail. */
export const ACCESS_PER_IP: RateLimit = { limit: 10, windowMs: HOUR };
export const ACCESS_PER_EMAIL: RateLimit = { limit: 3, windowMs: HOUR };

/** Máximo de pedidos pendentes de um mesmo telefone; o excedente é descartado em silêncio. */
export const MAX_PENDING_PER_PHONE = 2;

/** Instância própria, para as rotas públicas não dividirem contador com o simulador. */
@Injectable()
export class PublicRateLimiter extends SimulatorRateLimiter {}
