package com.rhrosa.automation.mail;

/**
 * E-mail transacional (verificação de cadastro, redefinição de senha, aviso ao paciente). {@code text} é sempre
 * preenchido; {@code html} é a versão formatada, opcional. {@code bcc} é a cópia oculta, opcional: quem recebe não
 * aparece para o destinatário.
 */
public record MailMessage(String to, String subject, String text, String html, String bcc) {

	public MailMessage(String to, String subject, String text) {
		this(to, subject, text, null, null);
	}

	public MailMessage withBcc(String bcc) {
		return new MailMessage(to, subject, text, html, bcc);
	}
}
