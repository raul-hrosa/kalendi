package com.rhrosa.automation.demo;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Pede para ligar o número de teste da Meta a uma empresa na subida (SEED_WHATSAPP_LINK=clinica-saude). Sem o slug,
 * nada acontece. Variável vazia conta como ausente.
 */
@ConfigurationProperties("seed.whatsapp")
public record WhatsAppLinkProperties(String link, String phoneNumberId, String businessAccountId) {

	public WhatsAppLinkProperties {
		link = blankToNull(link);
		phoneNumberId = blankToNull(phoneNumberId);
		businessAccountId = blankToNull(businessAccountId);
	}

	private static String blankToNull(String value) {
		return value == null || value.isBlank() ? null : value.strip();
	}
}
