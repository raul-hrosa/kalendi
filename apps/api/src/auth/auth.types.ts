import type { MembershipRole, PlatformRole } from '@rhrosa/database';

/** Claims do JWT do painel (aud `panel`). O tenant vem sempre daqui, nunca do cliente. */
export interface PanelClaims {
  sub: string;
  /** Empresa ativa; ausente quando o usuário ainda não escolheu ou é só da plataforma. */
  tenantId?: string;
  exp: number;
  /** Emissão, em segundos: o guard a compara com `User.sessionsValidFrom`. */
  iat: number;
  /** Sessão de suporte da RHROSA (spec 16.4): operador e motivo. */
  support?: { by: string; reason: string };
}

/** O que o guard deixa em `req.auth` para os controllers (via `@CurrentAuth()`). */
export interface AuthInfo {
  userId: string;
  name: string;
  email: string;
  platformRole: PlatformRole | null;
  /** Empresa ativa já revalidada (nulo em rotas `session`/`platform` sem empresa). */
  tenantId: string | null;
  role: MembershipRole | null;
  expiresAt: Date;
  /** Presente quando o operador está no painel da empresa em modo suporte. */
  support?: { reason: string };
}
