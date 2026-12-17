package com.rhrosa.automation.mail;

/** Porta de e-mail transacional. Quem chama decide se uma falha derruba a operação (em geral, não). */
public interface Mailer {

	void send(MailMessage message);
}
