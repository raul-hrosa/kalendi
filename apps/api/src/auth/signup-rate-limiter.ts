import { Injectable } from '@nestjs/common';
import { SimulatorRateLimiter, type RateLimit } from '../simulator/rate-limiter.js';

/** Cadastros por IP (rota pública que cria conta e empresa): 5 por hora. */
export const SIGNUPS_PER_IP: RateLimit = { limit: 5, windowMs: 60 * 60_000 };

/** Instância própria, para o cadastro não dividir contador com o simulador. */
@Injectable()
export class SignupRateLimiter extends SimulatorRateLimiter {}
