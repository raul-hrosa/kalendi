package com.rhrosa.automation.partners;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Configuração dos pedidos de parceria.
 * <ul>
 * <li>{@code notifyEmail} (PARTNER_NOTIFY_EMAIL): quem recebe o aviso. Vazio: usa o e-mail do administrador da
 * plataforma (PLATFORM_ADMIN_EMAIL); sem nenhum dos dois, o pedido é guardado e só o console o mostra.</li>
 * <li>{@code apiKey} (PARTNER_API_KEY): segredo que só o servidor da landing page conhece. Sem ele o endpoint
 * público fica fechado.</li>
 * </ul>
 */
@ConfigurationProperties("partners")
public record PartnerProperties(String notifyEmail, String apiKey) {

	public PartnerProperties {
		notifyEmail = blankToNull(notifyEmail);
		apiKey = blankToNull(apiKey);
	}

	private static String blankToNull(String value) {
		return value == null || value.isBlank() ? null : value.trim();
	}
}
