export interface MailMessage {
  to: string;
  subject: string;
  text: string;
}

/** Porta de e-mail transacional (verificação de cadastro, aviso ao paciente). */
export interface Mailer {
  send(message: MailMessage): Promise<void>;
}

/** Token de injeção do Mailer. */
export const MAILER = Symbol('MAILER');
