import { createHash } from 'node:crypto';
import { Injectable } from '@nestjs/common';
import { SimulatorRateLimiter, type RateLimit } from '../simulator/rate-limiter.js';

/** Tentativas de login por IP (todas contam) e por e-mail+IP (só as que falham), a cada 15 minutos. */
export const LOGIN_PER_IP: RateLimit = { limit: 10, windowMs: 15 * 60_000 };
export const LOGIN_PER_EMAIL_IP: RateLimit = { limit: 5, windowMs: 15 * 60_000 };

export const sha256 = (value: string) => createHash('sha256').update(value, 'utf8').digest('hex');

/**
 * Limite de tentativas de login, em memória (uma instância da API). Não há bloqueio permanente da
 * conta: quem erra a senha demais espera a janela passar, e outra pessoa não consegue travar o
 * acesso de alguém só digitando o e-mail dele de outro IP.
 */
@Injectable()
export class LoginRateLimiter extends SimulatorRateLimiter {
  /** Limites em uso; os testes trocam por valores maiores ou pelos reais. */
  perIp: RateLimit = { ...LOGIN_PER_IP };
  perEmailIp: RateLimit = { ...LOGIN_PER_EMAIL_IP };
  private readonly audited = new Map<string, number>();

  /** Toda tentativa conta no IP. */
  attempt(ip: string): void {
    this.consume(`login:ip:${ip}`, this.perIp);
  }

  /** Barra, sem contar, quem já errou demais para este e-mail neste IP. */
  assertEmailAllowed(email: string, ip: string): void {
    this.assertBelow(`login:email:${email}:${ip}`, this.perEmailIp);
  }

  recordFailure(email: string, ip: string): void {
    this.consume(`login:email:${email}:${ip}`, this.perEmailIp);
  }

  /** `true` só na primeira vez por janela, para a auditoria não crescer com a rajada. */
  firstThrottle(email: string, ip: string, now = Date.now()): boolean {
    const key = `${ip}|${email}`;
    const until = this.audited.get(key);
    if (until && until > now) return false;
    this.audited.set(key, now + this.perIp.windowMs);
    if (this.audited.size > 10_000) {
      for (const [k, t] of this.audited) if (t <= now) this.audited.delete(k);
    }
    return true;
  }

  override reset(): void {
    super.reset();
    this.audited.clear();
  }
}
