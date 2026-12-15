import { Logger } from '@nestjs/common';
import type { MailMessage, Mailer } from './mailer.js';

/** Sem provedor configurado: o e-mail só vai para o log (desenvolvimento e testes). */
export class ConsoleMailer implements Mailer {
  private readonly logger = new Logger('Mailer');

  async send(message: MailMessage): Promise<void> {
    this.logger.log(`E-mail para ${message.to}: ${message.subject}\n${message.text}`);
  }
}
