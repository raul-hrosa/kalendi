import { Inject, Injectable } from '@nestjs/common';
import { SUPPORT_SESSION_MINUTES } from '@rhrosa/contracts';
import { jwtVerify, SignJWT } from 'jose';
import { ENV, type Env } from '../config/env.js';
import type { PanelClaims } from './auth.types.js';

export const PANEL_AUDIENCE = 'panel';
const ISSUER = 'rhrosa-api';
export const SESSION_TTL_SECONDS = 12 * 60 * 60;

/** JWT HS256 do painel (spec 7.1). O token do simulador usa outro segredo e outro `aud`. */
@Injectable()
export class TokenService {
  private readonly key: Uint8Array;

  constructor(@Inject(ENV) env: Env) {
    this.key = new TextEncoder().encode(env.JWT_SECRET);
  }

  async sign(userId: string, tenantId: string | null): Promise<{ token: string; expiresAt: Date }> {
    return this.signClaims(userId, tenantId ? { tenantId } : {}, SESSION_TTL_SECONDS);
  }

  /**
   * Token de suporte (spec 16.4): o operador entra no painel da empresa por 60 minutos,
   * sem vínculo. `supportBy` marca a sessão; toda auditoria dela sai com via_support_session.
   */
  signSupport(operatorId: string, tenantId: string, reason: string) {
    return this.signClaims(
      operatorId,
      { tenantId, supportBy: operatorId, supportReason: reason },
      SUPPORT_SESSION_MINUTES * 60,
    );
  }

  private async signClaims(
    userId: string,
    claims: Record<string, string>,
    ttlSeconds: number,
  ): Promise<{ token: string; expiresAt: Date }> {
    const exp = Math.floor(Date.now() / 1000) + ttlSeconds;
    const token = await new SignJWT(claims)
      .setProtectedHeader({ alg: 'HS256' })
      .setSubject(userId)
      .setAudience(PANEL_AUDIENCE)
      .setIssuer(ISSUER)
      .setIssuedAt()
      .setExpirationTime(exp)
      .sign(this.key);
    return { token, expiresAt: new Date(exp * 1000) };
  }

  /** Claims do token, ou nulo se inválido, expirado ou de outra audiência. */
  async verify(token: string): Promise<PanelClaims | null> {
    try {
      const { payload } = await jwtVerify(token, this.key, {
        algorithms: ['HS256'],
        audience: PANEL_AUDIENCE,
        issuer: ISSUER,
      });
      if (typeof payload.sub !== 'string' || typeof payload.exp !== 'number') return null;
      const str = (key: string) => (typeof payload[key] === 'string' ? payload[key] : undefined);
      const tenantId = str('tenantId');
      const supportBy = str('supportBy');
      return {
        sub: payload.sub,
        tenantId,
        exp: payload.exp,
        iat: typeof payload.iat === 'number' ? payload.iat : 0,
        ...(supportBy && tenantId
          ? { support: { by: supportBy, reason: str('supportReason') ?? '' } }
          : {}),
      };
    } catch {
      return null;
    }
  }
}
