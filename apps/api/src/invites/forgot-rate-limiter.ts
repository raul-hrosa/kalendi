import { Injectable } from '@nestjs/common';
import { SimulatorRateLimiter, type RateLimit } from '../simulator/rate-limiter.js';

const HOUR = 60 * 60_000;

/** Pedidos de redefinição por hora, por IP e por e-mail. */
export const FORGOT_PER_IP: RateLimit = { limit: 5, windowMs: HOUR };
export const FORGOT_PER_EMAIL: RateLimit = { limit: 3, windowMs: HOUR };

/** Instância própria, para a recuperação de senha não dividir contador com outras rotas. */
@Injectable()
export class ForgotRateLimiter extends SimulatorRateLimiter {}
