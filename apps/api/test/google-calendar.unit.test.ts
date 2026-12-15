import { afterEach, describe, expect, it, vi } from 'vitest';
import {
  GoogleAuthRevokedError,
  GoogleEventGoneError,
  GoogleTemporaryError,
} from '../src/google/google-calendar.js';
import { GoogleHttpCalendar } from '../src/google/google-http-calendar.js';

const cfg = {
  clientId: 'cid',
  clientSecret: 'secret',
  redirectUri: 'http://localhost:3001/api/v1/integrations/google/callback',
};
const when = {
  startsAt: new Date('2030-03-04T13:00:00Z'),
  endsAt: new Date('2030-03-04T13:50:00Z'),
  timezone: 'America/Sao_Paulo',
};
const json = (body: unknown, status = 200) =>
  new Response(JSON.stringify(body), { status, headers: { 'content-type': 'application/json' } });
const token = () => json({ access_token: 'at1', expires_in: 3600 });
const idToken = (email: string) =>
  `h.${Buffer.from(JSON.stringify({ email })).toString('base64url')}.s`;

afterEach(() => vi.unstubAllGlobals());

describe('GoogleHttpCalendar', () => {
  it('monta a URL de consentimento com os três escopos, acesso offline e o state', () => {
    const url = new URL(new GoogleHttpCalendar(cfg).buildAuthUrl('st-1'));
    expect(url.origin + url.pathname).toBe('https://accounts.google.com/o/oauth2/v2/auth');
    expect(url.searchParams.get('client_id')).toBe('cid');
    expect(url.searchParams.get('redirect_uri')).toBe(cfg.redirectUri);
    expect(url.searchParams.get('access_type')).toBe('offline');
    expect(url.searchParams.get('prompt')).toBe('consent');
    expect(url.searchParams.get('state')).toBe('st-1');
    expect(url.searchParams.get('scope')!.split(' ').sort()).toEqual(
      ['https://www.googleapis.com/auth/calendar.events', 'email', 'openid'].sort(),
    );
  });

  it('troca o código por refresh token e lê o e-mail do id_token', async () => {
    const fetchMock = vi
      .fn()
      .mockResolvedValue(json({ refresh_token: 'rt1', id_token: idToken('h@gmail.com') }));
    vi.stubGlobal('fetch', fetchMock);
    expect(await new GoogleHttpCalendar(cfg).exchangeCode('codigo')).toEqual({
      refreshToken: 'rt1',
      googleEmail: 'h@gmail.com',
    });
    const body = new URLSearchParams(fetchMock.mock.calls[0]![1].body as string);
    expect(body.get('grant_type')).toBe('authorization_code');
    expect(body.get('code')).toBe('codigo');
  });

  it('recusa a troca de código sem refresh token', async () => {
    vi.stubGlobal('fetch', vi.fn().mockResolvedValue(json({ id_token: idToken('h@gmail.com') })));
    await expect(new GoogleHttpCalendar(cfg).exchangeCode('c')).rejects.toBeInstanceOf(
      GoogleAuthRevokedError,
    );
  });

  it('cria o evento com título neutro, sem convidados e com solicitação de Meet', async () => {
    const fetchMock = vi
      .fn()
      .mockResolvedValueOnce(token())
      .mockResolvedValueOnce(json({ id: 'evt1', hangoutLink: 'https://meet.google.com/abc-defg-hij' }));
    vi.stubGlobal('fetch', fetchMock);
    const r = await new GoogleHttpCalendar(cfg).createMeetEvent('rt1', { ...when, requestId: 'appt-1' });
    expect(r).toEqual({ eventId: 'evt1', meetUrl: 'https://meet.google.com/abc-defg-hij' });
    const [url, init] = fetchMock.mock.calls[1]!;
    expect(String(url)).toBe(
      'https://www.googleapis.com/calendar/v3/calendars/primary/events?conferenceDataVersion=1',
    );
    expect(init.headers.authorization).toBe('Bearer at1');
    const body = JSON.parse(init.body as string);
    expect(body.summary).toBe('Sessão');
    expect(body.attendees).toBeUndefined();
    expect(body.description).toBeUndefined();
    expect(body.start).toEqual({ dateTime: '2030-03-04T13:00:00.000Z', timeZone: 'America/Sao_Paulo' });
    expect(body.conferenceData.createRequest.requestId).toBe('appt-1');
    expect(body.conferenceData.createRequest.conferenceSolutionKey.type).toBe('hangoutsMeet');
  });

  it('invalid_grant vira GoogleAuthRevokedError', async () => {
    vi.stubGlobal('fetch', vi.fn().mockResolvedValue(json({ error: 'invalid_grant' }, 400)));
    await expect(
      new GoogleHttpCalendar(cfg).createMeetEvent('rt1', { ...when, requestId: 'r' }),
    ).rejects.toBeInstanceOf(GoogleAuthRevokedError);
  });

  it.each([429, 503])('status %i vira GoogleTemporaryError', async (status) => {
    vi.stubGlobal('fetch', vi.fn().mockResolvedValueOnce(token()).mockResolvedValueOnce(json({}, status)));
    await expect(
      new GoogleHttpCalendar(cfg).createMeetEvent('rt1', { ...when, requestId: 'r' }),
    ).rejects.toBeInstanceOf(GoogleTemporaryError);
  });

  it('falha de rede vira GoogleTemporaryError', async () => {
    vi.stubGlobal('fetch', vi.fn().mockRejectedValue(new TypeError('fetch failed')));
    await expect(
      new GoogleHttpCalendar(cfg).createMeetEvent('rt1', { ...when, requestId: 'r' }),
    ).rejects.toBeInstanceOf(GoogleTemporaryError);
  });

  it('apagar um evento que já não existe não é erro', async () => {
    vi.stubGlobal('fetch', vi.fn().mockResolvedValueOnce(token()).mockResolvedValueOnce(new Response(null, { status: 404 })));
    await expect(new GoogleHttpCalendar(cfg).deleteEvent('rt1', 'evt1')).resolves.toBeUndefined();
  });

  it('mover um evento que já não existe lança GoogleEventGoneError', async () => {
    vi.stubGlobal('fetch', vi.fn().mockResolvedValueOnce(token()).mockResolvedValueOnce(json({}, 404)));
    await expect(new GoogleHttpCalendar(cfg).moveEvent('rt1', 'evt1', when)).rejects.toBeInstanceOf(
      GoogleEventGoneError,
    );
  });

  it('move o evento com PATCH só nos horários', async () => {
    const fetchMock = vi.fn().mockResolvedValueOnce(token()).mockResolvedValueOnce(json({ id: 'evt1' }));
    vi.stubGlobal('fetch', fetchMock);
    await new GoogleHttpCalendar(cfg).moveEvent('rt1', 'evt1', when);
    const [url, init] = fetchMock.mock.calls[1]!;
    expect(String(url)).toBe('https://www.googleapis.com/calendar/v3/calendars/primary/events/evt1');
    expect(init.method).toBe('PATCH');
    expect(Object.keys(JSON.parse(init.body as string)).sort()).toEqual(['end', 'start']);
  });

  it('guarda o token de acesso em memória entre chamadas', async () => {
    const fetchMock = vi
      .fn()
      .mockResolvedValueOnce(token())
      .mockImplementation(async () => json({ id: 'e', hangoutLink: 'https://meet.google.com/x' }));
    vi.stubGlobal('fetch', fetchMock);
    const g = new GoogleHttpCalendar(cfg);
    await g.createMeetEvent('rt1', { ...when, requestId: 'a' });
    await g.createMeetEvent('rt1', { ...when, requestId: 'b' });
    const tokenCalls = fetchMock.mock.calls.filter((c) => String(c[0]).includes('oauth2.googleapis.com/token'));
    expect(tokenCalls).toHaveLength(1);
  });
});
