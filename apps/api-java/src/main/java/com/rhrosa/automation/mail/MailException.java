package com.rhrosa.automation.mail;

/** O provedor recusou ou não respondeu. A mensagem nunca leva a chave da API nem o destinatário. */
public class MailException extends RuntimeException {

	public MailException(String message) {
		super(message);
	}

	public MailException(String message, Throwable cause) {
		super(message, cause);
	}
}
