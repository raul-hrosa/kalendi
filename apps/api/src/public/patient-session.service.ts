import { type CanActivate, type ExecutionContext, HttpStatus, Inject, Injectable } from '@nestjs/common';
import { ERROR_CODES } from '@rhrosa/contracts';
import { jwtVerify, SignJWT } from 'jose';
import type { Request, Response } from 'express';
import { readCookie } from '../auth/session-cookie.js';
import { AppError } from '../common/errors/app-error.js';
import { ENV, type Env } from '../config/env.js';

export const PATIENT_COOKIE = 'psy_patient';
export const PATIENT_AUDIENCE = 'patient';
const ISSUER = 'rhrosa-api';
export const PATIENT_SESSION_TTL_SECONDS = 30 * 24 * 60 * 60;

export interface PatientClaims {
  tenantId: string;
  email: string;
}

/** Sessão do paciente: JWT próprio (audience `patient`), por psicólogo e por e-mail, sem conta nem senha. */
@Injectable()
export class PatientSessionService {
  private readonly key: Uint8Array;
  readonly secureCookie: boolean;

  constructor(@Inject(ENV) env: Env) {
    this.key = new TextEncoder().encode(env.JWT_SECRET);
    this.secureCookie = env.NODE_ENV === 'production';
  }

  sign(claims: PatientClaims): Promise<string> {
    return new SignJWT({ tenantId: claims.tenantId, email: claims.email })
      .setProtectedHeader({ alg: 'HS256' })
      .setSubject(claims.email)
      .setAudience(PATIENT_AUDIENCE)
      .setIssuer(ISSUER)
      .setIssuedAt()
      .setExpirationTime(Math.floor(Date.now() / 1000) + PATIENT_SESSION_TTL_SECONDS)
      .sign(this.key);
  }

  /** Claims do cookie, ou nulo se inválido, vencido ou de outra audiência (o JWT do painel não serve). */
  async verify(token: string): Promise<PatientClaims | null> {
    try {
      const { payload } = await jwtVerify(token, this.key, {
        algorithms: ['HS256'],
        audience: PATIENT_AUDIENCE,
        issuer: ISSUER,
      });
      if (typeof payload['tenantId'] !== 'string' || typeof payload['email'] !== 'string') return null;
      return { tenantId: payload['tenantId'], email: payload['email'] };
    } catch {
      return null;
    }
  }

  setCookie(res: Response, token: string) {
    res.cookie(PATIENT_COOKIE, token, {
      httpOnly: true,
      sameSite: 'lax',
      secure: this.secureCookie,
      path: '/',
      maxAge: PATIENT_SESSION_TTL_SECONDS * 1000,
    });
  }

  clearCookie(res: Response) {
    res.clearCookie(PATIENT_COOKIE, {
      httpOnly: true,
      sameSite: 'lax',
      secure: this.secureCookie,
      path: '/',
    });
  }
}

/** Exige o cookie do paciente e coloca `{ tenantId, email }` na requisição. */
@Injectable()
export class PatientSessionGuard implements CanActivate {
  constructor(private readonly sessions: PatientSessionService) {}

  async canActivate(context: ExecutionContext): Promise<boolean> {
    const req = context.switchToHttp().getRequest<Request & { patient?: PatientClaims }>();
    const token = readCookie(req, PATIENT_COOKIE);
    const claims = token ? await this.sessions.verify(token) : null;
    if (!claims) {
      throw new AppError(
        ERROR_CODES.UNAUTHORIZED,
        'Peça um novo link de acesso.',
        HttpStatus.UNAUTHORIZED,
      );
    }
    req.patient = claims;
    return true;
  }
}
