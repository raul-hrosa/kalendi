package com.rhrosa.automation.partners;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Quem recebe o aviso de pedido de parceria (PARTNER_NOTIFY_EMAIL). Vazio: usa o e-mail do administrador da
 * plataforma (PLATFORM_ADMIN_EMAIL); sem nenhum dos dois, o pedido é guardado e só o console o mostra.
 */
@ConfigurationProperties("partners")
public record PartnerProperties(String notifyEmail) {

	public PartnerProperties {
		notifyEmail = notifyEmail == null || notifyEmail.isBlank() ? null : notifyEmail.trim();
	}
}
