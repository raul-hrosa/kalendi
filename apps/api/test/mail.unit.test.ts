import { afterEach, describe, expect, it, vi } from 'vitest';
import { parseEnv, type Env } from '../src/config/env.js';
import { ConsoleMailer } from '../src/mail/console-mailer.js';
import { createMailer } from '../src/mail/mail.module.js';
import { ResendMailer } from '../src/mail/resend-mailer.js';
import {
  formatWhen,
  newRequestMail,
  patientAccessMail,
  requestApprovedMail,
  requestDeclinedMail,
  requestReceivedMail,
} from '../src/mail/templates.js';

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

describe('modelos de e-mail ao paciente', () => {
  const whenText = formatWhen(new Date('2030-03-07T13:00:00Z'), 'America/Sao_Paulo');
  const all = () => [
    requestReceivedMail({ to: 'p@x.com', whenText }),
    requestApprovedMail({ to: 'p@x.com', whenText, modality: 'ONLINE', meetUrl: 'https://meet.google.com/abc' }),
    requestDeclinedMail({ to: 'p@x.com', whenText }),
    newRequestMail({ to: 'h@x.com', whenText, panelUrl: 'https://app.test/painel/pedidos' }),
    patientAccessMail({ to: 'p@x.com', link: 'https://app.test/agenda/helena/acesso?token=abc' }),
  ];

  it('formata a data no fuso da empresa', () => {
    expect(whenText).toBe('quinta-feira, 7 de março, às 10:00');
  });

  it('assunto neutro: sem nome de pessoa nem a palavra psicólogo', () => {
    for (const m of all()) {
      expect(m.subject).not.toMatch(/psic[óo]log|helena|maria/i);
      expect(m.text).not.toMatch(/motivo|queixa/i);
    }
  });

  it('o link do Meet só vai na confirmação de sessão online', () => {
    const online = requestApprovedMail({ to: 'p@x.com', whenText, modality: 'ONLINE', meetUrl: 'https://meet.google.com/abc' });
    const inPerson = requestApprovedMail({ to: 'p@x.com', whenText, modality: 'IN_PERSON', meetUrl: 'https://meet.google.com/abc' });
    const noLink = requestApprovedMail({ to: 'p@x.com', whenText, modality: 'ONLINE', meetUrl: null });
    expect(online.text).toContain('https://meet.google.com/abc');
    expect(inPerson.text).not.toContain('meet.google.com');
    expect(noLink.text).not.toContain('http');
  });

  it('o pedido recebido avisa da expiração e o acesso, dos 15 minutos', () => {
    expect(requestReceivedMail({ to: 'p@x.com', whenText }).text).toContain('48 horas');
    expect(patientAccessMail({ to: 'p@x.com', link: 'https://a.test/x' }).text).toContain('15 minutos');
  });
});
