import { afterEach, describe, expect, it, vi } from 'vitest';
import { parseEnv, type Env } from '../src/config/env.js';
import { ConsoleMailer } from '../src/mail/console-mailer.js';
import { createMailer } from '../src/mail/mail.module.js';
import { ResendMailer } from '../src/mail/resend-mailer.js';

const BASE = {
  DATABASE_URL: 'postgresql://u:p@localhost:5432/db',
  JWT_SECRET: 'x'.repeat(32),
  SIMULATOR_JWT_SECRET: 'y'.repeat(32),
};
const env = (extra: Record<string, string> = {}): Env => parseEnv({ ...BASE, ...extra });

const message = { to: 'paciente@exemplo.com', subject: 'Confirme', text: 'Olá' };

afterEach(() => vi.unstubAllGlobals());

describe('ResendMailer', () => {
  it('envia POST para a API do Resend com chave, remetente e destinatário', async () => {
    const fetchMock = vi.fn().mockResolvedValue(new Response('{"id":"1"}', { status: 200 }));
    vi.stubGlobal('fetch', fetchMock);
    await new ResendMailer('re_chave', 'Agenda Psi <oi@agenda.test>').send(message);

    expect(fetchMock).toHaveBeenCalledTimes(1);
    const [url, init] = fetchMock.mock.calls[0] as [string, RequestInit];
    expect(url).toBe('https://api.resend.com/emails');
    expect(init.method).toBe('POST');
    expect((init.headers as Record<string, string>)['Authorization']).toBe('Bearer re_chave');
    expect(JSON.parse(init.body as string)).toEqual({
      from: 'Agenda Psi <oi@agenda.test>',
      to: ['paciente@exemplo.com'],
      subject: 'Confirme',
      text: 'Olá',
    });
  });

  it('lança erro quando a resposta não é 2xx, sem vazar a chave', async () => {
    vi.stubGlobal('fetch', vi.fn().mockResolvedValue(new Response('{"message":"invalid"}', { status: 422 })));
    const error = await new ResendMailer('re_segredo', 'a@b.test').send(message).catch((e: Error) => e);
    expect(error).toBeInstanceOf(Error);
    expect((error as Error).message).toContain('422');
    expect((error as Error).message).not.toContain('re_segredo');
  });
});

describe('seleção do Mailer', () => {
  it('sem RESEND_API_KEY usa o ConsoleMailer, que não lança', async () => {
    const mailer = createMailer(env());
    expect(mailer).toBeInstanceOf(ConsoleMailer);
    await expect(mailer.send(message)).resolves.toBeUndefined();
  });

  it('com RESEND_API_KEY usa o ResendMailer', () => {
    expect(createMailer(env({ RESEND_API_KEY: 're_x' }))).toBeInstanceOf(ResendMailer);
  });

  it('chave em branco no .env conta como ausente; remetente padrão', () => {
    const e = env({ RESEND_API_KEY: '  ' });
    expect(e.RESEND_API_KEY).toBeUndefined();
    expect(e.MAIL_FROM).toBe('Agenda Psi <nao-responda@localhost>');
  });
});
