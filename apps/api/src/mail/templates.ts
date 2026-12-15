import type { MailMessage } from './mailer.js';

/**
 * E-mails do link público. Texto neutro de propósito: sem o nome do profissional nem
 * motivo no assunto ou no corpo, porque a caixa de entrada do paciente pode ser vista por outros.
 */

/** "quinta-feira, 7 de março, às 10:00" no fuso da empresa. */
export function formatWhen(date: Date, timeZone: string): string {
  const day = new Intl.DateTimeFormat('pt-BR', {
    timeZone,
    weekday: 'long',
    day: 'numeric',
    month: 'long',
  }).format(date);
  const time = new Intl.DateTimeFormat('pt-BR', {
    timeZone,
    hour: '2-digit',
    minute: '2-digit',
    hourCycle: 'h23',
  }).format(date);
  return `${day}, às ${time}`;
}

export function requestReceivedMail(p: { to: string; whenText: string }): MailMessage {
  return {
    to: p.to,
    subject: 'Recebemos o seu pedido de horário',
    text:
      `Recebemos o seu pedido para ${p.whenText}.\n\n` +
      'O horário fica reservado até a resposta. Você receberá outro e-mail quando o pedido for ' +
      'respondido. Se não houver resposta em 48 horas, o pedido expira e o horário volta a ficar livre.',
  };
}

export function requestApprovedMail(p: {
  to: string;
  whenText: string;
  modality: 'IN_PERSON' | 'ONLINE';
  meetUrl?: string | null;
}): MailMessage {
  const online = p.modality === 'ONLINE';
  const link = online && p.meetUrl ? `\n\nLink da sessão online: ${p.meetUrl}` : '';
  return {
    to: p.to,
    subject: 'Seu horário foi confirmado',
    text:
      `Seu horário está confirmado para ${p.whenText} (${online ? 'online' : 'presencial'}).` +
      link,
  };
}

export function sessionRescheduledMail(p: {
  to: string;
  whenText: string;
  modality: 'IN_PERSON' | 'ONLINE';
  meetUrl?: string | null;
}): MailMessage {
  const online = p.modality === 'ONLINE';
  const link = online && p.meetUrl ? `\n\nLink da sessão online: ${p.meetUrl}` : '';
  return {
    to: p.to,
    subject: 'Sua sessão foi remarcada',
    text: `Sua sessão foi remarcada para ${p.whenText} (${online ? 'online' : 'presencial'}).` + link,
  };
}

/** Nunca leva o motivo: a caixa de entrada do paciente pode ser vista por outras pessoas. */
export function sessionCancelledMail(p: { to: string; whenText: string }): MailMessage {
  return {
    to: p.to,
    subject: 'Sua sessão foi cancelada',
    text: `A sessão de ${p.whenText} não acontecerá. Para marcar outro horário, fale com o seu profissional.`,
  };
}

export function requestDeclinedMail(p: { to: string; whenText: string }): MailMessage {
  return {
    to: p.to,
    subject: 'Sobre o seu pedido de horário',
    text:
      `Não foi possível confirmar o horário pedido para ${p.whenText}. ` +
      'Você pode escolher outro horário no mesmo endereço em que fez o pedido.',
  };
}

/** Aviso ao profissional de que há um pedido esperando resposta. */
export function newRequestMail(p: { to: string; whenText: string; panelUrl: string }): MailMessage {
  return {
    to: p.to,
    subject: 'Novo pedido de horário',
    text:
      `Há um novo pedido de horário para ${p.whenText}.\n\n` +
      `Aprove ou recuse em: ${p.panelUrl}\n\nSem resposta em 48 horas, o pedido expira.`,
  };
}

export function passwordResetMail(p: { to: string; link: string }): MailMessage {
  return {
    to: p.to,
    subject: 'Redefinir a sua senha',
    text:
      `Use este link para escolher uma senha nova:\n${p.link}\n\n` +
      'O link vale por 1 hora e só pode ser usado uma vez. Se não foi você quem pediu, ignore esta mensagem: a sua senha continua a mesma.',
  };
}

export function patientAccessMail(p: { to: string; link: string }): MailMessage {
  return {
    to: p.to,
    subject: 'Seu link de acesso',
    text:
      `Use este link para ver as suas próximas sessões:\n${p.link}\n\n` +
      'O link vale por 15 minutos e só pode ser usado uma vez. Se não foi você quem pediu, ignore esta mensagem.',
  };
}
