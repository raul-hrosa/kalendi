import type { MailMessage, Mailer } from './mailer.js';

const ENDPOINT = 'https://api.resend.com/emails';

/** Envio pela API do Resend, com `fetch` nativo (sem SDK). */
export class ResendMailer implements Mailer {
  constructor(
    private readonly apiKey: string,
    private readonly from: string,
  ) {}

  async send(message: MailMessage): Promise<void> {
    const response = await fetch(ENDPOINT, {
      method: 'POST',
      headers: { Authorization: `Bearer ${this.apiKey}`, 'Content-Type': 'application/json' },
      body: JSON.stringify({
        from: this.from,
        to: [message.to],
        subject: message.subject,
        text: message.text,
      }),
    });
    if (!response.ok) {
      throw new Error(`Resend recusou o e-mail (HTTP ${response.status})`);
    }
  }
}
