import {
  GoogleAuthRevokedError,
  GoogleEventGoneError,
  GoogleTemporaryError,
  type GoogleCalendar,
} from './google-calendar.js';

const AUTH_URL = 'https://accounts.google.com/o/oauth2/v2/auth';
const TOKEN_URL = 'https://oauth2.googleapis.com/token';
const REVOKE_URL = 'https://oauth2.googleapis.com/revoke';
const EVENTS_URL = 'https://www.googleapis.com/calendar/v3/calendars/primary/events';
const SCOPES = ['https://www.googleapis.com/auth/calendar.events', 'openid', 'email'];
/** Renova o token de acesso um pouco antes de vencer. */
const SAFETY_MS = 5 * 60_000;
const EVENT_TITLE = 'Sessão';

export interface GoogleOAuthConfig {
  clientId: string;
  clientSecret: string;
  redirectUri: string;
}

interface When {
  startsAt: Date;
  endsAt: Date;
  timezone: string;
}

const slot = (w: When) => ({
  start: { dateTime: w.startsAt.toISOString(), timeZone: w.timezone },
  end: { dateTime: w.endsAt.toISOString(), timeZone: w.timezone },
});

/** Cliente do Google sobre `fetch`, sem a biblioteca oficial (servidor pequeno). */
export class GoogleHttpCalendar implements GoogleCalendar {
  /** Token de acesso por refresh token, só em memória. */
  private readonly access = new Map<string, { token: string; expiresAt: number }>();

  constructor(private readonly cfg: GoogleOAuthConfig) {}

  buildAuthUrl(state: string): string {
    const url = new URL(AUTH_URL);
    url.search = new URLSearchParams({
      client_id: this.cfg.clientId,
      redirect_uri: this.cfg.redirectUri,
      response_type: 'code',
      scope: SCOPES.join(' '),
      access_type: 'offline',
      prompt: 'consent',
      include_granted_scopes: 'true',
      state,
    }).toString();
    return url.toString();
  }

  async exchangeCode(code: string) {
    const res = await this.call(TOKEN_URL, {
      method: 'POST',
      headers: { 'content-type': 'application/x-www-form-urlencoded' },
      body: new URLSearchParams({
        code,
        client_id: this.cfg.clientId,
        client_secret: this.cfg.clientSecret,
        redirect_uri: this.cfg.redirectUri,
        grant_type: 'authorization_code',
      }).toString(),
    });
    const data = (await res.json()) as { refresh_token?: string; id_token?: string };
    const email = data.id_token ? emailOf(data.id_token) : null;
    if (!data.refresh_token || !email) {
      throw new GoogleAuthRevokedError('O Google não devolveu o acesso necessário');
    }
    return { refreshToken: data.refresh_token, googleEmail: email };
  }

  async createMeetEvent(
    refreshToken: string,
    input: When & { requestId: string },
  ): Promise<{ eventId: string; meetUrl: string }> {
    const res = await this.api(refreshToken, `${EVENTS_URL}?conferenceDataVersion=1`, {
      method: 'POST',
      body: {
        summary: EVENT_TITLE,
        ...slot(input),
        conferenceData: {
          createRequest: {
            requestId: input.requestId,
            conferenceSolutionKey: { type: 'hangoutsMeet' },
          },
        },
      },
    });
    const data = (await res.json()) as { id?: string; hangoutLink?: string };
    if (!data.id || !data.hangoutLink) {
      throw new GoogleTemporaryError('O Google ainda não devolveu o link do Meet');
    }
    return { eventId: data.id, meetUrl: data.hangoutLink };
  }

  async moveEvent(refreshToken: string, eventId: string, input: When): Promise<void> {
    await this.api(refreshToken, `${EVENTS_URL}/${encodeURIComponent(eventId)}`, {
      method: 'PATCH',
      body: slot(input),
      goneIs404: true,
    });
  }

  async deleteEvent(refreshToken: string, eventId: string): Promise<void> {
    await this.api(refreshToken, `${EVENTS_URL}/${encodeURIComponent(eventId)}`, {
      method: 'DELETE',
      okOnGone: true,
    });
  }

  async revoke(refreshToken: string): Promise<void> {
    this.access.delete(refreshToken);
    try {
      await fetch(REVOKE_URL, {
        method: 'POST',
        headers: { 'content-type': 'application/x-www-form-urlencoded' },
        body: new URLSearchParams({ token: refreshToken }).toString(),
      });
    } catch {
      // Revogar é um favor ao usuário: se falhar, a conexão local é apagada do mesmo jeito.
    }
  }

  private async accessToken(refreshToken: string): Promise<string> {
    const cached = this.access.get(refreshToken);
    if (cached && cached.expiresAt - SAFETY_MS > Date.now()) return cached.token;
    const res = await this.call(TOKEN_URL, {
      method: 'POST',
      headers: { 'content-type': 'application/x-www-form-urlencoded' },
      body: new URLSearchParams({
        refresh_token: refreshToken,
        client_id: this.cfg.clientId,
        client_secret: this.cfg.clientSecret,
        grant_type: 'refresh_token',
      }).toString(),
    });
    const data = (await res.json()) as { access_token?: string; expires_in?: number };
    if (!data.access_token) throw new GoogleAuthRevokedError('O Google não devolveu o token de acesso');
    this.access.set(refreshToken, {
      token: data.access_token,
      expiresAt: Date.now() + (data.expires_in ?? 3600) * 1000,
    });
    return data.access_token;
  }

  private async api(
    refreshToken: string,
    url: string,
    opts: { method: string; body?: unknown; goneIs404?: boolean; okOnGone?: boolean },
  ): Promise<Response> {
    const token = await this.accessToken(refreshToken);
    const res = await this.fetchSafe(url, {
      method: opts.method,
      headers: {
        authorization: `Bearer ${token}`,
        ...(opts.body ? { 'content-type': 'application/json' } : {}),
      },
      ...(opts.body ? { body: JSON.stringify(opts.body) } : {}),
    });
    if (res.status === 404 || res.status === 410) {
      if (opts.okOnGone) return res;
      if (opts.goneIs404) throw new GoogleEventGoneError('Evento não encontrado no Google');
    }
    if (res.status === 401) {
      this.access.delete(refreshToken);
      throw new GoogleAuthRevokedError('O Google recusou o acesso');
    }
    return this.checked(res);
  }

  private async call(url: string, init: RequestInit): Promise<Response> {
    return this.checked(await this.fetchSafe(url, init));
  }

  private async fetchSafe(url: string, init: RequestInit): Promise<Response> {
    try {
      return await fetch(url, init);
    } catch (e) {
      throw new GoogleTemporaryError(`Falha de rede com o Google: ${(e as Error).message}`);
    }
  }

  private async checked(res: Response): Promise<Response> {
    if (res.ok) return res;
    const text = await res.text().catch(() => '');
    if (res.status === 429 || res.status >= 500) {
      throw new GoogleTemporaryError(`Google respondeu ${res.status}`);
    }
    if (res.status === 403 && /rateLimit|quota/i.test(text)) {
      throw new GoogleTemporaryError('Limite de uso do Google');
    }
    if (/invalid_grant/.test(text) || res.status === 401 || res.status === 403) {
      throw new GoogleAuthRevokedError('O Google recusou o acesso');
    }
    throw new GoogleTemporaryError(`Google respondeu ${res.status}`);
  }
}

function emailOf(idToken: string): string | null {
  try {
    const payload = JSON.parse(Buffer.from(idToken.split('.')[1] ?? '', 'base64url').toString('utf8'));
    return typeof payload.email === 'string' ? payload.email : null;
  } catch {
    return null;
  }
}
