package com.rhrosa.automation.billing;

import org.springframework.boot.context.properties.ConfigurationProperties;

/** Cobrança recorrente (Asaas). Sem a chave, o pagamento fica indisponível. Variável vazia conta como ausente. */
@ConfigurationProperties("billing")
public record BillingProperties(String asaasApiKey, String asaasBaseUrl, String webhookToken) {

	public static final String DEFAULT_BASE_URL = "https://sandbox.asaas.com/api/v3";

	public BillingProperties {
		asaasApiKey = blankTo(asaasApiKey, null);
		asaasBaseUrl = blankTo(asaasBaseUrl, DEFAULT_BASE_URL);
		webhookToken = blankTo(webhookToken, null);
	}

	private static String blankTo(String value, String fallback) {
		return value == null || value.isBlank() ? fallback : value.strip();
	}
}
