package com.rhrosa.automation.mail;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Sem provedor configurado: o e-mail só vai para o log (desenvolvimento e testes). */
public class ConsoleMailer implements Mailer {

	private static final Logger log = LoggerFactory.getLogger("Mailer");

	@Override
	public void send(MailMessage message) {
		log.info("E-mail para {}{}: {}\n{}", message.to(), message.bcc() == null ? "" : " (cópia oculta para " + message.bcc() + ")",
				message.subject(), message.text());
	}
}
