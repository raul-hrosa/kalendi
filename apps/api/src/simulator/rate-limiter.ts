import { HttpStatus, Injectable } from '@nestjs/common';
import { ERROR_CODES } from '@rhrosa/contracts';
import { AppError } from '../common/errors/app-error.js';

export interface RateLimit {
  limit: number;
  windowMs: number;
}

/** Limites das rotas públicas do simulador (spec 7.2). */
export interface SimulatorLimits {
  messagesPerIp: RateLimit;
  sessionsPerIp: RateLimit;
  messagesPerTenant: RateLimit;
}

export const DEFAULT_SIMULATOR_LIMITS: SimulatorLimits = {
  messagesPerIp: { limit: 30, windowMs: 60_000 },
  sessionsPerIp: { limit: 10, windowMs: 60 * 60_000 },
  messagesPerTenant: { limit: 600, windowMs: 60_000 },
};

const SWEEP_THRESHOLD = 10_000;

/**
 * Rate limit em memória, por janela fixa. Suficiente para uma instância da API;
 * com várias instâncias, trocar por um contador compartilhado (Redis ou Postgres).
 */
@Injectable()
export class SimulatorRateLimiter {
  /** Limites em uso; os testes trocam por valores menores ou maiores. */
  limits: SimulatorLimits = structuredClone(DEFAULT_SIMULATOR_LIMITS);
  private readonly windows = new Map<string, { count: number; resetAt: number }>();

  /** Lança 429 se a chave já atingiu o limite, sem contar a chamada. */
  assertBelow(key: string, rule: RateLimit, now = Date.now()): void {
    const window = this.windows.get(key);
    if (window && window.resetAt > now && window.count >= rule.limit) {
      throw new AppError(
        ERROR_CODES.RATE_LIMITED,
        'Muitas tentativas. Aguarde um pouco e tente de novo.',
        HttpStatus.TOO_MANY_REQUESTS,
        { retryAfterSeconds: Math.ceil((window.resetAt - now) / 1000) },
      );
    }
  }

  /** Conta uma tentativa e lança 429 RATE_LIMITED se passar do limite. */
  consume(key: string, rule: RateLimit, now = Date.now()): void {
    if (this.windows.size > SWEEP_THRESHOLD) this.sweep(now);
    let window = this.windows.get(key);
    if (!window || window.resetAt <= now) {
      window = { count: 0, resetAt: now + rule.windowMs };
      this.windows.set(key, window);
    }
    window.count++;
    if (window.count > rule.limit) {
      throw new AppError(
        ERROR_CODES.RATE_LIMITED,
        'Muitas tentativas. Aguarde um pouco e tente de novo.',
        HttpStatus.TOO_MANY_REQUESTS,
        { retryAfterSeconds: Math.ceil((window.resetAt - now) / 1000) },
      );
    }
  }

  reset(): void {
    this.windows.clear();
  }

  private sweep(now: number) {
    for (const [key, window] of this.windows) if (window.resetAt <= now) this.windows.delete(key);
  }
}
