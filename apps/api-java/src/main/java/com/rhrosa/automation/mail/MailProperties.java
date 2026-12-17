package com.rhrosa.automation.mail;

import java.util.regex.Pattern;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * RESEND_API_KEY, MAIL_FROM e MAIL_BCC. Sem chave, o e-mail só vai para o log. {@code bcc} é o endereço que recebe, em
 * cópia oculta, o e-mail de boas-vindas; vazio significa sem cópia.
 */
@ConfigurationProperties("mail")
public record MailProperties(String resendApiKey, String from, String bcc) {

	private static final Pattern ONE_ADDRESS = Pattern.compile("[^\\s@,;<>]+@[^\\s@,;<>]+\\.[^\\s@,;<>]+");

	public MailProperties {
		bcc = bcc == null || bcc.isBlank() ? null : bcc.trim();
		if (bcc != null && !ONE_ADDRESS.matcher(bcc).matches()) {
			throw new IllegalArgumentException("MAIL_BCC precisa ser um único endereço de e-mail");
		}
	}

	public boolean resendConfigured() {
		return resendApiKey != null && !resendApiKey.isBlank();
	}
}
