import { HttpStatus, Inject, Injectable } from '@nestjs/common';
import { ERROR_CODES, type GoogleStatus } from '@rhrosa/contracts';
import type { BasePrismaClient } from '@rhrosa/database';
import { jwtVerify, SignJWT } from 'jose';
import type { AuthInfo } from '../auth/auth.types.js';
import { AppError } from '../common/errors/app-error.js';
import { ENV, type Env } from '../config/env.js';
import { PRISMA } from '../database/database.module.js';
import { decryptSecret, encryptSecret } from '../channels/channel-secrets.js';
import { GOOGLE_CALENDAR, type GoogleCalendar } from './google-calendar.js';

const STATE_AUDIENCE = 'google-state';
const STATE_TTL_SECONDS = 600;

const forbidden = () =>
  new AppError(
    ERROR_CODES.FORBIDDEN,
    'Só quem administra a conta pode conectar o Google',
    HttpStatus.FORBIDDEN,
  );
const unavailable = () =>
  new AppError(
    ERROR_CODES.INTERNAL,
    'O Google Meet não está disponível nesta instalação',
    HttpStatus.SERVICE_UNAVAILABLE,
  );

/** Conta Google conectada pelo psicólogo: OAuth, estado e refresh token cifrado. */
@Injectable()
export class GoogleConnectionService {
  private readonly key: Uint8Array;
  /** Chamado depois de conectar; o MeetService usa para preencher links pendentes. */
  onConnected: (tenantId: string) => void = () => undefined;

  constructor(
    @Inject(PRISMA) private readonly base: BasePrismaClient,
    @Inject(ENV) private readonly env: Env,
    @Inject(GOOGLE_CALENDAR) private readonly calendar: GoogleCalendar | null,
  ) {
    this.key = new TextEncoder().encode(env.JWT_SECRET);
  }

  async status(tenantId: string): Promise<GoogleStatus> {
    const row = await this.base.googleConnection.findUnique({ where: { tenantId } });
    return {
      available: this.calendar !== null,
      status: row ? row.status : 'NOT_CONNECTED',
      googleEmail: row?.googleEmail ?? null,
    };
  }

  async connectUrl(auth: AuthInfo): Promise<string> {
    this.assertAdmin(auth);
    if (!this.calendar) throw unavailable();
    const state = await new SignJWT({ tid: auth.tenantId, uid: auth.userId })
      .setProtectedHeader({ alg: 'HS256' })
      .setAudience(STATE_AUDIENCE)
      .setIssuedAt()
      .setExpirationTime(`${STATE_TTL_SECONDS}s`)
      .sign(this.key);
    return this.calendar.buildAuthUrl(state);
  }

  /** Devolve `true` quando conectou; qualquer problema é `false` (a tela mostra um aviso). */
  async handleCallback(auth: AuthInfo, code: string | undefined, state: string | undefined): Promise<boolean> {
    if (!this.calendar || !code || !state || auth.role !== 'ADMIN' || !auth.tenantId) return false;
    try {
      const { payload } = await jwtVerify(state, this.key, { audience: STATE_AUDIENCE });
      if (payload['tid'] !== auth.tenantId || payload['uid'] !== auth.userId) return false;
      const { refreshToken, googleEmail } = await this.calendar.exchangeCode(code);
      const sealed = encryptSecret(refreshToken, this.secretsKey());
      await this.base.googleConnection.upsert({
        where: { tenantId: auth.tenantId },
        create: { tenantId: auth.tenantId, googleEmail, refreshTokenSealed: sealed },
        update: { googleEmail, refreshTokenSealed: sealed, status: 'CONNECTED' },
      });
      this.onConnected(auth.tenantId);
      return true;
    } catch {
      return false;
    }
  }

  async disconnect(auth: AuthInfo): Promise<void> {
    this.assertAdmin(auth);
    const row = await this.base.googleConnection.findUnique({ where: { tenantId: auth.tenantId! } });
    if (!row) return;
    if (this.calendar) {
      await this.calendar.revoke(decryptSecret(row.refreshTokenSealed, this.secretsKey()));
    }
    await this.base.googleConnection.delete({ where: { tenantId: row.tenantId } });
  }

  /** Refresh token em claro, só para conexões CONNECTED. */
  async load(tenantId: string): Promise<{ refreshToken: string } | null> {
    const row = await this.base.googleConnection.findUnique({ where: { tenantId } });
    if (!row || row.status !== 'CONNECTED') return null;
    return { refreshToken: decryptSecret(row.refreshTokenSealed, this.secretsKey()) };
  }

  async markBroken(tenantId: string): Promise<void> {
    await this.base.googleConnection.updateMany({ where: { tenantId }, data: { status: 'BROKEN' } });
  }

  /** Sem a chave de cifra não dá para guardar o refresh token: a função fica indisponível. */
  private secretsKey(): string {
    const key = this.env.CHANNEL_SECRETS_KEY;
    if (!key) throw unavailable();
    return key;
  }

  private assertAdmin(auth: AuthInfo) {
    if (auth.role !== 'ADMIN' || !auth.tenantId) throw forbidden();
  }
}
