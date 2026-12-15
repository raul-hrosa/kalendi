/** Porta do Google Agenda: o resto da API só conhece esta interface. */
export interface GoogleCalendar {
  buildAuthUrl(state: string): string;
  exchangeCode(code: string): Promise<{ refreshToken: string; googleEmail: string }>;
  createMeetEvent(
    refreshToken: string,
    input: { startsAt: Date; endsAt: Date; timezone: string; requestId: string },
  ): Promise<{ eventId: string; meetUrl: string }>;
  moveEvent(
    refreshToken: string,
    eventId: string,
    input: { startsAt: Date; endsAt: Date; timezone: string },
  ): Promise<void>;
  /** Evento que já não existe (404 ou 410) conta como apagado. */
  deleteEvent(refreshToken: string, eventId: string): Promise<void>;
  revoke(refreshToken: string): Promise<void>;
}

/** Quando a instalação não tem as credenciais do Google, o valor é `null`. */
export const GOOGLE_CALENDAR = Symbol('GOOGLE_CALENDAR');

/** O Google recusou o acesso (invalid_grant, permissão retirada): é preciso reconectar. */
export class GoogleAuthRevokedError extends Error {}
/** O evento não existe mais no Google (404 ou 410 ao mover). */
export class GoogleEventGoneError extends Error {}
/** Limite de uso, erro do Google ou da rede: tentar de novo mais tarde. */
export class GoogleTemporaryError extends Error {}
