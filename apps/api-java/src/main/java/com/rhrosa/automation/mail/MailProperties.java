package com.rhrosa.automation.mail;

import org.springframework.boot.context.properties.ConfigurationProperties;

/** RESEND_API_KEY e MAIL_FROM. Sem chave, o e-mail só vai para o log. */
@ConfigurationProperties("mail")
public record MailProperties(String resendApiKey, String from) {

	public boolean resendConfigured() {
		return resendApiKey != null && !resendApiKey.isBlank();
	}
}
