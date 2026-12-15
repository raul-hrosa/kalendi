import { Global, Module } from '@nestjs/common';
import { ENV, type Env } from '../config/env.js';
import { ConsoleMailer } from './console-mailer.js';
import { MAILER, type Mailer } from './mailer.js';
import { ResendMailer } from './resend-mailer.js';

/** Resend quando há chave; senão, só registra no log. */
export function createMailer(env: Env): Mailer {
  return env.RESEND_API_KEY
    ? new ResendMailer(env.RESEND_API_KEY, env.MAIL_FROM)
    : new ConsoleMailer();
}

@Global()
@Module({
  providers: [{ provide: MAILER, inject: [ENV], useFactory: createMailer }],
  exports: [MAILER],
})
export class MailModule {}
